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

An integration lets SaveSlots offer more for a particular launcher. It is a class implementing
`LauncherIntegration` (`app/src/main/java/com/saveslots/launcher/LauncherIntegration.kt`),
registered in `SaveSlotsApp.launchers`. Keep everything for your launcher in
`launcher/<name>/`; the ES-DE one in `launcher/esde/` is the complete example.

```kotlin
interface LauncherIntegration {
    val id: String                                  // "mylauncher"
    val name: String                                // "My Launcher"
    suspend fun metadata(rom: File, system: String): GameInfo? = null   // name + cover art
    val config: LauncherConfig? get() = null        // write SaveSlots' entries into its config
    val setup: LauncherSetup? get() = null          // its row + page in SaveSlots setup
}
```

- **`id`** — also tells SaveSlots who launched a game: put `SS_LAUNCHER=<id>` in the launch options
  your integration writes (ES-DE's commands include `%EXTRA_SS_LAUNCHER%=esde`). SaveSlots then asks
  only your integration for that game's metadata. Launches without it (set up by hand) ask every
  integration in order.
- **`metadata`** — return the game's display name and cover image path from the launcher's own
  metadata (gamelists, media folders, databases), or null if you don't know the game; SaveSlots
  then shows the ROM's file name.
- **`config`** (optional) — if the launcher has a config SaveSlots can write, implement
  `isWritten()` and `write(profiles)`. `write` gets every profile; pick the ones that belong to your
  launcher (profiles made by the launch wizard have `matchKind == "MANUAL"`).
- **`setup`** (optional) — your launcher's part of SaveSlots setup:

```kotlin
interface LauncherSetup {
    @Composable fun status(): LauncherStatus                  // the row's status line
    @Composable fun Page(host: SetupHost, modifier: Modifier) // your page, below setup's title bar
}
```

  Setup lists every registered integration under **Launcher integrations**; your row shows
  `status()` and opens `Page`. Setup draws the title bar and handles back (B); your page draws the
  rest, including its own buttons. Keep its state in your own view model
  (`viewModel<MyLauncherSetupViewModel>()` returns the same instance to `status` and `Page`).
  `SetupHost` lends you the system folder picker and setup's message dialog. For a consistent look,
  use setup's building blocks in `ui/SetupWidgets.kt` (`Section`, `FolderRow`, `RadioRow`, `Banner`,
  `SaveFolderMenu`) and `focusRing()` on every focusable row so it works with a controller.

Guidelines:

- The slot logic must not depend on any launcher: from the slot picker on, everything works the same
  whichever launcher called.
- Never write into a launcher's config without the user pressing a button for it, and back up
  files you replace (see `EsDeConfigWriter`).
- Test with fake games only (`dev.ps1 fixture`), never real saves.
