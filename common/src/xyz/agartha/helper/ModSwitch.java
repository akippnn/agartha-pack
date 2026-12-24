package xyz.agartha.helper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/**
 * Renames and replaces mod files after the game has closed. A program of its own, so it uses nothing but Java itself
 * and has no other classes, not even inner ones.
 * Arguments: process id of the game, the mods folder, the download folder, then for each file to switch its name after
 * + (on) or - (off). After that it carries out {@value #PLAN} in the download folder, if there is one.
 *
 * <p>Each line of the plan has four parts with tabs between them: what to do, the SHA-512, the new file and the old
 * file, which can be empty. A plan can be started again at any point. It is renamed to {@value #DONE} once all of it is
 * done.
 */
public final class ModSwitch {
	static final String OFF = ".disabled";
	static final String PLAN = "plan.txt";
	static final String DONE = "done.txt";
	/** Install the new file, switched on or off like the old one. */
	static final String FOLLOW = "follow";
	static final String TURN_ON = "on";
	/** Install the new file switched off, also if it has no old file. */
	static final String TURN_OFF = "off";
	static final String REMOVE = "remove";
	private static final int TRIES = 20;

	private ModSwitch() {}

	/** The folder for a file of the pack: the mods folder, or the one beside it for resource packs or for shaders. */
	static Path folder(Path mods, String name) {
		if (name.endsWith(".jar")) return mods;
		return mods.resolveSibling(name.startsWith("Agartha-shader-") ? "shaderpacks" : "resourcepacks");
	}

	public static void main(String[] args) throws Exception {
		Optional<ProcessHandle> game = ProcessHandle.of(Long.parseLong(args[0]));
		if (game.isPresent()) game.get().onExit().get(2, TimeUnit.MINUTES);
		Path mods = Path.of(args[1]);
		Path downloads = Path.of(args[2]);
		for (int i = 3; i < args.length; i++) {
			String name = args[i].substring(1);
			if (!isInside(mods, name)) continue;
			Path on = folder(mods, name).resolve(name);
			Path off = folder(mods, name).resolve(name + OFF);
			boolean enable = args[i].charAt(0) == '+';
			Path from = enable ? off : on;
			Path to = enable ? on : off;
			if (Files.exists(from) && !Files.exists(to)) retry(() -> Files.move(from, to));
		}
		Path plan = downloads.resolve(PLAN);
		if (Files.exists(plan) && update(mods, downloads, Files.readAllLines(plan)))
			Files.move(plan, downloads.resolve(DONE), StandardCopyOption.REPLACE_EXISTING);
	}

	private static boolean update(Path mods, Path downloads, List<String> plan) throws InterruptedException {
		boolean done = true;
		for (String line : plan) {
			String[] parts = line.split("\t", -1);
			try {
				done &= parts.length == 4 && (parts[0].equals(REMOVE) ? remove(mods, parts[1], parts[3]) : install(mods, downloads, parts));
			} catch (IOException e) {
				done = false;
			}
		}
		return done;
	}

	private static boolean remove(Path allMods, String sha512, String name) throws IOException, InterruptedException {
		Path mods = folder(allMods, name);
		if (!isInside(mods, name)) return false;
		boolean done = true;
		for (Path file : List.of(mods.resolve(name), mods.resolve(name + OFF)))
			if (Files.exists(file) && matches(file, sha512)) done &= retry(() -> Files.deleteIfExists(file));
		return done;
	}

	/** The old file stays until the new one is in place. If this stops in between, the loaders use the newer of the two. */
	private static boolean install(Path allMods, Path downloads, String[] parts) throws IOException, InterruptedException {
		String sha512 = parts[1];
		String name = parts[2];
		String old = parts[3].isEmpty() ? name : parts[3];
		Path mods = folder(allMods, name);
		if (!isInside(mods, name) || !isInside(downloads, name) || !isInside(mods, old) || !folder(allMods, old).equals(mods)) return false;
		Files.createDirectories(mods);
		boolean disable = parts[0].equals(TURN_OFF) || parts[0].equals(FOLLOW) && (isOff(mods, old) || isOff(mods, name));
		Path target = mods.resolve(disable ? name + OFF : name);
		Path other = mods.resolve(disable ? name : name + OFF);
		Path download = downloads.resolve(name);
		if (!isRight(target, sha512)) {
			Path from = isRight(download, sha512) ? download : other;
			if (!isRight(from, sha512) || !retry(() -> move(from, target, sha512))) return false;
		}
		boolean done = true;
		for (Path file : List.of(other, mods.resolve(old), mods.resolve(old + OFF)))
			if (!file.equals(target) && (!file.equals(other) || old.equals(name) || isRight(file, sha512))) done &= retry(() -> Files.deleteIfExists(file));
		return done;
	}

	private static boolean isOff(Path mods, String name) {
		return !Files.exists(mods.resolve(name)) && Files.exists(mods.resolve(name + OFF));
	}

	/** The file appears complete or not at all, also if the download folder is on another disk. */
	private static Path move(Path from, Path to, String sha512) throws IOException {
		try {
			return Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Path copy = to.resolveSibling(to.getFileName() + ".part");
			Files.copy(from, copy, StandardCopyOption.REPLACE_EXISTING);
			if (!matches(copy, sha512)) throw new IOException("the copy is not complete");
			return Files.move(copy, to, StandardCopyOption.ATOMIC_MOVE);
		}
	}

	/** Tries again for a while, because a virus scanner can still hold a file after the game has closed. */
	private static boolean retry(Callable<?> step) throws InterruptedException {
		for (int i = 0; i < TRIES; i++) {
			try {
				step.call();
				return true;
			} catch (Exception e) {
				Thread.sleep(500);
			}
		}
		return false;
	}

	/** Whether this is the name of a file directly in the folder, not a path that leads out of it. */
	static boolean isInside(Path folder, String name) {
		if (name.isBlank() || name.equals(".") || name.equals("..") || name.matches(".*[/\\\\:\\p{Cntrl}].*")) return false;
		return folder.normalize().equals(folder.resolve(name).normalize().getParent());
	}

	private static boolean isRight(Path file, String sha512) throws IOException {
		return Files.isRegularFile(file) && matches(file, sha512);
	}

	static boolean matches(Path file, String sha512) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-512");
			byte[] buffer = new byte[1 << 16];
			for (int count; (count = in.read(buffer)) >= 0; ) digest.update(buffer, 0, count);
			return HexFormat.of().formatHex(digest.digest()).equals(sha512);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
