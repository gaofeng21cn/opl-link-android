#!/usr/bin/env bash
# Temporary APK for Android-native Node.js. Executables and dependencies ship in its signed library directory.
set -euo pipefail
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
: "${JAVA_HOME:?Set JAVA_HOME to JDK 21}"
serial=${1:?Pass the API 35 arm64 emulator serial}
case "$serial" in emulator-*) ;; *) echo 'Use an emulator serial' >&2; exit 2;; esac
adb=("$ANDROID_HOME/platform-tools/adb" -s "$serial")
test "$("${adb[@]}" shell getprop ro.build.version.sdk | tr -d '\r')" = 35
test "$("${adb[@]}" shell getprop ro.product.cpu.abi | tr -d '\r')" = arm64-v8a
test "$("${adb[@]}" shell getenforce | tr -d '\r')" = Enforcing
src=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
mkdir -p libs/lib/arm64-v8a classes dex assets/etc/ssl assets/node
termux=${TERMUX_REPOSITORY:-https://packages.termux.dev/apt/termux-main}
fetch() {
    local archive=$1 digest=$2 path=$3
    local resume=()
    [[ ! -f "$archive.deb.part" ]] || resume=(-C -)
    curl --fail --silent --show-error --location --retry 5 --retry-all-errors --retry-delay 1 --max-time 120 "${resume[@]}" "$termux/$path" --output "$archive.deb.part"
    mv "$archive.deb.part" "$archive.deb"
    echo "$digest  $archive.deb" | shasum -a 256 -c - >/dev/null
    mkdir "$archive"
    (cd "$archive" && bsdtar xf "../$archive.deb" && bsdtar xf data.tar.xz)
}
fetch proot 10a394b585c2fc2b2c8502544f4e5f1be581dc8bfff79e8ba62f16207423e030 pool/main/p/proot/proot_5.1.107.102_aarch64.deb
fetch talloc 556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7 pool/main/libt/libtalloc/libtalloc_2.5.0_aarch64.deb
fetch shmem 0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6 pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb
fetch c-ares 623d84855e176f3f2a415d24c0e1d2f529356f4b5439bb3313e6d7ff0da4585c pool/main/c/c-ares/c-ares_1.34.9_aarch64.deb
fetch libc++ 53d0b84a7ba7459024257cb94d5b136fe13ef858567f65a8064b35950799f2ca pool/main/libc/libc++/libc++_30_aarch64.deb
fetch libffi 24e32ef321a2c8969cece066422d94928b1062f8fb4ed44b2e3d55bd85903863 pool/main/libf/libffi/libffi_3.8.2_aarch64.deb
fetch libicu 83c980a010e957738e3567127801d66a1b9bd7e404a4fda98788048ee57d606c pool/main/libi/libicu/libicu_79.1_aarch64.deb
fetch libsqlite 3f6368dbaa1faf4d6edf2844f6312d5eea25ebf1aea5912bd5cf622f7cb0083c pool/main/libs/libsqlite/libsqlite_3.54.1-2_aarch64.deb
fetch nodejs 88351835fcfc5e51799891e42b93e90cf8c0e42793a825e13415e4ee372f3d47 pool/main/n/nodejs/nodejs_26.13.1_aarch64.deb
fetch openssl a2fb7856875e63ef6b90442752e05974813372c3ca86d2513a78ea43c67a0f8b pool/main/o/openssl/openssl_1:3.6.5_aarch64.deb
fetch zlib e3027565ae50bcd8ba5113c988b589754ae192c9cc3e6afbe3e4ed7c06b2598e pool/main/z/zlib/zlib_1.4_aarch64.deb
fetch ca-certificates 12fc350fc5ad638338b06b04835bce897615f8c93f96d30ac396cdb39b850c6b pool/main/c/ca-certificates/ca-certificates_1:2026.11.05-1_all.deb
prefix=data/data/com.termux/files/usr
lib=libs/lib/arm64-v8a
cp "nodejs/$prefix/bin/node" "$lib/libnodecli.so"
cp "proot/$prefix/bin/proot" "$lib/libproot.so"
cp "proot/$prefix/libexec/proot/loader" "$lib/libloader.so"
cp "talloc/$prefix/lib/libtalloc.so.2.5.0" "$lib/libtalloc.so"
cp "shmem/$prefix/lib/libandroid-shmem.so" "$lib/libandroid-shmem.so"
mkdir -p assets/etc/ssl
for package in libc++ c-ares libicu libsqlite zlib libffi openssl; do
    for library in "$package/$prefix/lib/"*.so*; do
        [[ -f "$library" ]] || continue
        library_name=$(basename "$library")
        cp -L "$library" "assets/node/$library_name"
        if [[ "$library_name" == *.so ]]; then
            cp -L "$library" "$lib/"
        fi
    done
done
mkdir -p assets/tls
cp "ca-certificates/$prefix/etc/tls/cert.pem" assets/tls/cert.pem
cp "ca-certificates/$prefix/etc/tls/cert.pem" assets/etc/ssl/cert.pem
tools="$ANDROID_HOME/build-tools/35.0.0"
android="$ANDROID_HOME/platforms/android-35/android.jar"
"$JAVA_HOME/bin/javac" -source 8 -target 8 -bootclasspath "$android" -d classes "$src/Probe.java"
"$tools/d8" --lib "$android" --min-api 29 --output dex classes/cn/onepersonlab/opl/phasezero/Probe.class
"$tools/aapt2" link -I "$android" -o probe.apk --manifest "$src/AndroidManifest.xml" -A assets
(cd dex && zip -q -0 ../probe.apk classes.dex)
(cd libs && zip -q -0 -r ../probe.apk lib)
"$tools/zipalign" -P 16 4 probe.apk aligned.apk
# Signing is local to this disposable probe and requires no product credentials.
"$JAVA_HOME/bin/keytool" -genkeypair -alias probe -keyalg RSA -keystore probe.p12 -storepass localprobe \
    -dname CN=Phase0 -validity 1 >/dev/null 2>&1
"$tools/apksigner" sign --ks probe.p12 --ks-pass pass:localprobe --out signed.apk aligned.apk
package=cn.onepersonlab.opl.phasezero
if "${adb[@]}" shell pm list packages | tr -d '\r' | grep -Fxq "package:$package"; then
    echo "Probe package already present on $serial" >&2
    exit 1
fi
"${adb[@]}" install -t signed.apk
trap '"${adb[@]}" uninstall "$package" >/dev/null; rm -rf "$work"' EXIT
result=$("${adb[@]}" shell am instrument -w "$package/.Probe" | tr -d '\r')
printf '%s\n' "$result"
grep -Fxq 'INSTRUMENTATION_RESULT: node_version_exit=0' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: node_https_exit=0' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: proot_version_exit=0' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: node_guest_exit=0' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: node_guest_https_exit=0' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: node_version_output=v26.13.1' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: node_guest_output=v26.13.1' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: node_https_output=HTTP 404' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: node_guest_https_output=HTTP 404' <<<"$result"
grep -Fxq 'INSTRUMENTATION_CODE: -1' <<<"$result"
