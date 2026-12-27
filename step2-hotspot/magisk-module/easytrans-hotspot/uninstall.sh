#!/system/bin/sh
# 卸载模块时：恢复原来的桌面、启用被停用的讯飞应用由 scripts/restore-apps.sh 负责
PREV=/data/adb/easytrans-prev-home
[ -s $PREV ] && cmd package set-home-activity "$(cat $PREV)" >/dev/null 2>&1
rm -f $PREV
ORIG=/data/adb/easytrans-prev-settings
if [ -f $ORIG ]; then
  while read -r ns key val; do
    if [ "$val" = "null" ]; then settings delete $ns $key; else settings put $ns $key "$val"; fi
  done < $ORIG
  rm -f $ORIG
fi
