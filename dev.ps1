<#
.SYNOPSIS
  SaveSlots dev-loop helper: build, install, launch (as ES-DE would), log, inspect.

.EXAMPLE
  .\dev.ps1 pair 192.168.1.50:37123 482913   # one-time, code from phone's "Pair device with pairing code"
  .\dev.ps1 connect 192.168.1.50:41234       # each session (port shown on phone's Wireless debugging screen)
  .\dev.ps1 run                              # build + install + grant permission + launch with test ROM
  .\dev.ps1 logs                             # stream this app's logcat
#>
param(
    [Parameter(Position = 0)] [string]$Command = "help",
    [Parameter(Position = 1)] [string]$Arg1,
    [Parameter(Position = 2)] [string]$Arg2,
    # Values for the simulated ES-DE launch. The profile must have been enabled in SaveSlots setup.
    [string]$Rom = "/storage/emulated/0/ROMs/nds/SSTest.nds",
    [string]$Profile = "nds/drastic"
)

$ErrorActionPreference = "Stop"
$Pkg = "com.saveslots"
$Activity = "$Pkg/.MainActivity"

# Gradle (AGP 8.7) needs Java 17+. The java.exe on PATH may be older, so use the JDK bundled with Android Studio.
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"

function Adb { & $Adb @args; if ($LASTEXITCODE -ne 0) { throw "adb $args failed ($LASTEXITCODE)" } }

function Build   { & "$PSScriptRoot\gradlew.bat" assembleDebug; if ($LASTEXITCODE -ne 0) { throw "build failed" } }
# Signed release APK, copied to the Desktop. Signing reads ~/.saveslots-signing/keystore.properties
# (see app/build.gradle.kts); without it the APK is unsigned and won't install.
function Release {
    & "$PSScriptRoot\gradlew.bat" assembleRelease; if ($LASTEXITCODE -ne 0) { throw "release build failed" }
    $apk = Join-Path $PSScriptRoot "app/build/outputs/apk/release/app-release.apk"
    $out = Join-Path ([Environment]::GetFolderPath("Desktop")) "SaveSlots-release.apk"
    Copy-Item $apk $out -Force
    Write-Host "Release APK: $out"
}
function Install { & "$PSScriptRoot\gradlew.bat" installDebug;  if ($LASTEXITCODE -ne 0) { throw "install failed" } }

# MANAGE_EXTERNAL_STORAGE is an AppOps permission, not a runtime one, so `pm grant` can't set it.
# Running-emulator check: DUMP and PACKAGE_USAGE_STATS are "development" permissions only `pm grant` can give.
function Grant {
    Adb shell appops set $Pkg MANAGE_EXTERNAL_STORAGE allow
    Adb shell pm grant $Pkg android.permission.DUMP
    Adb shell pm grant $Pkg android.permission.PACKAGE_USAGE_STATS
}

# Fire the intent a `saveslots_*` command in ES-DE sends: SS_PROFILE + ROM_PATH, plus the ROM as a
# SAF content URI like %ROMSAF%. Without real ES-DE the emulator itself may fail to open the ROM,
# but SaveSlots' slot handling runs exactly as in production.
# -S force-stops the app first: MainActivity only reads extras in onCreate.
function Launch {
    $rel = [uri]::EscapeDataString("primary:" + $Rom.Substring("/storage/emulated/0/".Length))
    $dir = [uri]::EscapeDataString("primary:" + $Rom.Substring("/storage/emulated/0/".Length, $Rom.LastIndexOf('/') - "/storage/emulated/0/".Length))
    Adb shell am start -S -n $Activity -f 0x14008000 `
        -d "'content://com.android.externalstorage.documents/tree/$dir/document/$rel'" `
        --es SS_PROFILE $Profile `
        --es ROM_PATH "'$Rom'"
}

# Fake DS game with DraStic saves (for the nds/drastic profile), so slot swapping can be tested
# without touching real saves. Remove with `unfixture`.
function Fixture {
    $name = [IO.Path]::GetFileNameWithoutExtension($Rom)
    Adb shell "echo fake-rom > '$Rom'; echo DSV-v1 > '/storage/emulated/0/DraStic/backup/$name.dsv'; echo SAV-v1 > '/storage/emulated/0/DraStic/backup/$name.sav'"
    Write-Host "Created $Rom and DraStic/backup/$name.dsv/.sav"
}

function Unfixture {
    $name = [IO.Path]::GetFileNameWithoutExtension($Rom)
    Adb shell "rm -f '$Rom' '/storage/emulated/0/DraStic/backup/$name.dsv' '/storage/emulated/0/DraStic/backup/$name.sav'"
}

# Show the slot folder (default location; setup can change it):
# saves/{system}/{rom}/game.json, saves/{system}/{rom}/{slotId}/slot.json + save/{entry}/...
function Inspect {
    & $Adb shell find /storage/emulated/0/SaveSlots/saves -type f
}

function Logs {
    $appPid = (& $Adb shell pidof -s $Pkg) 2>$null
    if ($appPid) {
        Adb logcat -v color --pid=$appPid
    } else {
        Write-Host "App not running; showing crashes (AndroidRuntime) and ActivityManager only."
        Adb logcat -v color AndroidRuntime:E ActivityManager:I "*:S"
    }
}

switch ($Command) {
    "pair"    { Adb pair $Arg1 $Arg2 }
    "connect" { Adb connect $Arg1; Adb devices -l }
    "devices" { Adb devices -l }
    "build"   { Build }
    "release" { Release }
    "install" { Install; Grant }
    "grant"   { Grant }
    "fixture" { Fixture }
    "unfixture" { Unfixture }
    "launch"  { Launch }
    "run"     { Install; Grant; Launch }
    "logs"    { Logs }
    "inspect" { Inspect }
    "reset"   { Adb shell pm clear $Pkg; Grant }   # wipe DB + DataStore; slots stay in SaveSlots/saves
    "stop"    { Adb shell am force-stop $Pkg }
    "screenshot" {
        $out = if ($Arg1) { $Arg1 } else { "screen.png" }
        # Capture to the device then pull: piping binary through PowerShell 5.1 corrupts it.
        Adb shell screencap -p /sdcard/saveslots_screen.png
        Adb pull /sdcard/saveslots_screen.png $out
        Write-Host "Saved $out"
    }
    default {
        Write-Host @"
Usage: .\dev.ps1 <command> [args] [-Rom <path>] [-Profile <system/slug>]

  pair <ip:port> <code>   One-time wireless pairing
  connect <ip:port>       Connect to paired device (port changes on reconnect)
  devices                 List connected devices
  build                   Compile debug APK only
  release                 Build the signed release APK and copy it to the Desktop
  install                 Build + install + grant storage permission
  run                     install + launch (the main edit->test loop)
  launch                  Simulate ES-DE launching a game through a saveslots_* profile
  fixture / unfixture     Create / remove a fake DS game with DraStic saves
  inspect                 List SaveSlots' stored slot files
  logs                    Stream app logcat (or crashes if not running)
  reset                   Clear app data (DB, prefs); slots in SaveSlots/saves are kept
  stop                    Force-stop the app
  screenshot [file.png]   Save a screenshot of the device screen

Defaults: -Rom $Rom -Profile $Profile
"@
    }
}
