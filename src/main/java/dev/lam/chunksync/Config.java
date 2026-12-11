package dev.lam.chunksync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** config/chunksync.json. Written with defaults on first start. */
public class Config {
	/** "survival" (select and send) or "creative" (receive and apply). */
	public String role = "survival";
	/** Folder shared by both servers. Relative paths are resolved from the server folder. */
	public String queueDir = "../sync-queue";
	public int maxChunks = 16;
	/** Selection must fit inside maxSpan x maxSpan chunks. */
	public int maxSpan = 4;
	public int cooldownSeconds = 60;
	/** How many chunks one player can lock on the creative server. */
	public int maxLocksPerPlayer = 16;
	/** Dimensions where syncing and locking are allowed. "*" = every dimension. */
	public List<String> dimensions = List.of("*");
	/** Milliseconds of work per server tick, so the server never freezes. */
	public int tickBudgetMs = 15;
	/** How many applied jobs to keep in queueDir/archive. */
	public int keepArchived = 20;
	/** How many undo snapshots the creative server keeps. */
	public int keepUndo = 10;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public static Config load(Path file) {
		try {
			if (Files.exists(file)) {
				Config c = GSON.fromJson(Files.readString(file), Config.class);
				if (c != null) return c;
			}
			Config c = new Config();
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(c));
			return c;
		} catch (IOException e) {
			ChunkSync.LOG.error("Could not read {}, using defaults", file, e);
			return new Config();
		}
	}

	public boolean allowsDimension(String id) {
		return dimensions.contains("*") || dimensions.contains(id);
	}

	public boolean isCreative() {
		return "creative".equalsIgnoreCase(role);
	}
}
