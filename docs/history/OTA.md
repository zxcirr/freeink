# 固件演进与 OTA 实机验证记录

## 版本演进

- 早期固件采用单独的发图镜像，后续增加 NFC 唤醒及低功耗流程。
- A/B OTA 试验方案归档于 Git 分支 `archive/ab-ota-v0`。
- v0.2.0 采用独立 Bootloader + 单 App 的 BLE 恢复方案，首次安装包通过 J-Link 写入。Boot 负责校验、跳转、BLE OTA 和恢复。
- v0.2.1 修复 ZKC42V 实机 Flash 擦除期间蓝牙中断触发的 HardFault，对擦除及写入使用 SDK 临界区保护。Boot 恢复模式独立初始化 DCDC 和 32 kHz RC 时钟。
- v0.2.2 增加高速 OTA 和图片传输。OTA 使用 DATA 无响应写入、4 KiB 窗口 CRC 及 Flash 累计确认，图片增加 PROGRESS 累计接收确认。Boot 最终响应的重启缓冲调整为 6 秒。
- v0.2.3 增加 Flash DMA 回读临界区保护，并将 App 的 ENTER_BOOT 重启缓冲调整为 6 秒。该修复涉及 Bootloader，需要使用组合安装包。

## 2026-12-23 ZKC42V 实机测试

环境为 WSL2 ARM GNU Toolchain 14.2、J-Link V7.88j 和 Windows BLE。

### v0.2.0 / v0.2.1

- 首次安装包烧录及回读校验通过，Boot→App 跳转、App 版本查询和 `ENTER_BOOT` 通过。
- v0.2.0 在第一块固件数据的扇区擦除阶段触发 HardFault。v0.2.1 使用临界区保护后，首次擦写和逐块回读通过。
- 实机通过错误板型拒绝、重复分包确认、非顺序 offset 拒绝，以及部分写入后断开连接并重新进入 Boot 的验证。
- 一次完整镜像测试在写入 33,276 / 153,504 字节时被测试总时限终止，已确认该部分的实际 Flash 写入应答正常。Windows 后续出现间歇性扫描及 GATT 连接失败，整包提交及升级后启动验证未完成。
- 测试结束后重新安装正式 v0.2.1 组合固件，J-Link 回读与安装包一致。`0x478000–0x4EFFFF` 和 `0x4F2000–0x4FFFFF` 与测试前备份逐字节一致。
- 两款板型均通过编译、发布包验证和模拟 Flash 测试，ZKC21V 尚未进行实机 OTA。

### v0.2.2

- ZKC42V 在 MTU 247 下使用 240 字节 DATA、4096 字节窗口，实机累计确认全部 153,984 字节写入，耗时 147.08 秒，平均约 1,047 B/s。每个窗口 DATA 的主机提交时间约 16–47 ms，CMD 写入等待为主要开销。
- 测试中的 DFU_END 在 Windows 写入操作返回前断开。重新上电后实机 FW_INFO 返回 mode=1、flags=0x08、versionCode=0，未能确认有效 App。
- Android App v0.1.0 连接到 Boot 后，使用图片 BEGIN 得到“设备拒绝命令 0x2：STATE”。PC 随后读到 Boot 无有效镜像，确认需要恢复固件。客户端模式判断要求见 [OTA.md](../OTA.md)。
- 两款板型均通过高速窗口 CRC、缺包重试、重复 FLUSH、断线恢复、末尾窗口、Flash 错误和旧协议的模拟测试。图片高速发送、丢包回退及旧版兼容通过 Python 模拟测试。
- 后续两次尝试分别以约 12 KB/s 和 3.5 KB/s 传输，均在中途发生 BLE 断线。增加窗口间隔未能解决异常。

### v0.2.3

- J-Link 读到 Cortex-M4 lockup，`VTOR=0x00404000`、`CFSR=0x00010001`、`HFSR=0x40000000`。异常栈指向 `obc_isr` 中的 `ip_intstat_get`，被打断的线程正在执行 `drv_sf_read_fast_quad_dma`，回读目标为 `0x446F00`。
- 对 `flash_read()` 增加短临界区，保护擦除校验、逐页写入回读、镜像完整性验证和元数据读取。两款板型均通过编译以及校验 Flash 读写期间中断屏蔽状态和恢复状态的模拟测试。
- ZKC42V 正式 v0.2.3 安装包烧录及全量回读通过，原厂保留区域与初始备份逐字节一致。App 成功返回 mode=0、flags=0x05、versionCode=203。
- MTU 247 下实测 30,000 字节高速图片传输耗时 4.3 秒（约 6,932 B/s），含屏幕刷新及协议交互的总耗时为 20.81 秒。旧版带响应 DATA 传输同等字节数耗时 10.97 秒，收到 DONE。CLEAR 收到 DONE，耗时 15.97 秒。
- 正式 v0.2.3 App 通过 ENTER_BOOT 进入 Boot，FW_INFO 返回 mode=1、flags=0x0D、versionCode=203。使用高速 OTA 重新写入同版本的 154,016 字节正式 App 全镜像，所有窗口累计确认通过，耗时 169.66 秒（约 908 B/s）。DFU_END 收到 `94 29 00`，重启后的 FW_INFO 返回 mode=0、flags=0x05、versionCode=203。
- 升级后第二次高速发图的 30,000 字节 DATA 在 2.6 秒内传完，COMMIT 返回 OK，该次 DONE 通知等待超时。
- 手机蓝牙关闭后的复测取得完整 1,032,192 字节 SWD 回读。Boot 和正式 App 字节一致，App 的 SHA-256 为 `0e74bc7d7ee65a84626d62f40cb2c7c3e2b9912ba0dffaf52187206650919103`，元数据 attempted/confirmed 均为 0，升级请求扇区全为 `0xFF`。`0x478000–0x4EFFFF` 和 `0x4F2000–0x4FFFFF` 与初始备份逐字节一致。复测高速图片 DATA 耗时 14.5 秒，含刷屏及协议交互共 32.09 秒并收到 DONE。CLEAR 收到 DONE，耗时 15.92 秒。实机通过带响应传图、高速传图、清屏、完整 OTA、启动和最终回读，测试期间使用 J-Link 保持可调试状态。
- 固件 v0.2.3 与 Android v0.1.1 通过 GitHub Release `v0.1.1` 联合发布，包含两款板型的完整 J-Link 安装包和 App OTA 镜像。
