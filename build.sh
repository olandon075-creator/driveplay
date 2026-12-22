#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="$PWD/tools/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$PWD/tools/android-sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
APP=app/src/main
OUT=build
rm -rf "$OUT/classes" "$OUT/dex" "$OUT/gen"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"
"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$ANDROID_JAR" --manifest "$APP/AndroidManifest.xml" --java "$OUT/gen" "$OUT/res.zip"
find "$APP/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 11 -target 11 -classpath "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt" 2> >(grep -v 'bootstrap class path' >&2)
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
KS="$PWD/driveplay-release.keystore"
PASS_FILE="$PWD/keystore-password.txt"
if [ ! -f "$KS" ]; then
  python3 -c "import secrets,string; print(''.join(secrets.choice(string.ascii_letters+string.digits) for _ in range(32)))" > "$PASS_FILE"
  chmod 600 "$PASS_FILE"
  keytool -genkeypair -keystore "$KS" -alias driveplay -keyalg RSA -keysize 2048 -validity 10000 -storepass "$(cat "$PASS_FILE")" -keypass "$(cat "$PASS_FILE")" -dname "CN=DrivePlay, O=XYQEN, C=US" >/dev/null 2>&1
fi
cp "$OUT/unsigned.apk" "$OUT/packaged.apk"
(cd "$OUT/dex" && zip -q ../packaged.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/packaged.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$(cat "$PASS_FILE")" --key-pass "pass:$(cat "$PASS_FILE")" --out "$OUT/driveplay.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose "$OUT/driveplay.apk" | head -5
"$BT/aapt2" dump badging "$OUT/driveplay.apk" | head -8
mkdir -p "$HOME/workspace/your_files"
cp "$OUT/driveplay.apk" "$HOME/workspace/your_files/driveplay.apk"
ls -la "$HOME/workspace/your_files/driveplay.apk"
sha256sum "$HOME/workspace/your_files/driveplay.apk"
