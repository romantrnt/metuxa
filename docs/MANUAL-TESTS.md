# Live acceptance checklist

Use a test desktop and headset you are ready to interrupt. Keep the previous release available for rollback. Record the device and OS versions with each result.

## Linux menu on a real desktop

On Wayland, open the overflow using the pointer, then a keyboard. Click
outside: the menu must dismiss without changing tabs. Reopen it, select
Settings, PC VR companions or About, then close the new window with Escape
and return to the original tab. The isolated Weston run checks the normal
autohide setting but has no user input seat. Only for its overflow screenshot
it renders the same menu without a grab, then restores the setting. This
does not prove that pointer grabs work on a physical desktop.

## Connection screen: development build

Use a fresh, isolated profile for first-run cases, then a separate test
profile with an existing remembered PC. Never remove a real user's keys.
Record the app builds, connection type, last visible status and whether a
frame actually arrived. A PC result, TLS connection or preview window alone
does not count as playback.

- At 620×700 and 780×850 on Linux, test 100% and 150% text with **Connect**
  and **Activity**. Opening a large three-screen summary must not enlarge the
  window or stretch the remote input switch. The pairing code, deadline,
  checkbox and both decisions must fit. No second pairing action or setup
  instructions may compete with that decision.
- On Quest check 1280×720, 850×500 and 640×360 at both text sizes. Check
  the narrower 360×225 window separately: the three route actions and the
  code must fit; scrolling for results and supporting text is allowed.
  The keyboard must not open until an entry field is selected. With three
  nearby PCs, scroll to the third, fail pairing and check that the failure
  scrolls into view. Repeated updates must not steal focus from the user.
- Hold the system picker open for more than a minute. No PC should be
  advertised before the listeners are ready, and no pairing time should be
  spent while the picker is open. Test both LAN modes, an old discovery
  response and a manual address. A stale or incorrect mode hint must not
  grant access, change saved credentials or trigger a protocol downgrade.
- On USB, test starting on the PC before granting access. Approve the
  system request on Quest, then retry on the PC without toggling Remember.
  A previously missing key store must never be silently recreated. Test
  discovery with and without Avahi, plugged in with Wi-Fi also enabled,
  and after disconnecting and replugging. For a discovered PC, the headset
  should never require entering an IPv6 address. With discovery off,
  manual entry must remain available without switching networks.
- With a new address and a remembered device, confirm the existing PC ID
  can be chosen without re-pairing. Reassign the address to another test
  PC: it must not be trusted, overwrite the existing key or receive a saved
  bearer. Cancel or lose the route during comparison and verify that no
  late callback reconnects or reopens the previous attempt.

## Launch and pair

- Opening either app with default settings must not start sharing. Discovery suggests PCs without connecting. Invalid address, port, fingerprint or token must show a useful error.
- Cancel the portal picker, deny control, close the dialog, and retry. Status must match the result; repeated Start must not create duplicate servers. Stop must close a pending capture request.
- Open **Pair a headset** on the PC. Compare all ten digits and confirm on both screens. Repeat with mismatched digits, unexpected requests, Cancel on either side, expiry and server restart. Cancelled or unconfirmed attempts must not stream or forward input.
- Cancel an attempt and immediately begin another. An old dialog must not approve or cancel the new request. Closing the Quest launcher cancels its pending attempt.
- Test manual pairing with the exact fingerprint and token. Wrong credentials, legacy MetaShare and unrelated LAN servers must not receive desktop video or control. Stop/Start changes the server identity; saved credentials must fail until deliberately replaced.
- Enable auto-connect for one manually saved token profile and restart Quest. Only that endpoint may be selected. Forget it and confirm automatic connection stops.

## Desktop and media

- Share one 1920×1080 display at 72 fps. Compare H.265 hardware and H.264 software encoding; check the reported encoder and readable small text.
- Try audio Off/System with one, two and three panels. Audio must play once, through the primary panel only. No microphone capture.
- Secondary panels must use the selected PC, never another discovery offer. Close/reopen them twenty times. Closing the primary disconnects the others.
- Try view-only single-window capture. The portal must offer an actual application window, not silently share a whole monitor; availability depends on the portal.
- Run for 30 to 60 minutes. Record stability and comfort. Measure latency separately rather than inferring it from frame rate.

## Input

- With host remote control off, neither keyboard nor pointer input may reach Linux. Enable it before Start, grant the portal permission, then test click, drag, scroll, Ctrl/Alt/Shift, navigation, Unicode/Russian text, Backspace and Enter.
- During a drag or held modifier, block pointer input, disable remote input on PC, disconnect Wi-Fi, pause Quest, lose focus, and stop the app. No remote key or button may remain held.
- Open all panels and set **Block all pointer devices** once. Hands, controller rays and a Quest-connected mouse must not forward pointer actions in any panel, including newly opened ones. Home hand tracking, the PC mouse and native app controls must remain usable.
- Test Move/hover, Click, Scroll and Keyboard independently. Movement off with clicks on must click at the existing PC cursor without moving it. Clicks off must never synthesize a drag. Scroll-only must not move or click.
- Disable scroll with a partially accumulated wheel step; it must not leak later. Disable keyboard during a paste or held modifier; pending text must stop and held keys release.
- Compare **Full remote**, **Keyboard only**, **View only** and **Custom** with the actual switches. Reopen the launcher and panels to check persistence.
- Test both physical-device filters. Unknown and virtual sources must stay blocked. Replugging a selected mouse may change its identity; stale selections must be removable.
- Drag with an allowed mouse while a blocked hand/controller hovers, clicks or scrolls. The blocked source must not move or release the mouse drag. Unplugging the owner must release its buttons.
- Re-enable input while a mouse button is still held, then press another button. The old button must not return without a release and fresh press.
- Hold remote Ctrl, focus a native toolbar button, then release Ctrl. Linux must not retain the modifier. Click the viewport and confirm remote keyboard input resumes.
- Test IME composition and a 300-character paste followed by Enter. Text must arrive once and in order. Losing focus or disconnecting cancels unsent text visibly. An oversized paste must be rejected rather than truncated.
- The Quest virtual keyboard produces keyboard input even when selected by hand. Blocking pointer devices must leave it available; the Keyboard switch must block it.

## Panels and appearance

- With a landscape physical screen, launch the Quest app and connect. Check the initial outer Horizon window, then repeat on a first-ever connection to a portrait or non-16:9 source, and after manually resizing the panel. Wrong credentials or a timed-out size check must not establish trust or start a stream silently. Record Horizon OS version and whether it honors initial bounds/orientation hints.
- The physical monitor must match the PC exactly. Its Orientation action must explain that an independent portrait workspace needs a virtual screen and must never rotate decoded pixels or change the PC display configuration. Saved image-rotation settings from 0.3.0 must not rotate this view after an upgrade.
- Create a supported GNOME virtual screen. Switch only that screen between Portrait and Landscape. Check the resolution in GNOME Display settings, upright text, application-window reflow, all four pointer corners, drag, hover, scroll and keyboard focus. The physical screen and other virtual screens must retain their modes.
- Reconnect after each virtual-mode change and confirm the same desktop/session survives. Repeat rapid requests, unsupported sources, resize failure, disconnect during a request and switching back to the original orientation. Failure must be visible; no global display configuration may be changed.
- Check the desktop app with System theme while GNOME is dark, switch GNOME to light and back, and repeat after explicit Light/Dark overrides. Run both the native build and the AppImage. The theme must update without restarting the app or sharing.
- Test the top and bottom bars independently in Always, Hover and Hide after a delay modes. Use mouse hover, controller rays and hands. **Controls** and the **three-dot menu** must keep every action reachable. Touching a local control must not click the remote desktop.
- With two panels resumed, change bar mode, opacity and keep-awake from either panel and the launcher. Both panels must update.
- Change theme/text size, resize, minimize, switch focus, return Home, close and reopen. Repeat disconnect/reconnect during recreation. Check for frozen video, duplicate audio, overlapping decoder ownership or unreleased input.

## Diagnostics and recovery

- Turn metadata collection on explicitly. Compare hands, each controller and a physical mouse using source/tool/device metadata. If hands and controller rays are indistinguishable, do not assume hand-only filtering is possible.
- Check the 80-sample buffer and rate limit. Reset, disable and restart; samples must clear. No typed text, coordinates, pairing secrets, frames or audio may appear.
- Run twenty connect/disconnect cycles, sleep/wake, surface recreation, Wi-Fi loss and server restart. Returning to settings or receiving another launcher intent must not abandon the active session or revive a stale one.
- Close the Linux controller while running and terminate during pairing. No orphan stream may survive. Diagnostic export must exclude pairing details, typed text, coordinates, frames and audio.

## Connection and media acceptance

- Save the run SHA, publicly verifiable certificate digest, build checksums,
  desktop environment, headset OS/API, local refresh rate, codec and panel
  count. Do not record pairing codes, raw endpoints, screen contents or keys.
- First compare digits on both displays. Reject a mismatch. Accept a fresh
  pair, restart both apps, then select the saved identity from a different
  DHCP address. Remote control still needs separate local consent. Revoke
  during streaming, confirm input release and denial on reconnect. Delete
  or replace a test identity only on a disposable profile; require fresh
  consent. See [pairing](TRUST.md).
- Compare one and three panels using [the same measurement plan](LATENCY.md).
  Test LAN with and without congestion. On supported Quest firmware, verify
  USB NCM with Wi-Fi still enabled. Record the first authenticated frame and
  Surface callback, unplug, verify idle sockets and input release, then
  reselect USB after replug. No ADB tunnel or silent LAN fallback.
- For a separately configured [private VPN](ROUTING.md), compare direct
  and owner-routed paths. Confirm the selected interface, test exclusions,
  VPN loss and restart. API 32 must reject only that profile with a clear
  explanation. No Metuxa port should be exposed on a public interface.
- For [PC VR](PCVR.md) check installation detection, cancellation and launch
  of the correct external app. Record tracking, controls, refresh and headset
  game behavior independently from desktop-stream tests. A successful
  dashboard launch is **not** evidence that VR gameplay worked.

## Installation and updates

- Check the paired artifacts first using [the candidate verifier](CANDIDATE.md).
  Use the existing signing identity on an owner-controlled machine. Test a
  fresh 0.5.3/code 11 install on a clean test profile, then **separately**
  upgrade a 0.5.2/code 10 installation with saved preferences in place.
  Confirm no newly trusted key appears from old settings or saved profiles.
  Never use a debug key as an upgrade test or uninstall to hide a mismatch.
  Reconnect an existing remembered pairing after updating; a legacy headset key
  without the required TLS signing capability should be explained, not replaced
  automatically. Remove only the affected PC entry and compare a new code.
  Watch a single panel for at least 90 seconds while moving windows. Record
  pauses and decoded-frame gaps separately from the reported display refresh.
  Compare controlled host motion and Quest input as separate cases. Reproduce
  silence with authenticated control still live, verify the first silent stage,
  and distinguish accumulated delay from freezes. A Surface callback is not a
  measurement through the lens. See [LATENCY](LATENCY.md).

- For 0.4.2/code 7, manually install the official `io.github.romantrnt.metuxa` APK alongside `dev.metuxa.quest`. Confirm the existing release signer is unchanged, both apps remain installed and the old app's data stays intact. The new app must start with fresh settings, saved PCs and installer permission; pair explicitly there. Do not uninstall, copy encrypted tokens or clear the old app's data as part of this test.
- Verify the older app rejects the new package before installation through its updater. In the new app, test future same-package updates with the release signer, preserving settings. A different package or signer must remain rejected.
- Android package metadata and resolved launcher label must read **metuxa 🐧**, without a version. The launcher header, Settings and About must show 0.5.3 on this candidate. Check the three-dot menu on the launcher and monitor panels, Settings/About, Close/Back, narrow panels and large text. Record the Horizon library and outer title separately because the shell may cache them.

- Select manual update checks, then enable scheduled checks and optional automatic downloads. A downloaded release must never install by itself, and an installer prompt must not interrupt active streaming.
- Use the in-app updater for a same-package signed update: check, download cancellation/retry, permission denial, Android confirmation cancellation, installation, insufficient storage and process death. Settings must survive. Changed signers, modified assets and older releases must be rejected.
- Keep the previous AppImage and test from a private user-writable directory. Check automatic download, explicit installation, restart and manual rollback. Read-only files, symlinks and hard links must receive a useful error. See [Updates](UPDATES.md).
