#!/usr/bin/env bash
# Manual build pipeline (no Gradle): aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Requires: JDK 17 and an Android SDK with platform android-34 + build-tools 34.0.0.
# Point ANDROID_SDK_ROOT / JAVA_HOME at them, or place the SDK at ~/workspace/android-sdk.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-$HOME/workspace/android-sdk}"
export JAVA_HOME="${JAVA_HOME:-$SDK/jdk17}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
SRC=app/src/main
OUT=build
KEYSTORE="${KEYSTORE:-$HOME/workspace/android-sdk/debug.keystore}"

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/classes" "$OUT/dex"

"$BT/aapt2" compile --dir "$SRC/res" -o "$OUT/res/res.zip"
"$BT/aapt2" link \
  --manifest "$SRC/AndroidManifest.xml" \
  -I "$ANDROID_JAR" \
  --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "${VERSION_CODE:-22}" --version-name "${VERSION_NAME:-1.0.0}" \
  -o "$OUT/app-unsigned.apk" \
  "$OUT/res/res.zip"

find "$SRC/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
"$JAVA_HOME/bin/javac" -source 17 -target 17 -encoding UTF-8 \
  -classpath "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"

"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

cd "$OUT/dex" && zip -q ../app-unsigned.apk classes.dex && cd ../..
"$BT/zipalign" -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" \
    -storepass android -keypass android -alias debug \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Debug, O=Open Source, C=CN"
fi

"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android \
  --out "$OUT/power-key-assistant-wizard.apk" "$OUT/app-aligned.apk"
"$BT/apksigner" verify --verbose "$OUT/power-key-assistant-wizard.apk"
echo "APK: $OUT/power-key-assistant-wizard.apk"
ls -la "$OUT/power-key-assistant-wizard.apk"
