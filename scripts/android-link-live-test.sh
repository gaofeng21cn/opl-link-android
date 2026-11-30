#!/usr/bin/env bash
set -euo pipefail

repo_dir="$(cd "$(dirname "$0")/.." && pwd)"
opl_link_dir="${OPL_LINK_DIRECTORY:-$(cd "$repo_dir/../opl-link" && pwd)}"
android_home="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
java_home="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home}"
state_dir="$(mktemp -d "${TMPDIR:-/tmp}/opl-link-android-live.XXXXXX")"
relay_pid=""
relay_port=""
device_fixture_path=""
result=0
device_serial="${ANDROID_SERIAL:-}"

cleanup() {
  result="$?"
  trap - EXIT INT TERM
  if [[ -n "$relay_pid" ]]; then
    kill "$relay_pid" 2>/dev/null || true
    wait "$relay_pid" 2>/dev/null || true
  fi
  if [[ -n "$relay_port" ]] && command -v adb >/dev/null; then
    adb reverse --remove "tcp:$relay_port" >/dev/null 2>&1 || true
  fi
  if [[ -n "$device_fixture_path" ]] && command -v adb >/dev/null; then
    adb shell rm -f "$device_fixture_path" >/dev/null 2>&1 || true
  fi
  if [[ "$result" -eq 0 ]]; then
    rm -rf "$state_dir"
  else
    printf '隔离测试失败，临时日志保留在 %s\n' "$state_dir" >&2
    [[ -f "$state_dir/fixture.log" ]] && cat "$state_dir/fixture.log" >&2
  fi
  exit "$result"
}
trap cleanup EXIT INT TERM

export ANDROID_HOME="$android_home"
export JAVA_HOME="$java_home"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

if [[ -z "$device_serial" ]]; then
  while IFS= read -r candidate; do
    [[ "$candidate" == emulator-* ]] || continue
    candidate_name="$(adb -s "$candidate" emu avd name 2>/dev/null | tr -d '\r' | head -n 1 || true)"
    if [[ "$candidate_name" == "xiaomi-flagship-phone-api35" ]]; then
      device_serial="$candidate"
      break
    fi
  done < <(adb devices | awk 'NR > 1 { print $1 }')
fi
if [[ -z "$device_serial" ]]; then
  printf 'Start xiaomi-flagship-phone-api35 or set ANDROID_SERIAL to its device ID.\n' >&2
  exit 1
fi
export ANDROID_SERIAL="$device_serial"

if [[ ! -x "$repo_dir/gradlew" ]]; then
  printf 'Android Gradle wrapper not found.\n' >&2
  exit 1
fi
if [[ ! -d "$opl_link_dir/host/node_modules" || ! -d "$opl_link_dir/service/node_modules" ]]; then
  printf 'The sibling opl-link host and service Node dependencies are required.\n' >&2
  exit 1
fi
adb -s "$ANDROID_SERIAL" wait-for-device

node "$repo_dir/fixtures/live/host-relay.mjs" "$state_dir" "$opl_link_dir" >"$state_dir/fixture.log" 2>&1 &
relay_pid="$!"
for _ in $(seq 1 300); do
  if [[ -f "$state_dir/android-fixture.json" ]]; then break; fi
  if ! kill -0 "$relay_pid" 2>/dev/null; then
    cat "$state_dir/fixture.log" >&2
    exit 1
  fi
  sleep 0.1
done
if [[ ! -f "$state_dir/android-fixture.json" ]]; then
  cat "$state_dir/fixture.log" >&2
  exit 1
fi

relay_port="$(node -e 'const fs=require("node:fs");process.stdout.write(String(JSON.parse(fs.readFileSync(process.argv[1],"utf8")).relayPort))' "$state_dir/android-fixture.json")"
adb -s "$ANDROID_SERIAL" reverse "tcp:$relay_port" "tcp:$relay_port"
device_fixture_path="/data/local/tmp/opl-link-android-live-$$.json"
adb -s "$ANDROID_SERIAL" push "$state_dir/android-fixture.json" "$device_fixture_path" >/dev/null
adb -s "$ANDROID_SERIAL" shell chmod 600 "$device_fixture_path"

cd "$repo_dir"
./gradlew :core:link-transport:connectedDebugAndroidTest \
  "-Pandroid.injected.device.serial=$ANDROID_SERIAL" \
  "-Pandroid.testInstrumentationRunnerArguments.fixture_path=$device_fixture_path"
