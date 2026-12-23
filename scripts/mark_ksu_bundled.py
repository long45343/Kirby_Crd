#!/usr/bin/env python3
"""Losslessly add bundled=1 to ksu_config in an init_boot.img ramdisk."""

import argparse
import gzip
import os
import shlex
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


def parse_newc_cpio(data: bytes) -> list[tuple[bytes, str, bytes, bytes]]:
    """Parse SVR4 newc CPIO (070701) into [(raw_entry_or_header, name, file_bytes, trailing)]."""
    entries: list[tuple[bytes, str, bytes, bytes]] = []
    pos = 0
    n = len(data)
    while pos < n:
        if pos + 110 > n or data[pos : pos + 6] != b"070701":
            raise SystemExit(f"mark_ksu_bundled: invalid CPIO newc magic at offset {pos:#x}")
        hdr = data[pos : pos + 110]
        filesize = int(hdr[54:62], 16)
        namesize = int(hdr[94:102], 16)
        name_start = pos + 110
        name_end = name_start + namesize
        if name_end > n:
            raise SystemExit(f"mark_ksu_bundled: truncated CPIO name at {pos:#x}")
        name_bytes = data[name_start:name_end]
        name = name_bytes.rstrip(b"\x00").decode("utf-8", "replace")
        name_pad = (4 - ((110 + namesize) % 4)) % 4
        data_start = name_end + name_pad
        data_end = data_start + filesize
        data_pad = (4 - (filesize % 4)) % 4
        entry_end = data_end + data_pad
        if entry_end > n:
            raise SystemExit(f"mark_ksu_bundled: truncated CPIO data for {name} at {pos:#x}")
        if name == "TRAILER!!!":
            entries.append((data[pos:], name, b"", b""))
            break
        entries.append((hdr, name, name_bytes, data[data_start:data_end]))
        pos = entry_end
    return entries


def patch_cpio_bundled(cpio_data: bytes) -> tuple[bytes, str]:
    entries = parse_newc_cpio(cpio_data)
    out = bytearray()
    updated_cfg = None
    for item in entries:
        hdr, name, name_bytes_or_empty, file_bytes = item
        if name == "TRAILER!!!":
            out.extend(hdr)
            break
        if name in ("ksu_config", "./ksu_config"):
            tokens = file_bytes.decode("utf-8").split()
            if "bundled=1" not in tokens:
                tokens.append("bundled=1")
            updated_cfg = " ".join(tokens)
            new_bytes = updated_cfg.encode("utf-8")
            new_hdr = hdr[:54] + f"{len(new_bytes):08x}".encode("ascii") + hdr[62:]
            out.extend(new_hdr)
            out.extend(name_bytes_or_empty)
            out.extend(b"\x00" * ((4 - ((110 + len(name_bytes_or_empty)) % 4)) % 4))
            out.extend(new_bytes)
            out.extend(b"\x00" * ((4 - (len(new_bytes) % 4)) % 4))
        else:
            out.extend(hdr)
            out.extend(name_bytes_or_empty)
            out.extend(b"\x00" * ((4 - ((110 + len(name_bytes_or_empty)) % 4)) % 4))
            out.extend(file_bytes)
            out.extend(b"\x00" * ((4 - (len(file_bytes) % 4)) % 4))
    if updated_cfg is None:
        raise SystemExit("mark_ksu_bundled: ksu_config entry not found in init_boot ramdisk")
    return bytes(out), updated_cfg


def decompress_ramdisk(ramdisk_path: Path, lz4_bin: str, out_cpio: Path) -> str:
    magic = ramdisk_path.read_bytes()[:4]
    if magic == b"\x02\x21\x4c\x18":
        res = subprocess.run([lz4_bin, "-dc", str(ramdisk_path)], check=True, capture_output=True)
        out_cpio.write_bytes(res.stdout)
        return "lz4_legacy"
    if magic[:2] == b"\x1f\x8b":
        out_cpio.write_bytes(gzip.decompress(ramdisk_path.read_bytes()))
        return "gzip"
    raise SystemExit(f"mark_ksu_bundled: unsupported ramdisk magic {magic.hex()}")


def recompress_ramdisk(cpio_path: Path, mode: str, lz4_bin: str, out_ramdisk: Path) -> None:
    if mode == "lz4_legacy":
        subprocess.run([lz4_bin, "-l", "-12", "-f", str(cpio_path), str(out_ramdisk)], check=True)
    elif mode == "gzip":
        out_ramdisk.write_bytes(gzip.compress(cpio_path.read_bytes(), compresslevel=9))
    else:
        raise SystemExit(f"mark_ksu_bundled: unsupported mode {mode}")


def unpack_and_build_mkbootimg_args(
    img_path: Path, unpack_bin: str, tmp_dir: Path
) -> list[str]:
    res = subprocess.run(
        [unpack_bin, "--boot_img", str(img_path), "--out", str(tmp_dir), "--format=mkbootimg"],
        check=True,
        capture_output=True,
        text=True,
    )
    tokens = shlex.split(res.stdout.strip())
    args: list[str] = []
    i = 0
    while i < len(tokens):
        tok = tokens[i]
        if tok in ("--header_version", "--os_version", "--os_patch_level") and i + 1 < len(tokens):
            args.extend([tok, tokens[i + 1]])
            i += 2
        elif tok == "--cmdline" and i + 1 < len(tokens):
            if tokens[i + 1]:
                args.extend([tok, tokens[i + 1]])
            i += 2
        elif tok == "--kernel" and i + 1 < len(tokens):
            kpath = Path(tokens[i + 1])
            if kpath.is_file() and kpath.stat().st_size > 0:
                args.extend([tok, str(kpath)])
            i += 2
        elif tok == "--ramdisk" and i + 1 < len(tokens):
            i += 2
        else:
            args.append(tok)
            i += 1
    return args


def verify_repacked(img_path: Path, unpack_bin: str, lz4_bin: str) -> str:
    with tempfile.TemporaryDirectory() as vtmp:
        vdir = Path(vtmp)
        unpack_and_build_mkbootimg_args(img_path, unpack_bin, vdir)
        vcpio = vdir / "verify.cpio"
        decompress_ramdisk(vdir / "ramdisk", lz4_bin, vcpio)
        entries = parse_newc_cpio(vcpio.read_bytes())
        names = {e[1].lstrip("./") for e in entries}
        for req in ("init", "init.real", "kernelsu.ko", "ksu_config"):
            if req not in names:
                raise SystemExit(f"mark_ksu_bundled: verification missing {req} in repacked ramdisk")
        cfg_bytes = next(e[3] for e in entries if e[1].lstrip("./") == "ksu_config")
        cfg_text = cfg_bytes.decode("utf-8")
        tokens = set(cfg_text.split())
        if "bundled=1" not in tokens or "force_feature=selinux_hide:1" not in tokens:
            raise SystemExit(f"mark_ksu_bundled: unexpected ksu_config after repack: {cfg_text!r}")
        return cfg_text


def main() -> int:
    parser = argparse.ArgumentParser(description="Mark ksu_config with bundled=1 in init_boot.img")
    parser.add_argument("init_boot_img", type=Path)
    parser.add_argument("unpack_bootimg_bin")
    parser.add_argument("mkbootimg_bin")
    parser.add_argument("lz4_bin")
    args = parser.parse_args()

    with tempfile.TemporaryDirectory() as tmp:
        tdir = Path(tmp)
        udir = tdir / "unpack"
        udir.mkdir()
        mk_args = unpack_and_build_mkbootimg_args(args.init_boot_img, args.unpack_bootimg_bin, udir)
        cpio_in = tdir / "ramdisk.cpio"
        mode = decompress_ramdisk(udir / "ramdisk", args.lz4_bin, cpio_in)
        patched_cpio, cfg_text = patch_cpio_bundled(cpio_in.read_bytes())
        cpio_out = tdir / "ramdisk.patched.cpio"
        cpio_out.write_bytes(patched_cpio)
        ramdisk_out = tdir / "ramdisk.patched"
        recompress_ramdisk(cpio_out, mode, args.lz4_bin, ramdisk_out)

        repacked = tdir / "repacked.img"
        cmd = [
            args.mkbootimg_bin,
            *mk_args,
            "--ramdisk",
            str(ramdisk_out),
            "--output",
            str(repacked),
        ]
        subprocess.run(cmd, check=True)
        verified_cfg = verify_repacked(repacked, args.unpack_bootimg_bin, args.lz4_bin)
        shutil.copyfile(repacked, args.init_boot_img)
        print(f"mark_ksu_bundled: verified ksu_config={verified_cfg!r}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
