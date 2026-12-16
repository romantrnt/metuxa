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

**0.5.0 is in development.** The downloads above are still 0.4.2. In the [candidate](docs/CANDIDATE.md), [remember a PC](docs/TRUST.md) after comparing the code once, choose [LAN, USB or private VPN](docs/ROUTING.md), and [measure frame age](docs/LATENCY.md). [PC VR](docs/PCVR.md) opens a separate compatible dashboard, not a built-in SteamVR driver.

## Install and pair

Get the matching **AppImage** and **APK** above. If you have the old Quest app, install the new APK manually once: the package changed in v0.4.2, so the old app and its saved PCs stay separate. [Migration notes](docs/UPDATES.md)

The Linux download requires **x86-64 Linux with glibc 2.39 or newer** (Ubuntu 24.04 or equivalent), a Wayland desktop, PipeWire and a compatible capture portal. Ubuntu 22.04 and older are not supported by this AppImage. [AppImage requirements and FUSE fallback](docs/APPIMAGE.md)

```sh
chmod +x metuxa-0.4.2-x86_64.AppImage
./metuxa-0.4.2-x86_64.AppImage
```

Start with one screen and both devices on the same local network. [Pair and share step by step](#start-here)

## Start here

See [Releases](https://github.com/romantrnt/metuxa/releases) for available downloads, checksums and version-specific installation notes. Use matching Linux and Quest versions.

You need:

- A Linux Wayland desktop with PipeWire and a compatible screen-capture portal. Remote control, application-window capture and virtual displays depend on the desktop's portal/compositor support.
- A Meta Quest headset with a compatible Horizon OS runtime. The APK targets ARM64 and requires Android API 32 or newer; the manifest declares Quest 3 and Quest Pro. This is a 2D Android app, not an OpenXR runtime.
- A reachable local network between the PC and headset. A good wireless connection matters more than a high frame-rate setting.

### Pair and share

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
<summary><strong>The desktop control panel</strong></summary>

<p align="center">
  <img src="docs/assets/control-panel.png" alt="metuxa GTK control panel, stopped, showing capture, sound, input and quality settings" width="650">
</p>

Linux control panel with sharing stopped.

</details>

<details>
<summary><strong>The Quest launcher</strong></summary>

<p align="center">
  <img src="docs/assets/quest-launcher.png" alt="metuxa Android launcher with neutral dark-gray pairing and remote-input controls" width="900">
</p>

Quest launcher rendered with native Android Views.

</details>

## Settings and updates

Open the three-dot menu on the PC or Quest for **Settings** and **About metuxa**. The version appears beside the app name. Quest has separate top/bottom panel modes: always visible, visible on hover, or hidden after a delay. Tap **Controls** to keep the bars open when using hands or a controller. A physical monitor stays as it is on the PC. Supported virtual monitors can switch between portrait and landscape, changing the desktop resolution so applications reflow with upright content. This affects only the selected virtual monitor. See [Monitor orientation](docs/ORIENTATION.md) for support and limits.

Before opening the first stream panel, Quest reads its dimensions over the authenticated connection without starting media, then supplies window-size hints. Saved dimensions or landscape defaults are used if this short check is unavailable. Horizon controls the final outer window size and may preserve a size chosen previously or ignore the hints. The PC’s **System** theme follows the desktop appearance preference, including changes while the app is open.

Updates are hosted by GitHub and signed with the release key. Choose manual checks, notifications or automatic downloads; installation remains explicit. The launcher name is **metuxa 🐧**, with the version shown inside the app.

Version 0.4.2 starts the permanent Android package `io.github.romantrnt.metuxa`. Install it manually once: Android treats it as a separate app from `dev.metuxa.quest`, so the old app and its data stay in place. Saved PCs and settings do not transfer. Earlier in-app updaters correctly reject the new package; later updates within the new package work normally. The release signing key and protocol 5 are unchanged. See [Updates](docs/UPDATES.md) for the migration and Horizon's library-label limits.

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

The app interfaces are currently English. These README translations cover the documentation only. There is no internet relay, unattended server service or supported microphone forwarding.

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
