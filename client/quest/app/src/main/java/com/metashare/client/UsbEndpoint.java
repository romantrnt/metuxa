package com.metashare.client;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;

/** Only a local interface index can scope a link-local destination.
 * Numeric IPv6 input never invokes default DNS, including during discovery. */
final class UsbEndpoint {
    private UsbEndpoint() {}
    static Inet6Address scoped(String text, int localIndex) throws IOException {
        if (localIndex <= 0 || text == null || text.length() > 45 ||
                !text.contains(":") || !text.matches("[a-fA-F0-9:]+"))
            throw new IOException("USB requires a link-local IPv6 address");
        InetAddress parsed = InetAddress.getByName(text);
        if (!(parsed instanceof Inet6Address) || !parsed.isLinkLocalAddress())
            throw new IOException("Address is not on a USB link");
        return Inet6Address.getByAddress(null, parsed.getAddress(), localIndex);
    }
    static HostEndpoint peer(InetAddress address, int port) throws IOException {
        if (!(address instanceof Inet6Address) || !address.isLinkLocalAddress())
            throw new IOException("Not a USB peer");
        // Drop any remote address scope. The chosen Network supplies our own.
        String host = InetAddress.getByAddress(address.getAddress()).getHostAddress();
        try { return new HostEndpoint(host, port); }
        catch (IllegalArgumentException e) { throw new IOException("Bad USB peer", e); }
    }
}
