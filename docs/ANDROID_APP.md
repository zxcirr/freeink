# FreeInk Android 客户端

## 1. 当前应用

Android 客户端位于 `android/`，采用 Kotlin、Jetpack Compose Material 3 和 Coroutines。

| 项目 | 当前值 |
|---|---|
| 源码版本 | v0.1.1（versionCode 15） |
| 正式发布 APK | [v0.1.1](https://github.com/zxcirr/freeink/releases/tag/v0.1.1) |
| 应用包名 | `com.freeink.app` |
| Android 版本 | minSdk 26 / targetSdk 35 |
| 连接方式 | NFC 唤醒、BLE 自动扫描和手动选择 |
| 图像功能 | 相册发图、实时三色预览、测试卡、清屏 |
| 卡片功能 | 日历、文字便签、状态牌图片 |
| 图像传输 | 带响应 DATA 分块写入、CRC32 校验、DONE 通知 |
| 固件接入 | 更多页预留固件更新入口，尚需实现 FW_INFO 模式识别、BLE OTA 和高速图片传输 |

构建调试 APK。

```sh
cd android
./gradlew assembleDebug
```

产物为 `android/app/build/outputs/apk/debug/app-debug.apk`。

## 2. 源码结构

路径以 `android/app/src/main/java/com/freeink/app/` 为基准。

| 文件 | 职责 |
|---|---|
| `MainActivity.kt` | Activity、ViewModel、设备页、图片、日历和文字界面 |
| `ble/FreeInkProtocol.kt` | GATT UUID、命令帧、状态码、CRC32 |
| `ble/FreeInkBleManager.kt` | 扫描、连接、串行 GATT 操作、图片上传和通知 |
| `nfc/NfcTagContract.kt` | NFC URI、AAR 和 NDEF 编解码 |
| `nfc/NfcManager.kt` | NFC ReaderMode、唤醒及标签写入 |
| `image/BwrQuantizer.kt` | 三色量化、抖动、双平面打包和方向补偿 |
| `image/TestCardGenerator.kt` | 测试卡 |
| `cards/CalendarCardRenderer.kt` | 日历卡片绘制 |
| `cards/CalendarOnlineClient.kt` | 在线农历、黄历、节气和节假日 |
| `cards/WeatherClient.kt` | 在线天气及中文天气映射 |
| `cards/TextCardRenderer.kt` | 文字便签卡片 |
| `cards/StatusCardRenderer.kt` | 内置状态牌卡片 |
| `cards/StatusImageCatalog.kt` | 状态牌图片目录 |
| `data/TagStore.kt` | 设备备注及偏好存储 |
| `ui/MoreScreen.kt` | 状态牌选择、预览、上传及 NFC 标签写入入口 |

## 3. NFC 唤醒与连接

固件默认在 `ULTRA_DEEP_SLEEP` 中关闭 BLE。手机靠近 NFC 时，GPIO2 低电平触发唤醒，设备经过 5 秒启动缓冲后广播 30 秒。正常 App 模式断开 BLE 后立即回到超深睡。设备处于 Boot 恢复模式时持续广播。

连接设备后，通过 App「更多 → 写入一碰启动 NFC 标签」写入本板的实际 BLE 地址和名称。NDEF 包含以下两条记录。

```text
Well-Known URI
freeink://tag?v=1&addr=E0:A3:10:96:7E:4C&name=ZKC42V-7E4C&w=400&h=300

Android Application Record
com.freeink.app
```

固件默认 `NFC_AUTO_WRITE_NDEF=0`，GPIO0/1 保留给 SWD。也可使用 `host/nfc_ndef.py` 生成标签内容，由 NFC 工具写入。

`AndroidManifest.xml` 需包含 BLE、NFC 和网络权限，并为 `.MainActivity` 声明 `singleTop` 和 `freeink://tag` 的 `NDEF_DISCOVERED` Intent Filter。`onCreate` 与 `onNewIntent` 均处理 NFC Intent。应用内的 NFC 唤醒和标签写入使用 ReaderMode。

设备使用 BLE Static Random Address。客户端以 `SCAN_MODE_LOW_LATENCY` 扫描并使用 `ScanResult.device` 建立 GATT 连接，给 NFC 唤醒扫描保留约 10 秒。

## 4. 固件接口

GATT 和命令帧定义见 [protocol.md](protocol.md)，固件下载清单及升级接口见 [OTA.md](OTA.md)。所有多字节字段使用小端序。

### 建立连接

通过串行 GATT 队列依次完成 MTU 请求、服务发现、CMD 通知订阅和设备查询。普通发送过程使用 `Mutex` 或等效机制维持操作顺序，并按照 opcode、seq 匹配命令响应。

当前客户端需要接入 `FW_INFO (0x10)`，确认设备属于 App 或 Boot 模式后再启用对应界面。

| FW_INFO mode | 功能 |
|---|---|
| `0` | App 模式，允许图片、测试卡、清屏及固件更新 |
| `1` | Boot 恢复模式，允许固件更新及可启动 App 的恢复 |

Boot 的图片 INFO 返回有效尺寸及 `maxChunk=0`。图片 BEGIN 返回 `STATE (0x05)`，客户端应显示恢复固件入口。如果固件不支持 FW_INFO 且 INFO 返回非零 maxChunk，可以继续使用兼容图片协议。

### 图片传输

图像传输依次使用 INFO、BEGIN、DATA、COMMIT 以及 DONE。BEGIN 响应的 maxChunk 决定本次 DATA 的分块长度。当前固件兼容带响应写入和高速无响应写入。

高速客户端在 BEGIN 成功后发送 `PROGRESS (0x06)` 查询接收 offset，并启用高速连接请求。使用 `WRITE_TYPE_NO_RESPONSE` 连续发送最多 4096 字节图像数据，再用 PROGRESS 获取累计接收 offset，从返回的位置发送下一段或重传缺失数据。达到总长度后发送 COMMIT，等待对应 seq 的 `0xE2` DONE 通知。设备不支持 PROGRESS 时使用带响应 DATA 写入。

### 固件更新

客户端通过 `FW_INFO` 的 boardId 选择 `latest.json` 中的 App 文件，检查长度、SHA-256 和 CRC32，在升级过程保持连接及任务状态。

发送 ENTER_BOOT 后等待断开，重新扫描同一个 BLE 地址并查询 FW_INFO。Boot 支持高速 OTA 时使用 DFU_BEGIN_FAST、DATA 无响应写入和 DFU_FLUSH，以每个窗口的实际 Flash 确认 offset 推进。否则使用 DFU_BEGIN 和 DFU_DATA。

所有窗口传输完成后发送 DFU_END，等待约 6 秒的重启缓冲和 5 秒 App 启动缓冲，重新连接并查询 mode、versionCode 和启动确认标志。重启导致 GATT 提前断开时，应通过重新连接查询确认结果。

## 5. 图像处理与卡片

| 板型 | 传输尺寸 | 可视尺寸 | 双平面载荷 |
|---|---|---|---|
| ZKC42V | 400×300 | 400×300 | 30,000 B |
| ZKC21V | 128×250 | 122×250 | 8,000 B |

ZKC21V 的用户预览使用正常方向的 250×122 横图。生成发送字节流时，对横图顺时针旋转 90°、垂直镜像并在右侧补白至 128×250。ZKC42V 使用原生横屏。两个平面按黑平面、红平面顺序发送，位定义及 CRC 算法见 [protocol.md](protocol.md)。

相册图片支持裁剪、拉伸、旋转、镜像、黑白阈值、红色阈值和抖动，参数变化后立即刷新三色预览。日历卡片优先使用在线农历、黄历、节假日及节气，失败时回退 `cn.6tail:lunar` 本地库。天气通过 wttr.in 获取并显示中文。状态牌图片通过 `StatusImageCatalog` 管理。

## 6. 连接管理与验收

- 普通连接在 App 退到后台约 3 秒或前台空闲 2 分钟后自动断开，允许设备休眠。
- 图片传输、屏幕刷新和固件更新期间保持 BLE 连接，等待最终完成通知或重启后的状态查询。
- 在 Android 真机上验证权限、NFC 标签写入、桌面一碰启动、手动扫描、两种板型的图像方向、取消上传、清屏、卡片发送及休眠后重新唤醒。
- 固件更新功能验收包含模式识别、板型选择、完整文件校验、升级过程中断恢复、最终版本和启动确认。
