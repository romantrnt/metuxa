[**English**](README.md) | [Русский](README.ru.md) | [简体中文](README.zh-CN.md)

[![Source license: MIT](https://img.shields.io/badge/Source%20license-MIT-6B7280?style=flat-square)](LICENSE)

<img align="right" width="96" height="96" src="docs/readme/mascot.png" alt="">

# metuxa

[![Release: v0.4.2](https://img.shields.io/badge/Release-v0.4.2-18785A?style=flat-square&logo=github&logoColor=white)](https://github.com/romantrnt/metuxa/releases/tag/v0.4.2) [![Linux: AppImage](https://img.shields.io/badge/Linux-AppImage-584096?style=flat-square&logo=linux&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.4.2/metuxa-0.4.2-x86_64.AppImage) [![Quest: APK](https://img.shields.io/badge/Quest-APK-2F65A8?style=flat-square&logo=meta&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.4.2/metuxa-0.4.2-arm64-v8a.apk) [![Build checks](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml)

**Put your Linux desktop inside a Quest.** Start sharing from the GTK app, pair the headset, then open the stream as a resizable Horizon Home window.

<p align="center">
  <img src="data/branding/metuxa-tux.png" alt="Tux holding the blue Meta infinity symbol" width="30%">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/metuxa-wordmark-dark.svg">
    <img src="docs/assets/metuxa-wordmark-light.svg" alt="metuxa" width="45%">
  </picture>
</p>

[**Linux AppImage**](https://github.com/romantrnt/metuxa/releases/download/v0.4.2/metuxa-0.4.2-x86_64.AppImage) · [**Quest APK**](https://github.com/romantrnt/metuxa/releases/download/v0.4.2/metuxa-0.4.2-arm64-v8a.apk) · [Release notes](https://github.com/romantrnt/metuxa/releases/tag/v0.4.2)

metuxa continues [MetaShare](https://github.com/makemake-kbo/metashare); the original history and MIT attribution are preserved.

[Installation](#install) · [What's new](#preview) · [Build from source](docs/BUILD.md)

**Download 0.4.2 for both devices.** The [0.5.0 source preview](docs/CANDIDATE.md) below is not a signed upgrade. The APK in Actions is unsigned.

<a name="preview"></a>

## What's new in 0.5.0 · preview

Pair once and reconnect by device, even when the PC changes address. Choose your path before sharing. USB and VPN require **Connection → Remember headsets**. On LAN, it’s optional. The desktop and headset must both run the preview to try these controls.

<p align="center">
  <a href="docs/assets/connection-usb.png"><img src="docs/assets/connection-usb.png" alt="USB cable selected with Remember headsets on" width="48%"></a>
  <a href="docs/assets/remembered-headsets.png"><img src="docs/assets/remembered-headsets.png" alt="Remembered headset and Forget on a private VPN" width="48%"></a>
</p>

Linux desktop preview, 0.5.0. These are real GTK windows with sample device IDs and a test address. Select a screenshot for the full view.

| Where you are | On Linux: **Connection** | On Quest |
| --- | --- | --- |
| Same network | **Local network** | **Find nearby PCs** or enter the PC address and port. |
| At the desk | **USB cable** | **Open USB cable on Quest first.** Use a data cable and approve USB networking. Select the PC or enter its link-local IPv6 address. |
| Away from home | **Internet · private VPN** | Join the same private VPN, enter the PC's VPN address, then choose **Internet · private VPN**. |

USB needs a headset that offers CDC-NCM and an active Linux NCM interface. A charging icon or ADB connection doesn't establish this. The VPN option needs Android 13+ and an existing private tunnel, which can run through your own VPS. Metuxa doesn't provision a relay or forward ports. If a cable or tunnel drops, reconnect explicitly. [Route requirements and troubleshooting](docs/ROUTING.md)

<details>
<summary><strong>Pair once, reconnect or remove access</strong></summary>

1. On Linux enable **Connection → Remember headsets**. Choose **Start server**, approve sharing, then **Pair headset → Pair a headset**.
2. On Quest select the PC. On LAN, open **Remembered PCs**. Choose **Remember this PC**. Compare **all ten digits** and confirm on both screens only if they match.
3. Next time, start sharing and select the remembered PC for that route. No new code is needed. On LAN, use **Try current address** if the address changed. **Saved PCs** holds older connection profiles, not proof of identity. Remote input still needs permission.
4. To revoke a headset, choose **Forget → Disconnect and forget** on the PC. **Forget** on Quest removes its local key only. A lost key requires a new pairing. [How remembered devices work](docs/TRUST.md)

</details>

**Latency.** The receiver distinguishes reordered packets from losses and requests repairs immediately. A second gap no longer gives an older gap another 30 ms. [Measure each stage](docs/LATENCY.md) or film the screen and lens together. No headset latency numbers are claimed yet.

**PC VR.** Stop desktop sharing first. The Linux menu’s [PC VR companions](docs/PCVR.md) can open a compatible, separately installed ALVR or WiVRn dashboard after confirmation. That app handles its own setup, pairing and VR stream. Metuxa's desktop panels are still 2D, not a SteamVR driver or OpenXR runtime.

<details>
<summary><strong>PC VR companions on Linux</strong></summary>

<p align="center">
  <a href="docs/assets/pc-vr-companions.png"><img src="docs/assets/pc-vr-companions.png" alt="WiVRn and ALVR setup links with launch disabled until installed" width="572"></a>
</p>

</details>

<a name="install"></a>

## Install 0.4.2

Download the [Linux AppImage](https://github.com/romantrnt/metuxa/releases/download/v0.4.2/metuxa-0.4.2-x86_64.AppImage) and [Quest APK](https://github.com/romantrnt/metuxa/releases/download/v0.4.2/metuxa-0.4.2-arm64-v8a.apk) from the [same release](https://github.com/romantrnt/metuxa/releases/tag/v0.4.2). Check their SHA-256 digests against the release before running either file.

**Linux.** Use x86-64 Linux with glibc 2.39 or newer, Wayland, PipeWire and a compatible capture portal. Ubuntu 24.04 qualifies; 22.04 doesn't. [What if FUSE is missing?](docs/APPIMAGE.md)

```sh
chmod +x metuxa-0.4.2-x86_64.AppImage
./metuxa-0.4.2-x86_64.AppImage
```

**Quest.** Use the ARM64 APK on a compatible headset running Android API 32 or newer. The manifest lists Quest 3 and Quest Pro. For a first install with a single authorized development headset connected, run `adb install metuxa-0.4.2-arm64-v8a.apk`. Open **metuxa 🐧** from the headset's app library. ADB is for installation, not desktop streaming.

**Upgrading?** If you still have `dev.metuxa.quest`, install 0.4.2 alongside it. The package changed to `io.github.romantrnt.metuxa`; previous settings don't transfer. Already on 0.4.2? Keep it installed and wait for a signed update. Don't uninstall it to try a debug build. [Update policy](docs/UPDATES.md)

### Pair and share on 0.4.2

Keep both devices on the same trusted LAN.

1. Open **metuxa** on Linux. Start with one screen and the **Balanced** quality profile. Choose system sound and enable **Allow remote control** before starting if you want it.
2. Click **Start server** and choose what to share in the desktop permission dialog. Input works only if the desktop grants it. Cancelling the dialog cancels that attempt.
3. Open the matching metuxa APK on Quest. Select your PC through discovery or enter its address and base port, normally **7878**.
4. On the PC, open **Pair headset** and press **Pair a headset**. Connect from Quest. Compare all ten digits and confirm on both screens only if they match. Reject unexpected requests. The pairing window closes after one attempt or one minute. Older clients can use **Manual pairing** with the full fingerprint and secret.
5. Adjust the panel's input switches as needed. **Disconnect all** closes the headset sessions; **Stop server** ends sharing. Restarting the server creates a fresh identity, so pair again after a restart.

Keep the pairing code private. Anyone with that run's pairing details may connect while the server is running. Do not expose metuxa to the public internet or configure router port forwarding.

Default network ports: discovery **UDP 7877**, TLS control **TCP 7878-7880** for panels 1-3, and negotiated UDP ports for encrypted media. Protocol 5 is intentionally incompatible with legacy MetaShare clients.

## Features

| What you can share | How it behaves |
| --- | --- |
| Linux desktop | Up to three panels: a physical screen and supported virtual displays. Compatible portals can also share one window in view-only mode. |
| Video and sound | H.265 or H.264, hardware encoding when available. Optional system audio plays on the primary panel; no microphone capture. |
| Input | View-only by default. Movement, clicks, scroll and keyboard are separate controls shared across panels. |
| Layout | Virtual monitor orientation, panel controls, themes and text size are adjustable; a physical screen mirrors its actual orientation. |
| Network and updates | Direct local PC-to-Quest connection. New builds use signed updates; installation stays explicit. |

<details>
<summary><strong>Earlier Quest launcher</strong></summary>

<p align="center">
  <img src="docs/assets/quest-launcher.png" alt="metuxa Android launcher with neutral dark-gray pairing and remote-input controls" width="900">
</p>

This is the earlier Quest interface, not a capture from the 0.5.0 preview.

</details>

## Settings and updates

Open the three-dot menu on the PC or Quest for **Settings** and **About metuxa**. The version appears beside the app name. Quest has separate top/bottom panel modes: always visible, visible on hover, or hidden after a delay. Tap **Controls** to keep the bars open when using hands or a controller. A physical monitor stays as it is on the PC. Supported virtual monitors can switch between portrait and landscape, changing the desktop resolution so applications reflow with upright content. This affects only the selected virtual monitor. See [Monitor orientation](docs/ORIENTATION.md) for support and limits.

Before opening the first stream panel, Quest reads its dimensions over the authenticated connection without starting media, then supplies window-size hints. Saved dimensions or landscape defaults are used if this short check is unavailable. Horizon controls the final outer window size and may preserve a size chosen previously or ignore the hints. The PC’s **System** theme follows the desktop appearance preference, including changes while the app is open.

Updates are hosted by GitHub and signed with the release key. Choose manual checks, notifications or automatic downloads; installation remains explicit. The launcher name is **metuxa 🐧**, with the version shown inside the app.

The 0.4.2 package migration kept the existing release certificate and protocol 5. Older updaters reject the different package name. [Migration and Horizon library labels](docs/UPDATES.md)

## Input without surprises

**Full remote**, **Keyboard only**, **View only** and **Custom** presets reflect the actual movement, click, scroll and keyboard switches. A change applies across all panels. With movement disabled, allowed clicks use the PC cursor's existing position; they do not move it first. Host permissions remain the upper limit on remote control.

**Block all pointer devices** stops pointer forwarding from hands, controller rays and a mouse connected to Quest. The PC's own mouse and keyboard, metuxa's controls and Home hand tracking are unaffected. Keyboard forwarding has its own switch.

Horizon OS can expose hands and controller rays as indistinguishable Android events. Physical-device filters are experimental: they cannot promise “hands off, controller rays on.” Opt-in diagnostics collect bounded device metadata, not text, coordinates, pixels or audio. See the [Quest guide](client/quest/README.md) for the full input model.

## Build from source

Native dependencies: a C++20 compiler, Meson/Ninja, pkg-config, OpenSSL, libcurl, FFmpeg codec/util/swscale/swresample, PipeWire, **sdbus-c++ 1.5**, **gtkmm 4.10+ / GTK4** and json-glib development files.

```sh
meson setup build -Dportal=enabled -Dmutter=disabled -Dbuildtype=debugoptimized
meson compile -C build
meson test -C build --print-errorlogs
PATH="$PWD/build/src/streamer:$PATH" ./build/client/gtk/metuxa-control
```

The control app expects `metuxa-server` beside it or on `PATH`; the last command adds the server from the uninstalled build.

For Quest, use JDK 17, Gradle 8.7 and Android SDK platform/build-tools 34:

```sh
cd client/quest
gradle --no-daemon :app:assembleDebug :app:lintDebug :app:testCore
```

`assembleDebug` produces a debug-signed APK, not a release signature. See [Build instructions](docs/BUILD.md) for setup, optional backends, packaging and test isolation.

## Security and compatibility

metuxa uses pinned TLS for control and AES-GCM for media, with no plaintext fallback. Use a trusted local network and read the [security model](docs/SECURITY.md). Vulnerability reporting guidance is in [SECURITY.md](SECURITY.md).

Both apps use English controls. Metuxa has no hosted relay, unattended server service or microphone forwarding.

## Project map

- `client/gtk/`: Linux control panel and process supervision.
- `client/quest/`: Android launcher, panels, input policies and media client.
- `src/streamer/`: Capture, encoding and authenticated streaming server.
- `tests/`: Protocol, input, security and synthetic integration checks.
- `docs/`: Build, security, configuration and testing guides.

See [CONTRIBUTING.md](CONTRIBUTING.md) for development and review expectations.

## Credits and license

metuxa continues [MetaShare](https://github.com/makemake-kbo/metashare) from commit [`ed13beb`](https://github.com/makemake-kbo/metashare/commit/ed13beb32a705c268a9cfd5ac3c055c9e4ada433). The original **MIT** copyright and license are preserved in [LICENSE](LICENSE).

Dependencies and bundled binaries retain their own licenses. In particular, GPL-enabled FFmpeg and x264 can impose GPL obligations on the combined binary distribution; the MIT source license does not replace those obligations. See [Third-party notices](THIRD-PARTY-NOTICES.md).

metuxa is an independent project and is not affiliated with or endorsed by Meta. Meta and Quest names and marks belong to their respective owners.
