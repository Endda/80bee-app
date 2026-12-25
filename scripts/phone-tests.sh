#!/usr/bin/env bash
# Runs the on-device tests on one real phone, with its screen unlocked. The phone is somebody's own, so ask first.
# Usage: scripts/phone-tests.sh <serial> [Class or Class#test, ...]   (default: every test but the ones under "careful")
# Name ScreenAccessibilityTest whole: its tests run in variants, so Class#test silently matches none of them.
# 80bee is installed as com.eightybee.app.debug, beside the owner's copy, and removed at the end.
# The tests change settings and undo them. Save the settings first and compare them after:
#   node scripts/bench-phone.js --phone <serial> --only none             (in 80bee-web; prints the file)
#   node scripts/bench-phone.js --phone <serial> --compare <file>
set -u
cd "$(dirname "$0")/.."
serial=${1:?Name the phone: the serial, as "adb devices" shows it.}
shift
app=com.eightybee.app.debug
tests=com.eightbee.app
# These reach past 80bee's own test apps: one turns off the Play Store, one clears every app's cache.
# They only run when named, so ask the owner about each.
careful="AppToolsDeviceTest#aDisabledPlayStoreIsTurnedBackOn AppToolsDeviceTest#cachedFilesAreGone"
skipped=
for test in $careful; do
  case " $* " in *" $test "*) ;; *) skipped+=${skipped:+,}$tests.$test ;; esac
done

if adb -s "$serial" shell pm list packages --user 0 | tr -d '\r' | grep -qx "package:$app"; then
  echo "$app is already on this phone. Remove it first." >&2; exit 2
fi
out=app/build/device-tests/phone.txt
mkdir -p "$(dirname "$out")"
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest -PsideBySide --quiet || exit 1

trap 'for name in $app.test $app; do adb -s "$serial" uninstall "$name" > /dev/null; done' EXIT
adb -s "$serial" install --user 0 app/build/outputs/apk/debug/app-debug.apk > "$out" 2>&1 &&
  adb -s "$serial" install --user 0 -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >> "$out" 2>&1 || { cat "$out"; exit 1; }
only=()
[ -z "$skipped" ] || only=(-e notClass "$skipped")
[ $# -eq 0 ] || only+=(-e class "$(printf "$tests.%s," "$@" | sed 's/,$//')")
adb -s "$serial" shell am instrument -w "${only[@]}" \
  "$app.test/androidx.test.runner.AndroidJUnitRunner" >> "$out" 2>&1
# `am instrument` exits 0 even when tests fail, so go by its summary.
grep -a '^OK (' "$out" || { echo "FAIL (full output: $out)"; grep -aE -A1 '^(Error|Failure) in |^Tests run' "$out" | cut -c1-300 | head -60; exit 1; }
