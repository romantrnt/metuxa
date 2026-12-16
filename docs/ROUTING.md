# Metuxa network and USB connections

No option changes the existing IPv4 LAN default. The raw-RTP Linux host accepts one explicitly selected local address with `--bind-address`. The TLS listener and its ephemeral UDP socket use the same address family and local address; IPv6 is v6-only. The host disables LAN broadcast discovery in this mode. The option accepts loopback, RFC 1918 IPv4, shared-address IPv4, link-local IPv4, IPv6 ULA and IPv6 link-local with a non-zero local interface index or interface name. It does not create routes, interfaces, firewall rules or tunnels. Explicit invalid addresses, unavailable local addresses and missing IPv6 scope must fail, never fall back to wildcard binding.

**Per-run, not concurrent dual listening.** Select IPv4 or IPv6 on startup. New IPv6 support does not enable global IPv6 exposure. For link-local mode, address and interface must match for TCP and authenticated UDP feedback. An index seen on Linux is local to Linux. The headset must determine its own scope from its granted Android network; never transfer the host's zone number as the client's address.

PAIR1 still requires comparison and explicit confirmation on both devices. Numeric endpoint labels are not trust anchors. A successful TLS handshake is not enough: wait for an authenticated media frame and check that it used the same selected route. On disconnect release input, discard the session keys, reacquire the route and re-authenticate before streaming. Changing a local interface can invalidate a listener; restart the selected listener deliberately if the local address or scope has changed.

Run `sh tests/routing/run.sh` in an isolated Linux environment with IPv4 and IPv6 loopback. It uses no real desktop or Android device: Java performs PAIR1 with the C++ listener, compares the code via a private test pipe, reconnects with pinned TLS 1.3, requests MXQ1, and receives synthetic H.264-shaped payloads through encrypted UDP. It drops TLS without BYE, reconnects once, verifies new keys and then closes cleanly. This is not a decoder, native cable, Wi-Fi or Internet acceptance test.

[Meta's USB networking guidance](https://developers.meta.com/vr/documentation/android-apps/features-overview/#networking) requires user-approved NCM, scoped link-local IPv6, per-socket network binding and network-specific discovery. Neither an ADB connection, a charging icon nor loopback establishes that NCM works on a particular headset. A 2D desktop stream does not implement a SteamVR driver or OpenXR runtime.

## Local network in the development build

Start **Local network** in **Connect** on Linux. Select **Start sharing**
and approve the screen picker first. Once the server shows **Listening**,
select **Pair a headset** for a new headset. A saved PC can reconnect without
opening a pairing window. Select **Local network** on Quest; each result has
a button:

- **Pair once** uses [session-only LAN pairing](PAIRING.md).
- **Connect or remember** uses [the remembered path](TRUST.md).
- **Choose pairing mode** asks whether **Remember headsets** is on.
  This is expected with a 0.5.0 or older discovery response or when you use
  **Enter a local address → Use this address** instead of discovery.

In the default LAN mode the PC advertises only after its listeners are
ready. A negotiated 88-byte response carries pairing mode and window state;
an 80-byte response has no such hints. All results are unverified. A result
does not start a connection, supply a key or change an existing pairing.
There is no automatic fallback from one mode to another after failure.

## USB cable trial: desktop panels, not an XR runtime

1. Connect a data cable. On a supported headset open **USB cable**, read the
   system request and approve it in the foreground. Keep the search open.
   This reserves the USB networking role until disconnect. No ADB or
   Internet capability is requested.
2. In **Connect** on Linux choose **USB cable**, turn on **Remember headsets**
   and choose **Start sharing**. The host must have one active CDC-NCM link
   with a link-local IPv6 address. An absent or ambiguous interface refuses
   startup rather than listening on Wi-Fi. Once the system screen picker
   closes and the PC shows **Listening**, choose **Pair a headset** for a
   new headset.
3. On Quest choose **Connect to USB PC** (or pick an endpoint if several
   are listed). If asked, select the verified PC ID
   or **Pair a new PC**. For new pairings compare **all ten digits** and
   confirm on both screens. **Search again** restarts a timed-out search.
   If discovery is disabled or unavailable, expand **Computer address** on
   Linux. In **USB address (optional)** on Quest enter the link-local IPv6
   address, without brackets, port or %zone. Use the separate port field.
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

With **Local discovery** on, this development build sends a small USB-only
offer on the selected interface at link scope (IPv6 multicast group
`ff12::ed74:7578`, UDP port 7877, one hop). It contains the protocol tag
and port, not a device name, key or persistent identifier. A direct offer
expires after three seconds unless refreshed. Android API 34+ may also
resolve the PC through network-scoped mDNS when Avahi is available. The
0.5.0 release uses only that mDNS path or manual entry, not the new offer.
Neither discovery method proves route support or identity on actual hardware.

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

## Internet over a private VPN

The app still installs on API 32. This **optional profile** needs Android
13 (API 33) or newer: [RouteInfo.getType](https://developer.android.com/reference/android/net/RouteInfo#getType())
is required to distinguish unicast routes from explicit route exclusions.
If route policy is unavailable, Metuxa refuses the VPN profile; there is
no silent fallback to a Wi-Fi socket.

This profile streams the same desktop panels through an **existing**
point-to-point VPN. The owner can route directly between two devices, or
through their own private VPN hub on a VPS when direct routing is unavailable.
Metuxa does **not** provision a VPS, create a tunnel, request credentials,
automatically cross NAT, configure DNS or change firewall rules. It has no
public rendezvous service. Do not forward Metuxa ports to the Internet.

1. Verify the same private VPN reaches both endpoints, including Metuxa on
   the headset. For example, an owner-managed [WireGuard tunnel](https://www.wireguard.com/quickstart/)
   can carry direct traffic, or forward only the two private peer addresses
   through a [cryptokey-routed](https://www.wireguard.com/#cryptokey-routing)
   hub. The hub must preserve peer addresses and permit bidirectional TCP
   and UDP inside the tunnel. Do not use a web proxy or a TCP-only tunnel.
2. On Linux select **Private VPN** and enable **Remember headsets**.
   The launcher requires one active L3 point-to-point, no-ARP interface with
   private IPv4 or IPv6 ULA and an MTU of at least 1280. A dual-stack tunnel
   prefers its single IPv4 address. If several VPNs are active, the launcher
   refuses to guess. A controller using private status and approval pipes
   may specify an exact interface with `--tunnel-interface`.
3. On Linux choose **Start sharing**, select a screen and wait for **Listening**.
   Only for a new headset, open **Pair a headset** on Linux first. In
   **Private VPN** on Quest enter the PC's displayed private IP and base
   port separately. Select **Connect via VPN**. Compare all ten digits on
   both displays over a trusted channel before approving a new pairing.
   Pairing over LAN or USB before leaving is preferable. A paired headset
   may then use the same identity on the private route.
4. Previously authenticated VPN address hints are separate from LAN hints.
   Select **Private VPN → Remembered VPN PCs** to reuse one. If the VPN
   address changed, enter its new private address, then select the existing
   PC ID. Never confirm mismatched codes to recover a lost credential.
   Revoke stale entries before re-pairing.

**What is enforced.** Linux narrows the listener and media sockets to the
selected local address and kernel interface index. Failure to do either
stops startup. Broadcast discovery stays off. Quest requires a current
[VPN Network](https://developer.android.com/reference/android/net/ConnectivityManager#registerDefaultNetworkCallback(android.net.ConnectivityManager.NetworkCallback))
routing the private address and uses
[per-socket binding](https://developer.android.com/reference/android/net/Network#bindSocket(java.net.Socket))
for TLS and UDP. No default process route is changed. A lost or replaced
network ends sharing; reconnect deliberately. Only private RFC 1918,
shared-address IPv4 and IPv6 ULA hints are accepted. A private IP alone is
not a VPN. Linux cannot verify which peer or VPS an operator configured:
prefer a dedicated least-privilege tunnel and a trusted operator.

The VPS sees traffic timing and sizes, can delay or drop traffic and may
see inner IP headers if it terminates the VPN. It does not receive Metuxa's
private keys. TLS 1.3, the host and headset key checks, fresh directional
MXG1 media keys and revocation remain end to end. A VPS adds distance;
choose the direct path when available. The tunnel profile caps video RTP
at 1152 bytes (1232 bytes with MXG1, UDP and inner IPv6). Opus uses CBR on
that path to avoid VBR peaks, not truncation. Configure the VPN MTU for its
own outer overhead. Local and USB packet sizes and VBR are unchanged.

**Checks.** Run `sh tests/routing/tunnel.sh` for interface filtering, address
policy and byte-exact H.264/H.265 fragmentation. `sh tests/trust/run.sh`
uses three loopback addresses to forward opaque TCP and UDP, verifies
a previously enrolled peer, a synthetic authenticated RTP frame, reverse
encrypted picture-loss feedback, rejection of tamper/replay and revocation.
That is not an actual VPN, headset or VPS test. On hardware verify a private
route with one and three panels, input and audio, address change, VPN loss
without fallback, revocation during streaming, reconnect and a direct-vs-hub
comparison using [the same optical protocol](LATENCY.md).
