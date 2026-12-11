package dev.lam.chunksync;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The shared folder between the two servers.
 *
 * <pre>
 * pending/   survival drops finished jobs here (written as .tmp, then renamed)
 * working/   creative moves a job here while applying it
 * archive/   applied jobs (only the newest keepArchived are kept)
 * done/      &lt;job&gt;.txt  = success message, read by survival to tell the player
 * failed/    &lt;job&gt;.txt  = error message (+ the job file, for debugging)
 * </pre>
 */
public final class Queue {
	public final Path root, pending, working, archive, done, failed;

	public Queue(Path root) {
		this.root = root.toAbsolutePath().normalize();
		this.pending = this.root.resolve("pending");
		this.working = this.root.resolve("working");
		this.archive = this.root.resolve("archive");
		this.done = this.root.resolve("done");
		this.failed = this.root.resolve("failed");
	}

	public void createDirs() throws IOException {
		for (Path p : List.of(pending, working, archive, done, failed)) Files.createDirectories(p);
	}

	public static void writeNbt(CompoundTag tag, Path target) throws IOException {
		Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
		NbtIo.writeCompressed(tag, tmp);
		Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	public static CompoundTag readNbt(Path file) throws IOException {
		return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
	}

	public static void writeText(Path file, String text) throws IOException {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(tmp, text, StandardCharsets.UTF_8);
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	public Optional<Path> oldestPending() throws IOException {
		try (Stream<Path> s = Files.list(pending)) {
			return s.filter(p -> p.toString().endsWith(".nbt")).min(Comparator.comparing(Path::getFileName));
		}
	}

	/** Keep only the newest `keep` files with this ending in a folder. */
	public static void prune(Path dir, String ending, int keep) {
		try (Stream<Path> s = Files.list(dir)) {
			List<Path> files = s.filter(p -> p.toString().endsWith(ending))
					.sorted(Comparator.comparing(Path::getFileName).reversed()).toList();
			for (int i = keep; i < files.size(); i++) Files.deleteIfExists(files.get(i));
		} catch (IOException e) {
			ChunkSync.LOG.warn("Could not prune {}", dir, e);
		}
	}

	public static String jobName(Path file) {
		String n = file.getFileName().toString();
		return n.endsWith(".nbt") ? n.substring(0, n.length() - 4) : n;
	}
}
