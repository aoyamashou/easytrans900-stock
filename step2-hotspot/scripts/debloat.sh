#!/bin/bash
# 停用 disabled-apps.txt 里的讯飞应用（可逆）
set -euo pipefail
cd "$(dirname "$0")"
export ANDROID_SERIAL=${ANDROID_SERIAL:?请先设置 ANDROID_SERIAL=你的设备序列号（adb devices 可查）}
grep -v '^#' disabled-apps.txt | grep -v '^$' | while read -r p; do
  printf '%s: ' "$p"; adb shell pm disable-user --user 0 "$p" </dev/null | tr -d '\r'
done
