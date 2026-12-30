#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-MITNC-1.0
# Copyright (c) 2026 long45343
"""Assemble a verified, local R14.1 build bundle without publishing binary inputs."""
import argparse
import hashlib
from pathlib import Path
import sys
import tarfile
import tempfile

ROOT = Path(__file__).resolve().parents[1]
NAME = "srcbundle_R14.1_20261230"
ARCHIVE = f"kirby_{NAME}.tar.gz"
SOURCE = ROOT / "source"
LOCAL = ROOT / ".local"


def entries(path):
    return dict(line.split("  ", 1)[::-1] for line in path.read_text(encoding="utf-8").splitlines())


def verify(data, digest, label):
    if hashlib.sha256(data).hexdigest() != digest:
        raise SystemExit(f"SHA256 mismatch: {label}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path, help=ARCHIVE)
    args = parser.parse_args()
    raw = args.archive.read_bytes()
    verify(raw, entries(ROOT / "R14.1_20261230.sha256")[ARCHIVE], ARCHIVE)
    checks = SOURCE / "SHA256SUMS.txt"
    expected = entries(checks)
    inputs = set((ROOT / "inputs.txt").read_text(encoding="utf-8").splitlines())
    if not inputs <= expected.keys():
        parser.error("Unexpected file in inputs.txt")
    expected[checks.name] = hashlib.sha256(checks.read_bytes()).hexdigest()
    LOCAL.mkdir(exist_ok=True)
    destination = LOCAL / NAME
    if destination.exists():
        parser.error(f"{destination} exists. Run bash {destination}/apply.sh --self-check or use a fresh checkout.")
    import io
    with tempfile.TemporaryDirectory(dir=LOCAL) as staging, tarfile.open(fileobj=io.BytesIO(raw), mode="r:gz") as tar:
        members = {m.name: m for m in tar if m.isfile()}
        if set(members) != {f"{NAME}/{key}" for key in expected}:
            parser.error("Archive contents differ from the release manifest")
        imported = 0
        for key, digest in expected.items():
            if Path(key).is_absolute() or ".." in Path(key).parts:
                parser.error("Unsafe path in checksum list")
            src = SOURCE / key
            if key not in inputs:
                data = src.read_bytes()
            else:
                data = tar.extractfile(members[f"{NAME}/{key}"]).read()
                imported += 1
            verify(data, digest, key)
            out = Path(staging) / NAME / key
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_bytes(data)
            if key in {"apply.sh", "files/ksud"}:
                out.chmod(0o755)
        (Path(staging) / NAME).rename(destination)
    print(f"Verified {len(expected)} files, imported {imported} local inputs into {destination}")


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    main()
