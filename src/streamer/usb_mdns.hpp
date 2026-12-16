#pragma once
#include <cstdint>
#include <thread>
#include <string>
#include <cstdio>
#ifdef METUXA_AVAHI_DBUS
#include <gio/gio.h>
#endif

namespace metashare::net {
// Use the existing system daemon only. The entry group is scoped to the
// selected NCM interface and IPv6. No name, fingerprint or bearer is in TXT.
class UsbMdns {
#ifdef METUXA_AVAHI_DBUS
    GCancellable* cancel_ = g_cancellable_new();
    std::thread worker_;
    GDBusConnection* bus_{};
    std::string path_;

    GVariant* call(const char* path, const char* iface, const char* method,
                   GVariant* params, const GVariantType* expected, GCancellable* cancel) {
        return g_dbus_connection_call_sync(bus_, "org.freedesktop.Avahi", path, iface, method,
                params, expected, G_DBUS_CALL_FLAGS_NO_AUTO_START, 900, cancel, nullptr);
    }
    bool action(const char* method, GVariant* args, GCancellable* cancel) {
        auto* reply = call(path_.c_str(), "org.freedesktop.Avahi.EntryGroup", method, args,
                           G_VARIANT_TYPE_UNIT, cancel);
        if (!reply) return false;
        g_variant_unref(reply);
        return true;
    }
    bool publish(unsigned index, std::uint16_t port) {
        bus_ = g_bus_get_sync(G_BUS_TYPE_SYSTEM, cancel_, nullptr);
        if (!bus_) return false;
        auto* group = call("/", "org.freedesktop.Avahi.Server", "EntryGroupNew", nullptr,
                           G_VARIANT_TYPE("(o)"), cancel_);
        if (!group) return false;
        const char* object = nullptr;
        g_variant_get(group, "(&o)", &object);
        path_ = object;
        g_variant_unref(group);
        constexpr gint32 ipv6 = 1; // AVAHI_PROTO_INET6
        constexpr guint32 no_cookie = 32; // AVAHI_PUBLISH_NO_COOKIE
        auto* args = g_variant_new("(iiussssq@aay)", static_cast<gint32>(index), ipv6, no_cookie,
                  "metuxa", "_metuxa._tcp", "local", "", static_cast<guint16>(port),
                  g_variant_new_array(G_VARIANT_TYPE("ay"), nullptr, 0));
        return action("AddService", args, cancel_) && action("Commit", nullptr, cancel_);
    }
#endif
  public:
    UsbMdns() = default;
    UsbMdns(const UsbMdns&) = delete;
    UsbMdns& operator=(const UsbMdns&) = delete;
    void start(unsigned index, std::uint16_t port) {
#ifdef METUXA_AVAHI_DBUS
        if (!index || !port || worker_.joinable()) return;
        worker_ = std::thread([this,index,port] {
            if (!publish(index,port) && !g_cancellable_is_cancelled(cancel_))
                std::fprintf(stderr, "[usb] Local discovery unavailable. Enter the PC's link-local address on Quest.\n");
        });
#else
        (void)index; (void)port;
        std::fprintf(stderr, "[usb] No mDNS support; enter the PC's link-local address on Quest.\n");
#endif
    }
    ~UsbMdns() {
#ifdef METUXA_AVAHI_DBUS
        g_cancellable_cancel(cancel_);
        if (worker_.joinable()) worker_.join();
        if (!path_.empty()) action("Free", nullptr, nullptr);
        if (bus_) g_object_unref(bus_);
        g_object_unref(cancel_);
#endif
    }
};
} // namespace metashare::net
