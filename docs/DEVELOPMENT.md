# Developing SaveSlots

Package `com.saveslots`, entry point `com.saveslots/.MainActivity`. Architecture and design notes
are in [`CLAUDE.md`](../CLAUDE.md); launcher support in [`LAUNCHERS.md`](LAUNCHERS.md).

## Requirements

- Android Studio (its bundled JDK is used for builds: Gradle/AGP here needs Java 17+).
- An Android 11+ device with USB or wireless debugging enabled (Developer options).
- Optional: ES-DE and an emulator on the device to test real launches.

## The dev loop: `dev.ps1`

`dev.ps1` (Windows PowerShell) wraps building, installing and driving the app over ADB. It sets
`JAVA_HOME` to `C:\Program Files\Android\Android Studio\jbr` and uses the SDK's `adb` from
`%LOCALAPPDATA%\Android\Sdk`; adjust those two lines if yours are elsewhere.

When adb sees more than one device (a wireless device can show up twice), put your test device's
`ip:port` on a line of `testDevices.local.txt` in the repo root: `dev.ps1` sets `ANDROID_SERIAL`
from its first non-comment line (one already set in the shell wins). The file is git-ignored
(`*.local.txt`), so your device address never ends up in the repo.

```powershell
.\dev.ps1 pair <ip:pairPort> <code>   # one-time wireless pairing ("Pair device with pairing code")
.\dev.ps1 connect [ip:port]           # connect to a paired device (default: testDevices.local.txt)
.\dev.ps1 install                     # build debug, install, grant permissions
.\dev.ps1 fixture                     # fake DS game SSTest + fake DraStic saves (unfixture removes)
.\dev.ps1 launch                      # simulate ES-DE launching the game through profile nds/drastic
.\dev.ps1 run                         # install + launch
.\dev.ps1 inspect                     # list stored slot files
.\dev.ps1 logs                        # stream the app's logcat
.\dev.ps1 screenshot shot.png         # grab the device screen
.\dev.ps1 reset                       # clear the app's DB and settings, like a reinstall (setup wizard runs; slots + config stay)
.\dev.ps1 release                     # signed release APK, copied to the Desktop
.\dev.ps1 platforms                   # regenerate the platform snapshot from the device's ES-DE
.\dev.ps1 daijishou                   # regenerate the Daijishō platform snapshot from its GitHub repository
```

`app/src/main/assets/platforms/platforms.json` (platform names, ROM extensions, emulator apps) is
extracted from the ES-DE installed on the device (`es_systems.xml` + `es_find_rules.xml` in its
APK). Regenerate it when a new ES-DE release adds systems or emulators, and keep
`ES-DE-LICENSE.txt` (ES-DE's MIT notice) next to it.

`app/src/main/assets/daijishou/platforms.json` is Daijishō's platform files (scrapers, box art,
players) from its GitHub repository, which the Daijishō integration builds SaveSlots' platforms
from. Regenerate it when Daijishō adds platforms or players, and keep `DAIJISHOU-LICENSE.txt`
(Daijishō's MIT notice) next to it.

`-Rom <path>` and `-Profile <system/slug>` change the simulated launch; the profile must be enabled
in SaveSlots' setup first. Test slot logic with fake games (`fixture`), never with real saves.

On other platforms, the equivalents are `./gradlew installDebug` plus the `adb` commands in
`dev.ps1` (each function is a few lines).

## Permissions during development

- `MANAGE_EXTERNAL_STORAGE` is an AppOps permission (not a runtime one):
  `adb shell appops set com.saveslots MANAGE_EXTERNAL_STORAGE allow`.
- The "emulator still running" check needs `DUMP` and `PACKAGE_USAGE_STATS`, which only ADB can
  grant: `adb shell pm grant com.saveslots android.permission.DUMP` (and the same for
  `PACKAGE_USAGE_STATS`). Without them the check is skipped. Users get the same grant as
  `grant-running-check.sh` in the SaveSlots folder (run it as root, or `adb shell sh <path>`).

`dev.ps1 install` does all three.

## Logs and debugging

- Some handhelds drop logcat lines below error level, so the app's diagnostic logs use `Log.e`.
- Use a debug build for breakpoints: release builds are minified by R8.
- Slot files live in a normal folder (default `/storage/emulated/0/SaveSlots/saves`), so they can be
  inspected directly with `adb shell` (`dev.ps1 inspect`).

## Release signing

Release builds are signed with a key kept outside the repo, in
`~/.saveslots-signing/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`). Without that file the release APK is unsigned and won't install; create your own
keystore (Android Studio → Build → Generate Signed App Bundle / APK) to build one.

The version comes from `-PappVersion=MAJOR.MINOR[.PATCH]` (default `1.0`); the version code is
derived from it (`1.2` → 1002000), so each later release installs as an update. In PowerShell,
quote it: `.\gradlew.bat assembleRelease '-PappVersion=1.2'`.

## Releases (GitHub Actions)

`.github/workflows/release.yml` builds a signed APK when a version tag is pushed:

```bash
git tag v1.2
git push origin v1.2
```

It builds with `-PappVersion=1.2` and attaches `SaveSlots_v1.2.apk` to a **draft** release with
generated notes; review it on the Releases page and publish it. Running the workflow by hand
(Actions → Release → Run workflow) makes a test build, kept as a workflow artifact, without a
release.

In CI the key comes from repository secrets (Settings → Secrets and variables → Actions), passed
to the build as environment variables: `SAVESLOTS_KEYSTORE_BASE64` (the `.jks`, base64-encoded),
`SAVESLOTS_STORE_PASSWORD`, `SAVESLOTS_KEY_ALIAS`, `SAVESLOTS_KEY_PASSWORD`. Without them the
workflow fails instead of releasing an unsigned APK. Locally, the same variables (with
`SAVESLOTS_KEYSTORE` = the `.jks` path) work when there is no `keystore.properties`.
