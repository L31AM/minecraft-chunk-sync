package dev.lam.chunksync;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Survival server: players select chunks, confirm, and the chunks are written to the queue. */
public class SurvivalSide {
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
	private static final long CONFIRM_WINDOW_MS = 60_000;
	private static final int ADMIN_MAX_CHUNKS = 64;
	/** Stands in for a player when an op or the console runs /sync admin send. */
	private static final UUID CONSOLE = new UUID(0, 0);

	private static class Selection {
		ResourceKey<Level> dimension;
		final LinkedHashSet<Long> chunks = new LinkedHashSet<>();
		long confirmUntil; // 0 = not waiting for confirm
	}

	private final Config config;
	private final Queue queue;
	private final Locks locks;
	private final Map<UUID, Selection> selections = new HashMap<>();
	private final Map<UUID, Long> cooldownUntil = new HashMap<>();
	private final Map<String, UUID> waitingForCreative = new HashMap<>();
	private final Map<UUID, TickWorker> capturing = new HashMap<>();
	private int tickCount;

	public SurvivalSide(Config config, Queue queue, Locks locks) {
		this.config = config;
		this.queue = queue;
		this.locks = locks;
	}

	// ---------------------------------------------------------------- commands

	public void registerCommands(CommandDispatcher<CommandSourceStack> d) {
		d.register(Commands.literal("sync")
				.executes(this::help)
				.then(Commands.literal("help").executes(this::help))
				.then(Commands.literal("add").executes(this::add))
				.then(Commands.literal("remove").executes(this::remove))
				.then(Commands.literal("list").executes(this::list))
				.then(Commands.literal("clear").executes(this::clear))
				.then(Commands.literal("send").executes(this::send))
				.then(Commands.literal("confirm").executes(this::confirm))
				.then(Commands.literal("cancel").executes(this::cancel))
				.then(Commands.literal("admin")
						.requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
						.then(Commands.literal("send")
								.then(Commands.argument("x1", IntegerArgumentType.integer())
										.then(Commands.argument("z1", IntegerArgumentType.integer())
												.then(Commands.argument("x2", IntegerArgumentType.integer())
														.then(Commands.argument("z2", IntegerArgumentType.integer())
																.executes(this::adminSend))))))));
	}

	private int help(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = ctx.getSource().getPlayer();
		String text = Lang.t(p, "help_survival", config.maxChunks, config.maxSpan, config.maxSpan, config.cooldownSeconds);
		if (Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)).test(ctx.getSource())) {
			text += "\n" + Lang.t(p, "help_admin");
		}
		String out = text;
		ctx.getSource().sendSuccess(() -> Component.literal(out), false);
		return 1;
	}

	private ServerPlayer player(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = ctx.getSource().getPlayer();
		if (p == null) ctx.getSource().sendFailure(Component.literal(Lang.en("only_players")));
		return p;
	}

	private boolean allowedDimension(ServerPlayer p) {
		String dim = p.level().dimension().identifier().toString();
		if (config.dimensions.contains(dim)) return true;
		p.sendSystemMessage(err(p, "bad_dimension", String.join(", ", config.dimensions)));
		return false;
	}

	private int add(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx);
		if (p == null || !allowedDimension(p)) return 0;
		Selection s = selections.computeIfAbsent(p.getUUID(), k -> new Selection());
		if (s.dimension != null && !s.dimension.equals(p.level().dimension())) s.chunks.clear();
		s.dimension = p.level().dimension();
		s.confirmUntil = 0;

		long key = p.chunkPosition().pack();
		Locks.Lock lock = locks.blocking(dimId(p), ChunkPos.getX(key), ChunkPos.getZ(key), p.getUUID());
		if (lock != null) {
			p.sendSystemMessage(err(p, "locked_by", fmt(p, key), lock.name));
			return 0;
		}
		if (s.chunks.contains(key)) {
			p.sendSystemMessage(info(p, "already_selected", fmt(p, key)));
			return 0;
		}
		if (s.chunks.size() >= config.maxChunks) {
			p.sendSystemMessage(err(p, "too_many", config.maxChunks));
			return 0;
		}
		Set<Long> test = new HashSet<>(s.chunks);
		test.add(key);
		if (span(test) > config.maxSpan) {
			p.sendSystemMessage(err(p, "too_wide", config.maxSpan, config.maxSpan));
			return 0;
		}
		s.chunks.add(key);
		p.sendSystemMessage(ok(p, "added", fmt(p, key), s.chunks.size(), config.maxChunks));
		return 1;
	}

	private int remove(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx);
		if (p == null) return 0;
		Selection s = selections.get(p.getUUID());
		long key = p.chunkPosition().pack();
		if (s == null || !s.chunks.remove(key)) {
			p.sendSystemMessage(info(p, "not_selected"));
			return 0;
		}
		s.confirmUntil = 0;
		p.sendSystemMessage(ok(p, "removed", fmt(p, key), s.chunks.size()));
		return 1;
	}

	private int list(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx);
		if (p == null) return 0;
		Selection s = selections.get(p.getUUID());
		if (s == null || s.chunks.isEmpty()) {
			p.sendSystemMessage(info(p, "nothing_selected"));
			return 0;
		}
		StringJoiner j = new StringJoiner(Lang.isChinese(p) ? "、" : ", ");
		for (long k : s.chunks) j.add(fmt(p, k));
		p.sendSystemMessage(info(p, "list", s.chunks.size(), j));
		return 1;
	}

	private int clear(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx);
		if (p == null) return 0;
		selections.remove(p.getUUID());
		p.sendSystemMessage(ok(p, "cleared"));
		return 1;
	}

	private int send(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx);
		if (p == null) return 0;
		Selection s = selections.get(p.getUUID());
		if (!checkCanSend(p, s)) return 0;

		s.confirmUntil = System.currentTimeMillis() + CONFIRM_WINDOW_MS;
		int locked = 0;
		for (long k : s.chunks) if (locks.blocking(dimId(p), ChunkPos.getX(k), ChunkPos.getZ(k), p.getUUID()) != null) locked++;
		MutableComponent msg = Component.literal(Lang.t(p, "confirm_question", s.chunks.size()) + "\n")
				.withStyle(ChatFormatting.GOLD)
				.append(Component.literal(Lang.t(p, "confirm_warning") + "\n").withStyle(ChatFormatting.GRAY));
		if (locked > 0) msg.append(Component.literal(Lang.t(p, "confirm_locked", locked) + "\n").withStyle(ChatFormatting.RED));
		msg
				.append(button(Lang.t(p, "btn_confirm"), "/sync confirm", ChatFormatting.GREEN, Lang.t(p, "btn_confirm_hover")))
				.append(Component.literal("  "))
				.append(button(Lang.t(p, "btn_cancel"), "/sync cancel", ChatFormatting.RED, Lang.t(p, "btn_cancel_hover")));
		p.sendSystemMessage(msg);
		return 1;
	}

	private int cancel(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx);
		if (p == null) return 0;
		Selection s = selections.get(p.getUUID());
		if (s != null) s.confirmUntil = 0;
		p.sendSystemMessage(info(p, "cancelled"));
		return 1;
	}

	private boolean checkCanSend(ServerPlayer p, Selection s) {
		if (s == null || s.chunks.isEmpty()) {
			p.sendSystemMessage(err(p, "nothing_selected"));
			return false;
		}
		if (capturing.containsKey(p.getUUID()) || waitingForCreative.containsValue(p.getUUID())) {
			p.sendSystemMessage(err(p, "busy"));
			return false;
		}
		long cd = cooldownUntil.getOrDefault(p.getUUID(), 0L) - System.currentTimeMillis();
		if (cd > 0) {
			p.sendSystemMessage(err(p, "cooldown", cd / 1000 + 1));
			return false;
		}
		if (!p.level().dimension().equals(s.dimension)) {
			p.sendSystemMessage(err(p, "wrong_dimension"));
			return false;
		}
		ServerLevel level = p.level();
		for (long k : s.chunks) {
			if (!Slices.isReady(level, ChunkPos.getX(k), ChunkPos.getZ(k))) {
				p.sendSystemMessage(err(p, "too_far", fmt(p, k)));
				return false;
			}
		}
		return true;
	}

	private int confirm(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx);
		if (p == null) return 0;
		Selection s = selections.get(p.getUUID());
		if (s == null || s.confirmUntil < System.currentTimeMillis()) {
			p.sendSystemMessage(err(p, "no_confirm"));
			return 0;
		}
		if (!checkCanSend(p, s)) return 0;
		s.confirmUntil = 0;
		startCapture(p.level().getServer(), p.level(), p.getUUID(), p.getGameProfile().name(), new ArrayList<>(s.chunks), false);
		p.sendSystemMessage(info(p, "copying", s.chunks.size()));
		return 1;
	}

	/** /sync admin send x1 z1 x2 z2 — for ops and the server console. Copies a rectangle of chunks. */
	private int adminSend(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = ctx.getSource().getPlayer();
		int x1 = IntegerArgumentType.getInteger(ctx, "x1"), z1 = IntegerArgumentType.getInteger(ctx, "z1");
		int x2 = IntegerArgumentType.getInteger(ctx, "x2"), z2 = IntegerArgumentType.getInteger(ctx, "z2");
		List<Long> chunks = new ArrayList<>();
		for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
			for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) chunks.add(ChunkPos.pack(x, z));
		if (chunks.size() > ADMIN_MAX_CHUNKS) {
			ctx.getSource().sendFailure(err(p, "admin_too_many", ADMIN_MAX_CHUNKS));
			return 0;
		}
		if (capturing.containsKey(CONSOLE)) {
			ctx.getSource().sendFailure(err(p, "admin_busy"));
			return 0;
		}
		startCapture(ctx.getSource().getServer(), ctx.getSource().getLevel(), CONSOLE, ctx.getSource().getTextName(), chunks, true);
		ctx.getSource().sendSuccess(() -> info(p, "admin_copying", chunks.size()), true);
		return 1;
	}

	// ---------------------------------------------------------------- capture

	/** forceLoad: load the chunks first (needed when nobody is standing near them). */
	private void startCapture(MinecraftServer server, ServerLevel level, UUID uuid, String name, List<Long> chunks, boolean forceLoad) {
		String job = LocalDateTime.now().format(STAMP) + "-" + name.replaceAll("[^A-Za-z0-9_]", "_");

		CompoundTag root = new CompoundTag();
		NbtUtils.addCurrentDataVersion(root);
		root.putString("job", job);
		root.putString("player", name);
		root.putString("uuid", uuid.toString());
		root.putString("dimension", level.dimension().identifier().toString());
		ListTag chunkList = new ListTag();
		root.put("chunks", chunkList);

		List<Long> forcedByUs = new ArrayList<>();
		TickWorker worker = new TickWorker(
				() -> {
					unforce(level, forcedByUs);
					writeJob(server, uuid, job, root, chunks.size());
				},
				e -> {
					unforce(level, forcedByUs);
					capturing.remove(uuid);
					ChunkSync.LOG.error("Capture failed for {}", job, e);
					SyncError se = SyncError.of(e);
					tell(server, uuid, pl -> err(pl, "capture_failed", Lang.t(pl, se.key, se.args)));
				});
		if (forceLoad) {
			worker.add(() -> {
				for (long k : chunks) {
					if (!level.getForceLoadedChunks().contains(k)) {
						level.setChunkForced(ChunkPos.getX(k), ChunkPos.getZ(k), true);
						forcedByUs.add(k);
					}
				}
				return true;
			});
			int[] waited = {0};
			worker.add(() -> {
				for (long k : chunks) {
					if (!Slices.isReady(level, ChunkPos.getX(k), ChunkPos.getZ(k))) {
						if (++waited[0] > 20 * 30) throw new SyncError("load_timeout");
						return false;
					}
				}
				return true;
			});
		}
		for (long k : chunks) {
			int cx = ChunkPos.getX(k), cz = ChunkPos.getZ(k);
			CompoundTag chunkTag = new CompoundTag();
			chunkTag.putInt("x", cx);
			chunkTag.putInt("z", cz);
			ListTag slices = new ListTag();
			chunkTag.put("slices", slices);
			chunkList.add(chunkTag);
			for (int sy = Slices.minSectionY(level); sy <= Slices.maxSectionY(level); sy++) {
				int y = sy;
				worker.add(() -> {
					slices.add(Slices.capture(level, cx, cz, y));
					return true;
				});
			}
		}
		capturing.put(uuid, worker);
	}

	private static void unforce(ServerLevel level, List<Long> forcedByUs) {
		for (long k : forcedByUs) level.setChunkForced(ChunkPos.getX(k), ChunkPos.getZ(k), false);
		forcedByUs.clear();
	}

	private void writeJob(MinecraftServer server, UUID uuid, String job, CompoundTag root, int count) {
		CompletableFuture.runAsync(() -> {
			try {
				Queue.writeNbt(root, queue.pending.resolve(job + ".nbt"));
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}).whenComplete((v, e) -> server.execute(() -> {
			capturing.remove(uuid);
			if (e != null) {
				ChunkSync.LOG.error("Could not write job {}", job, e);
				String reason = String.valueOf(SyncError.of(e).getMessage());
				tell(server, uuid, pl -> err(pl, "write_failed", reason));
				return;
			}
			selections.remove(uuid);
			if (!CONSOLE.equals(uuid)) cooldownUntil.put(uuid, System.currentTimeMillis() + config.cooldownSeconds * 1000L);
			waitingForCreative.put(job, uuid);
			ChunkSync.LOG.info("Queued job {} ({} chunks)", job, count);
			tell(server, uuid, pl -> ok(pl, "sent", count));
		}));
	}

	// ---------------------------------------------------------------- tick

	public void tick(MinecraftServer server) {
		tickCount++;
		long budget = config.tickBudgetMs * 1_000_000L;
		for (TickWorker w : new ArrayList<>(capturing.values())) w.tick(budget / Math.max(1, capturing.size()));
		if (tickCount % 10 == 0) drawSelections(server);
		if (tickCount % 40 == 0) {
			locks.refresh();
			checkResults(server);
		}
	}

	// ---------------------------------------------------------------- borders

	private void drawSelections(MinecraftServer server) {
		for (Map.Entry<UUID, Selection> e : selections.entrySet()) {
			ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
			Selection s = e.getValue();
			if (p == null || s.chunks.isEmpty() || !p.level().dimension().equals(s.dimension)) continue;
			Set<Long> free = new HashSet<>(), lockedByOthers = new HashSet<>();
			for (long k : s.chunks) {
				boolean locked = locks.blocking(dimId(p), ChunkPos.getX(k), ChunkPos.getZ(k), p.getUUID()) != null;
				(locked ? lockedByOthers : free).add(k);
			}
			Borders.outline(p, free, Borders.SELECTED, true);
			if (!lockedByOthers.isEmpty()) Borders.outline(p, lockedByOthers, Borders.OTHER_LOCK, true);
			long here = p.chunkPosition().pack();
			if (!s.chunks.contains(here)) Borders.outline(p, Set.of(here), Borders.CURRENT, false);
		}
	}

	// ---------------------------------------------------------------- results from creative

	/** Read done/ and failed/ for jobs we sent, and tell the player. */
	private void checkResults(MinecraftServer server) {
		if (waitingForCreative.isEmpty()) return;
		for (String job : new ArrayList<>(waitingForCreative.keySet())) {
			Path done = queue.done.resolve(job + ".txt");
			Path failed = queue.failed.resolve(job + ".txt");
			try {
				if (Files.exists(done)) {
					DoneFile d = DoneFile.parse(Files.readString(done));
					UUID who = waitingForCreative.remove(job);
					tell(server, who, pl -> ok(pl, "creative_done", d.applied()));
					if (!d.skipped().isEmpty()) tell(server, who, pl -> err(pl, "skipped_locked", d.skipped().size(), d.describeSkipped(pl)));
				} else if (Files.exists(failed)) {
					SyncError se = SyncError.decode(Files.readString(failed));
					tell(server, waitingForCreative.remove(job), pl -> err(pl, "creative_failed", Lang.t(pl, se.key, se.args)));
				}
			} catch (Exception e) {
				ChunkSync.LOG.warn("Could not read result for {}", job, e);
			}
		}
	}

	// ---------------------------------------------------------------- helpers

	private static String dimId(ServerPlayer p) {
		return p.level().dimension().identifier().toString();
	}

	private static int span(Set<Long> keys) {
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		for (long k : keys) {
			minX = Math.min(minX, ChunkPos.getX(k));
			maxX = Math.max(maxX, ChunkPos.getX(k));
			minZ = Math.min(minZ, ChunkPos.getZ(k));
			maxZ = Math.max(maxZ, ChunkPos.getZ(k));
		}
		return Math.max(maxX - minX, maxZ - minZ) + 1;
	}

	private static String fmt(ServerPlayer p, long k) {
		int x = ChunkPos.getX(k), z = ChunkPos.getZ(k);
		return Lang.t(p, "chunk_fmt", x, z, x << 4, z << 4);
	}

	/** Send to a player (built in their language), or to the log for the console. */
	private static void tell(MinecraftServer server, UUID uuid, java.util.function.Function<ServerPlayer, Component> msg) {
		if (uuid == null) return;
		if (CONSOLE.equals(uuid)) {
			ChunkSync.LOG.info(msg.apply(null).getString());
			return;
		}
		ServerPlayer p = server.getPlayerList().getPlayer(uuid);
		if (p != null) p.sendSystemMessage(msg.apply(p));
	}

	private static MutableComponent button(String text, String command, ChatFormatting color, String hover) {
		return Component.literal(text).withStyle(st -> st.withColor(color).withBold(true)
				.withClickEvent(new ClickEvent.RunCommand(command))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
	}

	private static MutableComponent tag() {
		return Component.literal("[Sync] ").withStyle(ChatFormatting.DARK_GREEN);
	}

	static MutableComponent ok(ServerPlayer p, String key, Object... args) {
		return tag().append(Component.literal(Lang.t(p, key, args)).withStyle(ChatFormatting.GREEN));
	}

	static MutableComponent info(ServerPlayer p, String key, Object... args) {
		return tag().append(Component.literal(Lang.t(p, key, args)).withStyle(ChatFormatting.WHITE));
	}

	static MutableComponent err(ServerPlayer p, String key, Object... args) {
		return tag().append(Component.literal(Lang.t(p, key, args)).withStyle(ChatFormatting.RED));
	}
}
