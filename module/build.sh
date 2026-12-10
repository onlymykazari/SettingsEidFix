#!/usr/bin/env bash
# Builds SettingsEidFix-v1.1.apk (classic-XAPI LSPosed module), stdlib-free, no Gradle.
# Requirements: JDK 11+, Android SDK with platforms;android-36 (or 37) + build-tools;36.0.0
# NOTE: only our own classes are dexed — the de.robv.* stubs stay out of the APK so the
# module classloader resolves the REAL Xposed API from the boot classpath at runtime.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"

# first build-tools dir that actually ships aapt2 (some sdkmanager installs land in "-2" dirs)
BT=""
for d in "$SDK"/build-tools/*/; do
  [ -x "${d}aapt2" ] && BT="${d%/}" && break
done
[ -n "$BT" ] || { echo "no build-tools with aapt2 found under $SDK/build-tools"; exit 1; }
echo "build-tools: $BT"

AJ="$SDK/platforms/android-37.0/android.jar"
[ -f "$AJ" ] || AJ="$SDK/platforms/android-36/android.jar"
[ -f "$AJ" ] || { echo "no android.jar found under $SDK/platforms"; exit 1; }

rm -rf build && mkdir -p build/classes build/dex build/apk

echo "== aapt2 link (manifest + assets) =="
"$BT/aapt2" link -o build/SettingsEidFix-unsigned.apk -I "$AJ" \
  --manifest AndroidManifest.xml -A assets \
  --min-sdk-version 34 --target-sdk-version 34 \
  --version-code 2 --version-name 1.1

echo "== javac =="
javac -source 11 -target 11 -nowarn \
  -cp "$AJ:stubs" -d build/classes \
  src/io/github/onlymykazari/eidfix/MainHook.java stubs/de/robv/android/xposed/*.java \
  stubs/de/robv/android/xposed/callbacks/*.java

echo "== d8 (module classes only, no stubs) =="
"$BT/d8" --release --lib "$AJ" --min-api 34 --output build/dex \
  build/classes/io/github/onlymykazari/eidfix/*.class

echo "== pack =="
cp build/SettingsEidFix-unsigned.apk build/apk/
(cd build/apk && zip -qj SettingsEidFix-unsigned.apk ../dex/classes.dex)

echo "== sign =="
if [ ! -f eidfix.keystore ]; then
  keytool -genkeypair -keystore eidfix.keystore -alias eidfix \
    -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass android -keypass android \
    -dname "CN=Settings Eid Fix, O=local" >/dev/null 2>&1
fi
"$BT/zipalign" -f -p 4 build/apk/SettingsEidFix-unsigned.apk build/SettingsEidFix-aligned.apk
"$BT/apksigner" sign --ks eidfix.keystore --ks-pass pass:android --key-pass pass:android \
  --min-sdk-version 34 --out SettingsEidFix-v1.1.apk build/SettingsEidFix-aligned.apk
"$BT/apksigner" verify SettingsEidFix-v1.1.apk

echo "== result =="
ls -la SettingsEidFix-v1.1.apk
echo "OK"
