#!/usr/bin/env bash
# Manual build without Gradle/AGP: javac -> d8 -> aapt2 -> zipalign -> apksigner.
# Requires JDK 17 and Android SDK build-tools 35 + platform android-35.
set -euo pipefail
cd "$(dirname "$0")"
JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk-17}"
SDK="${ANDROID_SDK_ROOT:-$HOME/workspace/tools/android-sdk}"
BT="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
API_JAR="libs/classes.jar"   # extracted from libxposed api 101.0.0 AAR
SERVICE_JAR="libs/service-aar/classes.jar"  # libxposed service 101.0.0, bundled
INTERFACE_JAR="libs/interface-aar/classes.jar"  # libxposed interface 101.0.0 (AIDL), bundled
export PATH="$JAVA_HOME/bin:$PATH"
OUT="build/manual"
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
"$JAVA_HOME/bin/javac" --release 11 -encoding UTF-8 -classpath "$ANDROID_JAR:$API_JAR:$SERVICE_JAR" \
  -d "$OUT/classes" \
  app/src/main/java/io/github/king8eggs/oneuiiconshape/*.java
"$BT/d8" --lib "$ANDROID_JAR" --min-api 35 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') "$SERVICE_JAR" "$INTERFACE_JAR"
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml "$OUT/res.zip" \
  --min-sdk-version 35 --target-sdk-version 35
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex)
(cd app/src/main/resources && zip -q -r ../../../../"$OUT/unsigned.apk" META-INF/xposed)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f debug.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore debug.keystore \
    -storepass android -keypass android -alias androiddebugkey \
    -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 -validity 10000
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out OneUI-Icon-Shape-7.53.apk "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose OneUI-Icon-Shape-7.53.apk
echo "Built: OneUI-Icon-Shape-7.53.apk"
