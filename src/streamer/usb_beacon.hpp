#pragma once
#include "usb_link.hpp"

#include <array>
#include <cstdint>
#include <unistd.h>

namespace metashare::net {

// Discovery on the selected NCM link only. A one-way offer needs neither
// a privileged daemon nor a PC-side UDP listener. The source address is the
// dial hint. It never carries a name, identity, pin or bearer.
class UsbBeacon {
    int fd_ = -1;
    unsigned scope_ = 0;
  public:
    UsbBeacon() = default;
    UsbBeacon(const UsbBeacon&) = delete;
    UsbBeacon& operator=(const UsbBeacon&) = delete;
    ~UsbBeacon() { if (fd_ >= 0) ::close(fd_); }
    static constexpr std::uint16_t discovery_port = 7877;
    static constexpr std::array<std::uint8_t, 12> offer(std::uint16_t port) {
        return {'M','E','T','U','X','A','U','1',
                static_cast<std::uint8_t>(port >> 8), static_cast<std::uint8_t>(port), 0, 0};
    }
    static sockaddr_in6 destination(unsigned scope) {
        sockaddr_in6 group{};
        group.sin6_family = AF_INET6;
        group.sin6_port = htons(discovery_port);
        group.sin6_scope_id = scope;
        ::inet_pton(AF_INET6, "ff12::ed74:7578", &group.sin6_addr);
        return group;
    }
    // Call only after the USB listener is bound, and only while the selected
    // interface still matches the original CDC-NCM link.
    bool publish(const UsbLink& link, std::uint16_t port) {
        if (!port || port > 65533) return false;
        if (fd_ < 0 && !open(link)) return false;
        if (scope_ != link.index) return false;
        const auto group = destination(scope_);
        const auto payload = offer(port);
        return ::sendto(fd_, payload.data(), payload.size(), MSG_NOSIGNAL,
                        static_cast<const sockaddr*>(static_cast<const void*>(&group)), sizeof(group)) ==
               static_cast<ssize_t>(payload.size());
    }

  private:
    bool open(const UsbLink& link) {
        const auto local = link.local();
        if (!local || local->scope() != link.index) return false;
        int fd = ::socket(AF_INET6, SOCK_DGRAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
        if (fd < 0) return false;
        const int one = 1, zero = 0;
        if (::setsockopt(fd, IPPROTO_IPV6, IPV6_V6ONLY, &one, sizeof(one)) ||
            ::setsockopt(fd, IPPROTO_IPV6, IPV6_MULTICAST_IF, &link.index, sizeof(link.index)) ||
            ::setsockopt(fd, IPPROTO_IPV6, IPV6_MULTICAST_HOPS, &one, sizeof(one)) ||
            ::setsockopt(fd, IPPROTO_IPV6, IPV6_MULTICAST_LOOP, &zero, sizeof(zero)) ||
            ::bind(fd, local->addr(), local->length())) {
            ::close(fd); return false;
        }
        fd_ = fd;
        scope_ = link.index;
        return true;
    }
};
} // namespace metashare::net
