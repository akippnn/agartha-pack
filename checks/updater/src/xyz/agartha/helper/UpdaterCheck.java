package xyz.agartha.helper;
import com.sun.net.httpserver.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;
/** Tests of the update at the start of the game, against a server on this computer. The update program really runs, in a process of its own, without a window. */
public class UpdaterCheck {
	static Map<String, byte[]> web = new ConcurrentHashMap<>();
	static Map<String,String> redirect = new ConcurrentHashMap<>();
	static Set<String> cut = ConcurrentHashMap.newKeySet();
	static Map<String,Integer> slow = new ConcurrentHashMap<>();
	static List<String> asked = new CopyOnWriteArrayList<>();
	static int port;
	static HttpServer server;
	static Path root;
	static int fails, oks;
	static String classes;
	static void ok(boolean b, String what) {
		if (b) oks++;
		else fails++;
		System.out.println((b ? "  ok    " : "  FAIL  ") + what);
	}
	static byte[] data(String seed, int size) {
		byte[] b = new byte[size];
		new Random(seed.hashCode()).nextBytes(b);
		return b;
	}
	static String sha(byte[] b) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(b));
	}
	static PackList.Entry mod(String id, String ver, String group, String... needs) throws Exception {
		return mod(id, ver, group, 300_000, needs);
	}
	static PackList.Entry mod(String id, String ver, String group, int size, String... needs) throws Exception {
		String name = "Agartha-" + id + "-" + ver + ".jar";
		byte[] b = data(name, size);
		web.put("/" + name, b);
		return new PackList.Entry(id, name, id, "why", group, List.of(needs), b.length, sha(b), "http://127.0.0.1:" + port + "/" + name, null);
	}
	static PackList list(String ver, PackList.Entry... e) {
		PackList l = new PackList(ver, "26.4.1", List.of(e));
		web.put("/list", l.toJson().getBytes());
		return l;
	}
	static Path dir;
	static Path mods() {
		return dir.resolve("mods");
	}
	static Path downloads() {
		return dir.resolve("agartha-downloads");
	}
	static void fresh(String name) throws Exception {
		System.out.println(name);
		dir = Files.createTempDirectory(root, "g");
		Files.createDirectories(mods());
		Files.createDirectories(dir.resolve("config"));
		asked.clear();
		cut.clear();
		redirect.clear();
		slow.clear();
	}
	static Path res;
	static PackList.Entry off(PackList.Entry e) {
		return new PackList.Entry(e.id(), e.name(), e.title(), e.why(), e.group(), e.needs(), e.size(), e.sha512(), e.url(), e.download(), true);
	}
	static PackList.Entry zip(String id, String ver, String group) throws Exception {
		String name = "Agartha-" + id + "-" + ver + ".zip";
		byte[] b = data(name, 200_000);
		web.put("/" + name, b);
		return new PackList.Entry(id, name, id, "why", group, List.of(), b.length, sha(b), "http://127.0.0.1:" + port + "/" + name, null);
	}
	static String helperVersion = "1.0.0";
	static void helper(String v) throws Exception {
		helperVersion = v;
		byte[] b = data("Agartha-agartha-" + v + ".jar", 1000);
		Files.write(mods().resolve("Agartha-agartha-" + v + ".jar"), b);
	}
	static PackList.Entry self(String v) throws Exception {
		return mod("agartha", v, null, 1000);
	}
	/** The game process that is not there any more, so that the program does not wait. */
	static Updater session() throws Exception {
		return new Updater(dir.resolve("config"), mods().resolve("Agartha-agartha-" + helperVersion + ".jar"), "fabric", helperVersion, "26.4.1", 99999999L);
	}
	/** One start of the game: true if the update program took over, which is then waited for. */
	static boolean go() throws Exception {
		Updater u = session();
		boolean h;
		try {
			h = u.early();
		} catch (java.io.IOException e) {
			System.out.println("  (no update: " + e + ")");
			return false;
		}
		if (h) {
			programCopy = downloads().resolve("program");
			Process p = u.program();
			if (!p.waitFor(120, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				ok(false, "the program ends");
			}
		}
		return h;
	}
	static String log() throws Exception {
		Path p = downloads().resolve("update.log");
		return Files.exists(p) ? Files.readString(p) : "";
	}
	static String hold() throws Exception {
		Path p = downloads().resolve("hold.txt");
		return Files.exists(p) ? Files.readString(p) : null;
	}
	static TreeSet<String> names() throws Exception {
		try (var s = Files.list(mods())) {
			return s.map(p -> p.getFileName().toString().replace("Agartha-", "")).collect(Collectors.toCollection(TreeSet::new));
		}
	}
	static void has(String what, String... n) throws Exception {
		var want = new TreeSet<>(List.of(n));
		ok(names().equals(want), what + ": " + names() + (names().equals(want) ? "" : " wanted " + want));
	}
	static boolean right(PackList.Entry e) throws Exception {
		Path a = mods().resolve(e.name()), b = mods().resolve(e.name() + ".disabled");
		Path p = Files.exists(a) ? a : b;
		return Files.exists(p) && ModSwitch.matches(p, e.sha512());
	}
	static void install(PackList l) throws Exception {
		ok(go(), "installed");
	}
	/** What the game leaves for the program: the plan, the files to download and the list. For tests that run the program's code directly. */
	static void prepare(String version, PackList.Entry... files) throws Exception {
		Files.createDirectories(downloads());
		StringBuilder f = new StringBuilder(), p = new StringBuilder();
		for (var e : files) {
			f.append(e.sha512() + "\t" + e.size() + "\t" + e.name() + "\t" + e.url() + "\n");
			p.append("follow\t" + e.sha512() + "\t" + e.name() + "\t\n");
		}
		Files.writeString(downloads().resolve("fetch.txt"), f.toString());
		Files.writeString(downloads().resolve("next.txt"), p.toString());
		Files.writeString(downloads().resolve("list.json"), new PackList(version, "26.4.1", List.of(files)).toJson());
	}
	/** A window of the program that is told what to answer. */
	static class Ui implements UpdateUi {
		boolean yes = true, skip, skipNow;
		List<String> said = new ArrayList<>();
		String last;
		List<String[]> shown = List.of();
		public void changes(List<String[]> c) {
			shown = c;
		}
		public void title(String t) {
			said.add(t);
		}
		public void status(String t) {
			said.add(t);
		}
		public void progress(long d, long t) {
			if (skipNow) skip = true;
		}
		public boolean ask(String q, String y, String n) {
			said.add(q + "|" + y + "|" + n);
			return yes;
		}
		public void skippable(boolean on) {
			said.add("skippable " + on);
		}
		public boolean skipped() {
			return skip;
		}
		public void finish(String m, boolean g) {
			last = m;
			said.add(m);
		}
	}
	static void run(Ui ui, String version, String summary, long ask) throws Exception {
		var m = AgarthaUpdate.class.getDeclaredMethod("run", UpdateUi.class, long.class, Path.class, Path.class, String.class, String.class, long.class);
		m.setAccessible(true);
		m.invoke(null, ui, 99999999L, mods(), downloads(), version, summary, ask);
	}
	static void serve() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
		server.setExecutor(Executors.newCachedThreadPool(r -> {
			Thread t = new Thread(r);
			t.setDaemon(true);
			return t;
		}));
		server.createContext("/", x -> {
			String p = x.getRequestURI().getPath();
			asked.add(p);
			if (slow.containsKey(p)) try {
				Thread.sleep(slow.get(p));
			} catch (InterruptedException e) {
			}
			if (redirect.containsKey(p)) {
				x.getResponseHeaders().add("Location", redirect.get(p));
				x.sendResponseHeaders(302, -1);
				x.close();
				return;
			}
			byte[] b = web.get(p);
			if (b == null) {
				x.sendResponseHeaders(404, -1);
				x.close();
				return;
			}
			x.sendResponseHeaders(200, b.length);
			if (cut.contains(p)) {
				x.getResponseBody().write(b, 0, b.length / 2);
				x.getResponseBody().flush();
				x.close();
				return;
			}
			try {
				x.getResponseBody().write(b);
				x.close();
			} catch (java.io.IOException e) {
			}
		});
		server.start();
	}
	static Path programCopy;
	public static void main(String[] a) throws Exception {
		root = Path.of(a[0]);
		classes = a[1];
		res = Path.of(a[2]);
		Files.createDirectories(res.resolve("agartha-files"));
		try (var s = new ServerSocket(0)) {
			port = s.getLocalPort();
		}
		System.setProperty("agartha.test.list", "http://127.0.0.1:" + port + "/list");
		// Minecraft sets this one itself, so it must not reach the update program.
		System.setProperty("java.awt.headless", "true");
		System.setProperty("agartha.test.headless", "true");
		serve();
		PackList.Entry lib1 = mod("lib", "1", null), a1 = mod("alpha", "1", "G", "lib"), b1 = mod("beta", "1", "G"), c1 = mod("gamma", "1", "G");
		PackList v1 = list("1.0.0", self("1.0.0"), lib1, a1, b1, c1);
		fresh("first install: the program asks, then installs after the game has ended");
		helper("1.0.0");
		long t = System.nanoTime();
		ok(go(), "the update program took over");
		ok(log().contains("Download the Agartha mods? 1 MB yes"), "asked first, with the size: " + log().lines().filter(l -> l.contains("Download")).findFirst().orElse("-"));
		ok(log().contains("Agartha is up to date. Press Play in your launcher again."), "last words");
		has("after first install", "agartha-1.0.0.jar", "lib-1.jar", "alpha-1.jar", "beta-1.jar", "gamma-1.jar");
		asked.clear();
		t = System.nanoTime();
		ok(!go(), "second start: nothing to change");
		long ms = (System.nanoTime() - t) / 1_000_000;
		ok(asked.equals(List.of("/list")), "only the list is asked: " + asked);
		ok(ms < 1500, "no noticeable delay: " + ms + " ms");
		ok(Files.exists(downloads().resolve("last.txt")) && !Files.exists(downloads().resolve("done.txt")), "last plan kept for the loop guard");
		ok(session().installedMods().size() == 4, "4 mods for the mods screen");
		ok(log().contains("No window: java.awt.HeadlessException"), "no display: the same work without a window: " + log().lines().filter(l -> l.startsWith("No window")).findFirst().orElse("-"));
		System.out.println("update of one mod and of the helper");
		PackList.Entry b2 = mod("beta", "2", "G");
		list("1.1.0", self("1.1.0"), lib1, a1, b2, c1);
		asked.clear();
		ok(go(), "program");
		ok(log().contains("Updating Agartha: 1 updated mod"), "summary");
		ok(asked.size() == 3, "only these: " + asked);
		has("helper and mod replaced", "agartha-1.1.0.jar", "lib-1.jar", "alpha-1.jar", "beta-2.jar", "gamma-1.jar");
		helperVersion = "1.1.0";
		ok(!go(), "then nothing");
		System.out.println("switched-off mod is updated");
		Files.move(mods().resolve(b2.name()), mods().resolve(b2.name() + ".disabled"));
		PackList.Entry b3 = mod("beta", "3", "G");
		list("1.1.0", self("1.1.0"), lib1, a1, b3, c1);
		ok(go(), "program");
		has("still off", "agartha-1.1.0.jar", "lib-1.jar", "alpha-1.jar", "beta-3.jar.disabled", "gamma-1.jar");
		ok(!go(), "then nothing");
		System.out.println("deleted mod stays away");
		Files.delete(mods().resolve(c1.name()));
		PackList.Entry c2 = mod("gamma", "2", "G"), a2 = mod("alpha", "2", "G", "lib");
		list("1.1.0", self("1.1.0"), lib1, a2, b3, c2);
		ok(go(), "program");
		ok(log().contains("Updating Agartha: 1 updated mod"), "summary");
		has("gamma stays away", "agartha-1.1.0.jar", "lib-1.jar", "alpha-2.jar", "beta-3.jar.disabled");
		ok(!go(), "then nothing");
		System.out.println("mod dropped from the pack, new library, foreign file");
		PackList.Entry d1 = mod("delta", "1", "G"), n1 = mod("newlib", "1", null), a3 = mod("alpha", "3", "G", "lib", "newlib");
		Files.write(mods().resolve(d1.name()), new byte[] {1, 2, 3});
		Files.write(mods().resolve("mine.jar"), new byte[] {4});
		list("1.1.0", self("1.1.0"), lib1, a3, d1, n1);
		ok(go(), "program");
		ok(log().contains("Updating Agartha: 1 new mod, 1 updated mod, 1 removed mod"), "summary");
		has("own files left alone", "agartha-1.1.0.jar", "lib-1.jar", "alpha-3.jar", "newlib-1.jar", "delta-1.jar", "mine.jar");
		ok(Files.size(mods().resolve(d1.name())) == 3, "delta is still the player's file");
		ok(!go(), "then nothing");
		fresh("offline: the game starts, one log line");
		helper("1.0.0");
		server.stop(0);
		t = System.nanoTime();
		ok(!go(), "no update, no program");
		ok((System.nanoTime() - t) / 1_000_000 < 5500, "quick: " + (System.nanoTime() - t) / 1_000_000 + " ms");
		has("untouched", "agartha-1.0.0.jar");
		serve();
		fresh("slow server: about 5 seconds, then the game starts");
		helper("1.0.0");
		web.put("/list", v1.toJson().getBytes());
		slow.put("/list", 12_000);
		t = System.nanoTime();
		ok(!go(), "no update");
		ms = (System.nanoTime() - t) / 1_000_000;
		ok(ms > 4000 && ms < 7000, "waited " + ms + " ms");
		has("untouched", "agartha-1.0.0.jar");
		slow.clear();
		fresh("skip: closes, changes nothing, offered again only at the start after the next");
		helper("1.0.0");
		prepare("1.0.0", lib1, a1);
		Ui ui = new Ui();
		ui.skipNow = true;
		run(ui, "1.0.0", "2 new mods", 1);
		has("nothing changed", "agartha-1.0.0.jar");
		ok(!Files.exists(downloads().resolve("plan.txt")) && !Files.exists(downloads().resolve("next.txt")), "no plan");
		ok("1.0.0".equals(hold()), "the version is held: " + hold());
		ok(ui.last.startsWith("Skipped. Nothing was changed"), ui.last);
		ok(ui.said.contains("Download the Agartha mods? 1 MB|Download|Not now"), "asked first: " + ui.said);
		Files.deleteIfExists(downloads().resolve("fetch.txt"));
		asked.clear();
		ok(!go(), "next start goes to the game");
		ok(hold() == null, "the note is used up");
		ok(asked.equals(List.of("/list")), "only the list: " + asked);
		ok(go(), "the start after that offers it again");
		has("installed", "agartha-1.0.0.jar", "lib-1.jar", "alpha-1.jar", "beta-1.jar", "gamma-1.jar");
		fresh("not now at the first install");
		helper("1.0.0");
		prepare("1.0.0", lib1);
		ui = new Ui();
		ui.yes = false;
		run(ui, "1.0.0", "1 new mod", 1);
		has("nothing changed", "agartha-1.0.0.jar");
		ok("1.0.0".equals(hold()) && !Files.exists(downloads().resolve("lib-1.jar")), "held, nothing downloaded");
		fresh("failed checksum: files untouched, the next start goes to the game, no endless loop");
		helper("1.0.0");
		web.put("/list", v1.toJson().getBytes());
		byte[] good = web.get("/" + b1.name());
		byte[] bad = good.clone();
		bad[1234]++;
		web.put("/" + b1.name(), bad);
		ok(go(), "program");
		has("mods untouched", "agartha-1.0.0.jar");
		ok("1.0.0".equals(hold()), "held");
		ok(!Files.exists(downloads().resolve(b1.name())), "bad file never gets its name");
		ok(log().contains("did not download correctly"), "a clear sentence: " + log().lines().filter(l -> l.startsWith("Agartha could not")).findFirst().orElse("-"));
		asked.clear();
		ok(!go(), "next start: the game");
		ok(asked.equals(List.of("/list")), "no new download: " + asked);
		web.put("/" + b1.name(), good);
		ok(go(), "start after that: tried again");
		has("installed", "agartha-1.0.0.jar", "lib-1.jar", "alpha-1.jar", "beta-1.jar", "gamma-1.jar");
		web.put("/" + b1.name(), data("long", 400_000));
		fresh("longer than listed");
		helper("1.0.0");
		ok(go(), "program");
		has("mods untouched", "agartha-1.0.0.jar");
		web.put("/" + b1.name(), good);
		fresh("download cut halfway");
		helper("1.0.0");
		cut.add("/" + b1.name());
		ok(go(), "program");
		has("mods untouched", "agartha-1.0.0.jar");
		cut.clear();
		ok(!go(), "game");
		asked.clear();
		ok(go(), "tries again");
		ok(asked.equals(List.of("/list", "/" + b1.name(), "/" + c1.name())), "second try gets only the rest: " + asked);
		fresh("tampered file in the download folder before the plan runs");
		helper("1.0.0");
		prepare("1.0.0", lib1, b1);
		Files.write(downloads().resolve(b1.name()), bad);
		Files.write(downloads().resolve(lib1.name()), data("x", 5));
		ui = new Ui();
		run(ui, "1.0.0", "2 new mods", -1);
		has("both come right, because bad files are downloaded again", "agartha-1.0.0.jar", "lib-1.jar", "beta-1.jar");
		fresh("a plan with a wrong file in the folder is refused by ModSwitch");
		helper("1.0.0");
		Files.createDirectories(downloads());
		Files.write(downloads().resolve(b1.name()), bad);
		Files.writeString(downloads().resolve("plan.txt"), "follow\t" + b1.sha512() + "\t" + b1.name() + "\t\n");
		ok(!ModSwitch.apply(mods(), downloads(), List.of()), "plan not done");
		has("beta refused", "agartha-1.0.0.jar");
		ok(Files.exists(downloads().resolve("plan.txt")), "plan kept");
		HttpServer other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		List<String> reached = new CopyOnWriteArrayList<>();
		other.createContext("/", x -> {
			reached.add(x.getRequestURI().toString());
			x.sendResponseHeaders(200, good.length);
			x.getResponseBody().write(good);
			x.close();
		});
		other.start();
		for (String to : List.of("http://127.0.0.1:" + other.getAddress().getPort() + "/x.jar", "http://localhost:" + port + "/" + b1.name(), "https://example.org/x.jar", "http://cdn.modrinth.com/x.jar", "https://cdn.modrinth.com.example.org/x.jar", "https://cdn.modrinth.com@example.org/x.jar", "https://github.com:8443/x.jar", "file:///etc/hosts")) {
			fresh("redirect to " + to);
			helper("1.0.0");
			redirect.put("/" + b1.name(), to);
			ok(go(), "program");
			has("mods untouched", "agartha-1.0.0.jar");
			ok("1.0.0".equals(hold()), "held");
		}
		ok(reached.isEmpty(), "the other server was never asked");
		redirect.clear();
		fresh("redirect on the same server");
		helper("1.0.0");
		redirect.put("/" + b1.name(), "/moved");
		web.put("/moved", good);
		ok(go(), "program");
		has("installed", "agartha-1.0.0.jar", "lib-1.jar", "alpha-1.jar", "beta-1.jar", "gamma-1.jar");
		fresh("endless redirect on the list");
		helper("1.0.0");
		redirect.put("/list", "/list");
		ok(!go(), "the game starts");
		redirect.clear();
		fresh("bad lists: the game starts");
		helper("1.0.0");
		for (String n : List.of("../evil.jar", "a/b.jar", "..\\\\evil.jar", "/tmp/evil.jar", "evil.exe", "evil.jar\\n", "C:evil.jar", "")) {
			web.put("/list", v1.toJson().replace(b1.name() + "\",\"title", n + "\",\"title").getBytes());
			asked.clear();
			ok(!go() && asked.size() == 1, "file name '" + n + "' refused");
		}
		String j = v1.toJson();
		Map<String,String> broken = new LinkedHashMap<>();
		broken.put("not json", "<html>");
		broken.put("empty", "");
		broken.put("too long", j + " ".repeat(1 << 20));
		broken.put("huge file", j.replace(":300000,", ":300000000,"));
		broken.put("negative size", j.replace(":300000,", ":-1,"));
		broken.put("no sha512", j.replace(b1.sha512(), ""));
		broken.put("two with one name", j.replace(b1.name() + "\",\"title", a1.name().toUpperCase().replace(".JAR", ".jar") + "\",\"title"));
		broken.put("201 files", new PackList("1.0.0", "26.4.1", Collections.nCopies(201, b1)).toJson());
		broken.put("other Minecraft", j.replace("26.4.1", "26.5"));
		broken.put("older than this mod", j.replace("\"version\":\"1.0.0\"", "\"version\":\"0.9.0\""));
		for (var e : broken.entrySet()) {
			web.put("/list", e.getValue().getBytes());
			ok(!go(), e.getKey() + " refused");
		}
		has("mods untouched", "agartha-1.0.0.jar");
		web.put("/list", j.getBytes());
		fresh("ModSwitch with bad names");
		helper("1.0.0");
		Path d = downloads();
		Files.createDirectories(d);
		Files.write(d.resolve("e.jar"), good);
		Files.write(dir.resolve("out.jar"), good);
		Files.write(dir.resolve("victim.txt"), good);
		for (String l : List.of("follow\t" + sha(good) + "\t../e.jar\t", "follow\t" + sha(good) + "\te.jar\t../victim.txt", "remove\t" + sha(good) + "\tx\t../victim.txt", "follow\t" + sha(good) + "\t" + d.resolve("e.jar") + "\t", "follow\t" + sha(good) + "\t../out.jar\t")) Files.writeString(d.resolve("plan.txt"), l + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		ModSwitch.main(new String[] {"99999999", mods().toString(), d.toString(), "-../victim.txt", "-../../x"});
		has("nothing moved", "agartha-1.0.0.jar");
		ok(Files.exists(dir.resolve("victim.txt")) && Files.exists(dir.resolve("out.jar")) && Files.exists(d.resolve("e.jar")), "files outside are untouched");
		fresh("the update program with a Java that has only java.base: the same work, no window");
		helper("1.0.0");
		prepare("1.0.0", lib1, b1);
		Process lim = new ProcessBuilder(ProcessHandle.current().info().command().get(), "--limit-modules", "java.base", "-Dagartha.test.list=http://127.0.0.1:" + port + "/list", "-cp", programCopy.toString(), "xyz.agartha.helper.AgarthaUpdate", "99999999", mods().toString(), downloads().toString(), "1.0.0", "2 new mods", "-1").redirectErrorStream(true).start();
		String limOut = new String(lim.getInputStream().readAllBytes());
		ok(lim.waitFor(60, TimeUnit.SECONDS) && lim.exitValue() == 0, "exit 0");
		ok(limOut.contains("No window: java.lang.NoClassDefFoundError") || limOut.contains("No window"), "no window: " + limOut.lines().filter(l -> l.startsWith("No window")).findFirst().orElse(limOut));
		has("installed anyway", "agartha-1.0.0.jar", "lib-1.jar", "beta-1.jar");
		fresh("never loop: the same change is found again after an update");
		helper("1.0.0");
		// the new file has the name of the old one, and the version inside is still the old one: the loader reports 1.0.0 again
		PackList.Entry same = new PackList.Entry("agartha", "Agartha-agartha-1.0.0.jar", "agartha", "why", null, List.of(), 1000, sha(data("other", 1000)), "http://127.0.0.1:" + port + "/Agartha-agartha-1.0.0.jar", null);
		web.put("/Agartha-agartha-1.0.0.jar", data("other", 1000));
		list("1.2.0", same, lib1);
		ok(go(), "first time: the update runs");
		asked.clear();
		ok(!go(), "second time: the game starts");
		ok(!go(), "and again");
		ok(asked.equals(List.of("/list", "/list")), "no program, only the list: " + asked);
		ok(Files.readString(downloads().resolve("last.txt")).startsWith("follow\t"), "the last plan is noted");
		System.out.println("--- coming from 1.3.0: its files");
		PackList.Entry lib0 = mod("lib", "0", null), a0 = mod("alpha", "0", "G", "lib"), s14 = self("1.4.0");
		PackList old = new PackList("1.3.0", "26.4.1", List.of(lib0, a0));
		PackList neu = list("1.4.0", s14, lib1, a1, b1);
		String lines = "follow\t" + lib1.sha512() + "\t" + lib1.name() + "\t" + lib0.name() + "\nfollow\t" + a1.sha512() + "\t" + a1.name() + "\t" + a0.name() + "\nfollow\t" + b1.sha512() + "\t" + b1.name() + "\t\nfollow\t" + s14.sha512() + "\t" + s14.name() + "\tAgartha-agartha-1.3.0.jar\n";
		fresh("1.3.0 had finished its update: done.txt, list.json, agartha-installed.json");
		helper("1.4.0");
		Files.writeString(dir.resolve("config/agartha-installed.json"), old.toJson());
		Files.createDirectories(downloads());
		for (var e : List.of(lib1, a1, b1)) Files.write(mods().resolve(e.name()), web.get("/" + e.name()));
		Files.writeString(downloads().resolve("list.json"), neu.toJson());
		Files.writeString(downloads().resolve("done.txt"), lines);
		asked.clear();
		ok(!go(), "1.4.0 starts the game");
		ok(asked.equals(List.of("/list")), "asked only the list: " + asked);
		ok(!Files.exists(downloads().resolve("done.txt")) && Files.exists(downloads().resolve("last.txt")), "done.txt understood");
		ok(PackList.parse(Files.readString(dir.resolve("config/agartha-installed.json"))).files().stream().map(PackList.Entry::name).collect(Collectors.toSet()).equals(Set.of(lib1.name(), a1.name(), b1.name())), "the installed list has the new files");
		ok(session().installedMods().size() == 3, "mods screen sees 3");
		fresh("1.3.0 was stopped in the middle: plan.txt, files in the download folder, list.json");
		helper("1.3.0");
		Files.writeString(dir.resolve("config/agartha-installed.json"), old.toJson());
		Files.createDirectories(downloads());
		for (var e : List.of(lib0, a0)) Files.write(mods().resolve(e.name()), web.get("/" + e.name()));
		for (var e : List.of(lib1, a1, b1, s14)) Files.write(downloads().resolve(e.name()), web.get("/" + e.name()));
		Files.writeString(downloads().resolve("list.json"), neu.toJson());
		Files.writeString(downloads().resolve("plan.txt"), lines);
		asked.clear();
		ok(go(), "1.4.0 takes it up: the program finishes the plan");
		has("all new", "agartha-1.4.0.jar", "lib-1.jar", "alpha-1.jar", "beta-1.jar");
		ok(Files.exists(downloads().resolve("done.txt")), "plan done");
		ok(asked.isEmpty(), "no internet needed: " + asked);
		helperVersion = "1.4.0";
		asked.clear();
		ok(!go(), "next start: the game");
		ok(Files.exists(downloads().resolve("last.txt")) && session().installedMods().size() == 3, "state understood");
		fresh("a plan that cannot finish does not loop");
		helper("1.0.0");
		Files.createDirectories(downloads());
		Files.writeString(downloads().resolve("list.json"), v1.toJson());
		Files.writeString(downloads().resolve("plan.txt"), "follow\t" + b1.sha512() + "\t" + b1.name() + "\t\n");
		ok(go(), "tries");
		ok("1.0.0".equals(hold()) && Files.exists(downloads().resolve("plan.txt")), "plan kept, start held");
		ok(!go(), "next start: the game");
		ok(go(), "and then it tries again");
		int kills = 0, mixed = 0, bads = 0;
		Random r = new Random(5);
		PackList.Entry[] oldm = new PackList.Entry[26], neum = new PackList.Entry[26];
		oldm[0] = self("1.0.0");
		neum[0] = self("1.0.1");
		for (int i = 1; i < 26; i++) {
			oldm[i] = mod("m" + i, "1", "G", 1_500_000);
			neum[i] = mod("m" + i, "2", "G", 1_500_000);
		}
		{
			fresh("Play pressed again while the update still works");
			helper("1.0.0");
			PackList.Entry s1 = mod("slow", "1", "G");
			list("1.0.1", s1);
			slow.put("/" + s1.name(), 3000);
			Updater one = session();
			ok(one.early(), "the first start updates");
			Thread.sleep(1500);
			long before = asked.stream().filter(x -> x.equals("/" + s1.name())).count();
			Updater two = session();
			ok(two.early() && two.program() == null, "the second start ends too, without a second program");
			one.program().waitFor();
			ok(right(s1), "the file is there");
			ok(asked.stream().filter(x -> x.equals("/" + s1.name())).count() == before, "it was downloaded once");
			ok(!AgarthaUpdate.isRunning(downloads()), "nothing works any more");
			ok(!go(), "the next start goes on");
		}
		{
			fresh("interrupted after some files were installed, then no internet");
			helper("1.0.0");
			PackList.Entry p1 = mod("pone", "1", "G"), p2 = mod("ptwo", "1", "G");
			prepare("1.0.1", p1, p2);
			Files.move(downloads().resolve("next.txt"), downloads().resolve("plan.txt"));
			Files.write(mods().resolve(p1.name()), web.get("/" + p1.name()));
			Files.write(downloads().resolve(p2.name()), web.get("/" + p2.name()));
			web.remove("/list");
			web.remove("/" + p1.name());
			web.remove("/" + p2.name());
			ok(go(), "it goes on");
			ok(right(p1) && right(p2), "both files are there");
			ok(hold() == null, "nothing failed");
			ok(asked.isEmpty(), "nothing was asked: " + asked);
		}
		{
			fresh("the window lists the mods");
			helper("1.0.0");
			PackList.Entry o1 = mod("one", "1", "G"), g1 = mod("gone", "1", "G");
			list("1.0.0", o1, g1);
			ok(go(), "installed");
			ok(!go(), "nothing new");
			list("1.0.1", mod("one", "2", "G"), mod("zwei", "1", "G"), off(mod("aus", "1", "G")));
			ok(go(), "updated");
			String text = Files.readString(downloads().resolve("changes.txt"));
			ok(text.equals("New\taus\twhy (switched off at first)\nNew\tzwei\twhy\nUpdated\tone\twhy\nRemoved\tgone\twhy\n"), "new, updated and removed: " + text.replace('\t', ' ').replace('\n', ';'));
			ok(log().contains("Removed: gone"), "the program shows them");
		}
		fresh("program killed 10 times at a random moment, then started again");
		helper("1.0.0");
		list("1.0.0", oldm);
		ok(go(), "installed");
		list("1.0.1", neum);
		for (int i = 0; i < 10; i++) {
			helperVersion = Files.exists(mods().resolve(neum[0].name())) ? "1.0.1" : "1.0.0";
			Updater u = session();
			long t0 = System.nanoTime();
			if (!u.early()) {
				System.out.println("  (round " + i + ": nothing to do; helper " + helperVersion + ", plan " + Files.exists(downloads().resolve("plan.txt")) + ", hold " + hold() + ", next " + Files.exists(downloads().resolve("next.txt")) + ", new files " + Arrays.stream(neum).filter(e -> {
					try {
						return right(e);
					} catch (Exception x) {
						return false;
					}
				}).count() + ", log tail: " + log().lines().skip(Math.max(0, (int) log().lines().count() - 3)).collect(Collectors.joining(" / ")) + ")");
				break;
			}
			Process p = u.program();
			p.waitFor(60 + r.nextInt(400), TimeUnit.MILLISECONDS);
			System.out.println("  (round " + i + ": early " + (System.nanoTime() - t0) / 1_000_000 + " ms, program " + (p.isAlive() ? "killed" : "ended") + ")");
			if (p.isAlive()) {
				p.destroyForcibly().waitFor();
				kills++;
			}
			int nNew = 0;
			for (int k = 0; k < 26; k++) {
				boolean o = right(oldm[k]), n = right(neum[k]);
				if (n) nNew++;
				if (!o && !n) bads++;
			}
			if (nNew > 0 && nNew < 26) mixed++;
		}
		ok(bads == 0, "each mod always there, complete: " + kills + " kills, " + mixed + " times half done");
		for (int i = 0; i < 6; i++) {
			helperVersion = Files.exists(mods().resolve(neum[0].name())) ? "1.0.1" : "1.0.0";
			if (!go()) break;
		}
		helperVersion = "1.0.1";
		ok(!go(), "then nothing to do");
		ok(names().size() == 26 && names().stream().noneMatch(n -> n.endsWith("-1.jar")), "complete at the end: " + names().size() + " files");
		System.out.println("--- voice chat comes back once");
		PackList.Entry vv = mod("plasmo-voice", "1", "G"), vs = mod("sound-physics-remastered", "1", "G"), va = mod("pv-addon-soundphysics", "1", "G", "plasmo-voice", "sound-physics-remastered"), vo = mod("vother", "1", "G");
		fresh("voice: switched off in the version before");
		helper("1.0.0");
		install(list("1.0.0", self("1.0.0"), vv, vs, va, vo));
		for (var e : List.of(vv, va, vo)) Files.move(mods().resolve(e.name()), mods().resolve(e.name() + ".disabled"));
		ok(go(), "voice chat is switched on by the update program");
		has("voice chat and its add-on are on, another mod stays off", "agartha-1.0.0.jar", "plasmo-voice-1.jar", "sound-physics-remastered-1.jar", "pv-addon-soundphysics-1.jar", "vother-1.jar.disabled");
		ok(!session().takeVoiceNotice(), "no notice before it is really on");
		ok(!go(), "the next start changes nothing");
		ok(session().takeVoiceNotice(), "then the player is told");
		ok(!session().takeVoiceNotice(), "only once");
		for (var e : List.of(vv, va)) Files.move(mods().resolve(e.name()), mods().resolve(e.name() + ".disabled"));
		ok(!go(), "switched off after that: the game starts");
		PackList.Entry vv2 = mod("plasmo-voice", "2", "G");
		list("1.0.1", self("1.0.0"), vv2, vs, va, vo);
		ok(go(), "a newer voice chat comes");
		has("it stays off", "agartha-1.0.0.jar", "plasmo-voice-2.jar.disabled", "sound-physics-remastered-1.jar", "pv-addon-soundphysics-1.jar.disabled", "vother-1.jar.disabled");
		fresh("voice: the add-on stays off without Sound Physics, and a newer file comes switched on");
		helper("1.0.0");
		install(list("1.0.0", self("1.0.0"), vv, vs, va, vo));
		for (var e : List.of(vv, vs, va)) Files.move(mods().resolve(e.name()), mods().resolve(e.name() + ".disabled"));
		list("1.0.1", self("1.0.0"), vv2, vs, va, vo);
		ok(go(), "update");
		has("only voice chat is on", "agartha-1.0.0.jar", "plasmo-voice-2.jar", "sound-physics-remastered-1.jar.disabled", "pv-addon-soundphysics-1.jar.disabled", "vother-1.jar");
		fresh("voice: deleted stays away");
		helper("1.0.0");
		install(list("1.0.0", self("1.0.0"), vv, vs, vo));
		Files.delete(mods().resolve(vv.name()));
		ok(!go(), "nothing to do");
		ok(!session().takeVoiceNotice(), "no notice either");
		has("voice chat is not back", "agartha-1.0.0.jar", "sound-physics-remastered-1.jar", "vother-1.jar");

		System.out.println("--- off at first");
		PackList.Entry ol1 = mod("olib", "1", null), oa1 = mod("oalpha", "1", "G", "olib"), ob1 = off(mod("obeta", "1", "G")), oz1 = off(zip("opack", "1", "P")), ox1 = mod("oxeno", "1", "G"), ol2 = mod("olib2", "1", null), oc1 = off(mod("ocolour", "1", "G", "olib2"));
		fresh("off: fresh install");
		helper("1.0.0");
		list("1.0.0", self("1.0.0"), ol1, oa1, ob1, oz1, ox1, ol2, oc1);
		ok(go(), "program");
		ok(log().contains("Updating Agartha: 7 new mods"), "summary");
		has("off ones are off at once, the library of an off mod too", "agartha-1.0.0.jar", "olib-1.jar", "oalpha-1.jar", "obeta-1.jar.disabled", "oxeno-1.jar", "olib2-1.jar.disabled", "ocolour-1.jar.disabled");
		ok(Files.exists(dir.resolve("agartha-packs/" + oz1.name() + ".disabled")) && !Files.exists(dir.resolve("agartha-packs/" + oz1.name())), "resource pack is in resourcepacks as .disabled");
		Updater ou = session();
		ok(!ou.early(), "then nothing");
		ou = session();
		ok(ou.installedMods().size() == 7, "7 files for the mods screen: " + ou.installedMods().size());
		ok(ou.isOff(ob1.name()) && ou.isOff(oz1.name()) && ou.isOff(oc1.name()) && !ou.isOff(oa1.name()) && !ou.isOff(ox1.name()), "screen sees the right ones off");
		ok(Files.readString(dir.resolve("config/agartha-installed.json")).contains("\"off\":true"), "the installed list carries off");
		ModList ml = ModList.load(ou);
		ok(!ml.isOn(ob1) && ml.isOn(oa1) && !ml.isOn(oc1) && !ml.isOn(ol2), "mod list: off ones off");
		ml.set(oc1, true);
		ok(ml.isOn(oc1) && ml.isOn(ol2) && ml.changed(), "one click: it and its library go on");
		System.out.println("update of a player who switched them on");
		Files.move(mods().resolve(ob1.name() + ".disabled"), mods().resolve(ob1.name()));
		Files.move(dir.resolve("agartha-packs/" + oz1.name() + ".disabled"), dir.resolve("agartha-packs/" + oz1.name()));
		PackList.Entry ob2 = off(mod("obeta", "2", "G")), oz2 = off(zip("opack", "2", "P")), oa2 = off(mod("oalpha", "2", "G", "olib"));
		list("1.1.0", self("1.1.0"), ol1, oa2, ob2, oz2, ox1, ol2, oc1);
		ok(go(), "program");
		ok(log().contains("Updating Agartha: 3 updated mods"), "summary");
		helperVersion = "1.1.0";
		has("on stays on, also with off in the list", "agartha-1.1.0.jar", "olib-1.jar", "oalpha-2.jar", "obeta-2.jar", "oxeno-1.jar", "olib2-1.jar.disabled", "ocolour-1.jar.disabled");
		ok(Files.exists(dir.resolve("agartha-packs/" + oz2.name())) && !Files.exists(dir.resolve("agartha-packs/" + oz2.name() + ".disabled")), "resource pack the player switched on stays on");
		ok(!go(), "then nothing");
		System.out.println("a mod the player deleted stays away, also if it starts off");
		Files.delete(mods().resolve(ob2.name()));
		PackList.Entry ob3 = off(mod("obeta", "3", "G"));
		list("1.1.0", self("1.1.0"), ol1, oa2, ob3, oz2, ox1, ol2, oc1);
		ok(!go(), "nothing to do");
		has("obeta not back", "agartha-1.1.0.jar", "olib-1.jar", "oalpha-2.jar", "oxeno-1.jar", "olib2-1.jar.disabled", "ocolour-1.jar.disabled");
		System.out.println("files from inside the mod");
		PackList.Entry oi1 = off(mod("oinc", "1", "G")), oi2 = mod("oincon", "1", "G");
		for (var e : List.of(oi1, oi2)) {
			Files.write(res.resolve("agartha-files/" + e.name()), web.get("/" + e.name()));
			web.remove("/" + e.name());
		}
		fresh("off: inside the mod");
		helper("1.0.0");
		list("1.0.0", self("1.0.0"), oi1, oi2);
		asked.clear();
		ok(go(), "program");
		ok(log().contains("Install the Agartha mods? yes"), "asked first, without a size");
		has("inside the mod: off one is off", "agartha-1.0.0.jar", "oinc-1.jar.disabled", "oincon-1.jar");
		ok(asked.equals(List.of("/list")), "nothing downloaded, so no internet needed for the files: " + asked);
		ou = session();
		ok(ou.isOff(oi1.name()) && !ou.isOff(oi2.name()), "screen sees them as they are");
		PackList.Entry ra = mod("ra", "1", "G"), rb = mod("rb", "1", "G"), rc = mod("rc", "1", "G"), rd = mod("rd", "1", "G"), re = mod("re", "1", "G");
		PackList.Entry rz = zip("rz", "1", "Resource packs");
		fresh("every mod file deleted, as our notes say, with the resource packs left");
		helper("1.0.0");
		list("1.0.0", self("1.0.0"), ra, rb, rc, rd, rz);
		install(null);
		ok(!go(), "then nothing");
		for (var e : List.of(ra, rb, rc, rd)) Files.delete(mods().resolve(e.name()));
		ok(go(), "program");
		ok(log().lines().filter(l -> l.startsWith("Download the Agartha mods?")).count() == 2, "asked again");
		has("all are back", "agartha-1.0.0.jar", "ra-1.jar", "rb-1.jar", "rc-1.jar", "rd-1.jar");
		ok(!go(), "then nothing");
		System.out.println("many mods lost, and an older updater already added a new one");
		for (var e : List.of(ra, rb)) Files.delete(mods().resolve(e.name()));
		helper("1.1.0");
		Files.delete(mods().resolve("Agartha-agartha-1.0.0.jar"));
		list("1.1.0", self("1.1.0"), ra, rb, rc, rd, re, rz);
		Ui no = new Ui();
		no.yes = false;
		prepare("1.1.0", ra);
		run(no, "1.1.0", "1 new mod", 1);
		ok(!go(), "the next start goes to the game");
		ok(go(), "then the update without the lost ones");
		has("after Not now only the new one comes", "agartha-1.1.0.jar", "rc-1.jar", "rd-1.jar", "re-1.jar");
		ok(!go(), "not asked again for this version");
		ok(!go(), "nor at a later start");
		helper("1.2.0");
		Files.delete(mods().resolve("Agartha-agartha-1.1.0.jar"));
		list("1.2.0", self("1.2.0"), ra, rb, rc, rd, re, rz);
		ok(go(), "asked with the next version");
		has("lost ones are back", "agartha-1.2.0.jar", "ra-1.jar", "rb-1.jar", "rc-1.jar", "rd-1.jar", "re-1.jar");
		ok(!go(), "then nothing");
		System.out.println("the window opens although Minecraft calls itself headless");
		var build = Updater.class.getDeclaredMethod("command", Path.class, String.class, String.class);
		build.setAccessible(true);
		System.clearProperty("agartha.test.headless");
		ok(!build.invoke(session(), Path.of("x"), "Main", "-Xmx64m").toString().contains("headless"), "not passed on");
		System.setProperty("agartha.test.headless", "true");
		fresh("settings of other mods");
		Path own = Files.createDirectories(dir.resolve("config/subtle_effects")).resolve("general.toml");
		Files.writeString(own, "mine");
		Settings.writeMissing(dir.resolve("config"));
		ok(Files.readString(own).equals("mine"), "the player's file stays");
		ok(Files.readString(dir.resolve("config/subtle_effects/entities.toml")).contains("splashEffects = false"), "a missing file is written");
		ok(Files.readString(dir.resolve("config/visuality.json")).contains("\"enabled\": false"), "one outside a folder too");
		ok(Files.readString(dir.resolve("config/effectual.json")).contains("\"mouthSteam\": false"), "effectual overlaps off");
		ok(Files.readString(dir.resolve("config/smoothswapping.json")).contains("\"animation_speed\": 300"), "smooth swapping speed and curve");

		System.out.println(oks + " ok, " + fails + " failed");
		System.exit(fails);
	}
}
