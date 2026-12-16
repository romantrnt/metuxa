# metuxa for Quest

A native, resizable Android 2D application for Quest/Horizon OS. The launcher
opens first. Discovery suggests PCs; it never chooses or trusts one for you.
The Android package is `io.github.romantrnt.metuxa`. It can coexist with the
older `dev.metuxa.quest` app and the original `com.metashare.client` installation.
Source namespace remains `com.metashare.client` to preserve continuity with
MetaShare. See [the package migration](../../docs/UPDATES.md#android-package-migration)
before moving from an older metuxa installation.

## App name and version

The application, launcher and requested Activity title use **metuxa 🐧**, without
a version number. The installed version appears beside the **metuxa** header in
smaller gray text, and in **Settings** and **About**. Use the three-dot menu to
open either. **About** includes the project artwork, GitHub link and credits.

Horizon controls its outer window decoration and library cache. Check the
in-app version or Android's package information if a library entry looks stale.

## Connect

Choose the same route on both devices. You do not need a token or fingerprint
for normal pairing.

- **Local network:** put both devices on the same network. Start sharing on
  Linux, then choose **Local network** on Quest. Under your PC, choose
  **Pair once** for a temporary connection or **Connect or remember** for a
  remembered one. If an older PC shows **Choose pairing mode**, match the
  **Remember headsets** setting on Linux. If discovery is unavailable, use
  **Enter a local address → Use this address** (default port **7878**).
- **USB cable:** start here on Quest. Connect a data cable, select **USB cable**
  and approve USB networking. Leave the search open while you start sharing
  on Linux. Choose **Connect to USB PC** when the PC appears. If needed,
  select **Search again**. A manual address is optional. USB needs a
  compatible USB network interface, not just a charging cable.
- **Private VPN:** join both devices to your own private VPN. Start sharing on
  Linux, then select **Private VPN** and use **Remembered VPN PCs** or enter
  the PC's private VPN address. This is not a public relay.

On Linux, open **Connect**, select the route and enable **Remember headsets**
for USB or VPN, or to remember this device on LAN. Leave **Local discovery**
enabled for automatic LAN or USB search. Choose **Start sharing**, select a
screen and wait for **Listening**. For a new headset, open **Pair a headset**
before selecting the PC on Quest. One window admits one request for up to
one minute. Compare all ten digits on both screens. Confirm on both only if
they match. Do not type those digits into a token field.

Discovery is unverified. A short PC ID is only a label. Reconnecting to a
[remembered PC](../../docs/TRUST.md) verifies its key again. Forgetting that
PC on Quest disconnects an active remembered session to it. To revoke a
headset's access on Linux, choose **Forget → Disconnect and forget**.

**Enter a local address → Manual pairing details** is the separate manual
[temporary pairing](../../docs/PAIRING.md) path. Use the full SHA-256
fingerprint and 32-character token from the PC, or **Saved token profiles**.
Up to eight profiles can be saved. Tokens are encrypted using an AndroidKeyStore
AES-GCM key bound to their endpoint. Auto-connect is opt-in for one saved
profile. Restarting the temporary server changes its credentials. Forgetting a
profile removes its auto-connect setting but does not end a live session.

In a stream, choose **Settings → Input, sound and saved PCs** from the
three-dot menu to return to the launcher. **Disconnect all** closes all
panels and releases remote input. The toolbar remains reachable when remote
pointer input is blocked. Pairing data is excluded from Android backups and
device transfers.

## Granular remote input and hand tracking

In **Customize input**, four independent switches apply immediately to
**all current and future metuxa windows**:

- **Move / hover**: whether remote pointer coordinates are sent.
- **Click, hold and drag buttons**: whether pointer buttons can be pressed.
- **Scroll**: vertical and horizontal wheel input.
- **Keyboard, IME and pasted text**: all remote keyboard paths, including queued
  paste delivery. This switch is independent of pointer-device rules.

Click-only is supported: when movement is off, clicks occur at the **existing
PC cursor position**, without a hidden coordinate update. Dragging requires
movement. Movement-only never presses buttons; scroll-only never sends a
pointer position or click.

**Full remote**, **Keyboard only** and **View only** presets set the input
switches. The active preset reflects the current settings; other combinations
show **Custom**. The default remains full client-side input, while server permission still
controls whether any remote input is accepted.

Open **Pointer device rules** to choose among:

- **All pointer devices (unfiltered)**, including unknown and virtual sources.
- **Block all pointer devices**, regardless of action switches. The independent
  keyboard setting and native launcher/toolbar controls remain available.
- **Only selected physical pointer devices (experimental)**, using an explicit
  Android device-descriptor allowlist.
- **All identifiable physical pointer devices except selected**, using a
  separate device-descriptor exclusion list.

Both filtered modes deliberately reject unknown, virtual and unidentified
Android devices. An empty allowlist blocks every pointer; an empty exclusion
list allows identifiable non-virtual pointers only. Saved absent devices can be
removed from either list, and replugging may change an Android identity.

Quest Home may expose hands and controllers as identical MotionEvents or as the
same Android device. Device names/descriptors are not proof of physical origin;
these filters **cannot promise hand-only blocking**. Blocking every remote
pointer is the dependable option when no pointer source should control the PC.
It does not disable hand tracking elsewhere in Home.

Every policy change releases held pointer buttons and modifiers, clears scroll
remainders, cancels queued paste and invalidates unsent transport input. Old
Android events and old IME connections cannot resume after a policy change.
After rearming, each physical pointer must report a neutral button state before
pressed events are accepted; a new zero-button touch contact may begin directly.
Fresh key-down events are required as well. An active pointer gesture belongs
to one Android device, so another device cannot interrupt its drag. Removing
the owning device releases its buttons. This ownership remains active when
click output is disabled, allowing the permitted movement and scroll to continue. The keyboard remains enabled unless its own switch is off, but
an in-progress paste is intentionally cancelled when any input policy changes.

An event already claimed for a network write cannot be recalled. The sender
orders release-all after that event and before any new-policy input; no UI
thread waits on the socket. Cancellation, focus loss, pause, disconnect and
surface destruction also release input. Native app controls remain usable even
in View only or with every pointer source blocked.

## Keyboard, windows and sound

- **Keyboard** opens the Android IME. Hardware navigation, modifier keys and
  shortcuts are supported. IME composition is not sent repeatedly as partial text.
- Pasted text is paced at up to 160 characters/second. Later keys, including
  Enter, wait behind it. At most 4096 pending operations are accepted; an
  oversized commit is rejected visibly instead of silently truncated.
- Keep the panel focused until **Text sent**. Losing focus or disconnecting
  cancels unsent text with a visible message; some text may already have arrived.
- The main panel opens up to three available monitors. All panels use the same
  selected endpoint, fingerprint and pairing session. Stale/restored panels
  cannot independently discover or connect to another PC.
- Only monitor 1 can play audio, and its setting can disable audio entirely.
  Other panels never create a second audio playback owner.
- A destroyed rendering surface stops its media session. A new surface starts a
  new stream to the same selected PC. Old callbacks cannot mutate the replacement.

## Desktop orientation and Horizon panel size

**Display** in a monitor toolbar opens source information or the orientation
selector. A physical monitor is mirrored exactly as the PC presents it. It has
no independent rotation control in metuxa. A shared application window follows
that window's shape. Use an added virtual monitor for a portrait desktop while
keeping the laptop's physical screen landscape.

A server that advertises orientation support for its own virtual monitor can
switch that desktop between **Landscape** and **Portrait**. The compositor
changes the virtual display dimensions, so applications reflow normally. The
client does not tilt the decoded picture. Local image-rotation preferences from
v0.3.0 are ignored, including for physical monitors.

Changing a virtual desktop briefly pauses input and media, then reconnects that
monitor to the same authenticated endpoint with fresh media keys and decoder
configuration. A failed or timed-out request also reconnects to learn the actual
size; it never replays the orientation command. This explicit reconnect still
runs when automatic reconnect is disabled. If the PC reports that the virtual display could not be restored, this monitor
stops retrying and asks you to restart sharing on the PC, then pair again.
Older servers or unsupported sources
show an explanation instead of sending a command. Changes to a physical display
on the PC during sharing require restarting sharing to renegotiate capture.

All Activities declare a resizable **1280 × 720 dp landscape** initial panel.
The primary stream opens in its own task. Before its first launch for a
connection, a bounded pinned-TLS probe reads authenticated HELLO dimensions and
closes completely on a background thread. It never sends READY, starts media,
or forwards input. The new stream task then requests bounds with that aspect
ratio and establishes a separate authenticated connection with fresh media keys.
Return to an already-open stream never probes its active connection. DNS,
connection and socket-read budgets are 1.5 seconds; cancellation is requested
after 6 seconds. Completion still waits for background TLS close, so 6 seconds
is not a guaranteed end-to-end limit.

If metadata cannot be read, launch uses the saved dimensions for that PC and
monitor, or 16:9 when none are saved. The normal stream still authenticates and
reports connection errors; a sizing failure never weakens trust. Secondary
panels use saved/default launch dimensions. Each validated stream size updates
the requested Android portrait/landscape orientation and aspect-preserving video
fit. Leaving the launcher cancels the probe; stale results cannot open a panel
for a replaced connection.

These are window-manager requests. Horizon can restore an earlier panel size or
ignore launch bounds and orientation hints; exact resizing of an already-open
panel is not guaranteed by these public APIs. Use Home's panel resize controls
when needed. The image remains upright and letterboxed without stretching.
The manifest follows Meta's [initial window size guidance](https://developers.meta.com/vr/documentation/android-apps/port-an-existing-app/)
and [resizable layout guidance](https://developers.meta.com/vr/documentation/android-apps/gaze-app-config/).
Android documents the limits of [ActivityOptions.setLaunchBounds](https://developer.android.com/reference/android/app/ActivityOptions#setLaunchBounds(android.graphics.Rect)).

The launcher uses a graphite palette, with native switch rows and compact
settings menus. **Pointer device rules** and **Input diagnostics** expand in
place. The **three-dot menu** and **Disconnect** stay reachable on narrow stream panels; the toolbar
collapses before cutting off an action label.

## Opt-in input diagnostics

Collection starts **off** for every app process. The inspection view shows only:
source, tool type, numeric device ID, action and buttons, plus a bounded mapping
of current device name/vendor/product/descriptor/virtual/external metadata.
It never records coordinates, keyboard events, typed text, screenshots, pairing
secrets or remote content.

The rolling buffer holds at most 80 samples at 10 samples/second, in memory only.
The device mapping is capped at 16 devices. **Reset** erases collected samples;
disabling collection clears them too. No file upload, telemetry or log export
occurs. Metadata can help compare hands/controllers/mice on a particular Quest
runtime, but cannot establish a reliable hand/controller distinction on its own.

## Protocol and architecture

- Discovery: LAN `METUXAD1`, protocol 5, UDP **7877**. Legacy 80-byte
  responses carry no pairing hint. Negotiated 88-byte responses can suggest
  the mode and window state. [Scoped USB discovery](../../docs/ROUTING.md)
  uses a separate link-local beacon and, where supported, mDNS.
- Control: pinned TLS on **7878 + monitor index**, pairing authentication before
  the stream description. No cleartext or legacy-v4 fallback.
- Media: H.265/H.264 video and Opus audio transported as authenticated encrypted
  UDP packets. Android framework `MediaCodec`, `AudioTrack`, and `TextureView`
  decode and render without an OpenXR or third-party media dependency.
- The source-derived decoder keeps dependency-preserving queues and keyframe
  recovery rather than blocking the RTP receiver on decoder availability.
- `MainActivity`: launcher, pairing and settings.
- `ConnectionCoordinator`: one selected connection and global pointer policy.
- `BaseStreamActivity` / `StreamActivity` / `MonitorActivity`: panel lifecycle.
- `InputOptions`, `InputLifecycle`, `PointerPolicy`, `InputState`, `KeyboardQueue`: isolated
  state machines covered by executable Java tests.
- `StreamSession` / `SecureTransport` / `RtpReceiver`: authenticated transport.

## Build and tests

Requires an existing JDK 17, Gradle 8.7, Android SDK platform/build-tools 34, and
cached Android Gradle Plugin 8.5.0. No NDK or CMake is needed.

```sh
cd client/quest
JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/android-sdk \
  GRADLE_USER_HOME=/path/to/existing-gradle-cache \
  /path/to/gradle-8.7/bin/gradle --offline --no-daemon \
  :app:assembleDebug :app:lintDebug :app:testCore
```

The APK is `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`. This is a
locally debug-signed test build, not a production release signature.

The standalone tests require only JDK 17 and Python 3, no network or Android
runtime:

```sh
JAVA_HOME=/path/to/jdk17 bash tests/run-core-tests.sh
```

[Android View tests](tests/ui/README.md) cover layout and interaction. For
physical-device checks, follow the [acceptance checklist](../../docs/MANUAL-TESTS.md).
The build and test commands above do not install or launch the APK, capture a
desktop or inject input into the user's session.
