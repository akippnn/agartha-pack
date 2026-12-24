package xyz.agartha.helper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the pack's mods as in the newest release. It compares and downloads in the background, to a folder of its own.
 * {@link ModSwitch} moves the files to the mods folder after the game has closed.
 *
 * <p>{@code config/agartha-installed.json} lists what the pack installed. A file that is in it but no longer in the mods
 * folder was deleted by the player and stays away. Files that are not in it are never changed. A file that is new to the
 * pack and has {@code off} in the list is installed switched off, and only then: after that the player decides.
 */
final class Updater {
	enum Status { CHECKING, CURRENT, OFFERED, LOADING, READY, FAILED }

	/** @param old the name of the file that this replaces or removes, or null for a new mod */
	private record Change(PackList.Entry mod, String action, String old) {}

	private static final Logger LOGGER = LoggerFactory.getLogger("agartha");
	private static final String LIST = "list.json";
	private static final String INCLUDED = "/agartha-files/";

	private final Path mods;
	private final Path downloads;
	private final Path state;
	private final Path helper;
	private final String loader;
	private final String version;
	private final String minecraft;
	private final boolean interrupted;
	/** Null until the pack has installed something. */
	private volatile PackList installed;
	private volatile Status status = Status.CHECKING;
	private volatile boolean first;
	private volatile boolean asked;
	private volatile boolean launched;
	private volatile long loaded;
	private volatile long total;
	private volatile PackList newest;
	private volatile List<Change> changes = List.of();

	/** @param helper the file of this mod */
	Updater(Path configDir, Path helper, String loader, String version, String minecraft) {
		Path config = configDir.toAbsolutePath().normalize();
		mods = config.resolveSibling("mods");
		downloads = config.resolveSibling("agartha-downloads");
		state = config.resolve("agartha-installed.json");
		this.helper = helper;
		this.loader = loader;
		this.version = version;
		this.minecraft = minecraft;
		interrupted = Files.exists(downloads.resolve(ModSwitch.PLAN));
		try {
			if (Files.exists(state)) installed = PackList.parse(Files.readString(state));
		} catch (IOException e) {
			LOGGER.warn("Could not read the list of installed mods", e);
		}
		try {
			if (interrupted || Files.exists(downloads.resolve(ModSwitch.DONE))) finishLast();
		} catch (IOException e) {
			LOGGER.warn("Could not read what the last update did", e);
		}
	}

	/** Checks for a newer version in the background. */
	void start() {
		if (!isInModsFolder()) {
			status = Status.CURRENT;
			return;
		}
		first = installed == null && !interrupted;
		// What is left of an interrupted update does not need to be confirmed again.
		if (interrupted) Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {
				if (!launched && Files.exists(downloads.resolve(ModSwitch.PLAN))) launch(List.of());
			} catch (IOException e) {
				LOGGER.warn("Could not finish the last update", e);
			}
		}));
		inBackground(this::check);
	}

	Status status() {
		return status;
	}

	/** Whether the pack's mods are still to be installed, so that the player is asked before the download. */
	boolean isFirst() {
		return first;
	}

	/** Size of the download in megabytes. */
	long megabytes() {
		return Math.max(1, Math.round(total / 1e6));
	}

	long loadedMegabytes() {
		return Math.round(loaded / 1e6);
	}

	float progress() {
		return total == 0 ? 0 : Math.min(1, (float) loaded / total);
	}

	/** What the update changes, such as "2 new mods, 1 updated mod". */
	String summary() {
		int added = 0;
		int updated = 0;
		int removed = 0;
		for (Change change : changes) {
			if (change.mod.id().equals(PackList.HELPER) || change.action.equals(ModSwitch.TURN_ON) && change.mod.name().equals(change.old)) continue;
			if (change.action.equals(ModSwitch.REMOVE)) removed++;
			else if (change.old == null) added++;
			else updated++;
		}
		List<String> parts = new ArrayList<>();
		if (added > 0) parts.add(count(added, "new"));
		if (updated > 0) parts.add(count(updated, "updated"));
		if (removed > 0) parts.add(count(removed, "removed"));
		return parts.isEmpty() ? "A new version of the Agartha mod" : String.join(", ", parts);
	}

	private static String count(int count, String what) {
		return count + " " + what + (count == 1 ? " mod" : " mods");
	}

	/** The pack's files, switched on or off, without this mod itself. Empty if the pack's files are not used here. */
	List<PackList.Entry> installedMods() throws IOException {
		if (!isInModsFolder()) return List.of();
		PackList list = installed != null ? installed : included();
		return list == null ? List.of() : list.files().stream().filter(mod -> present(mod.name()) != null).toList();
	}

	/** Returns the file if it is switched on, the switched-off file if there is one, or else null. */
	Path present(String name) {
		Path folder = ModSwitch.folder(mods, name);
		Path on = folder.resolve(name);
		if (Files.isRegularFile(on)) return on;
		Path off = folder.resolve(name + ModSwitch.OFF);
		return Files.isRegularFile(off) ? off : null;
	}

	boolean isOff(String name) {
		Path folder = ModSwitch.folder(mods, name);
		return !Files.exists(folder.resolve(name)) && Files.exists(folder.resolve(name + ModSwitch.OFF));
	}

	/** Starts the download that the player was offered. */
	void download() {
		if (status != Status.OFFERED && status != Status.FAILED) return;
		asked = true;
		status = Status.LOADING;
		inBackground(this::load);
	}

	/** Has the update carried out as soon as the game has closed. The caller closes it. */
	void apply() throws IOException {
		writePlan();
		launch(List.of());
	}

	/**
	 * Starts a small program that waits until this game has closed and then switches these files and carries out the plan.
	 * It runs from a copy, because this mod's own file can be among those that it replaces.
	 *
	 * @param switches file names after + or -
	 */
	void launch(List<String> switches) throws IOException {
		Path program = downloads.resolve("program");
		Path file = program.resolve(ModSwitch.class.getName().replace('.', '/') + ".class");
		Files.createDirectories(file.getParent());
		try (InputStream in = ModSwitch.class.getResourceAsStream("ModSwitch.class")) {
			if (in == null) throw new IOException("ModSwitch is missing");
			Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
		}
		List<String> command = new ArrayList<>();
		command.add(ProcessHandle.current().info().command().orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", "java").toString()));
		command.addAll(List.of("-Xmx32m", "-cp", program.toString(), ModSwitch.class.getName(), Long.toString(ProcessHandle.current().pid()), mods.toString(), downloads.toString()));
		command.addAll(switches);
		new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		launched = true;
	}

	private boolean isInModsFolder() {
		try {
			return helper != null && Files.isRegularFile(helper) && Files.isSameFile(helper.toAbsolutePath().getParent(), mods);
		} catch (IOException e) {
			return false;
		}
	}

	private interface Work {
		void run() throws IOException;
	}

	private void inBackground(Work work) {
		Thread.ofPlatform().daemon().name("Agartha updater").start(() -> {
			try {
				work.run();
			} catch (IOException | RuntimeException e) {
				LOGGER.info("No update: {}", e.toString());
				status = asked ? Status.FAILED : Status.CURRENT;
			}
		});
	}

	private void check() throws IOException {
		if (installed != null && !interrupted && !hasAny(installed)) installed = null;
		if (installed != null || !interrupted) adoptUnpacked();
		first = installed == null && !interrupted;

		PackList list = Download.list(loader);
		if (!list.minecraft().equals(minecraft) || list.isOlderThan(version)) {
			status = Status.CURRENT;
			return;
		}
		newest = list;
		changes = compare(list);
		if (changes.isEmpty()) {
			if (interrupted) Files.deleteIfExists(downloads.resolve(ModSwitch.PLAN));
			clearDownloads();
			status = Status.CURRENT;
			return;
		}
		loaded = 0;
		total = downloadSize(missing());
		if (first) {
			status = Status.OFFERED;
			return;
		}
		status = Status.LOADING;
		load();
	}

	/**
	 * Notes the mods of players who unpacked them by hand. If the pack installed nothing before, what is missing was left
	 * out on purpose, except for the mods that are not in our downloads.
	 */
	private void adoptUnpacked() throws IOException {
		PackList list = included();
		if (list == null || !hasAny(list)) return;
		List<PackList.Entry> files = new ArrayList<>();
		if (installed != null) {
			for (PackList.Entry before : installed.files()) {
				PackList.Entry mod = list.find(before.id());
				files.add(mod != null && present(before.name()) == null && isPlaced(mod) ? mod : before);
			}
		}
		for (PackList.Entry mod : list.files()) {
			if (installed == null ? present(mod.name()) != null || mod.download() == null : installed.find(mod.id()) == null && isPlaced(mod)) files.add(mod);
		}
		save(new PackList(list.version(), list.minecraft(), files));
	}

	private boolean hasAny(PackList list) throws IOException {
		for (PackList.Entry mod : list.files()) {
			Path file = present(mod.name());
			if (file != null && ModSwitch.matches(file, mod.sha512())) return true;
		}
		return false;
	}

	/** The list inside this mod, or null in a build without one. */
	private static PackList included() throws IOException {
		try (InputStream in = Updater.class.getResourceAsStream("/agartha-mods.json")) {
			return in == null ? null : PackList.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
	}

	/** Returns what has to change to get from the installed files to the list. */
	private List<Change> compare(PackList list) throws IOException {
		List<Change> result = new ArrayList<>();
		List<PackList.Entry> known = new ArrayList<>();
		Map<String, Boolean> on = new HashMap<>();
		for (PackList.Entry mod : list.files()) {
			if (mod.id().equals(PackList.HELPER)) {
				if (list.isNewerThan(version)) result.add(new Change(mod, ModSwitch.FOLLOW, helper.getFileName().toString()));
				continue;
			}
			PackList.Entry before = installed == null ? null : installed.find(mod.id());
			// After unpacking a newer version by hand, the files have the names from the list already.
			if (before != null && present(before.name()) == null && isPlaced(mod)) before = mod;
			Path file = present(before == null ? mod.name() : before.name());
			if (before != null) known.add(before);
			if (file == null && before != null) continue;
			on.put(mod.id(), file == null ? !mod.startsOff() : !file.toString().endsWith(ModSwitch.OFF));
			if (file == null) {
				// Only here, where the pack never installed the file: the player's own choice is never overridden.
				result.add(new Change(mod, mod.startsOff() ? ModSwitch.TURN_OFF : ModSwitch.FOLLOW, null));
			} else if (before == null) {
				if (ModSwitch.matches(file, mod.sha512())) known.add(mod);
				else LOGGER.info("Left {} alone, because the pack did not install it", mod.name());
			} else if (!before.name().equals(mod.name()) || !ModSwitch.matches(file, mod.sha512())) {
				result.add(new Change(mod, ModSwitch.FOLLOW, before.name()));
			} else {
				known.set(known.size() - 1, mod);
			}
		}
		result = switched(list, result, on);
		// Libraries first: if the update stops halfway, older mods run with a newer library, but not the other way round.
		result.sort(Comparator.comparing(change -> change.mod.group() != null));
		if (installed != null) {
			for (PackList.Entry before : installed.files()) {
				if (list.find(before.id()) != null) continue;
				Path file = present(before.name());
				if (file == null || !ModSwitch.matches(file, before.sha512())) continue;
				known.add(before);
				result.add(new Change(before, ModSwitch.REMOVE, before.name()));
			}
		}
		if (!known.isEmpty()) save(new PackList(list.version(), list.minecraft(), known));
		return result;
	}

	/**
	 * Keeps the game able to start when mods need something new. A library that is off goes on with the first mod that
	 * needs it, and a mod goes off if it now needs one that the player deleted or switched off.
	 *
	 * @param on whether each mod that is there is on; changes with the result
	 */
	private List<Change> switched(PackList list, List<Change> changes, Map<String, Boolean> on) {
		Map<String, Boolean> before = Map.copyOf(on);
		Set<String> added = new HashSet<>();
		for (Change change : changes) if (change.old == null) added.add(change.mod.id());
		boolean again = true;
		while (again) {
			again = false;
			for (Change change : changes) {
				PackList.Entry mod = change.mod;
				PackList.Entry old = installed == null ? null : installed.find(mod.id());
				if (!on.getOrDefault(mod.id(), false)) continue;
				for (String id : mod.needs()) {
					PackList.Entry need = list.find(id);
					if (need == null || old != null && old.needs().contains(id) || on.getOrDefault(id, false)) continue;
					boolean canTurnOn = on.containsKey(id) && need.group() == null;
					on.put(canTurnOn ? id : mod.id(), canTurnOn);
					again = true;
					if (!canTurnOn) break;
				}
			}
		}
		for (again = true; again; ) {
			again = false;
			for (String id : added) {
				if (list.find(id).group() != null || !on.get(id)) continue;
				List<PackList.Entry> users = list.files().stream().filter(mod -> mod.needs().contains(id)).toList();
				if (users.isEmpty() || users.stream().anyMatch(mod -> on.getOrDefault(mod.id(), false))) continue;
				on.put(id, false);
				again = true;
			}
		}
		List<Change> result = new ArrayList<>();
		Set<String> changed = new HashSet<>();
		for (Change change : changes) {
			String id = change.mod.id();
			changed.add(id);
			boolean same = !on.containsKey(id) || on.get(id).equals(before.get(id));
			result.add(same ? change : new Change(change.mod, on.get(id) ? ModSwitch.TURN_ON : ModSwitch.TURN_OFF, change.old));
		}
		for (PackList.Entry mod : list.files())
			if (!changed.contains(mod.id()) && on.containsKey(mod.id()) && !on.get(mod.id()).equals(before.get(mod.id())))
				result.add(new Change(mod, ModSwitch.TURN_ON, mod.name()));
		return result;
	}

	/** The files that are neither in the mods folder nor downloaded yet. */
	private List<PackList.Entry> missing() throws IOException {
		List<PackList.Entry> result = new ArrayList<>();
		for (Change change : changes) {
			Path file = downloads.resolve(change.mod.name());
			if (change.action.equals(ModSwitch.REMOVE) || isPlaced(change.mod) || Files.exists(file) && ModSwitch.matches(file, change.mod.sha512())) continue;
			result.add(change.mod);
		}
		return result;
	}

	private boolean isPlaced(PackList.Entry mod) throws IOException {
		Path file = present(mod.name());
		return file != null && ModSwitch.matches(file, mod.sha512());
	}

	private void load() throws IOException {
		List<PackList.Entry> missing = missing();
		loaded = 0;
		total = downloadSize(missing);
		Files.createDirectories(downloads);
		for (PackList.Entry file : missing) {
			Path part = downloads.resolve(file.name() + ".part");
			if (!copyIncluded(file, part)) Download.file(file, part, count -> loaded += count);
			Files.move(part, downloads.resolve(file.name()), StandardCopyOption.REPLACE_EXISTING);
		}
		if (interrupted) writePlan();
		clearDownloads();
		status = Status.READY;
	}

	/** Size of the files that are not inside this mod. */
	private static long downloadSize(List<PackList.Entry> files) {
		return files.stream().filter(file -> Updater.class.getResource(INCLUDED + file.name()) == null).mapToLong(PackList.Entry::size).sum();
	}

	/** Copies the file from inside this mod. Returns false if this mod does not have it, or has another version of it. */
	private static boolean copyIncluded(PackList.Entry file, Path target) throws IOException {
		try (InputStream in = Updater.class.getResourceAsStream(INCLUDED + file.name())) {
			if (in == null) return false;
			Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
		}
		return ModSwitch.matches(target, file.sha512());
	}

	/** Deletes downloads that no change needs any more. */
	private void clearDownloads() throws IOException {
		if (!Files.isDirectory(downloads)) return;
		Set<String> needed = new HashSet<>();
		for (Change change : changes) needed.add(change.mod.name());
		try (var files = Files.newDirectoryStream(downloads, "*.{jar,zip,part}")) {
			for (Path file : files) if (!needed.contains(file.getFileName().toString())) Files.deleteIfExists(file);
		}
	}

	private void writePlan() throws IOException {
		StringBuilder plan = new StringBuilder();
		for (Change change : changes) {
			plan.append(change.action).append('\t').append(change.mod.sha512()).append('\t').append(change.mod.name()).append('\t')
				.append(change.old == null ? "" : change.old).append('\n');
		}
		replace(downloads.resolve(LIST), newest.toJson());
		replace(downloads.resolve(ModSwitch.PLAN), plan.toString());
	}

	/** Notes what the last update installed. If it was interrupted, that is only what is in the mods folder. */
	private void finishLast() throws IOException {
		Path plan = downloads.resolve(interrupted ? ModSwitch.PLAN : ModSwitch.DONE);
		PackList list = PackList.parse(Files.readString(downloads.resolve(LIST)));
		Set<String> planned = new HashSet<>();
		Set<String> removed = new HashSet<>();
		for (String line : Files.readAllLines(plan)) {
			String[] parts = line.split("\t", -1);
			if (parts.length == 4) (parts[0].equals(ModSwitch.REMOVE) ? removed : planned).add(parts[2]);
		}
		List<PackList.Entry> files = new ArrayList<>();
		for (PackList.Entry mod : list.files()) {
			if (mod.id().equals(PackList.HELPER)) continue;
			PackList.Entry before = installed == null ? null : installed.find(mod.id());
			if (planned.contains(mod.name()) && (!interrupted || isUpdated(mod, before))) files.add(mod);
			else if (before != null) files.add(before);
		}
		if (installed != null) {
			for (PackList.Entry before : installed.files())
				if (list.find(before.id()) == null && (!removed.contains(before.name()) || present(before.name()) != null)) files.add(before);
		}
		if (!files.isEmpty()) save(new PackList(list.version(), list.minecraft(), files));
		if (!interrupted) Files.deleteIfExists(plan);
	}

	/** Whether the new file is in place and the old one is gone. */
	private boolean isUpdated(PackList.Entry mod, PackList.Entry before) {
		return present(mod.name()) != null && (before == null || before.name().equals(mod.name()) || present(before.name()) == null);
	}

	private void save(PackList list) throws IOException {
		if (list.equals(installed)) return;
		Files.createDirectories(state.getParent());
		replace(state, list.toJson());
		installed = list;
	}

	private static void replace(Path file, String text) throws IOException {
		Path part = file.resolveSibling(file.getFileName() + ".new");
		Files.writeString(part, text);
		Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
	}
}
