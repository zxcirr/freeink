# FreeInk

ZKTEC 电子价签（OM6626 主控）的自制固件和 Python 蓝牙发图脚本。刷完之后直接通过 BLE 往墨水屏推图。

## 支持的板子

| 型号 | 屏幕 | 控制器 | 分辨率 | 颜色 |
| --- | --- | --- | --- | --- |
| ZKC21V (`ZK_EL_OM6626_2.13_V1.1`) | 2.13" | SSD1680 | 128×250（可视 122） | 黑白红 |
| ZKC42V | 4.2" | JD79668AA | 400×300 | 黑白红 |

两块板引脚和协议一致，编译时用 `BOARD` 宏区分。

## 怎么用

### 1. 安装依赖

需要 Python 3.10+：

```bash
pip install -r host/requirements.txt
```

### 2. 编译固件

构建所需的 OnMicro SDK 子集已经放在 `sdk/` 里，不用单独下载。工具链需要 [xPack ARM GNU 12.3.1](https://github.com/xpack-dev-tools/arm-none-eabi-gcc-xpack)（GCC 14 链接 BLE ROM 库会失败）。

```bash
cd firmware/gcc
make BOARD=ZKC21V -j4
make BOARD=ZKC42V -j4
```

生成的 bin 在 `firmware/build/` 下。如果要用外部 SDK，传 `SDK_ROOT=/path/to/OM6626-sdk`。

### 3. 备份并烧录（首次需要 J-Link）

新板子动手前先备份原厂固件，出问题还能刷回去：

- Windows 直接跑 `tools/win/` 下的脚本：`backup_42v.bat` → `flash_42v.bat`（2.13 寸用 `21v`）
- 手动 J-Link 命令见 [docs/HARDWARE.md](docs/HARDWARE.md)

> 注意：固件只写 `0x404000`。**不要全片擦除**，也不要碰 `0x400000–0x403FFF`（引导和工厂校准区，擦了没法恢复）。

### 4. 蓝牙发图

烧好固件就可以拔掉 J-Link，直接蓝牙推图：

```bash
# 发图（自动缩放裁剪，2.13 寸默认带方向补偿）
python host/zkc_epd.py --name ZKC42V --image photo.jpg
python host/zkc_epd.py --name ZKC21V --image photo.jpg --dither   # 照片加抖动效果更好

# 测试卡 / 清屏
python host/zkc_epd.py --name ZKC42V --test
python host/zkc_epd.py --name ZKC42V --clear

# 多块板子同时广播时按地址指定
python host/zkc_epd.py --address A5:5A:00:00:42:C0 --image photo.jpg
```

Windows 下也可以直接用 `tools/win/send.bat`、`clear.bat`、`test.bat`、`daily.bat`。

另外带了个日历卡片脚本（农历、黄历宜忌、节气、天气）：

```bash
python host/calendar_card.py --panel 420 --city Shanghai -o today.png
python host/zkc_epd.py --name ZKC42V --image today.png
```

2.13 寸把 `--panel 420` 换成 `213`，不需要天气加 `--no-weather`。

## 目录和文档

- `firmware/`：OM6626 固件、bootloader（WIP）和 J-Link 脚本
- `host/`：BLE 发图脚本 `zkc_epd.py`、日历生成器 `calendar_card.py` 和示例图
- `tools/win/`：Windows 一键批处理脚本
- `sdk/`：精简后的 OnMicro OM6626 SDK（见 [sdk/NOTICE](sdk/NOTICE)）

更细的资料都在 `docs/` 里：

- [docs/HARDWARE.md](docs/HARDWARE.md)：引脚定义、Flash 分区、烧录与恢复
- [docs/WINDOWS.md](docs/WINDOWS.md)：Windows 使用说明和完整命令行参数
- [docs/protocol.md](docs/protocol.md)：BLE 协议与图像格式
- [docs/BRINGUP.md](docs/BRINGUP.md)：调屏记录、花屏排查和功耗实测
- [docs/OTA.md](docs/OTA.md)：A/B 双槽 OTA 设计（未实现）

## 目前的限制

- 只支持全刷，没有局部刷新
- 默认未开深度睡眠，BLE 常开广播（空闲电流约 3 mA）
- 暂不支持 OTA，更新固件要接 J-Link
- 图片收到后直接刷屏，不存 Flash

## 许可

本项目代码使用 [MIT](LICENSE) 许可；`sdk/` 内的 OnMicro OM6626 SDK 沿用原有的 BSD-3 许可（见 [sdk/NOTICE](sdk/NOTICE)）。
