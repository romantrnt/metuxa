package com.metashare.client;

import java.io.IOException;

public final class TunnelReplay {
    public static void main(String[] args) throws Exception {
        for (String ip : new String[]{"10.0.0.1","172.16.0.1","172.31.1.1","192.168.0.1","100.64.1.1",
                "100.127.1.1","fd12::1","fc00::42","FDAB:1234:1::9"}) {
            if (TunnelEndpoint.parse(ip) == null) throw new AssertionError();
        }
        for (String ip : new String[]{"127.0.0.1","::1","169.254.5.1","fe80::1%1","::","212.22.2.1","192.0.2.2",
                "172.32.1.1","172.15.1.1","100.128.1.1","100.63.1.1","router.local","fd01::1%1",null,
                "[fd01::1]","::ffff:10.1.0.2","010.0.0.1","10.0.0.256","10.1","0xa0000001","::","fd90::1::1",
                "localhost","10.1.2.3:8888","172.16.1.3.invalid",""}) {
            try { TunnelEndpoint.parse(ip); throw new AssertionError("Accepted non-tunnel address"); }
            catch (IOException expected) { /* no DNS or fallback */ }
        }
        System.out.println("VPN endpoints: numeric private ranges and ULA only");
    }
}
