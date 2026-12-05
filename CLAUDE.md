# SaveSlots

## Dev workflow (quick reference)

`dev.ps1` in the repo root wraps the whole loop (Windows/PowerShell; it sets `JAVA_HOME` to Android
Studio's bundled JDK, since this Gradle/AGP version needs Java 17+). See `docs/DEVELOPMENT.md`:

```powershell
.\dev.ps1 pair <ip:pairPort> <code>   # one-time wireless-ADB pairing (usually auto-connects via mDNS after)
.\dev.ps1 install                     # build → install → grant permission
.\dev.ps1 fixture                     # fake DS game SSTest + fake DraStic saves (unfixture removes)
.\dev.ps1 launch                      # simulate ES-DE launching through profile nds/drastic
.\dev.ps1 inspect                     # list SaveSlots' stored slot files
.\dev.ps1 screenshot shot.png         # grab the device screen
.\dev.ps1 platforms                   # regenerate assets/platforms/platforms.json from the device's ES-DE
.\dev.ps1 daijishou                   # regenerate assets/daijishou/platforms.json from Daijishō's GitHub repo
```

The test device's address goes in git-ignored `testDevices.local.txt` (first non-comment line →
`ANDROID_SERIAL`); never write device addresses or other personal data into tracked files.
Use `-Rom` and `-Profile <system/slug>` to change the simulated launch (the profile must be enabled
in setup). Test slot logic only with fake games — never real saves.

## Purpose

SaveSlots is an Android app that adds PSP-style named save slots to any retro emulator that runs under **EmulationStation Desktop Edition (ES-DE)**. Emulators natively offer one save file per game. This app sits between ES-DE and the emulator: ES-DE launches SaveSlots instead of the emulator directly, the user picks a slot, the app swaps the save files, then forwards the launch to the real emulator.

### User flow
1. **Setup wizard** (first start after installing): permissions → SaveSlots folder (restores the setup
   saved there) → copy slots in if moving from elsewhere → emulators (check where each installed
   emulator keeps each platform's saves) → launcher (ES-DE: its and the ROMs folders, then tick which
   detected emulators to offer per system, **Write ES-DE configuration**) → restart ES-DE. Later
   changes: open SaveSlots from the app drawer.
2. In ES-DE, pick a "SaveSlots: …" alternative emulator for a system or a single game.
3. Launching a game starts SaveSlots (relayed by ES-DE) → list of named slots next to the ES-DE cover art.
4. Loading a slot: capture the live save into the active slot if it changed → write the chosen slot to
   the live location (an empty slot clears it) → relay ES-DE's launch intent to the real emulator.

---

## Architecture

```
app/src/main/
├── java/com/saveslots/
│   ├── SaveSlotsApp.kt              # Application — manual DI, singleton holders
│   ├── MainActivity.kt              # Parses a launch (LaunchContract); null → setup
│   ├── data/
│   │   ├── db/                      # Room: games, save_slots, emulator_setups, launcher_profiles, launch_rules
│   │   ├── model/                   # EmulatorDefinition (apps, save layouts), Platforms (assets/platforms snapshot), LaunchRequest, GameInfo
│   │   ├── preferences/AppPreferences.kt   # DataStore: root and slot dirs, launch delay, sort, setup flags, launcher settings
│   │   └── repository/
│   │       ├── SlotStore.kt         # Slot folder (source of truth) + DB index, sync, folder changes
│   │       ├── EmulatorSetups.kt    # Per platform + app: where saves are (guess, ensure, → SaveStrategy)
│   │       └── ConfigStore.kt       # {root}/config/saveslots.json: the setup, saved/restored
│   ├── launcher/                    # Launcher support (docs/LAUNCHERS.md: the integration contract)
│   │   ├── LaunchContract.kt        # Launcher-neutral launch: SS_PROFILE + ROM (ROM_PATH or data URI)
│   │   ├── LauncherIntegration.kt   # Plugin interface (metadata, config, setup) + Launchers registry
│   │   ├── LauncherSetup.kt         # An integration's setup row status, page + wizard step (Compose), SetupHost
│   │   ├── LauncherSettings.kt      # An integration's own settings (DataStore launcher.<id>.*, in the config file)
│   │   ├── LaunchRules.kt           # ROM / folder → platform + app for launches without SS_PROFILE (wizard)
│   │   ├── LaunchTargets.kt         # A launch → LaunchTarget (platform, app) via launch option or rule
│   │   ├── daijishou/               # Daijishō: DaijishouCatalog (assets/daijishou snapshot of its platform files),
│   │   │                            #   DaijishouPlatformWriter ("… (SaveSlots)" platform files to import), setup page
│   │   └── esde/                    # Built-in ES-DE integration: EsDeIntegration (+ ROM scan), EsDeSetup +
│   │                                #   EsDeSetupViewModel (its setup page: folders, launch options, Write), EsDeCatalog
│   │                                #   (es_systems/es_find_rules from the installed APK), EsDeEmulatorDetector
│   │                                #   (installed apps → ES-DE commands: EXACT / FORK / GENERIC), EsDeConfigWriter
│   │                                #   (custom_systems), EsDeMetadataReader (gamelist + media)
│   ├── util/Paths.kt                # content:// URI → /storage path (pickers, launch data)
│   ├── domain/
│   │   ├── InstalledApps.kt         # Apps with a launcher icon (emulator pickers)
│   │   ├── EmulatorDefinitionLoader.kt  # Save definitions: assets/emulators + user dir, by package; validated
│   │   ├── RomIdentity.kt           # {variables} for a ROM: built-ins, then RomReaders
│   │   ├── RomReaders.kt            # Variables read from ROM files (3DS title ID…), per platform
│   │   ├── SaveSetManager.kt        # Resolve / hash / capture / restore a save set
│   │   ├── SaveLocationGuesser.kt   # Default folder per layout + best guess (RetroArch cfg, existing saves), by package
│   │   ├── saveinfo/                # Per-slot "player · play time · dex · badges" (reader plugins)
│   │   └── EmulatorLauncher.kt      # Relays the launcher's intent to the real emulator
│   └── ui/
│       ├── Navigation.kt            # Game launch → slots; app icon → setup
│       ├── SaveSlotScreen.kt / SaveSlotViewModel.kt   # Slot list + sync-and-swap logic
│       ├── GameMenu.kt              # Start in the picker: per-game tracked files/folders, link to setup
│       ├── NoSavesPrompt.kt         # Picker: "which files are the save?" when a game tracks none
│       ├── LaunchWizardScreen.kt / LaunchWizardViewModel.kt  # First launch from an unknown launcher
│       ├── SetupScreen.kt / SetupViewModel.kt         # General, emulators, controller, launcher rows → pages
│       ├── EmulatorsPage.kt / EmulatorsViewModel.kt   # Setup → Emulators (also a setup-wizard step)
│       ├── SetupWizard.kt / SetupWizardViewModel.kt   # First start: permissions, folder, slots, emulators, launchers
│       ├── SetupWidgets.kt          # Section, FolderRow, SaveFolderMenu… shared with launcher pages
│       ├── input/Gamepad.kt         # Controller: keycode → PadButton mapping, dispatcher, PadHandler
│       ├── input/PadUi.kt           # Button hints, in-window dialogs, on-screen keyboard, focusRing
│       └── theme/
└── assets/emulators/                # Save definitions: drastic, melonds, retroarch, citra, custom
```

### Key concepts
- **Save strategy, independent of launchers.** Where saves are is SaveSlots' own knowledge, keyed
  by Android package: save definitions name their apps (`<app package>`), and an **emulator setup**
  (`emulator_setups`, platform + package) records, per platform, which definition/layout/folder an
  app uses (`definitionId ""` = game-specific saves only). Made from `SaveLocationGuesser`'s guess
  the first time the app is used on that platform (`EmulatorSetups.ensure`, `confirmed = false`:
  "check it" until the user confirms or changes it in Setup → Emulators). `savesLike` is the
  package whose knowledge applies (a fork's original). A libretro core can override its app's
  layout + folder for its launches (`core_overrides`, platform + package + core file id;
  `EmulatorSetups.strategy` applies it when the launch's core has one), e.g. a core with
  RetroArch's per-core `savefile_directory` override. At runtime: the game's own tracking
  (game menu) on top of the emulator setup; with neither, the picker asks which files are the
  save (`NoSavesPrompt`: suggestions named after the ROM, pickers, "Play without slots this time").
- **Launchers** only write launch options. ES-DE is built in (setup, config writing, metadata). Any
  other launcher works through `LaunchContract` (the emulator's intent + the ROM; `SS_PROFILE`
  optional), without metadata unless a `LauncherIntegration` exists for it
  (`SaveSlotsApp.launchers`). Slot logic never depends on a launcher. A launch resolves
  (`LaunchTargets`) to a `LaunchTarget` (platform + app component): by `SS_PROFILE` → launch option
  (`launcher_profiles`), else by launch rule, else the wizard. The intent targets SaveSlots, so the
  app comes from there; `{core}` comes from the intent's extras (libretro path).
- **Launch wizard** (no `SS_PROFILE`, no rule): `LaunchWizardScreen` asks app → platform (any;
  the app's known ones first) → saves (only while that app's setup for the platform isn't
  confirmed; unknown apps: a folder with `custom.xml`'s `{romName}.*`, or per-game picks) → scope
  (this game or the folder) and stores the setup + a `launch_rules` row. Game menu → "Change
  emulator setup" re-runs it (rule-based launches only). The ROM file is never part of a save
  (`LiveEntry.rom`), even if a pattern or tracked folder includes it.
- **Setup wizard + config file.** The SaveSlots folder (`root_dir`, default `/storage/emulated/0/SaveSlots`,
  the only folder setting SaveSlots has for itself) holds `saves/` (the slots, always there),
  `config/saveslots.json` (emulator setups and core overrides, launch options, launch rules, per-game tracking, portable settings:
  `ConfigStore`) and `emulators/` (user save definitions). Only `saves/` is meant to be
  shared/synced; the rest is this device's setup.
  The DB + DataStore are the working copy: once setup is done, `SaveSlotsApp` writes the config 1 s
  after any change (never before: an empty fresh DB must not overwrite it). Uninstalling wipes the
  DB and DataStore, so the `setup_done` flag (DataStore) is gone and the wizard always runs after
  an install (`allowBackup="false"`, so Android's backup can't bring the flag back). Wizard: permissions → root (confirming
  restores its config unless the DB already holds it) → "copy your saves folder here" if the slot
  folder is empty → emulators (`EmulatorsPage`) → launchers, each via `LauncherSetup.Wizard`
  (default: its page + Done). ES-DE's wizard asks for its and the ROMs folders, then shows its page
  (launch options as the config restored them) and finishes on Write. Setup → "Run the setup
  wizard again" re-runs it (`setup_rerun`: B on the first step closes it).
- **Setup page**: General (slot folder, launch delay), Emulators, Controller, Launcher
  integrations: one row per registered integration (its `LauncherSetup.status()`) plus Other
  launchers; each opens a page inside SetupScreen (`page`, B returns). **Emulators**
  (`EmulatorsViewModel`): installed apps the definitions know, grouped by platform (platforms
  launchers have games for first, `LauncherIntegration.platforms/roms`; "show all"), each with the
  guess and "Set up", or its setup (folder menu, optional entries, existing-save count, "Looks
  right"). An app whose definition has a `<core>` table (RetroArch) shows instead "Saves like
  RetroArch · one folder per core [Change]" and a line per core: name (+ "▶ via <launcher>" for
  the core a launch option runs through SaveSlots) · folder · the platform's games with a save
  there. Cores: every core the bundled snapshot offers for the platform on that app
  (`Platforms.cores`; which are installed can't be seen: RetroArch's private storage) plus any
  other in use. Only cores in use are listed (a launch option, RetroArch's `content_history.lpl`
  via `RetroArchHistory`, or saves in its folder; worked out each time, nothing stored) or with
  their own setting; the rest are folded behind "Show all N cores". Each core line opens its own
  folder menu ("Same as <app>'s setting" first, then the layouts, Browse) = its core override; "Add an app" for forks/unknown apps on any platform (saves like a definition, or per
  game); definitions left out for mistakes are listed. An integration's page is its own
  `LauncherSetup.Page` (ES-DE: `EsDeSetup`, with folders, launch options linking to Emulators via
  `SetupHost.openEmulators`, and Write). SetupViewModel holds only general settings and the rules.
- **Integration contract** (docs/LAUNCHERS.md, "Adding a launcher integration"): an integration
  lives in `launcher/<name>/` and is registered in `SaveSlotsApp.launchers`. Its settings go in its
  `LauncherSettings` (`prefs.launcher(id)`, keys `launcher.<id>.<key>`, exported to the config file
  automatically; ES-DE: `dir`, `romDir`). Its launch options carry `launcherId = id`; ids of non-ES-DE integrations are
  prefixed `<id>:`.
- **Daijishō** (`launcher/daijishou/`): launch options are Daijishō's own players
  (`assets/daijishou/platforms.json`, a snapshot of its GitHub repo's `platforms/` made with
  `dev.ps1 daijishou`; MIT, `DAIJISHOU-LICENSE.txt` next to it) whose app is installed, ids
  `daijishou:<daijishō platform>/<player id>`; a bare RetroArch core (`-e LIBRETRO melonds`) is
  rewritten to its core file so `{core}` resolves. Write puts `{root}/daijishou/SaveSlots-<id>.json`
  per platform, in the page's mode (`launcher.daijishou.mode`, `DaijishouPlatformWriter.Mode`):
  SEPARATE (default) = Daijishō's platform with uniqueId `saveslots.<id>`, name "… (SaveSlots)",
  shortname `ss-<shortname>`, only our players (never replaces the user's, untouched by Daijishō's
  platform updates; the user adds the ROM folder under Paths, a SAF grant only they can give);
  REPLACE (the page warns first) = Daijishō's own platform file, same id, our players appended so
  the default player stays Daijishō's (erases the user's own changes to that platform; a Daijishō
  platform update drops our players). Our players: uniqueId `saveslots.<player id>`, `-n` →
  SaveSlots, + our three extras, killPackageProcesses off. Replace on re-import keeps folders,
  games and stats (verified for SEPARATE). The user picks a SaveSlots player per game (Edit item →
  Custom player) or platform. A file whose mode changed or that is no longer written: a REPLACE
  one gets `Daijishou-<id>.json` (the snapshot's file, to import back), a SEPARATE one is named
  for deletion in Daijishō (the write message says so). All of a path's games appear; sync only
  adds games, never removes them.
  Daijishō ids that differ from ES-DE's map to
  ES-DE names (`DaijishouCatalog.ES_DE_NAMES`: 3ds → n3ds…) so slots are shared across launchers.
  No metadata: Daijishō's media is in its private storage.
- **Launcher id** (`SS_LAUNCHER`): launches name the integration that wrote their launch options
  (ES-DE: `esde`), and metadata is asked of it alone; without it, every integration in order.
- **Platforms** (`Platforms`, `SaveSlotsApp.platforms`): ids, display names, ROM extensions,
  the emulator apps per platform and each RetroArch command's core file id come from `assets/platforms/platforms.json`, a snapshot of ES-DE's
  bundled `es_systems.xml` + `es_find_rules.xml` made at development time (`dev.ps1 platforms`,
  from the device's ES-DE; ES-DE is MIT, its notice is `ES-DE-LICENSE.txt` next to it, and the
  JSON's `credit` names the version). Nothing outside `launcher/esde/` needs ES-DE installed.
  Regional variants ES-DE names alike get the region from their id ("Sega Mega Drive (Japan)").
  The launch wizard guesses a platform from the folder name, else the extension
  (`PREFERRED_SYSTEMS` for shared ones like `.gb`, else the one platform that accepts it).
- **ES-DE launch options come from the installed ES-DE.** Its bundled config says how to launch
  (read live, `EsDeCatalog`: the managed `<system>` copies must match the ES-DE that reads them);
  `EsDeEmulatorDetector` matches installed apps to ES-DE commands: EXACT (package in find rules), FORK
  (unknown package containing an activity class a rule names, e.g. a renamed Azahar build —
  packages ES-DE knows are never treated as forks), GENERIC (app declares it can VIEW a content://
  file). Where saves are is never taken from ES-DE.
- **Launch option** (`launcher_profiles`, id like `nds/drastic`): one app offered for one platform
  by a launcher — the ES-DE command it was derived from, target activity, `savesLike`.
- **Save location** (an emulator setup's layout + base folder). `SaveLocationGuesser` (by package):
  RetroArch's own settings (`Android/data/<pkg>/files/retroarch.cfg`, readable by SaveSlots
  (verified on device): `savefile_directory`, `sort_savefiles_enable`,
  `savefiles_in_content_dir`), else the layout where most of the platform's ROMs already have a
  save (`{core}`: any core's folder), else the first layout. The Emulators page shows only the
  folder (for RetroArch-style apps, per core, see above; in the app-level Change menu a `{core}`
  one as real folders: each core the platform's launch options use, else the core folders
  already holding its saves, else the parent folder; `SaveLocationGuesser.coreFolders`); its Change menu lists each layout with a path preview (the guess marked "Detected") plus
  Browse. A browsed folder on a per-ROM layout switches to the first layout that has a single folder.
- **Per-game tracking** (game menu, Start in the picker; `game_tracking` table, device-local, JSON
  `GameTracking`): definition entries switched on/off for this game (overriding the emulator setup's
  optional-entry defaults) plus files/folders the user added by absolute path. Shows each entry's
  live status. Added items may not overlap another entry (incl. pattern matches) or the slot
  folder. **Untracked items are left alone**: each slot's `save/.entries` lists the entry keys it
  holds; a load writes only held entries; a save keeps the slot's copy of held-but-untracked
  entries. A slot without `.entries` (made by hand) holds the entry folders it has; a never-saved slot
  holds everything (empty → fresh start). Entry keys: definition index ("0", "1", …, hashed
  exactly as before) or `c` + SHA-1 of the added path.
- **Save info** (`domain/saveinfo`): the slot list shows what a slot's save says (player, play
  time, caught/seen, badges, champion). Plugin-style: a `SaveInfoReader` says which games it
  accepts (from the ROM header: GB title, GBA/NDS game code, 3DS title ID — randomizers and most
  hacks keep it) and reads a slot's stored files; readers are registered in `SaveInfoReaders.ALL`.
  Pokémon Gen 1–7 are built in (offsets/checksums per PKHeX's documentation of the formats; code
  is our own). Each reader verifies the save's own checksums, and every field is sanity-checked
  and left out if implausible; a never-played save (no name, 0:00) shows nothing. Hacks are read
  with the base game's offsets, so a field a hack moved can look plausible yet be wrong; where a
  hack commonly moves data, it is located/validated against an anchor instead (Gen 1: enlarged
  item bags shift money…Hall of Fame, found where the trainer ID equals the first party Pokémon's
  OT ID; Gen 2: Pokédex dropped if that check fails). Each field (`InfoField`) can be hidden per
  game in the game menu ("Shown in the slot list", only for games a reader supports; stored as
  `GameTracking.hiddenInfo`); the cache keeps parsed `SaveInfo`, so toggling doesn't re-read. Read off the
  main thread under `SlotStore.lock`, cached by content hash. Test against real saves without
  touching slots: `SaveInfoSamplesTest` (JVM) reads a folder of copied saves + 512-byte ROM
  headers given in `SAVEINFO_SAMPLES` (see the test's comment); skipped when unset.
- **Save definition** (XML): where an emulator family keeps saves, naming its apps by package
  (`<app package activity base>`; `base` overrides the default folder for that build). A save is
  always a **set of files and folders** relative to a base folder — no per-emulator code.
  Variables in `{braces}`: built-ins `{romName}`, `{romFile}`, `{romDir}`, `{system}`, `{core}`
  (folder bases only, resolved at launch); any other is asked of the `RomReaders` for the
  platform (3DS: `{titleId}`, `{titleIdLow}`, `{extdataId}` from the NCSD/NCCH header at 0x108 /
  0x118). Definitions are validated at load (unknown variables, layouts, apps); a bad one is left
  out and listed on the Emulators page. Platforms are ES-DE's system names (`Platforms`). The format is documented at the top of `assets/emulators/drastic.xml`; files in
  `{SaveSlots folder}/emulators/` (default `/storage/emulated/0/SaveSlots/emulators/`) override or add definitions.
- **Game identity** = system + ROM file name (`gameKey`, e.g. `nds/Game (USA).nds`).
- **Sync uses content hashes, not timestamps.** Each slot stores the SHA-256 of its save set.
  The live save is never overwritten without being stored (`captureIfChanged`). The active slot is
  per device **and live location** (`active_slots(gameKey, location)`, DB only) together with `hash`,
  what that slot held when this location last stored/loaded it. The location
  (`SaveSetManager.location`) is the resolved paths of the layout's required entries: each emulator
  (each RetroArch core folder) keeps its own copy of the save, so switching emulators never mistakes
  one's stale copy for new progress; apps writing the same files share one. The slot can change
  elsewhere (another device via a synced folder, or another emulator here):
  live = slot → nothing; slot unchanged since → capture into it (an active slot with content but no
  `hash` counts as changed: unknown history is never overwritten); slot changed elsewhere but live
  unchanged → nothing (the slot is newer); both changed → live goes into a new "<name> (<app>,
  <time>)" slot. No active slot → a slot with identical content (and loadable here) becomes active,
  else a new "Recovered" slot ("Default save" for a game with no slots). The capture runs when the picker opens
  (skipped while the emulator is running) and again before a load (a no-op if unchanged); SaveSlots
  isn't running during play. A slot's "Saved" time is the save file's mtime at capture.
- **A slot remembers whose save it holds.** Each capture records in `slot.json` the save definition
  (`definition`, only if the slot holds definition entries) and the app (`app` package, `appName`).
  Entry keys are definition indices, so a slot of another definition can't be loaded (DraStic's
  `0` = `.dsv`, melonDS's `0` = `.sav`): the picker refuses with "launch it with <app>" before the
  confirmation and again before the swap. Apps of one definition (melonDS, its nightly, forks set to
  "saves like" it) load each other's slots. The slot list shows "Saved with <app>" only when another
  app stored the slot (gold "· <this app> can't load it" when the format differs); usually nothing.
  A capture into a slot of another definition (the app's setup changed) drops that definition's
  entries and keeps only the user's own (`c…`); sync rehashes such a slot with `hashHeld`.
- **The picker appears complete.** `SaveSlotViewModel.init` prepares everything the first screen
  shows (metadata + cover decoded in parallel with sync, backup on open and the slots' save info)
  before `isLoading` turns false; until then a progress bar (`loadProgress`, per step), then the
  screen fades in at once. The theme's window/splash background is the app's navy.
  Anything shown at the first frame must be loaded there, not afterwards.
- **Swaps are verified, not timed.** Copies are fsynced; a capture is committed only if the copy's
  hash equals the live hash taken just before it, and a restore must make the live hash equal the
  slot's stored copy. Each gets 2 attempts, then the load fails without launching (a failed restore
  puts the previous save back).
- **Emulator left running** (Home instead of quitting) still holds the old save in memory and can
  write it over the swapped one after launch, which no pre-launch check can see. Android gives apps
  no way to see or (since Android 14) stop other apps' processes, so `EmulatorLauncher.isRunning`
  reads `dumpsys activity activities` ("* Hist" rows), before the load confirmation (and again before
  the swap). If the emulator has a live activity, the load
  is refused with a "close it first" prompt and nothing is touched: it guards against a user
  mistake rather than fixing it. No closing/killing on purpose: an app's `am kill` / `force-stop`
  of another app does nothing on Android 14 (verified), and killing would lose saves still held in
  memory. It needs
  DUMP + PACKAGE_USAGE_STATS, both grantable only via `pm grant` as shell or root (dev.ps1 install
  does it); without them the check is skipped. For users, SaveSlots writes
  `grant-running-check.sh` into the SaveSlots folder while the check is off (app start, setup page,
  wizard folder step; `EmulatorLauncher.writeGrantScript`): run as root with a handheld's script
  tool, or `adb shell sh <path>`. dumpsys needs the usage-stats *permission*, not just the AppOp
  that Settings → Usage access sets.

### Slot storage layout
`saves` in the SaveSlots folder (default `/storage/emulated/0/SaveSlots/saves`; the SaveSlots folder is
changeable in setup), so slots survive uninstalling and can be backed up or synced:
```
{root}/.nomedia
{root}/{system}/{romFile}/{slotId}/slot.json             id, name, createdAt, savedAt, hash, definition, app, appName
{root}/{system}/{romFile}/{slotId}/save/{entryKey}/...   (position in the layout, or c… for an added item)
{root}/{system}/{romFile}/{slotId}/save/.entries         entry keys the slot holds
```
The folder is the source of truth; the DB is an index `SlotStore.sync` rebuilds per game when its
picker opens: slot folders → rows (one without slot.json is adopted), rows without a folder are
dropped (and stop being active), and a slot whose files are newer than its slot.json is rehashed
(changed outside the app). Slot ids are random 63-bit numbers so devices sharing the folder never
reuse one; a folder named by a non-number or another game's id gets a new random id and is
renamed. Nothing device-specific is in the folder.
Every change writes the folder first, then the DB. If the root can't be used, the picker shows an
error and changes nothing. `SlotStore.lock` serializes all slot file work.

Changing folders in setup. ES-DE, ROMs and each emulator's save folder say where *other* apps keep
data: changing them only changes where SaveSlots looks (nothing is moved). The ES-DE config lives in
the ES-DE folder, so setup checks it's there (`EsDeConfigWriter.isWritten`) and turns the Write
button gold if not. Slots are keyed by system + ROM file name, so a new ROMs folder keeps them. The
SaveSlots folder is SaveSlots' own data: current folder empty → just switch; else ask "move everything
there" / "start with no save slots there" (target without slots or config), or "use that folder"
(target has slots and/or a config, whose setup then replaces the current one; never merged; the
autosave is paused meanwhile, `SaveSlotsApp.configPaused`). After switching, an active slot that isn't in the new folder is dropped; the next backup
makes a slot with identical content active, else stores a "Recovered" slot, so nothing is
overwritten. An open picker re-syncs when the folder changes.

### Database
Room, version 3. Unreleased: schema changes bump the version and just rebuild the DB
(`fallbackToDestructiveMigration()`, which wipes the setup and each device's active slots; slots are
rebuilt from the slot folder). The DataStore's `setup_done` survives that, so `SaveSlotsApp`
opens the DB before the config autosave starts and, if it was rebuilt, restores the setup from the
config file (failing that, it clears `setup_done` so the wizard runs); otherwise the autosave would
write the empty setup over the config. Old formats need no support. From the
first release on, write a real `Migration` for every schema change.
`active_slots(gameKey, location, slotId, hash)`, `save_slots(id, gameKey, slotName, createdAt, lastModifiedAt, contentHash, definitionId, appPackage, appName)`,
`game_tracking`, `emulator_setups(platform, packageName, …)`, `core_overrides(platform, packageName, core, layoutId, baseDir)`, `launcher_profiles(id, launcherId, platform, sourceLabel, …)` (the launcher names it: ES-DE's label is
computed at write time),
`launch_rules(key, platform, targetComponent, appLabel)` — see `SaveSlotEntity.kt`. The config file
is format 1 (`ConfigStore.VERSION`); a file in another format isn't read.

### ES-DE integration
`EsDeConfigWriter` writes `ES-DE/custom_systems/es_find_rules.xml` (emulator `SAVESLOTS` →
`com.saveslots/.MainActivity`) and `es_systems.xml`. For each enabled launch option it adds:

```
<command label="SaveSlots: DraStic (Standalone)">%EMULATOR_SAVESLOTS% %ACTIVITY_CLEAR_TASK% %ACTIVITY_CLEAR_TOP% %DATA%=%ROMSAF%
  %EXTRA_SS_PROFILE%=nds/drastic %EXTRA_ROM_PATH%=%ROM% %EXTRA_SS_LAUNCHER%=esde</command>
```

i.e. ES-DE's own command for the emulator with `%EMULATOR_X%` → `%EMULATOR_SAVESLOTS%` and
`%ANDROIDPACKAGE%` → the real package, plus our two extras. The label is `SaveSlots: ` + ES-DE's own label for the
command (`EsDeConfigWriter.labels`, unique per system). Merge rules: systems the user hasn't
customized get a full copy of the bundled `<system>` marked `Managed by SaveSlots` (regenerated each
write); user-customized systems are kept verbatim with only our commands swapped; a user-made file is
backed up once as `*.before-saveslots`.

Facts verified on device:
- A custom system entry **replaces** the bundled one, so the whole `<system>` must be copied.
- ES-DE passes `%ROMSAF%` URIs **without** URI grants; emulators read them via their own persisted
  ROM-folder access. Daijishou passes its `{file.uri}` **with** `FLAG_GRANT_READ_URI_PERMISSION`
  (flg 0x14008001), and emulators may depend on it (DraStic without it: Permission Denial).
  `EmulatorLauncher.forward` passes grant flags on exactly as received; never add one we weren't
  given (we hold no grant → SecurityException).
- ES-DE only reads custom_systems at startup; restart it after changes.
- ES-DE on Android has no `%SYSTEM%` variable; the system is part of the launch option id.
- Not every ES-DE command has `%ACTIVITY_CLEAR_TASK%` (melonDS doesn't). Without it, launching while
  SaveSlots sits in the background just brings the old task (e.g. setup) to the front and drops the
  intent. Hence `launchMode="singleTask"` + `MainActivity.onNewIntent`. Don't add the clear flags to
  our commands instead: `EmulatorLauncher` forwards them to the emulator.
- The first D-pad DOWN after a touch is consumed by Android to leave touch mode and never reaches
  the app (not even pre-IME); only its UP arrives. `GamepadDispatcher` treats such an orphaned UP
  as the press.
- Compose `AlertDialog` is a separate window: its keys never reach `MainActivity`, so controller-driven
  dialogs are in-window overlays (`PadOverlay`).
- Some handhelds (e.g. Retroid Pocket) drop logcat lines below error level (and `uiautomator dump`
  fails), so diagnostic logs use `Log.e`; drive UI tests with `input tap` + screenshots.

### Controller input
`MainActivity` routes every key through `GamepadDispatcher` in the pre-IME stage. Logical buttons
are named by label (A = confirm, B = back); `ButtonMapping` holds the keycode of every button
(A/B/X/Y, D-pad, L/R, Start/Select; standard Android codes by default, changed by the setup wizard —
face buttons only or all — and stored in DataStore as `A=96,B=97,…`). With no `PadHandler`, remapped directions and A are translated to the DPAD codes Compose
focus navigation understands. Hint glyphs draw L/R as bumpers (a circle would read as L3/R3). B is always
system back, so overlays close via `BackHandler`. A key not consumed pre-IME arrives again at
`Activity.dispatchKeyEvent`; the dispatcher ignores that second delivery, matching events by content
(key, action, times), never by object identity: Android recycles `KeyEvent` objects.
Two styles:
- **Slot picker:** explicit `PadHandler` (▲▼ select, L/R ±5 rows, A load/new, Y rename, X delete (X again
  confirms, any other button cancels),
  Select sort order (name / created / last saved, either direction; default last saved, newest
  first; stored in DataStore for all games), Start game menu (tracking; its last row opens setup)); selection follows slots by id because
  renames and sort changes reorder the list; shared Load/Rename/Delete buttons act on the selected row. The most recently
  registered handler (topmost overlay) takes all input. Handlers must read state live (e.g. the
  `selected` state var), not values captured at the last recomposition: several presses can arrive
  before the next one.
- **Setup:** plain Compose focus navigation; rows are single focus stops with `focusRing()`; A is
  translated to DPAD_CENTER, L/R page by 5 rows. Test with `adb shell input gamepad keyevent KEYCODE_BUTTON_A`.

### Permissions
Requires `MANAGE_EXTERNAL_STORAGE` (Android 11+); the UI is gated behind a rationale screen
(`MainActivity.hasPermission`, refreshed in `onResume`). The manifest's `<queries>` block (launcher
apps) is required to see other installed apps (Android 11 package visibility). The folder picker is
only used to obtain a path; file access goes through All Files Access.

### Supported emulators
| Definition | Apps (packages)                              | Save set |
|------------|----------------------------------------------|----------|
| `drastic`  | `com.dsemu.drastic`                          | `DraStic/backup/{romName}.dsv` + `.sav` (+ optional `savestates/{romName}_*.dss`) |
| `melonds`  | `me.magnum.melonds` (+ `.nightly`), `me.magnum.melondualds` | `{romDir}/{romName}.sav` (+ optional `.ml*` states), or a separate folder |
| `retroarch`| `com.retroarch` (+ `.aarch64`, `.ra32`), cartridge-style systems | `{romName}.srm` + `.rtc` in RetroArch/saves/{core} (RetroArch's default sort-by-core; `{core}` from the launch's core via the `<core>` table, an existing matching folder wins), flat RetroArch/saves, or next to the ROM |
| `citra`    | Azahar, AzaharPlus, Lime3DS, Citra, Citra Canary | title save folder + extdata folder under the emulator's user folder, by title ID |
| `custom`   | none (any platform, for "saves like" picks)  | `{romName}.*` in a picked folder |

Left out on purpose (save folders unknown): SeedlessDS, Citra MMJ, Mandarine. Any app still works
with game-specific saves, or "saves like" a definition (Setup → Emulators → Add an app).
