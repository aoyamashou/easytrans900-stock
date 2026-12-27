#!/bin/bash
# 不用 Gradle：aapt2 + javac + d8 + apksigner 直接出 APK → build/EasyTransScreen.apk
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}
export PATH="$JAVA_HOME/bin:$PATH"
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
BT=$SDK/build-tools/34.0.0
JAR=$SDK/platforms/android-27/android.jar
ZXING_VER=3.5.3
ZXING_SHA1=ca1349214a356cd7958651b2d5a0e1f3811a9c4b
KEYSTORE=${KEYSTORE:-$HOME/.android/easytrans.keystore}

B=build
rm -rf $B/obj $B/stubs $B/apk && mkdir -p $B/obj $B/stubs $B/apk $B/libs

ZX=$B/libs/zxing-core-$ZXING_VER.jar
if [ ! -f "$ZX" ]; then
  curl -sfL -o "$ZX" "https://repo1.maven.org/maven2/com/google/zxing/core/$ZXING_VER/core-$ZXING_VER.jar"
fi
[ "$(shasum "$ZX" | cut -d' ' -f1)" = "$ZXING_SHA1" ] || { echo "zxing 校验失败"; rm -f "$ZX"; exit 1; }

# 隐藏 API 的编译期桩（不进 APK）
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d $B/stubs $(find android/stubs -name '*.java') 2>&1 | grep -v "^warning\|^Note\|^1 warning" || true
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$B/stubs:$JAR:$BT/core-lambda-stubs.jar" -classpath "$ZX" -d $B/obj $(find android/src -name '*.java')

"$BT/d8" --release --min-api 27 --lib "$JAR" --output $B/apk $(find $B/obj -name '*.class') "$ZX"

"$BT/aapt2" link -o $B/unsigned.apk -I "$JAR" --manifest android/AndroidManifest.xml -A android/assets \
  --min-sdk-version 27 --target-sdk-version 27
(cd $B/apk && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 $B/unsigned.apk $B/aligned.apk

if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass easytrans -keypass easytrans -alias easytrans \
    -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=EasyTrans" >/dev/null
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:easytrans --key-pass pass:easytrans \
  --out $B/EasyTransScreen.apk $B/aligned.apk
rm -f $B/unsigned.apk $B/aligned.apk
echo "✅ $B/EasyTransScreen.apk ($(du -h $B/EasyTransScreen.apk | cut -f1))"
