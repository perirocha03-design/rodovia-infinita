#!/usr/bin/env bash
# Builds rodovia-infinita.apk from the web game in the repo root plus the
# minimal Android shell in android/. No Gradle: aapt2 + javac + d8 +
# zipalign + apksigner, using the Android SDK preinstalled on the runner.
# Signing: a throwaway debug key generated here (never committed), so each
# CI build has a different signature -- uninstall before updating.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/usr/local/lib/android/sdk}}"
echo "Android SDK: $SDK"
BUILD_TOOLS="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -n 1)"
BUILD_TOOLS="${BUILD_TOOLS%/}"
PLATFORM=""
for p in 34 35 33 32 31 30; do
  if [ -f "$SDK/platforms/android-$p/android.jar" ]; then
    PLATFORM="$SDK/platforms/android-$p"
    break
  fi
done
if [ -z "$PLATFORM" ]; then
  PLATFORM="$(ls -d "$SDK"/platforms/android-*/ | sort -V | tail -n 1)"
  PLATFORM="${PLATFORM%/}"
fi
echo "build-tools: $BUILD_TOOLS"
echo "platform:    $PLATFORM"
java -version

WORK="$ROOT/build-apk"
rm -rf "$WORK"
mkdir -p "$WORK/assets/assets" "$WORK/classes" "$WORK/dex"

# --- Bundle the web game (repo root) into APK assets ---
for f in index.html manifest.webmanifest icon.svg sw.js; do
  cp "$ROOT/$f" "$WORK/assets/$f"
done
# Model/texture payloads: .b64 textures and .b64.partN model chunks.
cp "$ROOT"/assets/*.b64 "$WORK/assets/assets/" 2>/dev/null || true
cp "$ROOT"/assets/*.b64.part* "$WORK/assets/assets/" 2>/dev/null || true
echo "Bundled assets:"
find "$WORK/assets" -type f | sort

# --- Compile resources and link the APK skeleton ---
"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/android/res" -o "$WORK/compiled.zip"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-1.0}"
"$BUILD_TOOLS/aapt2" link \
  -o "$WORK/unsigned.apk" \
  -I "$PLATFORM/android.jar" \
  --manifest "$ROOT/android/AndroidManifest.xml" \
  -A "$WORK/assets" \
  --min-sdk-version 21 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  "$WORK/compiled.zip"

# --- Compile Java and dex it ---
find "$ROOT/android/src" -name '*.java' > "$WORK/sources.txt"
javac -source 8 -target 8 -nowarn \
  -bootclasspath "$PLATFORM/android.jar" \
  -d "$WORK/classes" @"$WORK/sources.txt"
"$BUILD_TOOLS/d8" --lib "$PLATFORM/android.jar" --min-api 21 \
  --output "$WORK/dex" $(find "$WORK/classes" -name '*.class')

# --- Add classes.dex, align, sign (throwaway debug key) ---
cp "$WORK/unsigned.apk" "$WORK/with-dex.apk"
(cd "$WORK/dex" && zip -q "$WORK/with-dex.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$WORK/with-dex.apk" "$WORK/aligned.apk"

keytool -genkeypair -v \
  -keystore "$WORK/debug.keystore" \
  -storepass android -keypass android \
  -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Rodovia Infinita Debug,O=Peri,C=BR" >/dev/null

"$BUILD_TOOLS/apksigner" sign \
  --ks "$WORK/debug.keystore" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$ROOT/rodovia-infinita.apk" \
  "$WORK/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose "$ROOT/rodovia-infinita.apk"
"$BUILD_TOOLS/aapt2" dump badging "$ROOT/rodovia-infinita.apk" > "$WORK/badging.txt"
head -n 5 "$WORK/badging.txt"
ls -lh "$ROOT/rodovia-infinita.apk"
