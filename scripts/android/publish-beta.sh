#!/usr/bin/env bash
set -euo pipefail
[[ $# -ge 2 && $# -le 4 ]] || { echo "usage: publish-beta.sh TAG BASE_APK [LOCAL_HOST_APK] [RELEASE_NOTES.md]" >&2; exit 2; }
tag=$1
base_apk=$2
local_apk=""
notes=""
if [[ $# -eq 4 ]]; then
  local_apk=$3
  notes=$4
elif [[ $# -eq 3 ]]; then
  if [[ "$3" == *.apk ]]; then
    local_apk=$3
  else
    notes=$3
  fi
fi
: "${OPL_ANDROID_RELEASE_CERT_SHA256:?Set the existing maintainer release certificate SHA-256 fingerprint}"
[[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$ ]] || { echo "Tag must be a versioned release tag" >&2; exit 2; }
[[ -f "$base_apk" ]] || { echo "Base APK must exist" >&2; exit 2; }
[[ $(basename "$base_apk") == app-base-release.apk ]] || { echo "First APK must be app-base-release.apk" >&2; exit 1; }
check_base=$(python3 ./scripts/android/check-apk.py --release-certificate "$OPL_ANDROID_RELEASE_CERT_SHA256" "$base_apk")
printf '%s\n' "$check_base"
assets=("$base_apk#OPL Link Android base APK")
sums_tmp=$(mktemp)
generated_notes_tmp=""
trap 'rm -f "$sums_tmp" ${generated_notes_tmp:+"$generated_notes_tmp"}' EXIT
printf '%s  %s\n' "$(printf '%s' "$check_base" | python3 -c 'import json,sys;print(json.load(sys.stdin)["sha256"])')" "app-base-release.apk" >> "$sums_tmp"

if [[ -n "$local_apk" ]]; then
  [[ -f "$local_apk" && $(basename "$local_apk") == app-localHost-release.apk ]] || { echo "Second APK must be app-localHost-release.apk" >&2; exit 1; }
  check_local=$(python3 ./scripts/android/check-apk.py --release-certificate "$OPL_ANDROID_RELEASE_CERT_SHA256" "$local_apk")
  printf '%s\n' "$check_local"
  assets+=("$local_apk#OPL Link Android localHost APK")
  printf '%s  %s\n' "$(printf '%s' "$check_local" | python3 -c 'import json,sys;print(json.load(sys.stdin)["sha256"])')" "app-localHost-release.apk" >> "$sums_tmp"
fi

if [[ -n "$notes" ]]; then
  [[ -f "$notes" ]] || { echo "Release notes file must exist: $notes" >&2; exit 2; }
else
  generated_notes_tmp=$(mktemp)
  gen_args=(--tag "$tag" --base-apk "$base_apk" --output "$generated_notes_tmp")
  if [[ -n "$local_apk" ]]; then
    gen_args+=(--local-apk "$local_apk")
  fi
  node ./scripts/android/generate-release-notes.mjs "${gen_args[@]}"
  notes="$generated_notes_tmp"
fi

sums_file="$(dirname "$base_apk")/SHA256SUMS.txt"
cp "$sums_tmp" "$sums_file"
assets+=("$sums_file#APK SHA-256 checksums")

remote_main=$(git ls-remote origin refs/heads/main | cut -f1)
local_tag_commit=$(git rev-list -n 1 "$tag")
remote_tag_commit=$(git ls-remote origin "refs/tags/$tag^{}" "refs/tags/$tag" | cut -f1 | head -1)
[[ -n "$remote_main" && -n "$remote_tag_commit" && "$local_tag_commit" == "$remote_main" && "$remote_tag_commit" == "$remote_main" ]] || { echo "Release tag must point at the verified canonical main commit" >&2; exit 1; }
if gh release view "$tag" --json assets --jq '.assets[].name' 2>/dev/null | rg -q '^app-base-release\.apk$'; then
  echo "The target release already contains an APK asset" >&2
  exit 1
fi
gh release create "$tag" "${assets[@]}" --prerelease --verify-tag --title "OPL Link Android $tag" --notes-file "$notes"
uploaded=$(gh release view "$tag" --json assets --jq '[.assets[].name] | join(",")')
printf 'release=%s\nassets=%s\n' "$tag" "$uploaded"
