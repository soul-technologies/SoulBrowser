#!/usr/bin/env bash
# Runs on the emulator: installs the release APK and captures what he would see.
set -uo pipefail
mkdir -p shots
adb wait-for-device
echo "booted, settling"
sleep 8
adb install -r -t release/app-release.apk || adb install -r release/app-release.apk
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true

adb shell am start -n com.soultechnologies.soulbrowser/.ui.MainActivity
sleep 10
adb exec-out screencap -p > shots/01-home.png

adb shell am start -n com.soultechnologies.soulbrowser/.ui.DiagnosticsActivity
sleep 12
adb exec-out screencap -p > shots/02-selfcheck.png

adb shell am force-stop com.soultechnologies.soulbrowser
adb shell am start -a android.intent.action.VIEW -d "https://example.com" -n com.soultechnologies.soulbrowser/.ui.MainActivity
sleep 14
adb exec-out screencap -p > shots/03-example.png

adb shell am start -n com.soultechnologies.soulbrowser/.ui.SettingsActivity
sleep 5
adb exec-out screencap -p > shots/04-settings.png

adb logcat -d > shots/logcat.txt || true
ls -l shots
