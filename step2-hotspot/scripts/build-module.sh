#!/bin/bash
# 组装 Magisk 模块 → build/easytrans-hotspot.zip
# WEBVIEW_APK：Chromium 官方快照 Android/1465706（M138，最后支持 Android 8 的版本）里的 SystemWebView.apk
set -euo pipefail
cd "$(dirname "$0")/.."
WEBVIEW_APK=${WEBVIEW_APK:-build/webview/SystemWebView.apk}
WEBVIEW_REV=1465706
if [ ! -f "$WEBVIEW_APK" ]; then
  mkdir -p build/webview
  curl -sfL -o build/webview/chrome-android.zip \
    "https://storage.googleapis.com/chromium-browser-snapshots/Android/$WEBVIEW_REV/chrome-android.zip"
  unzip -o -q -j build/webview/chrome-android.zip chrome-android/apks/SystemWebView.apk -d build/webview
  rm build/webview/chrome-android.zip
fi
./scripts/build-apk.sh
STAGE=build/module
rm -rf $STAGE && cp -R magisk-module/easytrans-hotspot $STAGE
mkdir -p $STAGE/system/priv-app/EasyTransScreen $STAGE/system/app/webview
cp build/EasyTransScreen.apk $STAGE/system/priv-app/EasyTransScreen/EasyTransScreen.apk
cp "$WEBVIEW_APK" $STAGE/system/app/webview/webview.apk
touch $STAGE/system/app/webview/.replace
chmod 755 $STAGE/service.sh $STAGE/uninstall.sh
rm -f build/easytrans-hotspot.zip
(cd $STAGE && zip -q -r -0 ../easytrans-hotspot.zip . -x '.DS_Store')
echo "✅ build/easytrans-hotspot.zip ($(du -h build/easytrans-hotspot.zip | cut -f1))"
