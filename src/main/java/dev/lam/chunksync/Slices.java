package dev.lam.chunksync;

import com.mojang.datafixers.DataFixer;
import dev.lam.chunksync.compat.TemplateCompat;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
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
		boolean hasEntities = !level.getEntitiesOfClass(Entity.class, box(o),
				e -> notPlayer(e) && inside(e.blockPosition(), o)).isEmpty();
		if (section.hasOnlyAir() && !hasEntities) {
			out.putBoolean("empty", true);
			return out;
		}

		StructureTemplate template = TemplateCompat.fromWorld(level, o, SIZE);
		CompoundTag t = template.save(new CompoundTag());
		keepOwnEntities(t);
		out.put("t", t);
		return out;
	}

	/**
	 * fillFromWorld grabs every entity whose hitbox touches the box, so an entity on a border
	 * would be copied twice. Keep only entities whose block position is inside this slice.
	 */
	private static void keepOwnEntities(CompoundTag t) {
		ListTag all = t.getListOrEmpty(StructureTemplate.ENTITIES_TAG);
		ListTag kept = new ListTag();
		for (int i = 0; i < all.size(); i++) {
			CompoundTag e = all.getCompoundOrEmpty(i);
			ListTag bp = e.getListOrEmpty(StructureTemplate.ENTITY_TAG_BLOCKPOS);
			int x = bp.getIntOr(0, -1), y = bp.getIntOr(1, -1), z = bp.getIntOr(2, -1);
			String id = e.getCompoundOrEmpty(StructureTemplate.ENTITY_TAG_NBT).getStringOr("id", "");
			if (id.equals("minecraft:ender_dragon")) continue;
			if (x >= 0 && x < 16 && y >= 0 && y < 16 && z >= 0 && z < 16) {
				kept.add(e);
			}
		}
		t.put(StructureTemplate.ENTITIES_TAG, kept);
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
				.setIgnoreEntities(false)
				.setKnownShape(true)
				.setFinalizeEntities(false)
				.setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING);
		template.placeInWorld(level, o, o, settings, RandomSource.create(), FLAGS);
	}
}
