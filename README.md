# 讯飞翻译机 EasyTrans 900：原厂镜像（回滚 Root 用）

讯飞翻译机 EasyTrans 900 拿 Root 后，想恢复成未 Root 的原厂状态，用这里的镜像。

- 设备：iFLYTEK EasyTrans 900（FCC ID 2AMI5-EASYTRANS-900），高通 SDM450，Android 8.1.0（纯 32 位），eMMC 非 A/B
- 来源：作者自己的机器，2026-06-22 通过 EDL（9008）只读导出，导出后未做任何修改
- 教程：[讯飞翻译机 EasyTrans 900 解锁拿 Root 完整笔记](https://forum.unlocknote.com/t/topic/59/1)

## 文件

| 文件 | 大小 | SHA256 |
|---|---|---|
| `easytrans900-boot.img` | 67108864 字节 | `d26e59092bda991268a2039b979d783e13edc393915409cd97d3e589d041dec1` |
| `easytrans900-recovery.img` | 67108864 字节 | `fc759882d3e438323f5dec47b3bf822f06e58188abd230e794e08f2f4b9c6616` |

校验：`shasum -a 256 -c SHA256SUMS`（Linux 用 `sha256sum -c SHA256SUMS`）

镜像不含序列号、IMEI 等设备唯一信息。

## 回滚 Root

1. 如果装过“随身 WiFi”改造模块：先在 Magisk 里卸载该模块并重启，再启用被停用的讯飞应用。
2. 设备进入 Fastboot 模式，确认 `fastboot getvar unlocked` 显示 `yes`。
3. 刷回原厂 boot：

```bash
fastboot flash boot easytrans900-boot.img
fastboot reboot
```

`recovery` 当时没有改过，通常不用刷；只有被误改时才执行 `fastboot flash recovery easytrans900-recovery.img`。

## 能恢复什么，不能恢复什么

- ✅ 去掉 Root：Magisk 随 boot 一起移除，系统回到未 Root 状态。
- ❌ Bootloader 仍是解锁状态：这台机器出厂就是解锁的，不会变回锁定。
- ❌ 不会恢复出厂设置：不碰 `userdata`，数据和系统设置保持不变。
- ❌ 第 1 步里的卸载模块、启用应用不能省，直接刷 boot 不会还原 `/data` 里的改动。

## 注意

- 只适用于同型号同固件的 EasyTrans 900，刷写前先备份自己机器的分区。
- 刷写有风险，后果自负。
- 镜像是讯飞的原厂固件，仅供个人备份和回滚用途。
