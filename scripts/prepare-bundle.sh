#!/usr/bin/env bash
set -euo pipefail

PROJ_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SOURCE_DIR="${1:-$PROJ_DIR/../freellmapi}"

if [[ ! -d "$SOURCE_DIR" ]]; then
  echo "Error: FreeLLMAPI source directory not found at $SOURCE_DIR" >&2
  echo "Usage: $0 [path/to/freellmapi]" >&2
  exit 1
fi

echo "=== Preparing standalone server bundle from $SOURCE_DIR ==="
mkdir -p "$PROJ_DIR/assets"
rm -f "$PROJ_DIR/assets/server-bundle.zip"

TMP_PROD="${TMPDIR:-/tmp}/freellmapi-bundle-build"
rm -rf "$TMP_PROD"
mkdir -p "$TMP_PROD/server" "$TMP_PROD/client" "$TMP_PROD/etc/tls/certs" "$TMP_PROD/etc/tls/engines-3" "$TMP_PROD/etc/tls/ossl-modules"

PREFIX_DIR="${PREFIX:-/data/data/com.termux/files/usr}"
if [[ -f "$PREFIX_DIR/etc/tls/openssl.cnf" ]]; then
  cp "$PREFIX_DIR/etc/tls/openssl.cnf" "$TMP_PROD/etc/tls/openssl.cnf"
fi
if [[ -f "$PREFIX_DIR/etc/tls/cert.pem" ]]; then
  cp "$PREFIX_DIR/etc/tls/cert.pem" "$TMP_PROD/etc/tls/cert.pem"
fi

# Extract only runtime production dependencies for @freellmapi/server (skipping monorepo devDeps & optional sharp)
node -e '
const fs = require("fs");
const pkg = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
const deps = Object.fromEntries(
  Object.entries(pkg.dependencies || {}).filter(([k]) => !k.startsWith("@freellmapi/"))
);
fs.writeFileSync(process.argv[2], JSON.stringify({
  name: "@freellmapi/server-prod",
  version: pkg.version || "0.2.1",
  type: "module",
  dependencies: deps
}, null, 2));
' "$SOURCE_DIR/server/package.json" "$TMP_PROD/server/package.json"

echo "Installing standalone server production dependencies..."
(cd "$TMP_PROD/server" && npm install --omit=dev --no-audit --no-fund --prefer-offline)

# Never ship a personal ENCRYPTION_KEY in a public bundle; the server
# automatically generates a unique per-device key beside the database.
cat << 'EOF' > "$TMP_PROD/.env"
PORT=3001
HOST=0.0.0.0
EOF
cp -r "$SOURCE_DIR/server/dist" "$TMP_PROD/server/dist"
cp -r "$SOURCE_DIR/client/dist" "$TMP_PROD/client/dist"

# Remove TypeScript source maps and declaration files to speed up first-launch Android extraction
find "$TMP_PROD" -type f \( -name "*.js.map" -o -name "*.d.ts" -o -name "*.d.ts.map" \) -delete

cd "$TMP_PROD"
zip -r -q "$PROJ_DIR/assets/server-bundle.zip" .

echo "Bundle prepared successfully at $PROJ_DIR/assets/server-bundle.zip"
ls -lh "$PROJ_DIR/assets/server-bundle.zip"
