package xyz.agartha.helper;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The pack's mods and which of them are switched off. A mod is off when its file ends in {@value ModSwitch#OFF}, which
 * every loader skips. Files are only renamed after the game has closed, because Windows does not allow it before.
 */
final class ModList {
	private final Updater updater;
	private final List<PackList.Entry> mods;
	/** Ids of mods. */
	private final Set<String> off = new HashSet<>();
	private final Set<String> offBefore;
	/** Which mods the running game was started without. */
	private final Set<String> offAtStart = new HashSet<>();

	private ModList(Updater updater, List<PackList.Entry> mods) {
		this.updater = updater;
		this.mods = mods;
		for (PackList.Entry mod : mods) {
			if (updater.isOff(mod.name())) off.add(mod.id());
			if (isMod(mod) && !updater.isLoaded(mod.name())) offAtStart.add(mod.id());
		}
		offBefore = Set.copyOf(off);
	}

	/** Returns null if the mods were not installed from the pack's files, so that there is nothing to switch. */
	static ModList load(Updater updater) throws IOException {
		List<PackList.Entry> mods = updater.installedMods();
		return mods.isEmpty() ? null : new ModList(updater, mods);
	}

	/** The groups, in the order of the pack. */
	List<String> groups() {
		return mods.stream().map(PackList.Entry::group).filter(group -> group != null).distinct().toList();
	}

	List<PackList.Entry> in(String group) {
		return mods.stream().filter(mod -> group.equals(mod.group())).toList();
	}

	boolean isOn(PackList.Entry mod) {
		return !off.contains(mod.id());
	}

	boolean changed() {
		return !off.equals(offBefore);
	}

	/** Switches a mod. What it needs goes on with it, and what needs it goes off with it. */
	void set(PackList.Entry mod, boolean on) {
		if (isOn(mod) == on) return;
		if (on) off.remove(mod.id());
		else off.add(mod.id());
		for (PackList.Entry other : mods) if (on ? mod.needs().contains(other.id()) : other.needs().contains(mod.id())) set(other, on);
		dropUnneededLibraries();
	}

	private void dropUnneededLibraries() {
		boolean again = true;
		while (again) {
			again = false;
			for (PackList.Entry library : mods) {
				if (library.group() != null || !isOn(library)) continue;
				List<PackList.Entry> users = mods.stream().filter(mod -> mod.needs().contains(library.id())).toList();
				if (!users.isEmpty() && users.stream().noneMatch(this::isOn)) again = off.add(library.id());
			}
		}
	}

	/** The titles of what a click on this file switches with it, without libraries. Nothing changes. */
	List<String> alsoSwitched(PackList.Entry file) {
		Set<String> now = Set.copyOf(off);
		set(file, !isOn(file));
		List<String> titles = mods.stream().filter(other -> other != file && other.group() != null && off.contains(other.id()) != now.contains(other.id()))
			.map(PackList.Entry::title).toList();
		off.clear();
		off.addAll(now);
		return titles;
	}

	/** Whether the running game differs from what is chosen for this file, because it reads mods only at its start. */
	boolean waits(PackList.Entry file) {
		return isMod(file) && off.contains(file.id()) != offAtStart.contains(file.id());
	}

	/** How many mods change with the next start of the game, without libraries. */
	int waiting() {
		return (int) mods.stream().filter(mod -> mod.group() != null && waits(mod)).count();
	}

	/** Whether the player changed resource packs or shaders, which can change while the game runs. */
	boolean packsChanged() {
		return switches().keySet().stream().anyMatch(name -> !name.endsWith(".jar"));
	}

	static boolean isMod(PackList.Entry file) {
		return file.name().endsWith(".jar");
	}

	/** What the player changed so far: file names and whether they are to be on. */
	Map<String, Boolean> switches() {
		Map<String, Boolean> switches = new HashMap<>();
		for (PackList.Entry file : mods) {
			boolean isOff = off.contains(file.id());
			if (isOff != offBefore.contains(file.id())) switches.put(file.name(), !isOff);
		}
		return switches;
	}

	/**
	 * Has mods switched as soon as the game has closed.
	 *
	 * @return resource packs and shaders to switch now: file names and whether they are to be on
	 */
	Map<String, Boolean> apply() {
		Map<String, Boolean> packs = switches();
		Map<String, Boolean> later = new HashMap<>(packs);
		packs.keySet().removeIf(name -> name.endsWith(".jar"));
		later.keySet().removeAll(packs.keySet());
		later.forEach(updater::switchAtExit);
		return packs;
	}
}
