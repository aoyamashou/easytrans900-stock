# EasyTrans 900 Root Investigation Notes

Generated: 2026-06-22 16:40 JST

## Goal

Root an iFLYTEK EasyTrans 900 Android translation device so it can run custom software.

The current recommended next step is to continue from Linux, because macOS can enumerate the Qualcomm EDL device but cannot complete Sahara protocol communication.

## Device

- Device: iFLYTEK EasyTrans 900
- FCC ID: `2AMI5-EASYTRANS-900`
- Platform confirmed from board marking: Qualcomm `SDM450`
- Fastboot product string: `QC_REFERENCE_PHONE`
- Storage layout seen from fastboot: eMMC, non-A/B style partition table
- Device serial seen in fastboot/Android USB modes: `<SERIAL>`

## Useful Local Paths On Mac

Workspace:

```text
~/Dev/iFlytek
```

Downloaded Android Platform Tools:

```text
~/Dev/iFlytek/tools/platform-tools/
```

EDL tools prepared on macOS:

```text
~/Dev/iFlytek/tools/edl/
~/Dev/iFlytek/tools/edl-venv/
~/Dev/iFlytek/tools/qdl/
```

FCC internal-photo PDF and rendered images:

```text
~/Dev/iFlytek/tmp/pdfs/easytrans900-internal.pdf
~/Dev/iFlytek/tmp/fcc_images/
```

## ADB / Fastboot

ADB was installed from Google Android Platform Tools and works locally:

```text
Android Debug Bridge version 1.0.41
Version 37.0.0-14910828
Running on Darwin 27.0.0 (arm64)
```

Fastboot also works:

```text
fastboot version 37.0.0-14910828
```

Normal ADB mode has not been reached. The device settings do not expose Developer Options normally. Repeated tapping opens a debug-mode password prompt asking for an unknown code.

## Fastboot Mode Findings

The device entered fastboot successfully. Important output:

```text
serialno: <SERIAL>
product: QC_REFERENCE_PHONE
variant: MTP eMMC
kernel: lk
unlocked: yes
secure: no
```

Bootloader status:

```text
unlocked: yes
```

This is important: bootloader unlock is already done, so the cleanest Root route remains:

```text
obtain stock boot.img
patch with Magisk
test with fastboot boot magisk_patched.img if supported
then consider fastboot flash boot magisk_patched.img
```

Known fastboot partition data:

```text
partition-type: boot
partition-size: boot: 0x4000000
partition-type: recovery
partition-size: recovery: 0x4000000
partition-type: system: ext4
partition-size: system: 0x80000000
partition-type: vendor
partition-size: vendor: 0x72000000
partition-type: userdata: ext4
partition-size: userdata: 0x1e7d79e00
partition-type: cache: ext4
partition-size: cache: 0x80000000
```

The device appears to be non-A/B:

```text
current-slot:
has-slot:boot:
```

Fastboot commands that were tried and did not work:

```text
fastboot fetch boot easytrans900-boot.img
```

Result:

```text
fastboot: error: Unable to get max-fetch-size. Device does not support fetch command.
```

Fastboot EDL switching commands tried and unsupported:

```text
fastboot reboot edl
fastboot oem edl
fastboot oem reboot-edl
fastboot oem reboot_edl
fastboot oem dload
fastboot oem emergency
```

Typical result:

```text
FAILED (remote: 'unknown command')
```

## USB Modes Observed

### Fastboot

Fastboot mode appeared as:

```text
USB Product Name: Android
USB Vendor Name: Google
idVendor: 0x18d1
idProduct: 0xd00d
serial: <SERIAL>
```

`fastboot devices -l` showed:

```text
<SERIAL> fastboot usb:1048576X
```

### Android File-CD Gadget Mode

Another Android USB mode appeared as:

```text
USB Vendor ID: 0x05c6
USB Product ID: 0xf001
Product: Android
Vendor: Android
Serial: <SERIAL>
Device name: File-CD Gadget
Read-only virtual optical disk: about 156 MB
```

USB descriptors:

```text
Device 05c6:f001
manufacturer=Android
product=Android
serial=<SERIAL>
config 1 interfaces 2
  interface 0: class=03 subclass=00 proto=00 endpoints=2
  interface 1: class=08 subclass=06 proto=50 endpoints=2
```

This looked like a driver-install / virtual-CD mode. Ejecting the virtual disk did not switch it to ADB or EDL.

### Qualcomm EDL / 9008

The useful low-level mode is:

```text
QUSB__BULK
USB Vendor ID: 0x05c6
USB Product ID: 0x9008
Manufacturer: Qualcomm CDMA Technologies MSM
Speed: 480 Mb/s
Serial: Not Provided
```

macOS USB tree showed:

```text
QUSB__BULK@00100000
USB Product Name: QUSB__BULK
USB Vendor Name: Qualcomm CDMA Technologies MSM
idVendor: 1478
idProduct: 36872
```

Decimal values correspond to:

```text
idVendor 1478 = 0x05c6
idProduct 36872 = 0x9008
```

Raw USB descriptor in EDL mode:

```text
05c6:9008
config 1 interfaces 1
interface 0: class=ff subclass=ff proto=ff
  ep in:  0x81 bulk max 512
  ep out: 0x01 bulk max 512
```

## EDL Tooling Tried On macOS

### bkerler/edl

Repository cloned:

```text
https://github.com/bkerler/edl.git
```

Python virtual environment:

```text
~/Dev/iFlytek/tools/edl-venv
```

Dependencies installed successfully.

Commands tried:

```bash
python tools/edl/edl.py --vid=0x05c6 --pid=0x9008 printgpt --memory=emmc --skipstorageinit
python tools/edl/edl.py --vid=0x05c6 --pid=0x9008 nop --debugmode
python tools/edl/edl.py --vid=0x05c6 --pid=0x9008 secureboot --debugmode
```

The tool detects the device:

```text
main - Trying with no loader given ...
main - Waiting for the device
main - Device detected :)
```

But then it times out repeatedly:

```text
DeviceClass - [LIB]: Timed out
DeviceClass - [LIB]: [Errno 60] Operation timed out
```

### qdl

Repository cloned and built locally:

```text
https://github.com/danielkutik/qdl.git
```

Built executable:

```text
~/Dev/iFlytek/tools/qdl/build/qdl
```

`qdl list` result:

```text
05c6:9008    (none)
```

`qdl ramdump --debug` result:

```text
qdl version f540e59
USB: using out-chunk-size of 1048576
Flashing device (PID 0x9008)
failed to read sahara request from device
```

### Raw USB Probe

Direct libusb access confirmed endpoints:

```text
in=0x81
out=0x01
```

Raw read and write attempts timed out:

```text
initial read err USBTimeoutError(60, 'Operation timed out')
reset_state write err USBTimeoutError(60, 'Operation timed out')
reset_req write err USBTimeoutError(60, 'Operation timed out')
hello_rsp_command write err USBTimeoutError(60, 'Operation timed out')
hello_rsp_image write err USBTimeoutError(60, 'Operation timed out')
```

Conclusion: macOS can enumerate the 9008 USB device, but cannot complete Sahara communication. The device does not send the initial Sahara HELLO to the tested clients on this setup.

## Chip / Loader Direction

Board marking confirmed by visual inspection:

```text
Qualcomm SDM450
```

Relevant mappings in bkerler/edl:

```text
SDM450 -> MSM ID 0x09A0E1
SDM450 -> secgen[5]
SDM450 -> eMMC
```

Likely loader family to investigate on Linux:

```text
prog_emmc_firehose_8953_ddr.mbn
prog_emmc_firehose_sdm450_ddr.mbn
```

Do not blindly flash with a random loader. First use it only to establish Firehose mode and read GPT / boot.

## Firmware Search Status

No public EasyTrans 900 factory firmware or `boot.img` was found during web search.

Found official service clue:

- iFLYTEK after-sales page lists a paid "system flashing" service for translation devices.
- That suggests official firmware exists internally, but no public download was found.

FCC references:

```text
https://fcc.report/FCC-ID/2AMI5-EASYTRANS-900
https://fcc.report/FCC-ID/2AMI5-EASYTRANS-900/4342905.pdf
```

## Recommended Linux Continuation

### 1. Prepare Linux tools

On Ubuntu/Debian:

```bash
sudo apt update
sudo apt install -y git python3 python3-pip python3-venv adb fastboot libusb-1.0-0 libusb-1.0-0-dev build-essential meson ninja-build pkg-config libxml2-dev libzip-dev
```

Clone tools:

```bash
git clone https://github.com/bkerler/edl.git
git clone https://github.com/danielkutik/qdl.git
```

Install bkerler/edl:

```bash
cd edl
python3 -m venv venv
source venv/bin/activate
pip install -r requirements.txt
```

Build qdl:

```bash
cd qdl
meson setup build
meson compile -C build
```

### 2. Confirm Linux sees EDL

After entering EDL:

```bash
lsusb | grep -i '05c6:9008'
```

Expected:

```text
05c6:9008 Qualcomm, Inc. Gobi Wireless Modem (QDL mode)
```

### 3. Stop ModemManager if present

ModemManager may grab Qualcomm devices:

```bash
sudo systemctl stop ModemManager
```

Optionally disable during this work:

```bash
sudo systemctl disable ModemManager
```

### 4. Try EDL handshake without loader

With bkerler/edl:

```bash
cd edl
source venv/bin/activate
python edl.py --vid=0x05c6 --pid=0x9008 nop --debugmode
python edl.py --vid=0x05c6 --pid=0x9008 secureboot --debugmode
```

With qdl:

```bash
cd qdl
./build/qdl --debug list
./build/qdl ramdump --debug -o ../ramdump
```

If Linux receives Sahara HELLO, record:

```text
MSM_ID
HW_ID
OEM_ID
MODEL_ID
PK_HASH
Sahara version
```

### 5. Locate a matching firehose

Search for SDM450/MSM8953 eMMC programmers, preferably signed for matching OEM hash:

```text
prog_emmc_firehose_8953_ddr.mbn
prog_emmc_firehose_sdm450_ddr.mbn
```

The loader must match the device security expectations. A wrong loader typically fails authentication; a malicious or inappropriate loader is risky.

### 6. First useful read targets

Once Firehose mode works, read only:

```bash
python edl.py --loader /path/to/prog_emmc_firehose_8953_ddr.mbn --memory=emmc printgpt
python edl.py --loader /path/to/prog_emmc_firehose_8953_ddr.mbn --memory=emmc r boot easytrans900-boot.img
python edl.py --loader /path/to/prog_emmc_firehose_8953_ddr.mbn --memory=emmc r recovery easytrans900-recovery.img
```

Do not write anything until `boot.img` and `recovery.img` are backed up.

### 7. Root path after boot.img is obtained

1. Transfer `easytrans900-boot.img` to an Android device or emulator with Magisk.
2. Patch it with Magisk.
3. Return the patched image to the workstation.
4. Test boot if supported:

```bash
fastboot boot magisk_patched.img
```

If `fastboot boot` is unsupported, flashing is the next step, but only after backup:

```bash
fastboot flash boot magisk_patched.img
fastboot reboot
```

## Current Bottom Line

Confirmed:

- EasyTrans 900 uses Qualcomm SDM450.
- Bootloader is already unlocked.
- Fastboot works.
- EDL 9008 mode is reachable.
- macOS can enumerate 9008, but Sahara communication times out.

Not yet achieved:

- No stock `boot.img` has been dumped.
- No matching firehose has been validated.
- No Magisk patch or flashing has been attempted.

Best next move:

Continue on Linux, stop ModemManager, enter EDL fresh, and try `edl.py` / `qdl` again. If Linux receives Sahara HELLO, use the resulting HWID/PK_HASH to locate a matching SDM450/MSM8953 eMMC firehose and read `boot.img`.
