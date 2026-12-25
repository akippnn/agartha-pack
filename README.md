# Agartha pack

Emotes, voice chat, music discs, pictures, custom player models and more for the Agartha server, for Minecraft 26.4.1.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) or [NeoForge](https://neoforged.net/) for Minecraft 26.4.1.
2. From the [latest release](https://github.com/akippnn/agartha-pack/releases/latest), download **one** file:
   **`Agartha-Fabric-….jar`** if you use Fabric, or **`Agartha-NeoForge-….jar`** if you use NeoForge.
3. Put it in your Minecraft `mods` folder. Delete older files there that start with `Agartha` or `PlayerAnimationLib` first.
4. Start the game and click **Download mods**. When it is done, click **Quit to finish** and start the game again.

To switch mods off, click **Agartha mods** on the title screen.

If the game can't download the mods, open "Backup files" in the [list of releases](https://github.com/akippnn/agartha-pack/releases).
It has a zip with the mods in one download, and files for Prism Launcher and the Modrinth App.

## Updates

The game looks for updates when it starts and downloads them while you play. **Update ready** then appears on the title
screen. Click it to see how many mods change, and choose **Restart to update** or **Later**. You can join without updating.

- Mods you switched off stay off, and mods you deleted stay deleted.
- Your own mods are never changed. `config/agartha-installed.json` lists what the pack installed.
- If an update is interrupted, the game finishes it the next time you close it.
- For a new Minecraft version, download the new Agartha file from the latest release yourself.

## Keys

| Key | Opens |
|---|---|
| J | Agartha menu |
| B | Emotes |
| V | Voice chat |

All keys can be changed in Options > Controls.

## Is it safe?

- The mods are their authors' unmodified files. The game downloads them from Modrinth. A mod that we changed in a
  [fork](#forks) is downloaded from the release of that fork, and `CREDITS.md` links the original.
  There are two other exceptions, both on NeoForge: ImageFrame Client is [our own port](imageframe-neoforge/NOTICE.md), and
  ImmediatelyFast has one line changed so that it accepts Minecraft 26.4.1 (see `patch` in `pack.json`).
  `CREDITS.md` in the backup files lists every mod, its licence and its source.
- The game downloads only over https and only from Modrinth and GitHub. The list of mods comes from the latest release here,
  and a file is only installed if its SHA-512 is the one in that list.
- GitHub builds each release from this repository. Compare a file's SHA-256 with the list in the release, or run
  `gh attestation verify Agartha-Fabric-1.3.0.jar --repo akippnn/agartha-pack`.
- The helper mod tells the server its version and whether you use a paid Minecraft account, shows menus and notices the server sends, and adds a join button to the
  title screen. It installs and updates only the pack's mods, after you click. Links open only after Minecraft asks you.

## Build

Needs Java 25 and Python 3.

```bash
./pack search hats           # find a mod on Modrinth
./pack add chat-heads        # add it and everything it needs
./pack test                  # build, then open the game with the Fabric result
./pack release 1.2.0         # set the version, then commit and push the tag v1.2.0 to publish
```

A mod with `"download": "modrinth"` in `pack.json` is only in the list that the game reads, with its Modrinth address. Use it
when the licence does not allow copies in our files. `./pack add` sets it by itself, and `./pack build` stops if such a mod
ends up in `dist/`. Every Monday a workflow runs `./pack update` and opens a pull request if there are newer versions.

`./pack --help` lists every command. The server plugin's menus and version rules are in `plugins/AgarthaPack/config.yml`.
`./pack check` runs the tests that need no network and no game. GitHub runs them, and the build, on every push to `main` or
`feature/**` and on every pull request.

## Server

A server needs plugins too: without them, others don't see custom player models or emotes, for example. `server.json` lists them.
Stop the server, then run this with its folder. It adds what is missing and replaces versions that differ:

```bash
./pack server ~/minecraft-server          # install every plugin
./pack server ~/minecraft-server --check  # change nothing, only say what is missing
```

When you add a feature that needs a plugin, add the plugin to `server.json` in the same change.

Plugins that are not for this public repository go in `server.local.json` beside it, which git ignores:
`{"plugins": [{"plugin": "ExamplePlugin", "why": "An example", "file": "~/jars/ExamplePlugin.jar"}]}`.
`plugin` is the name in the jar's `plugin.yml`, and `file` is a jar on your computer, counted from the folder of the list if
it is relative. The command installs and checks these like the others.

## Forks

When we change a mod, we publish the change as a fork under the same licence, in a public repository of its own.
The fork builds the files, and the pack takes them from there. Use this when a mod needs a change that its author has not
released yet.

1. Fork the mod in the account `akippnn`. Add a GitHub workflow that builds the jars and a `SHA256SUMS` file when a tag
   that starts with `agartha-` is pushed, and publishes them as a release (for example `agartha-3.1.3-mc26.3`).
2. Add the mod to `pack.json` with a `"fork"` entry (`repo`, `original`, `title`, `licence`, `tag`, `version`, and `needs`
   for mods it needs), then run `./pack fork SLUG`. It reads the newest `agartha-` release, checks the files against
   `SHA256SUMS` and writes the file names and checksums into `pack.json`. A loader without a file gets `null`.
3. Build and test as usual. Each week `./pack update` leaves forks alone, but says when the original on Modrinth has a version
   for our Minecraft, and then the fork can go.

## Licence

The helper mod, the server plugin and the build script are under the [MIT licence](LICENSE).
`imageframe-neoforge` is a modified copy of ImageFrame Client under the [GPL 3.0](imageframe-neoforge/LICENSE). Each included mod keeps its own.
