package dev.lam.chunksync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Chunk locks, stored in &lt;queueDir&gt;/locks.json.
 * Only the creative server writes the file; survival reads it (reloading when it changes)
 * so players are warned as soon as they select a locked chunk.
 */
public class Locks {
	public static class Lock {
		public String dim;
		public int x, z;
		public String owner; // player UUID
		public String name;  // player name when locked
		public String time;
	}

	private static class FileData {
		List<Lock> locks = new ArrayList<>();
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path file;
	private final Map<String, Lock> byKey = new HashMap<>();
	private FileTime loadedAt;

	public Locks(Path queueRoot) {
		this.file = queueRoot.resolve("locks.json");
	}

	private static String key(String dim, int x, int z) {
		return dim + "|" + x + "|" + z;
	}

	/** Reload from disk if the file changed since last time. */
	public synchronized void refresh() {
		try {
			if (!Files.exists(file)) {
				byKey.clear();
				loadedAt = null;
				return;
			}
			FileTime t = Files.getLastModifiedTime(file);
			if (t.equals(loadedAt)) return;
			FileData d = GSON.fromJson(Files.readString(file), FileData.class);
			byKey.clear();
			if (d != null && d.locks != null) for (Lock l : d.locks) byKey.put(key(l.dim, l.x, l.z), l);
			loadedAt = t;
		} catch (Exception e) {
			ChunkSync.LOG.warn("Could not read {}", file, e);
		}
	}

	private synchronized void save() {
		try {
			FileData d = new FileData();
			d.locks = new ArrayList<>(byKey.values());
			d.locks.sort(Comparator.comparing((Lock l) -> l.name).thenComparingInt(l -> l.x).thenComparingInt(l -> l.z));
			Queue.writeText(file, GSON.toJson(d));
			loadedAt = Files.getLastModifiedTime(file);
		} catch (Exception e) {
			ChunkSync.LOG.error("Could not write {}", file, e);
		}
	}

	public synchronized Lock get(String dim, int x, int z) {
		return byKey.get(key(dim, x, z));
	}

	/** The lock on this chunk if it belongs to someone other than `who`, else null. */
	public synchronized Lock blocking(String dim, int x, int z, UUID who) {
		Lock l = get(dim, x, z);
		return l != null && !l.owner.equals(String.valueOf(who)) ? l : null;
	}

	public synchronized List<Lock> ownedBy(UUID who) {
		List<Lock> out = new ArrayList<>();
		for (Lock l : byKey.values()) if (l.owner.equals(who.toString())) out.add(l);
		return out;
	}

	public synchronized Collection<Lock> all() {
		return new ArrayList<>(byKey.values());
	}

	public synchronized void lock(String dim, int x, int z, UUID owner, String name) {
		Lock l = new Lock();
		l.dim = dim;
		l.x = x;
		l.z = z;
		l.owner = owner.toString();
		l.name = name;
		l.time = LocalDateTime.now().withNano(0).toString();
		byKey.put(key(dim, x, z), l);
		save();
	}

	public synchronized void unlock(String dim, int x, int z) {
		if (byKey.remove(key(dim, x, z)) != null) save();
	}
}
