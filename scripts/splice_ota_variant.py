#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Reuse unchanged partition blobs from a base AB OTA zip for a variant.

Streams the spliced CrAU v2 payload directly into the staging ZIP while
computing payload/file SHA-256 digests and RSA signatures in a single pass,
avoiding redundant multi-GB temporary payload copies and delta_generator scans.
"""

import argparse
import base64
import hashlib
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

if hasattr(sys.stdout, "reconfigure"):
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass
if hasattr(sys.stderr, "reconfigure"):
    try:
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

KNOWN_AUX_ENTRIES = ("care_map.pb", "care_map.txt", "apex_info.pb", "compatibility.zip")


def parse_args():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--top", required=True, help="AOSP/crDroid source tree")
    p.add_argument("--host-path", default="", help="Optional otatools search path (e.g. fast_otatools)")
    p.add_argument("--base-ota", required=True, help="Base signed OTA zip (e.g. no_ksu)")
    p.add_argument("--target-files", required=True, help="Variant target-files dir")
    p.add_argument("--replace-partitions", default="init_boot,vbmeta")
    p.add_argument("--key", required=True, help="Signing key prefix (without .pk8/.x509.pem)")
    p.add_argument("--output", required=True, help="Output signed OTA zip")
    p.add_argument("--output-metadata-path", default="", help="Optional metadata output path")
    p.add_argument("--tmp-dir", default="", help="Optional temporary working directory")
    return p.parse_args()


def locate_stored_entry(zf_path, zf, entry_name):
    info = zf.getinfo(entry_name)
    if info.compress_type != zipfile.ZIP_STORED:
        return None
    with open(zf_path, "rb") as raw:
        raw.seek(info.header_offset)
        lh = raw.read(30)
        sig, _, _, _, _, _, _, _, _, fn_len, ex_len = struct.unpack("<IHHHHHIIIHH", lh)
        if sig != 0x04034B50:
            raise ValueError(f"Unexpected local file header signature: {sig:#x}")
        return info.header_offset + 30 + fn_len + ex_len, info.file_size


def read_payload_manifest(fp, base_offset, pb_mod):
    fp.seek(base_offset)
    hdr = fp.read(24)
    magic, ver, mlen, msiglen = struct.unpack(">4sQQL", hdr)
    if magic != b"CrAU":
        raise ValueError(f"Bad payload magic: {magic!r}")
    if ver != 2:
        raise ValueError(f"Unsupported payload version: {ver}")
    m = pb_mod.DeltaArchiveManifest()
    m.ParseFromString(fp.read(mlen))
    return m, base_offset + 24 + mlen + msiglen


def stream_range(src_fp, offset, length, dst_fp, *hashers):
    src_fp.seek(offset)
    rem = length
    buf_sz = 8 * 1024 * 1024
    while rem > 0:
        chunk = src_fp.read(min(buf_sz, rem))
        if not chunk:
            raise EOFError("Unexpected EOF while streaming payload blob")
        dst_fp.write(chunk)
        for h in hashers:
            h.update(chunk)
        rem -= len(chunk)


def sign_sha256_digest(pem_path, digest_bytes, tmpdir, tag):
    in_path = os.path.join(tmpdir, f"digest_{tag}.bin")
    out_path = os.path.join(tmpdir, f"sig_{tag}.bin")
    with open(in_path, "wb") as f:
        f.write(digest_bytes)
    subprocess.run(
        [
            "openssl",
            "pkeyutl",
            "-sign",
            "-inkey",
            pem_path,
            "-pkeyopt",
            "digest:sha256",
            "-in",
            in_path,
            "-out",
            out_path,
        ],
        check=True,
    )
    with open(out_path, "rb") as f:
        return f.read()


def build_signatures_proto(pb_mod, raw_sig, max_sig_size):
    if len(raw_sig) > max_sig_size:
        raise ValueError(f"Signature length {len(raw_sig)} exceeds max_sig_size {max_sig_size}")
    sigs = pb_mod.Signatures()
    s = sigs.signatures.add()
    s.unpadded_signature_size = len(raw_sig)
    s.data = raw_sig + b"\x00" * (max_sig_size - len(raw_sig))
    return sigs.SerializeToString()


def validate_replaceable_partitions(base_manifest, replace_parts):
    base_parts = {p.partition_name: p for p in base_manifest.partitions}
    unknown = [p for p in replace_parts if p not in base_parts]
    if unknown:
        raise ValueError(
            f"Replacement partition(s) not present in base OTA manifest: {', '.join(unknown)}"
        )

    dynamic_parts = set()
    if base_manifest.HasField("dynamic_partition_metadata"):
        for grp in base_manifest.dynamic_partition_metadata.groups:
            dynamic_parts.update(grp.partition_names)

    for pname in replace_parts:
        if pname in dynamic_parts:
            raise ValueError(
                f"Refusing to splice dynamic partition '{pname}'; only static raw partitions are supported"
            )
        orig = base_parts[pname]
        if orig.run_postinstall or orig.HasField("postinstall_path"):
            raise ValueError(f"Refusing to splice postinstall partition '{pname}'")
        if orig.estimate_cow_size or orig.merge_operations:
            raise ValueError(f"Refusing to splice VABC COW partition '{pname}'")
        if orig.version:
            raise ValueError(f"Refusing to splice versioned partition '{pname}' (version={orig.version!r})")
        if orig.HasField("hash_tree_extent") or orig.HasField("fec_extent"):
            raise ValueError(f"Refusing to splice hashtree/FEC partition '{pname}'")


def finalize_with_single_signapk(
    metadata,
    staging_zip_path,
    output_path,
    package_key,
    aux_data,
    meta_prefix,
    total_payload_size,
    props_text,
    tmpdir,
    ota_utils,
    common,
):
    """Predict final signapk entry offsets via a ~160 KB probe ZIP so signapk runs once on the 2 GB ZIP."""
    if total_payload_size >= 0xFFFFFFFF:
        return False

    needed = (ota_utils.AbOtaPropertyFiles(), ota_utils.StreamingPropertyFiles())
    probe_zip_path = os.path.join(tmpdir, "probe.zip")
    probe_signed_path = os.path.join(tmpdir, "probe_signed.zip")

    align_pad = (total_payload_size - len(meta_prefix)) % 4
    probe_payload = meta_prefix + (b"\x00" * align_pad)
    probe_payload_size = len(probe_payload)
    delta = total_payload_size - probe_payload_size
    assert delta % 4 == 0

    with zipfile.ZipFile(probe_zip_path, "w", allowZip64=True) as pzf:
        for entry_name, data in aux_data:
            common.ZipWriteStr(pzf, entry_name, data, compress_type=zipfile.ZIP_STORED)
        common.ZipWriteStr(pzf, "payload.bin", probe_payload, compress_type=zipfile.ZIP_STORED)
        common.ZipWriteStr(
            pzf, "payload_properties.txt", props_text, compress_type=zipfile.ZIP_STORED
        )

    reserved_lens = {}
    with zipfile.ZipFile(probe_zip_path, "r", allowZip64=True) as pzf:
        for pf in needed:
            s = pf.Compute(pzf) + (" " * 32)
            reserved_lens[pf.name] = len(s)
            metadata.property_files[pf.name] = s

    with zipfile.ZipFile(probe_zip_path, "a", allowZip64=True) as pzf:
        ota_utils.WriteMetadata(metadata, pzf)

    ota_utils.SignOutput(probe_zip_path, probe_signed_path, package_key=package_key)

    with zipfile.ZipFile(probe_signed_path, "r", allowZip64=True) as pszf:
        payload_off, _ = ota_utils.GetZipEntryOffset(pszf, pszf.getinfo("payload.bin"))
        names = set(pszf.namelist())

        def adj_token(entry_name):
            off, sz = ota_utils.GetZipEntryOffset(pszf, pszf.getinfo(entry_name))
            if entry_name == "payload.bin":
                sz = total_payload_size
            elif off > payload_off:
                off += delta
            return f"{os.path.basename(entry_name)}:{off}:{sz}"

        for pf in needed:
            tokens = list(pf._GetPrecomputed(pszf))
            for entry in pf.required:
                tokens.append(adj_token(entry))
            for entry in pf.optional:
                if entry in names:
                    tokens.append(adj_token(entry))
            tokens.append(adj_token(ota_utils.METADATA_NAME))
            if ota_utils.METADATA_PROTO_NAME in names:
                tokens.append(adj_token(ota_utils.METADATA_PROTO_NAME))
            result = ",".join(tokens)
            res_len = reserved_lens[pf.name]
            if len(result) > res_len:
                return False
            metadata.property_files[pf.name] = result + (" " * (res_len - len(result)))

    with zipfile.ZipFile(staging_zip_path, "a", allowZip64=True) as stg_zf:
        ota_utils.WriteMetadata(metadata, stg_zf)

    ota_utils.SignOutput(staging_zip_path, output_path, package_key=package_key)

    try:
        with zipfile.ZipFile(output_path, "r", allowZip64=True) as out_zf:
            for pf in needed:
                pf.Verify(out_zf, metadata.property_files[pf.name].strip())
    except AssertionError as exc:
        print(
            f"splice_ota_variant: single-pass signapk offset verify mismatch ({exc}); falling back to standard FinalizeMetadata",
            file=sys.stderr,
        )
        return False

    if ota_utils.OPTIONS.output_metadata_path:
        ota_utils.WriteMetadata(metadata, ota_utils.OPTIONS.output_metadata_path)
    return True


def main():
    args = parse_args()
    out_parent = os.path.dirname(os.path.abspath(args.output))
    if out_parent:
        os.makedirs(out_parent, exist_ok=True)
    top = os.path.abspath(args.top)
    sys.path.insert(0, os.path.join(top, "build/make/tools/releasetools"))
    sys.path.insert(0, os.path.join(top, "system/update_engine/scripts"))

    import common
    import ota_from_target_files
    import ota_utils
    import payload_signer
    import update_metadata_pb2

    tmp_parent = os.path.abspath(args.tmp_dir) if args.tmp_dir else None
    if tmp_parent:
        os.makedirs(tmp_parent, exist_ok=True)
        os.environ["TMPDIR"] = tmp_parent
        tempfile.tempdir = tmp_parent

    try:
        host_path = os.path.abspath(args.host_path) if args.host_path else os.path.join(top, "out/host/linux-x86")
        rel_argv = ["--verbose", "--path", host_path, args.target_files, args.output]
        common.ParseOptions(
            rel_argv,
            ota_from_target_files.__doc__,
            extra_opts="k:",
            extra_option_handler=[payload_signer.signer_options],
        )
        common.InitLogging()
        common.OPTIONS.package_key = args.key
        common.OPTIONS.key_passwords = {args.key: None}
        ota_utils.OPTIONS.output_metadata_path = args.output_metadata_path or None
        common.OPTIONS.target_info_dict = common.LoadInfoDict(args.target_files)
        common.OPTIONS.info_dict = common.OPTIONS.target_info_dict

        target_info = common.BuildInfo(common.OPTIONS.target_info_dict, None)
        metadata = ota_from_target_files.GetPackageMetadata(target_info, None)

        replace_parts = []
        for raw_p in args.replace_partitions.split(","):
            p = raw_p.strip()
            if p and p not in replace_parts:
                replace_parts.append(p)
        if not replace_parts:
            raise ValueError("--replace-partitions must specify at least one partition")
        replace_set = set(replace_parts)

        with tempfile.TemporaryDirectory(prefix="splice_ota_", dir=tmp_parent) as tmpdir:
            mini_payload_path = os.path.join(tmpdir, "mini_payload.bin")
            staging_zip_path = os.path.join(tmpdir, "staging.zip")
            signing_pem_path = os.path.join(tmpdir, "signing_key.pem")

            private_key_der = args.key + common.OPTIONS.private_key_suffix
            subprocess.run(
                [
                    "openssl",
                    "pkcs8",
                    "-in",
                    private_key_der,
                    "-inform",
                    "DER",
                    "-nocrypt",
                    "-out",
                    signing_pem_path,
                ],
                check=True,
            )
            max_sig_size = payload_signer.PayloadSigner._GetMaximumSignatureSizeInBytes(
                signing_pem_path
            )
            sig_proto_size = len(
                build_signatures_proto(update_metadata_pb2, b"\x00" * max_sig_size, max_sig_size)
            )

            with zipfile.ZipFile(args.base_ota, "r", allowZip64=True) as base_zf:
                base_names = set(base_zf.namelist())
                unexpected = sorted(
                    n
                    for n in base_names
                    if not n.startswith("META-INF/")
                    and n not in ("payload.bin", "payload_properties.txt")
                    and n not in KNOWN_AUX_ENTRIES
                )
                if unexpected:
                    print(
                        f"splice_ota_variant: warning: base OTA has extra entries not copied: {unexpected}",
                        file=sys.stderr,
                    )

                stored = locate_stored_entry(args.base_ota, base_zf, "payload.bin")
                if stored is not None:
                    base_payload_fp = open(args.base_ota, "rb")
                    base_payload_offset = stored[0]
                else:
                    extracted_base = os.path.join(tmpdir, "base_payload.bin")
                    with base_zf.open("payload.bin") as src, open(extracted_base, "wb") as dst:
                        shutil.copyfileobj(src, dst, 8 * 1024 * 1024)
                    base_payload_fp = open(extracted_base, "rb")
                    base_payload_offset = 0

                try:
                    base_manifest, base_blob_base = read_payload_manifest(
                        base_payload_fp, base_payload_offset, update_metadata_pb2
                    )
                    validate_replaceable_partitions(base_manifest, replace_parts)

                    new_imgs = [
                        os.path.join(args.target_files, "IMAGES", f"{p}.img")
                        for p in replace_parts
                    ]
                    for img in new_imgs:
                        if not os.path.isfile(img):
                            raise FileNotFoundError(f"Missing replacement partition image: {img}")

                    dg_cmd = [
                        "delta_generator",
                        "--out_file",
                        mini_payload_path,
                        "--partition_names",
                        ":".join(replace_parts),
                        "--new_partitions",
                        ":".join(new_imgs),
                        "--major_version",
                        "2",
                        "--minor_version",
                        str(base_manifest.minor_version),
                        "--max_timestamp",
                        str(base_manifest.max_timestamp),
                    ]
                    if base_manifest.security_patch_level:
                        dg_cmd.extend(
                            ["--security_patch_level", base_manifest.security_patch_level]
                        )
                    common.RunAndCheckOutput(dg_cmd, verbose=True)

                    with open(mini_payload_path, "rb") as mini_fp:
                        mini_manifest, mini_blob_base = read_payload_manifest(
                            mini_fp, 0, update_metadata_pb2
                        )
                        mini_parts = {p.partition_name: p for p in mini_manifest.partitions}
                        missing = replace_set - set(mini_parts.keys())
                        if missing:
                            raise RuntimeError(
                                f"delta_generator missing partitions: {sorted(missing)}"
                            )

                        new_manifest = update_metadata_pb2.DeltaArchiveManifest()
                        new_manifest.CopyFrom(base_manifest)

                        chunks = []
                        cur_offset = 0
                        for idx, part in enumerate(new_manifest.partitions):
                            pname = part.partition_name
                            if pname in replace_set:
                                new_manifest.partitions[idx].CopyFrom(mini_parts[pname])
                                src_fp = mini_fp
                                src_blob_base = mini_blob_base
                            else:
                                src_fp = base_payload_fp
                                src_blob_base = base_blob_base

                            target_part = new_manifest.partitions[idx]
                            for op in target_part.operations:
                                if op.data_length > 0:
                                    src_off = src_blob_base + op.data_offset
                                    length = op.data_length
                                    op.data_offset = cur_offset
                                    cur_offset += length
                                    if (
                                        chunks
                                        and chunks[-1][0] is src_fp
                                        and chunks[-1][1] + chunks[-1][2] == src_off
                                    ):
                                        chunks[-1] = (
                                            src_fp,
                                            chunks[-1][1],
                                            chunks[-1][2] + length,
                                        )
                                    else:
                                        chunks.append((src_fp, src_off, length))
                                else:
                                    op.ClearField("data_offset")

                        new_manifest.signatures_offset = cur_offset
                        new_manifest.signatures_size = sig_proto_size
                        manifest_bytes = new_manifest.SerializeToString()
                        hdr = struct.pack(
                            ">4sQQL", b"CrAU", 2, len(manifest_bytes), sig_proto_size
                        )

                        h_meta = hashlib.sha256()
                        h_meta.update(hdr)
                        h_meta.update(manifest_bytes)
                        meta_digest = h_meta.digest()

                        msig_raw = sign_sha256_digest(
                            signing_pem_path, meta_digest, tmpdir, "meta"
                        )
                        msig_bytes = build_signatures_proto(
                            update_metadata_pb2, msig_raw, max_sig_size
                        )
                        if len(msig_bytes) != sig_proto_size:
                            raise RuntimeError(
                                f"Metadata signature proto size mismatch: {len(msig_bytes)} != {sig_proto_size}"
                            )

                        # CrAU v2 payload signature hashes header + manifest + blobs (excluding msig_bytes),
                        # while FILE_HASH covers the entire signed payload.bin bytes.
                        h_payload_sig = h_meta.copy()
                        h_file = h_meta.copy()
                        h_file.update(msig_bytes)

                        meta_size = len(hdr) + len(manifest_bytes)
                        total_payload_size = (
                            meta_size + sig_proto_size + cur_offset + sig_proto_size
                        )

                        aux_data = [
                            (entry_name, base_zf.read(entry_name))
                            for entry_name in KNOWN_AUX_ENTRIES
                            if entry_name in base_names
                        ]
                        meta_prefix = hdr + manifest_bytes + msig_bytes

                        with zipfile.ZipFile(staging_zip_path, "w", allowZip64=True) as stg_zf:
                            for entry_name, data in aux_data:
                                common.ZipWriteStr(
                                    stg_zf,
                                    entry_name,
                                    data,
                                    compress_type=zipfile.ZIP_STORED,
                                )

                            zi = zipfile.ZipInfo("payload.bin", date_time=(2009, 1, 1, 0, 0, 0))
                            zi.compress_type = zipfile.ZIP_STORED
                            zi.external_attr = 0o644 << 16
                            with stg_zf.open(
                                zi, "w", force_zip64=(total_payload_size >= zipfile.ZIP64_LIMIT)
                            ) as zout:
                                zout.write(hdr)
                                zout.write(manifest_bytes)
                                zout.write(msig_bytes)
                                for src_fp, off, length in chunks:
                                    stream_range(
                                        src_fp, off, length, zout, h_payload_sig, h_file
                                    )
                                psig_raw = sign_sha256_digest(
                                    signing_pem_path,
                                    h_payload_sig.digest(),
                                    tmpdir,
                                    "payload",
                                )
                                psig_bytes = build_signatures_proto(
                                    update_metadata_pb2, psig_raw, max_sig_size
                                )
                                if len(psig_bytes) != sig_proto_size:
                                    raise RuntimeError(
                                        f"Payload signature proto size mismatch: {len(psig_bytes)} != {sig_proto_size}"
                                    )
                                zout.write(psig_bytes)
                                h_file.update(psig_bytes)

                            props_text = (
                                f"FILE_HASH={base64.b64encode(h_file.digest()).decode('ascii')}\n"
                                f"FILE_SIZE={total_payload_size}\n"
                                f"METADATA_HASH={base64.b64encode(meta_digest).decode('ascii')}\n"
                                f"METADATA_SIZE={meta_size}\n"
                            )
                            common.ZipWriteStr(
                                stg_zf,
                                "payload_properties.txt",
                                props_text,
                                compress_type=zipfile.ZIP_STORED,
                            )
                finally:
                    base_payload_fp.close()

            if not finalize_with_single_signapk(
                metadata,
                staging_zip_path,
                args.output,
                args.key,
                aux_data,
                meta_prefix,
                total_payload_size,
                props_text,
                tmpdir,
                ota_utils,
                common,
            ):
                common.ZipDelete(
                    staging_zip_path,
                    [ota_utils.METADATA_NAME, ota_utils.METADATA_PROTO_NAME],
                    True,
                )
                ota_utils.FinalizeMetadata(
                    metadata, staging_zip_path, args.output, package_key=args.key
                )
    finally:
        common.Cleanup()


if __name__ == "__main__":
    main()
