package dev.lam.chunksync.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.List;

/** Minecraft 26.4 version: StructureTemplate is now built through static factories. */
public final class TemplateCompat {
	private TemplateCompat() {
	}

	public static StructureTemplate fromWorld(ServerLevel level, BlockPos origin, Vec3i size) {
		return StructureTemplate.createFromWorld(level, origin, size, "chunksync", true, List.of());
	}

	public static StructureTemplate load(HolderGetter<Block> blocks, CompoundTag tag) {
		return StructureTemplate.load(blocks, tag);
	}
}
