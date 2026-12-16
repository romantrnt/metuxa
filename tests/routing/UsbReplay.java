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
        byte[] offer = {'M','E','T','U','X','A','U','1',0x1e,(byte)0xc6,0,0};
        assert endpoint.equals(UsbEndpoint.offer(source,55,offer,12));
        assert UsbEndpoint.offer(source,54,offer,12) == null;
        assert UsbEndpoint.offer(InetAddress.getByName("fe80::41"),55,offer,12) == null;
        assert UsbEndpoint.offer(Inet6Address.getByAddress(null, InetAddress.getByName("fd00::41").getAddress(), 55),55,offer,12) == null;
        assert UsbEndpoint.offer(InetAddress.getByName("10.1.1.1"),55,offer,12) == null;
        for (int n : new int[] {-1,0,8,11,13,255}) assert UsbEndpoint.offer(source,55,offer,n) == null;
        for (int i : new int[] {0,1,2,3,4,5,6,7,10,11}) {
            byte[] bad = offer.clone(); bad[i] ^= 1;
            assert UsbEndpoint.offer(source,55,bad,12) == null;
        }
        for (int n : new int[] {0,65534,65535}) {
            byte[] bad = offer.clone(); bad[8]=(byte)(n >> 8); bad[9]=(byte)n;
            assert UsbEndpoint.offer(source,55,bad,12) == null;
        }
        UsbOffers peers = new UsbOffers();
        HostEndpoint moved = new HostEndpoint(endpoint.host, 8888);
        peers.update("one", endpoint); peers.seen(endpoint, 10);
        assert peers.visible(11).equals(java.util.List.of(endpoint));
        peers.seen(moved, 12);
        assert peers.visible(13).equals(java.util.List.of(moved));
        // An older mDNS record must not revive after a newer cable port expires.
        assert peers.visible(3011).equals(java.util.List.of(moved));
        assert peers.visible(3012).isEmpty();
        peers.update("two", endpoint); peers.update("two", moved);
        assert peers.visible(3012).equals(java.util.List.of(moved));
        peers.clearMdns();
        assert peers.visible(3012).isEmpty();
        for (int n = 1; n < 50; n++) peers.seen(new HostEndpoint("fe80::" + n, 7878), 4000);
        assert peers.visible(4001).size() == 8 && peers.visible(7000).isEmpty();
        System.out.println("Scoped USB addresses, beacon parsing, deduplication, limits and expiry passed.");
    }
}
