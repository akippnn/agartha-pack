# Agartha pack

Emotes, voice chat, music discs, pictures, custom player models and more for the Agartha server, for Minecraft 26.4.1.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) for Minecraft 26.4.1.
2. From the [latest release](https://github.com/akippnn/agartha-pack/releases/latest), download **`Agartha.jar`** and
   **`PlayerAnimationLibMerged-….jar`**. Both are needed: the second one refuses to run inside another jar.
3. Put both files in your Minecraft `mods` folder and start the game with the Fabric profile.

To leave some mods out, use `Agartha-mods.zip` instead. Copy the files you want from its `mods` folder and always keep
`agartha-helper` and `fabric-api`. Don't use the zip and `Agartha.jar` together.

| Key | Opens |
|---|---|
| J | Agartha menu |
| B | Emotes |
| V | Voice chat |

All keys can be changed in Options > Controls.

## Is it safe?

- The included mods are their authors' unmodified files, downloaded from Modrinth and checked against its checksums.
  `CREDITS.md` in each release lists every mod, its licence and its source.
- GitHub builds each release from this repository. Compare a file's SHA-256 with `SHA256SUMS`, or run
  `gh attestation verify Agartha.jar --repo akippnn/agartha-pack`.
- The helper mod tells the server its version, shows menus and notices the server sends, and adds a join button to the
  title screen. It never downloads or updates anything. Links open only after Minecraft asks you.

## Build

Needs Java 25 and Python 3.

```bash
./pack search hats           # find a mod on Modrinth
./pack add chat-heads        # add it and everything it needs
./pack test                  # build, then open the game with the result
./pack release 1.1.0         # set the version, then commit and push the tag v1.1.0 to publish
```

`./pack --help` lists every command. The server plugin's menus and version rules are in `plugins/AgarthaPack/config.yml`.

## Licence

The helper mod, the server plugin and the build script are under the [MIT licence](LICENSE). Each included mod keeps its own.
