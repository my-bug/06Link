<p align="center">
  <img src="src/main/res/drawable/ic_carplay.png" alt="06Link" width="112">
</p>

# 06Link

**为领克 06 E01 车机深度定制的 CarPlay 互联软件。**

06Link 将 iPhone 的 CarPlay 接入原车中控和仪表，围绕原车蓝牙、仪表显示、方向盘按键与音频通道进行适配。支持有线和无线连接，可在中控使用导航、音乐、通话与 Siri，并将地图和音乐信息显示到仪表。

**06Link 免费提供，请勿付费购买。**

[更新记录](docs/CHANGELOG.md) · [USB 接口选择](docs/USB_PORTS.md)

## 适配范围

- **车型**：2020 款领克 06。
- **车机**：E01 / BX11QJ，Android 5.1，ARM64。
- **手机**：支持 CarPlay 的 iPhone。

当前适配以这款车机为基础，其他车型和系统版本尚未纳入已验证范围。

## 主要功能

| 功能 | 说明 |
| --- | --- |
| 有线与无线连接 | 有线可选扶手箱或点烟器旁的 USB 口，平板测试可选“原生 USB”。无线使用原车蓝牙与车机热点，E01 车机可在「设置 → 连接 → 车机热点」选择自动或 5 GHz 频段。可设置默认连接方式和自动连接，连接中显示当前步骤。 |
| 原车蓝牙兼容 | E01 默认在无线 CarPlay 交接完成后暂停原车蓝牙，退出投屏后恢复。可在「设置 → 连接」关闭此选项。保留原车蓝牙兼容组件的安装与恢复入口。 |
| 仪表地图 | 提供信息卡片、全屏地图、石墨仪表、浮影仪表、竞速仪表五种样式，支持预览、地图内容大小调整和可关闭的过场动画。地图布局针对原厂信息区域与导航居中进行适配。 |
| 导航与音乐卡片 | 将转向、路名、距离接入原厂路口卡片；音乐卡片显示歌曲、歌手、封面，以及音乐应用提供的歌词信息，可单独关闭。 |
| 方向盘按键与 Siri | 支持上一首／下一首、播放／暂停、语音键唤起 Siri，各项接管可独立开启或关闭；Siri 使用车机麦克风。 |
| 原车音频通道 | 音乐、导航、Siri、通话分别适配原车声道，支持播报期间的音量键调节与媒体混音处理。 |
| CarPlay Ultra 原生空调 | 空调面板支持双区温度、风量、前挡除雾、后窗与后视镜联动加热和前排座椅加热。前排共用一组风向，可点选吹面、吹脚和吹风挡，组合随原车配置。「车机设置」按原车配置显示双区同步、ECO 和空气净化等选项。 |
| 显示与视频 | 默认 60 帧，可手动选择 30 帧。流畅视频、MTK 低延迟和 E01 中控 60 Hz 输出默认开启。 |
| 界面与日志 | 统一首页、设置、连接状态和弹窗样式；日志可直接查看、分页和清空，跨重启保留，总量限制在 1 MB 以内。 |

在 CarPlay 投屏界面，三指同时向下滑动可打开 06Link 设置。从屏幕顶部单指滑动也能直接操作 CarPlay。

## 仪表样式

提供信息卡片、全屏地图，以及石墨、浮影、竞速三套仪表设计。地图和音乐区域围绕原厂车速、转速、指示灯与路口卡片布局；音乐卡片和过场动画可单独开关。五种样式共用 3 秒全屏「竞速启幕」过场。

以下为设计稿。完整日夜预览与切换方法见 **[仪表样式图册](design/instruments/README.md)**。

### 石墨仪表

深蓝灰底色与柔和渐隐，让地图自然融入仪表。

![石墨仪表设计稿](design/instruments/graphite/concept.png)

### 浮影仪表

圆角地图窗口与软阴影，突出地图层次。

![浮影仪表设计稿](design/instruments/relief/concept.png)

### 竞速仪表

炭灰底色、红色斜线与切角布局，呈现运动风格。

![竞速仪表设计稿](design/instruments/sport/concept.png)

在 **设置 → 仪表盘 → 投屏样式** 中预览和选择，应用后重新连接 CarPlay 生效。

## 问题反馈

遇到问题可在 [Issues](https://github.com/my-bug/06Link/issues) 反馈，请说明软件版本、车机系统、iPhone 与 iOS 版本、有线或无线连接，以及具体操作和现象。需要时附上软件日志页面截图，并遮挡个人信息。

## 项目来源与引用

06Link 从早期 06Play 验证版本演进而来，基于 DiPlay 及其上游项目，持续加入领克 06 E01 的专用适配。感谢以下项目及其贡献者：

| 项目 | 与 06Link 的关系 |
| --- | --- |
| [DiPlay](https://github.com/shihabal3amri/DiPlay) | 基础应用来源，提供 CarPlay 连接、音视频与仪表副屏等实现基础。 |
| [xcertplay](https://github.com/shilapi/xcertplay) | DiPlay 的上游 CarPlay 接收器项目；06Link 继承相关协议实现，并参考其核心问题修复。 |
| [DiAuto](https://github.com/shihabal3amri/DiAuto) | DiPlay 早期界面的设计来源，保留相应来源与许可声明。 |
| [DiPlay-Preface](https://github.com/huangwits/DiPlay-Preface) | 原车蓝牙兼容流程的研究参考。 |
| [Tarmac](https://github.com/Altair571/tarmac) | CarPlay 原生空调面板的通信实现来源。 |
| [LIVI](https://github.com/f-io/LIVI) | 车辆状态协议实现来源。Based on LIVI by Lasse Heitgres (https://github.com/f-io/LIVI) |
| [Conscrypt](https://github.com/google/conscrypt) | 用于旧 Android 系统的加密实现支持。 |

许可与第三方说明见 [LICENSE](LICENSE) 和 [NOTICE](NOTICE.md)。06Link 是独立社区适配项目；CarPlay 名称及相关商标归 Apple 所有。
