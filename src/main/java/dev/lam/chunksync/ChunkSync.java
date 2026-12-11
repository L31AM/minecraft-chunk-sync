package dev.lam.chunksync;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

public class ChunkSync implements ModInitializer {
	public static final Logger LOG = LoggerFactory.getLogger("ChunkSync");

	@Override
	public void onInitialize() {
		Config config = Config.load(FabricLoader.getInstance().getConfigDir().resolve("chunksync.json"));
		Path dir = Path.of(config.queueDir);
		if (!dir.isAbsolute()) dir = FabricLoader.getInstance().getGameDir().resolve(dir);
		Queue queue = new Queue(dir);
		try {
			queue.createDirs();
		} catch (Exception e) {
			LOG.error("Cannot create queue folder {} - ChunkSync is disabled", queue.root, e);
			return;
		}

		Locks locks = new Locks(queue.root);
		locks.refresh();

		if (config.isCreative()) {
			CreativeSide side = new CreativeSide(config, queue, locks);
			CommandRegistrationCallback.EVENT.register((d, reg, env) -> side.registerCommands(d));
			ServerLifecycleEvents.SERVER_STARTED.register(side::onServerStarted);
			ServerTickEvents.END_SERVER_TICK.register(side::tick);
		} else {
			SurvivalSide side = new SurvivalSide(config, queue, locks);
			CommandRegistrationCallback.EVENT.register((d, reg, env) -> side.registerCommands(d));
			ServerTickEvents.END_SERVER_TICK.register(side::tick);
		}
		LOG.info("ChunkSync ready as {} - queue folder: {}", config.isCreative() ? "creative" : "survival", queue.root);
	}
}
