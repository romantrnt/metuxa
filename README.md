[**English**](README.md) | [Русский](README.ru.md) | [简体中文](README.zh-CN.md)

# metuxa

[![Source license: MIT](https://img.shields.io/badge/Source%20license-MIT-6B7280?style=flat-square)](LICENSE)
[![Release: v0.5.3](https://img.shields.io/badge/Release-v0.5.3-18785A?style=flat-square&logo=github&logoColor=white)](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) [![Linux: AppImage](https://img.shields.io/badge/Linux-AppImage-584096?style=flat-square&logo=linux&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-x86_64.AppImage) [![Quest: APK](https://img.shields.io/badge/Quest-APK-2F65A8?style=flat-square&logo=meta&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-arm64-v8a.apk) [![Build checks](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml)

Put a Linux desktop in resizable Quest windows. Start sharing on the PC, pair the headset, then arrange the stream as a Horizon Home window. The Linux control panel and Quest client are native apps.

<p align="center">
  <img src="data/branding/metuxa-tux.png" alt="Tux holding the blue Meta infinity symbol" width="112">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/metuxa-wordmark-dark.svg">
    <img src="docs/assets/metuxa-wordmark-light.svg" alt="metuxa" width="240">
  </picture>
</p>

[**Download both apps**](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) · [Connection guide](#whats-new) · [Full user guide](docs/USER-GUIDE.md)

<a name="install"></a>

## Install the same release on both devices

**Current release: 0.5.3.** Download the [x86-64 AppImage](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-x86_64.AppImage) and [ARM64 APK](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-arm64-v8a.apk). Verify them against [SHA256SUMS](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/SHA256SUMS).

| Device | Before installing |
|---|---|
| Linux PC | x86-64, glibc **2.39+**, Wayland, PipeWire and a compatible capture portal. Ubuntu 24.04 qualifies; 22.04 does not. |
| Quest | ARM64 headset, Android API **32+**. The manifest lists Quest 3 and Quest Pro. ADB is for installation, not streaming. |

```sh
chmod +x metuxa-0.5.3-x86_64.AppImage
./metuxa-0.5.3-x86_64.AppImage
```

For a first install with one authorized development headset connected:

```sh
adb install metuxa-0.5.3-arm64-v8a.apk
```

Open **metuxa 🐧** in the headset library. For an existing release-signed install, use the [upgrade instructions](docs/UPDATES.md); do not uninstall to work around a signature mismatch. [FUSE and AppImage requirements](docs/APPIMAGE.md).

<a name="whats-new"></a>

## Choose a route, then compare the code

| Route | First action | Requirement |
|---|---|---|
| **Local network** | Put both devices on the same LAN; start on the PC. | The PC and headset must be able to reach one another. |
| **USB cable** | Start on Quest, choose USB, allow networking and leave the search open. | A data cable, headset CDC-NCM support and an active Linux NCM interface. Charging or ADB alone is insufficient. |
| **Private VPN** | Join both devices to the existing private VPN; start on the PC. | Android 13+ and a working private tunnel. Metuxa does not provision a relay or forward ports. |

1. On Linux, choose the matching route in **Connect**, then **Start sharing** and select a screen. Wait for **Listening**. For a new headset, choose **Pair a headset** on the same page.
2. On Quest, choose the PC through the selected route. Compare **all ten digits** and confirm on both screens only if they match. They are for comparison, not typing.
3. Open the panel. When finished, use **Disconnect all** on Quest or **Stop sharing** on Linux.

![Quest launcher with local-network, USB and VPN choices](docs/assets/quest-launcher.png)

*The screenshots use sample devices and addresses. They show a test build, not a live headset session; the Quest header retains the test version.*

[Detailed route and pairing steps](docs/USER-GUIDE.md#connect-in-053) · [Troubleshooting USB/VPN](docs/ROUTING.md) · [Remembering and revoking devices](docs/TRUST.md)

<a name="panels-and-input"></a>

## Once the desktop is in view

Up to three panels can show a physical screen and supported virtual displays. A compatible portal can also share one window in view-only mode. Supported virtual monitors can change orientation; a physical monitor mirrors its actual orientation.

<p><img src="docs/assets/connection-usb.png" width="48%" alt="Linux Connect page with USB selected"> <img src="docs/assets/quest-usb.png" width="48%" alt="Quest USB search with a PC found"></p>

**View-only is the default.** Movement, clicks, scroll and keyboard are separate permissions. Optional system sound uses the primary panel; the app does not forward the microphone. The PC's own input and the app's controls remain available when forwarded pointer input is blocked.

[Panel orientation](docs/ORIENTATION.md) · [Input model and limits](client/quest/README.md) · [Settings and updates](docs/USER-GUIDE.md#settings-and-updates)

<a name="connection-model"></a>

## What crosses the connection

```text
Wayland capture → H.265 / H.264 encoder → encrypted media → Quest decoder → panel
             Linux control app ↔ pinned TLS control ↔ Quest launcher
```

The control channel authenticates the peer; media has no plaintext fallback. Discovery does not establish identity. Do not expose pairing codes or forward the ports to the internet. Default discovery is UDP 7877; TLS control uses TCP 7878–7880, with negotiated UDP media ports.

The receiver handles reordering separately from loss and requests repairs. There are **no measured headset latency claims** here. Use the [per-stage latency procedure](docs/LATENCY.md) or film the display and lens together.

PC VR is separate: stop desktop sharing, then use [PC VR companions](docs/PCVR.md) to open a separately installed ALVR or WiVRn dashboard. Metuxa's panels are 2D; it is not a SteamVR driver or an OpenXR runtime.

<a name="build-from-source"></a>

## Build, inspect or change it

[Build instructions](docs/BUILD.md) cover C++20, Meson/Ninja, GTK4/gtkmm, sdbus-c++ **1.5**, PipeWire and the Android toolchain. The control app needs `metuxa-server` beside it or on `PATH`. Build commands and the full project map remain in the [user and development guide](docs/USER-GUIDE.md#build-from-source).

Use [isolated GTK tests](client/gtk/README.md#build-and-tests), the [manual checklist](docs/MANUAL-TESTS.md) and [contribution guide](CONTRIBUTING.md). `--help` and `--validate` inspect options without starting capture, network or input.

0.5.3 fixes Quest decoder scheduling during packet bursts and a PipeWire shutdown loop. [Release notes](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) · [Exact release source](https://github.com/romantrnt/metuxa/commit/5d32bf226831056b757b350ace1657d3e5897082).

<a name="credits-and-license"></a>

## Origin, safety and distribution

Metuxa continues [MetaShare](https://github.com/makemake-kbo/metashare), preserving its history and MIT attribution. The [MIT source license](LICENSE) does not replace the terms of bundled dependencies; the GPL-enabled FFmpeg/x264 distribution has additional obligations. [Third-party notices](THIRD-PARTY-NOTICES.md).

[Security model](docs/SECURITY.md) · [Vulnerability reporting](SECURITY.md) · [Complete user guide](docs/USER-GUIDE.md)

An independent project, not affiliated with or endorsed by Meta. Meta and Quest marks belong to their owners.

<details>
<summary>Complete reference index</summary>

<a name="connect-in-053"></a>
[Connect in 0.5.3](docs/USER-GUIDE.md#connect-in-053)

<a name="install-053"></a>
[Install 0.5.3](docs/USER-GUIDE.md#install-053)

<a name="features"></a>
[Features](docs/USER-GUIDE.md#features)

<a name="settings-and-updates"></a>
[Settings and updates](docs/USER-GUIDE.md#settings-and-updates)

<a name="input-without-surprises"></a>
[Input without surprises](docs/USER-GUIDE.md#input-without-surprises)

<a name="security-and-compatibility"></a>
[Security and compatibility](docs/USER-GUIDE.md#security-and-compatibility)

<a name="project-map"></a>
[Project map](docs/USER-GUIDE.md#project-map)

</details>
