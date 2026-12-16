# Metuxa point-to-point transport candidate

No option changes the existing IPv4 LAN default. The raw-RTP Linux host accepts one explicitly selected local address with `--bind-address`. The TLS listener and its ephemeral UDP socket use the same address family and local address; IPv6 is v6-only. The host disables LAN broadcast discovery in this mode. The option accepts loopback, RFC 1918 IPv4, shared-address IPv4, link-local IPv4, IPv6 ULA and IPv6 link-local with a non-zero local interface index or interface name. It does not create routes, interfaces, firewall rules or tunnels. Explicit invalid addresses, unavailable local addresses and missing IPv6 scope must fail, never fall back to wildcard binding.

**Per-run, not concurrent dual listening.** Select IPv4 or IPv6 on startup. New IPv6 support does not enable global IPv6 exposure. For link-local mode, address and interface must match for TCP and authenticated UDP feedback. An index seen on Linux is local to Linux. The headset must determine its own scope from its granted Android network; never transfer the host's zone number as the client's address.

PAIR1 still requires comparison and explicit confirmation on both devices. Numeric endpoint labels are not trust anchors. A successful TLS handshake is not enough: wait for an authenticated media frame and check that it used the same selected route. On disconnect release input, discard the session keys, reacquire the route and re-authenticate before streaming. Changing a local interface can invalidate a listener; restart the selected listener deliberately if the local address or scope has changed.

Run `sh tests/routing/run.sh` in an isolated Linux environment with IPv4 and IPv6 loopback. It uses no real desktop or Android device: Java performs PAIR1 with the C++ listener, compares the code via a private test pipe, reconnects with pinned TLS 1.3, requests MXQ1, and receives synthetic H.264-shaped payloads through encrypted UDP. It drops TLS without BYE, reconnects once, verifies new keys and then closes cleanly. This is not a decoder, native cable, Wi-Fi or Internet acceptance test.

[Meta's USB networking guidance](https://developers.meta.com/vr/documentation/android-apps/features-overview/#networking) requires user-approved NCM, scoped link-local IPv6, per-socket network binding and network-specific discovery. Neither an ADB connection, a charging icon nor loopback establishes that NCM works on a particular headset. A 2D desktop stream does not implement a SteamVR driver or OpenXR runtime.

## USB cable trial: desktop panels, not an XR runtime

1. Connect a data cable. On a supported headset open **USB cable**, read the
   system request and approve it in the foreground. This reserves the USB
   networking role until disconnect. No ADB or Internet capability is requested.
2. Start the desktop app with **Connection → USB cable** and **Remember
   headsets** enabled. The host must have one active Linux CDC-NCM link
   with a link-local IPv6 address. An absent or ambiguous interface refuses
   startup rather than listening on Wi-Fi. Use **Pair a headset** for a new PC.
3. Choose the local USB peer on Quest, then select the previously verified PC,
   or choose **Remember this PC** and compare the full code on both screens.
   Network-scoped mDNS requires API 34 on this candidate and an existing Avahi
   daemon on the host. Without it, enter the PC address shown by Metuxa
   (the fe80:: part only, no [brackets], port or %zone) and the separate port.
4. Disconnect all screens to release USB. After unplugging, reattach and
   reselect USB on the headset, then restart sharing. The identity survives,
   not the network handle, interface index, session cipher or media queue.

A USB session never promotes a LAN hint into a cable address, switches the
default network, advertises over LAN or silently re-pairs. The Linux selector
rejects arbitrary device names, malformed zones and competing links. The
launcher uses `--usb-interface auto`; the CLI also accepts an exact interface
name with the private pairing control channel. The endpoint scope is derived
separately by each OS. The discovery record has no credentials. It is only a
dial hint, not authorization. Link rate is the OS-reported nominal link,
not a throughput or delay measurement.

### Acceptance checklist

Run `sh tests/routing/usb.sh` with JDK 17 and a C++20 compiler. The optional
GIO test uses a fresh private D-Bus and a fake Avahi service. It does not
touch a real daemon, USB device or any network. Desktop and Android compile
success do not establish that a given cable or Horizon version supports NCM.

On hardware require a consent rejection with no leaked request, successful
approval, scoped TLS and media sockets on the same network, the first
authenticated frame through the decoder, one and multiple panels, active
input and audio, unplug during a frame, all keys released, no traffic over
Wi-Fi, reconnect without a fresh code, and explicit revocation. Repeat on a
USB 2 and USB 3 cable where available. Verify capture age and optical delay
as described in LATENCY.md. Do not label these results SteamVR or 6DoF.
