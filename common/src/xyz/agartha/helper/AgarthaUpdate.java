package xyz.agartha.helper;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

/**
 * The program that updates the pack while the game is not running. {@link Updater} starts it from a copy outside the
 * mods folder and then ends the game, so that no file is in use. It does not know Minecraft, a mod loader or Gson, and
 * it never starts the game again: the launch arguments hold the player's login, which nothing here touches.
 *
 * <p>Arguments: process id of the game, the mods folder, the download folder, the version of the list, a summary such
 * as "2 new mods", and the size in megabytes of the download if the player is to be asked before it (-1 if not).
 * It downloads what {@value ModSwitch#FETCH} lists, with the same checks as the game would make. Only when all of it is
 * there, {@value ModSwitch#NEXT} becomes {@value ModSwitch#PLAN}. After that it waits for the game to end and lets
 * {@link ModSwitch} carry out the plan, which can be started again after any interruption.
 *
 * <p>Whatever stops an update, from the player's Skip to a failed checksum, leaves {@value ModSwitch#HOLD}, so that the
 * game starts at the next start instead of asking again.
 */
public final class AgarthaUpdate {
	private static final String LOCK = "update.lock";
	/** Held while files can change, and free again before the last message, because the player presses Play then. */
	private static FileChannel lock;

	private AgarthaUpdate() {}

	/** Whether an update program works in this folder now. The system frees the lock if the program is killed. */
	static boolean isRunning(Path downloads) throws IOException {
		if (!Files.exists(downloads.resolve(LOCK))) return false;
		try (FileChannel channel = openLock(downloads)) {
			return channel.tryLock() == null;
		}
	}

	private static FileChannel openLock(Path downloads) throws IOException {
		return FileChannel.open(downloads.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
	}

	private static void finish(UpdateUi ui, String message, boolean good) {
		try {
			if (lock != null) lock.close();
		} catch (IOException e) {
			e.printStackTrace();
		}
		ui.finish(message, good);
	}

	public static void main(String[] args) {
		try {
			lock = openLock(Path.of(args[2]));
			if (lock.tryLock() == null) return;
		} catch (IOException e) {
			e.printStackTrace();
			return;
		}
		UpdateUi ui = UpdateUi.open();
		try {
			run(ui, Long.parseLong(args[0]), Path.of(args[1]), Path.of(args[2]), args[3], args[4], Long.parseLong(args[5]));
		} catch (Throwable e) {
			e.printStackTrace();
			finish(ui, "Agartha could not be updated. The game starts normally the next time you press Play.", false);
		}
		System.exit(0);
	}

	private static void run(UpdateUi ui, long pid, Path mods, Path downloads, String version, String summary, long askMegabytes) throws Exception {
		List<String[]> fetch = read(downloads.resolve(ModSwitch.FETCH), 4);
		ui.changes(read(downloads.resolve(ModSwitch.CHANGES), 3));
		boolean planned = false;
		try {
			if (askMegabytes >= 0) {
				ui.title("Agartha mods");
				boolean yes = ui.ask(fetch.isEmpty() ? "Install the Agartha mods?" : "Download the Agartha mods? " + askMegabytes + " MB",
					fetch.isEmpty() ? "Install" : "Download", "Not now");
				if (!yes) {
					Files.writeString(downloads.resolve(ModSwitch.DECLINED), version, StandardCharsets.UTF_8);
					stop(downloads, version);
					finish(ui, "Nothing was changed. Press Play in your launcher again.", true);
					return;
				}
			}
			ui.title("Updating Agartha: " + summary);
			download(ui, mods, downloads, fetch);
			Path next = downloads.resolve(ModSwitch.NEXT);
			if (Files.exists(next)) Files.move(next, downloads.resolve(ModSwitch.PLAN), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			planned = true;
			ui.status("Waiting for Minecraft to close");
			ModSwitch.waitFor(pid);
			ui.status("Installing");
			if (ModSwitch.apply(mods, downloads, List.of())) {
				finish(ui, "Agartha is up to date. Press Play in your launcher again.", true);
			} else {
				stop(downloads, version);
				finish(ui, "Some files could not be replaced yet. Press Play in your launcher. Agartha tries again later.", false);
			}
		} catch (CancellationException e) {
			stop(downloads, version);
			finish(ui, "Skipped. Nothing was changed. Press Play in your launcher again.", true);
		} catch (Exception e) {
			e.printStackTrace();
			stop(downloads, version);
			finish(ui, planned ? "Agartha could not finish the update. Press Play in your launcher. Agartha tries again later."
				: "Agartha could not be updated, because a file did not download correctly. Nothing was changed. Press Play in your launcher.", false);
		}
	}

	/** Downloads each file that is not already there with the right checksum, here or, after an interruption, installed. */
	private static void download(UpdateUi ui, Path mods, Path downloads, List<String[]> fetch) throws IOException {
		long total = 0;
		List<String[]> todo = new ArrayList<>();
		for (String[] file : fetch) {
			Path folder = ModSwitch.folder(mods, file[2]);
			if (ModSwitch.isRight(downloads.resolve(file[2]), file[0]) || ModSwitch.isRight(folder.resolve(file[2]), file[0])
				|| ModSwitch.isRight(folder.resolve(file[2] + ModSwitch.OFF), file[0])) continue;
			todo.add(file);
			total += Long.parseLong(file[1]);
		}
		if (todo.isEmpty()) return;
		ui.status("Downloading");
		ui.skippable(true);
		long[] done = {0};
		long all = total;
		ui.progress(0, all);
		for (String[] file : todo) {
			if (!ModSwitch.isInside(downloads, file[2])) throw new IOException("bad file name");
			Path part = downloads.resolve(file[2] + ".part");
			Download.file(file[3], file[2], Long.parseLong(file[1]), file[0], part, count -> {
				if (ui.skipped()) throw new CancellationException();
				ui.progress(done[0] += count, all);
			});
			Files.move(part, downloads.resolve(file[2]), StandardCopyOption.REPLACE_EXISTING);
		}
		ui.skippable(false);
	}

	/** The lines of a file that have this many parts, or nothing if there is no such file. */
	private static List<String[]> read(Path file, int count) throws IOException {
		List<String[]> result = new ArrayList<>();
		if (!Files.exists(file)) return result;
		for (String line : Files.readAllLines(file)) {
			String[] parts = line.split("\t", -1);
			if (parts.length == count) result.add(parts);
		}
		return result;
	}

	/** Leaves the note for the next start, and drops a plan that was never released. */
	private static void stop(Path downloads, String version) throws IOException {
		Files.deleteIfExists(downloads.resolve(ModSwitch.NEXT));
		Files.writeString(downloads.resolve(ModSwitch.HOLD), version, StandardCharsets.UTF_8);
	}
}
