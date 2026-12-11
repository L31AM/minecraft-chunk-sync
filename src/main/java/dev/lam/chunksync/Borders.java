package dev.lam.chunksync;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.Set;

/** Particle outlines around chunks, visible only to one player. */
public final class Borders {
	public static final DustParticleOptions SELECTED = new DustParticleOptions(0x33FF33, 2.0f);
	public static final DustParticleOptions CURRENT = new DustParticleOptions(0xFFDD33, 1.5f);
	public static final DustParticleOptions MY_LOCK = new DustParticleOptions(0x33CCFF, 2.0f);
	public static final DustParticleOptions OTHER_LOCK = new DustParticleOptions(0xFF3333, 2.0f);
	/** Only draw edges this close to the player (blocks). */
	private static final double DRAW_RANGE = 64;

	private Borders() {
	}

	/**
	 * Draw the outside border of a set of chunks: an edge is only drawn where the neighbouring
	 * chunk is NOT in the set, so touching chunks become one shape.
	 * walls = two rails (feet and above head) plus posts every 4 blocks; otherwise one rail + corner posts.
	 */
	public static void outline(ServerPlayer p, Set<Long> chunks, DustParticleOptions dust, boolean walls) {
		double y = Math.floor(p.getY()) + 0.1;
		for (long k : chunks) {
			int cx = ChunkPos.getX(k), cz = ChunkPos.getZ(k);
			int x0 = cx << 4, z0 = cz << 4;
			if (!chunks.contains(ChunkPos.pack(cx, cz - 1))) edge(p, dust, x0, z0, 1, 0, y, walls);      // north
			if (!chunks.contains(ChunkPos.pack(cx, cz + 1))) edge(p, dust, x0, z0 + 16, 1, 0, y, walls); // south
			if (!chunks.contains(ChunkPos.pack(cx - 1, cz))) edge(p, dust, x0, z0, 0, 1, y, walls);      // west
			if (!chunks.contains(ChunkPos.pack(cx + 1, cz))) edge(p, dust, x0 + 16, z0, 0, 1, y, walls); // east
		}
	}

	/** One 16-block edge starting at (x, z) going in direction (dx, dz). */
	private static void edge(ServerPlayer p, DustParticleOptions dust, int x, int z, int dx, int dz, double y, boolean walls) {
		double mx = x + dx * 8, mz = z + dz * 8;
		double distX = p.getX() - mx, distZ = p.getZ() - mz;
		if (distX * distX + distZ * distZ > DRAW_RANGE * DRAW_RANGE) return;
		ServerLevel level = p.level();
		int postEvery = walls ? 4 : 16;
		for (int i = 0; i <= 16; i++) {
			double px = x + dx * i, pz = z + dz * i;
			dot(level, p, dust, px, y, pz);
			if (walls) dot(level, p, dust, px, y + 2.5, pz);
			if (i % postEvery == 0) {
				for (double h = 0.5; h < 2.5; h += 0.5) dot(level, p, dust, px, y + h, pz);
			}
		}
	}

	private static void dot(ServerLevel level, ServerPlayer p, DustParticleOptions dust, double x, double y, double z) {
		level.sendParticles(p, dust, true, false, x, y, z, 1, 0, 0, 0, 0);
	}
}
