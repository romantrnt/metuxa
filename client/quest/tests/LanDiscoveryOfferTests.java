package com.metashare.client;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class LanDiscoveryOfferTests {
    private static int checks;
    private static void check(boolean ok, String label) {
        checks++;
        if (!ok) throw new AssertionError(label);
    }
    private static byte[] offer(int kind, int cookie, int flags) {
        ByteBuffer b = ByteBuffer.allocate(kind).order(ByteOrder.LITTLE_ENDIAN);
        b.put("METUXAD1".getBytes(StandardCharsets.US_ASCII)).putInt(5).putShort((short)7878).putShort((short)3);
        b.put(("Test"+(char)0x202e+"-LAN"+(char)7+" PC").getBytes(StandardCharsets.UTF_8));
        if (kind == 88) {
            b.position(80);
            b.putInt(cookie).putInt(flags);
        }
        return b.array();
    }
    static void run() {
        int c = LanDiscoveryOffer.cookie(0x5501);
        check(c == 0x4d585501, "cookie is fresh tagged scan metadata");
        check(Arrays.equals(LanDiscoveryOffer.probe(c), new byte[] {
                'M','E','T','U','X','A','D','1',5,0,0,0,1,0x55,0x58,0x4d }), "probe wire bytes");
        byte[] legacy = offer(80, 0, 0);
        LanDiscoveryOffer r = LanDiscoveryOffer.parse(legacy, 0, 80, c);
        check(r != null && r.port == 7878 && r.monitors == 3, "0.4.2 interoperability");
        check(r.hint.authMode == LanDiscoveryOffer.AuthMode.UNKNOWN && r.hint.pairingWindow ==
                LanDiscoveryOffer.PairingWindow.UNKNOWN, "legacy offers never imply a mode");
        check("Test-LAN PC".equals(r.label), "strip bidi formatting and controls");
        byte[] ext = offer(88, c, 14);
        r = LanDiscoveryOffer.parse(ext, 0, 88, c);
        check(r != null && r.hint.authMode == LanDiscoveryOffer.AuthMode.REMEMBERED, "remembered flag");
        check(r.hint.pairingWindow == LanDiscoveryOffer.PairingWindow.OPEN, "open window as advisory");
        r = LanDiscoveryOffer.parse(offer(88,c,5), 0, 88, c);
        check(r != null && r.hint.authMode == LanDiscoveryOffer.AuthMode.TEMPORARY, "temporary flag");
        check(r.hint.pairingWindow == LanDiscoveryOffer.PairingWindow.CLOSED, "closed window as advisory");
        r = LanDiscoveryOffer.parse(offer(88,c,2), 0, 88, c);
        check(r != null && r.hint.pairingWindow == LanDiscoveryOffer.PairingWindow.UNKNOWN, "busy local gate yields unknown phase");
        check(LanDiscoveryOffer.parse(ext, 0, 88, LanDiscoveryOffer.cookie(0x5500)) == null, "stale cookie rejected");
        check(LanDiscoveryOffer.parse(ext, 0, 88, 0) == null, "no unsolicited extended format for legacy request");
        for (int flags : new int[]{0,3,4,8,9,10,12,13 | 2,0x100|2}) {
            check(LanDiscoveryOffer.parse(offer(88,c,flags),0,88,c)==null, "reject invalid flags "+flags);
        }
        check(LanDiscoveryOffer.parse(legacy,1,80,c)==null, "truncation guarded with offset");
        check(LanDiscoveryOffer.parse(legacy,Integer.MAX_VALUE,80,c)==null, "offset safely bounded");
        check(LanDiscoveryOffer.parse(ext,-1,88,c)==null, "negative offset rejected");
        check(LanDiscoveryOffer.parse(ext,0,87,c)==null, "reject malformed format length 87");
        check(LanDiscoveryOffer.parse(new byte[89],0,89,c)==null, "reject oversized format");
        byte[] extendedOffset = new byte[96]; System.arraycopy(ext,0,extendedOffset,4,88);
        check(LanDiscoveryOffer.parse(extendedOffset,4,88,c)!=null, "actual datagram slice used");
        byte[] bad = ext.clone(); bad[0] = 0;
        check(LanDiscoveryOffer.parse(bad,0,88,c)==null, "wrong application magic");
        bad = ext.clone(); bad[8] = 4;
        check(LanDiscoveryOffer.parse(bad,0,88,c)==null, "never downgrade to protocol 4");
        bad = ext.clone(); bad[12] = (byte)0xff; bad[13] = (byte)0xff;
        check(LanDiscoveryOffer.parse(bad,0,88,c)==null, "base port leaves room for all panels");
        bad = ext.clone(); bad[14] = 4;
        check(LanDiscoveryOffer.parse(bad,0,88,c)==null, "too many monitors");
        boolean refused = false;
        try { LanDiscoveryOffer.cookie(65536); } catch (IllegalArgumentException e) { refused = true; }
        check(refused, "cookie input bounded without wrap");
        System.out.println("LAN discovery tests passed: " + checks + "; unauthenticated parser only");
    }
    public static void main(String[] args) { run(); }
}
