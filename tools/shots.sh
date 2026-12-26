#!/usr/bin/env bash
# Runs on the emulator: installs the release APK and captures what he would see.
# The anti-adblock check is not a picture: it is read out of the log and fails the job.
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
adb logcat -c || true
adb shell am start -a android.intent.action.VIEW -d "soulbrowser://diagnostics" -n $PKG/.ui.MainActivity
sleep 90
adb exec-out screencap -p > "$OUT"/02-selfcheck.png
adb logcat -d > "$OUT"/logcat.txt || true
grep -E "(DETECTOR|LIVE|YOUTUBE|YTREQ|DESUGAR) " "$OUT"/logcat.txt | tail -20 || true

failed=0
if grep -q 'DETECTOR bait=false' "$OUT"/logcat.txt; then
  echo "FAIL: the page's bait element lost its box, so the site sees a blocker"; failed=1
fi
if grep -q 'DETECTOR dns=false' "$OUT"/logcat.txt; then
  echo "FAIL: the image the site loads from the ad host did not load"; failed=1
fi
if grep -q 'DETECTOR brave=false' "$OUT"/logcat.txt; then
  echo "FAIL: the Brave check said a blocker is running"; failed=1
fi
if grep -q 'LIVE popup=popup' "$OUT"/logcat.txt; then
  echo "FAIL: the real site showed its anti-adblock notice"; failed=1
fi
echo "=== app errors and kills from this run ==="
grep -iE 'AndroidRuntime|FATAL EXCEPTION|lowmemorykiller|am_kill|Force finishing|Killing|Process.*soulbrowser.*died|chromium|Render process' "$OUT"/logcat.txt | tail -50 || true
echo "=== the stack around any webview exception ==="
grep -A60 'shouldInterceptRequestFromNative' "$OUT"/logcat.txt | head -80 || true

echo "=== what the app itself logged ==="
grep -E 'SoulBrowser|chromium' "$OUT"/logcat.txt | tail -40 || true

# A check that never reports is worse than no check: the live-site probe must say something.
if ! grep -qE 'LIVE popup=(clean|unknown|popup)' "$OUT"/logcat.txt; then
  echo "FAIL: the live-site probe never reported a verdict"
  failed=1
fi
# The extractor must actually answer: a mode that was never tried is not a mode that works.
if ! grep -qE 'YOUTUBE results=[1-9]' "$OUT"/logcat.txt; then
  echo "FAIL: the YouTube search returned nothing, or the check never reported"
  failed=1
fi
if grep -q 'YOUTUBE playable=false' "$OUT"/logcat.txt; then
  echo "FAIL: YouTube gave no playable stream for the first result"
  failed=1
fi
# A network YouTube refuses to serve anonymously is reported as blocked, not as a break, and is
# printed so nobody mistakes it for a pass.
if ! grep -qE 'YOUTUBE playable=(true|blocked)' "$OUT"/logcat.txt; then
  echo "FAIL: the playable check never reported a verdict"
  failed=1
fi
if ! grep -q 'PLAYER service=true' "$OUT"/logcat.txt; then
  echo "FAIL: the player's foreground service did not start on this Android version"
  failed=1
fi
if ! grep -q 'DETECTOR bait=true dns=true brave=true' "$OUT"/logcat.txt; then
  echo "FAIL: the detector check did not pass on this Android version"
  failed=1
fi

adb shell am force-stop $PKG
adb shell am start -a android.intent.action.VIEW -d "https://example.com" -n $PKG/.ui.MainActivity
sleep 14
adb exec-out screencap -p > "$OUT"/03-example.png

adb shell am start -a android.intent.action.VIEW -d "https://ar.wikipedia.org/wiki/%D9%85%D8%B5%D8%B1" -n $PKG/.ui.MainActivity
sleep 16
adb exec-out screencap -p > "$OUT"/04-arabic-site.png

adb shell am start -a android.intent.action.VIEW -d "https://w5.yallakora.cloud/" -n $PKG/.ui.MainActivity
sleep 22
adb exec-out screencap -p > "$OUT"/05-yallakora.png

adb shell am start -a android.intent.action.VIEW -d "soulbrowser://settings" -n $PKG/.ui.MainActivity
sleep 6
adb exec-out screencap -p > "$OUT"/06-settings.png

md5sum "$OUT"/*.png
exit $failed
