# FreeInk

ZKTEC 电子价签（OM6626 主控）的自制固件、Android App 和 Python 蓝牙发图脚本。

固件采用 NFC 优先的低功耗模式。平时处于超深睡（蓝牙关闭），手机 NFC 轻贴后经过默认 **5 秒启动缓冲**再开始 BLE 广播。断开连接后，固件在 NFC 唤醒脚释放时回到超深睡。同一份固件刷到多块板子上会自动按出厂 MAC 分出独立地址和名字（如 `ZKC42V-7E4C`）。

## 支持的板子

| 型号 | 屏幕 | 控制器 | 分辨率 | 颜色 |
| --- | --- | --- | --- | --- |
| ZKC21V (`ZK_EL_OM6626_2.13_V1.1`) | 2.13" | SSD1680 | 128×250（可视 122） | 黑白红 |
| ZKC42V (`ZKC42VM-NA`) | 4.2" | JD79668AA | 400×300 | 黑白红 |

两块板引脚和协议一致，编译时用 `BOARD` 宏区分。

## Android App

`android/` 下是配套 Android 客户端（包名 `com.freeink.app`，minSdk 26 / targetSdk 35）：

- **连接墨水屏**。手机 NFC 轻贴产品，读到标签后移开。标签写入本板真实 BLE 地址后，App 会自动连接这台墨水屏。自动扫描只显示 FreeInk 墨水屏，发现多台时可按名称和地址选择。
- **清空屏幕**。连接墨水屏后，在「更多 → 清空屏幕」将屏幕刷成全白。
- **统一创作画布**。启动后默认进入「设备」。底部第四栏「创作」将富文本便签和画板合并，新画布默认纯白，可切换红顶、红框、极简、纯色和相册预设。富文本支持字号、颜色和文本框位置调整。支持三色画笔、油漆填色、添加文字、矩形和圆形，可撤销和重做。选中对象后可以拖动或按 1 像素微调。可切换辅助网格，点全屏自动横屏编辑，也能隐藏工具只展示作品。
- **图片处理**。「相册」可直接发图，也可点「在创作中编辑」添加图文。相册三色量化保护肤色，只把高饱和正红映射为红色。旋转、镜像、阈值、抖动和拉伸变化会立即刷新三色预览。
- **在线日历与中文天气**：农历、黄历宜忌、节气与节假日优先在线获取，失败自动回退本地农历库；天气在线获取并显示中文。
- **状态牌图片**：更多页采用“小按钮流式布局 → 单个预览区 → 上传/取消按钮组”的布局，内置「上班了」「下班了」「去拉屎了」三套 4.2"（400×300）与 2.1"（250×122）独立排版设计，以及图片状态牌「工作中」（4.2"）、「上厕所中」（2.1"）、「吃饭中」（2.1"）；图片素材集中在 `StatusImageCatalog`，后续新增只需加入资源并追加一条目录项。
- **发送进度与省电**：发送显示进度条和取消按钮；App 退到后台约 1 分钟自动断开，前台连接后 2 分钟无操作也会自动断开蓝牙，让墨水屏尽快休眠。
- **蓝牙固件更新**。连接设备后，在「更多 → 固件更新」下载对应板型的新固件。也可选择本地 `*_app.bin` 或更换更新地址。
- **应用更新**。在「更多 → 应用更新」检查 GitHub Release 并下载 APK，通过 Android 系统安装。

<table>
  <tr>
    <td align="center"><img src="docs/images/app-create.png" width="250" alt="创作画布"><br><sub>创作示例 · 静态状态牌与像素微调</sub></td>
    <td align="center"><img src="docs/images/app-create-landscape.png" width="360" alt="横屏编辑"><br><sub>全屏编辑 · 自动横屏</sub><br><br><img src="docs/images/app-create-full.png" width="360" alt="横屏纯画面展示"><br><sub>全屏展示 · 隐藏辅助线与工具</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/app-home.png" width="250" alt="设备页"><br><sub>设备页：NFC 唤醒、蓝牙扫描与连接</sub></td>
    <td align="center"><img src="docs/images/app-calendar.png" width="250" alt="日历卡"><br><sub>日历：在线农历/黄历与中文天气</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/app-more-status-42.png" width="250" alt="更多 · 4.2 状态牌"><br><sub>更多：工作中 4.2" 预览与上传/取消</sub></td>
    <td align="center"><img src="docs/images/app-more-status-21.png" width="250" alt="更多 · 2.1 状态牌"><br><sub>更多：吃饭中 2.1" 预览与上传/取消</sub></td>
  </tr>
</table>

<p align="center">
  <img src="docs/images/hardware-poop.jpg" width="480" alt="4.2 寸墨水屏实拍：去拉屎了">
  <br><sub>4.2" 墨水屏实拍效果</sub>
</p>

构建调试 APK：

```bash
cd android
./gradlew assembleDebug
```

产物位于 `android/app/build/outputs/apk/debug/app-debug.apk`。

当前 Android 版本为 **v0.1.3**，配套固件版本为 **v0.2.5**。[GitHub Release](https://github.com/zxcirr/freeink/releases/tag/v0.1.3)

## 怎么用

### 1. 安装上位机依赖

需要 Python 3.10+：

```bash
pip install -r host/requirements.txt
```

### 2. 获取或编译固件

固件采用独立 Bootloader + 单 App 布局，支持重启到 Bootloader 后通过 BLE 更新 App。
当前固件版本为 **v0.2.5**，支持高速 OTA 和图片传输。固件及下载清单位于 [firmware/releases/](firmware/releases/)。首次 J-Link 安装使用对应板型的
`*_install.bin`，之后蓝牙 OTA 使用 `latest.json` 中的 App 镜像。

SDK 子集已经放在 `sdk/` 里，不用另外下载。工具链用 [ARM GNU Toolchain](https://developer.arm.com/downloads/-/arm-gnu-toolchain-downloads)（xPack 12.3.1 或官方 14.2 均可，Debian 仓库自带的旧版 GCC 14 链接会报错）。

```bash
python3 firmware/tools/release.py release -j4
```

固件上电、NFC 唤醒和复位后默认保留 5 秒启动缓冲（`STARTUP_GRACE_MS=5000`），再初始化 BLE 和低功耗流程。需要调整时传入 `STARTUP_GRACE_MS=毫秒数`。

脚本编译两种板型的 Boot 和 App，产物位于 `firmware/build/`，发布文件位于 `firmware/releases/`。
单独构建及外部 SDK 配置见 [docs/HARDWARE.md](docs/HARDWARE.md)。

### 3. 备份并烧录（首次需要 J-Link）

新板子动手前先备份原厂固件，出问题还能刷回去：

- Windows 直接跑 `tools/win/` 下的脚本：`backup_42v.bat` → `flash_42v.bat`（2.13 寸用 `21v`）
- 手动 J-Link 命令见 [docs/HARDWARE.md](docs/HARDWARE.md)

> 首次安装包写入 `0x404000–0x477FFF`，覆盖原厂 recovery 和 App 镜像范围，务必先保存完整可读 Flash 备份。**不要全片擦除**，也不要碰原厂启动校准区及 MBR。烧完拔掉 SWD 给板子重新上电。NFC 标签请用 App「更多 → 写入一碰启动 NFC 标签」写入当前板子的真实 BLE 地址和名称；固件默认关闭开机自动写 I²C NFC，避免占用 SWD 引脚。

### 4. 蓝牙发图

上电或用手机 NFC 轻贴唤醒后，可在 60 秒广播窗口内连接发图。连接断开且 NFC 唤醒脚释放后，设备回到超深睡，下次使用时再用 NFC 唤醒。

```bash
# 发图（自动缩放裁剪，2.13 寸默认带方向补偿）
python host/zkc_epd.py --name ZKC42V --image photo.jpg
python host/zkc_epd.py --name ZKC21V --image photo.jpg --dither   # 照片加抖动效果更好

# 测试卡 / 清屏
python host/zkc_epd.py --name ZKC42V --test
python host/zkc_epd.py --name ZKC42V --clear

# 多块板子同时广播时按尾号或 MAC 指定
python host/zkc_epd.py --name ZKC42V-7E4C --image photo.jpg
python host/zkc_epd.py --address E0:A3:10:96:7E:4C --image photo.jpg
```

Windows 下也可以直接用 `tools/win/send.bat`、`clear.bat`、`test.bat`、`daily.bat`。

另外带了个日历卡片脚本（农历、黄历宜忌、节气、天气）：

```bash
python host/calendar_card.py --panel 420 --city Shanghai -o today.png
python host/zkc_epd.py --name ZKC42V --image today.png
```

2.13 寸把 `--panel 420` 换成 `213`，不需要天气加 `--no-weather`。

## 目录和文档

- `firmware/`：OM6626 固件、BLE OTA Bootloader、发布文件与 J-Link 脚本
- `android/`：Android 客户端（NFC 一碰启动、BLE 传图、三色预览、在线日历、状态牌图片）
- `host/`：BLE 发图脚本 `zkc_epd.py`、日历生成器 `calendar_card.py`、NFC NDEF 辅助脚本 `nfc_ndef.py`
- `tools/win/`：Windows 一键批处理脚本
- `sdk/`：精简后的 OnMicro OM6626 SDK（见 [sdk/NOTICE](sdk/NOTICE)）

更细的资料都在 `docs/` 里：

- [docs/ANDROID_APP.md](docs/ANDROID_APP.md)：Android 客户端开发指南（NFC 一碰启动、BLE 传图、三色预览、日历与便签卡）
- [docs/HARDWARE.md](docs/HARDWARE.md)：引脚定义、NFC 硬件、Flash 分区、烧录与恢复
- [docs/WINDOWS.md](docs/WINDOWS.md)：Windows 使用说明和完整命令行参数
- [docs/protocol.md](docs/protocol.md)：BLE 协议、图像格式与 NFC NDEF 契约
- [docs/BRINGUP.md](docs/BRINGUP.md)：屏幕驱动、显示故障排查和功耗
- [docs/OTA.md](docs/OTA.md)：Boot + App 升级协议、下载清单和发布流程
- [docs/history/](docs/history/README.md)：版本演进、调试历史和详细实测记录

## 目前的限制

- 只支持全刷，没有局部刷新
- Bootloader 通过 J-Link 安装或更新，BLE OTA 支持 App 镜像更新
- 图片收到后直接刷屏，不存 Flash

## 许可

本项目代码使用 [MIT](LICENSE) 许可；`sdk/` 内的 OnMicro OM6626 SDK 沿用原有的 BSD-3 许可（见 [sdk/NOTICE](sdk/NOTICE)）。
