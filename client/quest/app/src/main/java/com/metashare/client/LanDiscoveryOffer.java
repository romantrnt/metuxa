package com.metashare.client;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Strict parser for unauthenticated LAN hints. This class holds no key or
 * connection state and must never be used as peer authorization. */
final class LanDiscoveryOffer {
    enum AuthMode { UNKNOWN, TEMPORARY, REMEMBERED }
    enum PairingWindow { UNKNOWN, CLOSED, OPEN }
    static final class Hint {
        static final Hint UNKNOWN = new Hint(AuthMode.UNKNOWN, PairingWindow.UNKNOWN);
        final AuthMode authMode;
        final PairingWindow pairingWindow;
        private Hint(AuthMode authMode, PairingWindow pairingWindow) {
            this.authMode = authMode;
            this.pairingWindow = pairingWindow;
        }
    }

    private static final byte[] MAGIC = "METUXAD1".getBytes(StandardCharsets.US_ASCII);
    private static final int VERSION = 5, COOKIE_TAG = 0x4d580000, COOKIE_MASK = 0xffff0000;
    private static final int LEGACY_SIZE = 80, EXTENDED_SIZE = 88;
    private static final int TEMPORARY = 1, REMEMBERED = 2, WINDOW_KNOWN = 4, WINDOW_OPEN = 8;
    final int port, monitors;
    final String label;
    final Hint hint;

    private LanDiscoveryOffer(int port, int monitors, String label, Hint hint) {
        this.port = port; this.monitors = monitors; this.label = label; this.hint = hint;
    }

    static int cookie(int scanNumber) {
        if (scanNumber < 1 || scanNumber > 0xffff) throw new IllegalArgumentException("Invalid LAN scan number");
        return COOKIE_TAG | scanNumber;
    }

    private static boolean tagged(int cookie) {
        return (cookie & COOKIE_MASK) == COOKIE_TAG && (cookie & ~COOKIE_MASK) != 0;
    }

    static byte[] probe(int cookie) {
        if (cookie != 0 && !tagged(cookie)) throw new IllegalArgumentException("Invalid LAN scan cookie");
        return ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).put(MAGIC).putInt(VERSION).putInt(cookie).array();
    }

    static LanDiscoveryOffer parse(byte[] bytes, int offset, int length, int expectedCookie) {
        if (bytes == null || (length != LEGACY_SIZE && length != EXTENDED_SIZE) ||
                offset < 0 || offset > bytes.length - length) return null;
        for (int i = 0; i < MAGIC.length; ++i) if (bytes[offset + i] != MAGIC[i]) return null;
        ByteBuffer offer = ByteBuffer.wrap(bytes, offset, length).slice().order(ByteOrder.LITTLE_ENDIAN);
        offer.position(8);
        if (offer.getInt() != VERSION) return null;
        int port = Short.toUnsignedInt(offer.getShort()), monitors = Short.toUnsignedInt(offer.getShort());
        if (port < 1 || port > 65533 || monitors < 1 || monitors > 3) return null;
        Hint hint = Hint.UNKNOWN;
        if (length == EXTENDED_SIZE) {
            offer.position(LEGACY_SIZE);
            if (!tagged(expectedCookie) || offer.getInt() != expectedCookie) return null;
            int flags = offer.getInt(), mode = flags & (TEMPORARY | REMEMBERED);
            boolean known = (flags & WINDOW_KNOWN) != 0, open = (flags & WINDOW_OPEN) != 0;
            if ((flags & ~(TEMPORARY | REMEMBERED | WINDOW_KNOWN | WINDOW_OPEN)) != 0 ||
                    (mode != TEMPORARY && mode != REMEMBERED) || (open && !known)) return null;
            hint = new Hint(mode == TEMPORARY ? AuthMode.TEMPORARY : AuthMode.REMEMBERED,
                    !known ? PairingWindow.UNKNOWN : open ? PairingWindow.OPEN : PairingWindow.CLOSED);
        }
        int labelLength = 0;
        while (labelLength < 64 && bytes[offset + 16 + labelLength] != 0) ++labelLength;
        String label = new String(bytes, offset + 16, labelLength, StandardCharsets.UTF_8)
                .replaceAll("[\\p{Cntrl}\\p{Cf}]", "");
        return new LanDiscoveryOffer(port, monitors, label, hint);
    }
}
