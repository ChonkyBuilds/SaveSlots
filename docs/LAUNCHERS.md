# Launchers

SaveSlots sits between a game launcher and an emulator: the launcher starts SaveSlots instead of
the emulator, the player picks a save slot, SaveSlots swaps the save files and then starts the
real emulator with the launcher's original request.

**ES-DE** is supported out of the box: setup finds your emulators from ES-DE's own configuration
and writes "SaveSlots: …" alternative emulators into ES-DE, and the slot picker shows ES-DE's game
names and cover art.

**Any other launcher** works too: point it at SaveSlots with the game (below). The first time
a game from a folder arrives, SaveSlots runs a short **setup wizard**: which installed app is the
emulator, which system, and where the saves are (found automatically for emulators SaveSlots
recognises, such as RetroArch, DraStic, melonDS and Azahar; otherwise you pick the save folder
and SaveSlots keeps the files named after each game). The answer applies to every game in that
folder (or just that game), and can be changed from the game menu (Start) or removed in
settings under Launcher integrations → Other launchers. Game names and cover art come only from
launchers SaveSlots has an integration for; otherwise the picker shows the ROM's file name.

**Daijishō** is supported too: in setup, tick the emulators to play through SaveSlots per platform
and press **Write Daijishō platform files**. SaveSlots writes `SaveSlots-<platform>.json` per
platform into `daijishou/` in the SaveSlots folder, built from Daijishō's own platform (scrapers,
box art), with one "SaveSlots: …" player per ticked emulator. The page offers two kinds:
- **Separate SaveSlots platforms** (default): a new "… (SaveSlots)" platform with its own id, so it
  never replaces yours and Daijishō's platform updates leave it alone. In Daijishō: Settings →
  Library → Import platform, pick the file, then on the new platform Paths → add the folder with
  its games → Sync.
- **Add to Daijishō's platforms** (asks first): Daijishō's platform, same id, with the SaveSlots
  players after its own. Importing it with **Replace** keeps the platform's folders, games and play
  stats but erases your own changes to it, and a Daijishō platform update removes the SaveSlots
  players (import again).

Either way, pick a SaveSlots player per game (Edit item → Custom player) or for the platform.
Re-importing with Replace keeps folders and games. When a platform is no longer written that way,
the Write message says what to do in Daijishō: delete a separate platform, or import
`Daijishou-<platform>.json` (Daijishō's own platform) to take the players away. Daijishō's media
is in its private storage, so the slot picker shows the ROM's file name.

## Using another launcher (the launch contract)

In your launcher, add a custom emulator / "player" that starts `com.saveslots/.MainActivity`
with **exactly the intent you would use for the real emulator** (same action, data, extras;
for RetroArch that includes the core). SaveSlots needs:

| What | How |
|---|---|
| The ROM | `ROM_PATH` extra with its file path, or the intent's data as a `file://` or device-storage `content://` URI |
| `SS_PROFILE` extra | Optional: a launch option ID from SaveSlots setup (shown on each ES-DE emulator card, e.g. `nds/drastic`) to skip the wizard and use that platform and app |

Without `SS_PROFILE`, the first launch from a ROM's folder runs the launch wizard: which app, which
platform, and (while SaveSlots' guess for that app isn't confirmed) where it keeps saves. Its
answer is remembered for the folder or the ROM. Where an app keeps a platform's saves is shared by
every launcher (Setup → Emulators). After a slot is chosen, SaveSlots relays the intent unchanged,
minus the extras above, to the emulator chosen in the wizard (or named by the launch option). Equivalent `adb` command, for testing:

```sh
adb shell am start -n com.saveslots/.MainActivity \
  -d 'content://com.android.externalstorage.documents/tree/primary%3AROMs%2Fnds/document/primary%3AROMs%2Fnds%2FGame.nds'
```

Notes:

- Don't add URI-grant flags: SaveSlots holds no grant to pass on (ES-DE doesn't use them either;
  emulators read ROMs through their own folder access).
- If your launcher starts emulators with `ACTIVITY_CLEAR_TASK` / `CLEAR_TOP`, keep those flags:
  SaveSlots passes them on to the emulator.
- To have SaveSlots know where another emulator keeps saves, add an `<app package="…"/>` line to
  a save definition (`app/src/main/assets/emulators/`, format at the top of `drastic.xml`), or put
  a definition in `{SaveSlots folder}/emulators/`. Without one the app still works: each game's
  save files are picked once in the slot picker.

## Adding a launcher integration (for contributors)

An integration lets SaveSlots offer more for a particular launcher: game names and cover art,
writing SaveSlots' emulator entries into the launcher's config, and its own page in setup and step
in the setup wizard. Keep everything for your launcher in `launcher/<name>/`; the ES-DE one in
`launcher/esde/` is the complete example. Nothing outside your folder needs to change except
registering it in `SaveSlotsApp`:

```kotlin
val myLauncher by lazy { MyLauncherIntegration(prefs.launcher("mylauncher")) }
val launchers by lazy { Launchers(listOf<LauncherIntegration>(esde, myLauncher)) }
```

### The interface

```kotlin
interface LauncherIntegration {                     // launcher/LauncherIntegration.kt
    val id: String                                  // "mylauncher"
    val name: String                                // "My Launcher"
    suspend fun metadata(rom: File, system: String): GameInfo? = null   // name + cover art
    val config: LauncherConfig? get() = null        // write SaveSlots' entries into its config
    val setup: LauncherSetup? get() = null          // its row, page and wizard step in setup
    suspend fun platforms(): Set<String> = emptySet()           // platforms it has games for
    suspend fun roms(platform: String): List<File> = emptyList()  // those games (save guesses, counts)
}
```

- **`id`**: stable; it also names your settings, your profiles and your launches. Put
  `SS_LAUNCHER=<id>` in the launch options you write (ES-DE's commands include
  `%EXTRA_SS_LAUNCHER%=esde`); SaveSlots then asks only you for that game's metadata. Launches
  without it (set up by hand) ask every integration in order.
- **`metadata`**: the game's display name and cover image path from the launcher's own data
  (gamelists, media folders, databases), or null if you don't know the game (SaveSlots then shows
  the ROM's file name). Called off the main thread.
- **`config`** (optional): `isWritten()` and `write(profiles)`. `write` gets every launch option;
  write only yours (`launcherId == id`, see Launch options).
- **`platforms` / `roms`** (optional): the Emulators page lists the platforms you have games for
  first, and guesses and counts existing saves from your ROMs. Platforms are ES-DE's system names;
  `SaveSlotsApp.platforms` has every platform's name, ROM extensions and the emulator apps that run
  it (`emulatorComponents`), from a bundled snapshot of ES-DE's systems, so you don't need ES-DE
  installed for them.
- **`setup`** (optional): see below.

### Setup: status row, page and wizard step

```kotlin
interface LauncherSetup {                           // launcher/LauncherSetup.kt
    @Composable fun status(): LauncherStatus                   // one line about your state
    @Composable fun Page(host: SetupHost, modifier: Modifier)  // your settings page
    @Composable fun Wizard(host: SetupHost, modifier: Modifier, onDone: () -> Unit)  // default: Page + Done
}
```

Where they appear:

| | Setup (app drawer) | Setup wizard (after installing, or "Run the setup wizard again") |
|---|---|---|
| `status()` | your row under **Launcher integrations** (`attention = true` shows it gold: something to do) | your row in the **Launchers** step |
| `Page` | opened from your row | only through the default `Wizard` |
| `Wizard` | | opened from your row in the Launchers step; call `onDone()` when finished |

- SaveSlots draws the title bar and handles B: on your page and on your wizard's first screen B
  goes back. A wizard with several screens handles B itself on the later ones (`BackHandler`;
  yours takes precedence while composed).
- Override `Wizard` when first-time setup differs from editing settings. The ES-DE one asks for
  ES-DE's folders first, then shows its page and finishes on "Write ES-DE configuration". A wizard
  should reuse what it finds (your settings and launch options restored from SaveSlots' config
  file) rather than ask again.
- `SetupHost` lends the system folder picker (`pickFolder`), setup's message dialog
  (`showMessage(text, onDismiss)`, e.g. to finish once the user has read what was written) and
  `openEmulators()` (only where `canOpenEmulators`: setup, not the wizard) to link to the
  Emulators page.
- Keep state in your own view model: `viewModel<MyLauncherSetupViewModel>()` returns the same
  instance to `status`, `Page` and `Wizard` while setup (or the wizard) is open. Re-read your
  settings when the wizard opens: it may just have restored them.
- For a consistent look use the building blocks in `ui/SetupWidgets.kt` (`Section`, `FolderRow`,
  `RadioRow`, `Banner`, `SaveFolderMenu`) and `focusRing()` on every focusable row, so everything
  works with a controller; give the main button focus (`FocusRequester`) so A presses it.

### Settings

Take a `LauncherSettings` (`prefs.launcher(id)`) in your constructor and keep every setting of
yours there (`string(key, default)` as a Flow, `get`, `set`). They're stored under your id and
saved in SaveSlots' config file (`{SaveSlots folder}/config/saveslots.json`) with the rest of the
setup, so they survive reinstalling and the wizard finds them restored. ES-DE keeps its folder and
ROMs folder there (`dir`, `romDir`).

### Launch options and emulator setups

Your page only deals with **launch options**: a launch option (`LauncherProfileEntity`) is one
emulator app for one platform as your launcher offers it, with the command written into its
config; it's what a launch's `SS_PROFILE` names. Yours carry `launcherId = id`, so your page, your
status and `config.write` work with yours only. Prefix their ids with yours,
`"mylauncher:nds/drastic"`, so they never collide with ES-DE's (`nds/drastic`).

Where the app keeps saves is not yours to store: that's its **emulator setup**
(`EmulatorSetupEntity`, platform + package), shared by every launcher and edited in Setup →
Emulators. When the user enables a launch option, call `emulatorSetups.ensure(platform, package,
savesLike, roms)` so it gets SaveSlots' guess (marked for checking); show its state and link to
the Emulators page, as `EsDeSetupViewModel` / `EsDeSetup` do. Both are saved in the config file
and restored with it.

Guidelines:

- The slot logic must not depend on any launcher: from the slot picker on, everything works the same
  whichever launcher called.
- Never write into a launcher's config without the user pressing a button for it, and back up
  files you replace (see `EsDeConfigWriter`).
- Test with fake games only (`dev.ps1 fixture`), never real saves.
