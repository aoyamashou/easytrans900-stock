#!/bin/bash
# 修改热点名称和密码：./scripts/set-wifi.sh <SSID> <密码(8-63位)>
set -euo pipefail
[ $# -eq 2 ] || { echo "用法: $0 <SSID> <密码>"; exit 1; }
export ANDROID_SERIAL=${ANDROID_SERIAL:?请先设置 ANDROID_SERIAL=你的设备序列号（adb devices 可查）}
adb forward tcp:18088 tcp:8088 >/dev/null
python3 -c 'import json,sys; print(json.dumps({"ssid":sys.argv[1],"key":sys.argv[2]}))' "$1" "$2" |
  curl -s -X POST -H 'Content-Type: application/json' --data-binary @- http://127.0.0.1:18088/api/android/wifi-config
echo
adb forward --remove tcp:18088
