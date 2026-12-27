# 讯飞翻译机 3.0 改造随身 WiFi：全过程记录

> 时间：2026-11-08
> 设备：科大讯飞双向语音翻译机 3.0（Easy Trans 900），序列号 `<SERIAL>`
> 结果：保留原厂安卓，开机自动开热点；屏幕显示社区项目 infoscreen 的信息屏界面；所有改动可回滚。
> 仓库：`aoyamashou/easytrans-hotspot`（私有）

本文按时间顺序记录整个过程：一开始怎么想、实际查到了什么、走过的弯路、踩过的坑和怎么解决的。目的是以后自己或别人照着能复现，也能看明白每个决定为什么这么做。

---

## 目录

1. [起点：想参考 e5-linux 刷 OpenWrt](#1-起点想参考-e5-linux-刷-openwrt)
2. [第一次实测：芯片根本不一样](#2-第一次实测芯片根本不一样)
3. [路线选择：OpenWrt 还是安卓](#3-路线选择openwrt-还是安卓)
4. [调研社区项目：infoscreen、awesome-e5、UFI-TOOLS](#4-调研社区项目infoscreenawesome-e5ufi-tools)
5. [最终方案设计](#5-最终方案设计)
6. [实施第 0 步：备份关键分区](#6-实施第-0-步备份关键分区)
7. [搭工具链：不用 Gradle 的安卓构建](#7-搭工具链不用-gradle-的安卓构建)
8. [关键发现：系统 WebView 太老](#8-关键发现系统-webview-太老)
9. [读懂上游接口，用安卓重写后端](#9-读懂上游接口用安卓重写后端)
10. [App 结构与各模块实现要点](#10-app-结构与各模块实现要点)
11. [Magisk 模块：无损改系统](#11-magisk-模块无损改系统)
12. [安装上机与踩坑](#12-安装上机与踩坑)
13. [验证结果](#13-验证结果)
14. [精简系统应用](#14-精简系统应用)
15. [番外：讯飞的软 SIM 是怎么实现的](#15-番外讯飞的软-sim-是怎么实现的)
16. [提交与仓库](#16-提交与仓库)
17. [未完成 / 待验证事项](#17-未完成--待验证事项)
18. [回滚手册](#18-回滚手册)
19. [经验总结](#19-经验总结)
20. [补记：插 SIM 卡实测](#20-补记插-sim-卡实测)

---

## 1. 起点：想参考 e5-linux 刷 OpenWrt

最初的想法：这台翻译机已经 Root，参考
[sprd-linux-devs/e5-linux](https://github.com/sprd-linux-devs/e5-linux/blob/main/README.zh-CN.md)
把 OpenWrt 装上去，当随身 WiFi 用。

e5-linux 是什么（读 README 后的要点）：

- 目标设备是 **荣悦 E5 5G 手机/随身热点**，板型 `ums9158_1h10`，SoC 是 **紫光展锐 UMS9621**。
- 可以跑 Debian 13 + Phosh，也可以跑 **OpenWrt 25.12.5**。内核是 `linux-lts-e5` 的 `e5-6.18` 分支。
- 已经可用：WiFi（展锐 `sprd_wlan_combo`）、蓝牙、4G/5G（`sipc_wwan` + ModemManager 的 unisoc 插件）、USB 网络、480×320 屏幕（panfrost 渲染）、电池、音频。
- 刷机方式：
  - 只写 `boot_b` 和 `misc` 里 32 字节的启动控制块，Android 留在 slot a，做成双系统。
  - rootfs 放 TF 卡。
  - 启动切换靠展锐私有的 `BCAB` 控制块，启动失败两次会自动回到 Android。
- 移植前提：自己的 `boot_b`、`misc` 转储，从自己设备提取的 WCN/音频固件和 Android 厂商文件。脚本都是针对 E5 写的。

---

## 2. 第一次实测：芯片根本不一样

用 adb 只读地查设备信息，结果和预期完全不同：

| 项目 | 实测 |
|---|---|
| 型号（ro.product.model） | `S102X_32` |
| 平台 | `msm8953`，`/proc/cpuinfo`：**Qualcomm SDM450** |
| 设备树 | `Qualcomm Technologies, Inc. SDM450 + PMI8950 MTP` |
| 系统 | Android 8.1.0，内核 3.18.71，**32 位用户空间**（armeabi-v7a） |
| 内存 | 约 1.9 GB |
| Bootloader | `verifiedbootstate=orange`（已解锁），`flash.locked=0` |
| Root | Magisk 30.7（`uid=0 … context=u:r:magisk:s0`） |
| 屏幕 | 480×800 竖屏，density 240，面板 `st7701s_wvga_video`（DSI） |
| 输入 | `himax-touchscreen`、`qpnp_pon`（电源键）、`gpio-keys` |
| WiFi | 高通 WCNSS（Android 用的 `wlan` 模块，即 pronto/prima） |
| 基带 | `953_GEN_PACK-1.219358…`，双卡 DSDS，另有讯飞 softSIM 服务 `softsimapdus` |
| 分区 | 非 A/B；`boot`、`recovery` 各 64 MB，`cache` 2 GB，`userdata` 约 7.4 GB，另有一个 5 MB 的 `esim` 分区 |

**结论：** e5-linux 针对的是展锐芯片，这台是高通芯片，内核、驱动、刷机链全都对不上，不能直接用。

---

## 3. 路线选择：OpenWrt 还是安卓

当时做的可行性评估：

**移植 OpenWrt（不推荐）**
- 能借用的基础：postmarketOS 社区的 msm8953 主线内核；主线里 WiFi（wcn36xx）和基带（remoteproc + rmtfs + QRTR + ModemManager）都有驱动。
- 要自己做的：为这块 S102X 板子从零写设备树，调屏幕（st7701s）、触摸（himax）、PMI8950 充电和电量计；从 `modem` 分区提取固件；自己构建 OpenWrt（官方没有 msm8953 目标）。
- 工作量按周算；误刷基带分区可能丢 IMEI 或变砖；没有现成移植可以照抄。

**保留安卓，用 Root 改热点（推荐）**
- 4G 基带、热点、电源管理都是厂家调好的，稳定。
- 用 Magisk 无损改动，随时撤回。
- 1–2 天能完成。

中间用户的意图有过几次澄清：

1. 先问"有没有实体 SIM 卡槽"：**有**。
2. 选路线：**保留安卓 + Root 改热点**。
3. 要求集成 [Enceka/infoscreen](https://github.com/Enceka/infoscreen) 的 UI。
4. 又提供了 [r4ym0n/awesome-e5](https://github.com/r4ym0n/awesome-e5) 作参考，表述是"想在已有硬件上移植 OpenWrt 并用社区 UI，同时保留安卓"。追问是不是要做双系统后，**最终明确：不要双系统，只保留安卓**。

---

## 4. 调研社区项目：infoscreen、awesome-e5、UFI-TOOLS

### 4.1 Enceka/infoscreen（最终采用）

- MIT 许可，给荣悦 E5（OpenWrt）上 320×480 屏幕用的信息屏。
- 页面：概览、信号、流量、短信、热点（含二维码、开关、密码）、设备、高级信息、高级设置、应用（插件）。
- 架构：
  - **前端**是纯网页 `root/usr/share/e5-infoscreen/www/`（`app.js`、`mobile.js`、`power-menu.js`、`transport.js` 等）。
  - **后端**是 ucode 脚本 `api.uc`，由独立的 uhttpd 跑在 `127.0.0.1:8088`。数据来自 ModemManager（`mmcli -J`）、ubus/uci、hostapd、`/sys`。
  - **显示**：`cage`（Wayland 合成器）+ `cog`（WPE WebKit）全屏打开 `http://127.0.0.1:8088/`。
- 关键判断：
  - **前端能原样复用**。`transport.js` 优先连 `ws://127.0.0.1:8089/rpc`，连不上会自动回退普通 `fetch`，所以只需实现 HTTP 的 `/api/*`。
  - **后端必须用安卓接口重写**，ucode、ubus、uci、ModemManager 在安卓上都没有。

### 4.2 r4ym0n/awesome-e5（参考，不直接用）

- 荣悦 E5（展锐 T158）的资源合集：刷机工具（spd_dump、sfd_tool）、BL 解锁研究、UFI-TOOLS、MiFi 测评等。
- 对本项目有参考价值的：双系统布局思路（Android 不动、另一 slot + TF 卡）、启动失败自动回退的设计。
- 不可迁移的：BROM/FDL/spd_dump 刷机链和 `BCAB` 启动控制块都是展锐专用。仓库里没有高通、postmarketOS、lk2nd 相关内容。

### 4.3 kanoqwq/UFI-TOOLS（评估后不采用）

- 中兴 F50/U30 Air 随身 WiFi 的增强管理后台，本身是安卓 APK，端口 2333。
- 几乎所有功能依赖中兴官方 goform 接口（`/goform/goform_set_cmd_process`）和 `sendat` 工具，换到讯飞机上要重写的部分比 infoscreen 还多，而且它没有本机屏幕界面。

---

## 5. 最终方案设计

写一个安卓 App **EasyTransScreen**（包名 `cn.corndog.easytrans`），一个 App 干三件事：

1. **本地 API 服务**：只监听 `127.0.0.1:8088`，返回 infoscreen 的静态页面，并按上游 `docs/API.md` 实现 `/api/*`。
2. **全屏 WebView 当桌面**：加载 `http://127.0.0.1:8088/`。
3. **热点守护**：开机自动开热点，被关就重开。

通过 **Magisk 模块**装成系统特权应用（priv-app），以获得 `TETHER_PRIVILEGED` 等权限；同一个模块里顺便替换系统 WebView（见第 8 节）。

**完成标准**（动手前定下的）：
1. 插卡开机后不触屏，约 1 分钟内自动开 4G 数据和热点，屏幕显示 infoscreen。
2. 概览、信号、流量、热点、设备、在线设备、短信页显示真实数据；安卓上做不到的功能显示"不可用"，不报错。
3. 热点能上网；连续重启 3 次都能自动恢复；热点被关后能自动重开。
4. 讯飞应用停用后能一键恢复；卸载 Magisk 模块就回到原厂状态。

---

## 6. 实施第 0 步：备份关键分区

动任何东西之前先备份。基带相关分区（`modemst1`、`modemst2`、`fsg`、`persist`）里有 IMEI 和射频校准数据，丢了很难恢复。

脚本：`scripts/backup.sh`。用 `su` 读取 `/dev/block/bootdevice/by-name/<分区>`，经 `adb exec-out` 拉回电脑，再对比设备端和本地的 sha256。

备份的分区：

```
boot recovery persist modem modemst1 modemst2 fsg fsc dsp mcfg devinfo esim misc splash config
```

**踩坑 1：电脑上连了两台设备。** 第一次运行时 boot 校验不一致，得到的是 0 字节文件。原因是电脑上还连着一台 OPPO 手机（PKK110），adb 报 `more than one device`。修复：脚本里固定 `ANDROID_SERIAL=<SERIAL>`，之后所有脚本都只针对翻译机。

**踩坑 2：toybox 的 `dd` 不认 `bs=1M`。** 报 `dd: block size '1M': illegal number`。修复：直接用 `cat` 读块设备。

最终 15 个分区全部校验一致，共 300 MB，存放在 `backup/<SERIAL>/`，附 `SHA256SUMS`。

---

## 7. 搭工具链：不用 Gradle 的安卓构建

电脑上原本没有 JDK 和 Android SDK。为了尽量轻量，没装 Android Studio 和 Gradle，只装了：

- `brew install openjdk@17`
- `brew install --cask android-commandlinetools`
- `sdkmanager "platforms;android-27" "build-tools;34.0.0"`（API 27 对应 Android 8.1）

构建脚本 `scripts/build-apk.sh` 的流程：

1. 下载 ZXing core 3.5.3（生成二维码用），用 Maven Central 官方 sha1 校验。
2. `javac` 先编译隐藏 API 的"桩"（见第 10 节），只用于编译，不进 APK。
3. `javac` 编译 App 源码（Java 8 语法）。
4. `d8` 生成 dex（含 ZXing）。
5. `aapt2 link` 打包 manifest 和 assets。
6. `zipalign`，再用 `apksigner` 签名（固定使用 `~/.android/easytrans.keystore`，保证以后能覆盖升级）。

**踩坑 3：lambda 编译失败。** 报 `Unable to find method metafactory`，因为 `android.jar` 里没有 `LambdaMetafactory`。修复：bootclasspath 加上 build-tools 自带的 `core-lambda-stubs.jar`。

另外，原计划用 Kotlin，实际改用 Java，这样不需要 Gradle 和 Kotlin 编译器。

---

## 8. 关键发现：系统 WebView 太老

查设备 WebView 版本：

```
Current WebView package (name, version): (com.android.webview, 61.0.3163.98)
```

Chrome 61 是 2017 年的版本，不支持 infoscreen 前端大量使用的 `?.`、`??`、`AbortController` 等新语法和接口，前端会直接跑不起来。

可选方案：

- 用 esbuild 把上游 JS 降级到 Chrome 61：语法能降，但很多 API 和 CSS（比如 flex `gap`）补不全，还要长期维护补丁。**放弃。**
- **替换系统 WebView（采用）**：Chromium 官方快照（`chromium-browser-snapshots` 存储桶）里带有 `SystemWebView.apk`，包名正好是 `com.android.webview`，可以直接替换系统自带的那个。

版本选择：Chrome 139 起最低要求 Android 10，所以选 M138 分支点附近的快照 **`Android/1465706`**：

```
package: name='com.android.webview' versionName='138.0.7204.0'
sdkVersion:'26'
native-code: 'armeabi-v7a'
```

最低 API 26，32 位 ARM，正好匹配这台机器。来源是 Google 官方构建，没有用第三方打包的 WebView。

---

## 9. 读懂上游接口，用安卓重写后端

通读上游 `api.uc`（约 1800 行）、`settings.uc`、`docs/API.zh-CN.md` 和前端里的调用，整理出前端真正用到的接口和字段。

`/api/status` 是核心，前端每 2 秒读一次。结构如下：

```
sims[]（每个卡槽）, time, boot, tz_offset, clock,
modem{present,state,operator,registration,tech,radio_label,quality,sim,signal{rsrp,rsrq,snr},cell,neighbours,sim_card,qos},
wan{up,uptime,ipv4,ipv6,ipv6_prefix,dns}, traffic{rx_total,tx_total,rx_rate,tx_rate},
wifi{ssid,enabled,up,pending,state,error,channel,band,secured,hidden,qr_revision},
clients[], battery{capacity,status,current_ma,voltage_mv,limit,paused,online},
usb, system{uptime,load,mem_*,disk_*,temperatures,lan_ip}, screen{…30 多个界面配置…},
sms{unread[],hidden_revision,screen}, notifications[]
```

上游接口与安卓数据源的对应关系：

| 上游接口 | 安卓实现 |
|---|---|
| `modem`、`sims` | `TelephonyManager`、`SubscriptionManager`；每张卡一个 `PhoneStateListener`；`getAllCellInfo()` 取 LTE 服务小区（PCI、EARFCN 换算频段、RSRP/RSRQ/SINR） |
| `wan` | `ConnectivityManager` 找蜂窝网络，读 `LinkProperties` 里的地址和 DNS |
| `traffic` 与 `/traffic` | `TrafficStats.getMobileRx/TxBytes` 算实时速率；App 自己按天落盘记账，代替 vnstat；内网流量读热点网卡的计数 |
| `wifi`、`/qr`、`/wifi-key`、`POST /wifi` | 隐藏 API `getWifiApState`、`setWifiApConfiguration`、`startTethering`；二维码用 ZXing 生成 SVG |
| `clients`、`/devices` | root 执行 `iw dev wlan0 station dump`（在线状态和信号）+ 读 `/data/misc/dhcp/dnsmasq.leases`（IP 和主机名）；拉黑用 `iptables FORWARD -m mac` |
| `battery` | `/sys/class/power_supply/battery/*`。高通电量计**负值表示充入**，上游约定正值为充入，所以取反 |
| `system.temperatures` | `/sys/class/thermal`。单位要按名字区分：`tsens_*` 是 0.1°C，`pa/xo/case_therm` 是 °C，其余是 m°C |
| `screen`、`POST /backlight` | 配置存 JSON（代替 uci）；亮度写 `Settings.System`；亮度 0 时执行 `input keyevent 223` 息屏，亮屏时执行 `224` |
| `/sms*` | `content://sms/inbox`；写操作需要 `appops WRITE_SMS allow`；发送用 `SmsManager.sendMultipartTextMessage` |
| `/identity` | `getImei`、`getSimSerialNumber`、`getSubscriberId`、`getLine1Number` |
| `/advanced`、`/settings/*` | 只提供安卓能做的项（见下） |
| 蓝牙、AT、频段锁、商店、插件、在线更新、USB、音量 | 返回 `available:false` 或空列表，界面显示不可用 |

设置分类（`SettingsApi.java`）：

- **网络**：移动数据开关、数据卡切换、网络模式（9 = 4G/3G/2G、11 = 仅 4G、10 = 全网通、22 = 全模式）、热点 TTL 修正、重新连接。
- **热点**：查看 SSID 和密码、生成新密码、频段、隐藏网络。
- **设备管理**：沿用上游的 `devices` 视图。
- **屏幕**：亮度、自动息屏、语言。
- **界面与锁屏**、**底部导航**：与上游一致。
- **系统**：秒针显示、版本信息、清除流量记录、重启、关机。
- **关于**：保留上游作者、MIT 许可和赞赏码。

---

## 10. App 结构与各模块实现要点

```
android/
├── AndroidManifest.xml          priv-app 权限、HOME 桌面、开机广播
├── stubs/android/net/ConnectivityManager.java   隐藏 API 编译桩（不进 APK）
├── assets/
│   ├── UPSTREAM.md              上游来源和 commit
│   └── www/                     上游前端原文件 + android.css / android.js 适配
└── src/cn/corndog/easytrans/
    ├── HomeActivity.java        全屏 WebView 桌面
    ├── CoreService.java         前台服务：HTTP、热点守护、流量记账
    ├── BootReceiver.java        开机启动服务
    ├── HttpServer.java          极简 HTTP/1.1（只听 127.0.0.1）
    ├── Api.java                 /api/* 路由、状态汇总、二维码、设备管理
    ├── SettingsApi.java         设置分类
    ├── Modem.java               基带/双卡/小区
    ├── Hotspot.java             热点（隐藏 API）
    ├── Traffic.java             按天流量记账
    ├── Sms.java                 短信
    ├── Config.java              JSON 配置（代替 uci）
    └── Sys.java                 sysfs 读取 + 常驻 root shell
```

各模块的实现要点：

- **隐藏 API 怎么编译**：`ConnectivityManager.startTethering(int, boolean, OnStartTetheringCallback, Handler)` 的回调是个隐藏的抽象类，反射没法实现它。做法是写一个同名桩类放在 bootclasspath 的最前面，只用于编译。运行时调用的是系统真类。Android 8.1 还没有隐藏 API 限制（那是从 9 开始的）。
- **热点配置**：用反射调用 `setWifiApConfiguration`，安全类型是 WPA2-PSK（KeyMgmt 值 4），频段字段是 `apBand`。
- **双卡监听**：8.1 的 `PhoneStateListener` 默认跟随默认卡，需要用反射把它的 `mSubId` 改成目标卡。
- **root shell**：只开一个常驻的 `su` 进程，每条命令后加结束标记再读输出，避免每 2 秒的状态轮询都新起一个 `su`。
- **首页注入**：返回 `index.html` 时插入 `android.css` 和 `android.js`，不改动上游文件。`android.css` 隐藏了电源菜单里的"切换到 Android"按钮。
- **视口**：屏幕 480 px、density 240，所以 CSS 视口正好是 320 px 宽，和上游设计宽度一致，不需要额外缩放。
- **返回键**：映射成 Backspace（上游把它当"返回"）。
- **默认热点**：SSID 为 `EasyTrans-<序列号后 4 位>`，密码随机 12 位。可以用 `scripts/set-wifi.sh` 修改，它调用本仓库扩展的 `POST /api/android/wifi-config`。

---

## 11. Magisk 模块：无损改系统

`magisk-module/easytrans-hotspot/`：

- `system/priv-app/EasyTransScreen/`：App（打包时放入）。
- `system/etc/permissions/privapp-permissions-easytransscreen.xml`：特权权限白名单。本机 `ro.control_privapp_permissions` 为空，不会强制检查，但还是写全了。
- `system/app/webview/webview.apk` 加 `.replace`：整个目录替换为 M138 WebView。
- `customize.sh`：安装时删除 `/data/system/package_cache/*/webview-*`（原因见第 12 节）。
- `service.sh`（开机完成后执行）：
  - 第一次运行时把原有的系统设置值记到 `/data/adb/easytrans-prev-settings`，原来的桌面记到 `easytrans-prev-home`。
  - 用 `pm grant` 授予运行时权限（电话、定位、短信）；`appops` 允许写短信和系统设置；加入电池优化白名单。
  - `tether_dun_required=0`（去掉运营商的 DUN 热点限制），`mobile_data_always_on=1`，关闭锁屏，系统息屏超时设为 30 分钟兜底（平时由信息屏自己控制息屏）。
  - 设为默认桌面，拉起服务和界面。
- `uninstall.sh`：恢复原来的桌面（KISS）和被改动的系统设置。

打包脚本 `scripts/build-module.sh` 生成 `build/easytrans-hotspot.zip`，约 102 MB，主要是 WebView。

---

## 12. 安装上机与踩坑

**踩坑 4：安全策略拦截。** 第一次自动安装 Magisk 模块时被安全策略拦下，因为这一步会改系统层。暂停后向用户说明情况；用户确认，并拔掉了那台 OPPO 手机后，才继续安装。

安装和重启后检查：

- ✅ App 已作为 priv-app 安装（`codePath=/system/priv-app/EasyTransScreen`），权限都已授予，服务在跑，已是默认桌面。
- ❌ WebView 仍是 61。
- ❌ 热点没开，日志一直显示 `hotspot is 11, starting (attempt N)`。

**踩坑 5：WebView 替换没生效——包解析缓存。**

```
PackageManager: /system/app/webview changed; collecting certs
PackageManager: System package com.android.webview signature changed; retaining data.
PackageManager: Finished scanning system apps … cached: 89
```

文件已经换成新的，但 PackageManager 用的是 2024 年留下的解析缓存 `/data/system/package_cache/<hash>/webview-65`，版本号还是 61。修复：删除这个缓存再重启。这一步已经写进 `customize.sh`。

**踩坑 6：自己的命令写错，导致重启没执行。** 第一次删缓存时把 `rm …; cp /dev/null /dev/null` 和 `&& adb reboot` 串在一起，`cp` 返回非零，结果没有重启。检查日志时间戳才发现，修正后重新执行。

**踩坑 7：热点卡在被崩溃的主线程上。** 日志里有旧 WebView 在 `WebViewFactory.getProvider` 抛出的空指针。热点调用最初是 `post` 到主线程执行的，主线程被这个崩溃卡住，`startTethering` 从来没执行，系统里也没有任何 tethering 日志。修复：`Hotspot` 改用独立的 `HandlerThread`，不再受界面和 WebView 影响。

修复后重启：

```
Current WebView package (name, version): (com.android.webview, 138.0.7204.0)
wlan0 - TetheredState - lastError = 0
inet 192.168.43.1/24 … wlan0
EasyTrans: tethering started
```

---

## 13. 验证结果

| 验证项 | 结果 |
|---|---|
| WebView 升级 | ✅ 138.0.7204.0 |
| 开机自动开热点 | ✅ 连续 3 次重启都成功；最后一次在开机完成后约 17 秒进入 TetheredState |
| 信息屏为桌面 | ✅ 开机进入 infoscreen 锁屏，上滑解锁 |
| 页面显示 | ✅ 截图检查了概览、信号（双卡状态）、流量（按天统计）、热点（二维码、开关、显示密码）、设置 |
| 实时数据 | ✅ 电池 94%、充电中、29.5°C、+297 mA、4.39 V；IMEI 读取正常；无卡时显示"无 SIM 卡" |
| API 接口 | ✅ 18 个接口全部返回 200，包括 status、devices、qr、sms、traffic、advanced、identity、各设置分类、update、plugins、wifi-key、bluetooth |
| 设置写入 | ✅ `POST /api/settings/system` 修改秒针显示后能正确读回 |
| 息屏和亮屏 | ✅ 亮度 0 时进入 Dozing，再设 120 时回到 Awake |
| 热点守护 | ✅ 用 `svc wifi enable` 抢占后，约 20 秒自动重开 |
| 崩溃或无响应 | ✅ 重启后日志里 0 次 |
| 内存 | 可用约 1.1 GB |

没测的：Mac 只有 WiFi 一个网络出口，切换去连热点会断掉操作会话，所以没有用 Mac 连接热点；设备里也没有 SIM 卡，4G 上网同样没测（见第 17 节）。

---

## 14. 精简系统应用

所有停用都用 `pm disable-user --user 0`，可以用 `scripts/restore-apps.sh` 一键恢复。清单在 `scripts/disabled-apps.txt`。

**第一批：讯飞翻译相关（11 个）**
讯飞桌面、翻译服务、OCR、口语学习、SOS、电脑助手、个人中心、日志服务、定位、应用商店、下载器。

另外，`com.iflytek.softsim`、`globalroaming`、`globalconfig`、`inputmethod` 和开机向导原本就是停用状态。

**第二批：与热点无关的原厂系统应用（18 个，即"绿灯组"）**
打印（bips、printspooler、printservice.recommendation）、蓝牙 MIDI、小贴士、HTML 查看器、配套设备管理、企业设备管理、ANT+、Pico TTS、无线投屏、来电转移、perfdump、QMMI 工厂测试、FIDO 加密服务、安全界面、SVI、色彩服务。

**第三批：用户逐项确认的（10 个）**
高通定位、OpenWnn 输入法、`com.softsim.control`、高通 LPA（eSIM 管理），以及用户自装的翻译启动器、设置入口、CPU 信息、Activity 启动器、Material Files 和它的插件。

每批停用后都重启验证过：热点自动开启，信息屏正常，没有崩溃。目前共停用 44 个应用。

需要注意的副作用：

- 系统里已经**没有输入法**。需要打字时运行 `adb shell pm enable jp.co.omronsoft.openwnn`。
- `softsimapdus` 是 init 服务，停用应用关不掉它，目前在空跑，占用很小。
- 刻意保留的：电话和基带全套、运营商配置、SIM 卡设置、自动注册（电信卡需要）、SystemUI、设置、Shell、Magisk，以及 KISS 桌面（卸载模块后会恢复到它）。

---

## 15. 番外：讯飞的软 SIM 是怎么实现的

**有没有 eSIM？** 没有标准 eSIM：

- 系统没有声明 `android.hardware.telephony.euicc` 功能。
- 系统记录里的卡都是 `isEmbedded=false`。

它用的是讯飞自己的 **softSIM**：

- 开机由 `/vendor/etc/init/hw/init.qcom.rc` 启动 `service softsimapdus /vendor/bin/softsimapdus`（user radio），数据目录是 `/data/usim`。
- 程序里能看到这些字符串：
  - `/dev/socket/qmux_radio/apdu_client_socket`：基带通过高通的远程 SIM 通道，把 APDU 指令转给它。
  - `AKA_milenage_f1`、`f2345`、`res`、`ck`、`ik`、`autn`、`sqn`：在软件里实现 USIM 的 Milenage 鉴权。
  - `AP_USIM_SOCKET_INS_ID_ADD_PROFILE` / `…_ADPU`：由上层 App 写入卡的配置。
- `com.softsim.control`（`/system/app/softsim263`）加上 `libsoftsim_for_jni.so`（有 `sendAPDURequestToLogic` 和 `RijndaelEncrypt`）负责下发配置。
- 历史记录里有 6 张 "CARD 2"，卡号以 `8985…`（已省略） 开头，号段 MCC 454 / MNC 12（中国移动香港），当时显示的运营商是 KDDI。这说明讯飞的全球流量是云端下发一张中国移动香港的卡，在当地漫游上网。
- `esim` 分区（5 MB，ext4，挂在 `/esim`）是空的，卡的信息由云端实时下发。

**能不能用自己的 eSIM 跑这个软 SIM？** 底层可以跑任何一套 IMSI + Ki + OPc，但拿不到运营商卡的这些密钥：

- 运营商 eSIM 的配置文件，是按 GSMA 规范（SGP.22）加密给经过认证的 eUICC 芯片的，软件模拟的卡没有认证证书，下载不了。
- 实体 USIM 的 Ki 读不出来，Milenage 算法也没有可利用的弱点。
- 把运营商号码搬到软件里跑，通常违反合同和相关规定。

合规的玩法是自建私有 LTE（比如 Open5GS），自己设定 Ki。

**OPPO 等普通安卓手机** 上需要基带支持远程 SIM 通道，还要解锁 Bootloader、改通信层和 SELinux 策略，基本不可行。

**想在翻译机上用自己的 eSIM**，现实方案是：在实体卡槽插一张实体 eSIM 卡（9eSIM、eSTK.me 之类），再用 OpenEUICC 管理。可以作为后续改进（见第 17 节）。

---

## 16. 提交与仓库

- 新建**私有**仓库 `aoyamashou/easytrans-hotspot`。
- 本地工作目录属于一个共用的 General 仓库，里面有一篇无关的旧文档。所以推送时只取本项目的文件（排除 `docs/`），用 `git commit-tree` 生成独立历史，推到新仓库的 `main`。
- `backup/` 按用户要求一起推送。boot、recovery、modem 镜像在 64–84 MB 之间，GitHub 会警告超过 50 MB 的建议上限，但能推上去。⚠️ 这些分区里有 IMEI 和基带校准数据，**仓库必须保持私有**。
- `build/`（APK、102 MB 的模块包、WebView）没有提交。模块包超过了 GitHub 100 MB 的单文件上限，需要时用 `scripts/build-module.sh` 重新生成。
- 提交说明一律使用中文格式，写清需求、实现思路、验证结果和未测项。

---

## 17. 未完成 / 待验证事项

- [x] **插入有流量的 SIM 卡**，验证 4G 注册和热点上网：换成日本运营商的卡后由用户实测正常（见第 20 节）。
- [x] **用手机连接热点上网**：用户实测正常。
- [ ] 信号页各项读数、流量记账、"在线设备"列表、踢人和拉黑的逐项核对。
- [ ] 待机耗电对比：用 `dumpsys batterystats` 比较改造前后 1 小时的耗电。
- [ ] 短信收、标记已读、删除、发送的实测（需要 SIM 卡）。
- [ ] TTL 修正：本机内核是否带 `TTL` target 还没验证。
- [ ] 可选：开机时停掉 `softsimapdus`；把 OpenEUICC 集成进模块，支持实体 eSIM 卡；APN 编辑。

---

## 18. 回滚手册

1. **卸载模块**：Magisk → 模块 → 移除"EasyTrans 随身 WiFi" → 重启。原来的 WebView、桌面（KISS）和被改动的系统设置会自动恢复。
2. **恢复应用**：运行 `./scripts/restore-apps.sh`，启用全部 44 个被停用的应用。
3. **分区级恢复（极端情况）**：用 `backup/<SERIAL>/*.img` 写回对应分区，先对照 `SHA256SUMS` 校验。基带相关分区只在 IMEI 或基带损坏时才写回。

---

## 19. 经验总结

1. **先实测，再看文档。** 一开始的设想（照 e5-linux 刷 OpenWrt）建立在"同类设备"的假设上。一条 `getprop` 就发现芯片完全不同，整个方向随之改变。
2. **先备份，再动手。** 基带分区的备份既便宜又关键，而且要校验哈希。这次就靠校验发现了"连着两台设备"导致的空文件。
3. **复用前端，重写后端。** infoscreen 的前端和后端之间只靠 HTTP 接口通信，所以只要按接口约定换一套后端，就能把 OpenWrt 上的界面原样搬到安卓上。
4. **旧系统的瓶颈常在 WebView。** Android 8.1 自带的 WebView 61 跑不动现代前端；用官方 Chromium 快照里的 M138（最后一个支持 Android 8 的版本）替换是最干净的办法。
5. **系统层替换要注意缓存。** Android 8.1 的 PackageManager 解析缓存会让"文件换了、版本不变"，需要清掉 `package_cache`。
6. **关键逻辑不要放在界面主线程。** 热点守护被 WebView 崩溃连带卡住，换到独立线程后问题就消失了。
7. **所有改动都要能撤回。** Magisk 模块加上记录原值的 `service.sh` / `uninstall.sh`，再加上 `disable-user` 而不是删除应用，保证随时能回到原厂状态。

---

## 20. 补记：插 SIM 卡实测

### 20.1 第一张卡：中国电信卡，被网络拒绝

插入后的现象：

- 卡识别正常。槽 1 显示"中国电信"，IMSI 号段 204-04（中国电信卡境外漫游用的号段），系统也已把它设为数据卡。
- 但一直"没有服务"。RIL 日志反复出现：

  ```
  DATA_REGISTRATION_STATE {.regState = REG_DENIED, .rat = 0, .reasonDataDenied = 8, …}
  ```

- 用 AT 指令只读查询（`/dev/smd7`）：`+CEREG: 0,0`、`+COPS: 2`、`+CEER: EMM attach failed`。

分析过程：

- 先排除了卡槽被系统禁用：`QtiUiccCardProvisioner` 显示 `isUiccProvisioned = true`。
- 原因码 #8 的意思是"不允许 EPS 和非 EPS 服务"，也就是网络拒绝这张卡接入。被拒后，基带会把这张卡视为无效，直到下次开机或重新插卡，因此看起来像停在 `COPS: 2`。
- 设备在日本，中国电信卡要靠漫游接入当地网络，所以最可能的原因是**这张卡没开通国际漫游**。

用户确认：这张卡确实没开通国际漫游。结论是卡的问题，不是机器的问题。

顺带的一项设置：这张卡在系统里的数据漫游开关 `data_roaming7` 原本是 0，已改为 1。这个开关只对这张卡生效。

### 20.2 踩坑 8：在 RIL 使用的端口上发 AT 指令，导致系统重启

现象：为了让基带重新注册，我切了一次飞行模式，然后每隔 10 秒往 `/dev/smd7` 发一次 `AT+CEREG?;+COPS?;+CEER`。期间设备**在约 2 分钟内自己重启了 3 次**，每次相隔约 40 秒。dropbox 里有对应的 `SYSTEM_BOOT` 记录，还有大量 `system_server_wtf`。

判断：重启时间和 AT 查询吻合。最可能的原因是同时在 RIL 正在用的 smd 端口上读写（用 `cat` 抢读回包），干扰了基带或通信层，引发系统级重启。另外，飞行模式切换时热点守护又在重开热点，也可能叠加触发了 wcnss 的系统级重启（这台机器 wcnss 的 `restart_level` 是 SYSTEM）。

处理：停止所有 AT 操作后，设备持续稳定，热点自动恢复。

教训：**不要在运行中的安卓上，直接对 RIL 正在占用的 `/dev/smd*` 端口发 AT 指令**。查基带状态应该看 RIL 日志（`logcat -b radio`）和 `dumpsys telephony.registry`。真要发 AT，应该走 RIL 提供的正规通道，或者在没有 RIL 的环境下进行。

### 20.3 第二张卡：日本运营商卡，验证通过

换上日本运营商的 SIM 卡后，用户实测**一切正常**：自动注册 4G，用手机连热点能上网。

这次换卡没有改动任何代码或配置。开机自动注册、数据常开、热点共享这些流程，都是按改造时的设计自动完成的。
