"""Tests of the server.local.json part of ./pack server with tiny fake jars, so that they need no network and no Gradle.
Run with ./pack check."""
import argparse, contextlib, importlib.machinery, importlib.util, io, json, pathlib, tempfile, unittest, zipfile
from unittest import mock

ROOT = pathlib.Path(__file__).resolve().parent.parent.parent
loader = importlib.machinery.SourceFileLoader("pack_tool", str(ROOT / "pack"))
pack = importlib.util.module_from_spec(importlib.util.spec_from_loader("pack_tool", loader))
loader.exec_module(pack)


def jar(path, name, content=""):
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w") as out:
        out.writestr("plugin.yml", f"name: {name}\n")
        out.writestr("content", content)
    return path


class Case(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = pathlib.Path(temporary.name)
        self.plugins = self.root / "server" / "plugins"
        self.plugins.mkdir(parents=True)
        self.listing = self.root / "server.local.json"
        self.new = jar(self.root / "jars" / "ExamplePlugin-2.jar", "ExamplePlugin", "2")

    def list(self, *entries):
        self.listing.write_text(json.dumps({"plugins": [{"plugin": p, "why": "An example", "file": f} for p, f in entries]}))

    def put(self, check):
        installed = {}
        for file in sorted(self.plugins.glob("*.jar")):
            installed.setdefault(pack.plugin_name(file), []).append(file)
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            problems = pack.put_plugins(pack.local_plugins(self.listing), lambda p: p["path"], installed, self.plugins, check)
        return problems, out.getvalue().split()[0]

    def files(self):
        return sorted(file.name for file in self.plugins.iterdir())

    def test_missing(self):
        self.list(("ExamplePlugin", "jars/ExamplePlugin-2.jar"))  # relative to the folder of the list
        self.assertEqual(self.put(True), (1, "missing"))
        self.assertEqual(self.files(), [])
        self.assertEqual(self.put(False), (0, "added"))
        self.assertEqual(self.files(), [self.new.name])

    def test_differs_replaced_ok(self):
        jar(self.plugins / "ExamplePlugin-1.jar", "ExamplePlugin", "1")
        self.list(("ExamplePlugin", str(self.new)))
        self.assertEqual(self.put(True), (1, "differs"))
        self.assertEqual(self.files(), ["ExamplePlugin-1.jar"])
        self.assertEqual(self.put(False), (0, "replaced"))
        self.assertEqual(self.files(), [self.new.name])
        self.assertEqual(self.put(True), (0, "ok"))

    def refused(self, message, file):
        """The whole command stops at the second entry, and the good first one is not installed."""
        jar(self.root / "jars" / "OtherPlugin.jar", "OtherPlugin")
        self.list(("ExamplePlugin", str(self.new)), ("SamplePlugin", file))
        nothing = self.root / "server.json"
        nothing.write_text('{"plugins": []}')
        with mock.patch.multiple(pack, SERVER=nothing, SERVER_LOCAL=self.listing, gradle=mock.DEFAULT) as mocked:
            with self.assertRaisesRegex(SystemExit, message):
                pack.command_server(argparse.Namespace(folder=str(self.plugins), check=False))
        mocked["gradle"].assert_not_called()
        self.assertEqual(self.files(), [])

    def test_wrong_name(self):
        self.refused("is OtherPlugin, not SamplePlugin", "jars/OtherPlugin.jar")

    def test_absent_path(self):
        self.refused("there is no file", "jars/absent.jar")


if __name__ == "__main__":
    unittest.main()
