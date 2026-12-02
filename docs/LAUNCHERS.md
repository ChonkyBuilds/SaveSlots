# Launchers

SaveSlots sits between a game launcher and an emulator: the launcher starts SaveSlots instead of
the emulator, the player picks a save slot, SaveSlots swaps the save files and then starts the
real emulator with the launcher's original request.

**ES-DE** is supported out of the box: setup finds your emulators from ES-DE's own configuration
and writes `saveslots_*` alternative emulators into ES-DE, and the slot picker shows ES-DE's game
names and cover art.

**Any other launcher** works too: point it at SaveSlots with the game (below). The first time
a game from a folder arrives, SaveSlots runs a short **setup wizard**: which installed app is the
emulator, which system, and where the saves are (found automatically for emulators SaveSlots
recognises, such as RetroArch, DraStic, melonDS and Azahar; otherwise you pick the save folder
and SaveSlots keeps the files named after each game). The answer applies to every game in that
folder (or just that game), and can be changed from the game menu (Start) or removed in
settings under Launcher integrations → Other launchers. Game names and cover art come only from
launchers SaveSlots has an integration for; otherwise the picker shows the ROM's file name.

## Using another launcher (the launch contract)

In your launcher, add a custom emulator / "player" that starts `com.saveslots/.MainActivity`
with **exactly the intent you would use for the real emulator** (same action, data, extras;
for RetroArch that includes the core). SaveSlots needs:

| What | How |
|---|---|
| The ROM | `ROM_PATH` extra with its file path, or the intent's data as a `file://` or device-storage `content://` URI |
| `SS_PROFILE` extra | Optional: a profile ID from SaveSlots setup (shown on each ES-DE emulator card, e.g. `nds/drastic`) to skip the wizard and use that setup |

After a slot is chosen, SaveSlots relays the intent unchanged, minus the two extras above, to the
emulator chosen in the wizard (or named by the profile). Equivalent `adb` command, for testing:

```sh
adb shell am start -n com.saveslots/.MainActivity \
  -d 'content://com.android.externalstorage.documents/tree/primary%3AROMs%2Fnds/document/primary%3AROMs%2Fnds%2FGame.nds'
```

Notes:

- Don't add URI-grant flags: SaveSlots holds no grant to pass on (ES-DE doesn't use them either;
  emulators read ROMs through their own folder access).
- If your launcher starts emulators with `ACTIVITY_CLEAR_TASK` / `CLEAR_TOP`, keep those flags:
  SaveSlots passes them on to the emulator.
- To have the wizard recognise another emulator, add an `<app component="package/.Activity"/>`
  line to its save definition (`app/src/main/assets/emulators/`).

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
}
```

- **`id`**: stable; it also names your settings, your profiles and your launches. Put
  `SS_LAUNCHER=<id>` in the launch options you write (ES-DE's commands include
  `%EXTRA_SS_LAUNCHER%=esde`); SaveSlots then asks only you for that game's metadata. Launches
  without it (set up by hand) ask every integration in order.
- **`metadata`**: the game's display name and cover image path from the launcher's own data
  (gamelists, media folders, databases), or null if you don't know the game (SaveSlots then shows
  the ROM's file name). Called off the main thread.
- **`config`** (optional): `isWritten()` and `write(profiles)`. `write` gets every profile; write
  only yours (`launcherId == id`, see Profiles).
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
  ES-DE's folders first, then shows its page with what an earlier install left behind already
  ticked (its old `es_systems.xml` entries), and finishes on "Write ES-DE configuration". A wizard
  should reuse what it finds (the launcher's config, your settings restored from SaveSlots' config
  file) rather than ask again.
- `SetupHost` lends the system folder picker (`pickFolder`) and setup's message dialog
  (`showMessage(text, onDismiss)`, e.g. to finish once the user has read what was written).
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

### Profiles

A profile (`ProfileEntity`) is one emulator for one system plus where it keeps saves; it's what a
launch's `SS_PROFILE` names. Profiles you create carry `launcherId = id`, so your page, your
status and `config.write` work with yours only (launch-wizard profiles have `launcherId = ""`).
Prefix their ids with yours, `"mylauncher:nds/drastic"`, so they never collide with ES-DE's
(`nds/drastic`). For the save location use `SaveLocationGuesser` and offer the change menu
(`SaveFolderMenu`), as `EsDeSetupViewModel` does. Profiles are saved in the config file and
restored with it.

Guidelines:

- The slot logic must not depend on any launcher: from the slot picker on, everything works the same
  whichever launcher called.
- Never write into a launcher's config without the user pressing a button for it, and back up
  files you replace (see `EsDeConfigWriter`).
- Test with fake games only (`dev.ps1 fixture`), never real saves.
