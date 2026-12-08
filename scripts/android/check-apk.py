#!/usr/bin/env python3
"""Inspect the Android package actually being installed or distributed."""
import argparse
import hashlib
import json
import os
import re
import struct
import subprocess
import zipfile
from pathlib import Path


def check_apk(apk, release_certificate=None):
    utils = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    subprocess.run([utils / "zipalign", "-c", "-P", "16", "4", apk], check=True)
    info = subprocess.check_output([utils / "aapt", "dump", "badging", apk], text=True)
    package = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", info)
    if not package or package[1] != "cn.onepersonlab.opl.link":
        raise ValueError("Unexpected package name")
    for field, expected in (("sdkVersion", "29"), ("targetSdkVersion", "35")):
        if f"{field}:'{expected}'" not in info.splitlines():
            raise ValueError(f"Unexpected {field}")
    cert_info = subprocess.check_output([utils / "apksigner", "verify", "--print-certs", apk], text=True)
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", cert_info, re.M)
    if len(signers) != 1:
        raise ValueError("Expected exactly one APK signer")
    if release_certificate is not None:
        fingerprint = release_certificate.replace(":", "").lower()
        if signers[0].lower() != fingerprint or "application-debuggable" in info.splitlines() or "CN=Android Debug" in cert_info:
            raise ValueError("Expected a release APK signed with the specified production certificate")
    libraries = []
    with zipfile.ZipFile(apk) as archive:
        for lib in archive.namelist():
            if not lib.startswith("lib/") or not lib.endswith(".so"):
                continue
            if lib.endswith(("libproot.so", "libloader.so", "libtalloc.so", "libandroid-shmem.so")):
                raise ValueError(f"Pure remote OPL Link APK must not bundle local PRoot library {lib}")
            if lib.split("/")[1] != "arm64-v8a":
                raise ValueError(f"Unexpected ABI in {lib}")
            if not lib.startswith("lib/arm64-v8a/"):
                raise ValueError(f"Unexpected native library path {lib}")
            with archive.open(lib) as src:
                header = src.read(64)
                if header[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<H", header, 18)[0] != 183:
                    raise ValueError(f"Expected AArch64 ELF in {lib}")
                offset = struct.unpack_from("<Q", header, 32)[0]
                size, count = struct.unpack_from("<HH", header, 54)
                if size != 56:
                    raise ValueError(f"Invalid ELF program header in {lib}")
                src.seek(offset)
                loads = []
                for _ in range(count):
                    kind, _, file_offset, virtual_address, _, _, _, align = struct.unpack("<IIQQQQQQ", src.read(size))
                    if kind == 1:
                        loads.append(align)
                        if align < 16384 or align & (align - 1) or (virtual_address - file_offset) % align:
                            raise ValueError(f"ELF LOAD segment is not 16 KiB compatible in {lib}")
                if not loads:
                    raise ValueError(f"No ELF LOAD segment in {lib}")
            libraries.append(lib)
    return {"package": package[1], "version_code": int(package[2]), "version": package[3],
            "arm64_libraries": libraries, "certificate_sha256": signers[0].lower(),
            "sha256": hashlib.sha256(apk.read_bytes()).hexdigest()}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--release-certificate", help="require a non-debug release and this signing certificate")
    args = parser.parse_args()
    print(json.dumps(check_apk(args.apk, args.release_certificate), ensure_ascii=False, indent=2))
