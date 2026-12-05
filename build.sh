#!/bin/bash
# Copyright (c) 2026 Cryndal Software
#
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
# Build the Cryndal Files APK without Gradle / Android Studio.
# Signed with the shared Cryndal release key (Keystores/cryndal).
set -e
cd "$(dirname "$0")"

SDK="$PWD/sdk"
AJ="$SDK/android.jar"
R8="$SDK/r8.jar"
OUT="$PWD/build"

VERSION_NAME="1.1-beta"
BASE_CODE=110

# Test counter (only used for the file name and versionCode offset)
if [ -f testno.txt ]; then
  N=$(cat testno.txt 2>/dev/null || echo 0)
else
  N=0
fi
N=$((N + 1))
echo "$N" > testno.txt

CODE=$((BASE_CODE + N))
NAME="CryndalFiles-${VERSION_NAME}-test-${N}.apk"

sed -i "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"$CODE\"/" AndroidManifest.xml
sed -i "s/android:versionName=\"[^\"]*\"/android:versionName=\"$VERSION_NAME\"/" AndroidManifest.xml

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "==> 1/6 resources ($VERSION_NAME, code $CODE)"
aapt package -f -m \
  -J "$OUT/gen" \
  -M AndroidManifest.xml \
  -S res \
  -I "$AJ" \
  --min-sdk-version 21 --target-sdk-version 34 \
  -F "$OUT/base.apk"

echo "==> 2/6 compile java"
find src "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -nowarn -source 11 -target 11 -classpath "$AJ" -d "$OUT/classes" @"$OUT/sources.txt"

echo "==> 3/6 dex"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
java -cp "$R8" com.android.tools.r8.D8 \
  --min-api 21 --lib "$AJ" --output "$OUT/dex" @"$OUT/classes.txt"

echo "==> 4/6 pack"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -j "$OUT/unsigned.apk" classes.dex)
zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "==> 5/6 sign"
SIGN_DIR="${CRYNDAL_SIGNING_DIR:-$HOME/Keystores/cryndal}"
KS="$SIGN_DIR/cryndal-release.jks"
PROPS="$SIGN_DIR/cryndal-release.properties"

if [ -f "$KS" ] && [ -f "$PROPS" ]; then
  STORE_PASS=$(sed -n 's/^storePassword=//p' "$PROPS" | head -1)
  KEY_ALIAS=$(sed -n 's/^keyAlias=//p' "$PROPS" | head -1)
  KEY_PASS=$(sed -n 's/^keyPassword=//p' "$PROPS" | head -1)
  echo "    using Cryndal release key: $KS"
  apksigner sign --ks "$KS" --ks-pass "pass:$STORE_PASS" --ks-key-alias "$KEY_ALIAS" \
    --key-pass "pass:$KEY_PASS" --v1-signing-enabled true --v2-signing-enabled true \
    --out "$NAME" "$OUT/aligned.apk"
else
  echo "    Cryndal key not found at $SIGN_DIR — using local keystore.jks"
  if [ ! -f keystore.jks ]; then
    keytool -genkeypair -v -keystore keystore.jks -storepass cryndal123 \
      -keypass cryndal123 -alias cryndal -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=Cryndal Files, O=Cryndal, C=BD" > /dev/null 2>&1
  fi
  apksigner sign --ks keystore.jks --ks-pass pass:cryndal123 --key-pass pass:cryndal123 \
    --v1-signing-enabled true --v2-signing-enabled true \
    --out "$NAME" "$OUT/aligned.apk"
fi

echo "==> 6/6 verify"
apksigner verify --print-certs "$NAME" | head -5
ls -lh "$NAME"
