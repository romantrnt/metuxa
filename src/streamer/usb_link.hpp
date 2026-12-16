#pragma once
#include "endpoint.hpp"

#include <algorithm>
#include <filesystem>
#include <ifaddrs.h>
#include <memory>
#include <vector>

namespace metashare::net {
// A cable is not a Wi-Fi fallback. Select only UP CDC-NCM interfaces whose
// own kernel driver and IPv6 addresses agree. Never infer USB from a name.
struct UsbLink {
    unsigned index{};
    std::string name;
    std::string address; // numeric link-local only, no Linux scope sent to Quest

    std::optional<Endpoint> local() const {
        if (!index || address.find('%') != std::string::npos) return {};
        auto ep = Endpoint::numeric(address + "%" + std::to_string(index));
        if (!ep || ep->family() != AF_INET6 || ep->scope() != index) return {};
        return ep;
    }
    static bool valid_name(std::string_view name) {
        return !name.empty() && name.size() < IF_NAMESIZE && name != "." && name != ".." &&
               name.find_first_not_of("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_.-") == name.npos;
    }
    bool operator==(const UsbLink&) const = default;
    static std::optional<UsbLink> select(const std::vector<UsbLink>& candidates, std::string_view requested) {
        if (!valid_name(requested)) return {};
        std::optional<UsbLink> chosen;
        for (const auto& candidate : candidates) {
            if (requested != "auto" && requested != candidate.name) continue;
            if (!valid_name(candidate.name) || !candidate.local()) continue;
            if (chosen && *chosen != candidate) return {};
            chosen = candidate;
        }
        return chosen;
    }
    static std::vector<UsbLink> active() {
        ifaddrs* first = nullptr;
        if (::getifaddrs(&first) != 0) return {};
        std::unique_ptr<ifaddrs, decltype(&::freeifaddrs)> guard(first, ::freeifaddrs);
        std::vector<UsbLink> links;
        for (auto* it = first; it; it = it->ifa_next) {
            if (!it->ifa_addr || !it->ifa_name || it->ifa_addr->sa_family != AF_INET6 ||
                !(it->ifa_flags & IFF_UP) || !(it->ifa_flags & IFF_RUNNING) ||
                (it->ifa_flags & IFF_LOOPBACK) || !valid_name(it->ifa_name)) continue;
            const auto& ip = *reinterpret_cast<const sockaddr_in6*>(it->ifa_addr);
            if (!IN6_IS_ADDR_LINKLOCAL(&ip.sin6_addr)) continue;
            auto index = ::if_nametoindex(it->ifa_name);
            if (!index || (ip.sin6_scope_id && ip.sin6_scope_id != index)) continue;
            std::error_code ec;
            const auto driver = std::filesystem::read_symlink(
                std::filesystem::path("/sys/class/net") / it->ifa_name / "device/driver", ec);
            if (ec || driver.filename() != "cdc_ncm") continue;
            char text[INET6_ADDRSTRLEN]{};
            if (::inet_ntop(AF_INET6, &ip.sin6_addr, text, sizeof(text)))
                links.push_back({index, it->ifa_name, text});
        }
        return links;
    }
};
} // namespace metashare::net
