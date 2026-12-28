#!/usr/bin/env bash
# Builds HBoost.apk without Gradle/Android Studio.
# Requires: JDK 17 (java, javac, keytool, jar) and an Android SDK with
# platforms;android-34 and build-tools;34.0.0 (or newer 34.x).
#
#   export ANDROID_SDK_ROOT="$HOME/Android/Sdk"
#   ./build-apk.sh
set -euo pipefail

cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$SDK" ]]; then
  echo "Set ANDROID_SDK_ROOT (or ANDROID_HOME) to your Android SDK path." >&2
  exit 1
fi

ANDROID_JAR="$SDK/platforms/android-34/android.jar"
BUILD_TOOLS="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -n 1)"
BUILD_TOOLS="${BUILD_TOOLS%/}"

for tool in java javac keytool jar; do
  command -v "$tool" >/dev/null || { echo "Missing $tool (install JDK 17)." >&2; exit 1; }
done
[[ -f "$ANDROID_JAR" ]] || { echo "Missing $ANDROID_JAR" >&2; exit 1; }
[[ -x "$BUILD_TOOLS/aapt2" ]] || { echo "Missing build-tools in $SDK" >&2; exit 1; }

OUT="build/manual"
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "==> Compiling resources"
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o "$OUT/compiled-res.zip"

echo "==> Linking APK"
# Gradle/AGP takes the package from `namespace` in app/build.gradle, but a
# bare aapt2 link wants it in the manifest, so inject it into a temp copy.
sed 's|<manifest |<manifest package="lk.vihanga.hboost" |' \
  app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
"$BUILD_TOOLS/aapt2" link \
  -o "$OUT/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code 3 \
  --version-name 1.2 \
  "$OUT/compiled-res.zip"

echo "==> Compiling Java"
find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "==> Dexing"
# shellcheck disable=SC2046
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 26 \
  --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

(cd "$OUT/dex" && jar uf ../unsigned.apk classes.dex)

echo "==> Aligning + signing (debug key)"
"$BUILD_TOOLS/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# Keep the debug keystore outside $OUT (which is wiped each build) so
# rebuilds stay signed with the same key and install as updates.
mkdir -p build
KEYSTORE="build/debug.keystore"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null
fi

"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out HBoost.apk "$OUT/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose HBoost.apk
echo "Built: $(pwd)/HBoost.apk"
