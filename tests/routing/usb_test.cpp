#include "usb_link.hpp"
#include <cassert>
#include <iostream>

int main() {
    using metashare::net::UsbLink;
    UsbLink first{17,"enx001122334455","fe80::41"}, other{18,"usb1","fe80::41"};
    assert(first.local() && first.local()->scope() == 17 && first.local()->label() == "fe80::41%17");
    assert(other.local() && other.local()->scope() == 18);
    assert(!UsbLink::select({},"auto"));
    assert(!UsbLink::select({first,other},"auto"));
    assert(UsbLink::select({first,other},"usb1") == other);
    assert(UsbLink::select({first,first},"auto") == first);
    assert(UsbLink::select({first},"auto") == first);
    assert(!UsbLink::select({first},"wlan0"));
    // Device replug can reuse its IP and name, but must invalidate old scope.
    UsbLink replug{22,first.name,first.address};
    assert(UsbLink::select({replug},first.name) != first);
    assert(!UsbLink::select({replug,first},first.name));
    for(auto bad:{"127.0.0.1","::1","fe80::1%2","fe80::1%lo","fe80::1%","ff02::1","fc00::1","2001:db8::1","::ffff:1.2.3.4","example.org",""})
        assert(!UsbLink::select({UsbLink{11,"usb1",bad}},"auto"));
    for(auto bad:{"auto/../en0","/","../foo","","..","en000000000000001","odd name"})
        assert(!UsbLink::valid_name(bad));
    assert(!UsbLink::select({UsbLink{0,"usb1",first.address}},"auto"));
    std::cout << "USB scoped address, ambiguity and replug classification passed.\n";
}
