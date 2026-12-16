#pragma once

#include <arpa/inet.h>
#include <net/if.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>

#include <algorithm>
#include <charconv>
#include <cstdint>
#include <cstring>
#include <optional>
#include <string>
#include <string_view>

namespace metashare::net {

// An IP address is a route, not a device identity. A link-local address
// without a scope is not a route. Never fall back from a selected route to
// the default LAN listener or wildcard IPv6.
class Endpoint {
    sockaddr_storage storage_{};
    int tunnel_index_{};
    const sockaddr_in& v4() const { return *reinterpret_cast<const sockaddr_in*>(&storage_); }
    const sockaddr_in6& v6() const { return *reinterpret_cast<const sockaddr_in6*>(&storage_); }
    sockaddr_in& v4() { return *reinterpret_cast<sockaddr_in*>(&storage_); }
    sockaddr_in6& v6() { return *reinterpret_cast<sockaddr_in6*>(&storage_); }

  public:
    static Endpoint default_lan() {
        Endpoint e;
        e.v4().sin_family = AF_INET;
        e.v4().sin_addr.s_addr = INADDR_ANY;
        return e;
    }
    static std::optional<Endpoint> numeric(std::string_view text) {
        if (text.empty() || text.size() > INET6_ADDRSTRLEN + IF_NAMESIZE ||
            text.find('\0') != text.npos) return {};
        Endpoint e;
        const auto sep = text.find('%');
        const std::string addr(text.substr(0, sep));
        in_addr a4{};
        if (::inet_pton(AF_INET, addr.c_str(), &a4) == 1) {
            if (sep != text.npos) return {};
            const auto n = ntohl(a4.s_addr);
            if (!(n >> 24 == 127 || n >> 24 == 10 || n >> 20 == 0xac1 ||
                  n >> 16 == 0xc0a8 || n >> 16 == 0xa9fe || n >> 22 == 0x191)) return {};
            e.v4().sin_family = AF_INET;
            e.v4().sin_addr = a4;
            return e;
        }
        in6_addr a6{};
        if (::inet_pton(AF_INET6, addr.c_str(), &a6) != 1) return {};
        e.v6().sin6_family = AF_INET6;
        e.v6().sin6_addr = a6;
        if (IN6_IS_ADDR_LINKLOCAL(&a6)) {
            if (sep == text.npos) return {};
            const auto zone = text.substr(sep + 1);
            if (zone.empty() || zone.size() >= IF_NAMESIZE || zone.find('%') != zone.npos)
                return {};
            std::uint32_t index{};
            if (std::all_of(zone.begin(), zone.end(), [](char c){ return c >= '0' && c <= '9'; })) {
                const auto result = std::from_chars(zone.data(), zone.data()+zone.size(), index);
                if (result.ec != std::errc{} || result.ptr != zone.data()+zone.size()) return {};
            } else {
                index = ::if_nametoindex(std::string(zone).c_str());
            }
            if (!index) return {};
            e.v6().sin6_scope_id = index;
        } else if (sep != text.npos ||
                   !(IN6_IS_ADDR_LOOPBACK(&a6) || (a6.s6_addr[0] & 0xfe) == 0xfc)) {
            return {};
        }
        return e;
    }
    int family() const { return storage_.ss_family; }
    socklen_t length() const {
        return family()==AF_INET ? sizeof(sockaddr_in) : family()==AF_INET6 ? sizeof(sockaddr_in6) : 0;
    }
    const sockaddr* addr() const { return reinterpret_cast<const sockaddr*>(&storage_); }
    sockaddr* output() {
        storage_ = {};
        tunnel_index_ = 0;
        return reinterpret_cast<sockaddr*>(&storage_);
    }
    static constexpr socklen_t capacity() { return sizeof(sockaddr_storage); }
    std::uint32_t scope() const { return family() == AF_INET6 ? v6().sin6_scope_id : 0; }
    bool same_peer(const Endpoint& peer) const {
        if (family() != peer.family() || port() != peer.port()) return false;
        if (family() == AF_INET) return v4().sin_addr.s_addr == peer.v4().sin_addr.s_addr;
        return family() == AF_INET6 && scope() == peer.scope() &&
               IN6_ARE_ADDR_EQUAL(&v6().sin6_addr, &peer.v6().sin6_addr);
    }
    // The remote profile is for a preconfigured, private L3 tunnel only.
    // IP hints never replace TLS peer authentication.
    bool private_address() const {
        if (family() == AF_INET) {
            const auto n = ntohl(v4().sin_addr.s_addr);
            return n >> 24 == 10 || n >> 20 == 0xac1 || n >> 16 == 0xc0a8 ||
                   n >> 22 == 0x191;
        }
        return family() == AF_INET6 && !scope() &&
               (v6().sin6_addr.s6_addr[0] & 0xfe) == 0xfc;
    }
    std::optional<Endpoint> on_tunnel(unsigned index) const {
        if (!private_address() || !index || index > INT32_MAX || tunnel_index_) return {};
        Endpoint result = *this;
        result.tunnel_index_ = static_cast<int>(index);
        return result;
    }
    bool through_tunnel() const { return tunnel_index_ != 0; }
    bool accepts(const Endpoint& peer) const {
        if (tunnel_index_ && !peer.private_address()) return false;
        if (family() != peer.family() || !peer.port()) return false;
        if (family() == AF_INET) return peer.v4().sin_addr.s_addr != INADDR_ANY;
        if (family() != AF_INET6 || IN6_IS_ADDR_UNSPECIFIED(&peer.v6().sin6_addr) ||
            IN6_IS_ADDR_V4MAPPED(&peer.v6().sin6_addr) ||
            IN6_IS_ADDR_MULTICAST(&peer.v6().sin6_addr)) return false;
        if (scope() != peer.scope()) return false;
        return IN6_IS_ADDR_LINKLOCAL(&peer.v6().sin6_addr) == (scope() != 0);
    }
    std::uint16_t port() const {
        return ntohs(family()==AF_INET ? v4().sin_port : family()==AF_INET6 ? v6().sin6_port : 0);
    }
    void port(std::uint16_t port_number) {
        if (family()==AF_INET) v4().sin_port=htons(port_number);
        if (family()==AF_INET6) v6().sin6_port=htons(port_number);
    }
    std::string label() const {
        char result[INET6_ADDRSTRLEN]{};
        if (!length()) return {};
        const void* a = family()==AF_INET ? static_cast<const void*>(&v4().sin_addr)
                                          : static_cast<const void*>(&v6().sin6_addr);
        if (!::inet_ntop(family(),a,result,sizeof(result))) return {};
        std::string text = result;
        if (scope()) text += "%" + std::to_string(scope());
        return text;
    }

    int open_bound(int type, std::uint16_t local_port, std::string& error) const {
        if (!length()) { error = "No valid bind address"; return -1; }
        const int fd = ::socket(family(), type | SOCK_CLOEXEC, 0);
        if (fd<0) { error = std::strerror(errno); return -1; }
        auto local = *this;
        local.port(local_port);
        // Match the kernel interface, not merely a local IP. Linux can
        // otherwise receive traffic for one address through another NIC.
        if (tunnel_index_) {
#ifdef SO_BINDTOIFINDEX
            if (::setsockopt(fd,SOL_SOCKET,SO_BINDTOIFINDEX,&tunnel_index_,sizeof(tunnel_index_)) < 0) {
                error = "Cannot bind to the selected tunnel interface";
                ::close(fd);
                return -1;
            }
#else
            error = "This build lacks interface binding support";
            ::close(fd);
            return -1;
#endif
        }
        int yes=1;
        if ((family()==AF_INET6 &&
             ::setsockopt(fd,IPPROTO_IPV6,IPV6_V6ONLY,&yes,sizeof(yes))<0) ||
            (type==SOCK_STREAM &&
             ::setsockopt(fd,SOL_SOCKET,SO_REUSEADDR,&yes,sizeof(yes))<0) ||
            ::bind(fd,local.addr(),local.length())<0) {
            error=std::strerror(errno);
            ::close(fd);
            return -1;
        }
        return fd;
    }
    static std::uint16_t bound_port(int fd) {
        Endpoint local;
        socklen_t size = capacity();
        if (::getsockname(fd,local.output(),&size)!=0 || local.length()!=size) return 0;
        return local.port();
    }
};
} // namespace metashare::net
