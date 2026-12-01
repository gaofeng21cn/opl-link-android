#!/usr/bin/env bash
set -euo pipefail

# Prepare the pinned Termux PRoot launcher for the localHost flavor. This is a
# build-time import script. It never runs from the Android app and it does not
# create a generic runtime downloader.
destination=${1:-app/src/localHost/jniLibs/arm64-v8a}
termux=${TERMUX_REPOSITORY:-https://packages.termux.dev/apt/termux-main}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$destination"
destination=$(cd "$destination" && pwd)
cd "$work"

fetch() {
    local archive=$1
    local digest=$2
    local remote_path=$3
    curl --fail --silent --show-error --location --retry 5 --retry-all-errors --retry-delay 1 \
        --max-time 120 "$termux/$remote_path" --output "$archive.deb"
    echo "$digest  $archive.deb" | shasum -a 256 -c - >/dev/null
    mkdir "$archive"
    (cd "$archive" && bsdtar xf "../$archive.deb" && bsdtar xf data.tar.xz)
}

fetch proot 10a394b585c2fc2b2c8502544f4e5f1be581dc8bfff79e8ba62f16207423e030 \
    pool/main/p/proot/proot_5.1.107.102_aarch64.deb
fetch talloc 556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7 \
    pool/main/libt/libtalloc/libtalloc_2.5.0_aarch64.deb
fetch shmem 0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6 \
    pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb
prefix=data/data/com.termux/files/usr
cp "proot/$prefix/bin/proot" "$destination/libproot.so"
# Android's native-library packaging accepts *.so names. Rewrite the single
# PRoot NEEDED entry from libtalloc.so.2 to the packaged libtalloc.so while
# preserving the ELF string-table size and all code bytes.
python3 - "$destination/libproot.so" <<'PY'
from pathlib import Path
import sys
path = Path(sys.argv[1])
data = path.read_bytes()
old = b"libtalloc.so.2\0"
new = b"libtalloc.so\0\0\0"
if data.count(old) != 1:
    raise SystemExit("unexpected PRoot libtalloc dependency")
path.write_bytes(data.replace(old, new))
PY
cp "proot/$prefix/libexec/proot/loader" "$destination/libloader.so"
cp "talloc/$prefix/lib/libtalloc.so.2.5.0" "$destination/libtalloc.so"
cp "shmem/$prefix/lib/libandroid-shmem.so" "$destination/libandroid-shmem.so"
echo "Prepared pinned PRoot libraries under $destination"
