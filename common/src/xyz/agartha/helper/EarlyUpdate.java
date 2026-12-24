package xyz.agartha.helper;

import java.io.IOException;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The start of the game's check for an update, the same on every mod loader. A loader calls {@link #run} as early as it
 * can for an ordinary mod file: Fabric before Minecraft's main class, NeoForge in the constructor of the mod.
 */
public final class EarlyUpdate {
	private static final Logger LOGGER = LoggerFactory.getLogger("agartha");

	private static final int EXIT_MS = 5_000;

	private EarlyUpdate() {}

	/**
	 * Checks for an update. If there is one, the update program takes over and this ends the game with exit code 0, so
	 * that a launcher shows no crash. Otherwise, or after any error, it returns and the game starts as usual.
	 *
	 * @param jar the file of this mod, or null if it was not loaded from a file
	 */
	public static void run(Path configDir, Path jar, String loader, String version, String minecraft) {
		try {
			Settings.writeMissing(configDir);
		} catch (IOException e) {
			LOGGER.warn("Could not write the first settings", e);
		}
		boolean handedOver;
		try {
			handedOver = new Updater(configDir, jar, loader, version, minecraft).early();
		} catch (Exception | LinkageError e) {
			LOGGER.info("The game starts without an update: {}", e.toString());
			return;
		}
		if (!handedOver) return;
		// On NeoForge other mods load at the same time, and one of them could keep the exit from finishing.
		Thread halt = new Thread(() -> {
			try {
				Thread.sleep(EXIT_MS);
			} catch (InterruptedException e) {
				// Then now.
			}
			Runtime.getRuntime().halt(0);
		}, "Agartha exit");
		halt.setDaemon(true);
		halt.start();
		Runtime.getRuntime().exit(0);
	}
}
