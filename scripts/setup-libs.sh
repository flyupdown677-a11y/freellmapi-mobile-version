#!/usr/bin/env bash
set -euo pipefail

PROJ_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
LIB_DIR="$PROJ_DIR/lib/arm64-v8a"

mkdir -p "$LIB_DIR"

echo "=== Copying Node.js binary and runtime libraries from $PREFIX ==="

if [[ ! -f "$PREFIX/bin/node" ]]; then
  echo "Error: node binary not found in $PREFIX/bin" >&2
  exit 1
fi

cp "$PREFIX/bin/node" "$LIB_DIR/libnode.so"
patchelf --set-rpath '$ORIGIN' "$LIB_DIR/libnode.so"

# Copy required dependencies
LIBS=(
  "libc++_shared.so"
  "libcares.so"
  "libcrypto.so.3"
  "libssl.so.3"
  "libsqlite3.so"
  "libsqlite3.so.0"
  "libffi.so"
  "libicui18n.so.79"
  "libicuuc.so.79"
  "libz.so.1"
)

for lib in "${LIBS[@]}"; do
  if [[ -f "$PREFIX/lib/$lib" ]]; then
    cp "$PREFIX/lib/$lib" "$LIB_DIR/"
  fi
done

echo "=== Libraries successfully set up in $LIB_DIR ==="
ls -lh "$LIB_DIR"
