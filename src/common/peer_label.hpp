#pragma once

#include <arpa/inet.h>
#include <charconv>
#include <cstdint>
#include <string>
#include <string_view>

// Numeric labels only, including a decimal interface index for IPv6 link local.
// This label is displayed, never used to grant trust.
namespace metashare::net {
inline bool valid_peer_label(std::string_view text) {
    if (text.empty() || text.size() > INET6_ADDRSTRLEN + 11 ||
        text.find('\0') != text.npos) return false;
    const auto sep=text.find('%');
    const std::string name(text.substr(0,sep));
    in_addr a4{};
    if (::inet_pton(AF_INET,name.c_str(),&a4)==1)
        return sep==text.npos && a4.s_addr!=INADDR_ANY;
    in6_addr a6{};
    if (::inet_pton(AF_INET6,name.c_str(),&a6)!=1 ||
        IN6_IS_ADDR_UNSPECIFIED(&a6) || IN6_IS_ADDR_V4MAPPED(&a6) ||
        IN6_IS_ADDR_MULTICAST(&a6)) return false;
    if (sep==text.npos) return !IN6_IS_ADDR_LINKLOCAL(&a6);
    if (!IN6_IS_ADDR_LINKLOCAL(&a6)) return false;
    text.remove_prefix(sep+1);
    if (text.empty() || text.size()>10 || text.front()=='0') return false;
    std::uint32_t value{};
    const auto result=std::from_chars(text.data(),text.data()+text.size(),value);
    return result.ec==std::errc{} && result.ptr==text.data()+text.size() && value!=0;
}
} // namespace metashare::net
