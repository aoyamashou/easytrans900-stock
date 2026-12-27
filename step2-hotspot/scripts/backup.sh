#!/bin/bash
# 备份关键分区（基带/IMEI/启动）到 backup/，需 adb + root
set -euo pipefail
export ANDROID_SERIAL=${ANDROID_SERIAL:?请先设置 ANDROID_SERIAL=你的设备序列号（adb devices 可查）}
cd "$(dirname "$0")/.."
OUT=backup/$ANDROID_SERIAL
mkdir -p "$OUT"
PARTS="boot recovery persist modem modemst1 modemst2 fsg fsc dsp mcfg devinfo esim misc splash config"
for p in $PARTS; do
  echo "备份 $p ..."
  adb exec-out "su -c 'cat /dev/block/bootdevice/by-name/$p'" > "$OUT/$p.img"
  dev=$(adb shell "su -c 'sha256sum /dev/block/bootdevice/by-name/$p'" | cut -d' ' -f1)
  loc=$(shasum -a 256 "$OUT/$p.img" | cut -d' ' -f1)
  [ "$dev" = "$loc" ] && echo "  ✅ $p 校验一致" || { echo "  ❌ $p 校验不一致"; exit 1; }
done
(cd "$OUT" && shasum -a 256 *.img > SHA256SUMS)
echo "完成：$OUT"
