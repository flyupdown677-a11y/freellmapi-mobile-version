#!/usr/bin/env bash
set -euo pipefail

PROJ_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$PROJ_DIR"

FRAMEWORK_RES="/system/framework/framework-res.apk"
PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
ANDROID_JAR="$PREFIX/share/java/android.jar"

if [[ ! -f "$FRAMEWORK_RES" ]]; then
  echo "Error: framework-res.apk not found at $FRAMEWORK_RES" >&2
  exit 1
fi

if [[ ! -f "$PROJ_DIR/lib/arm64-v8a/libnode.so" ]]; then
  echo "Native libraries not found. Running setup-libs.sh..."
  bash "$PROJ_DIR/scripts/setup-libs.sh"
fi

if [[ ! -f "$PROJ_DIR/assets/server-bundle.zip" ]]; then
  echo "Server bundle not found. Running prepare-bundle.sh..."
  bash "$PROJ_DIR/scripts/prepare-bundle.sh"
fi

echo "=== [1/6] Generating R.java with AAPT ==="
rm -rf build/obj build/apk build/*.apk
mkdir -p build/obj build/apk
aapt package -f -m \
  -J src \
  -M AndroidManifest.xml \
  -S res \
  -I "$FRAMEWORK_RES"

echo "=== [2/6] Compiling Java classes with javac ==="
javac -source 8 -target 8 \
  -d build/obj \
  -cp "$ANDROID_JAR" \
  src/com/freellmapi/app/*.java

echo "=== [3/6] Converting classes to Dalvik DEX with dx ==="
dx --dex --output=build/apk/classes.dex build/obj

echo "=== [4/6] Packaging base APK with resources and assets ==="
aapt package -f \
  -M AndroidManifest.xml \
  -S res \
  -A assets \
  -I "$FRAMEWORK_RES" \
  -F build/freellmapi-unaligned.apk \
  build/apk

echo "=== [5/6] Adding native libraries (lib/arm64-v8a) ==="
zip -u -r build/freellmapi-unaligned.apk lib/

echo "=== [6/6] Signing APK with apksigner ==="
KEYSTORE="$PROJ_DIR/release.keystore"
if [[ ! -f "$KEYSTORE" ]]; then
  echo "Generating release keystore..."
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -alias freellmapi \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -storepass freellmapi123 \
    -keypass freellmapi123 \
    -dname "CN=FreeLLMAPI, OU=Mobile, O=FreeLLMAPI, L=Global, ST=Earth, C=US"
fi

apksigner sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:freellmapi123 \
  --out build/freellmapi-release.apk \
  build/freellmapi-unaligned.apk

echo "=== Verifying signed APK ==="
apksigner verify --verbose build/freellmapi-release.apk

echo "=== BUILD SUCCESSFUL ==="
ls -lh build/freellmapi-release.apk
