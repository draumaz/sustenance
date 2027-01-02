#!/usr/bin/env bash
# Exercise the real package manager and both sides of the caffeine handoff.
set -euo pipefail

if (( $# < 1 || $# > 2 )); then
    echo "Usage: $0 EMULATOR_SERIAL [TABLETKA_DEBUG_APK]" >&2
    exit 2
fi
device() { adb -s "$serial" "$@"; }
serial=$1
if [[ $serial != emulator-* || $(device shell getprop ro.kernel.qemu | tr -d '\r') != 1 ]]; then
    echo "Use a test emulator. This check adds two sample doses to Tabletka Debug." >&2
    exit 2
fi

root=$(cd "$(dirname "$0")/.." && pwd)
tabletka=${2:-"$root/../tabletka/app/build/outputs/apk/debug/app-debug.apk"}
sustenance="$root/app/build/outputs/apk/debug/app-debug.apk"
probe="$root/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
for apk in "$tabletka" "$sustenance" "$probe"; do
    [[ -f $apk ]] || { echo "Missing APK $apk" >&2; exit 2; }
done

check_pair() {
    local output
    output=$(device shell am instrument -w -e testDose yes \
        xyz.draumaz.sustenance.debug.test/xyz.draumaz.sustenance.CaffeineUpdateCheck)
    echo "$output"
    grep -q 'result=caffeine-update-ok' <<<"$output"

    # The adb shell must be rejected before Tabletka reads or validates a payload.
    output=$(device shell content call --uri content://xyz.draumaz.tabletka.debug.caffeine \
        --method logCaffeineV1 2>&1 || true)
    grep -q 'SecurityException' <<<"$output" || { echo "Unexpected caller result: $output" >&2; exit 1; }
}

device install-multi-package -r "$tabletka" "$sustenance"
device install -r "$probe"
check_pair
device install-multi-package -r "$sustenance" "$tabletka"
check_pair
