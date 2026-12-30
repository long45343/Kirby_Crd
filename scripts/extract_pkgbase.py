#!/usr/bin/env python3
"""Extract only the reusable factory/base files from a Kirby 9008/Fastboot ZIP."""

import argparse
import os
from pathlib import Path, PurePosixPath
import re
import sys
import zipfile

ROOT_FILES = ("flash_9008.bat", "flash_9008.ps1", "flash_fastboot.bat", "flash_fastboot.ps1", "verify_super.ps1")
REQUIRED_MEMBERS = ROOT_FILES + (
    "image/rawprogram0_kirby.xml",
    "image/rawprogram4_kirby.xml",
    "image/rawprogram4_kirby_sukisu.xml",
)
REPLACED_IMAGES = {
    "boot.img", "dtbo.img", "init_boot.img", "init_boot_sukisu.img", "vbmeta_sukisu.img", "pvmfw.img", "recovery.img",
    "vbmeta.img", "vbmeta_system.img", "vendor_boot.img", "SHA256SUMS.txt", "super.img.sha256",
}
SUPER_RE = re.compile(r"super(?:_p[0-9]+)?\.img$")


def select_members(zf):
    names = set(zf.namelist())
    missing = [name for name in REQUIRED_MEMBERS if name not in names]
    if missing:
        raise ValueError("archive is missing required members: " + ", ".join(missing))
    selected = []
    skipped = []
    for info in zf.infolist():
        if info.is_dir():
            continue
        name = info.filename
        path = PurePosixPath(name)
        if path.is_absolute() or ".." in path.parts or "\\" in name:
            raise ValueError(f"unsafe archive member: {name}")
        if name in ROOT_FILES or name.startswith("tool/"):
            selected.append(info)
            continue
        if name.startswith("image/"):
            basename = path.name
            if basename in REPLACED_IMAGES or SUPER_RE.fullmatch(basename):
                skipped.append(info)
            else:
                selected.append(info)
    if not any(i.filename.startswith("tool/") for i in selected):
        raise ValueError("archive has no tool/ payload")
    return selected, skipped


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", help="existing crDroid Kirby 9008/Fastboot ZIP")
    parser.add_argument("output", help="empty directory to create, for example <source-tree>/_work/pkgbase")
    parser.add_argument("--dry-run", action="store_true", help="inspect and size the extraction only")
    args = parser.parse_args()
    archive = Path(args.archive).expanduser().resolve()
    output = Path(args.output).expanduser().resolve()
    if not archive.is_file():
        parser.error(f"archive does not exist: {archive}")
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        parser.error(f"output must be absent or empty: {output}")

    with zipfile.ZipFile(archive) as zf:
        selected, skipped = select_members(zf)
        total = sum(i.file_size for i in selected)
        skipped_total = sum(i.file_size for i in skipped)
        print(f"archive: {archive}")
        print(f"selected: {len(selected)} files, {total} bytes")
        print(f"skipped replaced images: {len(skipped)} files, {skipped_total} bytes")
        if args.dry_run:
            print("dry run: no files extracted")
            return
        output.mkdir(parents=True, exist_ok=True)
        base = os.path.realpath(output)
        for info in selected:
            relative = Path(*PurePosixPath(info.filename).parts)
            destination = (output / relative).resolve()
            if os.path.commonpath((base, str(destination))) != base:
                raise ValueError(f"unsafe extraction target: {destination}")
            destination.parent.mkdir(parents=True, exist_ok=True)
            with zf.open(info) as src, destination.open("wb") as dst:
                while True:
                    chunk = src.read(8 * 1024 * 1024)
                    if not chunk:
                        break
                    dst.write(chunk)
        print(f"pkgbase created: {output}")
        print("Build-specific images and old super payloads were intentionally excluded.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, zipfile.BadZipFile) as exc:
        print(f"extract_pkgbase: {exc}", file=sys.stderr)
        raise SystemExit(1)
