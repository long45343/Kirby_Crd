#!/usr/bin/env bash
# Create a clean crDroid 16 tree from the bundled R14.1 pinned manifest.
set -euo pipefail

DRY_RUN=0
if [[ "${1:-}" == "--dry-run" ]]; then
  DRY_RUN=1
  shift
fi

REPO_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
TOP=${1:-$HOME/crdroid12}
BUNDLE=${2:-$REPO_ROOT/.local/srcbundle_R14.1_20261230}
JOBS=${JOBS:-$(nproc)}

fail() {
  printf 'prepare_v10: %s\n' "$*" >&2
  exit 1
}

export PATH="$HOME/bin:$PATH"
[[ -f "$BUNDLE/manifest-pinned.xml" ]] || fail "missing $BUNDLE/manifest-pinned.xml"
[[ -x "$BUNDLE/apply.sh" || -f "$BUNDLE/apply.sh" ]] || fail "missing $BUNDLE/apply.sh"
command -v git >/dev/null 2>&1 || fail "git is required"
command -v python3 >/dev/null 2>&1 || fail "python3 is required"
command -v repo >/dev/null 2>&1 || fail "repo is required; install it into ~/bin and add ~/bin to PATH"

python3 - "$BUNDLE/manifest-pinned.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET
path = sys.argv[1]
root = ET.parse(path).getroot()
projects = [p for p in root.iter('project') if (p.get('path') or p.get('name'))]
non_sha = [p.get('path') or p.get('name') for p in projects
           if not __import__('re').fullmatch(r'[0-9a-f]{40}', p.get('revision', ''))]
if len(projects) != 1185 or non_sha:
    raise SystemExit(f'invalid R14.1 manifest: projects={len(projects)}, non_sha={non_sha[:10]}')
print('R14.1 manifest: 1185 projects, all revisions are full commit IDs')
PY

bash "$BUNDLE/apply.sh" --self-check

if (( DRY_RUN )); then
  printf 'dry run: would initialize %s from the local pinned manifest and sync with -j%s\n' "$TOP" "$JOBS"
  printf 'dry run: would apply %s after all 1185 revisions match\n' "$BUNDLE/apply.sh"
  exit 0
fi

python3 - "$TOP" <<'PY'
import os, sys
p = os.path.abspath(os.path.expanduser(sys.argv[1]))
if os.path.isdir(p) and os.listdir(p):
    raise SystemExit(f'prepare_v10: target directory is not empty: {p}')
if os.path.exists(p) and not os.path.isdir(p):
    raise SystemExit(f'prepare_v10: target is not a directory: {p}')
PY

mkdir -p "$TOP"
TOP=$(cd "$TOP" && pwd)
MANIFEST_REPO="$TOP/.r13-manifest"
mkdir -p "$MANIFEST_REPO"

python3 - "$BUNDLE/manifest-pinned.xml" "$MANIFEST_REPO/default.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET
src, dst = sys.argv[1:]
tree = ET.parse(src)
root = tree.getroot()
# The original manifest resolves '..' against its hosted manifest repository.
# A local file-based manifest must use an absolute GitHub fetch URL instead.
for remote in root.iter('remote'):
    if remote.get('name') == 'github' and remote.get('fetch') == '..':
        remote.set('fetch', 'https://github.com')
ET.indent(tree, space='  ')
tree.write(dst, encoding='utf-8', xml_declaration=True)
PY

git init -q -b R14.1 "$MANIFEST_REPO"
git -C "$MANIFEST_REPO" add default.xml
git -C "$MANIFEST_REPO" -c user.name='kirby-R14.1' -c user.email='kirby-R14.1@localhost' \
  commit -q -m 'Pin crDroid Kirby R14.1 sources'
MANIFEST_URI=$(python3 - "$MANIFEST_REPO" <<'PY'
import pathlib, sys
print(pathlib.Path(sys.argv[1]).resolve().as_uri())
PY
)

cd "$TOP"
repo init -u "$MANIFEST_URI" -b R14.1 --git-lfs
repo sync -c -j"$JOBS" --no-tags --no-clone-bundle --fail-fast

bash "$BUNDLE/apply.sh" "$TOP"
printf '\nR14.1 source preparation completed: %s\n' "$TOP"
printf 'Next: bash %s/scripts/build_v10.sh %s\n' "$REPO_ROOT" "$TOP"
