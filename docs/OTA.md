# Boot + App 蓝牙固件更新

从固件 v0.2.0 开始，设备使用独立的 Bootloader 和一个 App 镜像。正常启动时 Boot 校验 App 后直接跳转。Android 请求升级时，App 持久化升级标记并重启到 Boot，后续 BLE 传输和 Flash 擦写均由 Boot 处理。

v0.2.1 修复了实际 ZKC42V 测试中 Flash 擦除期间蓝牙中断触发的 HardFault。擦除和写入由 SDK 临界区保护，Flash 操作完成后恢复中断。Boot 恢复模式独立初始化 DCDC 和 32 kHz RC 时钟。已经安装 v0.2.0 Bootloader 的设备需要使用 v0.2.1 安装包重新进行一次 J-Link 安装，随后使用相同的 BLE 升级协议 v1。

## Flash 布局

| 地址（含首尾） | 用途 | 大小 |
|---|---|---:|
| `0x400000–0x403FFF` | 原厂启动及工厂校准 | 16 KiB |
| `0x404000–0x433FFF` | FreeInk Bootloader | 192 KiB |
| `0x434000–0x475FFF` | App 镜像 | 264 KiB |
| `0x476000–0x476FFF` | App 描述记录 | 4 KiB |
| `0x477000–0x477FFF` | 请求进入 Boot 的标记 | 4 KiB |
| `0x478000–0x4EFFFF` | 保留，包括 `0x480000` 的 MBR 主备扇区 | 保留 |
| `0x4F0000–0x4F1FFF` | FreeInk 现有 NVDS | 8 KiB |
| `0x4F2000–0x4FFFFF` | 保留及原厂配置 | 保留 |

固件安装包从 `0x404000` 开始，全长 475,136 字节。覆盖原厂 recovery 和原厂 App 的已知镜像范围，因此首次安装前需保存每块设备自己的完整可读 Flash 备份。OTA 镜像从 `0x434000` 开始，最长 270,336 字节。OTA 擦写仅发生在 App 和两个状态扇区，Flash 驱动使用相对于 `0x400000` 的偏移。

## Android 下载接口

最新版本清单位于仓库 `firmware/releases/latest.json`。

```text
https://raw.githubusercontent.com/zxcirr/freeink/master/firmware/releases/latest.json
```

清单字段如下。

| 字段 | 含义 |
|---|---|
| `schemaVersion` | 清单格式，当前为 1 |
| `version` / `versionCode` | 固件显示版本和数值版本 |
| `bootProtocol` | Boot 协议版本，当前为 1 |
| `appAddress` | App 链接地址，当前为 4407296 (`0x434000`) |
| `boards.ZKC21V` / `boards.ZKC42V` | 对应板型的镜像信息 |
| `boardId` | ZKC21V 为 21，ZKC42V 为 42 |
| `url` | 相对于 `latest.json` 所在目录的 OTA 文件路径 |
| `size` | OTA 文件字节数 |
| `crc32` | IEEE/zlib CRC32，无符号 32 位整数 |
| `sha256` | OTA 文件的 SHA-256 十六进制字符串 |
| `installUrl` / `installSha256` | 首次 J-Link 安装包路径及摘要 |

Android 根据 `FW_INFO` 返回的 `boardId` 选择 `boards` 对应条目，比较 `versionCode`，下载 `url` 并检查大小、SHA-256 和 CRC32。BLE 升级使用 `url` 的 App 镜像，`installUrl` 用于首次 J-Link 安装。

## BLE 升级协议 v1

沿用现有 [GATT 服务和 CMD 特征](protocol.md)。所有命令和响应使用小端字节序。

```text
CMD 写入     [opcode u8, seq u8, payload...]
CMD Notify  [opcode | 0x80, seq u8, status u8, payload...]
```

客户端先启用 CMD Notify，再逐条写入 CMD（Write With Response）并等待同 opcode、seq 的 Notify。固件块也通过 CMD 传输，从而获得每块实际写入 Flash 后的确认。

| Opcode | 命令 | 可用模式 | 请求 Payload | 成功响应 Payload |
|---|---|---|---|---|
| `0x10` | FW_INFO | App / Boot | 空 | 14 字节状态，见下表 |
| `0x11` | ENTER_BOOT | App | 空 | 空，约 1 秒后重启 |
| `0x12` | DFU_BEGIN | Boot | `boardId u8, versionCode u32, size u32, crc32 u32` | `maxChunk u16` |
| `0x13` | DFU_DATA | Boot | `offset u32, imageBytes...` | `nextOffset u32` |
| `0x14` | DFU_END | Boot | 空 | 空，约 1 秒后重启 |
| `0x15` | DFU_ABORT | Boot | 空 | `reboot u8`，1 表示返回可启动 App，0 表示留在 Boot |

### FW_INFO 响应 Payload

| 偏移 | 类型 | 内容 |
|---:|---|---|
| 0 | u8 | Boot 协议版本（1） |
| 1 | u8 | 当前模式，0 = App，1 = Boot |
| 2 | u8 | 板型 ID，21 / 42 |
| 3 | u8 | Flags，bit0 有有效镜像，bit1 正在传输，bit2 镜像可启动 |
| 4 | u32 | 已安装 App 的 versionCode，Boot 无有效镜像时为 0 |
| 8 | u16 | 可发送的最大 DFU 数据字节数，App 模式为 0 |
| 10 | u32 | App 镜像最大字节数（270336） |

### 状态码

| 值 | 含义 |
|---|---|
| `0x00` | OK |
| `0x01` | INVALID（命令长度或板型错误） |
| `0x02` | BUSY |
| `0x03` | CRC（镜像完整性、板型标识或向量地址校验失败） |
| `0x04` | SIZE（大小、对齐、分块或越界错误） |
| `0x05` | STATE（模式、传输状态或 offset 错误） |
| `0x06` | FLASH（擦写或回读校验失败） |

`DFU_DATA` 的 offset 从 0 开始，offset 和数据长度都必须为 4 的倍数。maxChunk 由实际 ATT MTU 计算为 `min(236, floor((MTU - 9) / 4) * 4)`。MTU 247 时为 236，默认 MTU 23 时为 12。每条 DATA 响应均附带当前 nextOffset。一个已经完整写入且内容相同的分块可以重复发送，Boot 回应当前 nextOffset。

## 更新流程

1. 正常连接设备并查询 `FW_INFO`。旧固件返回不支持的命令时，需要首次 J-Link 安装。
2. 下载相应板型的 App 镜像并完成文件校验。
3. App 模式发送 `ENTER_BOOT`，收到 OK 后等待断开，重新扫描并连接同一个 BLE 地址。Boot 的完整广播名为原设备名加 `-BL`（例如 `ZKC42V-7E4C-BL`）。
4. 在 Boot 中启用 CMD Notify，查询 `FW_INFO`，确认模式、板型和版本协议。
5. 发送 `DFU_BEGIN`，使用返回的 maxChunk 从 offset 0 开始分包发送 `DFU_DATA`，每次等待 Notify 中的 nextOffset。推荐 BEGIN/DATA 至少等待 10 秒，END 至少等待 30 秒。
6. 全部数据传完后发送 `DFU_END`。Boot 回读完整镜像，验证 CRC32、板型、版本、链接地址和复位向量，写入有效描述记录并清除升级请求。
7. 等待重启，使用相同 BLE 地址扫描 App 广播。App 保留原有 5 秒启动缓冲，客户端应给重连留出至少 30 秒。再次查询 `FW_INFO` 验证新版本。

升级过程中应保持 BLE 连接，Android 暂停空闲自动断开。设备在 Boot 模式中持续广播，断开连接后可以重新连接并从 BEGIN、offset 0 重试。收到 END 的 OK 之前断开也可以先重连查状态。

## 掉电及启动恢复

- 开始写第一块 App 数据前，Boot 擦除描述记录，随后按 4 KiB 扇区惰性擦除 App 并逐块回读。
- 描述记录最后写入有效 magic，只有完整镜像验证通过后才生成。掉电、镜像损坏或不完整时，Boot 保持 BLE 恢复模式。
- 首次启动新镜像时写入 attempted 标记并启用 60 秒看门狗。App 成功开始 BLE 广播后写入 confirmed 标记并关闭看门狗。启动失败或确认前复位会返回 Boot。
- 若取消升级时原 App 尚未被覆盖且可启动，`DFU_ABORT` 清除请求并重启原 App。App 已被部分覆盖时，Boot 保持升级模式，等待重新传输完整镜像。
- 当前协议使用板型检查和 CRC32 保证传输完整性，客户端通过 HTTPS 和 SHA-256 校验发布文件。固件签名验签尚未实现。

## 编译与发布

在具有 ARM GNU Toolchain、GNU Make 和 Python 3.10+ 的环境中，从仓库根目录运行。

```sh
python3 firmware/tools/release.py release -j4
```

脚本分别编译两个板型的 Boot 与 App，验证复位向量、板型和版本，生成 `firmware/build/` 中的构建产物，以及 `firmware/releases/` 中的 Git 发布文件。版本号定义在 `firmware/src/fw_update.h`，更新 `FW_VERSION_NAME` 和 `FW_VERSION_CODE` 后重新执行脚本，将新镜像和 `latest.json` 放在同一个 Git 提交中发布。

首次安装使用 `*_install.bin`，可通过 `tools/win/flash_21v.bat` / `flash_42v.bat` 完成。若要恢复原厂布局，使用首次安装前的完整可读 Flash 备份。

## 实机验证记录

2026-12-23 使用 WSL2 ARM GNU Toolchain 14.2、J-Link V7.88j 和 Windows BLE 测试 ZKC42V。

- 首次安装包烧录及回读校验通过，Boot→App 跳转、App 版本查询和 `ENTER_BOOT` 通过。
- v0.2.0 在第一块固件数据的扇区擦除阶段触发 HardFault。v0.2.1 使用临界区保护后，首次擦写和逐块回读通过。
- 实机通过错误板型拒绝、重复分包确认、非顺序 offset 拒绝，以及部分写入后断开连接并重新进入 Boot 的验证。
- 一次完整镜像测试在写入 33,276 / 153,504 字节时被测试总时限终止，已确认该部分的实际 Flash 写入应答正常。Windows 后续出现间歇性扫描及 GATT 连接失败，整包提交及升级后启动验证仍需完成。
- 测试结束后重新安装正式 v0.2.1 组合固件，J-Link 回读与安装包一致。`0x478000–0x4EFFFF` 和 `0x4F2000–0x4FFFFF` 与测试前备份逐字节一致。
- 两款板型均通过编译、发布包验证和模拟 Flash 测试，ZKC21V 尚未进行实机 OTA。
