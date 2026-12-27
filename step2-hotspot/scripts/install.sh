#!/bin/bash
# 构建并安装 Magisk 模块到翻译机，然后重启（需 adb + Magisk root）
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_SERIAL=${ANDROID_SERIAL:?请先设置 ANDROID_SERIAL=你的设备序列号（adb devices 可查）}
./scripts/build-module.sh
adb push build/easytrans-hotspot.zip /data/local/tmp/
adb shell 'su -c "magisk --install-module /data/local/tmp/easytrans-hotspot.zip && rm /data/local/tmp/easytrans-hotspot.zip"'
echo "安装完成，重启中…"
adb reboot
