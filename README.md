# 讯飞翻译机 EasyTrans 900 改造资料

讯飞翻译机 EasyTrans 900（高通 SDM450，Android 8.1，纯 32 位）的改造资料，分两步：

| 步骤 | 内容 | 教程 |
|---|---|---|
| [`step1-root/`](step1-root) | 解锁拿 Root：原厂 boot / recovery、32 位 Magisk 补丁 boot、Magisk APK、调查记录 | https://forum.unlocknote.com/t/topic/59 |
| [`step2-hotspot/`](step2-hotspot) | 改造成 4G 随身 WiFi：过程记录、脚本、Magisk 模块 | https://forum.unlocknote.com/t/topic/60 |

## 快速入口

- 只想回滚 Root：看 [`step1-root/README.md`](step1-root/README.md) 的“回滚 Root”一节。
- 只想拿 Root：用 `step1-root/easytrans900-boot-patched-32.img`，同一份说明里有命令。

## 注意

- 镜像来自作者自己的机器，只适用于同型号同固件，刷写有风险，后果自负。
- 仓库不含任何 IMEI、序列号、基带校准类分区，请勿公开你自己的这类备份。
- 镜像是讯飞的原厂固件，仅供个人备份和回滚用途。
