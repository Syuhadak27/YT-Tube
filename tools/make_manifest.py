#!/usr/bin/env python3
"""Hasilkan yttube.json — manifest yang dibaca update checker in-app.

Format: objek "package" berisi daftar URL+ukuran APK per ABI, ditambah
satu entri per versi (versionCode + baris changelog dari CHANGELOG.md).
Jalankan oleh workflow rilis setelah APK dibangun (lihat release.yml).
"""
import argparse
import json
import pathlib
import re

REPO = "Syuhadak27/YT-Tube"
ABIS = ["arm64-v8a", "armeabi-v7a", "x86", "universal"]
ROOT = pathlib.Path(__file__).resolve().parent.parent


def version_code(name: str) -> int:
    major, minor, patch = (int(p) for p in name.split(".")[:3])
    # Harus sama dengan versionCode di app/build.gradle.kts (0.2.1 -> 210, 0.2.2 -> 220).
    return major * 1000 + minor * 100 + patch * 10


def changelog_lines(version: str) -> list:
    path = ROOT / "CHANGELOG.md"
    if not path.exists():
        return []
    lines = []
    in_section = False
    for raw in path.read_text(encoding="utf-8").splitlines():
        if raw.startswith("## "):
            in_section = raw[3:].split(" ")[0].strip() == version
            continue
        if in_section and raw.startswith("- "):
            text = raw[2:].strip()
            m = re.match(r"\*\*(.+?)\*\*", text)
            lines.append(m.group(1).rstrip(":") if m else text)
    return lines[:6]


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--tag", required=True, help="mis. v0.1.0")
    ap.add_argument("--version", required=True, help="mis. 0.1.0")
    ap.add_argument("--dist", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args()

    dist = pathlib.Path(args.dist)
    base = f"https://github.com/{REPO}/releases/download/{args.tag}"
    package = {}
    for abi in ABIS:
        apk = dist / f"YTTube_{args.version}_{abi}.apk"
        if not apk.is_file():
            continue
        if abi == "universal":
            package["downloadUrlList"] = [f"{base}/{apk.name}"]
            package["downloadSize"] = apk.stat().st_size
        else:
            package[f"downloadUrlList_{abi}"] = [f"{base}/{apk.name}"]
            package[f"downloadSize_{abi}"] = apk.stat().st_size
    if "downloadUrlList" not in package:
        raise SystemExit(f"APK universal untuk {args.version} tidak ditemukan di {dist}")

    manifest = {
        "package": package,
        args.version: {
            "versionCode": version_code(args.version),
            "changelog": changelog_lines(args.version),
        },
    }
    pathlib.Path(args.out).write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(f"manifest written: {args.out}")


if __name__ == "__main__":
    main()
