package dev.lam.chunksync;

import com.mojang.datafixers.DataFixer;
import dev.lam.chunksync.compat.TemplateCompat;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityProcessor;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything that touches Minecraft's world code lives here, so a new Minecraft version
 * usually means fixing only this file.
 *
 * A "slice" is one 16x16x16 chunk section, stored as a vanilla structure template
 * (the same format structure blocks use). Templates carry a DataVersion, so a newer
 * Minecraft can upgrade them with its own DataFixer.
 */
public final class Slices {
	/** No neighbour updates (torches don't pop, sand doesn't fall), no item drops. */
	static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
	private static final Vec3i SIZE = new Vec3i(16, 16, 16);

	private Slices() {
	}

	public static int currentDataVersion() {
		return SharedConstants.getCurrentVersion().dataVersion().version();
	}

	public static int minSectionY(ServerLevel level) {
		return level.getMinSectionY();
	}

	public static int maxSectionY(ServerLevel level) {
		return level.getMaxSectionY();
	}

	private static BlockPos origin(int cx, int cz, int sy) {
		return new BlockPos(cx << 4, sy << 4, cz << 4);
	}

	private static AABB box(BlockPos o) {
		return new AABB(o.getX(), o.getY(), o.getZ(), o.getX() + 16, o.getY() + 16, o.getZ() + 16);
	}

	private static AABB column(ServerLevel level, int cx, int cz) {
		return new AABB(cx << 4, level.getMinY(), cz << 4, (cx << 4) + 16, level.getMaxY() + 1, (cz << 4) + 16);
	}

	private static boolean inside(BlockPos p, BlockPos o) {
		return p.getX() >= o.getX() && p.getX() < o.getX() + 16
				&& p.getY() >= o.getY() && p.getY() < o.getY() + 16
				&& p.getZ() >= o.getZ() && p.getZ() < o.getZ() + 16;
	}

	/** Players are never copied or removed. The ender dragon neither: the End tracks its own dragon fight. */
	private static boolean notPlayer(Entity e) {
		return !(e instanceof Player) && !(e instanceof EnderDragon) && !(e instanceof EnderDragonPart);
	}

	public static boolean isReady(ServerLevel level, int cx, int cz) {
		return level.getChunkSource().hasChunk(cx, cz)
				&& level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(cx, cz));
	}

	/** Copy one section (blocks, block entities, entities except players) into a tag. */
	public static CompoundTag capture(ServerLevel level, int cx, int cz, int sy) {
		BlockPos o = origin(cx, cz, sy);
		CompoundTag out = new CompoundTag();
		out.putInt("sy", sy);

		LevelChunk chunk = level.getChunk(cx, cz);
		LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sy));
		List<Entity> roots = rootEntities(level, o);
		if (section.hasOnlyAir() && roots.isEmpty()) {
			out.putBoolean("empty", true);
			return out;
		}

		StructureTemplate template = TemplateCompat.fromWorld(level, o, SIZE);
		CompoundTag t = template.save(new CompoundTag());
		t.put(StructureTemplate.ENTITIES_TAG, saveEntities(roots, o));
		out.put("t", t);
		return out;
	}

	/**
	 * Entities that belong to this slice: not riding anything, and standing inside it
	 * (an entity whose hitbox crosses a border is still copied only once). Riders come
	 * along inside their vehicle's data.
	 */
	private static List<Entity> rootEntities(ServerLevel level, BlockPos o) {
		return level.getEntitiesOfClass(Entity.class, box(o),
				e -> notPlayer(e) && !e.isPassenger() && inside(e.blockPosition(), o));
	}

	/**
	 * Save entities in the structure template's entity format, but with their riders.
	 * The template's own entity copy skips riders (Entity.save refuses passengers), so we
	 * do it here. Players are never saved, so a vehicle a player sits in is copied without them.
	 */
	private static ListTag saveEntities(List<Entity> roots, BlockPos o) {
		ListTag list = new ListTag();
		for (Entity e : roots) {
			TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, e.registryAccess());
			if (!e.save(output)) continue;
			ListTag pos = new ListTag();
			pos.add(DoubleTag.valueOf(e.getX() - o.getX()));
			pos.add(DoubleTag.valueOf(e.getY() - o.getY()));
			pos.add(DoubleTag.valueOf(e.getZ() - o.getZ()));
			BlockPos b = e.blockPosition().subtract(o);
			ListTag blockPos = new ListTag();
			blockPos.add(IntTag.valueOf(b.getX()));
			blockPos.add(IntTag.valueOf(b.getY()));
			blockPos.add(IntTag.valueOf(b.getZ()));
			CompoundTag info = new CompoundTag();
			info.put(StructureTemplate.ENTITY_TAG_POS, pos);
			info.put(StructureTemplate.ENTITY_TAG_BLOCKPOS, blockPos);
			info.put(StructureTemplate.ENTITY_TAG_NBT, output.buildResult());
			list.add(info);
		}
		return list;
	}

	/** Spawn the slice's saved entities, riders included. Positions are absolute (same coordinates on both servers). */
	private static void placeEntities(ServerLevel level, CompoundTag t) {
		ListTag all = t.getListOrEmpty(StructureTemplate.ENTITIES_TAG);
		for (int i = 0; i < all.size(); i++) {
			CompoundTag nbt = all.getCompoundOrEmpty(i).getCompoundOrEmpty(StructureTemplate.ENTITY_TAG_NBT).copy();
			if (nbt.getStringOr("id", "").equals("minecraft:ender_dragon")) continue;
			stripUuids(nbt);
			try {
				Entity e = EntityType.loadEntityRecursive(
						TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), nbt),
						level, EntitySpawnReason.STRUCTURE, EntityProcessor.NOP);
				if (e != null) level.addFreshEntityWithPassengers(e);
			} catch (RuntimeException ex) {
				ChunkSync.LOG.warn("ChunkSync: could not place entity {}", nbt.getStringOr("id", "?"), ex);
			}
		}
	}

	/** Like vanilla structures: drop UUIDs (of riders too) so copies never clash with an existing entity. */
	private static void stripUuids(CompoundTag nbt) {
		nbt.remove("UUID");
		ListTag riders = nbt.getListOrEmpty("Passengers");
		for (int i = 0; i < riders.size(); i++) {
			stripUuids(riders.getCompoundOrEmpty(i));
		}
	}

	/** Remove every non-player entity standing in this chunk column. Returns how many. */
	public static int removeEntities(ServerLevel level, int cx, int cz) {
		List<Entity> list = new ArrayList<>(level.getEntitiesOfClass(Entity.class, column(level, cx, cz),
				e -> notPlayer(e) && e.chunkPosition().x() == cx && e.chunkPosition().z() == cz));
		for (Entity e : list) {
			if (!e.isRemoved()) e.discard();
		}
		return list.size();
	}

	/** Empty out chests, barrels... in this section so replacing them doesn't drop items. */
	private static void clearContainers(ServerLevel level, BlockPos o) {
		LevelChunk chunk = level.getChunk(o.getX() >> 4, o.getZ() >> 4);
		for (BlockPos p : new ArrayList<>(chunk.getBlockEntitiesPos())) {
			if (inside(p, o)) {
				BlockEntity be = level.getBlockEntity(p);
				if (be instanceof Clearable c) c.clearContent();
			}
		}
	}

	/** Write one captured section back into the world. */
	public static void place(ServerLevel level, DataFixer fixer, int cx, int cz, CompoundTag slice) {
		int sy = slice.getIntOr("sy", Integer.MIN_VALUE);
		if (sy < level.getMinSectionY() || sy > level.getMaxSectionY()) return; // world heights differ
		BlockPos o = origin(cx, cz, sy);
		clearContainers(level, o);

		if (slice.getBooleanOr("empty", false)) {
			LevelChunkSection section = level.getChunk(cx, cz).getSection(level.getSectionIndexFromSectionY(sy));
			if (section.hasOnlyAir()) return;
			BlockState air = Blocks.AIR.defaultBlockState();
			BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
			for (int y = 0; y < 16; y++)
				for (int z = 0; z < 16; z++)
					for (int x = 0; x < 16; x++) {
						p.set(o.getX() + x, o.getY() + y, o.getZ() + z);
						if (!level.getBlockState(p).isAir()) level.setBlock(p, air, FLAGS);
					}
			return;
		}

		CompoundTag t = slice.getCompoundOrEmpty("t");
		int now = currentDataVersion();
		int from = NbtUtils.getDataVersion(t, now);
		if (from < now) t = DataFixTypes.STRUCTURE.update(fixer, t, from, now);

		StructureTemplate template = TemplateCompat.load(level.holderLookup(Registries.BLOCK), t);
		StructurePlaceSettings settings = new StructurePlaceSettings()
				.setIgnoreEntities(true) // placed below, with their riders
				.setKnownShape(true)
				.setFinalizeEntities(false)
				.setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING);
		template.placeInWorld(level, o, o, settings, RandomSource.create(), FLAGS);
		placeEntities(level, t);
	}
}
