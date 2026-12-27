#!/system/bin/sh
# 开机完成后：授予运行时权限、去掉热点 DUN 限制、保持数据常开、设为默认桌面并拉起服务
MODDIR=${0%/*}
PKG=cn.corndog.easytrans

until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 2; done
sleep 3

for p in READ_PHONE_STATE ACCESS_COARSE_LOCATION ACCESS_FINE_LOCATION READ_SMS RECEIVE_SMS SEND_SMS; do
  pm grant $PKG android.permission.$p 2>/dev/null
done
appops set $PKG WRITE_SMS allow
appops set $PKG WRITE_SETTINGS allow
dumpsys deviceidle whitelist +$PKG >/dev/null

# 首次运行时记下原值，卸载模块时恢复
ORIG=/data/adb/easytrans-prev-settings
if [ ! -f $ORIG ]; then
  for k in "global tether_dun_required" "global mobile_data_always_on" "global wifi_scan_always_enabled" \
           "secure lockscreen.disabled" "system screen_off_timeout"; do
    echo "$k $(settings get $k)"
  done > $ORIG
fi
settings put global tether_dun_required 0
settings put global mobile_data_always_on 1
settings put global wifi_scan_always_enabled 0
settings put secure lockscreen.disabled 1
# 系统超时只做兜底，息屏由信息屏自己控制
settings put system screen_off_timeout 1800000

# 记下原来的桌面，卸载模块时恢复
PREV=/data/adb/easytrans-prev-home
if [ ! -f $PREV ]; then
  cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN | tail -1 | grep -v "^$PKG" > $PREV
fi
cmd package set-home-activity $PKG/.HomeActivity >/dev/null 2>&1
am start-foreground-service -n $PKG/.CoreService >/dev/null 2>&1
am start -n $PKG/.HomeActivity >/dev/null 2>&1
