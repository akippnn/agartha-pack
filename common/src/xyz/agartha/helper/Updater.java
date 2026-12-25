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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the pack's mods as in the newest release. At the start of the game, before Minecraft opens, {@link #early} asks
 * for the list and, if something changes, hands the work to {@link AgarthaUpdate}, a small program in a process of its own
 * that shows a window, downloads, waits for this game to end and replaces the files with {@link ModSwitch}. While the
 * game runs, {@link #start} only looks whether a newer version has come.
 *
 * <p>{@code config/agartha-installed.json} lists what the pack installed. A file that is in it but no longer in the mods
 * folder was deleted by the player and stays away. Files that are not in it are never changed. A file that is new to the
 * pack and has {@code off} in the list is installed switched off, and only then: after that the player decides.
 *
 * <p>Nobody deletes a large part of the mods one by one. If that much is gone, the files were lost, and the player is
 * asked once for each version whether to get them back.
 *
 * <p>Version 1.3.0 left the same files in {@code agartha-downloads}: {@value #LIST}, plan.txt and done.txt. They are read
 * as before, so that a player who comes from 1.3.0 continues where its updater stopped.
 */
final class Updater {
	/** @param old the name of the file that this replaces or removes, or null for a new mod */
	private record Change(PackList.Entry mod, String action, String old) {}

	private static final Logger LOGGER = LoggerFactory.getLogger("agartha");
	private static final String LIST = "list.json";
	private static final String INCLUDED = "/agartha-files/";
	/** Voice chat and what builds on it, each after what it needs. See {@link #bringVoiceBack}. */
	private static final List<String> VOICE = List.of("plasmo-voice", "pv-addon-soundphysics");
	/** Exists once voice chat was seen switched on, so that it is brought back only once. */
	private static final String VOICE_BACK = "voice-back.txt";
	/** There from the moment voice chat is to be switched on by itself until the player has been told. */
	private static final String VOICE_NOTICE = "voice-notice.txt";
	/** The most the start of the game waits for the list. */
	private static final int EARLY_MS = 5_000;
	private static final int BACKGROUND_MS = 15_000;
	/** The classes that the update program is made of. The window is one of them and is only loaded if there is a display. */
	private static final List<String> PROGRAM = List.of("ModSwitch", "Download", "AgarthaUpdate", "UpdateUi", "UpdateText", "UpdateWindow");

	private final Path mods;
	private final Path downloads;
	private final Path state;
	private final Path helper;
	private final String loader;
	private final String version;
	private final String minecraft;
	private final boolean interrupted;
	/** The process that the update program waits for. Only tests use another one. */
	private final long gamePid;
	/** Files switched during the game that still have their old name, and whether they are on. */
	private final Map<String, Boolean> switched = new ConcurrentHashMap<>();
	private final AtomicBoolean atExit = new AtomicBoolean();
	/** Null until the pack has installed something. */
	private volatile PackList installed;
	private volatile boolean coming;
	private volatile PackList newest;
	private volatile List<Change> changes = List.of();
	/** The update program that the last call of {@link #early} started, or null. */
	private volatile Process program;

	/** @param helper the file of this mod */
	Updater(Path configDir, Path helper, String loader, String version, String minecraft) {
		this(configDir, helper, loader, version, minecraft, ProcessHandle.current().pid());
	}

	Updater(Path configDir, Path helper, String loader, String version, String minecraft, long gamePid) {
		Path config = configDir.toAbsolutePath().normalize();
		mods = config.resolveSibling("mods");
		downloads = config.resolveSibling("agartha-downloads");
		state = config.resolve("agartha-installed.json");
		this.helper = helper;
		this.loader = loader;
		this.version = version;
		this.minecraft = minecraft;
		this.gamePid = gamePid;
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

	/**
	 * Checks for an update at the start of the game and has it carried out by {@link AgarthaUpdate}. The caller ends the
	 * game at once if this returns true, because the program replaces files that the running game holds open.
	 * It takes about 5 seconds at most, and nothing when there is no internet.
	 *
	 * <p>Nothing happens, and the game starts, if the last update was skipped or failed (this start only), if the same
	 * changes are found again right after an update, or if the pack was not installed from the mods folder.
	 *
	 * @return true if the update program has been started, or still works because the player pressed Play too early
	 */
	boolean early() throws IOException {
		if (!isInModsFolder()) return false;
		if (AgarthaUpdate.isRunning(downloads)) {
			LOGGER.info("The update is not finished yet: the game ends again");
			return true;
		}
		String held = takeHold();
		if (interrupted) {
			// What is left of an interrupted update does not need to be confirmed again.
			if (held != null) {
				LOGGER.info("The last update stopped; the game starts and Agartha tries again at a later start");
				return false;
			}
			launchUpdate(heldVersion(), "Finishing the last update", -1);
			return true;
		}
		if (installed != null && !hasAny(installed)) installed = null;
		adoptUnpacked();
		noteVoice();
		PackList list = PackList.parse(Download.list(loader, PackList.MAX_LIST, EARLY_MS));
		if (!list.minecraft().equals(minecraft) || list.isOlderThan(version)) return false;
		newest = list;
		boolean ask = installed == null || isLost(list);
		changes = compare(list);
		if (changes.isEmpty()) {
			clearDownloads();
			Files.deleteIfExists(downloads.resolve(ModSwitch.NEXT));
			Files.deleteIfExists(downloads.resolve(ModSwitch.FETCH));
			return false;
		}
		if (list.version().equals(held)) {
			LOGGER.info("Not trying version {} again at this start", held);
			return false;
		}
		String plan = planText();
		// The player answers before anything happens, so this cannot end the game again and again.
		if (!ask && isRepeat(plan)) {
			LOGGER.info("The last update did not change this: the game starts without it");
			return false;
		}
		Files.createDirectories(downloads);
		List<PackList.Entry> remote = new ArrayList<>();
		for (PackList.Entry file : missing()) {
			Path part = downloads.resolve(file.name() + ".part");
			if (copyIncluded(file, part)) Files.move(part, downloads.resolve(file.name()), StandardCopyOption.REPLACE_EXISTING);
			else {
				Files.deleteIfExists(part);
				remote.add(file);
			}
		}
		StringBuilder fetch = new StringBuilder();
		for (PackList.Entry file : remote) fetch.append(file.sha512()).append('\t').append(file.size()).append('\t').append(file.name()).append('\t').append(file.url()).append('\n');
		replace(downloads.resolve(LIST), list.toJson());
		replace(downloads.resolve(ModSwitch.FETCH), fetch.toString());
		replace(downloads.resolve(ModSwitch.CHANGES), changesText());
		replace(downloads.resolve(ModSwitch.NEXT), plan);
		clearDownloads();
		launchUpdate(list.version(), summary(), ask ? Math.round(remote.stream().mapToLong(PackList.Entry::size).sum() / 1e6) : -1);
		return true;
	}

	/** Looks in the background whether a newer version has come, and downloads nothing. */
	void start() {
		if (!isInModsFolder()) return;
		Thread.ofPlatform().daemon().name("Agartha updater").start(() -> {
			try {
				if (installed != null && !hasAny(installed)) installed = null;
				adoptUnpacked();
				PackList list = PackList.parse(Download.list(loader, PackList.MAX_LIST, BACKGROUND_MS));
				if (!list.minecraft().equals(minecraft) || list.isOlderThan(version)) return;
				newest = list;
				changes = compare(list);
				coming = !changes.isEmpty() && (installed == null || isLost(list) || !isRepeat(planText()));
			} catch (IOException | RuntimeException e) {
				LOGGER.info("No update: {}", e.toString());
			}
		});
	}

	/** Whether a newer version has been found while the game runs. It comes with the next start. */
	boolean updateComing() {
		return coming;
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
		return parts.isEmpty() ? "a new version of the Agartha mod" : String.join(", ", parts);
	}

	/** Every change by the name of its mod, for the update program to show. */
	private String changesText() {
		StringBuilder text = new StringBuilder();
		for (String heading : List.of("New", "Updated", "Switched on", "Switched off", "Removed")) {
			changes.stream().filter(change -> heading(change).equals(heading)).sorted(Comparator.comparing(change -> change.mod.title(), String.CASE_INSENSITIVE_ORDER))
				.forEach(change -> {
					String why = change.old == null && change.action.equals(ModSwitch.TURN_OFF) ? change.mod.why() + " (switched off at first)" : change.mod.why();
					text.append(heading).append('\t').append(oneLine(change.mod.title())).append('\t').append(oneLine(why)).append('\n');
				});
		}
		return text.toString();
	}

	private static String heading(Change change) {
		if (change.action.equals(ModSwitch.REMOVE)) return "Removed";
		if (change.old == null) return "New";
		if (!change.mod.name().equals(change.old)) return "Updated";
		return switch (change.action) {
			case ModSwitch.TURN_ON -> "Switched on";
			case ModSwitch.TURN_OFF -> "Switched off";
			default -> "Updated";
		};
	}

	private static String oneLine(String text) {
		return text == null ? "" : text.replaceAll("\\p{Cntrl}+", " ");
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
		Boolean on = switched.get(name);
		if (on != null) return !on;
		Path folder = ModSwitch.folder(mods, name);
		return !Files.exists(folder.resolve(name)) && Files.exists(folder.resolve(name + ModSwitch.OFF));
	}

	/** Has a file count as on or off from now on. {@link #renameSwitched} makes it last. */
	void switchNow(String name, boolean on) {
		switched.put(name, on);
	}

	/**
	 * Renames the files from {@link #switchNow}. Windows does not allow it while the game has a file open. Those stay as
	 * they are until the next call or the end of the game.
	 */
	void renameSwitched() {
		for (Map.Entry<String, Boolean> change : Map.copyOf(switched).entrySet()) {
			Path folder = ModSwitch.folder(mods, change.getKey());
			Path on = folder.resolve(change.getKey());
			Path off = folder.resolve(change.getKey() + ModSwitch.OFF);
			Path from = change.getValue() ? off : on;
			Path to = change.getValue() ? on : off;
			try {
				if (Files.exists(from) && !Files.exists(to)) Files.move(from, to);
				switched.remove(change.getKey(), change.getValue());
			} catch (IOException e) {
				if (atExit.compareAndSet(false, true)) Runtime.getRuntime().addShutdownHook(new Thread(this::switchAfterExit, "Agartha switches"));
			}
		}
	}

	private void switchAfterExit() {
		if (switched.isEmpty()) return;
		try {
			launch(switched.entrySet().stream().map(change -> (change.getValue() ? "+" : "-") + change.getKey()).toList());
		} catch (IOException e) {
			LOGGER.warn("Could not switch the files", e);
		}
	}

	/**
	 * Starts a small program that waits until this game has closed and then switches these files and carries out the plan.
	 * It runs from a copy, because this mod's own file can be among those that it replaces.
	 *
	 * @param switches file names after + or -
	 */
	void launch(List<String> switches) throws IOException {
		Path program = copyProgram();
		List<String> command = command(program, ModSwitch.class.getName(), "-Xmx32m");
		command.add(Long.toString(gamePid));
		command.add(mods.toString());
		command.add(downloads.toString());
		command.addAll(switches);
		for (String change : switches) switched.remove(change.substring(1));
		new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
	}

	/** @param megabytes of the download if the player is asked before it, or -1 */
	private void launchUpdate(String forVersion, String summary, long megabytes) throws IOException {
		Path folder = copyProgram();
		List<String> command = command(folder, AgarthaUpdate.class.getName(), "-Xmx64m");
		command.addAll(List.of(Long.toString(gamePid), mods.toString(), downloads.toString(), forVersion, summary, Long.toString(megabytes)));
		program = new ProcessBuilder(command).redirectErrorStream(true)
			.redirectOutput(ProcessBuilder.Redirect.appendTo(downloads.resolve("update.log").toFile())).start();
		LOGGER.info("Updating Agartha ({}): the game ends now and the update program takes over", summary);
	}

	/** The program started by the last {@link #early}, or null. */
	Process program() {
		return program;
	}

	private List<String> command(Path classes, String main, String memory) {
		List<String> command = new ArrayList<>();
		command.add(ProcessHandle.current().info().command().orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", "java").toString()));
		command.add(memory);
		if (System.getProperty("os.name", "").startsWith("Mac")) command.add("-Xdock:name=Agartha");
		// Only tests set these. Minecraft sets java.awt.headless for itself, and with it the window could not open.
		if (System.getProperty("agartha.test.list") != null) command.add("-Dagartha.test.list=" + System.getProperty("agartha.test.list"));
		if (Boolean.getBoolean("agartha.test.headless")) command.add("-Djava.awt.headless=true");
		command.addAll(List.of("-cp", classes.toString(), main));
		return command;
	}

	/** Copies the classes of the update program to a folder outside the mods folder. */
	private Path copyProgram() throws IOException {
		Path folder = downloads.resolve("program");
		Path target = folder.resolve(ModSwitch.class.getPackageName().replace('.', '/'));
		Files.createDirectories(target);
		for (String name : PROGRAM) {
			try (InputStream in = Updater.class.getResourceAsStream(name + ".class")) {
				if (in == null) throw new IOException(name + " is missing");
				Files.copy(in, target.resolve(name + ".class"), StandardCopyOption.REPLACE_EXISTING);
			}
		}
		return folder;
	}

	/**
	 * Whether every step of the plan was already in the plan that finished last, so that the update ran and did not
	 * change this. Starting it again would only end the game again and again.
	 */
	private boolean isRepeat(String plan) throws IOException {
		Path last = downloads.resolve(ModSwitch.LAST);
		return Files.exists(last) && Set.copyOf(Files.readAllLines(last)).containsAll(plan.lines().toList());
	}

	/** Reads and removes the note that the last update stopped. Returns its version, or null if there is none. */
	private String takeHold() throws IOException {
		Path hold = downloads.resolve(ModSwitch.HOLD);
		if (!Files.exists(hold)) return null;
		String held = Files.readString(hold, StandardCharsets.UTF_8).trim();
		Files.delete(hold);
		return held;
	}

	/** The version of the list that belongs to the plan that is left over. */
	private String heldVersion() {
		try {
			return PackList.parse(Files.readString(downloads.resolve(LIST))).version();
		} catch (IOException e) {
			return "0.0";
		}
	}

	private boolean isInModsFolder() {
		try {
			return helper != null && Files.isRegularFile(helper) && Files.isSameFile(helper.toAbsolutePath().getParent(), mods);
		} catch (IOException e) {
			return false;
		}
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

	/** Whether a mod of the list is there. Resource packs do not count: they stay when a player empties the mods folder. */
	private boolean hasAny(PackList list) throws IOException {
		for (PackList.Entry mod : list.files()) {
			if (!isMod(mod)) continue;
			Path file = present(mod.name());
			if (file != null && ModSwitch.matches(file, mod.sha512())) return true;
		}
		return false;
	}

	private static boolean isMod(PackList.Entry file) {
		return file.name().endsWith(".jar") && !file.id().equals(PackList.HELPER);
	}

	/** Whether more than a third of the installed mods is gone and the player has not declined to get them back. */
	private boolean isLost(PackList list) throws IOException {
		if (installed == null) return false;
		Path declined = downloads.resolve(ModSwitch.DECLINED);
		if (Files.exists(declined) && Files.readString(declined).trim().equals(list.version())) return false;
		List<PackList.Entry> mods = installed.files().stream().filter(mod -> isMod(mod) && list.find(mod.id()) != null).toList();
		long gone = 0;
		for (PackList.Entry mod : mods) if (present(mod.name()) == null && !isPlaced(list.find(mod.id()))) gone++;
		return gone * 3 > mods.size();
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
		boolean lost = isLost(list);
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
			if (file == null && before != null) {
				if (!lost || !isMod(mod)) continue;
				// It stays in the list of what is installed, so that it counts as deleted if the player declines.
				before = null;
			}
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
		bringVoiceBack(list, on);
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

	/**
	 * Switches voice chat on again, once. Players were asked to switch it off in 1.4.2, where its icons crashed the game.
	 * Voice chat that was deleted stays away, and a part stays off if something else that it needs is off.
	 */
	private void bringVoiceBack(PackList list, Map<String, Boolean> on) {
		if (installed == null || Files.exists(downloads.resolve(VOICE_BACK))) return;
		for (String id : VOICE) {
			PackList.Entry mod = list.find(id);
			if (mod == null || installed.find(id) == null || !on.containsKey(id)) continue;
			if (!mod.needs().stream().allMatch(need -> list.find(need) == null || on.getOrDefault(need, false))) continue;
			if (!on.put(id, true) && id.equals(VOICE.getFirst())) {
				try {
					Files.createDirectories(downloads);
					Files.writeString(downloads.resolve(VOICE_NOTICE), "");
				} catch (IOException e) {
					LOGGER.warn("The player will not be told that voice chat is on again", e);
				}
			}
		}
	}

	/** Returns true once after voice chat was switched on by itself, as soon as it is on. */
	boolean takeVoiceNotice() {
		try {
			return Files.exists(downloads.resolve(VOICE_BACK)) && Files.deleteIfExists(downloads.resolve(VOICE_NOTICE));
		} catch (IOException e) {
			LOGGER.warn("Could not note that the player knows about voice chat", e);
			return false;
		}
	}

	/** Leaves voice chat to the player from the first start on at which it is switched on. */
	private void noteVoice() throws IOException {
		PackList.Entry voice = installed == null ? null : installed.find(VOICE.getFirst());
		if (voice == null || present(voice.name()) == null || isOff(voice.name())) return;
		Files.createDirectories(downloads);
		Path note = downloads.resolve(VOICE_BACK);
		if (!Files.exists(note)) Files.createFile(note);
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

	/** The plan for {@link ModSwitch}: one line for each change. */
	private String planText() {
		StringBuilder plan = new StringBuilder();
		for (Change change : changes) {
			plan.append(change.action).append('\t').append(change.mod.sha512()).append('\t').append(change.mod.name()).append('\t')
				.append(change.old == null ? "" : change.old).append('\n');
		}
		return plan.toString();
	}

	/**
	 * Notes what the last update installed. If it was interrupted, that is only what is in the mods folder. A finished
	 * plan stays as {@value ModSwitch#LAST}, so that the same plan is not run twice in a row.
	 */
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
		if (!interrupted) Files.move(plan, downloads.resolve(ModSwitch.LAST), StandardCopyOption.REPLACE_EXISTING);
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
