// Deterministic discovery transport stub; no socket is actually opened.
#include "discovery.hpp"
#include "protocol.hpp"
#include <cassert>
#include <atomic>
#include <cerrno>
#include <condition_variable>
#include <cstring>
#include <deque>
#include <iostream>
#include <mutex>
#include <netinet/in.h>
#include <sys/socket.h>
#include <thread>
#include <unistd.h>
#include <vector>

namespace {
namespace proto = metashare::proto;
struct Probe { int size; std::uint32_t cookie = 0; std::uint32_t version = proto::kProtocolVersion; bool valid_magic = true; };
std::mutex mu;
std::condition_variable cv;
std::deque<Probe> packets;
std::vector<std::vector<unsigned char>> replies;
std::atomic<bool> receiving{false};
bool stopped=false;
constexpr int fakefd=900123;
constexpr int probe_size=sizeof(proto::DiscoveryProbe);
constexpr std::uint32_t cookie=proto::kAuthOfferCookieTag | 0x5501;
}
extern "C" {
int __wrap_socket(int,int,int) { return fakefd; }
int __wrap_bind(int fd,const sockaddr*,socklen_t) { assert(fd==fakefd); return 0; }
int __wrap_setsockopt(int fd,int,int,const void*,socklen_t) { assert(fd==fakefd); return 0; }
ssize_t __wrap_recvfrom(int fd,void* data,size_t size,int flags,sockaddr* addr,socklen_t*) {
    assert(fd==fakefd && size==sizeof(proto::DiscoveryProbe) && (flags&MSG_TRUNC));
    receiving=true;
    std::unique_lock lock(mu); cv.wait(lock,[]{return stopped || !packets.empty();});
    if(stopped) { receiving=false; errno=EBADF; return -1; }
    const auto next=packets.front(); packets.pop_front();
    proto::DiscoveryProbe probe{};
    if (next.valid_magic) std::memcpy(probe.magic,proto::kDiscoveryMagic,sizeof(probe.magic));
    probe.version=next.version;
    probe.client_caps=next.cookie;
    std::memcpy(data,&probe,sizeof(probe));
    auto* from=reinterpret_cast<sockaddr_in*>(addr); from->sin_family=AF_INET; from->sin_port=htons(54321);
    receiving=false; cv.notify_all(); return next.size;
}
ssize_t __wrap_sendto(int fd,const void* bytes,size_t size,int flags,const sockaddr*,socklen_t) {
    assert(fd==fakefd && (flags&MSG_DONTWAIT));
    assert(size==sizeof(proto::DiscoveryOffer) || size==sizeof(proto::DiscoveryAuthOffer));
    const auto* start=static_cast<const unsigned char*>(bytes);
    std::lock_guard lock(mu);
    replies.emplace_back(start,start+size);
    cv.notify_all();
    return static_cast<ssize_t>(size);
}
int __wrap_shutdown(int fd,int) { assert(fd==fakefd); std::lock_guard lock(mu); stopped=true;cv.notify_all();return 0; }
int __real_close(int);
int __wrap_close(int fd) { if(fd!=fakefd)return __real_close(fd); assert(stopped && !receiving.load());return 0; }
}
int main() {
    {
        std::lock_guard lock(mu);
        packets = {{probe_size+1,cookie},{probe_size-1,cookie},{probe_size,cookie,4},
                   {probe_size,cookie,5,false},{probe_size},{probe_size,0x42},
                   {probe_size,proto::kAuthOfferCookieTag},{probe_size,cookie},
                   {probe_size,cookie+1},{probe_size,cookie+2}};
        for(int i=0;i<25;++i)packets.push_back({probe_size});
    }
    assert(proto::requests_auth_offer(cookie));
    assert(!proto::requests_auth_offer(0));
    assert(!proto::requests_auth_offer(proto::kAuthOfferCookieTag));
    unsigned hints=0;
    metashare::DiscoveryResponder responder; std::string error;
    assert(responder.start(7878,3,error,proto::DiscoveryAuthMode::kRemembered,[&]() -> std::optional<bool> {
        switch (hints++) {
        case 0: return true;
        case 1: return false;
        default: return std::nullopt;
        }
    }));
    assert(!responder.start(7878,3,error));
    {
        std::unique_lock lock(mu);
        assert(cv.wait_for(lock,std::chrono::milliseconds(700),[]{return packets.empty() && replies.size()==20;}));
    }
    responder.stop(); responder.stop();
    assert(replies.size()==20 && hints==3);
    const auto verify_legacy=[](const auto& buf) {
        assert(buf.size()>=sizeof(proto::DiscoveryOffer));
        proto::DiscoveryOffer sent{};
        std::memcpy(&sent,buf.data(),sizeof(sent));
        assert(std::memcmp(sent.magic,proto::kDiscoveryMagic,sizeof(sent.magic))==0);
        assert(sent.version==5 && sent.signaling_port==7878 && sent.monitor_count==3);
        assert(sent.host_name[sizeof(sent.host_name)-1]=='\0');
    };
    for (unsigned i=0; i<replies.size(); ++i) {
        verify_legacy(replies[i]);
        if (i<3 || i>5) {
            assert(replies[i].size()==80);
            assert(replies[i]==replies[0]); // Legacy and unrelated client_caps stay byte-identical.
        } else {
            assert(replies[i].size()==88);
            proto::DiscoveryAuthOffer e{};
            std::memcpy(&e,replies[i].data(),sizeof(e));
            assert(e.scan_cookie==cookie+i-3);
            const std::uint32_t flags = 2u | (i<5 ? 4u : 0u) | (i==3 ? 8u : 0u);
            assert(e.auth_hint_flags==flags);
            assert(std::memcmp(&e.legacy,replies[0].data(),80)==0);
        }
    }
    std::cout<<"PASS: legacy 80 bytes, exact extended 88 bytes, cookie echo, tri-state gate snapshot, rate and bounds; no socket.\n";
}
