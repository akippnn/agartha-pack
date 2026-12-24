"""Tests of the fork commands in ./pack against a fake GitHub and a fake Modrinth, so that they need no network.
Run with ./pack check."""
import hashlib, importlib.machinery, importlib.util, io, json, pathlib, tempfile, unittest, zipfile
from unittest import mock

ROOT = pathlib.Path(__file__).resolve().parent.parent
loader = importlib.machinery.SourceFileLoader("pack_tool", str(ROOT / "pack"))
pack = importlib.util.module_from_spec(importlib.util.spec_from_loader("pack_tool", loader))
loader.exec_module(pack)

REPO = "akippnn/FastQuit"
TAG = "agartha-3.1.3-mc26.3"
JARS = {"fastquit-fabric-3.1.3.jar": b"fabric jar", "fastquit-neoforge-3.1.3.jar": b"neoforge jar"}


def fork_entry(**changes):
    fork = {"repo": REPO, "tag": "agartha-0", "original": "https://modrinth.com/mod/fastquit", "title": "FastQuit", "licence": "MIT",
            "version": "0", "needs": ["lib"]}
    return {"slug": "fastquit", "why": "Quits worlds faster", "group": "Speed", "fork": {**fork, **changes}}


class Web:
    """Answers the addresses that the tool asks for, from a dictionary, and remembers what was asked."""

    def __init__(self, release_files=JARS, sums=None, tag=TAG):
        self.asked, self.pages = [], {}
        base = f"https://github.com/{REPO}/releases/download/{tag}/"
        assets = {name: base + name for name in release_files}
        files = {base + name: data for name, data in release_files.items()}
        sums = sums if sums is not None else "".join(f"{hashlib.sha256(d).hexdigest()}  {n}\n" for n, d in release_files.items())
        if sums:
            assets["SHA256SUMS"] = base + "SHA256SUMS"
            files[base + "SHA256SUMS"] = sums.encode()
        older = {"tag_name": "agartha-3.1.2-mc26.3", "draft": False, "assets": []}
        other = {"tag_name": "v9", "draft": False, "assets": []}
        releases = [other, {"tag_name": tag, "draft": False, "assets": [{"name": n, "browser_download_url": u} for n, u in assets.items()]}, older]
        self.pages = {f"https://api.github.com/repos/{REPO}/releases?per_page=30": json.dumps(releases).encode(), **files}

    def __call__(self, url):
        self.asked.append(url)
        if url not in self.pages:
            raise AssertionError("unexpected address " + url)
        return self.pages[url]


class Case(unittest.TestCase):
    def setUp(self):
        folder = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(lambda: __import__("shutil").rmtree(folder, ignore_errors=True))
        self.folder = folder
        patches = [mock.patch.object(pack, "CACHE", folder / "cache"), mock.patch.object(pack, "PACK", folder / "pack.json"),
                   mock.patch.object(pack, "ROOT", folder)]
        for patch in patches:
            patch.start()
            self.addCleanup(patch.stop)
        (folder / "gradle.properties").write_text("version=9.9.9\nloader_version=1\nneoforge_version=2\n")
        quiet = mock.patch("sys.stdout", io.StringIO())  # the commands print what they did
        quiet.start()
        self.addCleanup(quiet.stop)

    def write(self, *mods):
        pack.save({"minecraft": "26.4.1", "mods": list(mods)})

    def fork(self, web=None, slug="fastquit"):
        with mock.patch.object(pack, "fetch", web or Web()):
            pack.command_fork(mock.Mock(slug=slug))
        return next(m for m in pack.load()["mods"] if m["slug"] == slug)


class ForkCommand(Case):
    def test_takes_the_newest_agartha_release(self):
        self.write(fork_entry())
        mod = self.fork()
        self.assertEqual(mod["fork"]["tag"], TAG)
        self.assertEqual(mod["fork"]["version"], "3.1.3")
        for loader in ("fabric", "neoforge"):
            name = f"fastquit-{loader}-3.1.3.jar"
            self.assertEqual(mod[loader], {"file": name, "sha512": hashlib.sha512(JARS[name]).hexdigest()})
        self.assertEqual(mod["fork"]["needs"], ["lib"])

    def test_one_file_without_a_loader_in_its_name_goes_to_the_loaders_the_entry_lists(self):
        mod = fork_entry()
        mod["fabric"] = {}
        mod["neoforge"] = None
        self.write(mod)
        name = "fastquit-3.1.5+agartha.mc26.4.jar"
        found = self.fork(Web({name: b"one jar"}, tag="agartha-3.1.5-agartha.mc26.4"))
        self.assertEqual(found["fabric"], {"file": name, "sha512": hashlib.sha512(b"one jar").hexdigest()})
        self.assertIsNone(found["neoforge"])
        self.assertEqual((found["fork"]["tag"], found["fork"]["version"]), ("agartha-3.1.5-agartha.mc26.4", "3.1.5"))

    def test_one_file_and_no_loader_in_the_entry_stops_it(self):
        self.write(fork_entry())
        with self.assertRaises(SystemExit):
            self.fork(Web({"fastquit-3.1.5.jar": b"one jar"}))

    def test_versions_from_tags(self):
        for tag, version in (("agartha-1.19.0-agartha", "1.19.0"), ("agartha-3.1.3-mc26.3", "3.1.3"), ("agartha-2.0", "2.0")):
            mod = fork_entry()
            mod["fabric"] = {}
            self.write(mod)
            self.assertEqual(self.fork(Web({"x.jar": b"x"}, tag=tag))["fork"]["version"], version)

    def test_a_loader_without_a_file_becomes_null(self):
        self.write(fork_entry())
        web = Web({"fastquit-fabric-3.1.3.jar": b"fabric jar"})
        mod = self.fork(web)
        self.assertIsNone(mod["neoforge"])
        self.assertFalse(pack.supports(mod, "neoforge"))
        self.assertTrue(pack.supports(mod, "fabric"))

    def test_checksum_that_does_not_match_stops_it(self):
        self.write(fork_entry())
        wrong = f"{hashlib.sha256(b'other').hexdigest()}  fastquit-fabric-3.1.3.jar\n"
        with self.assertRaises(SystemExit):
            self.fork(Web({"fastquit-fabric-3.1.3.jar": b"fabric jar"}, sums=wrong))
        self.assertEqual(pack.load()["mods"][0]["fork"]["tag"], "agartha-0")

    def test_release_without_sums_stops_it(self):
        self.write(fork_entry())
        with self.assertRaises(SystemExit):
            self.fork(Web(sums=""))

    def test_only_forks(self):
        self.write({"slug": "lib", "why": "x", "fabric": "abc"})
        with self.assertRaises(SystemExit):
            self.fork(slug="lib")

    def test_token_goes_only_to_the_api(self):
        seen = []
        with mock.patch.dict(pack.os.environ, {"GH_TOKEN": "secret"}), mock.patch.object(pack.urllib.request, "urlopen") as opened:
            opened.return_value.__enter__.return_value.read.return_value = b"{}"
            pack.fetch("https://api.github.com/repos/x/y/releases")
            pack.fetch("https://github.com/x/y/releases/download/t/f.jar")
            seen = [call.args[0].get_header("Authorization") for call in opened.call_args_list]
        self.assertEqual(seen, ["Bearer secret", None])


class Download(Case):
    def entry(self):
        self.write(fork_entry())
        return self.fork()

    def test_download_checks_and_describes_the_file(self):
        mod = self.entry()
        web = Web()
        with mock.patch.object(pack, "fetch", web):
            path, project, version = pack.download(mod, "fabric")
        self.assertEqual(path.read_bytes(), JARS["fastquit-fabric-3.1.3.jar"])
        self.assertEqual((project["title"], project["slug"], project["license"]["id"]), ("FastQuit", "fastquit", "MIT"))
        self.assertEqual(project["source_url"], f"https://github.com/{REPO}")
        file = pack.modrinth_file(path, version)
        self.assertEqual(file["url"], f"https://github.com/{REPO}/releases/download/{TAG}/fastquit-fabric-3.1.3.jar")
        self.assertEqual(version["version_number"], "3.1.3")

    def test_download_stops_on_a_changed_file(self):
        mod = self.entry()
        web = Web({"fastquit-fabric-3.1.3.jar": b"changed", "fastquit-neoforge-3.1.3.jar": b"x"})
        shutil_cache = self.folder / "cache"
        __import__("shutil").rmtree(shutil_cache)
        with mock.patch.object(pack, "fetch", web), self.assertRaises(SystemExit):
            pack.download(mod, "fabric")
        self.assertFalse((shutil_cache / "forks" / "fabric" / "fastquit-fabric-3.1.3.jar").exists())

    def test_a_cached_file_is_not_downloaded_again(self):
        mod = self.entry()
        with mock.patch.object(pack, "fetch", side_effect=AssertionError("downloaded")):
            pack.download(mod, "neoforge")


class Lists(Case):
    def mods(self, loader="fabric"):
        self.write(fork_entry(), {"slug": "lib", "why": "A library", "fabric": "x"})
        mod = self.fork(Web())
        with mock.patch.object(pack, "fetch", Web()):
            fast = (mod, *pack.download(mod, loader))
        lib = ({"slug": "lib", "why": "A library", "fabric": "x"}, self.folder / "lib.jar",
               {"slug": "lib", "id": "LIB", "title": "Lib", "license": {"id": "MIT"}, "source_url": "https://example.org/lib"}, {"version_number": "1", "files": []})
        lib[1].write_bytes(b"lib")
        return [fast, lib], lib, fast

    def test_entry_has_the_github_address_and_the_needs(self):
        mods, _, _ = self.mods()
        listed = {e["id"]: e for e in pack.entries("9.9.9", mods)}
        self.assertEqual(listed["fastquit"]["url"], f"https://github.com/{REPO}/releases/download/{TAG}/fastquit-fabric-3.1.3.jar")
        self.assertEqual(listed["fastquit"]["needs"], ["lib"])
        self.assertTrue(listed["lib"]["url"].startswith("https://github.com/akippnn/agartha-pack/releases/"))

    def test_a_modrinth_mod_can_need_a_fork(self):
        mods, lib, fast = self.mods()
        lib[0]["needs"] = ["fastquit"]
        fast[0]["fork"]["needs"] = []
        self.assertEqual(pack.requirements(mods), {"fastquit": set(), "lib": {"fastquit"}})

    def test_credits(self):
        mods, _, fast = self.mods()
        row = pack.credit_row(*fast[:1], fast[2], fast[3], "fabric", "26.4.1")
        self.assertIn("[FastQuit](https://modrinth.com/mod/fastquit)", row)
        self.assertIn("| MIT |", row)
        self.assertIn(f"fork: https://github.com/{REPO}", row)
        self.assertIn("changed for Minecraft 26.4 in our fork", row)

    def test_build_leaves_the_fork_file_out_of_our_release_but_in_the_zip_and_lists_it_by_address(self):
        mods, _, _ = self.mods()
        for name in ("agartha-helper-9.9.9.jar", "agartha-helper-neoforge-9.9.9.jar"):
            for folder in ("fabric", "neoforge"):
                target = self.folder / folder / "build" / "libs" / name
                target.parent.mkdir(parents=True, exist_ok=True)
                with zipfile.ZipFile(target, "w") as out:
                    out.writestr("fabric.mod.json", "{}")
        plugin = self.folder / "plugin" / "build" / "libs" / "AgarthaPack-9.9.9.jar"
        plugin.parent.mkdir(parents=True)
        plugin.write_bytes(b"plugin")
        dist = self.folder / "dist" / "public"
        with mock.patch.object(pack, "load", wraps=pack.load):
            pack.build(dist, "9.9.9", {"fabric": mods, "neoforge": []})
        extras = dist.with_name("public-extras")
        self.assertFalse(any("fastquit" in p.name.lower() for p in extras.iterdir()))
        listed = json.loads((dist / "agartha-fabric.json").read_text())
        fast = next(f for f in listed["files"] if f["id"] == "fastquit")
        self.assertTrue(fast["url"].startswith(f"https://github.com/{REPO}/releases/download/"))
        with zipfile.ZipFile(extras / "Agartha-Fabric-9.9.9.zip") as archive:
            self.assertIn("mods/Agartha-fastquit-fabric-3.1.3.jar", archive.namelist())
            self.assertIn("changed for Minecraft 26.4 in our fork", archive.read("CREDITS.md").decode())
        with zipfile.ZipFile(extras / "Agartha-Fabric-9.9.9.mrpack") as archive:
            index = json.loads(archive.read("modrinth.index.json"))
            mine = next(f for f in index["files"] if "fastquit" in f["path"])
            self.assertEqual(mine["downloads"], [fast["url"]])
            self.assertEqual(set(mine["hashes"]), {"sha1", "sha512"})
            self.assertFalse([n for n in archive.namelist() if "fastquit" in n])


class Update(Case):
    def versions(self, loaders, game):
        return json.dumps([{"id": "V1", "loaders": loaders, "game_versions": [game], "version_number": "4"}]).encode()

    def note(self, original, **changes):
        self.write(fork_entry(**changes), {"slug": "lib", "why": "x", "fabric": "same"})
        mod = self.fork(Web())
        pages = {"https://api.modrinth.com/v2/project/fastquit/version": original}
        def get(url):
            if url in pages:
                return pages[url]
            if url.startswith("https://api.modrinth.com/v2/project/lib/version"):
                return json.dumps([{"id": "same", "loaders": ["fabric"], "game_versions": ["26.4.1"], "version_number": "1"}]).encode()
            raise AssertionError(url)
        out = io.StringIO()
        with mock.patch.object(pack, "fetch", get), mock.patch("sys.stdout", out):
            pack.command_update(None)
        return out.getvalue(), pack.load()["mods"][0]

    def test_note_when_the_original_has_caught_up(self):
        out, mod = self.note(self.versions(["fabric", "neoforge"], "26.4.1"))
        self.assertIn("fork: FastQuit has its own version for 26.4.1 now: the fork can go", out)
        self.assertEqual(mod["fork"]["tag"], TAG)

    def test_note_for_one_loader(self):
        out, _ = self.note(self.versions(["fabric"], "26.4.1"))
        self.assertIn("on Fabric now: the fork can go there", out)

    def test_no_note_while_the_original_is_behind(self):
        out, mod = self.note(self.versions(["fabric", "neoforge"], "26.3"))
        self.assertNotIn("fork:", out)
        self.assertEqual(mod["fabric"]["file"], "fastquit-fabric-3.1.3.jar")

    def test_original_that_is_not_on_modrinth(self):
        self.write(fork_entry())
        mod = self.fork()
        def missing(url):
            error = pack.urllib.error.HTTPError(url, 404, "no", {}, io.BytesIO())
            error.close()
            raise error
        with mock.patch.object(pack, "fetch", missing):
            self.assertIsNone(pack.fork_can_go(mod, "26.4.1"))


if __name__ == "__main__":
    unittest.main(verbosity=2)
