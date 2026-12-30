#!/usr/bin/env bash
# Apply the R14.1 increment to an exactly matched, clean source tree.
set -euo pipefail

HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

fail() {
  printf 'apply_R14.1: %s\n' "$*" >&2
  exit 1
}

verify_bundle() {
  command -v sha256sum >/dev/null 2>&1 || fail "sha256sum is required"
  (cd "$HERE" && sha256sum --check --quiet SHA256SUMS.txt) || fail "bundle checksum mismatch"
  python3 - "$HERE/manifest-pinned.xml" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
projects = [p for p in root.iter('project') if (p.get('path') or p.get('name'))]
non_sha = [(p.get('path') or p.get('name')) for p in projects
           if not re.fullmatch(r'[0-9a-f]{40}', p.get('revision', ''))]
if len(projects) != 1185 or non_sha:
    raise SystemExit(f'apply_R14.1: invalid manifest: projects={len(projects)}, non_sha={non_sha[:10]}')
print('bundle: checksums passed; manifest has 1185 fully pinned projects')
PY
}

if [[ "${1:-}" == "--self-check" ]]; then
  verify_bundle
  exit 0
fi

TOP=${1:-$HOME/crdroid12}
[[ -d "$TOP" ]] || fail "source tree does not exist: $TOP"
TOP=$(cd "$TOP" && pwd)

verify_bundle

printf '%s\n' '== 1. Verify every pinned project =='
python3 - "$TOP" "$HERE/manifest-pinned.xml" <<'PY'
import concurrent.futures, os, subprocess, sys
import xml.etree.ElementTree as ET
top, manifest = sys.argv[1:]
root = ET.parse(manifest).getroot()
want = {}
for p in root.iter('project'):
    path = p.get('path') or p.get('name')
    if path:
        want[path] = p.get('revision', '')

def check(item):
    path, expected = item
    full = os.path.join(top, path)
    r = subprocess.run(['git', '-C', full, 'rev-parse', 'HEAD'],
                       capture_output=True, text=True)
    actual = r.stdout.strip() if r.returncode == 0 else 'missing'
    return path, expected, actual

bad = []
with concurrent.futures.ThreadPoolExecutor(max_workers=16) as pool:
    for path, expected, actual in pool.map(check, sorted(want.items())):
        if actual != expected:
            bad.append((path, expected, actual))
if bad:
    for path, expected, actual in bad[:40]:
        print(f'  {path}: expected {expected}, got {actual}', file=sys.stderr)
    raise SystemExit(f'apply_R14.1: {len(bad)} of {len(want)} projects do not match R14.1')
print(f'manifest: all {len(want)} projects match R14.1')
PY

cd "$TOP"

need_clean() {
  local p=$1
  [[ -d "$p" ]] || fail "missing repository: $p"
  if [[ -n "$(git -C "$p" status --porcelain)" ]]; then
    git -C "$p" status --short >&2
    fail "repository is not clean: $p"
  fi
}

need_clean device/lenovo/kirby
need_clean vendor/lenovo/kirby
while IFS=$'\t' read -r p f; do
  [[ -n "${p:-}" ]] || continue
  need_clean "$p"
done < "$HERE/patches/projects/INDEX.tsv"

need() {
  local p=$1 want=$2 got
  got=$(git -C "$p" rev-parse HEAD 2>/dev/null || printf missing)
  [[ "$got" == "$want" ]] || fail "$p is $got, expected $want"
  printf 'ok  %s @ %s\n' "$p" "${want:0:8}"
}

need device/lenovo/kirby 9b2984dbec3a8486df283a0143deeabdb199620a
need vendor/lenovo/kirby cad070d14a40506ad135547f9f29f205bd9b65b5

printf '%s\n' '== 2. Check every patch before modifying files =='
git -C device/lenovo/kirby apply --check --binary "$HERE/patches/device-lenovo-kirby.patch"
git -C vendor/lenovo/kirby apply --check --binary "$HERE/patches/vendor-lenovo-kirby.patch"
while IFS=$'\t' read -r p f; do
  [[ -n "${p:-}" ]] || continue
  git -C "$p" apply --check --binary "$HERE/$f" || fail "patch preflight failed: $p"
done < "$HERE/patches/projects/INDEX.tsv"

while IFS= read -r -d '' f; do
  rel=${f#./}
  [[ ! -e "$TOP/$rel" ]] || fail "refusing to overwrite existing path: $rel"
done < <(cd "$HERE/patches/untracked" && find . -type f -print0)

printf '%s\n' '== 3. Apply device, vendor and project patches =='
git -C device/lenovo/kirby apply --binary "$HERE/patches/device-lenovo-kirby.patch"
git -C vendor/lenovo/kirby apply --binary "$HERE/patches/vendor-lenovo-kirby.patch"
while IFS=$'\t' read -r p f; do
  [[ -n "${p:-}" ]] || continue
  git -C "$p" apply --binary "$HERE/$f"
  printf 'applied %s\n' "$p"
done < "$HERE/patches/projects/INDEX.tsv"

printf '%s\n' '== 4. Install tracked-source additions =='
while IFS= read -r -d '' f; do
  rel=${f#./}
  mkdir -p "$TOP/$(dirname "$rel")"
  cp -f "$HERE/patches/untracked/$rel" "$TOP/$rel"
  printf 'copied %s\n' "$rel"
done < <(cd "$HERE/patches/untracked" && find . -type f -print0)

printf '%s\n' '== 5. Install build and packaging assets =='
install -d "$TOP/kernel/prebuilts"
WORKROOT="$TOP/_work"
install -d "$WORKROOT/py" "$WORKROOT/184_assets" \
  "$WORKROOT/final_pkg" "$WORKROOT/lkm_work"
install -m 0644 "$HERE/files/msm_uapi_headers.tar.gz" \
  "$TOP/kernel/prebuilts/msm_uapi_headers.tar.gz"
for name in apex_manifest_pb2.py apex_blocklist_pb2.py apex_build_info_pb2.py; do
  install -m 0644 "$HERE/files/$name" "$WORKROOT/py/$name"
done
install -m 0644 "$HERE/files/pvmfw.img" "$WORKROOT/184_assets/pvmfw.img"
install -m 0644 "$HERE/files/k2048.avbpubkey" "$WORKROOT/final_pkg/k2048.avbpubkey"
install -m 0644 "$HERE/files/k4096.avbpubkey" "$WORKROOT/final_pkg/k4096.avbpubkey"
install -m 0755 "$HERE/files/ksud" "$WORKROOT/lkm_work/ksud"
install -m 0644 "$HERE/files/ksuinit-aarch64" "$WORKROOT/lkm_work/ksuinit-aarch64"
install -m 0644 "$HERE/files/android14-6.1_kernelsu.ko" \
  "$WORKROOT/lkm_work/android14-6.1_kernelsu.ko"

printf '%s\n' '== 6. Complete =='
printf 'Source and assets are ready under %s\n' "$TOP"
printf 'Next: bash <skill>/scripts/build_v10.sh %s\n' "$TOP"
