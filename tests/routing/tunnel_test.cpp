#include "tunnel_link.hpp"
#include "rtp_packetizer.hpp"
#include "secure_transport.hpp"

#include <cassert>
#include <iostream>

using namespace metashare;
using net::TunnelLink;
using net::Endpoint;

static unsigned cases;
static void packet_budget(bool hevc, std::size_t size, rtp::Path path) {
    const auto budget = path == rtp::Path::tunnel ? rtp::kTunnelPacketSize : rtp::kMaxPacketSize;
    const auto header = hevc ? 2u : 1u;
    constexpr unsigned ssrc = 0x01020304;
    rtp::H265RtpPacketizer h265(ssrc, path);
    rtp::H264RtpPacketizer h264(ssrc, path);
    std::vector<rtp::Packet> wire;
    std::vector<std::uint8_t> raw{0,0,0,1};
    if (hevc) raw.insert(raw.end(), {0x28,0x01});
    else raw.push_back(0x65);
    for (std::size_t i=header; i<size; ++i) raw.push_back((i % 251) + 1);
    if (hevc) h265.packetize(raw.data(),raw.size(),1000000,wire);
    else h264.packetize(raw.data(),raw.size(),1000000,wire);
    const bool fragmented = size + rtp::kRtpHeaderSize > budget;
    assert(!wire.empty() && (wire.size() > 1) == fragmented);
    std::vector<std::uint8_t> out;
    for (std::size_t i=0; i<wire.size(); ++i) {
        const auto& p=wire[i];
        assert(p.size() <= budget && p.size() > 12);
        assert(p[0]==0x80 && (p[1]&0x7f)==rtp::kVideoPayloadType);
        assert(bool(p[1]&0x80)==(i+1==wire.size()) && rtp::seq_of(p)==i);
        assert(p[8]==1 && p[9]==2 && p[10]==3 && p[11]==4);
        if (path == rtp::Path::tunnel)
            assert(p.size() + security::MediaCipher::kOverhead + 8 + 40 <= 1280);
        if (!fragmented) {
            out.insert(out.end(),p.begin()+12,p.end());
            continue;
        }
        const auto fu=p.at(12 + header);
        assert(bool(fu&0x80)==(i==0) && bool(fu&0x40)==(i+1==wire.size()));
        if (i==0) {
            if (hevc) {
                assert(((p[12]>>1)&0x3f)==49);
                out.push_back((p[12]&0x81)|((fu&0x3f)<<1));
                out.push_back(p[13]);
            } else {
                assert((p[12]&0x1f)==28);
                out.push_back((p[12]&0xe0)|(fu&0x1f));
            }
        }
        out.insert(out.end(),p.begin()+13+header,p.end());
    }
    assert(std::equal(out.begin(),out.end(),raw.begin()+4,raw.end()));
    ++cases;
}

int main() {
    static_assert(rtp::kMaxPacketSize == 1400);
    static_assert(rtp::kTunnelPacketSize + security::MediaCipher::kOverhead + 48 <= 1280);
    constexpr auto flags=IFF_UP|IFF_RUNNING|IFF_POINTOPOINT|IFF_NOARP;
    assert(TunnelLink::compatible(flags,65534,1280));
    assert(!TunnelLink::compatible(flags,65534,1279) && !TunnelLink::compatible(flags,1,1420));
    for (auto mask : {IFF_UP,IFF_RUNNING,IFF_POINTOPOINT,IFF_NOARP})
        assert(!TunnelLink::compatible(flags&~mask,65534,1420));
    assert(!TunnelLink::compatible(flags|IFF_LOOPBACK,65534,1420));
    for (auto ip : {"127.0.0.1","::1","169.254.5.1","fe80::1%1","::","212.22.2.1","192.0.2.2",
                    "172.32.1.1","172.15.1.1","100.128.1.1","100.63.1.1","router.local","fd01::1%1"})
        assert(!(TunnelLink{12,"vpn",ip}.local()));
    for (auto ip : {"10.0.0.1","172.16.0.1","172.31.1.1","192.168.0.1","100.64.1.1","100.127.1.1","fd12::1","fc00::42"}) {
        auto link=TunnelLink{12,"vpn",ip}.local();
        assert(link && link->through_tunnel() && !link->on_tunnel(12));
        auto peer=*Endpoint::numeric(ip);
        assert(!link->accepts(peer));
        peer.port(9090);
        assert(link->accepts(peer));
        auto local=*Endpoint::numeric(peer.family()==AF_INET ? "127.0.0.1" : "::1");
        local.port(9090); assert(!link->accepts(local));
    }
    const TunnelLink a{2,"vpn","10.1.0.1"}, b{2,"vpn","fd32::1"}, c{3,"wg","10.1.0.1"}, d{2,"vpn","10.1.0.2"};
    assert(TunnelLink::select({a,b},"auto")==a && TunnelLink::select({b,a},"auto")==a);
    assert(TunnelLink::select({b},"vpn")==b && TunnelLink::select({a,a},"auto")==a);
    assert(!TunnelLink::select({a,c},"auto") && !TunnelLink::select({a,d,b},"vpn"));
    assert(TunnelLink::select({a,c},"wg")==c && !TunnelLink::select({a},"../vpn"));
    for (auto path : {rtp::Path::tunnel,rtp::Path::local})
        for (bool hevc : {true,false})
            for (std::size_t size : {3,1100,1139,1140,1141,1387,1388,1389,2274,2275,65535})
                packet_budget(hevc,size,path);
    std::cout<<"Tunnel selection, family/scope policy and "<<cases<<" lossless RTP packetization cases OK\n";
}
