[English](README.md) | [Русский](README.ru.md) | [**简体中文**](README.zh-CN.md)

# metuxa

[![Source license: MIT](https://img.shields.io/badge/Source%20license-MIT-6B7280?style=flat-square)](LICENSE)
[![Release: v0.5.3](https://img.shields.io/badge/Release-v0.5.3-18785A?style=flat-square&logo=github&logoColor=white)](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) [![Linux: AppImage](https://img.shields.io/badge/Linux-AppImage-584096?style=flat-square&logo=linux&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-x86_64.AppImage) [![Quest: APK](https://img.shields.io/badge/Quest-APK-2F65A8?style=flat-square&logo=meta&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-arm64-v8a.apk) [![Build checks](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml)

把 Linux 桌面放进 Quest 中可调整大小的窗口。在电脑上开始共享、配对头显，再将画面放入 Horizon Home 窗口。Linux 控制面板与 Quest 客户端均为原生应用。

<p align="center">
  <a href="docs/assets/quest-launcher.png"><img src="docs/assets/quest-launcher.png" width="900" alt="Quest 启动器显示三种连接方式"></a>
</p>

[**下载两个客户端**](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) · [连接指南](#whats-new) · [完整用户指南](docs/USER-GUIDE.zh-CN.md)

<a name="install"></a>

## 在两台设备上安装同一版本

**当前版本为 0.5.3。** 下载 [x86-64 AppImage](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-x86_64.AppImage) 与 [ARM64 APK](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-arm64-v8a.apk)，并对照 [SHA256SUMS](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/SHA256SUMS) 校验。

| 设备 | 安装前的要求 |
|---|---|
| Linux 电脑 | x86-64、glibc **2.39+**、Wayland、PipeWire 与兼容的捕获门户。Ubuntu 24.04 满足要求，22.04 不满足。 |
| Quest | ARM64 头显，Android API **32+**。清单列出 Quest 3 和 Quest Pro。ADB 仅用于安装，不传输桌面流。 |

```sh
chmod +x metuxa-0.5.3-x86_64.AppImage
./metuxa-0.5.3-x86_64.AppImage
```

首次安装时，只连接一台已授权的开发头显：

```sh
adb install metuxa-0.5.3-arm64-v8a.apk
```

在头显应用库中打开 **metuxa 🐧**。已安装正式签名版本时，请遵循[升级说明](docs/UPDATES.md)，不要为绕过签名不一致而卸载应用。[FUSE 与 AppImage 要求](docs/APPIMAGE.md)。

<a name="whats-new"></a>

## 先选连接方式，再比较配对码

| 方式 | 第一步 | 要求 |
|---|---|---|
| **局域网** | 两台设备接入同一局域网，从电脑开始。 | 电脑与头显能够互相访问。 |
| **USB 线缆** | 从 Quest 开始：选择 USB、允许网络连接，并保持搜索界面打开。 | 数据线、头显 CDC-NCM 支持及有效的 Linux NCM 接口。仅充电或 ADB 连接不够。 |
| **私人 VPN** | 两台设备接入已有 VPN，从电脑开始。 | Android 13+ 与可用的私人隧道。Metuxa 不创建中继或转发端口。 |

1. 在 Linux 的 **Connect** 选择相同方式，点击 **Start sharing** 并选择屏幕，等待 **Listening**。新头显需先在同一页选择 **Pair a headset**。
2. 在 Quest 上按所选方式找到电脑。比较**全部十位数字**，仅在两端一致时确认。数字用于比较，不需要输入。
3. 打开面板。结束时，在 Quest 使用 **Disconnect all**，或在 Linux 使用 **Stop sharing**。

![Quest 启动器中的局域网、USB 与 VPN 选项](docs/assets/quest-launcher.png)

*截图采用示例设备与地址，展示测试构建，并非正在连接的真实头显会话；Quest 标题仍显示测试版本。*

[详细连接与配对步骤](docs/USER-GUIDE.zh-CN.md#whats-new) · [USB/VPN 排障](docs/ROUTING.md) · [记住设备与撤销信任](docs/TRUST.md)

<a name="panels-and-input"></a>

## 桌面出现在眼前之后

最多三个面板可显示物理屏幕与受支持的虚拟显示器。兼容的门户也可将单个窗口以只读方式共享。受支持的虚拟显示器可改变方向；物理屏幕保持其实际方向。

<p><img src="docs/assets/connection-usb.png" width="48%" alt="Linux Connect 页面选择 USB"> <img src="docs/assets/quest-usb.png" width="48%" alt="Quest USB 搜索找到电脑"></p>

**默认为仅查看。** 移动、点击、滚动和键盘各有权限。可选的系统声音通过主面板播放；应用不转发麦克风。即使阻止转发的指针输入，电脑本身的输入与应用控制仍然可用。

[面板方向](docs/ORIENTATION.md) · [输入模型与限制](client/quest/README.md) · [设置与更新](docs/USER-GUIDE.zh-CN.md#设置和更新)

<a name="connection-model"></a>

## 连接中传输什么

```text
Wayland 捕获 → H.265 / H.264 编码 → 加密媒体 → Quest 解码器 → 面板
          Linux 控制面板 ↔ 固定证书 TLS 控制通道 ↔ Quest 启动器
```

控制通道验证对端身份；媒体没有明文回退。发现设备并不等于证明其身份。不要公开配对码或将端口转发到互联网。默认发现端口为 UDP 7877，TLS 控制使用 TCP 7878–7880，媒体 UDP 端口另行协商。

接收器区分乱序与丢包，并请求修复。这里**没有声称已测得头显延迟**。请使用[分阶段测量流程](docs/LATENCY.md)，或同时拍摄显示器与镜片。

PC VR 是另一条路径：先停止桌面共享，再通过 [PC VR companions](docs/PCVR.md) 打开另行安装的 ALVR 或 WiVRn 控制面板。Metuxa 面板仍是二维窗口，不是 SteamVR 驱动或 OpenXR 运行时。

<a name="build-from-source"></a>

## 构建、检查与修改

[构建说明](docs/BUILD.md)介绍 C++20、Meson/Ninja、GTK4/gtkmm、sdbus-c++ **1.5**、PipeWire 与 Android 工具链。控制面板需要在旁边或 `PATH` 中找到 `metuxa-server`。完整命令与项目结构保留在[用户及开发指南](docs/USER-GUIDE.zh-CN.md#从源码构建)中。

可运行[隔离 GTK 测试](client/gtk/README.md#build-and-tests)、使用[手动检查表](docs/MANUAL-TESTS.md)及[贡献指南](CONTRIBUTING.md)。`--help` 与 `--validate` 检查参数，不启动捕获、网络或输入。

0.5.3 修复 Quest 在突发数据包下的解码调度与 PipeWire 退出循环。[发布说明](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) · [准确的发布源码](https://github.com/romantrnt/metuxa/commit/5d32bf226831056b757b350ace1657d3e5897082)。

<a name="credits-and-license"></a>

## 来源、安全与分发

Metuxa 延续 [MetaShare](https://github.com/makemake-kbo/metashare)，保留其历史与 MIT 署名。[源码 MIT 许可](LICENSE)不替代打包依赖的条款；包含 GPL 版 FFmpeg/x264 的发行包有额外义务。[第三方声明](THIRD-PARTY-NOTICES.md)。

[安全模型](docs/SECURITY.md) · [漏洞报告](SECURITY.md) · [完整用户指南](docs/USER-GUIDE.zh-CN.md)

本项目独立于 Meta，未获 Meta 背书。Meta 与 Quest 商标归各自权利人所有。

<details>
<summary>完整参考目录</summary>

<a name="在-053-中连接"></a>
[在 0.5.3 中连接](docs/USER-GUIDE.zh-CN.md#在-053-中连接)

<a name="安装-053"></a>
[安装 0.5.3](docs/USER-GUIDE.zh-CN.md#安装-053)

<a name="桌面始终由你掌控"></a>
[桌面始终由你掌控](docs/USER-GUIDE.zh-CN.md#桌面始终由你掌控)

<a name="设置和更新"></a>
[设置和更新](docs/USER-GUIDE.zh-CN.md#设置和更新)

<a name="可预期的输入行为"></a>
[可预期的输入行为](docs/USER-GUIDE.zh-CN.md#可预期的输入行为)

<a name="从源码构建"></a>
[从源码构建](docs/USER-GUIDE.zh-CN.md#从源码构建)

<a name="安全与兼容性"></a>
[安全与兼容性](docs/USER-GUIDE.zh-CN.md#安全与兼容性)

<a name="项目结构"></a>
[项目结构](docs/USER-GUIDE.zh-CN.md#项目结构)

<a name="致谢与许可证"></a>
[致谢与许可证](docs/USER-GUIDE.zh-CN.md#致谢与许可证)

</details>
