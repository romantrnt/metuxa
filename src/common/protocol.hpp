// MetaShare discovery protocol — shared between streamer and client.
//
// Two channels:
//   * Discovery  : UDP, default port 7877. Client broadcasts a probe, streamer
//                  replies with an offer describing where to connect.
//                  (Transport-agnostic — unchanged across the raw-RTP switch.)
//   * Signaling  : TCP, default port 7878. Exchanges stream params + UDP ports
//                  (HELLO/READY/START/BYE, see src/common/signaling.hpp), then
//                  raw H.265/Opus RTP flows over UDP.
//
// All multi-byte integers are little-endian on the wire. We target x86_64 hosts
// and aarch64 (Quest) clients, both little-endian, so no byte swapping is done.

#pragma once

#include <cstdint>

namespace metashare::proto {

inline constexpr std::uint16_t kDiscoveryPort = 7877;

// v5 (metuxa): pinned TLS control, pairing and authenticated encrypted media.
// No compatibility downgrade to the insecure MetaShare v4 protocol.
// Bumped whenever the discovery structs below change incompatibly.
//
// v4 (raw-rtp): media transport switched from WebRTC/libdatachannel to raw
//               H.265/Opus RTP over UDP. Discovery structs are binary-identical
//               to v3 (the client_caps field is retained for size compat but
//               ignored — codec negotiation now happens over TCP signaling).
//               The TCP signaling protocol changed (HELLO/READY/START/BYE
//               replace OFFER/ANSWER/ICE/OK), and there is no SDP/ICE.
inline constexpr std::uint32_t kProtocolVersion = 5;

// ---- Discovery (UDP) -------------------------------------------------------

inline constexpr char kDiscoveryMagic[8] = {'M', 'E', 'T', 'U',
                                            'X', 'A', 'D', '1'};

// Sent by the client as a broadcast to kDiscoveryPort.
struct DiscoveryProbe {
    char magic[8];              // kDiscoveryMagic
    std::uint32_t version;      // kProtocolVersion
    std::uint32_t client_caps;  // 0 for legacy; tagged scan cookie requests auth hints
} __attribute__((packed));

// Streamer's unicast reply back to the probing client.
struct DiscoveryOffer {
    char magic[8];          // kDiscoveryMagic
    std::uint32_t version;  // kProtocolVersion
    std::uint16_t
        signaling_port;  // TCP base port (monitor i is at signaling_port + i)
    std::uint16_t monitor_count;  // number of available monitors (0 → 1)
    char host_name[64];           // human-readable, NUL-terminated
} __attribute__((packed));

// Optional LAN discovery extension, sent only to a probe with a tagged scan
// cookie. It neither authenticates the PC nor authorizes a connection. Legacy
// clients get the same 80-byte offer and legacy hosts ignore client_caps.
inline constexpr std::uint32_t kAuthOfferCookieMask = 0xffff0000;
inline constexpr std::uint32_t kAuthOfferCookieTag = 0x4d580000;
constexpr bool requests_auth_offer(std::uint32_t cookie) {
    return (cookie & kAuthOfferCookieMask) == kAuthOfferCookieTag &&
           (cookie & ~kAuthOfferCookieMask) != 0;
}
enum class DiscoveryAuthMode : std::uint32_t { kUnknown=0, kTemporary=1, kRemembered=2 };
inline constexpr std::uint32_t kDiscoveryPairingKnown = 4;
inline constexpr std::uint32_t kDiscoveryPairingOpen = 8;
struct DiscoveryAuthOffer {
    DiscoveryOffer legacy;
    std::uint32_t scan_cookie;
    std::uint32_t auth_hint_flags;
} __attribute__((packed));
static_assert(sizeof(DiscoveryProbe) == 16 && sizeof(DiscoveryOffer) == 80 &&
              sizeof(DiscoveryAuthOffer) == 88);

// Video codec enum — selects the RTP packetizer / MediaCodec decoder.
// Negotiation moved to the TCP handshake in v4; this enum is shared by the
// encoder, the RTP server and the HELLO JSON "codec" field.
enum class Codec : std::uint32_t {
    kH264 = 0,
    kH265 = 1,
};

}  // namespace metashare::proto
