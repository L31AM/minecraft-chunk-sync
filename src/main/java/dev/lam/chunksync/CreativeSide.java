package dev.lam.chunksync;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;

/** Creative server: picks jobs from the queue, backs up the area, then pastes the chunks in. */
public class CreativeSide {
	private static final int LOAD_TIMEOUT_TICKS = 20 * 30;
	private static final PermissionCheck OPS = new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER);

	private final Config config;
	private final Queue queue;
	private final Locks locks;
	private Path undoDir;
	/** Players who ran /sync locks: show lock borders until this time (ms). */
	private final Map<UUID, Long> showLocksUntil = new HashMap<>();
	/** Owner used for locks made with /sync admin lock: blocks everyone. */
	private static final UUID SERVER_OWNER = new UUID(0, 1);

	/** The job being applied right now (null = idle). */
	private TickWorker current;
	private String currentName;
	private boolean reading;
	private int tickCount;

	public CreativeSide(Config config, Queue queue, Locks locks) {
		this.config = config;
		this.queue = queue;
		this.locks = locks;
	}

	public void onServerStarted(MinecraftServer server) {
		undoDir = server.getWorldPath(LevelResource.ROOT).resolve("chunksync-undo");
		try {
			Files.createDirectories(undoDir);
			// A job that was half applied when the server stopped: put it back in the queue.
			try (Stream<Path> s = Files.list(queue.working)) {
				for (Path p : s.filter(f -> f.toString().endsWith(".nbt")).toList()) {
					Files.move(p, queue.pending.resolve(p.getFileName()), StandardCopyOption.REPLACE_EXISTING);
					ChunkSync.LOG.warn("Re-queued unfinished job {}", p.getFileName());
				}
			}
		} catch (Exception e) {
			ChunkSync.LOG.error("ChunkSync setup failed", e);
		}
	}

	// ---------------------------------------------------------------- commands

	public void registerCommands(CommandDispatcher<CommandSourceStack> d) {
		d.register(Commands.literal("sync")
				.executes(this::help)
				.then(Commands.literal("help").executes(this::help))
				.then(Commands.literal("status").requires(Commands.hasPermission(OPS)).executes(this::status))
				.then(Commands.literal("undo").requires(Commands.hasPermission(OPS)).executes(this::undo))
				.then(Commands.literal("lock").executes(this::lock))
				.then(Commands.literal("unlock").executes(this::unlock))
				.then(Commands.literal("locks").executes(this::listLocks))
				.then(Commands.literal("admin").requires(Commands.hasPermission(OPS))
						.then(Commands.literal("lock")
								.then(Commands.argument("x", IntegerArgumentType.integer())
										.then(Commands.argument("z", IntegerArgumentType.integer()).executes(this::adminLock))))
						.then(Commands.literal("unlock")
								.then(Commands.argument("x", IntegerArgumentType.integer())
										.then(Commands.argument("z", IntegerArgumentType.integer()).executes(this::adminUnlock))))));
	}

	// ---------------------------------------------------------------- locks

	private static String dimId(ServerLevel level) {
		return level.dimension().identifier().toString();
	}

	private static String chunkText(ServerPlayer p, int x, int z) {
		return Lang.t(p, "chunk_fmt", x, z, x << 4, z << 4);
	}

	private int lock(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = ctx.getSource().getPlayer();
		if (p == null) {
			ctx.getSource().sendFailure(Component.literal(Lang.en("only_players")));
			return 0;
		}
		String dim = dimId(p.level());
		if (!config.dimensions.contains(dim)) {
			p.sendSystemMessage(SurvivalSide.err(p, "bad_dimension", String.join(", ", config.dimensions)));
			return 0;
		}
		int x = p.chunkPosition().x(), z = p.chunkPosition().z();
		Locks.Lock existing = locks.get(dim, x, z);
		if (existing != null) {
			boolean mine = existing.owner.equals(p.getUUID().toString());
			p.sendSystemMessage(mine ? SurvivalSide.info(p, "lock_already_mine", chunkText(p, x, z))
					: SurvivalSide.err(p, "lock_taken", chunkText(p, x, z), existing.name));
			return 0;
		}
		int mine = locks.ownedBy(p.getUUID()).size();
		if (mine >= config.maxLocksPerPlayer) {
			p.sendSystemMessage(SurvivalSide.err(p, "lock_limit", config.maxLocksPerPlayer));
			return 0;
		}
		locks.lock(dim, x, z, p.getUUID(), p.getGameProfile().name());
		showLocksUntil.put(p.getUUID(), System.currentTimeMillis() + 10_000);
		p.sendSystemMessage(SurvivalSide.ok(p, "lock_ok", chunkText(p, x, z), mine + 1, config.maxLocksPerPlayer));
		return 1;
	}

	private int unlock(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = ctx.getSource().getPlayer();
		if (p == null) {
			ctx.getSource().sendFailure(Component.literal(Lang.en("only_players")));
			return 0;
		}
		String dim = dimId(p.level());
		int x = p.chunkPosition().x(), z = p.chunkPosition().z();
		Locks.Lock existing = locks.get(dim, x, z);
		if (existing == null) {
			p.sendSystemMessage(SurvivalSide.info(p, "unlock_not_locked"));
			return 0;
		}
		boolean isOp = Commands.hasPermission(OPS).test(ctx.getSource());
		if (!existing.owner.equals(p.getUUID().toString()) && !isOp) {
			p.sendSystemMessage(SurvivalSide.err(p, "unlock_not_yours", existing.name));
			return 0;
		}
		locks.unlock(dim, x, z);
		p.sendSystemMessage(SurvivalSide.ok(p, "unlock_ok", chunkText(p, x, z)));
		return 1;
	}

	private int listLocks(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = ctx.getSource().getPlayer();
		if (p == null) {
			ctx.getSource().sendFailure(Component.literal(Lang.en("only_players")));
			return 0;
		}
		List<Locks.Lock> mine = locks.ownedBy(p.getUUID());
		showLocksUntil.put(p.getUUID(), System.currentTimeMillis() + 30_000);
		if (mine.isEmpty()) {
			p.sendSystemMessage(SurvivalSide.info(p, "locks_none"));
			return 1;
		}
		StringJoiner j = new StringJoiner(Lang.isChinese(p) ? "、" : ", ");
		for (Locks.Lock l : mine) j.add(chunkText(p, l.x, l.z));
		p.sendSystemMessage(SurvivalSide.info(p, "locks_list", mine.size(), config.maxLocksPerPlayer, j));
		return 1;
	}

	private int adminLock(CommandContext<CommandSourceStack> ctx) {
		int x = IntegerArgumentType.getInteger(ctx, "x"), z = IntegerArgumentType.getInteger(ctx, "z");
		ServerPlayer p = ctx.getSource().getPlayer();
		locks.lock(dimId(ctx.getSource().getLevel()), x, z, SERVER_OWNER, "Server");
		ctx.getSource().sendSuccess(() -> SurvivalSide.ok(p, "admin_lock_ok", chunkText(p, x, z)), true);
		return 1;
	}

	private int adminUnlock(CommandContext<CommandSourceStack> ctx) {
		int x = IntegerArgumentType.getInteger(ctx, "x"), z = IntegerArgumentType.getInteger(ctx, "z");
		ServerPlayer p = ctx.getSource().getPlayer();
		locks.unlock(dimId(ctx.getSource().getLevel()), x, z);
		ctx.getSource().sendSuccess(() -> SurvivalSide.ok(p, "unlock_ok", chunkText(p, x, z)), true);
		return 1;
	}

	private void drawLocks(MinecraftServer server) {
		long now = System.currentTimeMillis();
		showLocksUntil.values().removeIf(t -> t < now);
		for (UUID id : showLocksUntil.keySet()) {
			ServerPlayer p = server.getPlayerList().getPlayer(id);
			if (p == null) continue;
			String dim = dimId(p.level());
			Set<Long> mine = new HashSet<>(), others = new HashSet<>();
			for (Locks.Lock l : locks.all()) {
				if (!l.dim.equals(dim)) continue;
				(l.owner.equals(id.toString()) ? mine : others).add(ChunkPos.pack(l.x, l.z));
			}
			if (!mine.isEmpty()) Borders.outline(p, mine, Borders.MY_LOCK, true);
			if (!others.isEmpty()) Borders.outline(p, others, Borders.OTHER_LOCK, true);
		}
	}

	private int help(CommandContext<CommandSourceStack> ctx) {
		String text = Lang.t(ctx.getSource().getPlayer(), "help_creative", config.maxLocksPerPlayer);
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
		return 1;
	}

	private int status(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = ctx.getSource().getPlayer();
		int waiting = 0;
		try (Stream<Path> s = Files.list(queue.pending)) {
			waiting = (int) s.filter(f -> f.toString().endsWith(".nbt")).count();
		} catch (Exception ignored) {
		}
		String now = current == null ? Lang.t(p, "status_idle") : Lang.t(p, "status_busy", currentName, current.remaining());
		int w = waiting;
		ctx.getSource().sendSuccess(() -> SurvivalSide.info(p, "status", now, w, listUndo().size(), queue.root), false);
		return 1;
	}

	private int undo(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = ctx.getSource().getPlayer();
		if (current != null || reading) {
			ctx.getSource().sendFailure(SurvivalSide.err(p, "undo_busy"));
			return 0;
		}
		List<Path> undos = listUndo();
		if (undos.isEmpty()) {
			ctx.getSource().sendFailure(SurvivalSide.err(p, "undo_none"));
			return 0;
		}
		Path file = undos.getFirst();
		MinecraftServer server = ctx.getSource().getServer();
		reading = true;
		CompletableFuture.supplyAsync(() -> {
			try {
				return Queue.readNbt(file);
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}).whenComplete((tag, e) -> server.execute(() -> {
			reading = false;
			if (e != null) {
				ChunkSync.LOG.error("Could not read undo {}", file, e);
				String reason = String.valueOf(SyncError.of(e).getMessage());
				broadcast(server, pl -> SurvivalSide.err(pl, "undo_read_failed", reason));
				return;
			}
			start(server, tag, Queue.jobName(file), null, file);
		}));
		ctx.getSource().sendSuccess(() -> SurvivalSide.info(p, "undo_start", Queue.jobName(file)), true);
		return 1;
	}

	private List<Path> listUndo() {
		try (Stream<Path> s = Files.list(undoDir)) {
			return s.filter(p -> p.toString().endsWith(".nbt"))
					.sorted(Comparator.comparing(Path::getFileName).reversed()).toList();
		} catch (Exception e) {
			return List.of();
		}
	}

	// ---------------------------------------------------------------- tick

	public void tick(MinecraftServer server) {
		tickCount++;
		if (tickCount % 10 == 0 && !showLocksUntil.isEmpty()) drawLocks(server);
		if (current != null) {
			current.tick(config.tickBudgetMs * 1_000_000L);
			if (current != null && current.isFinished()) current = null;
			return;
		}
		if (!reading && tickCount % 40 == 0) pickUpJob(server);
	}

	private void pickUpJob(MinecraftServer server) {
		Path next;
		try {
			Optional<Path> o = queue.oldestPending();
			if (o.isEmpty()) return;
			next = queue.working.resolve(o.get().getFileName());
			Files.move(o.get(), next, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (Exception e) {
			ChunkSync.LOG.warn("Could not take job from queue", e);
			return;
		}
		String job = Queue.jobName(next);
		reading = true;
		CompletableFuture.supplyAsync(() -> {
			try {
				return Queue.readNbt(next);
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}).whenComplete((tag, e) -> server.execute(() -> {
			reading = false;
			if (e != null) {
				fail(server, job, next, new SyncError("err_read", SyncError.of(e).getMessage()), null);
				return;
			}
			start(server, tag, job, next, null);
		}));
	}

	/**
	 * Apply a job. jobFile != null: a normal sync from survival (back up first).
	 * undoFile != null: restoring a backup (no new backup).
	 */
	private void start(MinecraftServer server, CompoundTag root, String job, Path jobFile, Path undoFile) {
		int version = NbtUtils.getDataVersion(root, 0);
		if (version > Slices.currentDataVersion()) {
			fail(server, job, jobFile, new SyncError("err_newer"), null);
			return;
		}
		String dim = root.getStringOr("dimension", "minecraft:overworld");
		ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
		if (level == null) {
			fail(server, job, jobFile, new SyncError("err_dimension", dim), null);
			return;
		}

		ListTag all = root.getListOrEmpty("chunks");
		String player = root.getStringOr("player", "?");
		// Chunks locked by someone else are left alone (undo ignores locks: it is an admin action).
		ListTag chunks = new ListTag();
		List<DoneFile.Skipped> skipped = new ArrayList<>();
		UUID sender = parseUuid(root.getStringOr("uuid", ""));
		for (int i = 0; i < all.size(); i++) {
			CompoundTag c = all.getCompoundOrEmpty(i);
			Locks.Lock l = undoFile == null ? locks.blocking(dim, c.getIntOr("x", 0), c.getIntOr("z", 0), sender) : null;
			if (l != null) skipped.add(new DoneFile.Skipped(c.getIntOr("x", 0), c.getIntOr("z", 0), l.name));
			else chunks.add(c);
		}
		List<Long> forcedByUs = new ArrayList<>();

		CompoundTag backup = new CompoundTag();
		NbtUtils.addCurrentDataVersion(backup);
		backup.putString("job", job);
		backup.putString("player", player);
		backup.putString("dimension", dim);
		ListTag backupChunks = new ListTag();
		backup.put("chunks", backupChunks);

		currentName = job;
		current = new TickWorker(
				() -> finish(server, job, jobFile, undoFile, player, new DoneFile(chunks.size(), skipped), backup, level, forcedByUs),
				e -> fail(server, job, jobFile, SyncError.of(e), () -> unforce(level, forcedByUs)));

		// 1. keep the chunks loaded, wait until their entities are loaded too
		int[] waited = {0};
		current.add(() -> {
			for (int i = 0; i < chunks.size(); i++) {
				CompoundTag c = chunks.getCompoundOrEmpty(i);
				long k = ChunkPos.pack(c.getIntOr("x", 0), c.getIntOr("z", 0));
				if (!level.getForceLoadedChunks().contains(k)) {
					level.setChunkForced(ChunkPos.getX(k), ChunkPos.getZ(k), true);
					forcedByUs.add(k);
				}
			}
			return true;
		});
		current.add(() -> {
			for (int i = 0; i < chunks.size(); i++) {
				CompoundTag c = chunks.getCompoundOrEmpty(i);
				if (!Slices.isReady(level, c.getIntOr("x", 0), c.getIntOr("z", 0))) {
					if (++waited[0] > LOAD_TIMEOUT_TICKS) throw new SyncError("load_timeout");
					return false;
				}
			}
			return true;
		});

		for (int i = 0; i < chunks.size(); i++) {
			CompoundTag c = chunks.getCompoundOrEmpty(i);
			int cx = c.getIntOr("x", 0), cz = c.getIntOr("z", 0);
			ListTag slices = c.getListOrEmpty("slices");

			// 2. back up what creative has there now (so /sync undo can put it back)
			if (undoFile == null) {
				CompoundTag bc = new CompoundTag();
				bc.putInt("x", cx);
				bc.putInt("z", cz);
				ListTag bs = new ListTag();
				bc.put("slices", bs);
				backupChunks.add(bc);
				for (int sy = Slices.minSectionY(level); sy <= Slices.maxSectionY(level); sy++) {
					int y = sy;
					current.add(() -> {
						bs.add(Slices.capture(level, cx, cz, y));
						return true;
					});
				}
			}
			// 3. remove the old mobs/items/frames, 4. paste the new sections
			current.add(() -> {
				Slices.removeEntities(level, cx, cz);
				return true;
			});
			for (int j = 0; j < slices.size(); j++) {
				CompoundTag slice = slices.getCompoundOrEmpty(j);
				current.add(() -> {
					Slices.place(level, server.getFixerUpper(), cx, cz, slice);
					return true;
				});
			}
		}
		int n = chunks.size();
		broadcast(server, undoFile == null
				? pl -> SurvivalSide.info(pl, "incoming", player, n)
				: pl -> SurvivalSide.info(pl, "undo_running", job, n));
	}

	private void finish(MinecraftServer server, String job, Path jobFile, Path undoFile, String player,
						DoneFile result, CompoundTag backup, ServerLevel level, List<Long> forcedByUs) {
		int count = result.applied();
		unforce(level, forcedByUs);
		currentName = null;
		if (undoFile != null) {
			try {
				Files.move(undoFile, undoFile.resolveSibling(undoFile.getFileName() + ".undone"), StandardCopyOption.REPLACE_EXISTING);
			} catch (Exception e) {
				ChunkSync.LOG.warn("Could not mark undo as used", e);
			}
			broadcast(server, pl -> SurvivalSide.ok(pl, "undo_done", job));
			return;
		}
		CompletableFuture.runAsync(() -> {
			try {
				Queue.writeNbt(backup, undoDir.resolve(job + ".nbt"));
				Queue.prune(undoDir, ".nbt", config.keepUndo);
				Queue.prune(undoDir, ".undone", config.keepUndo);
				Files.move(jobFile, queue.archive.resolve(jobFile.getFileName()), StandardCopyOption.REPLACE_EXISTING);
				Queue.prune(queue.archive, ".nbt", config.keepArchived);
				// done file = just the chunk count; survival words the message in each player's language
				Queue.writeText(queue.done.resolve(job + ".txt"), result.encode());
				Queue.prune(queue.done, ".txt", 200);
			} catch (Exception e) {
				ChunkSync.LOG.error("Post-sync bookkeeping failed for {}", job, e);
			}
		});
		ChunkSync.LOG.info("Applied job {} ({} chunks)", job, count);
		broadcast(server, pl -> SurvivalSide.ok(pl, "applied", player, count));
		if (!result.skipped().isEmpty()) {
			broadcast(server, pl -> SurvivalSide.err(pl, "skipped_locked", result.skipped().size(), result.describeSkipped(pl)));
		}
	}

	private void fail(MinecraftServer server, String job, Path jobFile, SyncError error, Runnable cleanup) {
		if (cleanup != null) cleanup.run();
		current = null;
		currentName = null;
		ChunkSync.LOG.error("Job {} failed: {}", job, error.getMessage());
		broadcast(server, pl -> SurvivalSide.err(pl, "job_failed", job, Lang.t(pl, error.key, error.args)));
		if (jobFile == null) return;
		CompletableFuture.runAsync(() -> {
			try {
				if (Files.exists(jobFile)) Files.move(jobFile, queue.failed.resolve(jobFile.getFileName()), StandardCopyOption.REPLACE_EXISTING);
				Queue.writeText(queue.failed.resolve(job + ".txt"), error.encode());
			} catch (Exception e) {
				ChunkSync.LOG.error("Could not record failure for {}", job, e);
			}
		});
	}

	private static UUID parseUuid(String s) {
		try {
			return UUID.fromString(s);
		} catch (IllegalArgumentException e) {
			return new UUID(0, 0);
		}
	}

	private static void unforce(ServerLevel level, List<Long> forcedByUs) {
		for (long k : forcedByUs) level.setChunkForced(ChunkPos.getX(k), ChunkPos.getZ(k), false);
		forcedByUs.clear();
	}

	/** Every player gets the message in their own language; the log gets English. */
	private static void broadcast(MinecraftServer server, Function<ServerPlayer, Component> msg) {
		ChunkSync.LOG.info(msg.apply(null).getString());
		for (ServerPlayer p : server.getPlayerList().getPlayers()) p.sendSystemMessage(msg.apply(p));
	}
}
