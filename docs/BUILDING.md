# Building SaveSlots

How to build the APK from source. To work on the code (test device, fake games, debugging), see
[DEVELOPMENT.md](DEVELOPMENT.md).

## Requirements

- **JDK 17 or newer.** The Gradle / Android Gradle Plugin versions used here need it. Android
  Studio's bundled JDK works (Windows: `C:\Program Files\Android\Android Studio\jbr`).
- **Android SDK** with platform 35 (Android 15). The easiest way to get it is to install Android
  Studio and open the project once. Without Android Studio, install the command-line tools and set
  `sdk.dir` in `local.properties` (or `ANDROID_HOME`).
- Nothing else: the Gradle wrapper (`gradlew`) downloads the right Gradle version.

The app targets Android 11 (API 30) and newer.

## Debug build

```sh
./gradlew assembleDebug          # Windows: .\gradlew.bat assembleDebug
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`. To build and install it on a connected
device in one step:

```sh
./gradlew installDebug
```

A debug build is signed with Android's automatic debug key. It can't be installed over a release
build (different signature): uninstall first. Your slots and setup are kept, since they live in the
SaveSlots folder, not in the app.

On Windows, `.\dev.ps1 install` does the same and also grants the permissions (see
[DEVELOPMENT.md](DEVELOPMENT.md)). If the system `java` is older than 17, set `JAVA_HOME` first:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
```

## Release build

```sh
./gradlew assembleRelease -PappVersion=1.2
```

The APK is `app/build/outputs/apk/release/app-release.apk`. On Windows, `.\dev.ps1 release` builds
one (version 1.0) and copies it to the Desktop as `SaveSlots-release.apk`. In PowerShell, quote
the property: `'-PappVersion=1.2'`.

- **Version.** `-PappVersion=MAJOR.MINOR[.PATCH]` sets the version name (default `1.0`). The
  version code Android uses for updates is derived from it (`1.2` → 1002000, `1.2.3` → 1002003),
  so each later version installs as an update.
- **Minification.** Release builds are shrunk by R8, so use a debug build for breakpoints.

### Signing

A release APK must be signed, or Android won't install it. The key is kept outside the repository.
The build looks for it in this order:

1. `~/.saveslots-signing/keystore.properties`:

   ```properties
   storeFile=C:/path/to/saveslots.jks
   storePassword=…
   keyAlias=…
   keyPassword=…
   ```

2. Environment variables: `SAVESLOTS_KEYSTORE` (path to the `.jks`), `SAVESLOTS_STORE_PASSWORD`,
   `SAVESLOTS_KEY_ALIAS`, `SAVESLOTS_KEY_PASSWORD`.

With neither, the release APK is built unsigned. To make a keystore: Android Studio → Build →
Generate Signed App Bundle / APK → Create new. Keep it safe. Updates must be signed with the same
key, or users have to uninstall to update.

## Publishing a release (GitHub Actions)

`.github/workflows/release.yml` builds a signed APK when a version tag is pushed:

```sh
git tag v1.2
git push origin v1.2
```

It builds with `-PappVersion=1.2` and attaches `SaveSlots_v1.2.apk` to a **draft** release with
generated notes. Review it on the Releases page, then publish it. Running the workflow by hand
(Actions → Release → Run workflow) makes a test build, kept as a workflow artifact, without a
release.

In CI the key comes from repository secrets (Settings → Secrets and variables → Actions):

| Secret | Value |
|---|---|
| `SAVESLOTS_KEYSTORE_BASE64` | the `.jks` file, base64-encoded |
| `SAVESLOTS_STORE_PASSWORD` | its store password |
| `SAVESLOTS_KEY_ALIAS` | the key alias |
| `SAVESLOTS_KEY_PASSWORD` | the key password |

Without them the workflow fails rather than releasing an unsigned APK.

## Troubleshooting

- **"Android Gradle plugin requires Java 17"**: `JAVA_HOME` (or the `java` on `PATH`) points at an
  older JDK. Set it as shown above.
- **The build hangs with no CPU use**: another Gradle daemon (often Android Studio's) holds a lock.
  Close Android Studio or run `./gradlew --stop`.
- **"SDK location not found"**: open the project in Android Studio once, or create
  `local.properties` with `sdk.dir=<path to your Android SDK>`.
- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE`**: the installed app was signed with another key (debug vs.
  release, or someone else's build). Uninstall it first. Slots and setup in the SaveSlots folder
  are kept.
