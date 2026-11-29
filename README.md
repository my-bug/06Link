<p align="center">
  <img src="src/main/res/drawable/ic_carplay.png" alt="06Link" width="112">
</p>

# 06Link

06Link 让 **2020 款领克 06** 的原车中控和仪表用上 iPhone 的 CarPlay。中控可以导航、听歌、接电话和使用 Siri，仪表可以同时显示地图、路口提示和歌曲信息。支持有线和无线连接。

适配车机为 **E01（BX11QJ，Android 5.1，ARM64）**。在 CarPlay Ultra 里可以直接调节原车空调。**06Link 免费提供，请勿付费购买。**

[更新记录](docs/CHANGELOG.md) · [从源码构建](docs/BUILD.md) · [问题反馈](https://github.com/my-bug/06Link/issues)

## 第一次连接

在 E01 上安装车机版 APK，打开 06Link。GitHub 目前提供源码，默认构建的调试包可用于查看界面和设置。实际连接 iPhone 需要带有效 CarPlay 认证材料的车机包。[构建版本说明](docs/BUILD.md)

### 有线 CarPlay

1. 用支持数据传输的线把 iPhone 插到**扶手箱 USB**，这是 06Link 默认使用的接口。
2. 如果用的是点烟器旁的 USB，先到 **06Link 设置 → 连接 → 有线连接 → 使用接口** 选择「点烟器旁 USB」。更换接口后，重新发起有线连接。
3. 在 06Link 首页点「有线连接」，按屏幕提示授权。

在支持 USB 主机模式的安卓平板上测试连接，可在同一位置选「原生 USB」。如果安卓询问是否允许 06Link 访问 USB 设备，选择「允许」。平板可以测试投屏，控制原车空调需要 E01 的硬件接口。[USB 接口说明](docs/USB_PORTS.md)

### 无线 CarPlay

1. 首次使用，打开 **06Link 设置 → 车辆与兼容 → 原车蓝牙组件** 查看状态。如果提示缺少组件，按页面提示在停车、结束通话和投屏后点「安装开机兼容」。
2. 打开 iPhone 的蓝牙和 Wi-Fi，让 iPhone 连上原车蓝牙。如果 06Link 还没自动连接，在首页点「无线连接」。车机会自动开启热点，按手机提示确认 CarPlay。如果车里有多部已配对的 iPhone，可在 **06Link 设置 → 连接 → 连接的手机** 指定下次要连的那一部。
3. 连上后，音乐、导航、Siri 和电话的声音交给 CarPlay。E01 默认在 Wi-Fi 接手投屏后暂停原车蓝牙，断开 CarPlay 后会恢复本次暂停的蓝牙。这个开关在 **06Link 设置 → 连接 → 无线投屏时暂停原车蓝牙**。

要试用 5 GHz，在 **06Link 设置 → 连接 → 车机热点 → 热点频段** 选「5 GHz」。下次开启热点时，06Link 会请求使用这个频段。连接后可在「日志」查看实际信道，车机读不到时会显示「未知」。

## 在 CarPlay 里调空调

用支持 CarPlay Ultra 的 iPhone 连接 E01，如果手机提示选择模式，选「CarPlay Ultra」。连接后，在 CarPlay 应用列表里打开「空调」。面板会读取原车状态，能用哪些功能取决于车辆配置。

| 想调什么 | 在哪里操作 |
| --- | --- |
| 温度、风量和风向 | 在「空调」里选司机或乘客调温，用风扇两侧的箭头调风量。前排共用一组风向，可点选吹面、吹脚、吹前挡，组合按原车配置提供。 |
| 前挡除雾、后窗和后视镜加热 | 前挡除雾单独控制。后窗和两侧后视镜共用一个加热开关。 |
| 制冷和座椅加热 | 在「空调」里可调 A/C、最大制冷、AUTO 和内循环。配备前排座椅加热的车辆可分别调节两侧的加热档位。 |
| 双区同步 | 打开 **CarPlay 车机设置 → 06Link → 双区同步**。开启后，调主驾温度时副驾会跟随。关闭后，两侧可以分别调温。 |
| ECO 和空气净化 | 在 CarPlay「车机设置」的「06Link」分组里查看，按原车配置显示。 |

要听 FM 广播，可以打开车机原有的收音机。06Link 连接时不向 iPhone 上报收音机功能。

## 投屏时的常用设置

在投屏画面上**三指同时下滑**可打开 06Link 设置。单指从屏幕顶部滑动仍可操作 CarPlay。

| 想做什么 | 怎么设置 |
| --- | --- |
| 上车后自动连接 | 在「连接」里开启「开机自启」，把「默认连接」设为有线或无线，再开启「启动自动连接」。 |
| 调画质和帧率 | 在「显示」里选择 30 或 60 帧，默认 60 帧。「流畅视频」「MTK 低延迟」和 E01 的「中控 60Hz 输出」默认开启，更改画面参数后重新连接。 |
| 调导航音量、用方向盘唤起 Siri | 导航播报时用音量键调播报音量。「声音与按键」可以设置上一首／下一首、播放／暂停、语音键唤起 Siri，也可以开启「有线导航高清语音」。 |
| 原厂路口卡片显示 CarPlay 指引 | 在「车辆与兼容」开启「卡片接管」，重新连接后由原厂仪表服务显示手机的路口指引。默认关闭，沿用 06Link 原有方式显示同一份指引。 |
| 选择何时暂停原车高德 | 在「车辆与兼容 → 原厂路口卡片」中，默认「暂停原车高德」会在仪表投屏时暂停高德的路口信息，断开后恢复。若已在车机系统停用 LBSNavi，选「LBS 已停用」即可跳过暂停步骤。 |
| 换仪表样式 | 在「仪表盘 → 投屏样式」选好样式，点「应用样式」，重新连接后生效。同页可调整地图内容大小，也可单独开关音乐卡片和过场动画。 |

仪表可选信息卡片、全屏地图、石墨、浮影和竞速五种样式。音乐卡片可显示歌名、歌手和封面，音乐应用提供歌词时也会显示歌词。下图为三套样式的设计稿。[查看完整日夜预览](design/instruments/README.md)

| 石墨仪表 | 浮影仪表 | 竞速仪表 |
| --- | --- | --- |
| ![石墨仪表设计稿](design/instruments/graphite/concept.png) | ![浮影仪表设计稿](design/instruments/relief/concept.png) | ![竞速仪表设计稿](design/instruments/sport/concept.png) |

## 反馈问题

如果连接卡住，请记下首页显示的步骤，到首页右上角「日志」找到对应时间的记录。反馈时附上 06Link 版本、车机型号、iPhone 和 iOS 版本，以及使用的是有线还是无线。仪表或空调问题请写明当时点了什么、哪块屏幕出现了什么现象。发截图前请遮挡个人信息。[提交问题](https://github.com/my-bug/06Link/issues)

## 项目来源

06Link 是面向领克 06 E01 的独立社区适配项目，基于 DiPlay 和 xcertplay 开发。CarPlay 名称及相关商标归 Apple 所有。

| 项目 | 用途 |
| --- | --- |
| [DiPlay](https://github.com/shihabal3amri/DiPlay) 和 [xcertplay](https://github.com/shilapi/xcertplay) | CarPlay 连接、音视频接收与仪表副屏。 |
| [DiAuto](https://github.com/shihabal3amri/DiAuto) | DiPlay 早期界面的设计来源。 |
| [DiPlay-Preface](https://github.com/huangwits/DiPlay-Preface) | 原车蓝牙兼容实现参考。 |
| [Tarmac](https://github.com/Altair571/tarmac) 和 [LIVI](https://github.com/f-io/LIVI) | CarPlay 原生空调和车辆状态通信。Based on LIVI by Lasse Heitgres (https://github.com/f-io/LIVI) |
| [Conscrypt](https://github.com/google/conscrypt) | 旧版 Android 的加密通信支持。 |

[项目许可证](LICENSE) · [第三方声明](NOTICE.md) · [贡献指南](CONTRIBUTING.md)
