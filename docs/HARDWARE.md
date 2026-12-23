# 硬件、烧录与备份

这份文档回答三个问题：手里的板子是什么、flash 里什么能动什么不能动、怎么备份/烧录/恢复。
日常发图操作见 [WINDOWS.md](WINDOWS.md)；屏幕驱动怎么点亮的、坏了怎么查，见 [BRINGUP.md](BRINGUP.md)。

现有固件已在两块板上点亮，后续会整体重写；换的是软件架构，本文的地址布局和操作边界不变。

## 1. 板卡档案

| | ZKC21V | ZKC42V |
|---|---|---|
| 主控 | OM6626 | OM6626（OM ISP 串口工具与 J-Link 双重确认） |
| 主板丝印 | `ZK_EL_OM6626_2.13_V1.1` | 未拆开确认 |
| 屏幕 | 2.13" 黑白红，128×250（可视 122） | 4.2" 黑白红，400×300 |
| 面板控制器 | SSD1680 兼容指令集（当前驱动按此实现，实机点亮） | JD79668AA（SSD1680 兼容指令集，实机点亮） |
| RGB LED | 有（GPIO4/18/17） | 无，板上没焊（`BOARD_HAS_RGB_LED=0`） |

两块板共用同一组 EPD 引脚、同一条 BLE 协议（format 2 双平面），固件用 `BOARD` 宏区分，一次 `make` 出两份 bin。

4.2 的屏与控制器是靠实测行为认定的，FPC 型号没查过。换屏、换批次、换板时，先走
[BRINGUP.md](BRINGUP.md) 第 4 节的排查流程，再动驱动。

## 2. 引脚与指示灯

EPD 引脚（两板相同）。SPI1，3-wire（面板只写），Mode 0，MSB first，8 MHz：

| 信号 | GPIO | 备注 |
|---|---|---|
| SCK | 15 | SPI1_SCK |
| MOSI | 21 | SPI1_DO |
| CS | 22 | SPI1_CS |
| DC | 20 | 命令/数据 |
| RST | 16 | 复位 |
| BUSY | 3 | 输入，高电平 = 忙 |
| EN | 7 | 输出，高电平有效，面板电源 |

面板电源策略由 `EPD_EN_ALWAYS_ON` 控制（`board.h`）：

- `1`（默认）：首次上电后 EN 保持高，两次刷新之间不断电。这是两块屏验证过的行为，代价是面板静态漏电流。
- `0`：每次刷新后断 EN，下次 `epd_init()` 重新上电，并等 20 ms 让升压电路稳定。省电，但面板若丢了深睡锁存状态可能不再更新——上场前先台架验证。

无论哪种取值，EN 的第一次置高都发生在 `board_init()` 里。运行中途再开电源，升压电容的浪涌会把总线拉出毛病（PM 事故的附带结论，见 [BRINGUP.md](BRINGUP.md) 第 5 节）。

RGB LED（仅 ZKC21V），低电平点亮：红 GPIO4、绿 GPIO18、蓝 GPIO17。

| 灯语 | 含义 |
|---|---|
| 蓝灯 500 ms 闪 | 广播中（`LED_IDLE_BLINK=1` 时才有） |
| 绿灯常亮 | 已连接 |
| 青灯快闪 | 接收图片 |
| 红灯常亮 | 刷屏中 |
| 绿灯亮 1 s 后恢复 | 操作成功 |
| 红灯快闪后恢复 | 协议/CRC/传输错误 |

`LED_IDLE_BLINK=0`（默认）时广播期间灯全灭，板子干活时才亮——省下平均 1–2 mA。

GPIO4 兼职芯片 BOOT 脚：上电复位瞬间把它持续拉低（红灯点亮就等于拉低）会改变启动行为。
所以上电与复位路径上红灯被显式保持为熄灭（GPIO 高）。

NFC 引脚（ZKC42VM-NA / ZKC21V-N 实机出厂记录 `0x4A7100` 确认，芯片为 GT23NT081D / NTAG I²C 兼容，I²C 地址 `0x55`）：

| 信号 | GPIO | 备注 |
|---|---|---|
| NFC_IRQ / FD | 2 | 输入上拉，低电平有效；手机 NFC 靠近拉低约 120 ms，可从 `ULTRA_DEEP_SLEEP` 直接唤醒（即使 `GPIO19=0` 也能靠射频取电触发） |
| NFC_EN | 19 | 输出，高电平有效；仅在独立冷上电同步 NDEF 时短暂拉高，平时保持低电平零待机耗电 |
| NFC_SCL / SDA | 0 / 1 | 与 SWCLK / SWDIO 复用；仅在 `C_DEBUGEN == 0`（无调试器）且冷上电时短暂切 I²C0 同步 Block 1..7，随后立刻恢复 SWD |

## 3. Flash 布局

历史出厂布局（安装新版 FreeInk 前）如下。

| 地址 | 内容 | 操作边界 |
|---|---|---|
| 0x400000–0x403FFF | protected boot / CPFT / 工厂校准 | 不写不擦，且没有备份来源 |
| 0x404000–0x429FFF | 原厂 recovery（155,648 B） | 旧版 FreeInk 所在位置 |
| 0x42A000–0x477FFF | 出厂 app 镜像范围 | 新版首次安装前需完整备份 |
| 0x480000–0x481FFF | runtime MBR / 保留区 | 不碰 |
| 0x4F0000–0x4F1FFF | NVDS（当前固件在使用） | 备份里为空白 |
| 0x4F9000–0x4FCFFF | 空白 | — |
| 0x4FD000–0x4FFFFF | 出厂 NVDS / BKUP / CONF | 从未被覆盖 |

当前 FreeInk v0.2.0 使用一个 Bootloader 和一个 App。首次安装覆盖原厂 recovery 及 App 镜像范围。

| 地址 | 内容 | 大小 |
|---|---|---:|
| `0x404000–0x433FFF` | Bootloader，负责 BLE OTA 和恢复 | 192 KiB |
| `0x434000–0x475FFF` | App | 264 KiB |
| `0x476000–0x476FFF` | App 描述记录 | 4 KiB |
| `0x477000–0x477FFF` | 进入 Boot 请求标记 | 4 KiB |

OTA 仅写 App 和两个状态扇区。原厂保留区域及 `0x4A7100` 附近的数据完整保留。
正常启动校验 App 后直接跳转，镜像损坏或收到升级请求时进入 Boot 的 BLE 恢复模式。
详细协议和下载清单见 [OTA.md](OTA.md)。

## 4. 构建

工具链使用 ARM GNU Toolchain（已用官方 14.2.Rel1 编译），GNU Make 和 Python 3.10+。

```sh
python3 firmware/tools/release.py release -j4
```

脚本构建两种板型的 Bootloader 和 App，生成合并安装包及 `firmware/releases/latest.json`。
单独构建 App 可使用 `make -C firmware/gcc BOARD=ZKC42V -j4`。
单独构建 Bootloader 可使用 `make -C firmware/boot/gcc BOARD=ZKC42V -j4`。

| make 变量 | 作用 |
|---|---|
| `BOARD=ZKC21V / ZKC42V` | 选板（引脚、分辨率、LED 能力） |
| `PM=1 / 0` | 启用/关闭主循环 PM 睡眠（默认 `1` 开启，刷屏前自动 `pm_sleep_prevent` 并重初始化 SPI1） |
| `NFC_WAKE=1 / 0` | 启用/关闭 NFC（`GPIO2` 低电平）唤醒 + 定时 `ULTRA_DEEP_SLEEP`（默认 `1` 开启） |
| `BLE_WINDOW_MS=…` | 上电/NFC 唤醒后的蓝牙广播窗口毫秒数（默认 `30000` 即 30 秒；断开连接后直接休眠） |
| `STARTUP_GRACE_MS=…` | 上电、NFC 唤醒或复位后的正式启动缓冲时间，默认 `5000` 毫秒。缓冲结束后才初始化 BLE 和低功耗流程 |
| `EPDDBG=1` | DONE 通知多带 12 字节调试尾巴（等 BUSY 超时位图、耗时、BUSY 电平、SPI 错误计数） |
| `SDK_ROOT=…` | 默认用仓库内 `sdk/`（BSD-3，出处见 `sdk/NOTICE`）；也可指向完整官方 SDK（OnMicro/OM6626_SDK） |

构建产物统一位于 `firmware/build/`，命名为 `freeink_<板型>_boot.bin` 和
`freeink_<板型>_app.bin`。两个板型分别编译各自的 LED 配置，ZKC42V 不包含 LED 代码。
若已单独编译两个板型的 Boot 与 App，可用 `python3 firmware/tools/release.py release --package-only`
生成安装包及清单。

参考边界：EPD-nRF5（GPL-3.0）只作资料查阅，其代码不能进闭源固件。

## 5. 备份（每块板第一次动手前）

工具：`tools\win\backup_21v.bat` / `backup_42v.bat`。
动作：halt → `savebin backup\<板名>-app-0x404000.bin, 0x404000, 0xFC000` → 复位。
读出范围 0x404000–0x4FFFFF，共 1,032,192 字节。

- 备份从 0x404000 开始，**不含** 0x400000–0x403FFF。protected boot / CPFT / 工厂校准没有已知的再获取手段，全片擦除一次它们就永久丢失——这是"永不全片擦除"存在的全部理由。
- 2.1 的出厂备份做过核验：S-record 连续覆盖 0x404000–0x4FFFFF、无空洞、校验和全部正确；0x404000 处的 recovery 镜像与出厂 recovery.bin、0x42A000 处的 app 镜像与出厂 OTA application.bin 的 SHA256 逐一吻合。
- 两种板型在迁移到新版 Boot + App 前均需保留完整备份。`restore_21v.bat` 使用 `zkc21v-app-0x404000.bin`，
  `restore_42v.bat` 使用 `zkc42v-app-0x404000.bin`。旧的 `restore-appslot-0x404000.bin` 只含原厂 recovery。

## 6. 烧录

一键脚本会自动找 J-Link（PATH → Program Files → 手动输入一次，路径记进 `tools\win\jlink.cfg`）：

| 脚本 | 写入内容 |
|---|---|
| `flash_21v.bat` / `flash_42v.bat` | 从 `firmware/releases/` 安装对应板型的 Boot + App 合并包 |

手动 J-Link Commander（与脚本等价，多一步校验）：

```text
device OM6626
si SWD
speed 4000
connect
halt
loadbin firmware/releases/freeink_ZKC21V_install.bin, 0x404000
verifybin firmware/releases/freeink_ZKC21V_install.bin, 0x404000
r
g
exit
```

首次安装写入范围为 `0x404000–0x477FFF`。Boot OTA 写入范围为 `0x434000–0x477FFF`，
原厂启动校准区、MBR 和其他原厂保留区保持完整。
erase 类命令先想清楚作用范围再敲——备份不含 0x400000–0x403FFF，擦了就没有恢复来源。

## 7. 恢复

| 场景 | 操作 |
|---|---|
| 回出厂固件（2.1） | `restore_21v.bat`：将本板完整原厂备份 `zkc21v-app-0x404000.bin` 写回 `0x404000` |
| 回出厂固件（4.2） | `restore_42v.bat`：`backup\zkc42v-app-0x404000.bin` 写回 0x404000。前置条件：做过 `backup_42v.bat` |
| 恢复全部已备份范围 | `loadbin backup-0x404000.bin, 0x404000`——起点是 0x404000，不是 0x400000 |

## 8. 板子卡死了

`probe_21v.bat`（`hang_probe.jlink`）：attach → halt → 打印 PC/LR。
把 `PC = 0x…` 那行拿来对着 `firmware/build/*.map` 符号化，通常一眼能看出卡在哪个函数
（SPI 时钟域事故就是这么定位的，见 [BRINGUP.md](BRINGUP.md) 第 5 节）。
看完 power-cycle 复位即可，attach 本身不破坏现场。
