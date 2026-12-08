# SaveSlots

**Named save slots for every emulator on your Android handheld.**

Most emulators keep one save file per game. Want to start a fresh run of a game without losing your
old one, let someone else play their own file, or keep a "before the final boss" copy?
Usually that means digging through folders and renaming files by hand.

SaveSlots gives every game a list of named save slots, like the save screens on a PSP. It sits
between your game launcher (such as ES-DE) and the emulator. When you start a game, SaveSlots shows
its slots. Pick one and SaveSlots puts that slot's save where the emulator expects it, then starts
the emulator as usual. You play the game exactly as before, and the next time you launch it your
progress is already stored in the slot you played.

- **Any number of slots per game**, each with its own name: "Nuzlocke", "Main file", "Kid's game".
- **Works with the emulators you already use**: RetroArch (every core), DraStic, melonDS, Azahar /
  Citra / Lime3DS, and any other app, once you show SaveSlots where its saves are.
- **Made for handhelds**: everything works with a controller, and the slot list shows the game's cover
  art from ES-DE.
- **Shows what's in each slot** for supported games: Pokémon Generations 1 to 7 show the player
  name, play time, Pokédex count and badges.
- **Your saves stay yours**: slots are plain folders in `SaveSlots/saves` on your storage. They
  survive uninstalling, and you can back them up or sync them to another device.
- **Never loses progress**: SaveSlots stores the current save before it changes anything, checks
  every copy, and refuses to swap while the emulator is still running.

> SaveSlots changes files that hold your saves. It is careful about that, but back up any save you
> can't afford to lose before you start, as with any tool that does this.

## Requirements

- An Android 11 or newer device (phone or handheld such as Retroid, AYN Odin or Anbernic).
- A game launcher. **ES-DE** (EmulationStation Desktop Edition) is fully supported, **Daijishō**
  is supported, and any other launcher that can start a custom app works too.
- Your emulators, set up and working through that launcher already.

## Installing

1. Download the latest `SaveSlots_vX.Y.apk` from the **Releases** page of this repository.
2. Open it on your device and allow installing from that source when Android asks.
3. Open **Save Slots** from the app drawer. The setup wizard starts.

## First-time setup

The setup wizard walks you through everything once. You can redo any of it later by opening
SaveSlots from the app drawer.

1. **Permissions.** SaveSlots needs *All files access* to read and write emulator saves in other
   apps' folders. It only touches the save files of the games you launch through it.
2. **SaveSlots folder.** Where your slots are kept (default: `SaveSlots` on internal storage). If
   that folder already has a SaveSlots setup in it (for example after reinstalling), it is restored.
   If you have slots from another device, copy that device's `saves` folder here when asked.
3. **Emulators.** SaveSlots lists the emulators you have installed and guesses where each keeps
   its saves for each system. Check each guess: press **Looks right** if it's correct, or **Change**
   to pick another folder. For RetroArch, each core can have its own save folder.
4. **Launcher.** For ES-DE: confirm the ES-DE folder and your ROMs folder, tick which emulators
   you want to use with save slots for each system, then press **Write ES-DE configuration**.
   SaveSlots adds "SaveSlots: …" entries next to ES-DE's own emulators. It keeps a backup of any
   ES-DE file it changes.
5. **Restart ES-DE** so it reads the new configuration (close it fully, then open it again).

### Choosing which games use save slots

In ES-DE, pick one of the new **SaveSlots: …** emulators. "SaveSlots: DraStic (Standalone)" plays the
game in DraStic, with save slots:

- **For a whole system**: ES-DE's main menu → Other settings → Alternative emulators → the system →
  a "SaveSlots: …" entry.
- **For a single game**: select the game → open its metadata editor → Alternative emulator.

Games you leave on their normal emulator launch exactly as before, without SaveSlots.

## Playing

Launch a game from your launcher as usual. Instead of the emulator, the SaveSlots picker opens:

The game's cover art is on the left and its slots are on the right.

| Button | What it does |
|---|---|
| **▲ ▼** | Select a slot (**L / R** jump 5 rows) |
| **A** | Load the selected slot and start the game. On **New slot**, make a new empty slot |
| **Y** | Rename the slot |
| **X** | Delete the slot (press **X** again to confirm, any other button cancels) |
| **Select** | Change the sort order (name, created, last saved) |
| **Start** | Game menu: which files belong to this game's save, and a link to SaveSlots' settings |
| **B** | Back to the launcher without starting the game |

The slot marked **ACTIVE** is the one you last played. When you quit the emulator and launch the game
again, SaveSlots notices the save has changed and stores it in that slot before showing the list.
Your progress is always stored before another slot is loaded, so switching slots never overwrites
anything.

A **new, empty slot** starts the game with no save: a fresh game, while all your other slots stay
safe.

The first time you play a game, its existing save becomes a slot called **Default save**, so
nothing you had before is lost.

### Quit the emulator before switching slots

Close the emulator fully (use its own Quit / Exit, or swipe it away from recent apps). If an emulator
keeps running in the background, it still has the old save in memory and may write it over the slot
you just loaded.

SaveSlots can check this for you and refuse to switch while the emulator is still open. Android only
lets an app do that check after a one-time permission grant that only a computer (ADB) or root can
give. SaveSlots puts a script for this, `grant-running-check.sh`, in your SaveSlots folder. Do one of
these:

- **Rooted device** or a handheld with a "run script as root" tool: run the script as root.
- **With a computer**: connect the device with USB debugging enabled and run
  `adb shell sh /storage/emulated/0/SaveSlots/grant-running-check.sh`.

Without it, everything else works. Just remember to quit the emulator yourself.

### Games SaveSlots doesn't know the save files of

If an emulator isn't one SaveSlots knows, or keeps a game's save somewhere unusual, the picker asks
**"Which files are this game's save?"** once. It suggests files named after the game, or you can
pick files and folders yourself. You can change the answer later in the game menu (**Start**).

## Other launchers

- **Daijishō**: in SaveSlots' settings, open Daijishō, tick the emulators you want, and press
  **Write Daijishō platform files**. Then import the files it writes into Daijishō. The page
  explains the steps.
- **Any other launcher**: set SaveSlots (`com.saveslots/.MainActivity`) as a custom emulator, with
  the same settings you would use for the real emulator. The first game launched from a folder asks
  which emulator and which system it is, and remembers the answer for the whole folder.

The details are in [docs/LAUNCHERS.md](docs/LAUNCHERS.md).

## Your save slots

Slots are stored as ordinary folders:

```
SaveSlots/
  saves/<system>/<game file>/<slot>/   one folder per slot, with slot.json (its name) and the save files
  config/saveslots.json                your setup, restored automatically after reinstalling
  emulators/                           optional: your own save definitions for other emulators
```

- **Back up** by copying the `saves` folder.
- **Sync between devices** by syncing only the `saves` folder (for example with Syncthing). Slots
  are matched by system and ROM file name, so keep the same file names on both devices. If both
  devices changed the same slot, SaveSlots keeps both versions as separate slots.
- **Reinstalling** removes nothing. Point the setup wizard at the same folder and your setup comes back.

## Supported emulators

| Emulator | Systems | Notes |
|---|---|---|
| RetroArch | Any cartridge-based system | Every core, including a different save folder per core |
| DraStic | Nintendo DS | Saves, and optionally save states |
| melonDS (and its nightly / dual-screen builds) | Nintendo DS | Saves next to the ROM or in a separate folder, optionally save states |
| Azahar, AzaharPlus, Lime3DS, Citra, Citra Canary | Nintendo 3DS | Game save and extra data, found by title ID |
| Any other app | Any | Pick its save folder once (Settings → Emulators → Add an app) or pick each game's save files |

For every emulator and system ES-DE offers, with what works and what doesn't and why, see
[docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

## Questions

**Does SaveSlots work with save states?**
Some emulators' save states can be included in a slot: switch them on in Settings → Emulators, or
for one game in the game menu.

**What happens if I launch a game without SaveSlots?**
The emulator uses whatever save is currently in place: the slot you last loaded. The next time you
launch the game through SaveSlots, any progress is stored in that slot.

**I changed the configuration and ES-DE doesn't show the SaveSlots entries.**
ES-DE reads its configuration only at startup. Close it completely and open it again.

**Can I move my slots to the SD card?**
Yes. Change the SaveSlots folder in Settings → General. SaveSlots offers to move everything there.

## License

SaveSlots is free software under the [GNU General Public License v3](LICENSE).
It includes data from ES-DE's system list and from Daijishō's platform files, both MIT-licensed. Their
notices are next to that data in `app/src/main/assets/`.

Building SaveSlots yourself: [docs/BUILDING.md](docs/BUILDING.md).
Contributing: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## A note on AI

This project was built with extensive help from [Claude Code](https://claude.com/claude-code).
