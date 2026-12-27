# 第 1 步：解锁拿 Root（镜像与记录）

讯飞翻译机 EasyTrans 900 的 boot 镜像：原厂版用于回滚，32 位 Magisk 补丁版可以直接刷入拿 Root。

- 设备：iFLYTEK EasyTrans 900（FCC ID 2AMI5-EASYTRANS-900），高通 SDM450，Android 8.1.0（纯 32 位），eMMC 非 A/B
- 来源：作者自己的机器，2026-06-22 通过 EDL（9008）只读导出，导出后未做任何修改
- 教程：[讯飞翻译机 EasyTrans 900 解锁拿 Root 完整笔记](https://forum.unlocknote.com/t/topic/59/1)

## 文件

教程：https://forum.unlocknote.com/t/topic/59

| 文件 | 大小 | SHA256 |
|---|---|---|
| `easytrans900-boot.img` | 67108864 字节 | `d26e59092bda991268a2039b979d783e13edc393915409cd97d3e589d041dec1` |
| `easytrans900-recovery.img` | 67108864 字节 | `fc759882d3e438323f5dec47b3bf822f06e58188abd230e794e08f2f4b9c6616` |
| `easytrans900-boot-patched-32.img` | 67108864 字节 | `2c18e2ed47dd576873dd3d467cd40759ca09789a9ce79de0f25f334c6b05b49b` |
| `Magisk-v30.7.apk` | 25278536 字节 | `40729525e298a11dad6e13586a29efa48a48e97cbf00203798e8047d1c710cb2` |

- `easytrans900-boot` / `easytrans900-recovery`：原厂镜像，回滚用。
- `easytrans900-boot-patched-32.img`：用 Magisk v30.7 的 armeabi-v7a（32 位）版，对上面的原厂 boot 打补丁得到，刷入即可 Root。这台机器芯片虽是 64 位，内核和用户空间都是纯 32 位，不要用 64 位 Magisk。
- `Magisk-v30.7.apk`：打补丁和 Root 后管理用的 Magisk 版本。新版 Magisk 可能不再支持 Android 8，留在这里备用；官方下载：https://github.com/topjohnwu/Magisk/releases

校验：`shasum -a 256 -c SHA256SUMS`（Linux 用 `sha256sum -c SHA256SUMS`）

镜像不含序列号、IMEI 等设备唯一信息。

## 直接拿 Root

只适用于同型号同固件、且 Bootloader 已解锁的机器。先备份自己机器的 boot 和 recovery。

```bash
fastboot getvar unlocked          # 应显示 yes
fastboot boot easytrans900-boot-patched-32.img   # 先临时启动测试，如果不支持再直接刷
fastboot flash boot easytrans900-boot-patched-32.img
fastboot reboot
```

开机后安装 `Magisk-v30.7.apk`，打开能看到已安装即为成功。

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

## 调查记录（`notes/`）

| 文件 | 说明 |
|---|---|
| `EASYTRANS900_ROOT_NOTES.md` | 在 Mac 上的调查笔记：设备信息、fastboot / EDL 现象、哪些方法不行。序列号已隐去。只写到“Mac 上 Sahara 握手超时，转 Linux”为止。 |
| `edl-handshake-log.txt` | 在 Linux 上用 bkerler/edl 的 EDL 握手记录：HWID、PK_HASH、所用 Firehose Loader、eMMC 信息。设备序列号已隐去。 |
| `build.prop`、`prop.default` | 原厂系统属性 |
| `51-edl.rules` | Linux 的 udev 规则（9008 / fastboot） |
