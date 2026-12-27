# 第 2 步：改造成 4G 随身 WiFi

前提：已完成第 1 步 Root。教程：https://forum.unlocknote.com/t/topic/60

保留原厂安卓，用一个 Magisk 模块实现：开机自动开 4G 数据和 WiFi 热点，屏幕显示社区项目 [Enceka/infoscreen](https://github.com/Enceka/infoscreen)（MIT）的信息屏。卸载模块并运行 `scripts/restore-apps.sh` 即可恢复原厂。

## 本目录

| 路径 | 说明 |
|---|---|
| `JOURNEY.md` | 全过程记录：选路线、备份、WebView 升级、Magisk 模块、踩坑、插 SIM 卡实测。序列号已隐去。 |
| `scripts/` | 备份、构建、安装、精简、恢复、改热点密码。使用前先 `export ANDROID_SERIAL=你的设备序列号`。 |
| `android/` | 安卓 App `cn.corndog.easytrans`（EasyTransScreen）源码，不用 Gradle：信息屏后端、桌面、热点守护。前端是上游 infoscreen（MIT，未修改），来源见 `android/assets/UPSTREAM.md` |
| `magisk-module/easytrans-hotspot/` | Magisk 模块模板：priv-app 权限白名单、开机脚本、卸载恢复 |

## 使用

先 `export ANDROID_SERIAL=你的设备序列号`（`adb devices` 可查）。

```bash
./scripts/backup.sh          # 先备份基带/IMEI 等分区到 backup/（只读）
./scripts/install.sh         # 构建 → 安装 Magisk 模块 → 重启
./scripts/debloat.sh         # 可选：停用讯飞翻译相关应用
./scripts/set-wifi.sh 名称 密码 # 修改热点名称和密码
```

## 回滚

1. 在 Magisk 里移除“EasyTrans 随身 WiFi”模块，然后重启。原桌面和被改动的系统设置会自动恢复。
2. 运行 `./scripts/restore-apps.sh`，重新启用讯飞应用。
3. 极端情况下，可以用你自己备份的 `backup/<序列号>/` 分区镜像恢复。

## 没有包含的内容

- **分区备份**：含 IMEI 与基带校准，不能公开。**动手前请务必备份你自己机器的分区**，用 `scripts/backup.sh`。

## 构建

`scripts/build-apk.sh` 编译 App，`scripts/build-module.sh` 打包成 Magisk 模块 zip，所需的 JDK 17、Android SDK（API 27 + build-tools 34.0.0）见 `JOURNEY.md` 第 7 节。首次构建会自动生成签名用的 keystore（保存在你本机，不在仓库里）。

## 说明

- 模块把系统 WebView（v61）替换为 Chromium 官方快照 Android/1465706 的 M138 SystemWebView，M138 是最后一个支持 Android 8 的版本。
- 默认热点名为 `EasyTrans-<序列号后4位>`，密码随机 12 位，在屏幕“热点”页查看。
- 安卓上不支持的上游功能：蓝牙、AT 指令、频段锁、应用商店和插件、在线更新、USB 网络共享、充电上限、双系统切换。
- 不要在 RIL 占用的 `/dev/smd*` 端口上发 AT 指令，会导致系统连续重启。
