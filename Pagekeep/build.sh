#!/usr/bin/env bash
# Builds Pagekeep.apk without Gradle: aapt2 -> javac -> dx -> zipalign -> apksigner.
set -euo pipefail
cd "$(dirname "$0")"
BT=${BT:-/usr/lib/android-sdk/build-tools/debian}
ANDROID_JAR=${ANDROID_JAR:-/tmp/ap/android-34/android.jar}
# Without the SDK's API 34 android.jar: link resources against Ubuntu's android-sdk-platform-23 package and compile
# against Robolectric's Android 14 framework jar (Maven Central: org.robolectric:android-all:14-robolectric-10818077).
[ -f "$ANDROID_JAR" ] || ANDROID_JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
JAVA_JAR=${JAVA_JAR:-$ANDROID_JAR}
[ "$ANDROID_JAR" != /usr/lib/android-sdk/platforms/android-23/android.jar ] || JAVA_JAR=${ANDROID_ALL_JAR:-/tmp/ap/all34.jar}
OUT=build
rm -rf "$OUT"; mkdir -p "$OUT"/{res,gen,classes,dex}

"$BT/aapt2" compile --dir res -o "$OUT/res/compiled.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  -A assets --java "$OUT/gen" --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 1 --version-name 1.0 "$OUT/res/compiled.zip"

if [ "$JAVA_JAR" = "$ANDROID_JAR" ]; then JFLAGS=(-source 8 -target 8 -bootclasspath "$JAVA_JAR"); else JFLAGS=(--release 8 -classpath "$JAVA_JAR"); fi
javac -nowarn -encoding UTF-8 -Xlint:-options "${JFLAGS[@]}" \
  -d "$OUT/classes" $(find src "$OUT/gen" -name "*.java")

"$BT/dx" --dex --min-sdk-version=24 --output="$OUT/dex/classes.dex" "$OUT/classes"

cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KS=${KS:-release.keystore}
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass pagekeep -keypass pagekeep -alias pagekeep \
    -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=Pagekeep" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:pagekeep --key-pass pass:pagekeep \
  --ks-key-alias pagekeep --out Pagekeep.apk "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose Pagekeep.apk | head -5
ls -la Pagekeep.apk
