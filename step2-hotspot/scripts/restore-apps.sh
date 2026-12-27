#!/bin/bash
# 恢复 debloat.sh 停用的应用，并把讯飞桌面设回默认
set -euo pipefail
cd "$(dirname "$0")"
export ANDROID_SERIAL=${ANDROID_SERIAL:?请先设置 ANDROID_SERIAL=你的设备序列号（adb devices 可查）}
grep -v '^#' disabled-apps.txt | grep -v '^$' | while read -r p; do
  printf '%s: ' "$p"; adb shell pm enable "$p" </dev/null | tr -d '\r'
done
