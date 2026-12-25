#!/usr/bin/env bash
# Runs on the emulator: installs the release APK and captures what he would see.
set -uo pipefail
OUT="${1:-shots}"
mkdir -p "$OUT"
PKG=com.soultechnologies.soulbrowser
adb wait-for-device
echo "booted, settling"
sleep 8
adb install -r -t release/app-release.apk
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true

adb shell am start -n $PKG/.ui.MainActivity
sleep 10
adb exec-out screencap -p > "$OUT"/01-home.png

# The self-check screen is internal, so it is reached the way the app reaches it: a link.
adb shell am start -a android.intent.action.VIEW -d "soulbrowser://diagnostics" -n $PKG/.ui.MainActivity
sleep 14
adb exec-out screencap -p > "$OUT"/02-selfcheck.png

adb shell am force-stop $PKG
adb shell am start -a android.intent.action.VIEW -d "https://example.com" -n $PKG/.ui.MainActivity
sleep 14
adb exec-out screencap -p > "$OUT"/03-example.png

adb shell am start -a android.intent.action.VIEW -d "https://ar.wikipedia.org/wiki/%D9%85%D8%B5%D8%B1" -n $PKG/.ui.MainActivity
sleep 16
adb exec-out screencap -p > "$OUT"/04-arabic-site.png

adb shell am start -a android.intent.action.VIEW -d "soulbrowser://settings" -n $PKG/.ui.MainActivity
sleep 6
adb exec-out screencap -p > "$OUT"/05-settings.png

adb logcat -d > "$OUT"/logcat.txt || true
md5sum "$OUT"/*.png
