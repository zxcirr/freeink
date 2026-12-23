# FreeInk Android 初始实施规格

本文归档初始客户端实施规格及参考代码。当前客户端状态、构建方式和固件配合要求见 [ANDROID_APP.md](../ANDROID_APP.md)。

本文档是面向另一台 Android 开发机（开发者或 AI 编程助手）的**完整实施规格书**，目标是在本仓库 `android/` 目录下从零构建 FreeInk 配套 Android App。所有固件行为、NFC 硬件特性、BLE 协议与三色图像算法均已在真实硬件（`ZKC42VM-NA` 4.2" 与 `ZKC21V` 2.13"）实测验证通过。

---

## 1. 端到端交互闭环与毫秒级时序

固件侧（`firmware/`）已实现并实测通过：
- 平时处于 **`ULTRA_DEEP_SLEEP`**（关蓝牙、关 RAM，待机微安级）。
- 手机亮屏开启 NFC 贴近价签时，板载 NFC 芯片仅靠 13.56 MHz 射频取电即可将 OM6626 的 `GPIO2` 拉低约 **120 ms**，触发芯片硬件冷启动。固件保留默认 **5 秒正式启动缓冲**后，约 **5.4–5.8 秒**发出首包 BLE 广播（主广播包 29 字节同时携带完整名称与 128-bit 服务 UUID，广播间隔 `50 ms`）。
- 广播窗口默认 **30 秒**：连上蓝牙后保持连接（App 离开前台约 3 秒或 2 分钟无操作会自动断开），**断开连接后直接停广播回到 `ULTRA_DEEP_SLEEP`**，下次使用需再次 NFC 唤醒或重新上电。

### 手机一碰自动启动 App + 自动连蓝牙时序

当标签内写入了 FreeInk 的 2 条 NDEF 记录（URI + AAR）后，用户在手机桌面直接把手机背面贴到深睡中的价签上：

```text
t = 0 ms       手机 NFC 贴近价签，发射 13.56 MHz 射频场
t ≈ 5 ms       价签 NFC 芯片拉低 GPIO2，OM6626 从 ULTRA_DEEP_SLEEP 硬件冷启
t ≈ 100 ms     手机读完 NDEF（Record 1: freeink://tag?... + Record 2: AAR com.freeink.app）
t ≈ 150 ms     Android 系统按 AAR 直接拉起 com.freeink.app（无弹窗选择），投递 ACTION_NDEF_DISCOVERED
t ≈ 300 ms     App 进入前台，解析 addr=A5:5A:00:00:42:C0，启动 BLE 扫描（最长等待 10s）
t ≈ 5.4-5.8 s  OM6626 完成启动缓冲、冷启与 32K 校准，发出首包 BLE 广播（含名称 + Service UUID）
t ≈ 6 s         App 扫到目标设备，立刻 connectGatt → MTU 247 → INFO → 进入传图界面
```

> **NFC 标签由 Android App 写入（`firmware/src/nfc_ndef.c` 的开机自动写默认关闭）**
>
> 固件默认 `NFC_AUTO_WRITE_NDEF=0`，避免冷启动通过 `GPIO0/1`（I²C）操作 NFC 时占用 SWD 引脚或影响恢复。连接墨水屏后在 App「更多 → 写入一碰启动 NFC 标签」即可把当前板子的真实 BLE 地址与名称（`freeink://tag?...` + AAR `com.freeink.app`）写入 NFC 标签，支持多板各自写入自己的地址。

---

## 2. 技术栈与工程骨架

- **语言 / UI**：Kotlin + Jetpack Compose（Material 3）+ Coroutines / Flow
- **SDK**：`minSdk = 26`（Android 8.0+），`targetSdk = 35`，`compileSdk = 35`
- **应用包名（必须与 NFC AAR 一致）**：**`com.freeink.app`**
- **构建**：Gradle Kotlin DSL + Gradle Wrapper（`./gradlew assembleDebug` 开箱即编，零本机绝对路径）
- **BLE / NFC**：直接使用 Android 原生 `BluetoothGatt` / `BluetoothLeScanner` / `NfcAdapter`
- **依赖建议**：
  - Jetpack Compose BOM + Material 3 + Navigation Compose
  - `androidx.datastore:datastore-preferences`（保存常用价签备注、默认城市、上次阈值）
  - `cn.6tail:lunar:1.7.4`（Maven Central，纯 Java/Kotlin，MIT，与 `host/calendar_card.py` 的 `lunar-python` 同源同算法）
  - 选图使用系统 Photo Picker（`ActivityResultContracts.PickVisualMedia`），免存储权限

建议目录结构：

```text
android/
  app/src/main/java/com/freeink/app/
    MainActivity.kt             # 处理 NDEF_DISCOVERED 冷启/热启 Intent + Foreground ReaderMode
    nfc/
      NfcTagContract.kt         # URI & AAR 契约编解码（与 host/nfc_ndef.py 一致）
      NfcManager.kt             # ReaderMode 唤醒发波 + NDEF 写入（兼容 Ndef / NdefFormatable）
    ble/
      FreeInkProtocol.kt        # GATT UUID、命令帧编解码、IEEE CRC32
      FreeInkBleManager.kt      # 扫描、串行 GATT 队列、MTU 247、分块上传、0xE2 等待
    image/
      BwrQuantizer.kt           # 1:1 移植 host/zkc_epd.py 三色量化、抖动、双平面打包与 ZKC21V 补偿
      TestCardGenerator.kt      # 内置测试卡
    cards/
      CalendarCardRenderer.kt   # 400x300 月历卡 & 250x122 日报卡绘制
      WeatherClient.kt          # wttr.in 异步查询（失败静默隐藏）
      TextCardRenderer.kt       # 文字/便签卡片绘制（3 套三色模板）
    data/
      TagStore.kt               # 保存设备别名与用户偏好
    ui/
      HomeScreen.kt             # 设备状态、NFC 唤醒/写入入口、功能导航
      ImageEditorScreen.kt      # 选图、裁剪/旋转/镜像、三色实时预览、上传进度
      CalendarCardScreen.kt     # 日历卡片编辑与预览
      TextCardScreen.kt         # 文字便签编辑与预览
```

---

## 3. NFC 自动启动与标签写入契约（核心配合点）

### 3.1 统一 NDEF 格式（与 `firmware/src/board.h`、`host/nfc_ndef.py`、`docs/protocol.md` 严格一致）

写入价签 1868 字节 Type 2 EEPROM 的 NDEF Message 固定包含 **2 条记录**：

1. **Record 1 — Well-Known URI（`TNF=0x01`，Type=`"U"`）**
   ```text
   freeink://tag?v=1&addr=E0:A3:10:96:7E:4C&name=ZKC42V-7E4C&w=400&h=300
   ```
   （其中 `addr` 与 `name` 为该块板子实际的唯一 BLE MAC 与广播名，由 App 连接后从 `BluetoothGatt` 自动获取，不要写死同一地址，以免多板冲突。）
2. **Record 2 — Android Application Record（AAR，`TNF=0x04`，Type=`"android.com:pkg"`）**
   ```text
   com.freeink.app
   ```

> 可在 PC 上运行 `python host/nfc_ndef.py --board ZKC42V --address <板子真实MAC> --name <广播名>` 生成对应单板的 URI、AAR 与 NFC Tools 手动写入说明。在安卓 App 还没编译出来前，你也可以先用手机上的 **NFC Tools** 按这两条记录写进标签。

### 3.2 `AndroidManifest.xml` 必备配置

```xml
<uses-permission android:name="android.permission.BLUETOOTH_SCAN"
    android:usesPermissionFlags="neverForLocation" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.NFC" />
<uses-permission android:name="android.permission.INTERNET" />

<uses-feature android:name="android.hardware.bluetooth_le" android:required="true" />
<uses-feature android:name="android.hardware.nfc" android:required="false" />

<application ...>
    <activity
        android:name=".MainActivity"
        android:exported="true"
        android:launchMode="singleTop">
        <intent-filter>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent-filter>

        <!-- 碰一碰自动拉起 App 的入口 -->
        <intent-filter>
            <action android:name="android.nfc.action.NDEF_DISCOVERED" />
            <category android:name="android.intent.category.DEFAULT" />
            <data android:scheme="freeink" android:host="tag" />
        </intent-filter>
    </activity>
</application>
```

> **必须设置 `android:launchMode="singleTop"`**：这样 App 已经在前台/后台时，再次碰一碰不会叠开第二个 Activity，而是直接走 `onNewIntent(intent)` 触发自动重连。

### 3.3 Kotlin 参考实现：NDEF 构造、解析与写入

```kotlin
object NfcTagContract {
    const val ANDROID_PACKAGE = "com.freeink.app"
    const val SCHEME = "freeink"
    const val HOST = "tag"

    data class TagLaunchInfo(
        val address: String?,
        val name: String?,
        val width: Int?,
        val height: Int?,
    )

    fun buildUri(address: String, name: String, width: Int? = null, height: Int? = null): Uri =
        Uri.Builder()
            .scheme(SCHEME)
            .authority(HOST)
            .appendQueryParameter("v", "1")
            .appendQueryParameter("addr", address.uppercase())
            .appendQueryParameter("name", name)
            .apply {
                if (width != null && height != null) {
                    appendQueryParameter("w", width.toString())
                    appendQueryParameter("h", height.toString())
                }
            }
            .build()

    fun buildNdefMessage(address: String, name: String, width: Int? = null, height: Int? = null): NdefMessage {
        val uriRecord = NdefRecord.createUri(buildUri(address, name, width, height))
        val aarRecord = NdefRecord.createApplicationRecord(ANDROID_PACKAGE)
        return NdefMessage(arrayOf(uriRecord, aarRecord))
    }

    fun parseIntent(intent: Intent?): TagLaunchInfo? {
        if (intent?.action != NfcAdapter.ACTION_NDEF_DISCOVERED) return null
        val uri = intent.data ?: return null
        if (uri.scheme != SCHEME || uri.host != HOST) return null
        return TagLaunchInfo(
            address = uri.getQueryParameter("addr")?.uppercase(),
            name = uri.getQueryParameter("name"),
            width = uri.getQueryParameter("w")?.toIntOrNull(),
            height = uri.getQueryParameter("h")?.toIntOrNull(),
        )
    }

    fun writeToTag(tag: Tag, message: NdefMessage): Result<Unit> = runCatching {
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.use {
                it.connect()
                check(it.isWritable) { "NFC 标签为只读，无法写入" }
                val size = message.toByteArray().size
                check(size <= it.maxSize) { "标签容量不足 ($size > ${it.maxSize})" }
                it.writeNdefMessage(message)
            }
        } else {
            val fmt = NdefFormatable.get(tag) ?: error("不支持 NDEF 格式的标签")
            fmt.use {
                it.connect()
                it.format(message)
            }
        }
    }
}
```

### 3.4 App 内两种 NFC 场景的处理要点

1. **场景 A：用户从桌面碰一碰启动 App**
   - `MainActivity.onCreate()` 和 `onNewIntent()` 都调用 `NfcTagContract.parseIntent(intent)`。
   - 拿到 `TagLaunchInfo(addr, name, ...)` 后，立刻调用 `bleManager.scanAndAutoConnect(targetAddr = info.address, targetName = info.name, timeoutMs = 10_000)`。
   - **关键点**：价签刚从 `ULTRA_DEEP_SLEEP` 冷启需要约 `0.5–1.0s` 才会发第一包 BLE 广播，扫描超时务必给足 `8–10s`，不可因为前 500ms 没扫到就报错退出。
2. **场景 B：用户在 App 内点「NFC 唤醒并连接」或「写入一碰启动标签」**
   - 打开 `nfcAdapter.enableReaderMode(activity, callback, FLAG_READER_NFC_A or FLAG_READER_NFC_V or FLAG_READER_NO_PLATFORM_SOUNDS, null)`：
     - **唤醒连接模式**：`ReaderMode` 持续发射 13.56 MHz 射频波唤醒未写过 FreeInk NDEF 的新板子（同时屏蔽系统“发现旧链接/空标签”弹窗），并行启动 BLE 扫描，扫到 `ZKC21V`/`ZKC42V` 即自动连接并震动提示、关闭 `ReaderMode`。
     - **写入标签模式**：用户已连上某块价签（或手动选择 ZKC42V/ZKC21V 预设）→ 点「写入一碰启动标签」→ 开启 `ReaderMode` → 手机贴近价签回调拿到 `Tag` → 在 `Dispatchers.IO` 调用 `NfcTagContract.writeToTag(tag, msg)` → 震动并提示「写入成功，现在回桌面碰一碰就能直接启动 App」。

---

## 4. BLE GATT 协议与 Android 端实现要点

所有多字节整型均为 **小端序（Little-Endian）**。

### 4.1 GATT UUID 与广播特征

| 角色 | 标准 UUID（当前固件） | 旧版兼容 UUID | 属性 |
| --- | --- | --- | --- |
| Service | `6e400001-b5a3-f393-e0a9-e50e24dcca9e` | `6e400001-a3b5-93f3-e0a9-e50e24dcca9e` | — |
| CMD | `6e400002-b5a3-f393-e0a9-e50e24dcca9e` | `6e400002-a3b5-93f3-e0a9-e50e24dcca9e` | Write + Notify |
| DATA | `6e400003-b5a3-f393-e0a9-e50e24dcca9e` | `6e400003-a3b5-93f3-e0a9-e50e24dcca9e` | Write / Write Without Response |

- **默认每板唯一 BLE 地址与名称（多板零冲突）**：
  - 固件启动时自动从出厂 `CONF` 区（`0x4FE000` / `0x4FF000`）读取该板唯一的出厂 6 字节 MAC（高位按 BLE 静态随机地址规范置 `0xC0`），若出厂区为空则自动回落到芯片 32 B eFuse 哈希派生；**同一份 `.bin` 刷到多块同型号板子上，每块板的 BLE MAC 都天然唯一**。
  - 主广播包（29 B）含短名 `ZKC42V`/`ZKC21V` + 128-bit 服务 UUID（间隔 `50 ms`，便于安卓首包秒发现）；扫描响应包（13 B）带完整名称 **`ZKC42V-XXXX`** / **`ZKC21V-XXXX`**（`XXXX` 为该板 MAC 末两字节大写十六进制，例如 `ZKC42V-7E4C`）。
  - **多板配对流程**：每块板刷完同一份固件后，用 App 分别连上一次并点击「写入一碰启动 NFC 标签」，App 会自动取当前连接设备的 `gatt.device.address`（真实唯一 MAC）和完整名称写入各自 NFC 芯片；之后多块板放同一桌面也互不串台。

### 4.2 Android BLE 避坑铁律（务必遵守）

1. **禁止跳过扫描直接 `getRemoteDevice(addr).connectGatt()`**：FreeInk 使用 **Static Random Address**（`OB_ADV_ADDR_TYPE_RANDOM`）。在 Android 上直接按 MAC 构造 `BluetoothDevice` 去连随机地址设备经常失败（GATT error `133`）；**必须先用 `BluetoothLeScanner`（`SCAN_MODE_LOW_LATENCY`）扫出 `ScanResult.device` 对象再调用 `device.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE)`**。
2. **所有 GATT 操作必须严格串行**：`requestMtu(247)` → 等 `onMtuChanged` → `discoverServices()` → 等 `onServicesDiscovered` → 写 CMD 的 CCCD (`00002902-0000-1000-8000-00805f9b34fb`, `ENABLE_NOTIFICATION_VALUE`) → 等 `onDescriptorWrite` → 发 `0x01 INFO`。建议在 `FreeInkBleManager` 内部用 `Mutex` + `CompletableDeferred` 把每次写入封装成 `suspend` 函数。
3. **API 33+ 兼容写法**：
   - 写特征值：API 33+ 用 `gatt.writeCharacteristic(char, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)`，低版本先赋值再 `gatt.writeCharacteristic(char)`。
   - 读 Notify：同时覆写新旧两个 `onCharacteristicChanged` 回调，并把通知字节推入 `Channel<ByteArray>(Channel.UNLIMITED)`。
4. **主动断连释放固件休眠**：用户点「断开」、离开 App 或前台 2 分钟无操作时调用 `gatt.disconnect()`，固件断开后立即回到超深睡；App 不发送跨会话的后台重连请求。

### 4.3 命令帧与状态码

- 写入 **CMD**：`[opcode: u8, seq: u8, payload...]`（`seq` 取 `1..255` 递增循环）
- 收到 **CMD Notify**：`[opcode | 0x80, seq, status, payload...]`
- 状态码：`0x00 OK`、`0x01 INVALID`、`0x02 BUSY`、`0x03 CRC`、`0x04 SIZE`、`0x05 STATE`

| 命令 | 请求载荷（LE） | 应答载荷 / 异步事件 | 关键参数 |
| --- | --- | --- | --- |
| `0x01 INFO` | 无 | `ver(u8), w(u16), h(u16), fmt(u8), max_chunk(u16)` | `fmt=2` 表示双平面 1bpp；MTU=247 时 `max_chunk=240` |
| `0x02 BEGIN` | `w(u16), h(u16), fmt(u8), total(u32), crc32(u32)` | `max_chunk(u16)` | 载荷 13 B；`crc32` 用 `java.util.zip.CRC32` 对 `plane0 + plane1` 计算 |
| **DATA 写** | `offset(u32) + chunk(≤max_chunk B)` | GATT Write Response | 从 `offset=0` 顺序递增，逐块 `WRITE_TYPE_DEFAULT` 保证零丢包；更新进度 `sent / total` |
| `0x03 COMMIT` | `crc32(u32)` | 立即回 `[0x83, seq, 0x00]`；刷屏结束异步发 `[0xE2, seq, 0x00]` | 等待 `0xE2` 超时设 **60 秒**（4.2" 全刷约 15–30 秒） |
| `0x04 ABORT` | 无 | `[0x84, seq, 0x00]` | 取消上传 |
| `0x05 CLEAR` | 无 | 立即回 `[0x85, seq, 0x00]`；清屏完发 `[0xE2, seq, 0x00]` | 整屏刷纯白，同样等 `0xE2` |

- 异步错误事件：`[0xE6, seq, status]`

---

## 5. 黑白红三色图像处理（1:1 对齐 `host/zkc_epd.py`）

### 5.1 屏幕参数与 ZKC21V 方向补偿

| 板型 | `INFO` 尺寸 | 可视内容尺寸 | 单平面字节 | 总字节 | 方向与补偿规则 |
| --- | --- | --- | --- | --- | --- |
| **ZKC42V**（4.2"） | `400 × 300` | `400 × 300` | `15,000` | `30,000` | 原生横屏，零补偿 |
| **ZKC21V**（2.13"） | `128 × 250` | `122 × 250`（左对齐贴在 128 宽白色画布） | `4,000` | `8,000` | 物理扫描自带垂直镜像，且实际多横放使用。**默认发送前补偿**：横图（`srcW > srcH`）自动顺时针旋转 `90°` + `mirrorY = true`；竖图 `rotate = 0°` + `mirrorY = true`；右侧 6 列补白 |

> **UI 预览体验铁律**：对 ZKC21V，手机屏幕上展示给用户的「实时预览图」应保持**人类正看的横版 `250 × 122`**（不要镜像也不要竖过来），仅在点击「发送」生成线上传输字节流时再执行 `rotate90 + mirrorY + padTo128x250`！

### 5.2 Kotlin 参考实现：精确三色量化与双平面打包

```kotlin
object BwrQuantizer {
    private val bayer4 = arrayOf(
        intArrayOf( 0,  8,  2, 10),
        intArrayOf(12,  4, 14,  6),
        intArrayOf( 3, 11,  1,  9),
        intArrayOf(15,  7, 13,  5),
    )

    data class QuantizedResult(
        val blackPlane: ByteArray,
        val redPlane: ByteArray,
        val previewBitmap: Bitmap,
    ) {
        val wirePayload: ByteArray get() = blackPlane + redPlane
    }

    fun isRed(r: Int, g: Int, b: Int, redThreshold: Int = 110): Boolean =
        r >= redThreshold && r > g + 25 && r > b + 25

    /** width 必须为 8 的倍数（ZKC42V=400，ZKC21V 补齐后=128；仅预览 ZKC21V 横图时可放宽） */
    fun quantize(
        src: Bitmap,
        threshold: Int = 128,
        redThreshold: Int = 110,
        dither: Boolean = false,
    ): QuantizedResult {
        val w = src.width
        val h = src.height
        val stride = (w + 7) / 8
        val black = ByteArray(stride * h) { 0xFF.toByte() } // 1 = 白, 0 = 黑
        val red = ByteArray(stride * h) { 0xFF.toByte() }   // 1 = 非红, 0 = 红
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val previewPixels = IntArray(w * h)

        for (y in 0 until h) {
            val rowOff = y * stride
            for (x in 0 until w) {
                val c = pixels[y * w + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val byteIdx = rowOff + (x shr 3)
                val bitMask = 1 shl (7 - (x and 7))

                if (isRed(r, g, b, redThreshold)) {
                    red[byteIdx] = (red[byteIdx].toInt() and bitMask.inv()).toByte()
                    previewPixels[y * w + x] = 0xFFC80000.toInt()
                } else {
                    val lum = (r * 299 + g * 587 + b * 114) / 1000
                    val isBlack = if (dither) {
                        val bias = (bayer4[y and 3][x and 3] - 7.5f) * 4f
                        (lum + bias) < threshold
                    } else {
                        lum < threshold
                    }
                    if (isBlack) {
                        black[byteIdx] = (black[byteIdx].toInt() and bitMask.inv()).toByte()
                        previewPixels[y * w + x] = Color.BLACK
                    } else {
                        previewPixels[y * w + x] = Color.WHITE
                    }
                }
            }
        }
        val preview = Bitmap.createBitmap(previewPixels, w, h, Bitmap.Config.ARGB_8888)
        return QuantizedResult(black, red, preview)
    }
}
```

（可选：在照片抖动开关中再提供 Floyd-Steinberg 误差扩散作为进阶选项，Bayer 4×4 保证与 PC 端 `zkc_epd.py` 效果完全一致。）

---

## 6. 内置卡片生成器规范

### 6.1 日历卡片（对齐 `host/calendar_card.py`）

- 农历、干支、生肖、节气（`lunar.getNextJieQi(true)`）与黄历宜忌（`lunar.dayYi` / `lunar.dayJi`）全部由 `cn.6tail:lunar` 离线计算。
- 天气可选异步请求 `https://wttr.in/{city}?format=j1`（超时 6 秒，失败或关闭开关时静默隐藏天气字段，不阻塞出图）。
- 建议以 **2× 分辨率**在 `Canvas` 上绘制后缩放至目标分辨率，再经 `BwrQuantizer`（`dither = false`）量化：
  - **4.2" 月历卡（`400 × 300`）**：
    - 顶栏红底白字（高 52px）：第 1 行「`YYYY年M月D日 星期X`」+ 右对齐「`第W周`」；第 2 行「`农历X月XX · 干支年·属X · XX日`」+ 右对齐「`节气 · 城市 天气 低温~高温℃`」。
    - 星期栏黑底白字（高 24px）：周日起 `日 一 二 三 四 五 六`。
    - 月历网格：每格阳历大号数字 + 农历（初一显示月份）；周末红字；**今日红底圆角块反白**；非本月日期小号黑字。
    - 底栏黄历（高 26px）：红底白字小块「宜」+ 前 3 项；红底白字小块「忌」+ 前 2 项。
  - **2.13" 日报卡（设计为横版 `250 × 122`，发送时走 ZKC21V 补偿）**：
    - 红底顶栏（日期 + 星期 + 天气）、中栏左侧大号日期数字 + 右侧农历/节气/宜忌、底栏「`第W周 · 今年第N天`」。

### 6.2 简易文字 / 便签卡片

- 支持输入：标题（可选）、多行正文、字号（自动适配 / 小 / 中 / 大）、对齐（左对齐 / 居中）、目标尺寸切换（`400×300` / `250×122`）。
- 至少内置 **3 套三色模板**：
  1. **红顶便签**：红底白字标题条 + 白底黑字正文（待办、提醒、Wi-Fi 信息）。
  2. **醒目状态牌**：大字居中 + 红底白字或红框白底（工位状态「开会中 / 勿扰 / 外出」）。
  3. **极简黑白**：黑框白底高对比文字。
- 使用 `StaticLayout` 自动折行，实时预览量化后的三色效果，一键发送上屏。

---

## 7. 界面清单与功能流程

1. **首页 / 设备页（`HomeScreen`）**
   - 顶部设备状态卡：当前连接设备名、分辨率、MAC、「断开」按钮、快捷「清屏」「测试卡」按钮。
   - 主操作按钮：**「NFC 贴近唤醒并连接」**（开启 `ReaderMode` + BLE 扫描）。
   - 辅助按钮：**「写入一碰启动 NFC 标签」**（连接后或选预设板型即可写入 URI+AAR）、**「仅扫描蓝牙」**。
   - 功能入口卡片：相册发图、日历卡片、文字便签；以及最近连接设备列表（支持自定义备注名）。
2. **相册发图页（`ImageEditorScreen`）**
   - Photo Picker 选图 + 实时黑白红三色预览框（按当前连接或选定板型比例显示）。
   - 工具栏：等比裁剪 / 拉伸切换、旋转 90°、水平/垂直镜像。
   - 调节项：黑白阈值滑块（0–255，默认 128）、红色阈值滑块（0–255，默认 110）、抖动开关。
   - 底部发送区：「发送到墨水屏」按钮 + 上传进度条（`0–100%` + 已传字节）+「取消 (`ABORT`)」按钮 + 刷屏等待状态（「墨水屏刷新中，约 15–30 秒...」）。
3. **日历卡片页（`CalendarCardScreen`）& 文字便签页（`TextCardScreen`）**
   - 参数/文案编辑 + 即时三色预览（未连设备也可先预览排版）+ 一键发送上屏。

---

## 8. 真机验收清单

在 Android 开发机上运行 `./gradlew assembleDebug` 安装到真机后，逐项核验：

1. **权限正常**：Android 12+ 首次启动正常申请 `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT`，拒绝时有清晰提示不崩溃。
2. **写入一碰启动标签**：连上 `ZKC42V`（或 `ZKC21V`）后点「写入一碰启动 NFC 标签」贴近价签 → 提示写入成功（可用 NFC Tools 复查确认存在 `freeink://tag?...` 与 `com.freeink.app` 两条记录）。
3. **桌面一碰自动启动 + 自动连接（核心验收）**：
   - 先让墨水屏断开连接进入 `ULTRA_DEEP_SLEEP`（确认蓝牙搜不到）；
   - 关闭/滑掉 FreeInk App，停留在手机系统桌面（亮屏解锁）；
   - 用手机背面 NFC 轻触墨水屏 1 秒 → **手机自动拉起 FreeInk App（无弹窗选择）**，并在启动缓冲后自动搜到并连上该墨水屏、`INFO` 正确返回尺寸。
4. **相册传图与方向验证**：选带黑/白/红的人像照片调节阈值、红色阈值和抖动 → 预览与发送进度 0→100% → 等待约 20 秒收到 `0xE2` → 屏幕显示与手机预览一致，肤色不再误判为红色（2.13" 无镜像、无裁切错位）。
5. **卡片与控制**：发送在线月历卡 / 日报卡（农历、黄历宜忌、中文天气）、文字便签、状态牌图片（上班了/下班了/去拉屎了，4.2" 与 2.1" 可选）、发送测试卡，验证发送进度条、`ABORT` 取消传输和 `CLEAR` 清屏。
6. **休眠回环**：发完图点「断开」或切到后台约 3 秒后蓝牙连接断开，固件立即停止广播并回到超深睡 → 再次桌面碰一碰可稳定循环拉起并连接。

## 客户端版本记录

- v0.1.0 发布 Android APK，支持 NFC 启动、BLE 传图、日历、便签和状态牌。
- v0.1.1（提交 `8321831`）增加实时三色预览，参数变化立即更新画面，2.1 寸预览采用实际可视尺寸。更多页新增固件更新占位入口，尚未执行固件检查或升级。
- `v0.1.1` 联合发布 Android v0.1.1 与固件 v0.2.3。APK 包名 `com.freeink.app`、versionCode 15，APK v2 签名验证通过，证书与 v0.1.0 正式发布相同。
