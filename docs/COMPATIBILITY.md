# Emulator compatibility

Which of the emulators that **ES-DE 3.5.0-65** offers on Android work with SaveSlots, and
why. The list of systems, emulators and RetroArch cores is ES-DE's own (SaveSlots' bundled snapshot,
`app/src/main/assets/platforms/platforms.json`).

> **This is a theoretical analysis.** Except where the *Tested* column says so, nothing here was tried on
> a device. Each rating is based on how that emulator is known or documented to store saves, which can
> change between versions and settings. Fill in *Tested* as you try things; correct a rating when a
> test disagrees with it.

## How SaveSlots handles an emulator

SaveSlots can swap a game's save if that save is **a set of files or folders that belongs to that one
game**, on storage it can reach. There are three ways to tell it which files those are:

1. **Built in.** A save definition (`app/src/main/assets/emulators/`) knows the emulator's package and
   where it keeps saves. Setup guesses the folder; nothing to do per game.
2. **Add an app → saves like *Other emulator*.** For any app: SaveSlots treats the files named after
   the ROM (`{romName}.*`) in one folder you pick as the save. Works whenever the emulator names saves
   after the ROM file (`Pokemon Emerald.gba` → `Pokemon Emerald.sav`). Set up once per emulator and system.
3. **Per game.** When neither applies, the picker asks *"Which files are this game's save?"* the first
   time and you pick the files or folders. Works for any per-game save, e.g. folders named after a
   title ID, but must be done for every game.

What can't work, or needs care:

- **Shared saves.** Some emulators keep every game's saves in one file: a memory card (PS1, PS2,
  GameCube), a Dreamcast VMU, a system NVRAM or backup RAM, a virtual hard disk. SaveSlots can swap that
  file, but then a slot holds *all* games' saves on it. Loading a slot of game A also rolls back game
  B's progress. Most of these emulators have a *per-game memory card* option: use it.
- **Private storage.** An app's internal storage (`/data/data/<package>`, Wine containers) can't be
  reached by any other app, even with All files access.
- **`Android/data/<package>`.** Since Android 11, *All files access* does not normally include other
  apps' `Android/data` folders. SaveSlots could **read** RetroArch's `retroarch.cfg` there on the test
  device, but **writing** saves there is untested and may fail. Several emulators (PPSSPP on new
  installs, Dolphin, DuckStation, NetherSX2, Eden, Vita3K, Cemu) default to a data folder there; most let
  you move it to shared storage (e.g. `/storage/emulated/0/<Emulator>`), which avoids the problem.
- **Saves inside the game file.** Computer emulators (C64, Amiga, MSX disks…) usually save by writing to
  the disk image itself. SaveSlots never treats the ROM file as part of a save, so there's nothing to
  swap. Same for systems whose games don't save at all (Atari 2600, ColecoVision…).

Every emulator also has to be **closed** before switching slots (see the README), and ES-DE's launch
command is relayed unchanged, so launching should work for every command ES-DE has.

## Legend

| | Meaning |
|---|---|
| ✅ | **Built in**: works out of the box (check the guessed folder once in Setup → Emulators) |
| 🟢 | **One-time setup**: saves are named after the ROM; Add an app → *Other emulator* (or *saves like* a built-in definition) |
| 🟡 | **Per game**: works, but each game's save files must be picked once |
| 🟠 | **Shared save**: works only with a per-game memory card option, or if you play one game on the shared file |
| ⚪ | **Nothing to swap**: the system's games don't save, or save into the game file |
| 🔴 | **Not possible**: saves are in private storage |
| ❔ | **Unknown**: save location not known |

## Tested so far

| Emulator | System(s) | Result |
|---|---|---|
| melonDS (standalone) | `nds` | ✅ Works |
| RetroArch: mGBA | *(fill in: `gba`, `gb`, `gbc`?)* | ✅ Works |
| RetroArch: Gambatte | `gb`, `gbc` | ✅ Works |
| Azahar (standalone) | `n3ds` | ✅ Works |

## Standalone emulators

Sorted by rating, then name. *Tested*: fill in ✅ works / ⚠️ works with caveats / ❌ doesn't, and the
version tried.

| Emulator | Systems | Rating | Why | Tested |
|---|---|---|---|---|
| Azahar | `n3ds` | ✅ | Built-in definition: the game's title save folder + extdata folder under Azahar's user folder, found from the ROM's title ID. | ✅ Yes |
| AzaharPlus | `n3ds` | ✅ | Same definition as Azahar (package listed). Its user folder may differ from Azahar's: check it in Setup → Emulators. |  |
| Citra | `n3ds` | ✅ | Same definition as Azahar (Citra is its predecessor; package listed, default folder `citra-emu`). |  |
| Citra Canary | `n3ds` | ✅ | Same definition as Azahar (package listed). |  |
| DraStic | `nds` | ✅ | Built-in definition: `{romName}.dsv` + `.sav` in DraStic/backup, save states optional. |  |
| Lime3DS | `n3ds` | ✅ | Same definition as Azahar (package listed). |  |
| melonDS | `nds` | ✅ | Built-in definition: `{romName}.sav` next to the ROM or in a separate folder, save states optional. | ✅ Yes |
| melonDS Nightly | `nds` | ✅ | Same definition as melonDS (nightly package listed). |  |
| Citra MMJ | `n3ds` | 🟢 | Left out of the built-in list because its user folder isn't known. It's a Citra fork with Citra's folder layout, so Add an app → saves like *Citra / Azahar* and browse to its user folder should work. Unverified. |  |
| GBA.emu | `gba` | 🟢 | Robert Broglia's "EX" emulators save battery RAM as a file named after the ROM (GBA.emu: `.sav`) in the save folder set in the app (default: next to the game). Add an app → *Other emulator*. The folder must be on shared storage. |  |
| GBC.emu | `gb`, `gbc` | 🟢 | EX emulator: battery save named after the ROM (`.sav`). See GBA.emu. |  |
| iNES | `famicom`, `fds`, `nes` | 🟢 | Battery saves named after the ROM. Unverified where. |  |
| IrataJaguar | `atarijaguar` | 🟢 | Jaguar cartridges with EEPROM saves; most likely a file per game named after the ROM. Unverified. |  |
| Mandarine | `n3ds` | 🟢 | Like Citra MMJ: a Citra fork whose user folder isn't known. Add an app → saves like *Citra / Azahar*, then browse to its folder. Unverified. |  |
| MasterGear | `gamegear`, `mark3`, `mastersystem`, `multivision`, `sg-1000` | 🟢 | Old app. Battery saves named after the ROM, most likely. Unverified. |  |
| MD.emu | `genesis`, `mark3`, `mastersystem`, `megacd`, `megacdjp`, `megadrive`, `megadrivejp`, `segacd` | 🟢 | EX emulator: cartridge SRAM named after the ROM (`.srm`). Sega CD backup RAM: check whether it's per game or shared. |  |
| My Boy! | `gba` | 🟢 | Battery saves `{romName}.sav` in its save folder (set in My Boy!'s settings). Add an app → *Other emulator* with that folder. |  |
| My OldBoy! | `gb`, `gbc` | 🟢 | Same as My Boy!: `{romName}.sav` (+ RTC data) in its save folder. |  |
| NES.emu | `famicom`, `fds`, `nes` | 🟢 | EX emulator: battery save named after the ROM. FDS disk writes are kept in a separate file named after the disk image too. |  |
| Nesoid | `famicom`, `fds`, `nes` | 🟢 | Battery saves `{romName}.sav`, next to the ROM by default. Unverified. |  |
| NGP.emu | `ngp`, `ngpc` | 🟢 | EX emulator: flash save named after the ROM. |  |
| NooDS | `gba`, `nds` | 🟢 | Writes `{romName}.sav` next to the ROM (NooDS's default). Add an app → *Other emulator*, folder = the ROMs folder. Unverified on Android. |  |
| PCE.emu | `pcengine`, `pcenginecd`, `supergrafx`, `tg-cd`, `tg16` | 🟢 | EX emulator (Mednafen-based): HuCard/CD backup RAM named after the game. See GBA.emu. |  |
| Pizza Boy GBA | `gba` | 🟢 | Battery saves named after the ROM in the save folder chosen in its settings. Add an app → *Other emulator*. Unverified. |  |
| Pizza Boy GBC | `gb`, `gbc` | 🟢 | As Pizza Boy GBA. |  |
| Pizza Boy SC | `gamegear`, `genesis`, `mark3`, `mastersystem`, `megacd`, `megacdjp`, `megadrive`, `megadrivejp`, `segacd` | 🟢 | As Pizza Boy GBA. Mega-CD games keep backup RAM: check whether it's per game or one shared file. |  |
| Saturn.emu | `saturn`, `saturnjp` | 🟢 | EX emulator (Mednafen-based): per-game backup RAM (`.bkr`, cartridge `.bcr`) named after the game. |  |
| SkyEmu | `gb`, `gba`, `gbc`, `nds` | 🟢 | Writes battery saves named after the ROM (`.sav`), next to the ROM by default. Add an app → *Other emulator*. Unverified. |  |
| Snes9x EX+ | `satellaview`, `sfc`, `snes`, `snesna`, `sufami` | 🟢 | EX emulator: SRAM `{romName}.srm` in the save folder. |  |
| Swan.emu | `wonderswan`, `wonderswancolor` | 🟢 | EX emulator: EEPROM/SRAM save named after the ROM. |  |
| Virtual Virtual Boy | `virtualboy` | 🟢 | The few Virtual Boy games with saves keep battery RAM; most likely a file named after the ROM. Unverified. |  |
| WatermelonDS | `nds` | 🟢 | A melonDS-based app SaveSlots doesn't list. If it keeps melonDS's `{romName}.sav` behaviour: Add an app → saves like *melonDS*. Unverified. |  |
| aPS3e Game Serial | `consolearcade`, `ps3` | 🟡 | PS3: saves are folders per game serial under the virtual `dev_hdd0/home/00000001/savedata`. Pick the game's folder(s) per game, if the app's data folder is on shared storage. Unverified. |  |
| ARMSX3 Game Serial | `consolearcade`, `ps3` | 🟡 | PS3, as aPS3e. Unverified. |  |
| Cemu | `wiiu` | 🟡 | Wii U: saves per title in `mlc01/usr/save/<high>/<low>/user`. Pick per game. Cemu's data folder may be under `Android/data` (see the caveat). |  |
| DuckStation | `psx` | 🟡 | Memory cards default to one per game, named after the game's **title** (`memcards/<Title>_1.mcd`), not the ROM file: pick the card once per game. Setting its memory card type to *Separate card per game (file title)* names it after the ROM, then Add an app → *Other emulator* on the memcards folder works. Its data folder may be in `Android/data` (see the caveat at the top). |  |
| Eden | `switch` | 🟡 | Switch: saves per title ID in `nand/user/save/0000000000000000/<user>/<title id>`. Pick per game. Default data folder is under `Android/data` (see the caveat). |  |
| Eden Nightly | `switch` | 🟡 | As Eden. |  |
| EKA2L1 | `ngage`, `symbian` | 🟡 | N-Gage / Symbian: each game keeps its data in its private folder on the emulated C: drive (`drives/c/private/<uid>`). Pick per game. Unverified. |  |
| EmuCoreC Directory or ISO | `consolearcade`, `ps3` | 🟡 | PS3, as aPS3e. Unverified. |  |
| EmuCoreV | `psvita` | 🟡 | Vita: saves per title ID in `ux0/user/00/savedata/<TITLEID>`. Pick per game, if the data is on shared storage. Unverified. |  |
| J2ME Loader | `j2me` | 🟡 | J2ME: each MIDlet's record stores (its saves) are kept per app in J2ME Loader's folder, named after the MIDlet, not the `.jar` file. Pick per game. Unverified. |  |
| JL-Mod | `j2me` | 🟡 | J2ME Loader fork: as J2ME Loader. |  |
| Kenji-NX | `switch` | 🟡 | Switch (Ryujinx-based): saves per title in its `bis/user/save` folders, numbered rather than named; finding the right one is fiddly. Data folder may be under `Android/data`. |  |
| M64Plus FZ | `n64`, `n64dd` | 🟡 | Keeps each game's saves in a folder named after the game's internal name + hash (`GameData/<name>-<hash>/`), not the ROM file: pick that folder once per game. |  |
| Mupen64Plus AE | `n64`, `n64dd` | 🟡 | Saves named after the game's internal name (`.eep`, `.sra`, `.fla`, `.mpk`), not the ROM file: pick per game. Unverified. |  |
| Panda3DS | `n3ds` | 🟡 | Keeps saves in its own folder structure, per title. Not named after the ROM, so pick the game's save folder once per game. Where Panda3DS keeps them on Android is unverified. |  |
| PICO-8 | `pico8` | 🟡 | PICO-8 cartridge data (`cdata/<cart id>.p8d.txt`) is named by the cart's own id. Pick per game, if it's on shared storage. Unverified. |  |
| PPSSPP | `psp` | 🟡 | Saves are folders in `PSP/SAVEDATA` named after the game's ID (`ULUS10336…`; a game can have several). Pick the game's folder(s) once per game. Newer installs may keep the memory stick under `Android/data` (see the caveat); choose a shared-storage folder in PPSSPP's settings. |  |
| ScummVM | `scummvm` | 🟡 | Saves are named after ScummVM's game ID (`monkey2.s01`), not the ROM file, and each new save adds a file. Give each game its own save path in ScummVM, then pick that folder per game. |  |
| Skyline | `switch` | 🟡 | Switch (discontinued): saves per title ID. Pick per game. Unverified. |  |
| Vita3K | `psvita` | 🟡 | Vita: saves per title ID in `ux0/user/00/savedata/<TITLEID>`. Pick it per game. Vita3K's storage folder may be under `Android/data` (see the caveat). |  |
| ARMSX2 | `ps2` | 🟠 | PCSX2-based: shared memory cards, as NetherSX2. |  |
| Dolphin | `consolearcade`, `gc`, `triforce`, `wii` | 🟠 | GameCube: by default one memory card per region (`MemoryCardA.USA.raw`) shared by all games. With *GCI folder* memory cards each game's saves are separate files (`.gci`) named after the game ID: pick them per game. Wii: the game's NAND folder (`Wii/title/00010000/<id>/data`): pick it per game. Dolphin's user folder may be under `Android/data` (see the caveat). |  |
| Dolphin MMJR | `gc`, `wii` | 🟠 | Dolphin fork: as Dolphin. |  |
| Dolphin MMJR2 | `gc`, `wii` | 🟠 | Dolphin fork: as Dolphin. |  |
| EmuCoreX | `ps2` | 🟠 | PS2: presumably PCSX2-style shared memory cards, as NetherSX2. Unverified. |  |
| ePSXe | `psx` | 🟠 | Uses shared memory cards (`epsxe000.mcr`) by default: a slot holds every game's saves on that card. Fine if you play one game per card; otherwise loading a slot rolls back other games. |  |
| Flycast | `arcade`, `atomiswave`, `consolearcade`, `dreamcast`, `mame`, `naomi`, `naomi2`, `naomigd` | 🟠 | Dreamcast VMU: one shared `vmu_save_A1.bin` by default; with *Per-game VMU A1* on, each game gets its own VMU file (pick it per game, or *Other emulator* if it's named after the ROM). NAOMI / Atomiswave: per-game NVRAM/EEPROM files named after the ROM: fine. |  |
| FPse | `psx` | 🟠 | Shared memory cards: see ePSXe. |  |
| FPseNG | `psx` | 🟠 | Shared memory cards: see ePSXe. |  |
| hakuX | `xbox` | 🟠 | Xbox: saves live inside a virtual hard-disk image shared by all games. A slot would hold the whole disk. |  |
| NetherSX2 | `ps2` | 🟠 | PCSX2-based: shared 8 MB memory cards (`Mcd001.ps2`) for all games. A slot holds the whole card, so loading one game's slot rolls back every other game on it. Use a separate card per game, or *folder* memory cards if offered (then the card is a folder; it still mixes games unless filtered). Default data folder is under `Android/data` (see the caveat). |  |
| NetherSX2-Turnip | `ps2` | 🟠 | As NetherSX2. |  |
| NetherSX2-Turnip Classic | `ps2` | 🟠 | As NetherSX2. |  |
| Real3DOPlayer | `3do` | 🟠 | The 3DO's saves live in its NVRAM, one file shared by all games (unless the app offers per-game NVRAM). A slot holds every game's NVRAM: loading game A's slot also rolls back game B. Unverified. |  |
| Redream | `dreamcast` | 🟠 | One shared VMU for all games, likely in Redream's own data folder. If that folder is private storage, not possible at all. |  |
| X1 BOX | `xbox` | 🟠 | Xbox: as hakuX, one virtual hard disk for all games. Unverified. |  |
| Yaba Sanshiro 2 | `saturn`, `saturnjp` | 🟠 | Saturn internal backup RAM is one file shared by all games (unless the app's per-game backup option is used): loading a slot rolls back other games. Unverified. |  |
| ARMSX1 | `psx` | ❔ | Save layout unknown. |  |
| aX360e | `xbox360` | ❔ | Xbox 360: save layout unknown; probably per title ID inside the app's data. |  |
| BachataS4 | `ps4` | ❔ | PS4: where saves are kept is unknown; probably per title ID inside the app's data. |  |
| Infinity | `pico8` | ❔ | PICO-8 player: where cart data is kept is unknown. |  |
| Linkboy | `gb`, `gba`, `gbc` | ❔ | Save location unknown. Probably files named after the ROM (try *Other emulator*), otherwise pick per game. |  |
| OpenBOR | `openbor` | ❔ | OpenBOR keeps progress in `Saves/` files named after the game's `.pak`, so *Other emulator* on that folder may work. Unverified. |  |
| SeedlessDS | `nds` | ❔ | Deliberately left out: where it keeps saves isn't known. Try Add an app → *Other emulator* with the folder its `.sav` files appear in, or pick the files per game. |  |
| Starboard | `ports` | ❔ | Ports launcher: each port saves its own way, often in private storage. |  |
| XenDroid | `xbox360` | ❔ | Xbox 360: save layout unknown. |  |
| Xenra | `xbox`, `xbox360` | ❔ | Xbox / Xbox 360: save layout unknown. |  |
| 2600.emu | `atari2600` | ⚪ | Atari 2600 games have no battery saves: nothing to swap except save states. |  |
| C64.emu | `c64` | ⚪ | C64 games save onto their disk image, i.e. the game file, which SaveSlots never swaps. Cartridges don't save. |  |
| ColEm | `adam`, `colecovision` | ⚪ | ColecoVision games don't save. Adam disk/tape games write into the image (the game file). |  |
| D.Smile | `vsmile` | ⚪ | V.Smile games don't save. |  |
| DroidArcadia | `arcadia` | ⚪ | Arcadia 2001 games don't save. |  |
| fMSX | `msx`, `msx1`, `msx2` | ⚪ | As MSX.emu: disk games write into the image itself, cartridges rarely save. |  |
| Lynx.emu | `atarilynx` | ⚪ | Almost no Lynx games save (a handful use EEPROM). Nothing to swap for most games. |  |
| MAME4droid | `arcade`, `cps`, `cps1`, `cps2`, `cps3`, `mame`, `neogeo`, `stv` | ⚪ | Arcade: games keep only NVRAM / high scores (`nvram/<rom>/`, `hiscore/`), a folder per ROM short name. Pick it per game if you care; nothing a player usually wants to swap. |  |
| MAME4droid Current | `adam`, `amstradcpc`, `apple2`, `apple2gs`, `arcade`, `arcadia`, `archimedes`, `astrocde`, `atari7800`, `atarijaguar`, `bbcmicro`, `cdimono1`, `channelf`, `coco`, `consolearcade`, `cps`, `cps1`, `cps2`, `cps3`, `crvision`, `daphne`, `dragon32`, `electron`, `fm7`, `fmtowns`, `gamate`, `gameandwatch`, `gamecom`, `gmaster`, `gx4000`, `intellivision`, `laserdisc`, `lcdgames`, `macintosh`, `mame`, `megaduck`, `model2`, `model3`, `neogeo`, `neogeocd`, `neogeocdjp`, `odyssey2`, `oric`, `pv1000`, `scv`, `stv`, `supervision`, `supracan`, `tanodragon`, `ti99`, `vectrex`, `videopac`, `vsmile`, `x1`, `x68000` | ⚪ | Arcade: as MAME4droid. Computers and consoles through MAME: cartridges with battery RAM keep it in `nvram/<system>/<software>`, disk images are written to directly. Pick per game where there is anything. |  |
| MSX.emu | `colecovision`, `msx`, `msx1`, `msx2`, `msxturbor` | ⚪ | EX emulator. MSX cartridges rarely save; disk games write into the disk image (the game file itself), which SaveSlots never treats as a save. A few cartridges with SRAM save a file named after the ROM. |  |
| NEO.emu | `arcade`, `mame`, `neogeo` | ⚪ | Neo Geo (MVS) arcade: only NVRAM / high scores. The AES memory card (if used) is one shared card. Little to swap. |  |
| Speccy | `samcoupe`, `zxspectrum` | ⚪ | ZX Spectrum / SAM Coupé games save to tape/disk images (the game file) or not at all. |  |
| SUPER3 | `arcade`, `mame`, `model3` | ⚪ | Model 3: only NVRAM per game (`{romName}.nv`). Swappable with *Other emulator*, rarely useful. |  |
| Visual Pinball | `vpinball` | ⚪ | Only high scores / VPinMAME NVRAM per table. |  |
| GameHub Lite | `steam`, `windows` | 🔴 | Windows games run in a Wine container inside the app's private storage; saves are out of SaveSlots' reach. |  |
| GameNative | `epic`, `steam`, `windows` | 🔴 | Steam/Epic/Windows games in a Wine container in private storage: out of reach. |  |
| Ruffle | `flash` | 🔴 | Flash games save in SharedObjects inside the app's private storage, which no other app can reach. |  |
| SWF Player | `flash` | 🔴 | As Ruffle: Flash saves are in the app's private storage. |  |
| Winlator Cmod | `pcarcade`, `type-x`, `windows` | 🔴 | Wine container (imagefs) in Winlator's private storage: out of reach. |  |
| Winlator Cmod Glibc | `pcarcade`, `type-x`, `windows` | 🔴 | As Winlator. |  |
| Winlator Cmod PRoot | `pcarcade`, `type-x`, `windows` | 🔴 | As Winlator. |  |
| WinNative | `epic`, `pcarcade`, `steam`, `type-x`, `windows` | 🔴 | Wine container in private storage: out of reach. |  |

## RetroArch

SaveSlots' RetroArch definition covers RetroArch's battery saves (`{romName}.srm` + `.rtc`) for
these systems: `atari2600`, `atari7800`, `atarilynx`, `famicom`, `fds`, `gamegear`, `gb`, `gba`, `gbc`, `genesis`, `mark3`, `mastersystem`, `megadrive`, `megadrivejp`, `n64`, `nds`, `nes`, `ngp`, `ngpc`, `pcengine`, `pcenginecd`, `psx`, `satellaview`, `sega32x`, `sega32xjp`, `sega32xna`, `segacd`, `sfc`, `sgb`, `snes`, `snesna`, `sufami`, `supergrafx`, `tg16`, `virtualboy`, `wonderswan`, `wonderswancolor`. It follows RetroArch's own settings (per-core save folders,
which is RetroArch's default, a flat saves folder, or saves next to the ROM), read from `retroarch.cfg`,
and each core can be given its own folder in Setup → Emulators.

On **other systems**, RetroArch is an app SaveSlots doesn't know for that system: add it (Setup →
Emulators → Add an app) as *Other emulator* with the core's save folder (`RetroArch/saves/<core name>`),
or pick files per game. One folder is used per system, so stick to one core per system there.

### Built-in cores

These cores are in the definition's core table: ✅ on the systems above.

| Core | Systems (ES-DE) | Rating | Notes | Tested |
|---|---|---|---|---|
| BlastEm (`blastem`) | `gamegear`, `genesis`, `mark3`, `mastersystem`, `megadrive`, `megadrivejp`, `sega32x`, `sega32xjp`, `sega32xna`, `segacd` | ✅ | Also offered for `colecovision`, `megacd`, `megacdjp`, `sg-1000`, outside the definition: 🟢 *Other emulator* there. |  |
| bsnes (`bsnes`) | `gb`, `gbc`, `satellaview`, `sfc`, `snes`, `snesna`, `sufami` | ✅ |  |  |
| bsnes-jg (`bsnes-jg`) | `satellaview`, `sfc`, `snes`, `snesna`, `sufami` | ✅ |  |  |
| bsnes-hd beta (`bsnes_hd_beta`) | `satellaview`, `sfc`, `snes`, `snesna`, `sufami` | ✅ |  |  |
| bsnes-mercury Accuracy (`bsnes_mercury_accuracy`) | `satellaview`, `sfc`, `snes`, `snesna`, `sufami` | ✅ |  |  |
| ClownMDEmu (`clownmdemu`) | `genesis`, `megadrive`, `megadrivejp`, `segacd` | ✅ | Also offered for `megacd`, `megacdjp`, outside the definition: 🟢 *Other emulator* there. |  |
| DeSmuME (`desmume`) | `nds` | ✅ | May keep the DS save as `.dsv` rather than `.srm`; if so the built-in definition (`.srm` + `.rtc`) misses it. Verify. |  |
| DeSmuME 2015 (`desmume2015`) | `nds` | ✅ | As DeSmuME: check the save is an `.srm`. |  |
| DoubleCherryGB (`DoubleCherryGB`) | `gb`, `gbc` | ✅ |  |  |
| FCEUmm (`fceumm`) | `famicom`, `fds`, `nes` | ✅ | FDS: disk writes are saved separately; check they're in the `.srm`/`.sav`. |  |
| Gambatte (`gambatte`) | `gb`, `gbc` | ✅ |  | ✅ Yes |
| Gearboy (`gearboy`) | `gb`, `gbc` | ✅ |  |  |
| Geargrafx (`geargrafx`) | `pcengine`, `pcenginecd`, `supergrafx`, `tg16` | ✅ | Also offered for `tg-cd`, outside the definition: 🟢 *Other emulator* there. |  |
| Gearlynx (`gearlynx`) | `atarilynx` | ✅ |  |  |
| Gearsystem (`gearsystem`) | `gamegear`, `mark3`, `mastersystem` | ✅ | Also offered for `multivision`, `sg-1000`, outside the definition: 🟢 *Other emulator* there. |  |
| Genesis Plus GX (`genesis_plus_gx`) | `gamegear`, `genesis`, `mark3`, `mastersystem`, `megadrive`, `megadrivejp`, `segacd` | ✅ | Sega CD / Mega-CD: backup RAM is shared per BIOS region by default (`scd_*.brm`), not per game: set *CD System BRAM* to per-game, or a slot holds every CD game's saves. Also offered for `megacd`, `megacdjp`, `sg-1000`, outside the definition: 🟢 *Other emulator* there. |  |
| Genesis Plus GX Wide (`genesis_plus_gx_wide`) | `gamegear`, `genesis`, `mark3`, `mastersystem`, `megadrive`, `megadrivejp`, `segacd` | ✅ | As Genesis Plus GX (Sega CD BRAM shared by default). Also offered for `megacd`, `megacdjp`, `sg-1000`, outside the definition: 🟢 *Other emulator* there. |  |
| gpSP (`gpsp`) | `gba` | ✅ |  |  |
| Handy (`handy`) | `atarilynx` | ✅ |  |  |
| Holani (`holani`) | `atarilynx` | ✅ |  |  |
| IroGB (`irogb`) | `gb`, `gbc` | ✅ |  |  |
| Beetle Lynx (`mednafen_lynx`) | `atarilynx` | ✅ |  |  |
| Beetle NeoPop (`mednafen_ngp`) | `ngp`, `ngpc` | ✅ |  |  |
| Beetle PCE (`mednafen_pce`) | `pcengine`, `pcenginecd`, `supergrafx`, `tg16` | ✅ | Also offered for `tg-cd`, outside the definition: 🟢 *Other emulator* there. |  |
| Beetle PCE Fast (`mednafen_pce_fast`) | `pcengine`, `pcenginecd`, `tg16` | ✅ | Also offered for `tg-cd`, outside the definition: 🟢 *Other emulator* there. |  |
| Beetle PSX (`mednafen_psx`) | `psx` | ✅ | Memory card 0 per game as `.srm`. Extra cards (`.1.mcr`…) aren't tracked. |  |
| Beetle PSX HW (`mednafen_psx_hw`) | `psx` | ✅ | As Beetle PSX. |  |
| Beetle Supafaust (`mednafen_supafaust`) | `sfc`, `snes`, `snesna` | ✅ |  |  |
| Beetle SuperGrafx (`mednafen_supergrafx`) | `pcengine`, `pcenginecd`, `supergrafx`, `tg16` | ✅ | Also offered for `tg-cd`, outside the definition: 🟢 *Other emulator* there. |  |
| Beetle VB (`mednafen_vb`) | `virtualboy` | ✅ |  |  |
| Beetle WonderSwan (`mednafen_wswan`) | `wonderswan`, `wonderswancolor` | ✅ |  |  |
| melonDS (`melonds`) | `nds` | ✅ | Check it saves `{romName}.srm`. |  |
| melonDS DS (`melondsds`) | `nds` | ✅ | Check it saves `{romName}.srm` in `saves/melonDS DS` (not a native `.sav`). |  |
| Mesen (`mesen`) | `famicom`, `fds`, `nes` | ✅ |  |  |
| Mesen-S (`mesen-s`) | `gb`, `gbc`, `satellaview`, `sfc`, `sgb`, `snes`, `snesna` | ✅ |  |  |
| MesenCE (`mesen2`) | `famicom`, `fds`, `gamegear`, `gb`, `gba`, `gbc`, `mark3`, `mastersystem`, `nes`, `pcengine`, `pcenginecd`, `satellaview`, `sfc`, `sgb`, `snes`, `snesna`, `supergrafx`, `tg16`, `wonderswan`, `wonderswancolor` | ✅ | Also offered for `tg-cd`, outside the definition: 🟢 *Other emulator* there. |  |
| mGBA (`mgba`) | `gb`, `gba`, `gbc`, `sgb` | ✅ |  | ✅ Yes |
| Mupen64Plus-Next (`mupen64plus_next_gles3`) | `n64` | ✅ | All N64 save types (EEPROM, SRAM, Flash, Controller Pak) in one `.srm`. Also offered for `n64dd`, outside the definition: 🟢 *Other emulator* there. |  |
| Nestopia (`nestopia`) | `famicom`, `fds`, `nes` | ✅ | FDS: check where disk writes go. |  |
| NooDS (`noods`) | `gba`, `nds` | ✅ | May write its own `.sav` instead of `.srm`. Verify. |  |
| ParaLLEl N64 (`parallel_n64`) | `n64` | ✅ | All N64 save types in one `.srm`. Also offered for `n64dd`, outside the definition: 🟢 *Other emulator* there. |  |
| PCSX-ReARMed (`pcsx_rearmed`) | `psx` | ✅ | Memory card 1 per game as `.srm` (the default). Memory card 2 is a shared card, not swapped. |  |
| PicoDrive (`picodrive`) | `gamegear`, `genesis`, `mark3`, `mastersystem`, `megadrive`, `megadrivejp`, `sega32x`, `sega32xjp`, `sega32xna`, `segacd` | ✅ | Sega CD: backup RAM is shared (`*.brm` per region), not per game. Also offered for `megacd`, `megacdjp`, outside the definition: 🟢 *Other emulator* there. |  |
| ProSystem (`prosystem`) | `atari7800` | ✅ |  |  |
| QuickNES (`quicknes`) | `famicom`, `nes` | ✅ |  |  |
| RACE (`race`) | `ngp`, `ngpc` | ✅ |  |  |
| RustyNES (`rustynes`) | `famicom`, `fds`, `nes` | ✅ |  |  |
| SameBoy (`sameboy`) | `gb`, `gbc`, `sgb` | ✅ |  |  |
| SkyEmu (`skyemu`) | `gb`, `gba`, `gbc`, `nds` | ✅ | May write its own `.sav` instead of `.srm`. Verify. |  |
| SMS Plus GX (`smsplus`) | `gamegear`, `mark3`, `mastersystem` | ✅ |  |  |
| Snes9x (`snes9x`) | `satellaview`, `sfc`, `snes`, `snesna`, `sufami` | ✅ |  |  |
| Snes9x 2005 Plus (`snes9x2005_plus`) | `satellaview`, `sfc`, `snes`, `snesna`, `sufami` | ✅ |  |  |
| Snes9x 2010 (`snes9x2010`) | `satellaview`, `sfc`, `snes`, `snesna`, `sufami` | ✅ |  |  |
| Stella (`stella`) | `atari2600` | ✅ |  |  |
| Stella 2014 (`stella2014`) | `atari2600` | ✅ |  |  |
| Stella 2023 (`stella2023`) | `atari2600` | ✅ |  |  |
| SwanStation (`swanstation`) | `psx` | ✅ | Memory card per game as `.srm` (default). |  |
| TGB Dual (`tgbdual`) | `gb`, `gbc` | ✅ |  |  |
| Tia (`tia`) | `atari2600` | ✅ |  |  |
| VBA Next (`vba_next`) | `gba` | ✅ |  |  |
| VBA-M (`vbam`) | `gb`, `gba`, `gbc` | ✅ |  |  |

### Other cores

Cores ES-DE offers for systems outside the RetroArch definition.

| Core | Systems (ES-DE) | Rating | Why | Tested |
|---|---|---|---|---|
| Ardens (`ardens`) | `arduboy` | 🟢 | Arduboy EEPROM, likely saved as `{romName}.srm`. Add RetroArch → *Other emulator* on the core's saves folder. Unverified. |  |
| Arduous (`arduous`) | `arduboy` | 🟢 | As Ardens. Unverified. |  |
| ChaiLove (`chailove`) | `chailove` | 🟢 | Fantasy console / engine: cart data saved as a file named after the game (`.srm` or similar) in the core's saves folder, if it saves at all. *Other emulator*. Unverified. |  |
| DOSBox-Pure (`dosbox_pure`) | `dos`, `pc`, `windows3x`, `windows9x` | 🟢 | Keeps all changes to a game in `saves/{romName}.pure.zip`. Add RetroArch for DOS → *Other emulator* on `RetroArch/saves` (or the core's folder): `{romName}.*` matches it. |  |
| Fake-08 (`fake08`) | `pico8` | 🟢 | Fantasy console / engine: cart data saved as a file named after the game (`.srm` or similar) in the core's saves folder, if it saves at all. *Other emulator*. Unverified. |  |
| LowRes NX (`lowresnx`) | `lowresnx` | 🟢 | Fantasy console / engine: cart data saved as a file named after the game (`.srm` or similar) in the core's saves folder, if it saves at all. *Other emulator*. Unverified. |  |
| Lutro (`lutro`) | `lutro` | 🟢 | Fantasy console / engine: cart data saved as a file named after the game (`.srm` or similar) in the core's saves folder, if it saves at all. *Other emulator*. Unverified. |  |
| Beetle PC-FX (`mednafen_pcfx`) | `pcfx` | 🟢 | PC-FX backup RAM as `{romName}.srm`. Add RetroArch for PC-FX → *Other emulator*. |  |
| Beetle Saturn (`mednafen_saturn`) | `saturn`, `saturnjp` | 🟢 | Per-game backup RAM: `{romName}.bkr` (+ `.bcr` cartridge, `.smpc` clock) in the core's saves folder. Add RetroArch for Saturn → *Other emulator* with `RetroArch/saves/Beetle Saturn`: `{romName}.*` catches all three. |  |
| NeoCD (`neocd`) | `neogeocd`, `neogeocdjp` | 🟢 | Neo Geo CD backup RAM, kept as `{romName}.srm`. Add RetroArch → *Other emulator*. Unverified. |  |
| Opera (`opera`) | `3do` | 🟢 | 3DO NVRAM: per game by default (`{romName}.srm`); shared if *NVRAM storage* is set to shared. Add RetroArch for 3DO → *Other emulator*. |  |
| PokeMini (`pokemini`) | `pokemini` | 🟢 | `.eep` EEPROM save named after the ROM in the saves folder. Add RetroArch for Pokémon Mini → *Other emulator* with `RetroArch/saves/PokeMini`. |  |
| Retro8 (`retro8`) | `pico8` | 🟢 | Fantasy console / engine: cart data saved as a file named after the game (`.srm` or similar) in the core's saves folder, if it saves at all. *Other emulator*. Unverified. |  |
| TIC-80 (`tic80`) | `tic80` | 🟢 | Fantasy console / engine: cart data saved as a file named after the game (`.srm` or similar) in the core's saves folder, if it saves at all. *Other emulator*. Unverified. |  |
| Vircon32 (`vircon32`) | `vircon32` | 🟢 | Fantasy console / engine: cart data saved as a file named after the game (`.srm` or similar) in the core's saves folder, if it saves at all. *Other emulator*. Unverified. |  |
| Virtual Jaguar (`virtualjaguar`) | `atarijaguar`, `atarijaguarcd` | 🟢 | Jaguar EEPROM saved as `{romName}.srm`. Add RetroArch for Jaguar → *Other emulator* with `RetroArch/saves/Virtual Jaguar`. |  |
| WASM-4 (`wasm4`) | `wasm4` | 🟢 | Fantasy console / engine: cart data saved as a file named after the game (`.srm` or similar) in the core's saves folder, if it saves at all. *Other emulator*. Unverified. |  |
| Yabause (`yabause`) | `saturn`, `saturnjp` | 🟢 | Saturn backup RAM as `{romName}.srm` (per game). Add RetroArch → *Other emulator*. Unverified. |  |
| Cemu (`cemu`) | `wiiu` | 🟡 | Wii U: saves per title ID, as Cemu standalone. Pick per game. |  |
| Citra (`citra`) | `n3ds` | 🟡 | 3DS: the core keeps Citra's folder layout (title saves by title ID) under RetroArch's saves folder. Pick the game's folders, or try Add RetroArch → saves like *Citra / Azahar* with that folder. Unverified. |  |
| Citra 2018 (`citra2018`) | `n3ds` | 🟡 | As the Citra core. |  |
| EasyRPG (`easyrpg`) | `easyrpg` | 🟡 | RPG Maker saves (`SaveNN.lsd`) in a folder per game under RetroArch's saves. Pick that folder per game. |  |
| Azahar (`azahar`) | `n3ds` | 🟡 | ES-DE's "Azahar" RetroArch command: as the Citra core, Azahar's layout under RetroArch's saves folder. Unverified. |  |
| PPSSPP (`ppsspp`) | `psp` | 🟡 | PSP saves are folders per game ID in the core's `PSP/SAVEDATA` (in RetroArch's saves or system folder). Pick per game. |  |
| PrBoom (`prboom`) | `doom` | 🟡 | Doom: saves per WAD in `saves/prboom/<wad>/`. Pick the folder per game. |  |
| ScummVM (`scummvm`) | `scummvm` | 🟡 | Saves named after ScummVM's game ID in the core's save folder, a new file per save. Pick per game (best with a per-game save path). |  |
| SquirrelJME (`squirreljme`) | `j2me` | 🟡 | J2ME: record stores per MIDlet, not named after the file. Pick per game. Unverified. |  |
| TyrQuake (`tyrquake`) | `quake` | 🟡 | Quake: saves (`sNN.sav`) in the game's folder under the core's saves. Pick per game. |  |
| vitaQuake 2 (`vitaquake2`) | `quake` | 🟡 | Quake II port: savegames in a folder per game. Pick per game. Unverified. |  |
| vitaQuake 2 [Rogue] (`vitaquake2-rogue`) | `quake` | 🟡 | Quake II port: savegames in a folder per game. Pick per game. Unverified. |  |
| vitaQuake 2 [Xatrix] (`vitaquake2-xatrix`) | `quake` | 🟡 | Quake II port: savegames in a folder per game. Pick per game. Unverified. |  |
| vitaQuake 2 [Zaero] (`vitaquake2-zaero`) | `quake` | 🟡 | Quake II port: savegames in a folder per game. Pick per game. Unverified. |  |
| Dolphin (`dolphin`) | `consolearcade`, `gc`, `triforce`, `wii` | 🟠 | GameCube memory cards / Wii NAND in `saves/dolphin-emu/User/`: one card per region shared by all games. Per game with GCI folders (pick per game). |  |
| Flycast (`flycast`) | `arcade`, `atomiswave`, `consolearcade`, `dreamcast`, `mame`, `naomi`, `naomi2`, `naomigd` | 🟠 | Dreamcast VMU: shared `vmu_save_A1.bin` in the system folder by default. Turn on *Per-game VMUs*: then `{romName}.A1.bin` etc. in the saves folder, and *Other emulator* on it works. NAOMI / Atomiswave NVRAM is per game anyway. |  |
| PCEE2 (`pcee2`) | `ps2` | 🟠 | PS2: shared memory cards, as LRPS2. |  |
| LRPS2 (`pcsx2`) | `ps2` | 🟠 | LRPS2: shared PS2 memory cards. A slot holds the whole card: loading one game's slot rolls back the others. |  |
| YabaSanshiro (`yabasanshiro`) | `saturn`, `saturnjp` | 🟠 | Saturn backup RAM: shared by default, per-game with the core's option (then `{romName}.srm` → *Other emulator*). Unverified. |  |
| Boom 3 (`boom3`) | `doom` | ❔ | Doom 3 port: save location unknown. |  |
| CannonBall (OutRun) (`cannonball`) | `ports` | ❔ | Port: each keeps its own save files, mostly in RetroArch's saves or system folder under the core's name. Pick per game. |  |
| Craft (Minecraft) (`craft`) | `ports` | ❔ | Port: each keeps its own save files, mostly in RetroArch's saves or system folder under the core's name. Pick per game. |  |
| drs (Cave Story) (`doukutsu_rs`) | `ports` | ❔ | Port: each keeps its own save files, mostly in RetroArch's saves or system folder under the core's name. Pick per game. |  |
| ECWolf (Wolfenstein 3D) (`ecwolf`) | `ports` | ❔ | Port: each keeps its own save files, mostly in RetroArch's saves or system folder under the core's name. Pick per game. |  |
| Mr.Boom (Bomberman) (`mrboom`) | `ports` | ❔ | Port: each keeps its own save files, mostly in RetroArch's saves or system folder under the core's name. Pick per game. |  |
| NXEngine (Cave Story) (`nxengine`) | `ports` | ❔ | Port: each keeps its own save files, mostly in RetroArch's saves or system folder under the core's name. Pick per game. |  |
| OpenLara (Tomb Raider) (`openlara`) | `ports` | ❔ | Port: each keeps its own save files, mostly in RetroArch's saves or system folder under the core's name. Pick per game. |  |
| Super Bros War (`superbroswar`) | `ports` | ❔ | Port: each keeps its own save files, mostly in RetroArch's saves or system folder under the core's name. Pick per game. |  |
| EightyOne (`81`) | `zx81` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| a5200 (`a5200`) | `atari5200` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| AmiArcadia (`amiarcadia`) | `arcadia` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| Amiberry (`amiberry`) | `amiga`, `amiga1200`, `amiga600`, `amigacd32`, `cdtv` | ⚪ | Amiga: games save onto disk images (the game file). |  |
| AppleWin (`applewin`) | `apple2` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| Atari800 (`atari800`) | `atari5200`, `atari800`, `atarixe` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| b2 (`b2`) | `bbcmicro` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| blueMSX (`bluemsx`) | `colecovision`, `msx`, `msx1`, `msx2`, `msxturbor`, `sg-1000`, `spectravideo` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| Caprice32 (`cap32`) | `amstradcpc`, `gx4000` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| CrocoDS (`crocods`) | `amstradcpc`, `gx4000` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| DICE (`dice`) | `arcade`, `mame` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| DirkSimple (`dirksimple`) | `daphne`, `laserdisc` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| DOSBox-Core (`dosbox_core`) | `dos`, `pc` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| DOSBox-SVN (`dosbox_svn`) | `dos`, `pc` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| FB Alpha 2012 (`fbalpha2012`) | `arcade`, `cps`, `cps1`, `cps2`, `cps3`, `fba`, `mame` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| FB Alpha 2012 CPS-1 (`fbalpha2012_cps1`) | `cps`, `cps1`, `fba` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| FB Alpha 2012 CPS-2 (`fbalpha2012_cps2`) | `cps`, `cps2`, `fba` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| FB Alpha 2012 CPS-3 (`fbalpha2012_cps3`) | `cps`, `cps3`, `fba` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| FB Alpha 2012 Neo Geo (`fbalpha2012_neogeo`) | `fba` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| FinalBurn Neo (`fbneo`) | `arcade`, `cps`, `cps1`, `cps2`, `cps3`, `fbneo`, `mame`, `neogeo` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| fMSX (`fmsx`) | `msx`, `msx1`, `msx2` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| FreeChaF (`freechaf`) | `channelf` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| FreeIntv (`freeintv`) | `intellivision` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| Fuse (`fuse`) | `zxspectrum` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| Gearcoleco (`gearcoleco`) | `colecovision` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| Geolith (`geolith`) | `arcade`, `mame`, `neogeo`, `neogeocd`, `neogeocdjp` | ⚪ | Neo Geo arcade/AES: NVRAM and memory card as files named after the ROM. Rarely useful. |  |
| Handheld Electronic (GW) (`gw`) | `gameandwatch`, `lcdgames` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| Hatari (`hatari`) | `atarist` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| Hatari 2014 (`hatari2014`) | `atarist` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| HBMAME (`hbmame`) | `arcade`, `mame` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| JollyCV (`jollycv`) | `colecovision`, `crvision` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| MAME 2000 (`mame2000`) | `arcade`, `cps`, `cps1`, `cps2`, `cps3`, `mame` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| MAME 2003 (`mame2003`) | `arcade`, `cps`, `cps1`, `cps2`, `cps3`, `mame` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| MAME 2003-Plus (`mame2003_plus`) | `arcade`, `cps`, `cps1`, `cps2`, `cps3`, `mame` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| MAME 2010 (`mame2010`) | `arcade`, `cps`, `cps1`, `cps2`, `cps3`, `mame` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| MAME - Current (`mamearcade`) | `arcade`, `consolearcade`, `cps`, `cps1`, `cps2`, `cps3`, `mame`, `model2`, `model3`, `neogeo`, `stv` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| Multi (MESS) (`mamemess`) | `gameandwatch`, `lcdgames`, `mess` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| Mini vMac (`minivmac`) | `macintosh` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| MojoZork (`mojozork`) | `zmachine` | ⚪ | Z-machine: in-game saves, rarely used through ES-DE. Unverified. |  |
| O2EM (`mu`) | `palm` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| Neko Project II (`nekop2`) | `pc98` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| Neko Project II Kai (`np2kai`) | `pc98` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| O2EM (`o2em`) | `odyssey2`, `videopac` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| Potator (`potator`) | `supervision` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| PUAE (`puae`) | `amiga`, `amiga1200`, `amiga600`, `amigacd32`, `cdtv` | ⚪ | Amiga: games save onto disk images; the core can redirect disk writes to separate save files (`.sav`/`.hdf` overlays) named after the disk. Possibly *Other emulator* on those. Unverified. |  |
| PUAE 2021 (`puae2021`) | `amiga`, `amiga1200`, `amiga600`, `amigacd32`, `cdtv` | ⚪ | As PUAE. |  |
| PX68k (`px68k`) | `x68000` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| QUASI88 (`quasi88`) | `pc88` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| SAME CDi (`same_cdi`) | `cdimono1` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| SameDuck (`sameduck`) | `megaduck` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| Supermodel (`supermodel`) | `arcade`, `mame`, `model3` | ⚪ | Arcade: only NVRAM / high scores / settings per ROM short name, nothing players usually swap. Pickable per game if wanted. |  |
| Theodore (`theodore`) | `moto`, `to8` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| Uzem (`uzem`) | `uzebox` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| vecx (`vecx`) | `vectrex` | ⚪ | Games on this system have no battery saves: nothing to swap. |  |
| VICE x128 (`vice_x128`) | `c64` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| VICE x64 Fast (`vice_x64`) | `c64` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| VICE x64sc Accurate (`vice_x64sc`) | `c64` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| VICE xplus4 (`vice_xplus4`) | `plus4` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| VICE x64 SuperCPU (`vice_xscpu64`) | `c64` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| VICE xvic (`vice_xvic`) | `vic20` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| VirtualXT (`virtualxt`) | `dos`, `pc` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |
| X Millennium (`x1`) | `x1` | ⚪ | Computer emulator: games save onto their disk image (the game file), which SaveSlots never swaps, or don't save. |  |

## By system

Every system ES-DE knows, with the rating of each emulator it offers (RetroArch cores in *italics*).
The best option is listed first; ⚠ marks a built-in core with a caveat on that system (such as backup
RAM shared by all games, or a save file type to verify). Details are in the tables above.

| System | | Emulators |
|---|---|---|
| 3DO Interactive Multiplayer (`3do`) | 🟢 | 🟢 *Opera*, 🟠 Real3DOPlayer |
| Acorn Archimedes (`archimedes`) | ⚪ | ⚪ MAME4droid Current |
| Acorn Computers BBC Micro (`bbcmicro`) | ⚪ | ⚪ MAME4droid Current, ⚪ *b2* |
| Acorn Electron (`electron`) | ⚪ | ⚪ MAME4droid Current |
| Adobe Flash (`flash`) | 🔴 | 🔴 Ruffle, 🔴 SWF Player |
| AdvanceMAME (`mame-advmame`) | – | No Android emulator in ES-DE's configuration |
| Adventure Game Studio Game Engine (`ags`) | – | No Android emulator in ES-DE's configuration |
| Amstrad CPC (`amstradcpc`) | ⚪ | ⚪ *Caprice32*, ⚪ *CrocoDS*, ⚪ MAME4droid Current |
| Amstrad GX4000 (`gx4000`) | ⚪ | ⚪ *Caprice32*, ⚪ *CrocoDS*, ⚪ MAME4droid Current |
| Android Apps (`androidapps`) | – | No Android emulator in ES-DE's configuration |
| Android Games (`androidgames`) | – | No Android emulator in ES-DE's configuration |
| Apple II (`apple2`) | ⚪ | ⚪ *AppleWin*, ⚪ MAME4droid Current |
| Apple IIGS (`apple2gs`) | ⚪ | ⚪ MAME4droid Current |
| Apple Macintosh (`macintosh`) | ⚪ | ⚪ MAME4droid Current, ⚪ *Mini vMac* |
| Arcade (`arcade`) | 🟠 | 🟠 *Flycast*, 🟠 Flycast, ⚪ *MAME - Current*, ⚪ *MAME 2010*, ⚪ *MAME 2003-Plus*, ⚪ *MAME 2003*, ⚪ *MAME 2000*, ⚪ *HBMAME*, ⚪ MAME4droid Current, ⚪ MAME4droid, ⚪ NEO.emu, ⚪ *FinalBurn Neo*, ⚪ *FB Alpha 2012*, ⚪ *Geolith*, ⚪ *DICE*, ⚪ *Supermodel*, ⚪ SUPER3 |
| Arduboy Miniature Game System (`arduboy`) | 🟢 | 🟢 *Arduous*, 🟢 *Ardens* |
| Atari 2600 (`atari2600`) | ✅ | ✅ *Stella*, ✅ *Stella 2014*, ✅ *Stella 2023*, ✅ *Tia*, ⚪ 2600.emu |
| Atari 5200 (`atari5200`) | ⚪ | ⚪ *a5200*, ⚪ *Atari800* |
| Atari 7800 ProSystem (`atari7800`) | ✅ | ✅ *ProSystem*, ⚪ MAME4droid Current |
| Atari 800 (`atari800`) | ⚪ | ⚪ *Atari800* |
| Atari Jaguar (`atarijaguar`) | 🟢 | 🟢 *Virtual Jaguar*, 🟢 IrataJaguar, ⚪ MAME4droid Current |
| Atari Jaguar CD (`atarijaguarcd`) | 🟢 | 🟢 *Virtual Jaguar* |
| Atari Lynx (`atarilynx`) | ✅ | ✅ *Handy*, ✅ *Beetle Lynx*, ✅ *Gearlynx*, ✅ *Holani*, ⚪ Lynx.emu |
| Atari ST (`atarist`) | ⚪ | ⚪ *Hatari*, ⚪ *Hatari 2014* |
| Atari XE (`atarixe`) | ⚪ | ⚪ *Atari800* |
| Bally Astrocade (`astrocde`) | ⚪ | ⚪ MAME4droid Current |
| Bandai SuFami Turbo (`sufami`) | ✅ | ✅ *Snes9x*, ✅ *Snes9x 2010*, ✅ *Snes9x 2005 Plus*, ✅ *bsnes*, ✅ *bsnes-hd beta*, ✅ *bsnes-jg*, ✅ *bsnes-mercury Accuracy*, 🟢 Snes9x EX+ |
| Bandai WonderSwan (`wonderswan`) | ✅ | ✅ *Beetle WonderSwan*, ✅ *MesenCE*, 🟢 Swan.emu |
| Bandai WonderSwan Color (`wonderswancolor`) | ✅ | ✅ *Beetle WonderSwan*, ✅ *MesenCE*, 🟢 Swan.emu |
| Bit Corporation Gamate (`gamate`) | ⚪ | ⚪ MAME4droid Current |
| Capcom Play System (`cps`) | ⚪ | ⚪ *MAME - Current*, ⚪ *MAME 2010*, ⚪ *MAME 2003-Plus*, ⚪ *MAME 2003*, ⚪ *MAME 2000*, ⚪ MAME4droid Current, ⚪ MAME4droid, ⚪ *FinalBurn Neo*, ⚪ *FB Alpha 2012*, ⚪ *FB Alpha 2012 CPS-1*, ⚪ *FB Alpha 2012 CPS-2*, ⚪ *FB Alpha 2012 CPS-3* |
| Capcom Play System I (`cps1`) | ⚪ | ⚪ *MAME - Current*, ⚪ *MAME 2010*, ⚪ *MAME 2003-Plus*, ⚪ *MAME 2003*, ⚪ *MAME 2000*, ⚪ MAME4droid Current, ⚪ MAME4droid, ⚪ *FinalBurn Neo*, ⚪ *FB Alpha 2012*, ⚪ *FB Alpha 2012 CPS-1* |
| Capcom Play System II (`cps2`) | ⚪ | ⚪ *MAME - Current*, ⚪ *MAME 2010*, ⚪ *MAME 2003-Plus*, ⚪ *MAME 2003*, ⚪ *MAME 2000*, ⚪ MAME4droid Current, ⚪ MAME4droid, ⚪ *FinalBurn Neo*, ⚪ *FB Alpha 2012*, ⚪ *FB Alpha 2012 CPS-2* |
| Capcom Play System III (`cps3`) | ⚪ | ⚪ *MAME - Current*, ⚪ *MAME 2010*, ⚪ *MAME 2003-Plus*, ⚪ *MAME 2003*, ⚪ *MAME 2000*, ⚪ MAME4droid Current, ⚪ MAME4droid, ⚪ *FinalBurn Neo*, ⚪ *FB Alpha 2012*, ⚪ *FB Alpha 2012 CPS-3* |
| Casio PV-1000 (`pv1000`) | ⚪ | ⚪ MAME4droid Current |
| ChaiLove Game Engine (`chailove`) | 🟢 | 🟢 *ChaiLove* |
| Coleco Adam (`adam`) | ⚪ | ⚪ MAME4droid Current, ⚪ ColEm |
| Coleco ColecoVision (`colecovision`) | 🟢 | 🟢 *BlastEm*, ⚪ *blueMSX*, ⚪ *Gearcoleco*, ⚪ *JollyCV*, ⚪ MSX.emu, ⚪ ColEm |
| Commodore 64 (`c64`) | ⚪ | ⚪ *VICE x64sc Accurate*, ⚪ *VICE x64 Fast*, ⚪ *VICE x64 SuperCPU*, ⚪ *VICE x128*, ⚪ C64.emu |
| Commodore Amiga (`amiga`) | ⚪ | ⚪ *PUAE*, ⚪ *PUAE 2021*, ⚪ *Amiberry* |
| Commodore Amiga 1200 (`amiga1200`) | ⚪ | ⚪ *PUAE*, ⚪ *PUAE 2021*, ⚪ *Amiberry* |
| Commodore Amiga 600 (`amiga600`) | ⚪ | ⚪ *PUAE*, ⚪ *PUAE 2021*, ⚪ *Amiberry* |
| Commodore Amiga CD32 (`amigacd32`) | ⚪ | ⚪ *PUAE*, ⚪ *PUAE 2021*, ⚪ *Amiberry* |
| Commodore CDTV (`cdtv`) | ⚪ | ⚪ *PUAE*, ⚪ *PUAE 2021*, ⚪ *Amiberry* |
| Commodore Plus/4 (`plus4`) | ⚪ | ⚪ *VICE xplus4* |
| Commodore VIC-20 (`vic20`) | ⚪ | ⚪ *VICE xvic* |
| Console Arcade Systems (`consolearcade`) | 🟡 | 🟡 aPS3e Game Serial, 🟡 ARMSX3 Game Serial, 🟡 EmuCoreC Directory or ISO, 🟠 *Flycast*, 🟠 Flycast, 🟠 *Dolphin*, 🟠 Dolphin, ⚪ *MAME - Current*, ⚪ MAME4droid Current |
| Creatronic Mega Duck (`megaduck`) | ⚪ | ⚪ *SameDuck*, ⚪ MAME4droid Current |
| Daphne Arcade LaserDisc Emulator (`daphne`) | ⚪ | ⚪ MAME4droid Current, ⚪ *DirkSimple* |
| Desktop Applications (`desktop`) | – | No Android emulator in ES-DE's configuration |
| Doom (`doom`) | 🟡 | 🟡 *PrBoom*, ❔ *Boom 3* |
| DOS (PC) (`dos`) | 🟢 | 🟢 *DOSBox-Pure*, ⚪ *DOSBox-Core*, ⚪ *DOSBox-SVN*, ⚪ *VirtualXT* |
| Dragon Data Dragon 32 (`dragon32`) | ⚪ | ⚪ MAME4droid Current |
| EasyRPG Game Engine (`easyrpg`) | 🟡 | 🟡 *EasyRPG* |
| Emerson Arcadia 2001 (`arcadia`) | ⚪ | ⚪ *AmiArcadia*, ⚪ DroidArcadia, ⚪ MAME4droid Current |
| Emulators (`emulators`) | – | No Android emulator in ES-DE's configuration |
| Epic Games Store (`epic`) | 🔴 | 🔴 GameNative, 🔴 WinNative |
| Epoch Super Cassette Vision (`scv`) | ⚪ | ⚪ MAME4droid Current |
| Fairchild Channel F (`channelf`) | ⚪ | ⚪ *FreeChaF*, ⚪ MAME4droid Current |
| FinalBurn Alpha (`fba`) | ⚪ | ⚪ *FB Alpha 2012*, ⚪ *FB Alpha 2012 Neo Geo*, ⚪ *FB Alpha 2012 CPS-1*, ⚪ *FB Alpha 2012 CPS-2*, ⚪ *FB Alpha 2012 CPS-3* |
| FinalBurn Neo (`fbneo`) | ⚪ | ⚪ *FinalBurn Neo* |
| Fujitsu FM Towns (`fmtowns`) | ⚪ | ⚪ MAME4droid Current |
| Fujitsu FM-7 (`fm7`) | ⚪ | ⚪ MAME4droid Current |
| Funtech Super A'Can (`supracan`) | ⚪ | ⚪ MAME4droid Current |
| Future Pinball (`fpinball`) | – | No Android emulator in ES-DE's configuration |
| GCE Vectrex (`vectrex`) | ⚪ | ⚪ *vecx*, ⚪ MAME4droid Current |
| Google Android (`android`) | – | No Android emulator in ES-DE's configuration |
| Hartung Game Master (`gmaster`) | ⚪ | ⚪ MAME4droid Current |
| IBM PC (`pc`) | 🟢 | 🟢 *DOSBox-Pure*, ⚪ *DOSBox-Core*, ⚪ *DOSBox-SVN*, ⚪ *VirtualXT* |
| Infocom Z-machine (`zmachine`) | ⚪ | ⚪ *MojoZork* |
| Java 2 Micro Edition (J2ME) (`j2me`) | 🟡 | 🟡 J2ME Loader, 🟡 JL-Mod, 🟡 *SquirrelJME* |
| Kodi Home Theatre Software (`kodi`) | – | No Android emulator in ES-DE's configuration |
| LaserDisc Games (`laserdisc`) | ⚪ | ⚪ MAME4droid Current, ⚪ *DirkSimple* |
| LCD Handheld Games (`lcdgames`) | ⚪ | ⚪ *Multi (MESS)*, ⚪ MAME4droid Current, ⚪ *Handheld Electronic (GW)* |
| LowRes NX Fantasy Console (`lowresnx`) | 🟢 | 🟢 *LowRes NX* |
| Lutris Open Gaming Platform (`lutris`) | – | No Android emulator in ES-DE's configuration |
| Lutro Game Engine (`lutro`) | 🟢 | 🟢 *Lutro* |
| M.U.G.E.N Game Engine (`mugen`) | – | No Android emulator in ES-DE's configuration |
| Magnavox Odyssey 2 (`odyssey2`) | ⚪ | ⚪ *O2EM*, ⚪ MAME4droid Current |
| Mattel Electronics Intellivision (`intellivision`) | ⚪ | ⚪ *FreeIntv*, ⚪ MAME4droid Current |
| MGT SAM Coupé (`samcoupe`) | ⚪ | ⚪ Speccy |
| Microsoft Windows (`windows`) | 🔴 | 🔴 Winlator Cmod, 🔴 Winlator Cmod Glibc, 🔴 Winlator Cmod PRoot, 🔴 GameNative, 🔴 GameHub Lite, 🔴 WinNative |
| Microsoft Windows 3.x (`windows3x`) | 🟢 | 🟢 *DOSBox-Pure* |
| Microsoft Windows 9x (`windows9x`) | 🟢 | 🟢 *DOSBox-Pure* |
| Microsoft Xbox (`xbox`) | 🟠 | 🟠 X1 BOX, 🟠 hakuX, ❔ Xenra |
| Microsoft Xbox 360 (`xbox360`) | ❔ | ❔ aX360e, ❔ XenDroid, ❔ Xenra |
| Microsoft Xbox One (`xboxone`) | – | No Android emulator in ES-DE's configuration |
| MSX (`msx`) | ⚪ | ⚪ *blueMSX*, ⚪ *fMSX*, ⚪ fMSX, ⚪ MSX.emu |
| MSX Turbo R (`msxturbor`) | ⚪ | ⚪ *blueMSX*, ⚪ MSX.emu |
| MSX1 (`msx1`) | ⚪ | ⚪ *blueMSX*, ⚪ *fMSX*, ⚪ fMSX, ⚪ MSX.emu |
| MSX2 (`msx2`) | ⚪ | ⚪ *blueMSX*, ⚪ *fMSX*, ⚪ fMSX, ⚪ MSX.emu |
| Multi Emulator Super System (`mess`) | ⚪ | ⚪ *Multi (MESS)* |
| Multiple Arcade Machine Emulator (`mame`) | 🟠 | 🟠 *Flycast*, 🟠 Flycast, ⚪ *MAME - Current*, ⚪ *MAME 2010*, ⚪ *MAME 2003-Plus*, ⚪ *MAME 2003*, ⚪ *MAME 2000*, ⚪ *HBMAME*, ⚪ MAME4droid Current, ⚪ MAME4droid, ⚪ NEO.emu, ⚪ *FinalBurn Neo*, ⚪ *FB Alpha 2012*, ⚪ *Geolith*, ⚪ *DICE*, ⚪ *Supermodel*, ⚪ SUPER3 |
| Namco-Sega-Nintendo Triforce (`triforce`) | 🟠 | 🟠 *Dolphin*, 🟠 Dolphin |
| NEC PC Engine (`pcengine`) | ✅ | ✅ *Beetle PCE*, ✅ *Beetle PCE Fast*, ✅ *Beetle SuperGrafx*, ✅ *Geargrafx*, ✅ *MesenCE*, 🟢 PCE.emu |
| NEC PC Engine CD (`pcenginecd`) | ✅ | ✅ *Beetle PCE*, ✅ *Beetle PCE Fast*, ✅ *Beetle SuperGrafx*, ✅ *Geargrafx*, ✅ *MesenCE*, 🟢 PCE.emu |
| NEC PC-8800 Series (`pc88`) | ⚪ | ⚪ *QUASI88* |
| NEC PC-9800 Series (`pc98`) | ⚪ | ⚪ *Neko Project II Kai*, ⚪ *Neko Project II* |
| NEC PC-FX (`pcfx`) | 🟢 | 🟢 *Beetle PC-FX* |
| NEC SuperGrafx (`supergrafx`) | ✅ | ✅ *Beetle SuperGrafx*, ✅ *Beetle PCE*, ✅ *Geargrafx*, ✅ *MesenCE*, 🟢 PCE.emu |
| NEC TurboGrafx-16 (`tg16`) | ✅ | ✅ *Beetle PCE*, ✅ *Beetle PCE Fast*, ✅ *Beetle SuperGrafx*, ✅ *Geargrafx*, ✅ *MesenCE*, 🟢 PCE.emu |
| NEC TurboGrafx-CD (`tg-cd`) | 🟢 | 🟢 *Beetle PCE*, 🟢 *Beetle PCE Fast*, 🟢 *Beetle SuperGrafx*, 🟢 *Geargrafx*, 🟢 *MesenCE*, 🟢 PCE.emu |
| Nintendo 3DS (`n3ds`) | ✅ | ✅ Azahar, ✅ AzaharPlus, ✅ Citra, ✅ Citra Canary, ✅ Lime3DS, 🟢 Citra MMJ, 🟢 Mandarine, 🟡 *Azahar*, 🟡 *Citra*, 🟡 *Citra 2018*, 🟡 Panda3DS |
| Nintendo 64 (`n64`) | ✅ | ✅ *Mupen64Plus-Next*, ✅ *ParaLLEl N64*, 🟡 M64Plus FZ, 🟡 Mupen64Plus AE |
| Nintendo 64DD (`n64dd`) | 🟢 | 🟢 *Mupen64Plus-Next*, 🟢 *ParaLLEl N64*, 🟡 M64Plus FZ, 🟡 Mupen64Plus AE |
| Nintendo DS (`nds`) | ✅ | ✅ *melonDS DS* ⚠, ✅ *melonDS* ⚠, ✅ melonDS, ✅ melonDS Nightly, ✅ *DeSmuME* ⚠, ✅ *DeSmuME 2015* ⚠, ✅ *NooDS* ⚠, ✅ DraStic, ✅ *SkyEmu* ⚠, 🟢 WatermelonDS, 🟢 NooDS, 🟢 SkyEmu, ❔ SeedlessDS |
| Nintendo Entertainment System (`nes`) | ✅ | ✅ *Mesen*, ✅ *MesenCE*, ✅ *Nestopia*, ✅ *FCEUmm*, ✅ *QuickNES*, ✅ *RustyNES*, 🟢 NES.emu, 🟢 iNES, 🟢 Nesoid |
| Nintendo Famicom Disk System (`fds`) | ✅ | ✅ *Mesen*, ✅ *MesenCE*, ✅ *Nestopia* ⚠, ✅ *FCEUmm* ⚠, ✅ *RustyNES*, 🟢 NES.emu, 🟢 iNES, 🟢 Nesoid |
| Nintendo Family Computer (`famicom`) | ✅ | ✅ *Mesen*, ✅ *MesenCE*, ✅ *Nestopia*, ✅ *FCEUmm*, ✅ *QuickNES*, ✅ *RustyNES*, 🟢 NES.emu, 🟢 iNES, 🟢 Nesoid |
| Nintendo Game and Watch (`gameandwatch`) | ⚪ | ⚪ *Multi (MESS)*, ⚪ MAME4droid Current, ⚪ *Handheld Electronic (GW)* |
| Nintendo Game Boy (`gb`) | ✅ | ✅ *Gambatte*, ✅ *SameBoy*, ✅ *Gearboy*, ✅ *TGB Dual*, ✅ *DoubleCherryGB*, ✅ *IroGB*, ✅ *Mesen-S*, ✅ *MesenCE*, ✅ *bsnes*, ✅ *mGBA*, ✅ *VBA-M*, ✅ *SkyEmu* ⚠, 🟢 SkyEmu, 🟢 GBC.emu, 🟢 My OldBoy!, 🟢 Pizza Boy GBC, ❔ Linkboy |
| Nintendo Game Boy Advance (`gba`) | ✅ | ✅ *mGBA*, ✅ *VBA-M*, ✅ *VBA Next*, ✅ *gpSP*, ✅ *NooDS* ⚠, ✅ *SkyEmu* ⚠, ✅ *MesenCE*, 🟢 NooDS, 🟢 SkyEmu, 🟢 GBA.emu, 🟢 My Boy!, 🟢 Pizza Boy GBA, ❔ Linkboy |
| Nintendo Game Boy Color (`gbc`) | ✅ | ✅ *Gambatte*, ✅ *SameBoy*, ✅ *Gearboy*, ✅ *TGB Dual*, ✅ *DoubleCherryGB*, ✅ *IroGB*, ✅ *Mesen-S*, ✅ *MesenCE*, ✅ *bsnes*, ✅ *mGBA*, ✅ *VBA-M*, ✅ *SkyEmu* ⚠, 🟢 SkyEmu, 🟢 GBC.emu, 🟢 My OldBoy!, 🟢 Pizza Boy GBC, ❔ Linkboy |
| Nintendo GameCube (`gc`) | 🟠 | 🟠 *Dolphin*, 🟠 Dolphin, 🟠 Dolphin MMJR, 🟠 Dolphin MMJR2 |
| Nintendo Pokémon Mini (`pokemini`) | 🟢 | 🟢 *PokeMini* |
| Nintendo Satellaview (`satellaview`) | ✅ | ✅ *Snes9x*, ✅ *Snes9x 2010*, ✅ *Snes9x 2005 Plus*, ✅ *bsnes*, ✅ *bsnes-hd beta*, ✅ *bsnes-jg*, ✅ *bsnes-mercury Accuracy*, ✅ *Mesen-S*, ✅ *MesenCE*, 🟢 Snes9x EX+ |
| Nintendo SFC (Super Famicom) (`sfc`) | ✅ | ✅ *Snes9x*, ✅ *Snes9x 2010*, ✅ *Snes9x 2005 Plus*, ✅ *bsnes*, ✅ *bsnes-hd beta*, ✅ *bsnes-jg*, ✅ *bsnes-mercury Accuracy*, ✅ *Beetle Supafaust*, ✅ *Mesen-S*, ✅ *MesenCE*, 🟢 Snes9x EX+ |
| Nintendo SNES (Super Nintendo) (`snes`) | ✅ | ✅ *Snes9x*, ✅ *Snes9x 2010*, ✅ *Snes9x 2005 Plus*, ✅ *bsnes*, ✅ *bsnes-hd beta*, ✅ *bsnes-jg*, ✅ *bsnes-mercury Accuracy*, ✅ *Beetle Supafaust*, ✅ *Mesen-S*, ✅ *MesenCE*, 🟢 Snes9x EX+ |
| Nintendo SNES (Super Nintendo) (`snesna`) | ✅ | ✅ *Snes9x*, ✅ *Snes9x 2010*, ✅ *Snes9x 2005 Plus*, ✅ *bsnes*, ✅ *bsnes-hd beta*, ✅ *bsnes-jg*, ✅ *bsnes-mercury Accuracy*, ✅ *Beetle Supafaust*, ✅ *Mesen-S*, ✅ *MesenCE*, 🟢 Snes9x EX+ |
| Nintendo Super Game Boy (`sgb`) | ✅ | ✅ *Mesen-S*, ✅ *MesenCE*, ✅ *SameBoy*, ✅ *mGBA* |
| Nintendo Switch (`switch`) | 🟡 | 🟡 Eden, 🟡 Eden Nightly, 🟡 Kenji-NX, 🟡 Skyline |
| Nintendo Virtual Boy (`virtualboy`) | ✅ | ✅ *Beetle VB*, 🟢 Virtual Virtual Boy |
| Nintendo Wii (`wii`) | 🟠 | 🟠 *Dolphin*, 🟠 Dolphin, 🟠 Dolphin MMJR, 🟠 Dolphin MMJR2 |
| Nintendo Wii U (`wiiu`) | 🟡 | 🟡 Cemu, 🟡 *Cemu* |
| Nokia N-Gage (`ngage`) | 🟡 | 🟡 EKA2L1 |
| OpenBOR Game Engine (`openbor`) | ❔ | ❔ OpenBOR |
| Othello Multivision (`multivision`) | 🟢 | 🟢 *Gearsystem*, 🟢 MasterGear |
| Palm OS (`palm`) | ⚪ | ⚪ *O2EM* |
| PC Arcade Systems (`pcarcade`) | 🔴 | 🔴 Winlator Cmod, 🔴 Winlator Cmod Glibc, 🔴 Winlator Cmod PRoot, 🔴 WinNative |
| Philips CD-i (`cdimono1`) | ⚪ | ⚪ *SAME CDi*, ⚪ MAME4droid Current |
| Philips Videopac G7000 (`videopac`) | ⚪ | ⚪ *O2EM*, ⚪ MAME4droid Current |
| PICO-8 Fantasy Console (`pico8`) | 🟢 | 🟢 *Fake-08*, 🟢 *Retro8*, 🟡 PICO-8, ❔ Infinity |
| Ports (`ports`) | ❔ | ❔ *ECWolf (Wolfenstein 3D)*, ❔ *CannonBall (OutRun)*, ❔ *Craft (Minecraft)*, ❔ *Mr.Boom (Bomberman)*, ❔ *NXEngine (Cave Story)*, ❔ *drs (Cave Story)*, ❔ *OpenLara (Tomb Raider)*, ❔ *Super Bros War*, ❔ Starboard |
| Quake (`quake`) | 🟡 | 🟡 *TyrQuake*, 🟡 *vitaQuake 2*, 🟡 *vitaQuake 2 [Rogue]*, 🟡 *vitaQuake 2 [Xatrix]*, 🟡 *vitaQuake 2 [Zaero]* |
| Sammy Corporation Atomiswave (`atomiswave`) | 🟠 | 🟠 *Flycast*, 🟠 Flycast |
| ScummVM Game Engine (`scummvm`) | 🟡 | 🟡 *ScummVM*, 🟡 ScummVM |
| Sega CD (`segacd`) | ✅ | ✅ *Genesis Plus GX* ⚠, ✅ *Genesis Plus GX Wide* ⚠, ✅ *PicoDrive* ⚠, ✅ *BlastEm*, ✅ *ClownMDEmu*, 🟢 MD.emu, 🟢 Pizza Boy SC |
| Sega Dreamcast (`dreamcast`) | 🟠 | 🟠 *Flycast*, 🟠 Flycast, 🟠 Redream |
| Sega Game Gear (`gamegear`) | ✅ | ✅ *Genesis Plus GX*, ✅ *Genesis Plus GX Wide*, ✅ *Gearsystem*, ✅ *SMS Plus GX*, ✅ *PicoDrive*, ✅ *BlastEm*, ✅ *MesenCE*, 🟢 Pizza Boy SC, 🟢 MasterGear |
| Sega Genesis (`genesis`) | ✅ | ✅ *Genesis Plus GX*, ✅ *Genesis Plus GX Wide*, ✅ *PicoDrive*, ✅ *BlastEm*, ✅ *ClownMDEmu*, 🟢 MD.emu, 🟢 Pizza Boy SC |
| Sega Genesis 32X (`sega32xna`) | ✅ | ✅ *PicoDrive*, ✅ *BlastEm* |
| Sega Mark III (`mark3`) | ✅ | ✅ *Genesis Plus GX*, ✅ *Genesis Plus GX Wide*, ✅ *SMS Plus GX*, ✅ *Gearsystem*, ✅ *PicoDrive*, ✅ *BlastEm*, ✅ *MesenCE*, 🟢 MD.emu, 🟢 Pizza Boy SC, 🟢 MasterGear |
| Sega Master System (`mastersystem`) | ✅ | ✅ *Genesis Plus GX*, ✅ *Genesis Plus GX Wide*, ✅ *SMS Plus GX*, ✅ *Gearsystem*, ✅ *PicoDrive*, ✅ *BlastEm*, ✅ *MesenCE*, 🟢 MD.emu, 🟢 Pizza Boy SC, 🟢 MasterGear |
| Sega Mega Drive (`megadrive`) | ✅ | ✅ *Genesis Plus GX*, ✅ *Genesis Plus GX Wide*, ✅ *PicoDrive*, ✅ *BlastEm*, ✅ *ClownMDEmu*, 🟢 MD.emu, 🟢 Pizza Boy SC |
| Sega Mega Drive (`megadrivejp`) | ✅ | ✅ *Genesis Plus GX*, ✅ *Genesis Plus GX Wide*, ✅ *PicoDrive*, ✅ *BlastEm*, ✅ *ClownMDEmu*, 🟢 MD.emu, 🟢 Pizza Boy SC |
| Sega Mega Drive 32X (`sega32x`) | ✅ | ✅ *PicoDrive*, ✅ *BlastEm* |
| Sega Mega-CD (`megacd`) | 🟢 | 🟢 *Genesis Plus GX*, 🟢 *Genesis Plus GX Wide*, 🟢 *PicoDrive*, 🟢 *BlastEm*, 🟢 *ClownMDEmu*, 🟢 MD.emu, 🟢 Pizza Boy SC |
| Sega Mega-CD (`megacdjp`) | 🟢 | 🟢 *Genesis Plus GX*, 🟢 *Genesis Plus GX Wide*, 🟢 *PicoDrive*, 🟢 *BlastEm*, 🟢 *ClownMDEmu*, 🟢 MD.emu, 🟢 Pizza Boy SC |
| Sega Model 2 (`model2`) | ⚪ | ⚪ *MAME - Current*, ⚪ MAME4droid Current |
| Sega Model 3 (`model3`) | ⚪ | ⚪ *Supermodel*, ⚪ SUPER3, ⚪ *MAME - Current*, ⚪ MAME4droid Current |
| Sega NAOMI (`naomi`) | 🟠 | 🟠 *Flycast*, 🟠 Flycast |
| Sega NAOMI 2 (`naomi2`) | 🟠 | 🟠 *Flycast*, 🟠 Flycast |
| Sega NAOMI GD-ROM (`naomigd`) | 🟠 | 🟠 *Flycast*, 🟠 Flycast |
| Sega Saturn (`saturn`) | 🟢 | 🟢 *Beetle Saturn*, 🟢 *Yabause*, 🟢 Saturn.emu, 🟠 *YabaSanshiro*, 🟠 Yaba Sanshiro 2 |
| Sega Saturn (`saturnjp`) | 🟢 | 🟢 *Beetle Saturn*, 🟢 *Yabause*, 🟢 Saturn.emu, 🟠 *YabaSanshiro*, 🟠 Yaba Sanshiro 2 |
| Sega SG-1000 (`sg-1000`) | 🟢 | 🟢 *Genesis Plus GX*, 🟢 *Genesis Plus GX Wide*, 🟢 *Gearsystem*, 🟢 *BlastEm*, 🟢 MasterGear, ⚪ *blueMSX* |
| Sega Super 32X (`sega32xjp`) | ✅ | ✅ *PicoDrive*, ✅ *BlastEm* |
| Sega Titan Video Game System (`stv`) | ⚪ | ⚪ *MAME - Current*, ⚪ MAME4droid Current, ⚪ MAME4droid |
| Sharp X1 (`x1`) | ⚪ | ⚪ *X Millennium*, ⚪ MAME4droid Current |
| Sharp X68000 (`x68000`) | ⚪ | ⚪ *PX68k*, ⚪ MAME4droid Current |
| Sinclair ZX Spectrum (`zxspectrum`) | ⚪ | ⚪ *Fuse*, ⚪ Speccy |
| Sinclair ZX Spectrum Next (`zxnext`) | – | No Android emulator in ES-DE's configuration |
| Sinclair ZX81 (`zx81`) | ⚪ | ⚪ *EightyOne* |
| SNK Neo Geo (`neogeo`) | ⚪ | ⚪ *FinalBurn Neo*, ⚪ *Geolith*, ⚪ NEO.emu, ⚪ *MAME - Current*, ⚪ MAME4droid Current, ⚪ MAME4droid |
| SNK Neo Geo CD (`neogeocd`) | 🟢 | 🟢 *NeoCD*, ⚪ *Geolith*, ⚪ MAME4droid Current |
| SNK Neo Geo CD (`neogeocdjp`) | 🟢 | 🟢 *NeoCD*, ⚪ *Geolith*, ⚪ MAME4droid Current |
| SNK Neo Geo Pocket (`ngp`) | ✅ | ✅ *Beetle NeoPop*, ✅ *RACE*, 🟢 NGP.emu |
| SNK Neo Geo Pocket Color (`ngpc`) | ✅ | ✅ *Beetle NeoPop*, ✅ *RACE*, 🟢 NGP.emu |
| Solarus Game Engine (`solarus`) | – | No Android emulator in ES-DE's configuration |
| Sony PlayStation (`psx`) | ✅ | ✅ *Beetle PSX*, ✅ *Beetle PSX HW*, ✅ *PCSX-ReARMed*, ✅ *SwanStation*, 🟡 DuckStation, 🟠 ePSXe, 🟠 FPseNG, 🟠 FPse, ❔ ARMSX1 |
| Sony PlayStation 2 (`ps2`) | 🟠 | 🟠 *PCEE2*, 🟠 *LRPS2*, 🟠 NetherSX2, 🟠 NetherSX2-Turnip, 🟠 NetherSX2-Turnip Classic, 🟠 ARMSX2, 🟠 EmuCoreX |
| Sony PlayStation 3 (`ps3`) | 🟡 | 🟡 aPS3e Game Serial, 🟡 ARMSX3 Game Serial, 🟡 EmuCoreC Directory or ISO |
| Sony PlayStation 4 (`ps4`) | ❔ | ❔ BachataS4 |
| Sony PlayStation Portable (`psp`) | 🟡 | 🟡 *PPSSPP*, 🟡 PPSSPP |
| Sony PlayStation Vita (`psvita`) | 🟡 | 🟡 Vita3K, 🟡 EmuCoreV |
| Spectravideo (`spectravideo`) | ⚪ | ⚪ *blueMSX* |
| Symbian (`symbian`) | 🟡 | 🟡 EKA2L1 |
| Taito Type X (`type-x`) | 🔴 | 🔴 Winlator Cmod, 🔴 Winlator Cmod Glibc, 🔴 Winlator Cmod PRoot, 🔴 WinNative |
| Tandy Color Computer (`coco`) | ⚪ | ⚪ MAME4droid Current |
| Tandy TRS-80 (`trs-80`) | – | No Android emulator in ES-DE's configuration |
| Tangerine Computer Systems Oric (`oric`) | ⚪ | ⚪ MAME4droid Current |
| Tano Dragon (`tanodragon`) | ⚪ | ⚪ MAME4droid Current |
| Texas Instruments TI-99 (`ti99`) | ⚪ | ⚪ MAME4droid Current |
| Thomson MO/TO Series (`moto`) | ⚪ | ⚪ *Theodore* |
| Thomson TO8 (`to8`) | ⚪ | ⚪ *Theodore* |
| TIC-80 Fantasy Computer (`tic80`) | 🟢 | 🟢 *TIC-80* |
| Tiger Electronics Game.com (`gamecom`) | ⚪ | ⚪ MAME4droid Current |
| Uzebox Open Source Console (`uzebox`) | ⚪ | ⚪ *Uzem* |
| Valve Steam (`steam`) | 🔴 | 🔴 GameNative, 🔴 GameHub Lite, 🔴 WinNative |
| Vircon32 Virtual Console (`vircon32`) | 🟢 | 🟢 *Vircon32* |
| Visual Pinball (`vpinball`) | ⚪ | ⚪ Visual Pinball |
| VTech CreatiVision (`crvision`) | ⚪ | ⚪ *JollyCV*, ⚪ MAME4droid Current |
| VTech V.Smile (`vsmile`) | ⚪ | ⚪ MAME4droid Current, ⚪ D.Smile |
| WASM-4 Fantasy Console (`wasm4`) | 🟢 | 🟢 *WASM-4* |
| Watara Supervision (`supervision`) | ⚪ | ⚪ *Potator*, ⚪ MAME4droid Current |

---

Made from ES-DE 3.5.0-65's configuration. When a new ES-DE snapshot (`dev.ps1 platforms`) adds
systems or emulators, add rows for them by hand.
