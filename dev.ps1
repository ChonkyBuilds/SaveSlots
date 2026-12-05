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

# The test device, for when adb sees several (or one device twice, over two wireless transports):
# the first line of testDevices.local.txt that isn't blank or a # comment, e.g. 192.168.1.50:5555.
# That file is git-ignored: device addresses are personal and stay out of the repo. adb and
# Gradle's installDebug both read ANDROID_SERIAL; one already set in the shell wins.
$DeviceFile = Join-Path $PSScriptRoot "testDevices.local.txt"
if (-not $env:ANDROID_SERIAL -and (Test-Path $DeviceFile)) {
    $serial = Get-Content $DeviceFile | ForEach-Object { $_.Trim() } |
        Where-Object { $_ -and -not $_.StartsWith("#") } | Select-Object -First 1
    if ($serial) { $env:ANDROID_SERIAL = $serial }
}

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

# Regenerate app/src/main/assets/platforms/platforms.json from the ES-DE installed on the device:
# its bundled es_systems.xml + es_find_rules.xml (system names, extensions, emulator packages,
# and each RetroArch command's core).
# SaveSlots ships this snapshot so nothing outside launcher/esde needs ES-DE installed.
# ES-DE is MIT-licensed; its notice is in ES-DE-LICENSE.txt next to the snapshot.
function Platforms {
    $apkPath = ((& $Adb shell pm path org.es_de.frontend) | Select-Object -First 1) -replace '^package:', ''
    if (-not $apkPath) { throw "ES-DE (org.es_de.frontend) is not installed on the device" }
    $version = ((& $Adb shell dumpsys package org.es_de.frontend) | Select-String 'versionName=(\S+)' | Select-Object -First 1).Matches[0].Groups[1].Value
    $apk = Join-Path $env:TEMP "esde-platforms.apk"
    Adb pull $apkPath.Trim() $apk | Out-Null
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($apk)
    function Read-Entry($name) {
        $r = New-Object IO.StreamReader($zip.GetEntry("assets/systems/android/$name").Open())
        try { [xml]$r.ReadToEnd() } finally { $r.Close() }
    }
    try { $systems = Read-Entry "es_systems.xml"; $rules = Read-Entry "es_find_rules.xml" } finally { $zip.Dispose(); Remove-Item $apk }

    function Q([string]$s) { '"' + ($s.Replace('\', '\\').Replace('"', '\"')) + '"' }
    function Arr($items) { '[' + (($items | ForEach-Object { Q $_ }) -join ', ') + ']' }
    $lines = @()
    foreach ($sys in $systems.systemList.system) {
        $ext = @($sys.extension.Split(' ') | Where-Object { $_ } | ForEach-Object { $_.TrimStart('.').ToLower() } | Where-Object { $_ } | Select-Object -Unique)
        $emus = @($sys.command | ForEach-Object {
            $text = if ($_ -is [string]) { $_ } else { $_.'#text' }
            if ($text -match '%EMULATOR_([A-Za-z0-9_-]+)%') {
                $entry = '{"label": ' + (Q $_.label) + ', "emulator": ' + (Q $Matches[1])
                # A libretro core (RetroArch): its file id, which launches carry too.
                if ($text -match '/cores/(\S+?)_libretro_android\.so') { $entry += ', "core": ' + (Q $Matches[1]) }
                $entry + '}'
            }
        })
        $lines += '    {"name": ' + (Q $sys.name) + ', "fullName": ' + (Q $sys.fullname) + ', "extensions": ' + (Arr $ext) +
            ', "commands": [' + ($emus -join ', ') + ']}'
    }
    $emulators = @()
    foreach ($emu in $rules.ruleList.emulator) {
        $entries = @($emu.rule | Where-Object { $_.type -eq 'androidpackage' } | ForEach-Object { $_.entry })
        if ($entries.Count) { $emulators += '    ' + (Q $emu.name) + ': ' + (Arr $entries) }
    }
    $json = @"
{
  "credit": "Extracted from ES-DE $version (https://es-de.org): its bundled es_systems.xml and es_find_rules.xml. ES-DE is released under the MIT License, Copyright (c) 2024-2026 Northwestern Software AB, (c) 2020-2024 Leon Styhre, (c) 2014 Alec Lofquist; see ES-DE-LICENSE.txt. Regenerate with: dev.ps1 platforms",
  "esdeVersion": "$version",
  "systems": [
$($lines -join ",`n")
  ],
  "emulators": {
$($emulators -join ",`n")
  }
}
"@
    $out = Join-Path $PSScriptRoot "app/src/main/assets/platforms/platforms.json"
    New-Item -ItemType Directory -Force (Split-Path $out) | Out-Null
    [IO.File]::WriteAllText($out, $json + "`n", (New-Object Text.UTF8Encoding $false))
    Write-Host "Wrote $out ($($lines.Count) systems, $($emulators.Count) emulators, ES-DE $version)"
}

# Daijisho's platform files (its GitHub repository, MIT) as one bundled asset: the Daijisho
# integration builds SaveSlots' platforms and players from them (launcher/daijishou).
function Daijishou {
    $repo = "TapiocaFox/Daijishou"
    $sha = (Invoke-RestMethod "https://api.github.com/repos/$repo/commits/main").sha
    # Parenthesized: PowerShell 5.1 passes a REST array down the pipeline as one object.
    $files = (Invoke-RestMethod "https://api.github.com/repos/$repo/contents/platforms?ref=$sha") |
        Where-Object { $_.name -like "*.json" -and $_.name -ne "index.json" } | Sort-Object name
    $raw = foreach ($f in $files) {
        $text = (Invoke-WebRequest -UseBasicParsing "https://raw.githubusercontent.com/$repo/$sha/platforms/$($f.name)").Content
        $null = $text | ConvertFrom-Json   # each must be valid JSON
        $text.Trim()
    }
    $credit = "Platform files of Daijisho (https://github.com/$repo, platforms/ at commit $sha). Daijisho is released under the MIT License, Copyright (c) 2022 TapiocaFox (Yves Chen); see DAIJISHOU-LICENSE.txt. Regenerate with: dev.ps1 daijishou"
    $json = "{`n  `"credit`": `"$credit`",`n  `"commit`": `"$sha`",`n  `"platforms`": [`n" + ($raw -join ",`n") + "`n  ]`n}`n"
    $dir = Join-Path $PSScriptRoot "app/src/main/assets/daijishou"
    New-Item -ItemType Directory -Force $dir | Out-Null
    $out = Join-Path $dir "platforms.json"
    [IO.File]::WriteAllText($out, $json, (New-Object Text.UTF8Encoding $false))
    $license = (Invoke-WebRequest -UseBasicParsing "https://raw.githubusercontent.com/$repo/$sha/LICENSE.MD").Content
    [IO.File]::WriteAllText((Join-Path $dir "DAIJISHOU-LICENSE.txt"), $license, (New-Object Text.UTF8Encoding $false))
    Write-Host "Wrote $out ($($raw.Count) platforms, commit $sha)"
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
    "connect" {
        $target = if ($Arg1) { $Arg1 } else { $env:ANDROID_SERIAL }
        if (-not $target) { throw "connect needs <ip:port>, or a device in testDevices.local.txt" }
        Adb connect $target; Adb devices -l
    }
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
    "platforms" { Platforms }
    "daijishou" { Daijishou }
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
  connect [ip:port]       Connect to paired device (port changes on reconnect; default: testDevices.local.txt)
  devices                 List connected devices
  build                   Compile debug APK only
  release                 Build the signed release APK and copy it to the Desktop
  install                 Build + install + grant storage permission
  run                     install + launch (the main edit->test loop)
  launch                  Simulate ES-DE launching a game through a saveslots_* profile
  fixture / unfixture     Create / remove a fake DS game with DraStic saves
  inspect                 List SaveSlots' stored slot files
  platforms               Regenerate the platform snapshot from the device's ES-DE
  daijishou               Regenerate the Daijisho platform snapshot from its GitHub repository
  logs                    Stream app logcat (or crashes if not running)
  reset                   Clear app data (DB, prefs); slots in SaveSlots/saves are kept
  stop                    Force-stop the app
  screenshot [file.png]   Save a screenshot of the device screen

Defaults: -Rom $Rom -Profile $Profile
"@
    }
}
