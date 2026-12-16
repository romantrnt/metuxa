# PC VR on Linux with Quest

Desktop sharing puts a monitor in your headset. It cannot turn a flat game
into VR. For a VR title, stop sharing, choose **one** of these separate
companions, then open its matching app on Quest. Metuxa's Quest app,
credentials, bitrate and input switch do not control either companion.

| Game or requirement | Linux host | Quest app |
| --- | --- | --- |
| Native OpenXR; compatible Steam titles | [WiVRn](https://wivrn.github.io/) | [WiVRn on Meta Store](https://www.meta.com/experiences/wivrn/7959676140827574/) |
| Requires the actual SteamVR runtime | [ALVR](https://github.com/alvr-org/ALVR/wiki/Installation-guide) and native Steam with SteamVR | [ALVR on Meta Store](https://www.meta.com/experiences/alvr/7674846229245715/) |

These links go to setup and store pages, not unattended installers, pairing
links or remote launch commands. Valve's [Steam Link headset requirements](https://help.steampowered.com/en/faqs/view/0E2C-406B-9135-38A4)
list Windows as the supported host; do not assume the same for Linux.

## WiVRn: OpenXR without SteamVR

1. Install the Linux dashboard and a protocol-compatible Quest client via
   the [upstream wizard](https://github.com/WiVRn/WiVRn#readme). Open the
   installed dashboard from Metuxa, or run `wivrn-dashboard` (native) or
   `flatpak run io.github.wivrn.wivrn` (Flatpak).
2. Open WiVRn on Quest and pair with your own PC on a trusted LAN. Connect
   **before** launching the game. Check which runtime the dashboard reports.
3. Prefer native OpenXR. For Steam, use the command the dashboard gives
   for your install in the **game's** launch options. Its [Steam guide](https://github.com/WiVRn/WiVRn/blob/master/docs/steamvr.md)
   describes `PRESSURE_VESSEL_IMPORT_OPENXR_1_RUNTIMES=1` and when paths
   differ inside Steam's runtime. This flag alone isn't a universal fix.
   OpenVR titles need a translator (xrizer or OpenComposite), not both
   runtimes running simultaneously. Compatibility varies by game.
4. Flatpak Steam needs Flatpak WiVRn and additional permissions described
   [upstream](https://github.com/WiVRn/WiVRn#readme). Review these yourself.
   No Flatpak overrides are applied by Metuxa.

WiVRn can temporarily select the OpenXR/OpenVR runtimes, create an output
device and, if enabled, a microphone. Close VR games and disconnect before
changing runtimes. Check system audio defaults afterwards.

## ALVR: SteamVR driver

1. Use native Steam with current Vulkan and hardware video drivers.
   Install SteamVR, run it once, then close SteamVR. Follow the
   [Linux guide](https://github.com/alvr-org/ALVR/wiki/Linux-Troubleshooting):
   for the default Steam library it specifies this **SteamVR** launch option,
   not a global variable or a command to run in a shell:

   ```text
   ~/.local/share/Steam/steamapps/common/SteamVR/bin/vrmonitor.sh %command%
   ```

   Adapt the path to the actual library. Check the guide for hybrid GPUs.
2. Start Steam, open the installed ALVR dashboard (`alvr_dashboard`), then
   launch SteamVR through ALVR. Review the driver settings: ALVR can disable
   other SteamVR drivers. A first driver registration may need a restart.
3. Open ALVR on Quest. Trust only your own headset in Devices. Confirm headset
   and controllers in SteamVR before launching the game. See the
   [installation guide](https://github.com/alvr-org/ALVR/wiki/Installation-guide).

[Valve's Linux support notes](https://help.steampowered.com/en/faqs/view/18A4-1E10-8A94-3DDA)
exclude Steam Flatpak/Snap and flag GNOME Wayland for direct-display leasing.
ALVR's [Flatpak instructions](https://github.com/alvr-org/ALVR/wiki/Installing-ALVR-and-using-SteamVR-on-Linux-through-Flatpak)
are experimental; Metuxa does not enter Steam's sandbox. The ALVR Linux guide
discusses older GNOME versions. Streaming a virtual headset isn't a direct
display test: verify this exact compositor/driver combination on hardware.

## Check actual VR and latency

- A headset should show depth in a VR scene. Lean sideways: nearby objects
  should move relative to distant ones. Verify independent controller poses,
  buttons and audio. A desktop mirror or head-locked screen is not evidence.
  [OpenXR views](https://registry.khronos.org/OpenXR/specs/1.1/man/html/xrLocateViews.html)
  and [ALVR's tracking pipeline](https://github.com/alvr-org/ALVR/wiki/How-ALVR-works)
  explain why the external runtime, not Metuxa desktop capture, owns this path.
- Start with Ethernet to the PC, nearby 5 GHz or better Wi-Fi to Quest and
  hardware encoding. On NVIDIA, start at default WiVRn resolution; upstream
  [warns about latency above it](https://github.com/WiVRn/WiVRn#readme).
  Compare H.264 and HEVC at identical scene, refresh rate and resolution.
  Raise quality only while frame times stay consistent. Test extra buffering
  last: it adds latency. See [ALVR tuning](https://github.com/alvr-org/ALVR/wiki/Settings-tutorial).
- Repeat a 60-second scene after warm-up. Note render, encode, network and
  decode timings where exposed, dropped frames and reprojection. Compare
  median and p95 over the same interval. At 72/90 Hz, one frame is
  13.89/11.11 ms, **not** the end-to-end latency. Don't report desktop FPS,
  ping or host launch as headset motion-to-photon. No game, anti-cheat,
  compatibility or latency guarantee follows from detection.

## What Metuxa checks and launches

Only file hints: system programs under `/usr/bin` or `/usr/local/bin`,
[standard Flatpak deployment metadata](https://github.com/flatpak/flatpak/blob/main/doc/flatpak-metadata.xml)
and common SteamVR monitor-script paths. No process scan, network request,
headset check, Steam login, driver installation or config edit. Missing hints
can mean a portable launcher, alternate library or nonstandard install. Open
those manually. File presence does not verify package authenticity or health.

A separate confirmation is required for each launch. Only root-owned,
non-writable-by-group-or-others system binaries in trusted directories are
eligible. Only the dashboard commands above are used. Metuxa strips bundled
AppImage libraries and passes an allowlist of normal desktop/session variables,
not its pairing data or private descriptors. A detected Snap/Flatpak sandbox,
privileged process or build without glibc 2.34+ uses the manual path. Nothing
tries to escape a sandbox. “Launch requested” means the host command was
executed, not that the dashboard initialized or a game connected.

The separate app may open a network service or remember previously paired
headsets. Use a trusted LAN, review its privacy and access settings, and quit
it separately. Stopping or quitting Metuxa does not stop that service.

References checked 2026-12-16: [ALVR v20.14.1](https://github.com/alvr-org/ALVR/releases/tag/v20.14.1)
([MIT](https://github.com/alvr-org/ALVR/blob/master/LICENSE)),
[WiVRn v26.11](https://github.com/WiVRn/WiVRn/releases/tag/v26.11)
([GPL-3.0](https://github.com/WiVRn/WiVRn#license)) and its
[Flatpak manifest](https://github.com/flathub/io.github.wivrn.wivrn/blob/master/io.github.wivrn.wivrn.yml).
No companion source, library, driver, APK or artwork is bundled or linked.
These are independently installed applications, not certified combinations.
