package dev.lam.chunksync.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.List;

/** Minecraft 26.3 version of the structure-template calls. */
public final class TemplateCompat {
	private TemplateCompat() {
	}

	public static StructureTemplate fromWorld(ServerLevel level, BlockPos origin, Vec3i size) {
		StructureTemplate t = new StructureTemplate();
		t.fillFromWorld(level, origin, size, true, List.of());
		return t;
	}

	public static StructureTemplate load(HolderGetter<Block> blocks, CompoundTag tag) {
		StructureTemplate t = new StructureTemplate();
		t.load(blocks, tag);
		return t;
	}
}
