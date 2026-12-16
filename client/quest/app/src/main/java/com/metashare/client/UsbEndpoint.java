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
    private static final byte[] MAGIC = {'M','E','T','U','X','A','U','1'};
    static HostEndpoint offer(InetAddress source, int index, byte[] data, int length) {
        if (!(source instanceof Inet6Address) || index <= 0 ||
                ((Inet6Address)source).getScopeId() != index || data == null ||
                length != 12 || data.length < length || data[10] != 0 || data[11] != 0) return null;
        for (int i = 0; i < MAGIC.length; i++) if (data[i] != MAGIC[i]) return null;
        int port = (data[8] & 255) << 8 | (data[9] & 255);
        try { return peer(source, port); }
        catch (IOException invalid) { return null; }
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
