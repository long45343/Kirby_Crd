#!/usr/bin/env bash
# Build the R14.1 user target-files package with a consistent host environment.
set -eo pipefail

REPO_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
TOP=${1:-$HOME/crdroid12}
if [[ -n "${2:-}" ]]; then
  JOBS="$2"
elif [[ -n "${JOBS:-}" ]]; then
  JOBS="$JOBS"
else
  NCPU=$(nproc)
  MEM_KB=$(awk '/^MemTotal:/ {print $2; exit}' /proc/meminfo 2>/dev/null || echo 0)
  if [[ "$MEM_KB" -gt 0 && "$MEM_KB" -lt 50331648 && "$NCPU" -gt 8 ]]; then
    JOBS=8
  else
    JOBS="$NCPU"
  fi
fi

fail() {
  printf 'build_v10: %s\n' "$*" >&2
  exit 1
}

[[ -f "$TOP/build/envsetup.sh" ]] || fail "not an Android source tree: $TOP"
TOP=$(cd "$TOP" && pwd)
WORKROOT="$TOP/_work"
LOG=${3:-$WORKROOT/logs/build_v10.log}
EXIT_FILE="$WORKROOT/logs/build_v10.exit"
mkdir -p "$(dirname "$LOG")" "$(dirname "$EXIT_FILE")"
[[ -n "$JOBS" && "$JOBS" =~ ^[1-9][0-9]*$ ]] || fail "invalid parallel job count: $JOBS"
for name in apex_manifest_pb2.py apex_blocklist_pb2.py apex_build_info_pb2.py; do
  [[ -f "$WORKROOT/py/$name" ]] || fail "missing $WORKROOT/py/$name; run apply.sh first"
done

cd "$TOP"

python3 - "$TOP/device/lenovo/kirby/BoardConfig.mk" <<'PY'
import re, sys
text = open(sys.argv[1], encoding='utf-8').read()
expected = {
    'BOARD_BOOTIMAGE_PARTITION_SIZE': 100663296,
    'BOARD_VENDOR_BOOTIMAGE_PARTITION_SIZE': 100663296,
    'BOARD_INIT_BOOT_IMAGE_PARTITION_SIZE': 8388608,
    'BOARD_DTBOIMG_PARTITION_SIZE': 25165824,
    'BOARD_RECOVERYIMAGE_PARTITION_SIZE': 104857600,
    'BOARD_SUPER_PARTITION_SIZE': 13958643712,
    'BOARD_QTI_DYNAMIC_PARTITIONS_SIZE': 13954449408,
    'BOARD_SYSTEMIMAGE_PARTITION_SIZE': 1258291200,
    'BOARD_SYSTEM_EXTIMAGE_PARTITION_SIZE': 1342177280,
    'BOARD_PRODUCTIMAGE_PARTITION_SIZE': 1610612736,
}
bad = []
for key, want in expected.items():
    match = re.search(rf'^\s*{re.escape(key)}\s*:=\s*([0-9]+)', text, re.M)
    got = int(match.group(1)) if match else None
    if got != want:
        bad.append((key, want, got))
if bad:
    for key, want, got in bad:
        print(f'build_v10: {key}: expected {want}, got {got}', file=sys.stderr)
    raise SystemExit(1)
for needle in (
    'KERNEL_LTO := thin',
    'BOOT_SECURITY_PATCH := 2026-11-05',
    'INIT_BOOT_SECURITY_PATCH := 2026-11-05',
    'VENDOR_SECURITY_PATCH := 2026-11-05',
    'rcutree.enable_rcu_lazy=1',
):
    if needle not in text:
        print(f'build_v10: BoardConfig.mk missing expected R14.1 setting: {needle}', file=sys.stderr)
        raise SystemExit(1)
print('BoardConfig: all R14.1 partition sizes and flags match')
PY

export LC_ALL=C
export PATH="$HOME/bin:$PATH"
export PYTHONPATH="$TOP/system/apex/apexer:$WORKROOT/py${PYTHONPATH:+:$PYTHONPATH}"
export CCACHE_DIR=${CCACHE_DIR:-$WORKROOT/ccache}
export CCACHE_MAXSIZE=${CCACHE_MAXSIZE:-40G}
export CCACHE_SLOPPINESS=${CCACHE_SLOPPINESS:-file_stat_matches}
mkdir -p "$CCACHE_DIR"
if command -v ccache >/dev/null 2>&1; then
  export USE_CCACHE=1
  export CCACHE_EXEC=$(command -v ccache)
else
  export USE_CCACHE=0
fi

source build/envsetup.sh
lunch lineage_kirby-bp4a-user

BUILD_TARGET=${BUILD_TARGET:-"target-files-dir otatools"}
read -r -a BUILD_TARGETS <<< "$BUILD_TARGET"
printf 'Building lineage_kirby-bp4a-user (%s) with -j%s; log: %s\n' "$BUILD_TARGET" "$JOBS" "$LOG"
set +e
set -o pipefail
mka "${BUILD_TARGETS[@]}" -j"$JOBS" 2>&1 | tee "$LOG"
rc=${PIPESTATUS[0]}
set -e
printf '%s\n' "$rc" > "$EXIT_FILE"
[[ "$rc" -eq 0 ]] || fail "mka ($BUILD_TARGET) failed with exit code $rc"

OUT="$TOP/out/target/product/kirby"
IMG="$OUT/obj/PACKAGING/target_files_intermediates/lineage_kirby-target_files/IMAGES"
HOST_BIN="$TOP/out/host/linux-x86/bin"
[[ -d "$IMG" ]] || fail "target-files IMAGES directory is missing"
for host_tool in lpmake simg2img soong_zip delta_generator; do
  [[ -x "$HOST_BIN/$host_tool" ]] || fail "expected otatools binary missing: $HOST_BIN/$host_tool"
done

for prop_line in \
  'ro.build.type=user' \
  'ro.debuggable=0' \
  'ro.product.locale=zh-CN' \
  'ro.build.version.security_patch=2026-11-05'; do
  grep -Fqx "$prop_line" "$OUT/system/build.prop" || fail "system/build.prop missing exact line: $prop_line"
  printf '%s\n' "$prop_line"
done
grep -Fqx 'ro.vendor.build.security_patch=2026-11-05' "$OUT/vendor/build.prop" \
  || fail "vendor/build.prop missing exact line: ro.vendor.build.security_patch=2026-11-05"
printf '%s\n' 'ro.vendor.build.security_patch=2026-11-05'

for kcfg_line in 'CONFIG_LTO_CLANG_THIN=y' '# CONFIG_UBSAN is not set' 'CONFIG_WQ_POWER_EFFICIENT_DEFAULT=y' 'CONFIG_DEFAULT_BBR=y' 'CONFIG_DEFAULT_FQ=y'; do
  grep -Fqx "$kcfg_line" "$OUT/obj/KERNEL_OBJ/.config" || fail "kernel .config missing: $kcfg_line"
done
KVER=$(grep -m1 '^Linux version 6\.1\.' <(strings "$OUT/obj/KERNEL_OBJ/vmlinux") || true)
[[ -n "$KVER" ]] || fail "could not read Linux 6.1 banner from vmlinux"
printf '%s\n' "$KVER"
if [[ "$KVER" == *"-dirty"* ]]; then
  fail "vmlinux UTS_RELEASE contains -dirty: $KVER"
fi
for path in \
  "$OUT/vendor/lib64/libllvm-qcom.so" \
  "$OUT/product/media/bootanimation.zip" \
  "$OUT/product/overlay/NetworkStackOverlayTB321FU.apk" \
  "$OUT/vendor/app/TimeService/TimeService.apk" \
  "$OUT/system_ext/etc/selinux/system_ext_sepolicy.cil"; do
  [[ -f "$path" ]] || fail "expected build output is missing: $path"
  stat -c '%n %s bytes' "$path"
done
if grep -q 'adbroot' "$OUT/system_ext/etc/selinux/system_ext_sepolicy.cil"; then
  fail "user build leaked adbroot into system_ext_sepolicy.cil"
fi

printf '\nBuild completed. Raw target files are intermediate output, not a flashable release.\n'
printf 'Next: bash %s/scripts/package_v10.sh %s\n' "$REPO_ROOT" "$TOP"
