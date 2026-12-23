# 早期硬件与出厂布局记录

早期调屏固件使用原厂 recovery 镜像位置，两款板型均已点亮。ZKC21V 主板丝印为 `ZK_EL_OM6626_2.13_V1.1`，ZKC42V 的 OM6626 型号通过 OM ISP 串口工具及 J-Link 确认。

## 出厂 Flash 布局

| 地址 | 内容 |
|---|---|
| `0x400000–0x403FFF` | Protected boot / CPFT / 工厂校准 |
| `0x404000–0x429FFF` | 原厂 recovery（155,648 B），早期 FreeInk 固件所在位置 |
| `0x42A000–0x477FFF` | 原厂 App 镜像范围 |
| `0x480000–0x481FFF` | Runtime MBR / 保留区 |
| `0x4F0000–0x4F1FFF` | NVDS，首次备份时为空白 |
| `0x4F9000–0x4FCFFF` | 空白 |
| `0x4FD000–0x4FFFFF` | 出厂 NVDS / BKUP / CONF |

ZKC21V 的出厂 S-record 备份经过核验，连续覆盖 `0x404000–0x4FFFFF`，无空洞且校验和正确。`0x404000` 处的 recovery 与原厂 recovery.bin、`0x42A000` 处的 App 与原厂 OTA application.bin 的 SHA-256 分别一致。早期 `restore-appslot-0x404000.bin` 仅包含原厂 recovery。

## NFC 与 BLE 地址

- 两款板型的原厂 `0x4A7100` 附近记录确认 NFC 使用 GT23NT081D / NTAG I²C 兼容芯片。GPIO2 为 NFC Field Detect，GPIO19 为 NFC 电源使能，GPIO0/1 为 I²C 与 SWD 复用引脚。
- 开机自动写 NFC NDEF 的方案会占用 GPIO0/1，可能影响 SWD 调试及恢复。固件默认关闭该功能，NDEF 由 Android App 通过 NFC 写入。
- 早期 NFC 协议文档采用 2 分钟广播窗口，断开连接后重新开启窗口。现行 NFC-first 配置的广播窗口为 30 秒，断开连接后直接超深睡，启动缓冲为 5 秒。
- 早期原型 BLE UUID 的中间两段字节顺序互换，PC 和 Android 客户端保留兼容识别逻辑。

当前硬件布局、保护范围及烧录操作见 [HARDWARE.md](../HARDWARE.md)。
