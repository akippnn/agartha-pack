# Agartha pack

Emotes, voice chat, music discs, pictures, custom player models and more for the Agartha server, for Minecraft 26.4.1.

## Install

Use the file for your mod loader. The Fabric file does nothing on NeoForge, and the NeoForge file does nothing on Fabric.

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) or [NeoForge](https://neoforged.net/) for Minecraft 26.4.1.
2. From the [latest release](https://github.com/akippnn/agartha-pack/releases/latest), download both of these:
   - **`Agartha-Fabric-….jar`** if you use Fabric, or **`Agartha-NeoForge-….jar`** if you use NeoForge
   - **`PlayerAnimationLibMerged-….jar`**, which works with both but refuses to run inside another jar
3. Put both files in your Minecraft `mods` folder. Remove any older `Agartha` file, then start the game.

To leave some mods out, use `Agartha-Fabric-…-mods.zip` or `Agartha-NeoForge-…-mods.zip` instead. Copy the files you want
from its `mods` folder. Always keep `agartha-helper`, and on Fabric also `fabric-api`. Don't use a zip together with the
single Agartha file.

| Key | Opens |
|---|---|
| J | Agartha menu |
| B | Emotes |
| V | Voice chat |

All keys can be changed in Options > Controls.

## Is it safe?

- The included mods are their authors' unmodified files, downloaded from Modrinth and checked against its checksums.
  There are two exceptions, both on NeoForge: ImageFrame Client is [our own port](imageframe-neoforge/NOTICE.md), and
  ImmediatelyFast has one line changed so that it accepts Minecraft 26.4.1 (see `patch` in `pack.json`).
  `CREDITS.md` in each release lists every mod, its licence and its source.
- GitHub builds each release from this repository. Compare a file's SHA-256 with `SHA256SUMS`, or run
  `gh attestation verify Agartha-Fabric-1.1.1.jar --repo akippnn/agartha-pack`.
- The helper mod tells the server its version and whether you use a paid Minecraft account, shows menus and notices the server sends, and adds a join button to the
  title screen. It never downloads or updates anything. Links open only after Minecraft asks you.

## Build

Needs Java 25 and Python 3.

```bash
./pack search hats           # find a mod on Modrinth
./pack add chat-heads        # add it and everything it needs
./pack test                  # build, then open the game with the Fabric result
./pack release 1.2.0         # set the version, then commit and push the tag v1.2.0 to publish
```

`./pack --help` lists every command. The server plugin's menus and version rules are in `plugins/AgarthaPack/config.yml`.

## Licence

The helper mod, the server plugin and the build script are under the [MIT licence](LICENSE).
`imageframe-neoforge` is a modified copy of ImageFrame Client under the [GPL 3.0](imageframe-neoforge/LICENSE). Each included mod keeps its own.
