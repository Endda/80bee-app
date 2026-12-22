#!/usr/bin/env bash
# Runs the on-device tests on several emulators at once, with the unit tests and lint alongside (about two minutes).
# Usage: scripts/device-tests.sh [emulator serials]   (default: emulator-5554 emulator-5556)
# Emulators only: it replaces the installed 80bee and changes the font size while it runs.
set -u
cd "$(dirname "$0")/.."
[ $# -gt 0 ] || set -- emulator-5554 emulator-5556
for serial in "$@"; do
  case $serial in emulator-*) ;; *) echo "Not an emulator: $serial" >&2; exit 2 ;; esac
done

out=app/build/device-tests
mkdir -p "$out"
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --quiet || exit 1

run_on() {
  adb -s "$1" install -r app/build/outputs/apk/debug/app-debug.apk > "$out/$1.txt" 2>&1 &&
    adb -s "$1" install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >> "$out/$1.txt" 2>&1 &&
    adb -s "$1" shell am instrument -w \
      com.eightybee.app.test/androidx.test.runner.AndroidJUnitRunner >> "$out/$1.txt" 2>&1
  # `am instrument` exits 0 even when tests fail, so go by its summary.
  grep -q '^OK (' "$out/$1.txt"
}

pids=()
names=()
./gradlew testDebugUnitTest lintDebug --quiet > "$out/unit-and-lint.txt" 2>&1 &
pids+=($!); names+=(unit-and-lint)
for serial in "$@"; do
  run_on "$serial" &
  pids+=($!); names+=("$serial")
done

failed=0
for i in "${!pids[@]}"; do
  if wait "${pids[$i]}"; then
    echo "PASS ${names[$i]} $(grep -a '^OK (' "$out/${names[$i]}.txt")"
  else
    failed=1
    echo "FAIL ${names[$i]} (full output: $out/${names[$i]}.txt)"
    grep -aE '^[0-9]+\) |^Tests run|Error: |Exception: |^View with|^text cut|^target under|^no name|^word split|^e: |FAILED|INSTALL_' \
      "$out/${names[$i]}.txt" | cut -c1-300 | head -40
  fi
done
exit $failed
