// In-process substitute for the Avahi daemon on a fresh, private D-Bus.
// No real interfaces, DNS lookups, service publications or desktop session.
#include "usb_mdns.hpp"
#include <atomic>
#include <cassert>
#include <cstdlib>
#include <cstring>
#include <iostream>

static std::atomic_int stage{0};
static const char* schema = R"(<node>
 <interface name="org.freedesktop.Avahi.Server">
  <method name="EntryGroupNew"><arg type="o" direction="out"/></method>
 </interface>
 <interface name="org.freedesktop.Avahi.EntryGroup">
  <method name="AddService">
   <arg type="i" direction="in"/><arg type="i" direction="in"/><arg type="u" direction="in"/>
   <arg type="s" direction="in"/><arg type="s" direction="in"/><arg type="s" direction="in"/>
   <arg type="s" direction="in"/><arg type="q" direction="in"/><arg type="aay" direction="in"/>
  </method>
  <method name="Commit"/><method name="Free"/>
 </interface>
</node>)";
static void handle(GDBusConnection*, const gchar*, const gchar*, const gchar*, const gchar* method,
                   GVariant* params, GDBusMethodInvocation* caller, gpointer) {
    if (!std::strcmp(method, "EntryGroupNew")) {
        assert(++stage == 1);
        g_dbus_method_invocation_return_value(caller, g_variant_new("(o)", "/group"));
        return;
    }
    if (!std::strcmp(method, "AddService")) {
        assert(++stage == 2);
        gint32 interface = 0, protocol = 0;
        guint flags = 0;
        guint16 port = 0;
        const char *name = nullptr, *type = nullptr, *domain = nullptr, *host = nullptr;
        GVariant* txt = nullptr;
        g_variant_get(params, "(iiu&s&s&s&sq@aay)", &interface, &protocol, &flags, &name, &type, &domain, &host, &port, &txt);
        assert(interface == 13 && protocol == 1 && flags == 32 && port == 7878);
        assert(!std::strcmp(type,"_metuxa._tcp") && !std::strcmp(name,"metuxa"));
        assert(!std::strcmp(domain,"local") && !std::strlen(host) && g_variant_n_children(txt) == 0);
        g_variant_unref(txt);
    } else if (!std::strcmp(method, "Commit")) { assert(++stage == 3); }
    else { assert(!std::strcmp(method,"Free") && ++stage == 4); }
    g_dbus_method_invocation_return_value(caller, nullptr);
}
int main() {
    assert(std::getenv("METUXA_ISOLATED_BUS") && std::getenv("DBUS_SYSTEM_BUS_ADDRESS"));
    assert(std::getenv("DBUS_SESSION_BUS_ADDRESS") && !std::strcmp(std::getenv("DBUS_SYSTEM_BUS_ADDRESS"), std::getenv("DBUS_SESSION_BUS_ADDRESS")));
    auto* connection = g_bus_get_sync(G_BUS_TYPE_SYSTEM, nullptr, nullptr);
    assert(connection);
    auto* owner = g_dbus_connection_call_sync(connection,"org.freedesktop.DBus","/org/freedesktop/DBus",
        "org.freedesktop.DBus","RequestName",g_variant_new("(su)","org.freedesktop.Avahi",4u),
        G_VARIANT_TYPE("(u)"),G_DBUS_CALL_FLAGS_NONE,1000,nullptr,nullptr);
    assert(owner);
    guint32 acquired = 0; g_variant_get(owner, "(u)", &acquired); g_variant_unref(owner); assert(acquired == 1);
    GDBusInterfaceVTable methods{}; methods.method_call = handle;
    auto* node = g_dbus_node_info_new_for_xml(schema, nullptr); assert(node);
    auto server = g_dbus_connection_register_object(connection, "/", node->interfaces[0], &methods, nullptr, nullptr, nullptr);
    auto group = g_dbus_connection_register_object(connection, "/group", node->interfaces[1], &methods, nullptr, nullptr, nullptr);
    assert(server && group);
    std::atomic_bool done{false};
    std::thread sender([&] {
        {
            metashare::net::UsbMdns publication;
            publication.start(13,7878);
            for(int i = 0; i < 500 && stage != 3; ++i) g_usleep(5000);
            assert(stage == 3);
        }
        done = true;
    });
    while (!done) { g_main_context_iteration(nullptr, false); g_usleep(2000); }
    sender.join();
    assert(stage == 4);
    g_dbus_connection_unregister_object(connection, group);
    g_dbus_connection_unregister_object(connection, server);
    g_dbus_node_info_unref(node);
    g_object_unref(connection);
    std::cout << "Private D-Bus: Avahi IPv6 NCM service, empty TXT, commit and free passed.\n";
}
