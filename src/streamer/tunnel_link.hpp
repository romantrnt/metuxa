#pragma once
#include "endpoint.hpp"

#include <fstream>
#include <ifaddrs.h>
#include <memory>
#include <vector>

namespace metashare::net {
// Recognize a running, private, non-Ethernet point-to-point path, not a
// particular VPN vendor. Metuxa neither creates a tunnel nor edits routes.
// The two applications still mutually authenticate and encrypt all payloads.
struct TunnelLink {
    unsigned index{};
    std::string name;
    std::string address;

    static bool valid_name(std::string_view name) {
        return !name.empty() && name.size() < IF_NAMESIZE && name != "." && name != ".." &&
               name.find_first_not_of("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_.-") == name.npos;
    }
    bool operator==(const TunnelLink&) const = default;
    std::optional<Endpoint> local() const {
        const auto ep = Endpoint::numeric(address);
        return ep ? ep->on_tunnel(index) : std::nullopt;
    }
    static bool compatible(unsigned flags, unsigned type, unsigned mtu) {
        constexpr unsigned expected = IFF_UP | IFF_RUNNING | IFF_POINTOPOINT | IFF_NOARP;
        constexpr unsigned linux_arphrd_none = 65534;
        return (flags & expected) == expected && !(flags & (IFF_LOOPBACK | IFF_BROADCAST)) &&
               type == linux_arphrd_none && mtu >= 1280;
    }
    static std::optional<TunnelLink> select(const std::vector<TunnelLink>& links, std::string_view requested) {
        if (!valid_name(requested)) return {};
        std::optional<TunnelLink> v4, v6;
        bool multi_v4 = false, multi_v6 = false;
        for (const auto& link : links) {
            if (requested != "auto" && requested != link.name) continue;
            const auto ep = link.local();
            if (!ep || !valid_name(link.name)) continue;
            for (const auto* known : {&v4, &v6}) {
                if (*known && ((**known).index != link.index || (**known).name != link.name)) return {};
            }
            auto& choice = ep->family() == AF_INET ? v4 : v6;
            auto& ambiguous = ep->family() == AF_INET ? multi_v4 : multi_v6;
            if (choice && *choice != link) ambiguous = true;
            choice = link;
        }
        // Prefer a unique IPv4 address on a dual-stack tunnel. Never
        // silently select one of several interfaces or IPv4 candidates.
        if (v4) return multi_v4 ? std::nullopt : v4;
        return multi_v6 ? std::nullopt : v6;
    }
    static std::vector<TunnelLink> active() {
        ifaddrs* first = nullptr;
        if (::getifaddrs(&first) != 0) return {};
        std::unique_ptr<ifaddrs, decltype(&::freeifaddrs)> guard(first, ::freeifaddrs);
        std::vector<TunnelLink> result;
        for (auto* it = first; it; it = it->ifa_next) {
            if (!it->ifa_addr || !it->ifa_name || !valid_name(it->ifa_name)) continue;
            const auto family = it->ifa_addr->sa_family;
            if (family != AF_INET && family != AF_INET6) continue;
            const unsigned index = ::if_nametoindex(it->ifa_name);
            const auto base = std::string("/sys/class/net/") + it->ifa_name;
            unsigned type{}, mtu{};
            if (!index || !(std::ifstream(base + "/type") >> type) ||
                !(std::ifstream(base + "/mtu") >> mtu) || !compatible(it->ifa_flags, type, mtu)) continue;
            char text[INET6_ADDRSTRLEN]{};
            const auto* ip = family == AF_INET
                ? static_cast<const void*>(&reinterpret_cast<const sockaddr_in*>(it->ifa_addr)->sin_addr)
                : static_cast<const void*>(&reinterpret_cast<const sockaddr_in6*>(it->ifa_addr)->sin6_addr);
            if (::inet_ntop(family, ip, text, sizeof(text))) {
                TunnelLink current{index, it->ifa_name, text};
                if (current.local()) result.push_back(std::move(current));
            }
        }
        return result;
    }
};
} // namespace metashare::net
