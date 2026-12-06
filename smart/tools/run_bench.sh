#!/usr/bin/env bash
# Usage: tools/run_bench.sh <cases.tsv> <out_dir>
# Installs the debugNoMinify app + androidTest apk on the running emulator/device, runs the decoder benchmark
# (real native decoder + Suggest pipeline, smart layer off vs on) and pulls dump.jsonl / timing.txt.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ADB=${ADB:-${ANDROID_HOME:+$ANDROID_HOME/platform-tools/}adb}
CASES=$1; OUT=$2; mkdir -p "$OUT"
P=helium314.keyboard.debug
APK=$ROOT/app/build/outputs/apk
$ADB install -r -t "$APK"/debugNoMinify/HeliBoard_*-debugNoMinify.apk >/dev/null
$ADB install -r -t "$APK"/androidTest/debugNoMinify/app-debugNoMinify-androidTest.apk >/dev/null
$ADB shell mkdir -p /sdcard/Android/data/$P/files
$ADB push "$CASES" /sdcard/Android/data/$P/files/cases.tsv >/dev/null
$ADB shell rm -f /sdcard/Android/data/$P/files/dump.jsonl
$ADB shell am instrument -w -e class helium314.keyboard.benchmark.DecoderBenchmark \
  $P.test/androidx.test.runner.AndroidJUnitRunner | tail -6
$ADB pull /sdcard/Android/data/$P/files/dump.jsonl "$OUT/dump.jsonl" >/dev/null
$ADB pull /sdcard/Android/data/$P/files/timing.txt "$OUT/timing.txt" >/dev/null
cat "$OUT/timing.txt"
