#!/usr/bin/env bash
# Rebuild the complete upstream Termux package build order for BODIX's own
# Android application identity, then create one architecture's APT index.
set -Eeuo pipefail

ARCH="${1:-aarch64}"
OUT="${2:-$PWD/dist/bodix-apt}"
case "$ARCH" in aarch64|arm|i686|x86_64) ;; *) echo "Unsupported ABI: $ARCH" >&2; exit 2;; esac

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${TERMUX_WORKDIR:-$ROOT/.termux-packages-work-$ARCH}"
SRC="$WORK/src"
DEBS="$SRC/output-bodix-$ARCH"

mkdir -p "$WORK"
if [[ ! -d "$SRC/.git" ]]; then
  git clone --depth 1 https://github.com/termux/termux-packages.git "$SRC"
else
  git -C "$SRC" fetch --depth 1 origin master
  git -C "$SRC" reset --hard FETCH_HEAD
fi

python3 "$ROOT/scripts/configure-termux-fork.py" "$SRC/scripts/properties.sh"

# Root and X11 setup packages must point to BODIX, never upstream binaries.
if [[ -z "${BODIX_REPO_URL:-}" ]]; then
  if [[ -n "${GITHUB_REPOSITORY:-}" ]]; then
    OWNER="${GITHUB_REPOSITORY%%/*}"
    REPO_NAME="${GITHUB_REPOSITORY#*/}"
    BODIX_REPO_URL="https://${OWNER}.github.io/${REPO_NAME}/apt"
  else
    echo "Set BODIX_REPO_URL when running outside GitHub Actions." >&2
    exit 2
  fi
fi
export BODIX_REPO_URL
python3 - "$SRC/packages/root-repo/build.sh" "$SRC/packages/x11-repo/build.sh" <<'PY'
from pathlib import Path
import os, sys
url = os.environ["BODIX_REPO_URL"].rstrip("/")
replacements = {
    Path(sys.argv[1]): (
        'echo "deb https://packages-cf.termux.dev/apt/termux-root/ root stable"',
        f'echo "deb [signed-by=$TERMUX_PREFIX/etc/apt/trusted.gpg.d/bodix-archive-keyring.gpg] {url} root stable"',
    ),
    Path(sys.argv[2]): (
        'echo "deb https://packages-cf.termux.dev/apt/termux-x11/ x11 main"',
        f'echo "deb [signed-by=$TERMUX_PREFIX/etc/apt/trusted.gpg.d/bodix-archive-keyring.gpg] {url} x11 main"',
    ),
}
for path, (old, new) in replacements.items():
    if not path.is_file():
        raise SystemExit(f"Missing upstream channel setup recipe: {path}")
    data = path.read_text()
    if old not in data:
        raise SystemExit(f"Upstream channel URL changed; refusing to build unpatched recipe: {path}")
    path.write_text(data.replace(old, new, 1))
print(f"Patched root-repo and x11-repo to use {url}")
PY

# The official build system requires its reproducible Docker build image.
# Run the full dependency-resolved build order, not just a hand-picked list.
rm -rf "$DEBS"
mkdir -p "$DEBS"
cd "$SRC"
CONTAINER_TOPDIR="/home/builder/termux-packages/.bodix-build-$ARCH"
./scripts/run-docker.sh bash -lc \
  "BODIX_REPO_URL='$BODIX_REPO_URL' TERMUX_TOPDIR='$CONTAINER_TOPDIR' ./build-all.sh -a '$ARCH' -o '/home/builder/termux-packages/output-bodix-$ARCH'"

BUILD_ORDER="$SRC/.bodix-build-$ARCH/_buildall-$ARCH/buildorder.txt"
test -s "$BUILD_ORDER" || { echo "Termux build order was not produced: $BUILD_ORDER" >&2; exit 1; }
find "$DEBS" -maxdepth 1 -type f -name '*.deb' -print -quit | grep -q . || {
  echo "No .deb packages produced for $ARCH" >&2; exit 1;
}

# Keep upstream repository channels separate: packages -> main,
# root-packages -> root, x11-packages -> x11.
python3 - "$BUILD_ORDER" "$DEBS" "$OUT" "$ARCH" <<'PY'
from pathlib import Path
import shutil, subprocess, sys
order_file, deb_dir, out, arch = map(Path, sys.argv[1:])
channels = {}
for raw in order_file.read_text().splitlines():
    fields = raw.split(maxsplit=1)
    if len(fields) != 2:
        continue
    name, recipe_dir = fields
    normalized = recipe_dir.strip().lstrip("./")
    channel = "root" if normalized.startswith("root-packages/") else "x11" if normalized.startswith("x11-packages/") else "main"
    channels[name] = channel
count = {"main": 0, "root": 0, "x11": 0}
for deb in deb_dir.glob("*.deb"):
    package_name = deb.name.split("_", 1)[0]
    channel = channels.get(package_name, "main")
    target = out / "pool" / channel / str(arch)
    target.mkdir(parents=True, exist_ok=True)
    shutil.copy2(deb, target / deb.name)
    count[channel] += 1
if not sum(count.values()):
    raise SystemExit("No package files were copied into the repository")
for channel, component in (("main", "main"), ("root", "stable"), ("x11", "main")):
    package_dir = out / "pool" / channel / str(arch)
    package_dir.mkdir(parents=True, exist_ok=True)
    suite = "stable" if channel == "main" else channel
    index_dir = out / "dists" / suite / component / f"binary-{arch}"
    index_dir.mkdir(parents=True, exist_ok=True)
    with (index_dir / "Packages").open("w") as handle:
        subprocess.run(["apt-ftparchive", "packages", str(package_dir.relative_to(out))], cwd=out, check=True, stdout=handle)
    subprocess.run(["gzip", "-9", "-kf", str(index_dir / "Packages")], check=True)
print("Channel package counts:", count)
PY

python3 - "$OUT" "$ARCH" "$SRC" <<'PY'
from pathlib import Path
import json, subprocess, sys
out, arch, src = map(Path, sys.argv[1:])
commit = subprocess.check_output(["git", "-C", str(src), "rev-parse", "HEAD"], text=True).strip()
counts = {channel: len(list((out / "pool" / channel / str(arch)).glob("*.deb"))) for channel in ("main", "root", "x11")}
(out / f"build-info-{arch}.json").write_text(json.dumps({
    "product": "BODIX",
    "upstream": "https://github.com/termux/termux-packages",
    "upstream_commit": commit,
    "android_package": "com.bodix.terminal",
    "architecture": str(arch),
    "package_count_by_channel": counts,
    "package_count_total": sum(counts.values()),
}, indent=2) + "\n")
print(f"Built {sum(counts.values())} package files for {arch} from Termux commit {commit}")
PY
