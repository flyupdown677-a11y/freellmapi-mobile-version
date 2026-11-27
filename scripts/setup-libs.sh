#!/usr/bin/env bash
set -euo pipefail

PROJ_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
LIB_DIR="$PROJ_DIR/lib/arm64-v8a"

rm -rf "$LIB_DIR"
mkdir -p "$LIB_DIR"

echo "=== Copying and patching Node.js native libraries from $PREFIX ==="

if [[ ! -f "$PREFIX/bin/node" ]]; then
  echo "Error: node binary not found in $PREFIX/bin" >&2
  exit 1
fi

# Android PackageManager ONLY extracts files matching `lib*.so` from lib/<abi>/.
# Any library with a version suffix like `.so.3` or `.so.79` is silently ignored
# at install time. Rename versioned libraries to `lib*<ver>.so` and patch both
# DT_SONAME and DT_NEEDED plus RPATH='$ORIGIN' using patchelf.
cp "$PREFIX/bin/node" "$LIB_DIR/libnode.so"
cp "$PREFIX/lib/libz.so.1" "$LIB_DIR/libz1.so"
cp "$PREFIX/lib/libcares.so" "$LIB_DIR/libcares.so"
cp "$PREFIX/lib/libsqlite3.so" "$LIB_DIR/libsqlite3.so"
cp "$PREFIX/lib/libffi.so" "$LIB_DIR/libffi.so"
cp "$PREFIX/lib/libcrypto.so.3" "$LIB_DIR/libcrypto3.so"
cp "$PREFIX/lib/libssl.so.3" "$LIB_DIR/libssl3.so"
cp "$PREFIX/lib/libicui18n.so.79" "$LIB_DIR/libicui18n79.so"
cp "$PREFIX/lib/libicuuc.so.79" "$LIB_DIR/libicuuc79.so"
cp "$PREFIX/lib/libicudata.so.79" "$LIB_DIR/libicudata79.so"
cp "$PREFIX/lib/libc++_shared.so" "$LIB_DIR/libc++_shared.so"

chmod 755 "$LIB_DIR"/*.so

for f in "$LIB_DIR"/*.so; do
  patchelf --set-rpath '$ORIGIN' "$f"
done

patchelf --set-soname libz1.so "$LIB_DIR/libz1.so"
patchelf --set-soname libcrypto3.so "$LIB_DIR/libcrypto3.so"
patchelf --set-soname libssl3.so "$LIB_DIR/libssl3.so"
patchelf --set-soname libicui18n79.so "$LIB_DIR/libicui18n79.so"
patchelf --set-soname libicuuc79.so "$LIB_DIR/libicuuc79.so"
patchelf --set-soname libicudata79.so "$LIB_DIR/libicudata79.so"

for f in "$LIB_DIR"/*.so; do
  patchelf --replace-needed libz.so.1 libz1.so "$f"
  patchelf --replace-needed libcrypto.so.3 libcrypto3.so "$f"
  patchelf --replace-needed libssl.so.3 libssl3.so "$f"
  patchelf --replace-needed libicui18n.so.79 libicui18n79.so "$f"
  patchelf --replace-needed libicuuc.so.79 libicuuc79.so "$f"
  patchelf --replace-needed libicudata.so.79 libicudata79.so "$f"
done

echo "=== Scrubbing host-app hardcoded paths from native binaries ==="
python3 - "$LIB_DIR" << 'PY'
import glob, os, sys

lib_dir = sys.argv[1]
replacements = [
    (b"/data/data/ai.antigem/files/usr", b"/nonexistent/freellmapi_sandbox"),
    (b"/data/data/ai.antigem/files/home", b"/nonexistent/freellmapi_userhome"),
]
for old, new in replacements:
    assert len(old) == len(new), f"Length mismatch: {len(old)} != {len(new)}"

for path in sorted(glob.glob(os.path.join(lib_dir, "*.so"))):
    with open(path, "rb") as f:
        data = f.read()
    changed = False
    for old, new in replacements:
        if old in data:
            data = data.replace(old, new)
            changed = True
    assert b"antigem" not in data, f"Remaining antigem string in {path}"
    if changed:
        with open(path, "wb") as f:
            f.write(data)
        print(f"Scrubbed host paths from {os.path.basename(path)}")
PY

echo "=== Libraries successfully set up in $LIB_DIR ==="
ls -lh "$LIB_DIR"
