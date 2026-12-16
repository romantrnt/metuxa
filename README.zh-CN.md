[English](README.md) | [Русский](README.ru.md) | [**简体中文**](README.zh-CN.md)

[![Source license: MIT](https://img.shields.io/badge/Source%20license-MIT-6B7280?style=flat-square)](LICENSE)

<div align="center">

# metuxa

**让 Linux 桌面触手可及。在 Meta Quest 中。**

  <img src="data/branding/metuxa-tux.png" alt="Tux holding the blue Meta infinity symbol" width="30%">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/metuxa-wordmark-dark.svg">
    <img src="docs/assets/metuxa-wordmark-light.svg" alt="metuxa" width="45%">
  </picture>

[![Release: v0.5.0](https://img.shields.io/badge/Release-v0.5.0-18785A?style=flat-square&logo=github&logoColor=white)](https://github.com/romantrnt/metuxa/releases/tag/v0.5.0) [![Linux: AppImage](https://img.shields.io/badge/Linux-AppImage-4F627B?style=flat-square&logo=linux&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.5.0/metuxa-0.5.0-x86_64.AppImage) [![Quest: APK](https://img.shields.io/badge/Quest-APK-2664DB?style=flat-square&logo=meta&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.5.0/metuxa-0.5.0-arm64-v8a.apk) [![Build checks](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml)

[下载 0.5.0](https://github.com/romantrnt/metuxa/releases/tag/v0.5.0) · [安全](docs/SECURITY.md) · [参与贡献](CONTRIBUTING.md)

</div>

metuxa 将 Linux 桌面带入 Horizon Home 中可调整大小的普通窗口。PC 端的 GTK4 应用负责控制共享，Quest 端的原生 Android 启动器负责连接。共享什么、与谁配对、允许哪些远程输入，都由你决定。

本项目独立延续自 [MetaShare](https://github.com/makemake-kbo/metashare)，保留原始 Git 历史和 MIT 版权声明。

[安装 0.5.0](#install) · [开发版](#whats-new) · [从源码构建](docs/BUILD.md)

使用正式版时，请在两台设备上都安装 0.5.0。[SHA-256 校验值](https://github.com/romantrnt/metuxa/releases/download/v0.5.0/SHA256SUMS) · [发布源码 64174b69](https://github.com/romantrnt/metuxa/commit/64174b69c59ef309a893ffde75e7a659fac012f9)

<a name="whats-new"></a>

## 如何连接开发版

请用同一份源码构建电脑端和头显端。[0.5.0 正式版](#install) 仍使用旧界面。下图是新版 Linux 与 Quest 的界面测试，设备和地址为示例，并非实机串流录像。

<p align="center">
  <a href="docs/assets/quest-launcher.png"><img src="docs/assets/quest-launcher.png" width="900" alt="Quest 启动器显示三种连接方式"></a>
</p>

| 连接方式 | 先做什么 | Quest 端 |
| --- | --- | --- |
| **Local network** | 让两台设备连接同一个局域网，先在电脑上操作。 | 选择 **Local network**，在目标电脑下点击 **Pair once** 或 **Connect or remember**。 |
| **USB cable** | 先在头显上操作。接上数据线，选择 **USB cable**，允许 USB 网络连接，并保持搜索窗口打开。 | 电脑开始共享后选择 **Connect to USB PC**。手动输入地址只是备用方式。 |
| **Private VPN** | 让两台设备加入同一个专用 VPN，先在电脑上操作。 | 选择 **Private VPN**，然后打开 **Remembered VPN PCs**，或输入电脑的 VPN 内网地址。 |

1. 在 Linux 端打开 **Connect**，在 **Connect via** 中选择相同的连接方式。使用 USB 或 VPN 时必须开启 **Remember headsets**。在局域网上，只有希望下次无需再次配对时才需要开启。远程控制需要单独授权。
2. 点击 **Start sharing**，选择屏幕，等待状态变为 **Listening**。如果是新头显，先在此页面点击 **Pair a headset**，再去头显上选择电脑。
3. 在 Quest 上按表格操作。若出现设备列表，选择 Linux 上显示的电脑 ID，或点击 **Pair a new PC**。首次配对请核对**全部十位数字**，只有完全一致才在两端确认。拒绝任何未主动发起的请求。

如果看到 **Choose pairing mode**，请根据电脑的 **Remember headsets** 设置作答。已记住的设备不同于[手动令牌配置](docs/PAIRING.md)。要撤销访问权限，请在 Linux 端选择 **Forget → Disconnect and forget**。[电脑地址改变后如何重连](docs/TRUST.md)

USB 需要头显支持 CDC-NCM，且 Linux 上有可用的 NCM 接口。能充电或能用 ADB 不代表已建立 USB 网络。互联网模式需要 Android 13 或更高版本，还需要事先配置好专用隧道，例如通过自己的 VPS。Metuxa 不会部署中继或配置端口转发。拔线或隧道中断后，请手动重新连接。[连接条件与排查](docs/ROUTING.md)

<details>
<summary><strong>连接过程中电脑和头显上的界面</strong></summary>

<p align="center">
  <a href="docs/assets/connection-usb.png"><img src="docs/assets/connection-usb.png" width="48%" alt="已选择 USB 并开启头显记忆功能"></a>
  <a href="docs/assets/remembered-headsets.png"><img src="docs/assets/remembered-headsets.png" width="48%" alt="专用 VPN 模式下记住的头显"></a>
</p>
<p align="center">
  <a href="docs/assets/quest-usb.png"><img src="docs/assets/quest-usb.png" width="48%" alt="Quest 已通过 USB 找到电脑"></a>
  <a href="docs/assets/compare-code.png"><img src="docs/assets/compare-code.png" width="48%" alt="配对时显示核对码"></a>
</p>

设备名称和地址不能证明身份。十位数字只需两端核对，无须在头显上输入。

</details>

**延迟。** 接收端区分乱序与丢包，发现缺包时立即请求重传。后续缺包不会让之前的缺包多等 30 毫秒。可以[分别测量各阶段](docs/LATENCY.md)，也可以同时拍摄显示器和头显镜片。暂无头显实测延迟数据。

**PC VR。** 停止桌面共享后，在 Linux 菜单中打开 [PC VR companions](docs/PCVR.md)，确认后可以启动已安装的 ALVR 或 WiVRn 控制面板。配对和 VR 串流由相应应用负责。Metuxa 的桌面面板仍是二维窗口，不内置 SteamVR 驱动或 OpenXR 运行时。

<details>
<summary><strong>Linux 上的 PC VR companions</strong></summary>

<p align="center">
  <a href="docs/assets/pc-vr-companions.png"><img src="docs/assets/pc-vr-companions.png" alt="WiVRn 和 ALVR 设置链接，未安装时启动按钮不可用" width="572"></a>
</p>

</details>

<a name="install"></a>

## 安装 0.5.0

请从[同一正式版本](https://github.com/romantrnt/metuxa/releases/tag/v0.5.0)下载 [Linux AppImage](https://github.com/romantrnt/metuxa/releases/download/v0.5.0/metuxa-0.5.0-x86_64.AppImage) 和 [Quest APK](https://github.com/romantrnt/metuxa/releases/download/v0.5.0/metuxa-0.5.0-arm64-v8a.apk)。运行前请将两个文件的 SHA-256 校验值与发布页提供的值逐一核对。

**Linux。** 需要 x86-64、glibc 2.39 或更新版本、Wayland、PipeWire 及兼容的屏幕采集门户。可使用 Ubuntu 24.04，不支持 22.04。[无法使用 FUSE 时怎么办](docs/APPIMAGE.md)

```sh
chmod +x metuxa-0.5.0-x86_64.AppImage
./metuxa-0.5.0-x86_64.AppImage
```

**Quest。** 此 APK 适用于 ARM64，最低要求为 Android API 32。清单中列出了 Quest 3 和 Quest Pro。首次安装时，若电脑只连接了一台已授权调试的头显，可运行 `adb install metuxa-0.5.0-arm64-v8a.apk`。在头显的应用库中打开 **metuxa 🐧**。这里的 ADB 只用于安装，不用于传输桌面。

**从旧版本升级？** 从官方 0.4.2 升级时，请使用应用的 **Updates** 设置，或在仅连接一台已授权头显时运行 `adb install -r metuxa-0.5.0-arm64-v8a.apk`。不要卸载应用来绕过签名错误。旧包 `dev.metuxa.quest` 可以与新版本共存，其设置不会迁移。[更新与回退](docs/UPDATES.md)

### 在 0.5.0 正式版中配对并共享

1. 使用 USB 时先接上数据线，在 Quest 上打开 **USB cable** 并批准 USB 网络请求。使用 **Internet · private VPN** 时，让两台设备先加入同一个专用 VPN。
2. 在 Linux 端打开 **Stream → Connection**，选择相同的连接方式。使用 USB 或 VPN 时请开启 **Remember headsets**，局域网可选。远程控制需要单独授权。
3. 点击 **Start server**，选择屏幕。等服务器开始监听后，为新头显打开 **Pair headset → Pair a headset**。
4. 使用局域网时，在 Quest 上点击 **Find nearby PCs** 并选择电脑。若开启了记忆功能，请选择 **Remembered PCs → Remember this PC**，而不是 **Connect**。若未开启，则选择 **Connect**。使用 USB 时选择电脑，若搜索失败则输入电脑的链路本地 IPv6 地址和端口。VPN 模式请使用电脑的 VPN 内网地址。每次新配对都应核对全部十位数字后再确认。
5. **Disconnect all** 关闭头显会话，**Stop server** 停止共享。若要撤销头显的访问权限，请在 Linux 端选择 **Forget → Disconnect and forget**。

请不要转发配对码或将 Metuxa 端口暴露到公网。

默认端口：设备发现使用 **UDP 7877**，面板 1-3 的 TLS 控制使用 **TCP 7878-7880**，加密媒体使用协商出的 UDP 端口。协议版本 5 有意不兼容旧版 MetaShare 客户端。

## 桌面始终由你掌控

- **最多三个面板。** 共享一个实体屏幕，并可添加虚拟显示器。如果桌面门户支持，也可通过独立的只读模式共享单个应用窗口。
- **H.265 与 H.264。** 优先使用可用的硬件编码，支持软件回退，并可调整帧率与码率。
- **声音只播放一次。** 可选的系统音频仅由主面板播放。不采集麦克风。
- **明确的输入控制。** 服务端默认仅允许查看。移动、点击、滚动和键盘可独立配置，设置在所有 Quest 面板间共享。
- **显式配对。** 在 PC 上开启一分钟的配对窗口，核对配对码并在两端确认。也可手动输入指纹配对。
- **调整工作空间。** 受支持的虚拟显示器可切换横向或纵向，实体屏幕保持原有方向。顶部和底部控制栏可独立隐藏，还可选择主题、文字大小，并通过 **Controls** 访问面板操作。
- **签名更新。** 在 GitHub 上检查更新，下载已验证的发行文件，并在应用内安装。Android 保留系统确认，Linux 保留备份。
- **本地直连。** PC 与头显通过你的网络直接传输，无需云端中继或账户服务。

## 设置和更新

在 PC 和 Quest 的三点菜单中打开 **Settings** 或 **About metuxa**。版本号以小字显示在应用名称旁。Quest 的顶部与底部控制栏可分别设为始终显示、悬停显示或延时隐藏。**Controls** 按钮始终可用，方便通过手部或控制器固定显示控制栏。实体显示器保持与 PC 上完全相同的方向。受支持的虚拟显示器可以切换横向或纵向；桌面分辨率随之改变，应用窗口重新布局，内容保持正向。只改变所选虚拟显示器。支持范围与限制请参阅[显示器方向](docs/ORIENTATION.md)。

在打开首个视频面板前，Quest 会通过已验证的连接读取尺寸，不启动媒体传输，然后向系统提供窗口大小提示。如果这次简短检查不可用，则使用已保存的尺寸或默认横向尺寸。外层窗口的最终大小由 Horizon 决定，它可能保留先前选择的尺寸或忽略应用的提示。PC 的 **System** 主题跟随桌面外观偏好，也会响应应用运行期间的变化。设置中还可调整文字大小和连接选项。

更新由 GitHub 托管，并使用发布密钥签名。可手动检查、接收提示或自动下载，安装仍需明确操作。Android 保留系统安装确认，Linux 保留旧 AppImage。启动器名称为 **metuxa 🐧**，版本号在应用内显示。

0.4.2 沿用了原有的签名证书和协议版本 5。旧应用的更新器会拒绝包名不同的 APK。[迁移与 Horizon 应用库名称](docs/UPDATES.md)

## 可预期的输入行为

**Full remote**、**Keyboard only**、**View only** 和 **Custom** 预设反映移动、点击、滚动和键盘开关的实际状态。修改会同时应用到所有面板。关闭移动后，允许的点击发生在 PC 光标当前的位置，不会先移动光标。远程输入始终受桌面授权范围限制。

**Block all pointer devices** 阻止来自手部、控制器射线和 Quest 所连鼠标的指针转发。不影响 PC 自身的鼠标与键盘、metuxa 的界面控件或 Home 中的手部追踪。键盘转发由独立开关控制。

Horizon OS 可能将手部和控制器射线表示为无法区分的 Android 事件。物理设备过滤属于实验性功能，不能保证“禁用手部、保留控制器射线”。手动开启的诊断只收集有容量限制的设备元数据，不记录文字、坐标、画面或音频。完整的输入模型见 [Quest 指南](client/quest/README.md)。

## 从源码构建

Linux 依赖：C++20 编译器、Meson/Ninja、pkg-config、OpenSSL、libcurl、FFmpeg codec/util/swscale/swresample、PipeWire、**sdbus-c++ 1.5**、**gtkmm 4.10+ / GTK4** 和 json-glib 开发文件。

```sh
meson setup build -Dportal=enabled -Dmutter=disabled -Dbuildtype=debugoptimized
meson compile -C build
meson test -C build --print-errorlogs
PATH="$PWD/build/src/streamer:$PATH" ./build/client/gtk/metuxa-control
```

控制面板会在自身所在目录或 `PATH` 中查找 `metuxa-server`；最后一条命令将构建目录中的服务器加入搜索路径。

Quest 构建需要 JDK 17、Gradle 8.7 和 Android SDK platform/build-tools 34：

```sh
cd client/quest
gradle --no-daemon :app:assembleDebug :app:lintDebug :app:testCore
```

`assembleDebug` 生成的是调试签名 APK，不是正式发行签名。环境配置、可选后端、打包与测试隔离见[构建说明](docs/BUILD.md)。

## 安全与兼容性

metuxa 使用固定证书指纹的 TLS 传输控制数据，使用 AES-GCM 传输媒体，不回退到明文连接。请在可信的本地网络中使用，并阅读[安全模型](docs/SECURITY.md)。漏洞报告说明见 [SECURITY.md](SECURITY.md)。

应用界面目前为英文。README 翻译仅覆盖文档。不提供互联网中继、无人值守服务或受支持的麦克风转发。

## 项目结构

- `client/gtk/`：Linux 控制面板与进程管理。
- `client/quest/`：Android 启动器、面板、输入策略和媒体客户端。
- `src/streamer/`：采集、编码及经过身份验证的流媒体服务器。
- `tests/`：协议、输入、安全及合成集成测试。
- `docs/`：构建、安全、配置和测试指南。

开发与审查要求见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 致谢与许可证

metuxa 基于 [MetaShare](https://github.com/makemake-kbo/metashare) 的提交 [`ed13beb`](https://github.com/makemake-kbo/metashare/commit/ed13beb32a705c268a9cfd5ac3c055c9e4ada433) 继续开发。原始 **MIT** 版权与许可证保留在 [LICENSE](LICENSE) 中。

依赖项和打包的二进制组件保留各自的许可证。启用 GPL 的 FFmpeg 及 x264 可能对组合二进制发行包施加 GPL 义务；源代码的 MIT 许可证不替代这些义务。详见[第三方声明](THIRD-PARTY-NOTICES.md)。

metuxa 是独立项目，与 Meta 无关联，也未获得 Meta 背书。Meta、Quest 的名称与标志属于各自的权利人。
