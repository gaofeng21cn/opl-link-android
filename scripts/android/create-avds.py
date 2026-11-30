#!/usr/bin/env python3
"""Create the project's ARM64 phone and tablet profiles from an installed SDK image."""
import argparse
import os
import subprocess
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--api", type=int, choices=(35, 36), default=35)
args = parser.parse_args()
sdk = Path(os.environ["ANDROID_HOME"])
image = f"system-images;android-{args.api};google_apis;arm64-v8a"
if not (sdk / image.replace(";", "/") / "system.img").is_file():
    parser.exit(1, f'Install the ARM64 image first with sdkmanager "{image}"\n')
avds = Path(os.environ.get("ANDROID_AVD_HOME", Path(os.environ.get("ANDROID_USER_HOME", Path.home() / ".android")) / "avd"))
manager = sdk / "cmdline-tools/latest/bin/avdmanager"

for kind, template, width, height, density in (
    ("phone", "pixel_7", 1200, 2670, 460),
    ("tablet", "pixel_tablet", 3200, 2136, 345),
):
    name = f"xiaomi-flagship-{kind}-api{args.api}"
    directory = avds / f"{name}.avd"
    config = directory / "config.ini"
    settings = {
        "hw.lcd.width": str(width), "hw.lcd.height": str(height), "hw.lcd.density": str(density),
        "hw.ramSize": "8192", "hw.cpu.ncore": "4", "disk.dataPartition.size": "8G",
        "skin.name": f"{width}x{height}", "skin.path": f"{width}x{height}",
        "showDeviceFrame": "no", "hw.initialOrientation": "landscape" if kind == "tablet" else "portrait",
        "hw.keyboard": "yes",
    }
    exists = config.is_file()
    if not exists:
        subprocess.run([manager, "create", "avd", "-n", name, "-k", image, "-d", template, "-p", directory],
                       input="no\n", text=True, check=True)
    lines = config.read_text().splitlines()
    current = dict(line.split("=", 1) for line in lines if "=" in line)
    if exists:
        if any(current.get(key) != value for key, value in settings.items()):
            parser.exit(1, f"{config} differs from requested profile; inspect the existing device.\n")
    else:
        lines = [line for line in lines if line.split("=", 1)[0] not in settings]
        lines.extend(f"{key}={value}" for key, value in settings.items())
        config.write_text("\n".join(lines) + "\n")
    print(f"{name}: {width}x{height} @ {density} dpi, ARM64 API {args.api}")
