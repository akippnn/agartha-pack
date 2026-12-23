package xyz.agartha.helper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Renames mod files after the game has closed. A program of its own, so it uses nothing but Java itself.
 * Arguments: process id of the game, the mods folder, then for each file its name after + (on) or - (off).
 */
public final class ModSwitch {
	private static final int TRIES = 20;

	private ModSwitch() {}

	public static void main(String[] args) throws Exception {
		Optional<ProcessHandle> game = ProcessHandle.of(Long.parseLong(args[0]));
		if (game.isPresent()) game.get().onExit().get(2, TimeUnit.MINUTES);
		Path folder = Path.of(args[1]);
		for (int i = 2; i < args.length; i++) {
			String name = args[i].substring(1);
			Path on = folder.resolve(name);
			Path off = folder.resolve(name + ".disabled");
			if (!on.getParent().equals(folder)) continue;
			boolean enable = args[i].charAt(0) == '+';
			rename(enable ? off : on, enable ? on : off);
		}
	}

	/** Tries again for a while, because a virus scanner can still hold a file after the game has closed. */
	private static void rename(Path from, Path to) throws InterruptedException {
		for (int i = 0; i < TRIES && Files.exists(from) && !Files.exists(to); i++) {
			try {
				Files.move(from, to);
			} catch (IOException e) {
				Thread.sleep(500);
			}
		}
	}
}
