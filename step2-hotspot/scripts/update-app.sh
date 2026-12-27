#!/bin/bash
# 只更新 App（模块已装过）：替换模块里的 APK 并重启
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_SERIAL=${ANDROID_SERIAL:?请先设置 ANDROID_SERIAL=你的设备序列号（adb devices 可查）}
./scripts/build-apk.sh
adb push build/EasyTransScreen.apk /data/local/tmp/
adb shell 'su -c "cp /data/local/tmp/EasyTransScreen.apk /data/adb/modules/easytrans-hotspot/system/priv-app/EasyTransScreen/ && rm /data/local/tmp/EasyTransScreen.apk"'
adb reboot
