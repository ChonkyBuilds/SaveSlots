# Launchers

SaveSlots sits between a game launcher and an emulator: the launcher starts SaveSlots instead of
the emulator, the player picks a save slot, SaveSlots swaps the save files and then starts the
real emulator with the launcher's original request.

**ES-DE** is supported out of the box: setup finds your emulators from ES-DE's own configuration
and writes `saveslots_*` alternative emulators into ES-DE, and the slot picker shows ES-DE's game
names and cover art.

**Any other launcher** can use SaveSlots too, by configuring a custom emulator by hand (below).
Everything works the same, except that game names and cover art come only from launchers
SaveSlots has an integration for; otherwise the picker shows the ROM's file name.

Setup itself currently needs ES-DE installed: it is where SaveSlots learns which systems and
emulators exist.

## Using another launcher (the launch contract)

1. In SaveSlots setup, enable the emulator for the system. Its card shows a
   **Profile ID for other launchers**, e.g. `nds/drastic`.
2. In your launcher, add a custom emulator / "player" that starts
   `com.saveslots/.MainActivity` with **exactly the intent you would use for the real emulator**
   (same action, data, extras), plus:

| Extra | Value |
|---|---|
| `SS_PROFILE` | The profile ID from step 1 (required) |
| `ROM_PATH` | The ROM's file path, e.g. `/storage/emulated/0/ROMs/nds/Game.nds` (optional if the intent's data is the ROM) |

If `ROM_PATH` is missing, SaveSlots takes the ROM from the intent's data: a `file://` URI or a
device-storage `content://` URI (as produced by Android's file picker and most launchers).

After a slot is chosen, SaveSlots relays the intent unchanged, minus the two extras above, to the
emulator named in the profile. Equivalent `adb` command, for testing:

```sh
adb shell am start -n com.saveslots/.MainActivity \
  -d 'content://com.android.externalstorage.documents/tree/primary%3AROMs%2Fnds/document/primary%3AROMs%2Fnds%2FGame.nds' \
  --es SS_PROFILE nds/drastic
```

Notes:

- Don't add URI-grant flags: SaveSlots holds no grant to pass on (ES-DE doesn't use them either;
  emulators read ROMs through their own folder access).
- If your launcher starts emulators with `ACTIVITY_CLEAR_TASK` / `CLEAR_TOP`, keep those flags:
  SaveSlots passes them on to the emulator.

## Adding a launcher integration (for contributors)

An integration lets SaveSlots offer more for a particular launcher. It is a class implementing
`LauncherIntegration` (`app/src/main/java/com/saveslots/launcher/LauncherIntegration.kt`),
registered in `SaveSlotsApp.launchers`. Look at the ES-DE one in `launcher/esde/` as an example.

```kotlin
interface LauncherIntegration {
    val id: String                                  // "mylauncher"
    val name: String                                // "My Launcher"
    suspend fun metadata(rom: File, system: String): GameInfo? = null   // name + cover art
    val config: LauncherConfig? get() = null        // write SaveSlots' entries into its config
}
```

- **`metadata`**: return the game's display name and cover image path from the launcher's own
  metadata (gamelists, media folders, databases), or null if it doesn't know the game. Integrations
  are asked in order; the first non-null answer wins, then the ROM file name is used.
- **`config`** (optional): if the launcher has a config SaveSlots can write, implement
  `isWritten()` and `write(profiles)` so users don't have to set things up by hand. Each
  `ProfileEntity` has the system, the real emulator's component and the launch command it was
  derived from.

Guidelines:

- Keep everything launcher-specific inside `launcher/<name>/`; the slot logic must not depend on
  any launcher.
- Never write into a launcher's config without the user pressing a button for it, and back up
  files you replace (see `EsDeConfigWriter`).
- Test with fake games only (`dev.ps1 fixture`), never real saves.
