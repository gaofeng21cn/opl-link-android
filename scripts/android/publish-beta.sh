#!/usr/bin/env bash
set -euo pipefail
[[ $# -eq 3 ]] || { echo "usage: publish-beta.sh TAG APK RELEASE_NOTES.md" >&2; exit 2; }
tag=$1
apk=$2
notes=$3
: "${OPL_ANDROID_RELEASE_CERT_SHA256:?Set the existing maintainer release certificate SHA-256 fingerprint}"
[[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$ ]] || { echo "Tag must be a versioned release tag" >&2; exit 2; }
[[ -f "$apk" && -f "$notes" ]] || { echo "APK and release notes must exist" >&2; exit 2; }
[[ $(basename "$apk") == app-base-release.apk ]] || { echo "Only app-base-release.apk can be published to the Phase 1 beta channel" >&2; exit 1; }
check_output=$(python3 ./scripts/android/check-apk.py --release-certificate "$OPL_ANDROID_RELEASE_CERT_SHA256" "$apk")
printf '%s\n' "$check_output"
remote_main=$(git ls-remote origin refs/heads/main | cut -f1)
local_tag_commit=$(git rev-list -n 1 "$tag")
remote_tag_commit=$(git ls-remote origin "refs/tags/$tag^{}" "refs/tags/$tag" | cut -f1 | head -1)
[[ -n "$remote_main" && -n "$remote_tag_commit" && "$local_tag_commit" == "$remote_main" && "$remote_tag_commit" == "$remote_main" ]] || { echo "Release tag must point at the verified canonical main commit" >&2; exit 1; }
if gh release view "$tag" --json assets --jq '.assets[].name' 2>/dev/null | rg -q '^app-base-release\.apk$'; then
  echo "The target release already contains an APK asset" >&2
  exit 1
fi
gh release create "$tag" "$apk#OPL Link Android base APK" --prerelease --verify-tag --title "$tag" --notes-file "$notes"
uploaded=$(gh release view "$tag" --json assets --jq '.assets[] | select(.name=="app-base-release.apk") | .name')
[[ "$uploaded" == "app-base-release.apk" ]] || { echo "Uploaded APK not found after publication" >&2; exit 1; }
printf 'release=%s\nsha256=%s\ncertificate=%s\nasset=%s\n' "$tag" "$(printf '%s' "$check_output" | python3 -c 'import json,sys;print(json.load(sys.stdin)["sha256"])')" "$(printf '%s' "$check_output" | python3 -c 'import json,sys;print(json.load(sys.stdin)["certificate_sha256"])')" "$uploaded"
