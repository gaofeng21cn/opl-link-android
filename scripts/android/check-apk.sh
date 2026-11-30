#!/usr/bin/env bash
set -euo pipefail
apk=$1
python3 scripts/android/check-apk.py "$apk" | python3 -c 'import json,sys;d=json.load(sys.stdin);print("package="+d["package"]);print("version="+d["version"]);print("abi=arm64-v8a");print("sha256="+d["sha256"]);print("certificate_sha256="+d["certificate_sha256"]);print("native_libraries="+",".join(d["arm64_libraries"]))'
