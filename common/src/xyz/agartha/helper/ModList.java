package xyz.agartha.helper;

import java.io.IOException;
import java.util.ArrayList;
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

	private ModList(Updater updater, List<PackList.Entry> mods) {
		this.updater = updater;
		this.mods = mods;
		for (PackList.Entry mod : mods) if (updater.isOff(mod.name())) off.add(mod.id());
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

	/** Whether any of a group's files is a mod. The game reads mods only at its start, resource packs and shaders at any time. */
	boolean needsRestart(String group) {
		return in(group).stream().anyMatch(ModList::isMod);
	}

	/** Whether what the player changed so far only counts after a restart. */
	boolean needsRestart() {
		return mods.stream().anyMatch(mod -> isMod(mod) && off.contains(mod.id()) != offBefore.contains(mod.id()));
	}

	private static boolean isMod(PackList.Entry file) {
		return file.name().endsWith(".jar");
	}

	/** Switches everything while the game runs. Only for changes without {@link #needsRestart()}. */
	void applyNow() {
		Map<String, Boolean> switches = new HashMap<>();
		for (PackList.Entry file : mods) {
			boolean isOff = off.contains(file.id());
			if (isOff != offBefore.contains(file.id())) switches.put(file.name(), !isOff);
		}
		ResourcePacks.change(updater, switches);
	}

	/** Has the files renamed as soon as the game has closed. */
	void applyAfterExit() throws IOException {
		List<String> switches = new ArrayList<>();
		for (PackList.Entry mod : mods) {
			boolean isOff = off.contains(mod.id());
			if (isOff != offBefore.contains(mod.id())) switches.add((isOff ? "-" : "+") + mod.name());
		}
		updater.launch(switches);
	}
}
