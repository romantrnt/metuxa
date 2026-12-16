package com.metashare.client;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;

/** Parse numeric VPN hints without doing a DNS search on another network. */
final class TunnelEndpoint {
    private TunnelEndpoint() {}
    static InetAddress parse(String text) throws IOException {
        if (text != null && text.length() <= 45) {
            if (text.matches("(?i)f[cd][a-f0-9]{2}:[a-f0-9:]+")) {
                InetAddress value = InetAddress.getByName(text);
                if (value instanceof Inet6Address && (value.getAddress()[0] & 0xfe) == 0xfc) return value;
            } else if (text.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) {
                String[] parts = text.split("\\.");
                byte[] bytes = new byte[4];
                for (int i = 0; i < 4; i++) {
                    int octet = Integer.parseInt(parts[i]);
                    if (octet > 255 || (parts[i].length() > 1 && parts[i].startsWith("0")))
                        throw new IOException("Invalid VPN address");
                    bytes[i] = (byte) octet;
                }
                int a = bytes[0] & 255, b = bytes[1] & 255;
                if (a == 10 || (a == 172 && b >= 16 && b <= 31) ||
                        (a == 192 && b == 168) || (a == 100 && b >= 64 && b <= 127))
                    return InetAddress.getByAddress(bytes);
            }
        }
        throw new IOException("Enter the private IP address shown by Metuxa on the PC.");
    }
}
