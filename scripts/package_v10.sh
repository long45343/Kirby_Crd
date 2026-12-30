#!/usr/bin/env bash
# Package no_ksu and/or sukisu variants from one R14.1 build and an extracted pkgbase.
set -euo pipefail

DRY_RUN=0
KEEP_WORK=0
DO_EXTRAS=1
VARIANT_MODE="all"
FORMAT_MODE="rec"
OTATOOLS_PATH=""
STOCK_COMPRESS=0
XZ_LEVEL="1"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run)
      DRY_RUN=1
      shift
      ;;
    --keep-work)
      KEEP_WORK=1
      shift
      ;;
    --no-extras)
      DO_EXTRAS=0
      shift
      ;;
    --otatools-path)
      [[ $# -ge 2 ]] || { printf 'package_v10: --otatools-path requires a directory\n' >&2; exit 2; }
      OTATOOLS_PATH="$2"
      shift 2
      ;;
    --xz-level)
      [[ $# -ge 2 ]] || { printf 'package_v10: --xz-level requires a value\n' >&2; exit 2; }
      [[ "$2" =~ ^[0-9]$ ]] || { printf 'package_v10: invalid --xz-level %s (expected 0..9)\n' "$2" >&2; exit 2; }
      XZ_LEVEL="$2"
      shift 2
      ;;
    --stock-compression)
      STOCK_COMPRESS=1
      shift
      ;;
    --variant)
      [[ $# -ge 2 ]] || { printf 'package_v10: --variant requires a value\n' >&2; exit 2; }
      VARIANT_MODE="$2"
      shift 2
      ;;
    --format)
      [[ $# -ge 2 ]] || { printf 'package_v10: --format requires a value\n' >&2; exit 2; }
      FORMAT_MODE="$2"
      shift 2
      ;;
    -h|--help)
      cat <<'EOF'
Usage: package_v10.sh [--dry-run] [--keep-work] [--no-extras]
                      [--otatools-path DIR] [--xz-level N] [--stock-compression]
                      [--variant all|no_ksu|sukisu] [--format all|rec|9008]
                      [TOP] [PKGBASE] [OUTDIR] [VERSION]
EOF
      exit 0
      ;;
    *)
      break
      ;;
  esac
done

case "$VARIANT_MODE" in
  all) VARIANTS=(no_ksu sukisu) ;;
  no_ksu|sukisu) VARIANTS=("$VARIANT_MODE") ;;
  *) printf 'package_v10: invalid --variant %s (expected all|no_ksu|sukisu)\n' "$VARIANT_MODE" >&2; exit 2 ;;
esac

case "$FORMAT_MODE" in
  all) DO_REC=1; DO_9008=1 ;;
  rec) DO_REC=1; DO_9008=0 ;;
  9008) DO_REC=0; DO_9008=1 ;;
  *) printf 'package_v10: invalid --format %s (expected all|rec|9008)\n' "$FORMAT_MODE" >&2; exit 2 ;;
esac

REPO_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
BUNDLE="$REPO_ROOT/.local/srcbundle_R14.1_20261230"
SPLICE_PY="$REPO_ROOT/scripts/splice_ota_variant.py"
MARK_BUNDLED_PY="$REPO_ROOT/scripts/mark_ksu_bundled.py"
AUDIT_JS="$REPO_ROOT/scripts/avb-audit.js"
TOP=${1:-$HOME/crdroid12}
PKGBASE=${2:-$REPO_ROOT/.local/fastboot_9008_template}
OUTDIR=${3:-}
VERSION=${4:-R14.1_$(date +%Y%m%d)}
WORK=${KIRBY_PACKAGE_WORK:-}
FLOOR=1770249600
EXPECT_PUBKEY_TOP="2597c218aae470a130f61162feaae70afd97f011"
EXPECT_PUBKEY_SYS="cdbb77177f731920bbe0a0f94f84d9038ae0617d"
NPROC=$(nproc)

fail() {
  printf 'package_v10: %s\n' "$*" >&2
  exit 1
}

require_file() {
  [[ -f "$1" ]] || fail "missing file: $1"
}

kill_tree() {
  local pid=$1
  local child
  if command -v pgrep >/dev/null 2>&1; then
    for child in $(pgrep -P "$pid" 2>/dev/null || true); do
      kill_tree "$child"
    done
  fi
  kill "$pid" 2>/dev/null || true
}

cleanup_bg() {
  local rc=$?
  trap - EXIT INT TERM
  if [[ "$rc" -ne 0 ]]; then
    local jpid
    for jpid in $(jobs -pr 2>/dev/null || true); do
      kill_tree "$jpid"
    done
    wait 2>/dev/null || true
  fi
  exit "$rc"
}
trap cleanup_bg EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

for cmd in python3 sha256sum nproc; do
  command -v "$cmd" >/dev/null 2>&1 || fail "$cmd is required"
done
if (( DO_REC )); then
  for cmd in java openssl; do
    command -v "$cmd" >/dev/null 2>&1 || fail "$cmd is required for OTA packaging"
  done
fi
if (( DO_9008 )); then
  for cmd in file split; do
    command -v "$cmd" >/dev/null 2>&1 || fail "$cmd is required for 9008 packaging"
  done
fi

TOP=$(cd "$TOP" && pwd) || fail "invalid source tree"
WORKROOT="$TOP/_work"
OUTDIR=${OUTDIR:-$WORKROOT/out_R14.1_packaged}
WORK=${WORK:-$WORKROOT/package_R14.1_work}
OUT="$TOP/out/target/product/kirby"
TF="$OUT/obj/PACKAGING/target_files_intermediates/lineage_kirby-target_files"
IMG="$TF/IMAGES"
BIN="$TOP/out/host/linux-x86/bin"
FAST_OTATOOLS="$WORKROOT/fast_otatools"
OTATOOLS_MODE="stock (XZ-6 + bzip2-9)"
if [[ -n "$OTATOOLS_PATH" ]]; then
  OTATOOLS_MODE="custom ($OTATOOLS_PATH)"
elif (( STOCK_COMPRESS )); then
  unset KIRBY_FAST_XZ_LEVEL KIRBY_FAST_USE_XZ KIRBY_FAST_USE_BZ2 || true
  OTATOOLS_PATH="$TOP/out/host/linux-x86"
elif [[ -x "$FAST_OTATOOLS/bin/delta_generator" ]] && "$FAST_OTATOOLS/bin/delta_generator" --version >/dev/null 2>&1; then
  OTATOOLS_PATH="$FAST_OTATOOLS"
  export KIRBY_FAST_XZ_LEVEL="$XZ_LEVEL"
  export KIRBY_FAST_USE_XZ=1
  export KIRBY_FAST_USE_BZ2=0
  OTATOOLS_MODE="fast_otatools (XZ-$XZ_LEVEL, skip bzip2-9)"
else
  unset KIRBY_FAST_XZ_LEVEL KIRBY_FAST_USE_XZ KIRBY_FAST_USE_BZ2 || true
  OTATOOLS_PATH="$TOP/out/host/linux-x86"
fi
[[ -d "$OTATOOLS_PATH" ]] || fail "missing otatools path: $OTATOOLS_PATH"
OTATOOLS_PATH=$(cd "$OTATOOLS_PATH" && pwd)
OTATOOLS_BIN="$OTATOOLS_PATH/bin"
SIGNAPK_JAR="$OTATOOLS_PATH/framework/signapk.jar"
AVB="$TOP/external/avb/avbtool.py"
KEYDIR="$TOP/external/avb/test/data"
OTA_FROM_TARGET_FILES="$TOP/build/make/tools/releasetools/ota_from_target_files.py"
export PATH="$OTATOOLS_BIN:$BIN:$PATH"

find_part_img() {
  local p=$1
  if [[ -f "$IMG/$p.img" ]]; then
    printf '%s\n' "$IMG/$p.img"
  elif [[ -f "$OUT/$p.img" ]]; then
    printf '%s\n' "$OUT/$p.img"
  else
    fail "missing partition image: $p.img (checked $IMG and $OUT)"
  fi
}

require_file "$IMG/init_boot.img"
require_file "$IMG/dtbo.img"
require_file "$IMG/vendor_boot.img"
require_file "$IMG/boot.img"
require_file "$IMG/recovery.img"
for p in system system_ext product vendor odm vendor_dlkm system_dlkm; do
  find_part_img "$p" >/dev/null
done
require_file "$AVB"
require_file "$KEYDIR/testkey_rsa2048.pem"
require_file "$KEYDIR/testkey_rsa4096.pem"
require_file "$BUNDLE/files/pvmfw.img"
require_file "$BUNDLE/files/k2048.avbpubkey"
require_file "$BUNDLE/files/k4096.avbpubkey"
if [[ "$VARIANT_MODE" != no_ksu ]]; then
  require_file "$BUNDLE/files/ksud"
  require_file "$BUNDLE/files/ksuinit-aarch64"
  require_file "$BUNDLE/files/android14-6.1_kernelsu.ko"
  require_file "$MARK_BUNDLED_PY"
  require_file "$BIN/unpack_bootimg"
  require_file "$BIN/mkbootimg"
  require_file "$BIN/lz4"
fi
if (( DO_REC )); then
  require_file "$OTA_FROM_TARGET_FILES"
  require_file "$OTATOOLS_BIN/delta_generator"
  require_file "$SIGNAPK_JAR"
  require_file "$TOP/build/make/target/product/security/testkey.pk8"
  require_file "$TOP/build/make/target/product/security/testkey.x509.pem"
  if [[ "$VARIANT_MODE" == all ]]; then
    require_file "$SPLICE_PY"
  fi
fi
if (( DO_9008 )); then
  require_file "$BIN/lpmake"
  require_file "$BIN/simg2img"
  require_file "$BIN/soong_zip"
  require_file "$PKGBASE/flash_9008.bat"
  require_file "$PKGBASE/flash_fastboot.bat"
  require_file "$PKGBASE/image/rawprogram0_kirby.xml"
  require_file "$PKGBASE/image/rawprogram4_kirby.xml"
  if [[ "$VARIANT_MODE" == all ]]; then
    require_file "$PKGBASE/image/rawprogram4_kirby_sukisu.xml"
  fi
  [[ -d "$PKGBASE/tool" ]] || fail "missing $PKGBASE/tool"
fi

if (( DRY_RUN )); then
  printf 'dry run: source, target-files, AVB tools, OTA/9008 tools and assets are present\n'
  printf 'dry run: variants=%s format=%s extras=%s compress="%s" version=%s -> out=%s work=%s\n' \
    "${VARIANTS[*]}" "$FORMAT_MODE" "$DO_EXTRAS" "$OTATOOLS_MODE" "$VERSION" "$OUTDIR" "$WORK"
  exit 0
fi

python3 - "$OUTDIR" "$WORK" <<'PY'
import os, sys
for label, path in zip(('output', 'work'), sys.argv[1:]):
    path = os.path.abspath(os.path.expanduser(path))
    if os.path.isdir(path) and os.listdir(path):
        raise SystemExit(f'package_v10: {label} directory must be empty: {path}')
    if os.path.exists(path) and not os.path.isdir(path):
        raise SystemExit(f'package_v10: {label} path is not a directory: {path}')
PY
mkdir -p "$OUTDIR" "$WORK/tmp" "$WORK/sums"
if [[ "$VARIANT_MODE" != no_ksu ]]; then
  install -m 0755 "$BUNDLE/files/ksud" "$WORK/ksud"
fi
OUTDIR=$(cd "$OUTDIR" && pwd)
WORK=$(cd "$WORK" && pwd)

export LC_ALL=C
export TMPDIR="$WORK/tmp"
export PYTHONPATH="$TOP/system/apex/apexer:$WORKROOT/py${PYTHONPATH:+:$PYTHONPATH}"

HAS_NODE_AUDIT=0
if command -v node >/dev/null 2>&1 && [[ -f "$AUDIT_JS" ]]; then
  HAS_NODE_AUDIT=1
fi

hash_release_file() {
  local rel=$1
  (cd "$OUTDIR" && sha256sum "$rel" > "$WORK/sums/$rel.sha256")
}

pad_vbmeta() {
  python3 - "$1" "$2" <<'PY'
import sys
src, dst = sys.argv[1:]
data = open(src, 'rb').read()
if len(data) > 65536:
    raise SystemExit(f'package_v10: image exceeds 65536 bytes: {src}')
open(dst, 'wb').write(data + b'\0' * (65536 - len(data)))
PY
}

PRODUCT_IMG=$(find_part_img product)
SYSTEM_IMG=$(find_part_img system)
SYSTEM_EXT_IMG=$(find_part_img system_ext)
VENDOR_IMG=$(find_part_img vendor)
ODM_IMG=$(find_part_img odm)
VENDOR_DLKM_IMG=$(find_part_img vendor_dlkm)
SYSTEM_DLKM_IMG=$(find_part_img system_dlkm)

printf '%s\n' '== 1. Sign common vbmeta_system =='
python3 "$AVB" make_vbmeta_image \
  --output "$WORK/vbmeta_system.raw.img" \
  --key "$KEYDIR/testkey_rsa2048.pem" --algorithm SHA256_RSA2048 \
  --rollback_index "$FLOOR" --flags 0 \
  --include_descriptors_from_image "$PRODUCT_IMG" \
  --include_descriptors_from_image "$SYSTEM_IMG" \
  --include_descriptors_from_image "$SYSTEM_EXT_IMG" \
  --include_descriptors_from_image "$BUNDLE/files/pvmfw.img"
pad_vbmeta "$WORK/vbmeta_system.raw.img" "$WORK/vbmeta_system.img"

EXTRA_PIDS=()
if (( DO_EXTRAS )); then
  (
    cp -f "$IMG/recovery.img" "$OUTDIR/recovery.img"
    hash_release_file "recovery.img"
  ) &
  EXTRA_PIDS+=($!)
  EXTRA_PIDS+=($!)
fi

SAME_FS_TF=0
if [[ "$(stat -c %d "$TF")" == "$(stat -c %d "$WORK")" ]]; then
  SAME_FS_TF=1
fi
BASE_VARIANT="${VARIANTS[0]}"

prepare_minimal_splice_tf() {
  local dst=$1
  mkdir -p "$dst/IMAGES"
  cp -a "$TF/META" "$dst/META"
  [[ -d "$TF/OTA" ]] && cp -a "$TF/OTA" "$dst/OTA"
  local prop
  for prop in "$TF"/*/build.prop "$TF"/*/etc/build.prop; do
    [[ -f "$prop" ]] || continue
    local rel=${prop#"$TF/"}
    mkdir -p "$dst/$(dirname "$rel")"
    cp -a "$prop" "$dst/$rel"
  done
}

prepare_variant_boot() {
  local variant=$1
  local vdir="$WORK/$variant"
  local vtf="$WORK/target_files_$variant"
  local vverify="$vdir/verify_imgs"
  printf '== 2.%s Prepare & audit %s init_boot & vbmeta ==\n' "$variant" "$variant"
  mkdir -p "$vdir" "$vverify"
  cp -f "$IMG/init_boot.img" "$vdir/init_boot_orig.img"
  python3 "$AVB" info_image --image "$vdir/init_boot_orig.img" > "$vdir/orig_init_boot_info.txt"

  if [[ "$variant" == sukisu ]]; then
    "$WORK/ksud" boot-patch \
      -b "$vdir/init_boot_orig.img" \
      -i "$BUNDLE/files/ksuinit-aarch64" \
      -m "$BUNDLE/files/android14-6.1_kernelsu.ko" \
      --force-feature selinux_hide=1 \
      -o "$vdir"
    shopt -s nullglob
    local matches=("$vdir"/kernelsu_patched_*.img)
    shopt -u nullglob
    [[ "${#matches[@]}" -eq 1 ]] || fail "expected one SukiSU patched image in $vdir"
    cp -f "${matches[0]}" "$vdir/init_boot.img"
    python3 "$MARK_BUNDLED_PY" "$vdir/init_boot.img" "$BIN/unpack_bootimg" "$BIN/mkbootimg" "$BIN/lz4"
  else
    cp -f "$vdir/init_boot_orig.img" "$vdir/init_boot.img"
  fi

  python3 "$AVB" erase_footer --image "$vdir/init_boot.img" 2>/dev/null || true
  python3 - "$vdir/orig_init_boot_info.txt" "$vdir/footer_args.txt" <<'PY'
import re, sys
text = open(sys.argv[1], encoding='utf-8').read()
props = re.findall(r"Prop:\s+(\S+)\s+->\s+'([^']*)'", text)
if not any(k.startswith('com.android.build.init_boot.') for k, _ in props):
    raise SystemExit('package_v10: orig init_boot missing com.android.build.init_boot.* properties')
args = []
for key, value in props:
    args.extend(('--prop', f'{key}:{value}'))
match = re.search(r'Salt:\s+([0-9a-fA-F]+)', text)
if match:
    args.extend(('--salt', match.group(1)))
with open(sys.argv[2], 'w', encoding='utf-8', newline='\n') as f:
    if args:
        f.write('\n'.join(args) + '\n')
PY
  mapfile -t FOOTER_ARGS < "$vdir/footer_args.txt"
  python3 "$AVB" add_hash_footer \
    --image "$vdir/init_boot.img" \
    --partition_size 8388608 --partition_name init_boot \
    --hash_algorithm sha256 --algorithm NONE --rollback_index "$FLOOR" \
    "${FOOTER_ARGS[@]}"
  [[ "$(stat -c %s "$vdir/init_boot.img")" == 8388608 ]] || fail "bad $variant init_boot size"

  python3 "$AVB" make_vbmeta_image \
    --output "$vdir/vbmeta.raw.img" \
    --key "$KEYDIR/testkey_rsa4096.pem" --algorithm SHA256_RSA4096 \
    --rollback_index "$FLOOR" --flags 0 \
    --include_descriptors_from_image "$vdir/init_boot.img" \
    --include_descriptors_from_image "$IMG/dtbo.img" \
    --include_descriptors_from_image "$IMG/vendor_boot.img" \
    --include_descriptors_from_image "$VENDOR_IMG" \
    --include_descriptors_from_image "$ODM_IMG" \
    --include_descriptors_from_image "$VENDOR_DLKM_IMG" \
    --include_descriptors_from_image "$SYSTEM_DLKM_IMG" \
    --chain_partition "boot:3:$BUNDLE/files/k4096.avbpubkey" \
    --chain_partition "recovery:1:$BUNDLE/files/k4096.avbpubkey" \
    --chain_partition "vbmeta_system:2:$BUNDLE/files/k2048.avbpubkey"
  pad_vbmeta "$vdir/vbmeta.raw.img" "$vdir/vbmeta.img"

  # Unconditional full-chain AVB verification (covers both rec and 9008 modes).
  local img_link p
  for img_link in boot dtbo vendor_boot recovery; do
    ln -sf "$IMG/$img_link.img" "$vverify/$img_link.img"
  done
  for p in system system_ext product vendor odm vendor_dlkm system_dlkm; do
    ln -sf "$(find_part_img "$p")" "$vverify/$p.img"
  done
  ln -sf "$BUNDLE/files/pvmfw.img" "$vverify/pvmfw.img"
  ln -sf "$WORK/vbmeta_system.img" "$vverify/vbmeta_system.img"
  ln -sf "$vdir/init_boot.img" "$vverify/init_boot.img"
  ln -sf "$vdir/vbmeta.img" "$vverify/vbmeta.img"

  if (( HAS_NODE_AUDIT )); then
    node "$AUDIT_JS" \
      --dir "$vverify" --avbtool "$AVB" \
      --floor-profile 184 \
      --expect-pubkey-top "$EXPECT_PUBKEY_TOP" \
      --expect-pubkey-system "$EXPECT_PUBKEY_SYS" \
      --deep > "$vdir/verify_full.txt" 2>&1 \
      || { cat "$vdir/verify_full.txt" >&2; fail "avb-audit failed for $variant"; }
  else
    python3 "$AVB" verify_image --image "$vverify/vbmeta.img" \
      --follow_chain_partitions > "$vdir/verify_full.txt" 2>&1 \
      || { cat "$vdir/verify_full.txt" >&2; fail "avbtool verify_image failed for $variant"; }
  fi

  if (( DO_REC )); then
    if (( SAME_FS_TF )); then
      cp -al "$TF" "$vtf"
    elif [[ "$VARIANT_MODE" == all && "$variant" != "$BASE_VARIANT" ]]; then
      prepare_minimal_splice_tf "$vtf"
    else
      cp -a "$TF" "$vtf"
    fi
    cp --remove-destination -f "$BUNDLE/files/pvmfw.img" "$vtf/IMAGES/pvmfw.img"
    cp --remove-destination -f "$WORK/vbmeta_system.img" "$vtf/IMAGES/vbmeta_system.img"
    cp --remove-destination -f "$vdir/init_boot.img" "$vtf/IMAGES/init_boot.img"
    cp --remove-destination -f "$vdir/vbmeta.img" "$vtf/IMAGES/vbmeta.img"
  fi
}

BOOT_PIDS=()
for variant in "${VARIANTS[@]}"; do
  prepare_variant_boot "$variant" &
  BOOT_PIDS+=($!)
done
for pid in "${BOOT_PIDS[@]}"; do
  wait "$pid" || fail "prepare_variant_boot failed"
done

COMMON_STAGE="$WORK/common_stage"
sync_pkgbase_to_stage() {
  local pkg_dev work_dev cache_dir stamp_file cur_stamp tmp_cache
  pkg_dev=$(stat -c %d "$PKGBASE")
  work_dev=$(stat -c %d "$WORK")
  if [[ "$pkg_dev" == "$work_dev" ]]; then
    cp -al "$PKGBASE/." "$COMMON_STAGE/"
    return
  fi
  # Cache cross-filesystem PKGBASE (e.g. WSL /mnt/c 9P) once on local ext4 for fast hardlinks.
  cache_dir="$WORKROOT/pkgbase_cache"
  stamp_file="$cache_dir/.pkgbase_stamp"
  cur_stamp=$(python3 - "$PKGBASE" <<'PY'
import os, sys
root = os.path.realpath(sys.argv[1])
count = total = 0
max_mt = 0
for dp, _, fns in os.walk(root):
    for fn in fns:
        st = os.stat(os.path.join(dp, fn))
        count += 1
        total += st.st_size
        if st.st_mtime_ns > max_mt:
            max_mt = st.st_mtime_ns
print(f'{root}|{count}|{total}|{max_mt}')
PY
  )
  if [[ ! -f "$stamp_file" ]] || [[ "$(cat "$stamp_file" 2>/dev/null || true)" != "$cur_stamp" ]]; then
    tmp_cache="${cache_dir}.tmp.$$"
    rm -rf -- "$tmp_cache"
    mkdir -p "$tmp_cache"
    cp -a "$PKGBASE/." "$tmp_cache/"
    printf '%s\n' "$cur_stamp" > "$tmp_cache/.pkgbase_stamp"
    rm -rf -- "$cache_dir"
    mv "$tmp_cache" "$cache_dir"
  fi
  if [[ "$(stat -c %d "$cache_dir")" == "$work_dev" ]]; then
    cp -al "$cache_dir/." "$COMMON_STAGE/"
  else
    cp -a "$cache_dir/." "$COMMON_STAGE/"
  fi
  rm -f "$COMMON_STAGE/.pkgbase_stamp"
}

prep_raw_one() {
  local p=$1
  local src
  src=$(find_part_img "$p")
  if file "$src" | grep -q 'Android sparse image'; then
    "$BIN/simg2img" "$src" "$WORK/raw/$p.img"
  elif [[ "$(stat -c %d "$src")" == "$(stat -c %d "$WORK/raw")" ]]; then
    cp -lf "$src" "$WORK/raw/$p.img"
  else
    cp -f "$src" "$WORK/raw/$p.img"
  fi
}

build_common_9008_base() {
  printf '%s\n' '== 3. Unpack raw logical partitions, build Virtual A/B super, and hash common base =='
  mkdir -p "$WORK/raw" "$COMMON_STAGE"

  sync_pkgbase_to_stage &
  local cp_base_pid=$!

  local raw_pids=() p size name n
  for p in system system_ext product vendor odm vendor_dlkm system_dlkm; do
    prep_raw_one "$p" &
    raw_pids+=($!)
  done
  for p in "${raw_pids[@]}"; do
    wait "$p" || fail "failed preparing raw logical partition image"
  done

  local LPMAKE_ARGS=(
    -d 13958643712 -m 65536 -s 3 --virtual-ab --super-name super
    --alignment 1048576 --block-size 4096
    -g qti_dynamic_partitions_a:13954449408
    -g qti_dynamic_partitions_b:13954449408
  )
  for p in system system_ext product vendor odm vendor_dlkm system_dlkm; do
    size=$(stat -c %s "$WORK/raw/$p.img")
    LPMAKE_ARGS+=(
      -p "${p}_a:readonly:${size}:qti_dynamic_partitions_a"
      -i "${p}_a=$WORK/raw/$p.img"
      -p "${p}_b:readonly:0:qti_dynamic_partitions_b"
    )
  done

  "$BIN/lpmake" "${LPMAKE_ARGS[@]}" -o "$WORK/super.img"
  [[ "$(stat -c %s "$WORK/super.img")" == 13958643712 ]] || fail "unexpected super.img size"
  python3 - "$WORK/super.img" <<'PY'
import struct, sys
p = sys.argv[1]
with open(p, 'rb') as f:
    f.seek(12288)
    hdr = f.read(256)
    magic, _maj, _min, hdr_sz = struct.unpack_from('<IHHI', hdr, 0)
    if magic != 0x414c5030:
        raise SystemExit(f'package_v10: bad LP metadata magic in super.img: {hex(magic)}')
    bd_off, bd_num, bd_ent = struct.unpack_from('<III', hdr, 116)
    if bd_num < 1:
        raise SystemExit('package_v10: super.img LP metadata has no block devices')
    f.seek(12288 + hdr_sz + bd_off)
    bd = f.read(bd_ent)
    _first_sec, _align, _align_off, bd_size = struct.unpack_from('<QIIQ', bd, 0)
    bd_name = bd[24:60].split(b'\x00', 1)[0].decode('ascii', 'replace')
    if bd_name != 'super' or bd_size != 13958643712:
        raise SystemExit(f'package_v10: invalid super LP block_device: name={bd_name!r}, size={bd_size}')
PY
  # Hash the complete raw image before splitting, independent of the four part hashes.
  sha256sum < "$WORK/super.img" | cut -d ' ' -f1 > "$WORK/super.img.sha256"
  split -b 3489660928 -d --numeric-suffixes=1 -a 1 --additional-suffix=.img \
    "$WORK/super.img" "$WORK/super_p"
  rm -f "$WORK/super.img"
  for n in 1 2 3 4; do
    [[ "$(stat -c %s "$WORK/super_p$n.img")" == 3489660928 ]] || fail "bad super_p$n.img size"
  done

  wait "$cp_base_pid" || fail "failed preparing pkgbase template"

  mv -f "$WORK/super.img.sha256" "$COMMON_STAGE/image/super.img.sha256"

  for name in boot dtbo vendor_boot recovery; do
    cp --remove-destination -f "$IMG/$name.img" "$COMMON_STAGE/image/$name.img"
  done
  cp --remove-destination -f "$BUNDLE/files/pvmfw.img" "$COMMON_STAGE/image/pvmfw.img"
  cp --remove-destination -f "$WORK/vbmeta_system.img" "$COMMON_STAGE/image/vbmeta_system.img"
  for n in 1 2 3 4; do
    mv -f "$WORK/super_p$n.img" "$COMMON_STAGE/image/super_p$n.img"
  done

  local COMMON_SUM_FILES=(
    boot.img dtbo.img lenovocust.img lenovoraw.img
    metadata_1.img metadata_2.img metadata_3.img metadata_4.img metadata_5.img metadata_6.img metadata_7.img
    pvmfw.img recovery.img super.img.sha256 super_p1.img super_p2.img super_p3.img super_p4.img
    vbmeta_system.img vendor_boot.img
  )
  (cd "$COMMON_STAGE/image" && sha256sum "${COMMON_SUM_FILES[@]}" > "$WORK/common_sums.txt")
}

COMMON_BASE_PID=""
if (( DO_9008 )); then
  build_common_9008_base &
  COMMON_BASE_PID=$!
fi

BASE_OTA_PID=""
BASE_OTA_REL="crDroid12_kirby_rec_${VERSION}_${BASE_VARIANT}_Unofficial.zip"
BASE_OTA_ZIP="$OUTDIR/$BASE_OTA_REL"
if (( DO_REC )); then
  printf '== 4.%s Build full OTA (%s, compress=%s) ==\n' "$BASE_VARIANT" "$BASE_VARIANT" "$OTATOOLS_MODE"
  python3 "$OTA_FROM_TARGET_FILES" \
    --verbose --path "$OTATOOLS_PATH" --backup=false \
    -k "$TOP/build/make/target/product/security/testkey" \
    --output_metadata_path "$WORK/$BASE_VARIANT/ota_metadata" \
    "$WORK/target_files_$BASE_VARIANT" "$BASE_OTA_ZIP" &
  BASE_OTA_PID=$!
fi

if [[ -n "$COMMON_BASE_PID" ]]; then
  wait "$COMMON_BASE_PID" || fail "build_common_9008_base failed"
fi
if [[ -n "$BASE_OTA_PID" ]]; then
  wait "$BASE_OTA_PID" || fail "base ota_from_target_files failed"
fi

# After base OTA finishes, hash it immediately in parallel with OTA splicing and 9008 zipping.
FINAL_PIDS=()

if (( DO_REC )); then
  hash_release_file "$BASE_OTA_REL" &
  FINAL_PIDS+=($!)
fi

if (( DO_REC )) && [[ "$VARIANT_MODE" == all ]]; then
  SUKISU_OTA_REL="crDroid12_kirby_rec_${VERSION}_sukisu_Unofficial.zip"
  printf '%s\n' '== 5. Splice sukisu OTA (streaming single-pass payload signing) =='
  (
    python3 "$SPLICE_PY" \
      --top "$TOP" \
      --host-path "$OTATOOLS_PATH" \
      --base-ota "$BASE_OTA_ZIP" \
      --target-files "$WORK/target_files_sukisu" \
      --replace-partitions init_boot,vbmeta \
      --key "$TOP/build/make/target/product/security/testkey" \
      --output "$OUTDIR/$SUKISU_OTA_REL" \
      --output-metadata-path "$WORK/sukisu/ota_metadata" \
      --tmp-dir "$WORK/tmp"
    hash_release_file "$SUKISU_OTA_REL"
  ) &
  FINAL_PIDS+=($!)
fi

package_9008_variant() {
  local variant=$1
  local jobs=$2
  local vdir="$WORK/$variant"
  local stage="$WORK/stage_$variant"
  local out_rel="crDroid12_kirby_9008_fastboot_${VERSION}_${variant}_Unofficial.zip"
  printf '== 6.%s Pack 9008/fastboot zip (%s) ==\n' "$variant" "$variant"
  cp -al "$COMMON_STAGE" "$stage"
  rm -f "$stage/image/rawprogram4_kirby_sukisu.xml"
  cp --remove-destination -f "$vdir/init_boot.img" "$stage/image/init_boot.img"
  cp --remove-destination -f "$vdir/vbmeta.img" "$stage/image/vbmeta.img"
  (
    cd "$stage/image"
    {
      cat "$WORK/common_sums.txt"
      sha256sum init_boot.img vbmeta.img
    } | LC_ALL=C sort -k2 > SHA256SUMS.txt
  )
  "$BIN/soong_zip" -L 1 -parallel "$jobs" \
    -o "$OUTDIR/$out_rel" \
    -C "$stage" -D "$stage"
  hash_release_file "$out_rel"
}

package_9008_combined() {
  local jobs=$1
  local stage="$WORK/stage_2in1"
  local out_rel="crDroid12_kirby_9008_fastboot_${VERSION}_Unofficial.zip"
  printf '%s\n' '== 6. Pack 2-in-1 9008/fastboot zip (no_ksu + sukisu) =='
  cp -al "$COMMON_STAGE" "$stage"
  cp --remove-destination -f "$WORK/no_ksu/init_boot.img" "$stage/image/init_boot.img"
  cp --remove-destination -f "$WORK/no_ksu/vbmeta.img" "$stage/image/vbmeta.img"
  cp --remove-destination -f "$WORK/sukisu/init_boot.img" "$stage/image/init_boot_sukisu.img"
  cp --remove-destination -f "$WORK/sukisu/vbmeta.img" "$stage/image/vbmeta_sukisu.img"
  (
    cd "$stage/image"
    {
      cat "$WORK/common_sums.txt"
      sha256sum init_boot.img vbmeta.img init_boot_sukisu.img vbmeta_sukisu.img
    } | LC_ALL=C sort -k2 > SHA256SUMS.txt
  )
  "$BIN/soong_zip" -L 1 -parallel "$jobs" \
    -o "$OUTDIR/$out_rel" \
    -C "$stage" -D "$stage"
  hash_release_file "$out_rel"
}

if (( DO_9008 )); then
  AVAIL_ZIP_CPU=$NPROC
  if (( DO_REC )) && [[ "$VARIANT_MODE" == all ]] && (( NPROC > 4 )); then
    AVAIL_ZIP_CPU=$(( NPROC - 2 ))
  fi
  if [[ "$VARIANT_MODE" == all ]]; then
    package_9008_combined "$AVAIL_ZIP_CPU" &
    FINAL_PIDS+=($!)
  else
    for variant in "${VARIANTS[@]}"; do
      package_9008_variant "$variant" "$AVAIL_ZIP_CPU" &
      FINAL_PIDS+=($!)
    done
  fi
fi

for pid in "${FINAL_PIDS[@]}"; do
  wait "$pid" || fail "final OTA splice, 9008 zip, or hash step failed"
done
for pid in "${EXTRA_PIDS[@]}"; do
  wait "$pid" || fail "extras step failed"
done

RELEASE_FILES=()
if (( DO_EXTRAS )); then
  RELEASE_FILES+=(recovery.img)
fi
for variant in "${VARIANTS[@]}"; do
  (( DO_REC )) && RELEASE_FILES+=("crDroid12_kirby_rec_${VERSION}_${variant}_Unofficial.zip")
done
if (( DO_9008 )); then
  if [[ "$VARIANT_MODE" == all ]]; then
    RELEASE_FILES+=("crDroid12_kirby_9008_fastboot_${VERSION}_Unofficial.zip")
  else
    for variant in "${VARIANTS[@]}"; do
      RELEASE_FILES+=("crDroid12_kirby_9008_fastboot_${VERSION}_${variant}_Unofficial.zip")
    done
  fi
fi
: > "$OUTDIR/SHA256SUMS.txt"
for rel in "${RELEASE_FILES[@]}"; do
  cat "$WORK/sums/$rel.sha256" >> "$OUTDIR/SHA256SUMS.txt"
done

printf '\nPackaging completed: %s\n' "$OUTDIR"
if (( KEEP_WORK )); then
  printf 'Intermediate files retained for diagnosis (--keep-work): %s\n' "$WORK"
else
  if [[ -n "$WORK" && "$WORK" != "/" && "$WORK" != "$OUTDIR" ]]; then
    rm -rf -- "$WORK"
    printf 'Cleaned intermediate work directory: %s\n' "$WORK"
  fi
fi
if (( HAS_NODE_AUDIT )); then
  printf 'AVB full-chain audit (avb-audit.js --floor-profile 184 --deep) passed for all variants.\n'
else
  printf 'AVB verify_image passed; run avb-audit.js --floor-profile 184 --deep if full key/floor report is needed.\n'
fi
