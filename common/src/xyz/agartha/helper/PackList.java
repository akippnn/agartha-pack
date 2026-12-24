package xyz.agartha.helper;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The files of one version of the pack. The same form is used for the list of the newest release, the list inside this
 * mod and the list of what is installed.
 *
 * @param files everything, after {@link #parse}
 * @param packs resource packs and shaders in a published list, or else null. They are apart from the mods because
 *     version 1.3.0 refuses a list with anything but mods in files, and could then never update.
 */
record PackList(String version, String minecraft, List<Entry> files, List<Entry> packs) {
	/** The id of this mod itself. */
	static final String HELPER = "agartha";
	static final int MAX_LIST = 1 << 20;
	private static final int MAX_FILES = 200;
	private static final long MAX_SIZE = 128L << 20;
	private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._+-]+\\.(jar|zip)");
	private static final Pattern SHA512 = Pattern.compile("[0-9a-f]{128}");
	private static final Pattern VERSION = Pattern.compile("\\d{1,6}(\\.\\d{1,6}){1,3}");

	PackList(String version, String minecraft, List<Entry> files) {
		this(version, minecraft, files, null);
	}

	/**
	 * @param id stays the same when the file gets a new name
	 * @param group null for libraries, which are on while a mod needs them
	 * @param needs ids of other files
	 * @param download "modrinth" if the file is never part of our own downloads, or else null
	 * @param off true if a player who gets this file for the first time has it switched off, or else null. It only
	 *     matters for a file that was never installed; what a player has already stays as it is. Version 1.3.0 ignores it.
	 * @param without the end of the sentence "If you turn it off, ...", or null
	 */
	record Entry(String id, String name, String title, String why, String group, List<String> needs, long size, String sha512,
		String url, String download, Boolean off, String without) {
		Entry(String id, String name, String title, String why, String group, List<String> needs, long size, String sha512, String url,
			String download, Boolean off) {
			this(id, name, title, why, group, needs, size, sha512, url, download, off, null);
		}

		Entry(String id, String name, String title, String why, String group, List<String> needs, long size, String sha512, String url,
			String download) {
			this(id, name, title, why, group, needs, size, sha512, url, download, null);
		}

		boolean startsOff() {
			return Boolean.TRUE.equals(off);
		}
	}

	/** @throws IOException if anything in the list is not as expected; a part of a list is never used */
	static PackList parse(String json) throws IOException {
		PackList list;
		try {
			list = new Gson().fromJson(json, PackList.class);
		} catch (JsonParseException e) {
			throw new IOException("not a list of mods", e);
		}
		if (list == null || list.files == null || list.minecraft == null || list.version == null || !VERSION.matcher(list.version).matches()
			|| list.files.size() > MAX_FILES) throw new IOException("not a list of mods");
		if (list.packs != null) {
			List<Entry> all = new ArrayList<>(list.files);
			all.addAll(list.packs);
			list = new PackList(list.version, list.minecraft, all);
		}
		Set<String> seen = new HashSet<>();
		for (Entry file : list.files) {
			if (file == null || file.id == null || file.name == null || file.title == null || file.why == null || file.needs == null
				|| file.needs.contains(null) || file.url == null || file.sha512 == null) throw new IOException("an entry is not complete");
			if (!NAME.matcher(file.name).matches()) throw new IOException("bad file name");
			if (!SHA512.matcher(file.sha512).matches() || file.size <= 0 || file.size > MAX_SIZE) throw new IOException("bad size or checksum for " + file.name);
			// Windows and macOS see no difference between a.jar and A.jar.
			if (!seen.add("name " + file.name.toLowerCase(Locale.ROOT)) || !seen.add("id " + file.id)) throw new IOException(file.name + " is listed twice");
		}
		return list;
	}

	String toJson() {
		return new Gson().toJson(this);
	}

	/** Returns null if there is no such file. */
	Entry find(String id) {
		return files.stream().filter(file -> file.id.equals(id)).findFirst().orElse(null);
	}

	boolean isNewerThan(String other) {
		return VERSION.matcher(other).matches() && compare(version, other) > 0;
	}

	boolean isOlderThan(String other) {
		return VERSION.matcher(other).matches() && compare(version, other) < 0;
	}

	private static int compare(String a, String b) {
		String[] left = a.split("\\.");
		String[] right = b.split("\\.");
		for (int i = 0; i < Math.max(left.length, right.length); i++) {
			int difference = (i < left.length ? Integer.parseInt(left[i]) : 0) - (i < right.length ? Integer.parseInt(right[i]) : 0);
			if (difference != 0) return difference;
		}
		return 0;
	}
}
