#!/usr/bin/env bash
set -euo pipefail
serial=$1
apk=$2
adb=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/platform-tools/adb
[[ -x "$adb" ]] || { echo "Android platform-tools required" >&2; exit 2; }
"$adb" -s "$serial" wait-for-device
until [[ "$("$adb" -s "$serial" shell getprop sys.boot_completed | tr -d '\r')" == "1" ]]; do sleep 2; done
"$adb" -s "$serial" install -r "$apk" >/dev/null
package=$(python3 ./scripts/android/check-apk.py "$apk" | python3 -c 'import json,sys; print(json.load(sys.stdin)["package"])')
"$adb" -s "$serial" shell pm clear "$package" >/dev/null
"$adb" -s "$serial" shell monkey -p "$package" 1 >/dev/null
sleep 2
state=$("$adb" -s "$serial" shell dumpsys activity activities | rg -m1 "mResumedActivity|topResumedActivity" || true)
[[ "$state" == *"$package"* ]] || { echo "Activity did not reach foreground: $state" >&2; exit 1; }
printf 'serial=%s\n%s\n' "$serial" "$state"
