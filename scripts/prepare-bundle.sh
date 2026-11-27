#!/usr/bin/env bash
set -euo pipefail

PROJ_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SOURCE_DIR="${1:-$PROJ_DIR/../freellmapi}"

if [[ ! -d "$SOURCE_DIR" ]]; then
  echo "Error: FreeLLMAPI source directory not found at $SOURCE_DIR" >&2
  echo "Usage: $0 [path/to/freellmapi]" >&2
  exit 1
fi

echo "=== Preparing server bundle from $SOURCE_DIR ==="
mkdir -p "$PROJ_DIR/assets"

rm -f "$PROJ_DIR/assets/server-bundle.zip"

cd "$SOURCE_DIR"

echo "Adding .env to bundle..."
zip -j "$PROJ_DIR/assets/server-bundle.zip" .env

echo "Adding server and client dist..."
zip -r "$PROJ_DIR/assets/server-bundle.zip" \
  server/dist \
  server/node_modules \
  client/dist \
  -x "*/node_modules/.cache/*"

echo "Bundle prepared successfully at $PROJ_DIR/assets/server-bundle.zip"
ls -lh "$PROJ_DIR/assets/server-bundle.zip"
