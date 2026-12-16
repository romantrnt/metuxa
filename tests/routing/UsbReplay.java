package com.metashare.client;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Arrays;

public final class UsbReplay {
    public static void main(String[] args) throws Exception {
        byte[] raw = InetAddress.getByName("fe80::41").getAddress();
        Inet6Address source = Inet6Address.getByAddress(null, raw, 55);
        HostEndpoint endpoint = UsbEndpoint.peer(source, 7878);
        assert endpoint.host.indexOf('%') < 0;
        assert endpoint.port == 7878;
        for (int index : new int[] {2, 9, 11, 999}) {
            Inet6Address destination = UsbEndpoint.scoped(endpoint.host, index);
            assert destination.getScopeId() == index;
            assert Arrays.equals(raw, destination.getAddress());
        }
        for (String bad : new String[] {null, "", "usb", "127.0.0.1", "::1", "::", "fc00::1", "ff02::1",
                "::ffff:10.0.0.1", "fe80::1%wlan0", "fe80::2%7", "2001:db8::1", "host.local", "fe80::1\n"}) {
            try { UsbEndpoint.scoped(bad, 3); throw new AssertionError("Bad USB address accepted"); }
            catch (IOException expected) { /* invalid */ }
        }
        for (int index : new int[] {-1,0}) {
            try { UsbEndpoint.scoped("fe80::41",index); throw new AssertionError("Bad scope accepted"); }
            catch (IOException expected) { /* invalid */ }
        }
        try { UsbEndpoint.peer(InetAddress.getByName("10.0.0.1"),7878); throw new AssertionError(); }
        catch (IOException expected) { /* not NCM */ }
        try { UsbEndpoint.peer(source,65535); throw new AssertionError(); }
        catch (IOException expected) { /* no room for three streams */ }
        System.out.println("USB dial hints require link-local IPv6 and use only the headset's interface scope.");
    }
}
