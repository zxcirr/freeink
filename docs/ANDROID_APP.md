# FreeInk Android 客户端

## 1. 当前应用

Android 客户端位于 `android/`，采用 Kotlin、Jetpack Compose Material 3 和 Coroutines。

| 项目 | 当前值 |
|---|---|
| 源码版本 | v0.1.3（versionCode 17） |
| 正式发布 APK | [v0.1.3](https://github.com/zxcirr/freeink/releases/tag/v0.1.3) |
| 应用包名 | `com.freeink.app` |
| Android 版本 | minSdk 26 / targetSdk 35 |
| 连接方式 | NFC 唤醒、BLE 自动扫描和手动选择 |
| 图像功能 | 创作画布、相册发图、实时三色预览、全屏展示、测试卡、清屏 |
| 卡片功能 | 日历、富文本便签、状态牌图片 |
| 图像传输 | 带响应 DATA 分块写入、CRC32 校验、DONE 通知 |
| 固件更新 | 在线下载对应板型的镜像或选择本地 `*_app.bin`，支持逐块确认和高速 BLE OTA |
| 应用更新 | 从 GitHub Release 或自建更新源下载 APK，由 Android 安装 |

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
| `MainActivity.kt` | Activity、ViewModel、导航、设备和日历界面 |
| `editor/CanvasDocument.kt` | 预设底图、笔迹、对象几何与尺寸适配 |
| `editor/CanvasRenderer.kt`、`editor/FloodFill.kt` | 分层绘制、导出、字形命中和连通区域填色 |
| `editor/CanvasEditor.kt`、`editor/CanvasGesture.kt`、`editor/CanvasHistory.kt` | 工具状态、手势、像素微调、撤销和重做 |
| `editor/EditorControls.kt`、`editor/EditorDialogs.kt` | 工具栏、预设、独立文字输入 |
| `ui/CreationScreen.kt`、`ui/PhotoOptions.kt` | 创作页、横屏与预览、相册共用的图片调整控件 |
| `ble/FreeInkProtocol.kt` | GATT UUID、命令帧、状态码、CRC32 |
| `ble/FreeInkBleManager.kt` | 扫描、连接、串行 GATT 操作、图片上传和固件更新重连 |
| `ble/FirmwareUpdate.kt` | OTA 镜像检查和固件分块传输 |
| `nfc/NfcTagContract.kt` | NFC URI、AAR 和 NDEF 编解码 |
| `nfc/NfcManager.kt` | NFC ReaderMode、唤醒及标签写入 |
| `image/BwrQuantizer.kt` | 三色量化、抖动、双平面打包和方向补偿 |
| `image/TestCardGenerator.kt` | 测试卡 |
| `cards/CalendarCardRenderer.kt` | 日历卡片绘制 |
| `cards/CalendarOnlineClient.kt` | 在线农历、黄历、节气和节假日 |
| `cards/WeatherClient.kt` | 在线天气及中文天气映射 |
| `cards/TextCardRenderer.kt` | 按可视像素排版、量化富文本便签 |
| `ui/TextEditorScreen.kt` | 便签富文本编辑、位置调整与合成预览 |
| `cards/StatusCardRenderer.kt` | 内置状态牌卡片 |
| `cards/StatusImageCatalog.kt` | 状态牌图片目录 |
| `data/TagStore.kt` | 设备备注及偏好存储 |
| `ui/MoreScreen.kt` | 清空屏幕、状态牌、固件更新和 NFC 标签写入 |

## 3. NFC 唤醒与连接

固件默认在 `ULTRA_DEEP_SLEEP` 中关闭 BLE。手机轻贴产品时，GPIO2 低电平触发唤醒，设备经过 5 秒启动缓冲后广播 60 秒。断开 BLE 后，固件在 GPIO2 释放时回到超深睡。设备处于 Boot 恢复模式时持续广播。

连接设备后，通过 App「更多 → 写入一碰启动 NFC 标签」写入本板的实际 BLE 地址和名称。NDEF 包含以下两条记录。

```text
Well-Known URI
freeink://tag?v=1&addr=E0:A3:10:96:7E:4C&name=ZKC42V-7E4C&w=400&h=300

Android Application Record
com.freeink.app
```

固件默认 `NFC_AUTO_WRITE_NDEF=0`，GPIO0/1 保留给 SWD。也可使用 `host/nfc_ndef.py` 生成标签内容，由 NFC 工具写入。

`.MainActivity` 使用 `singleTask`，通过 `onCreate` 和 `onNewIntent` 处理 `freeink://tag`。应用内的 NFC 唤醒和标签写入使用 ReaderMode。唤醒时读到标签后移开手机，标签写有真实蓝牙地址时，App 会按地址连接对应设备。

蓝牙扫描仅列出 FreeInk 墨水屏。自动扫描发现一台时连接，发现多台时显示名称和地址供选择。用户也可在设备选择窗口改用 NFC 轻贴目标设备。

设备使用 BLE Static Random Address。客户端以 `SCAN_MODE_LOW_LATENCY` 扫描并使用 `ScanResult.device` 建立 GATT 连接，给 NFC 唤醒扫描保留约 10 秒。

## 4. 固件接口

GATT 和命令帧定义见 [protocol.md](protocol.md)，固件下载清单及升级接口见 [OTA.md](OTA.md)。所有多字节字段使用小端序。

### 建立连接

通过串行 GATT 队列依次完成 MTU 请求、服务发现、CMD 通知订阅和设备查询。普通发送过程使用 `Mutex` 或等效机制维持操作顺序，并按照 opcode、seq 匹配命令响应。

设备连接后使用图片 `INFO (0x01)` 查询面板尺寸。固件更新时使用 `FW_INFO (0x10)` 查询板型、更新协议和运行模式。

| FW_INFO mode | 功能 |
|---|---|
| `0` | App 模式，允许图片、测试卡、清屏及固件更新 |
| `1` | Boot 恢复模式，允许固件更新 |

Boot 的图片 INFO 返回有效尺寸及 `maxChunk=0`，App 据此显示恢复模式并停用清屏和传图。使用非零 maxChunk 的旧设备可继续传图。

### 图片传输

图像传输依次使用 INFO、BEGIN、DATA、COMMIT 以及 DONE。BEGIN 响应的 maxChunk 决定本次 DATA 的分块长度。当前固件兼容带响应写入和高速无响应写入。

高速客户端在 BEGIN 成功后发送 `PROGRESS (0x06)` 查询接收 offset，并启用高速连接请求。使用 `WRITE_TYPE_NO_RESPONSE` 连续发送最多 4096 字节图像数据，再用 PROGRESS 获取累计接收 offset，从返回的位置发送下一段或重传缺失数据。达到总长度后发送 COMMIT，等待对应 seq 的 `0xE2` DONE 通知。设备不支持 PROGRESS 时使用带响应 DATA 写入。

### 固件更新

用户在「更多 → 固件更新」下载对应板型的新镜像，也可通过「选本地固件」导入 `*_app.bin`。在线更新会按清单校验文件及板型，用户确认后开始写入。更新期间暂停 App 的空闲和后台自动断开。

发送 ENTER_BOOT 后等待断开，重新扫描同一个 BLE 地址并查询 FW_INFO。Boot 支持高速 OTA 时使用 DFU_BEGIN_FAST、DATA 无响应写入和 DFU_FLUSH，以每个窗口的实际 Flash 确认 offset 推进。否则使用 DFU_BEGIN 和 DFU_DATA。

所有窗口传输完成后发送 DFU_END，等待约 6 秒的重启缓冲和 5 秒 App 启动缓冲，重新连接并查询 mode、versionCode 和启动确认标志。重启导致 GATT 提前断开时，应通过重新连接查询确认结果。

### 应用更新

「更多 → 应用更新 → 检查更新」使用 GitHub [最新 Release API](https://api.github.com/repos/zxcirr/freeink/releases/latest)，读取版本标签和 APK 附件。APK 需使用 `com.freeink.app` 包名及更高的 `versionCode`。下载后点击「安装更新」，由 Android 安装程序检查签名并确认安装。

应用和固件可分别配置更新地址和恢复默认地址。自建应用更新源提供 HTTPS JSON 清单，包含 `schemaVersion`（`1`）、`version`（显示版本）、`versionCode`（数值版本）、`url`（APK 的相对或完整 HTTPS 地址）、`size`（字节数）及 `sha256`（64 位十六进制摘要）。

## 5. 图像处理与卡片

| 板型 | 传输尺寸 | 可视尺寸 | 双平面载荷 |
|---|---|---|---|
| ZKC42V | 400×300 | 400×300 | 30,000 B |
| ZKC21V | 128×250 | 122×250 | 8,000 B |

ZKC21V 的用户预览使用正常方向的 250×122 横图。生成发送字节流时，对横图顺时针旋转 90°、垂直镜像并在右侧补白至 128×250。ZKC42V 使用原生横屏。两个平面按黑平面、红平面顺序发送，位定义及 CRC 算法见 [protocol.md](protocol.md)。

### 统一创作画布

默认首页为「设备」，底部依次是设备、相册、日历、创作和更多。相册可以直接发送预览，也可用「在创作中编辑」将预览设为画布底图。

1. 「创作」默认打开纯白空画布。选择红顶、红框或极简，然后点「编辑标题与正文」排版便签。可以选中部分文字修改字号、粗体、斜体和颜色，或调整整块文字的对齐、位置与宽度。点击「应用」后，便签和绘图会在同一张画布上预览。红框沿用原状态牌的居中布局。选择「纯色」可改背景色，选择「相册」可导入图片作为底图。切换预设会保留笔迹和可移动对象。
2. 用画笔点按或拖动绘制。油漆按上下左右相邻的同色像素填充。图形轮廓和文字笔画可以隔开区域，点击图形内部上色后，填色会随图形一起移动。选择「文字」后点画布放置文字。矩形和圆形可以拖出尺寸，也可以点按添加。
3. 用「移动」选中单独添加的文字、矩形或圆形，拖动定位，或用方向键逐次移动 1 个可视像素。支持撤销、重做和删除。「清空」会保留预设和背景，清除文字、图形及笔迹，可以撤销。草稿由 ViewModel 在当前会话中保留，可切换页面、横竖屏和全屏。
4. 网格菜单可选无网格或 1、5、10、20 像素间距。点全屏会自动横屏编辑，退出后恢复原来的屏幕方向设置。点眼睛图标只看作品，轻点画面返回编辑。辅助网格和选中框不写入发送图像。
5. 离线可在设备页或创作页切换预览尺寸。连接后以 BLE INFO 的宽、高和图像格式为准，两个已支持板型均提供黑、白、红三色。相册参数只作用于底图，发送时仅做面板方向补偿和双平面打包。未知尺寸、未知格式和恢复模式下不可发送画布。

编辑时依次绘制底图、墨迹和可移动对象。每笔只在落笔时复制墨迹，移动指针时沿用同一张墨迹图。撤销和重做共享 24 步历史，不改变笔迹的操作共享墨迹图。填色按可见图像判断连通性，背景填色只写入墨迹层。发送在后台按点击时的文档合图，上传前再次校验设备地址、尺寸、格式和运行模式。

在 `android/` 目录运行 `sh gradlew :app:testDebugUnitTest` 检查填色、几何和历史记录。连接已唤醒的模拟器或 Android 测试设备后运行 `sh gradlew :app:connectedDebugAndroidTest`，检查画面像素、相册、富文本、横屏、发送守卫和两种面板的发送数据。发送测试使用模拟连接，实体墨水屏的 BLE 传输及刷新需另行实测。

### 相册和其他卡片

相册图片支持裁剪、拉伸、旋转、镜像、黑白阈值、红色阈值和抖动，参数变化后立即刷新三色预览。日历卡片优先使用在线农历、黄历、节假日及节气，失败时回退 `cn.6tail:lunar` 本地库。天气通过 wttr.in 获取并显示中文。状态牌图片通过 `StatusImageCatalog` 管理。

## 6. 连接管理与验收

- 普通连接在 App 退到后台约 1 分钟或前台空闲 2 分钟后自动断开，允许设备休眠。
- 图片传输、屏幕刷新和固件更新期间保持 BLE 连接，等待最终完成通知或重启后的状态查询。
- 在 Android 真机上验证权限、NFC 标签写入、桌面一碰启动、多台设备选择、NFC 按地址连接、两种板型的图像方向、取消上传、清空屏幕、卡片发送及休眠后重新唤醒。
- 固件更新功能验收包含模式识别、板型选择、完整文件校验、升级过程中断恢复、最终版本和启动确认。
