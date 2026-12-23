package xyz.agartha.helper;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The pack's mods and which of them are switched off. A mod is off when its file ends in {@value #OFF}, which every
 * loader skips. Files are only renamed after the game has closed, because Windows does not allow it before.
 */
final class ModList {
	static final String OFF = ".disabled";

	/** @param group null for libraries, which are on while a mod needs them */
	record Entry(String file, String title, String why, String group, List<String> needs) {}

	private record Pack(String helper, List<Entry> mods) {}

	private final Path folder;
	private final String helper;
	private final List<Entry> mods = new ArrayList<>();
	private final Set<String> off = new HashSet<>();
	private final Set<String> offBefore;

	private ModList(Path folder, Pack pack) {
		this.folder = folder;
		helper = pack.helper;
		for (Entry mod : pack.mods) {
			boolean isOff = !Files.exists(folder.resolve(mod.file));
			// Files the player removed can't be switched.
			if (isOff && !Files.exists(folder.resolve(mod.file + OFF))) continue;
			mods.add(mod);
			if (isOff) off.add(mod.file);
		}
		offBefore = Set.copyOf(off);
	}

	/** Returns null if the mods were not installed from the pack's files, so that there is nothing to switch. */
	static ModList load(Path folder) throws IOException {
		try (InputStream in = ModList.class.getResourceAsStream("/agartha-mods.json")) {
			if (in == null) return null;
			ModList list = new ModList(folder, new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Pack.class));
			return list.mods.isEmpty() || !Files.exists(folder.resolve(list.helper)) ? null : list;
		}
	}

	/** The groups, in the order of the pack. */
	List<String> groups() {
		return mods.stream().map(Entry::group).filter(group -> group != null).distinct().toList();
	}

	List<Entry> in(String group) {
		return mods.stream().filter(mod -> group.equals(mod.group)).toList();
	}

	boolean isOn(Entry mod) {
		return !off.contains(mod.file);
	}

	boolean changed() {
		return !off.equals(offBefore);
	}

	/** Switches a mod. What it needs goes on with it, and what needs it goes off with it. */
	void set(Entry mod, boolean on) {
		if (isOn(mod) == on) return;
		if (on) off.remove(mod.file);
		else off.add(mod.file);
		for (Entry other : mods) if (on ? mod.needs.contains(other.file) : other.needs.contains(mod.file)) set(other, on);
		dropUnneededLibraries();
	}

	private void dropUnneededLibraries() {
		boolean again = true;
		while (again) {
			again = false;
			for (Entry library : mods) {
				if (library.group != null || !isOn(library)) continue;
				List<Entry> users = mods.stream().filter(mod -> mod.needs.contains(library.file)).toList();
				if (!users.isEmpty() && users.stream().noneMatch(this::isOn)) again = off.add(library.file);
			}
		}
	}

	/** Starts a small program that waits until this game has closed and then renames the files. */
	void applyAfterExit() throws IOException {
		List<String> command = new ArrayList<>();
		command.add(ProcessHandle.current().info().command().orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", "java").toString()));
		command.addAll(List.of("-Xmx32m", "-cp", folder.resolve(helper).toString(), ModSwitch.class.getName(), Long.toString(ProcessHandle.current().pid()), folder.toString()));
		for (Entry mod : mods) {
			boolean isOff = off.contains(mod.file);
			if (isOff != offBefore.contains(mod.file)) command.add((isOff ? "-" : "+") + mod.file);
		}
		new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
	}
}
