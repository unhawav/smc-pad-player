#!/bin/bash
# SMC Pad Player — build sem Gradle/AndroidX: javac + aapt2 + d8 + zipalign + apksigner.
# Requer JDK 17 e Android SDK (build-tools 34.0.0, platform android-34).
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Defina JAVA_HOME (JDK 17)}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_SDK:-${ANDROID_HOME:?Defina ANDROID_SDK ou ANDROID_HOME}}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
rm -rf build && mkdir -p build/classes build/gen
"$BT/aapt2" compile -o build/res.zip --dir app/src/main/res
"$BT/aapt2" link -o build/base.apk -I "$JAR" --manifest app/src/main/AndroidManifest.xml \
  -A app/src/main/assets build/res.zip --java build/gen \
  --min-sdk-version 26 --target-sdk-version 34
find app/src/main/java build/gen -name '*.java' > build/sources.txt
# Falha de compilação TEM que abortar o build (nunca mascarar com pipe/|| true).
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 -classpath "$JAR" \
  -d build/classes @build/sources.txt
for cls in MainActivity Engine MidiIn BleMidi BleMidiParser Encoder Sinco Decode \
           Synth Importer Library Sampler; do
  test -f "build/classes/com/deozin/smcpad/$cls.class" \
    || { echo "MISSING CLASS: $cls"; exit 1; }
done
"$BT/d8" --lib "$JAR" --min-api 26 --output build build/classes/com/deozin/smcpad/*.class
# Confirma que o DEX contém a activity principal e as classes centrais.
"$BT/dexdump" build/classes.dex > build/dexdump.txt 2>/dev/null
for cls in MainActivity Engine MidiIn BleMidi Sampler; do
  grep -q "Class descriptor  : 'Lcom/deozin/smcpad/$cls;'" build/dexdump.txt \
    || { echo "DEX MISSING: $cls"; exit 1; }
done
echo "DEX OK: MainActivity + core classes + Sampler present"
(cd build && zip -q base.apk classes.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk
# Assinatura debug gerada localmente (nunca versionada — ver .gitignore).
if [ ! -f debug.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore debug.keystore -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out build/smc-pad-player.apk build/aligned.apk
"$BT/apksigner" verify build/smc-pad-player.apk && echo "apksigner OK: build/smc-pad-player.apk"
"$BT/aapt2" dump badging build/smc-pad-player.apk | sed -n "1,3p"
ls -lh build/smc-pad-player.apk
