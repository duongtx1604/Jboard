#!/usr/bin/env bash
# Builds imebench.apk with raw SDK tools (no Gradle). Usage: ./build.sh
set -euo pipefail
cd "$(dirname "$0")"  # tools/imebench/android
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}  # needs build-tools + platforms;android-35
JAVA_HOME=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}; export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"  # JDK 11+
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
JAR="$SDK/platforms/android-35/android.jar"
rm -rf out && mkdir -p out/classes out/dex
"$BT/aapt2" link -o out/base.apk -I "$JAR" --manifest AndroidManifest.xml
"$JAVA_HOME/bin/javac" -nowarn --release 11 -classpath "$JAR" -d out/classes $(find src -name '*.java')
"$BT/d8" --min-api 30 --lib "$JAR" --output out/dex $(find out/classes -name '*.class')
python3 -c "import shutil,zipfile;shutil.copy('out/base.apk','out/unsigned.apk');z=zipfile.ZipFile('out/unsigned.apk','a',zipfile.ZIP_DEFLATED);z.write('out/dex/classes.dex','classes.dex');z.close()"
"$BT/zipalign" -f 4 out/unsigned.apk out/aligned.apk
[ -f bench.keystore ] || "$JAVA_HOME/bin/keytool" -genkeypair -keystore bench.keystore -storepass benchpass -keypass benchpass \
  -alias bench -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=imebench" >/dev/null 2>&1
"$BT/apksigner" sign --ks bench.keystore --ks-pass pass:benchpass --out imebench.apk out/aligned.apk
echo "built $(pwd)/imebench.apk"
