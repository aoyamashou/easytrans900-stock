# 第 2 步：改造成 4G 随身 WiFi

前提：已完成第 1 步 Root。教程：https://forum.unlocknote.com/t/topic/60

保留原厂安卓，用一个 Magisk 模块实现：开机自动开 4G 数据和 WiFi 热点，屏幕显示社区项目 [Enceka/infoscreen](https://github.com/Enceka/infoscreen)（MIT）的信息屏。卸载模块并运行 `scripts/restore-apps.sh` 即可恢复原厂。

## 本目录

| 路径 | 说明 |
|---|---|
| `JOURNEY.md` | 全过程记录：选路线、备份、WebView 升级、Magisk 模块、踩坑、插 SIM 卡实测。序列号已隐去。 |
| `scripts/` | 备份、构建、安装、精简、恢复、改热点密码。使用前先 `export ANDROID_SERIAL=你的设备序列号`。 |
| `magisk-module/easytrans-hotspot/` | Magisk 模块模板：priv-app 权限白名单、开机脚本、卸载恢复 |

## 没有包含的内容

- **安卓 App 源码**（`android/`）：未在此公开，`build-apk.sh`、`build-module.sh` 因此不能直接构建。
- **分区备份**：含 IMEI 与基带校准，不能公开。**动手前请务必备份你自己机器的分区**，用 `scripts/backup.sh`。

## 说明

- 模块把系统 WebView（v61）替换为 Chromium 官方快照 Android/1465706 的 M138 SystemWebView，M138 是最后一个支持 Android 8 的版本。
- 默认热点名为 `EasyTrans-<序列号后4位>`，密码随机 12 位，在屏幕“热点”页查看。
- 安卓上不支持的上游功能：蓝牙、AT 指令、频段锁、应用商店和插件、在线更新、USB 网络共享、充电上限、双系统切换。
- 不要在 RIL 占用的 `/dev/smd*` 端口上发 AT 指令，会导致系统连续重启。
