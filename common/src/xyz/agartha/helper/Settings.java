package xyz.agartha.helper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Settings of other mods that the pack starts with, so that each effect comes from one mod only. A file is written once,
 * before its mod runs for the first time, and only if there is none: what a player has set always stays.
 */
final class Settings {
	private static final String INSIDE = "/agartha-settings/";
	/** Paths below the config folder. */
	private static final List<String> FILES = List.of("effectual.json", "particular-common.toml", "smoothswapping.json",
		"subtle_effects/blocks.toml", "subtle_effects/entities.toml", "subtle_effects/environment.toml", "subtle_effects/general.toml",
		"visuality.json");

	private Settings() {}

	static void writeMissing(Path config) throws IOException {
		for (String name : FILES) {
			Path file = config.resolve(name);
			if (Files.exists(file)) continue;
			Files.createDirectories(file.getParent());
			try (InputStream in = Settings.class.getResourceAsStream(INSIDE + name)) {
				if (in != null) Files.copy(in, file);
			}
		}
	}
}
