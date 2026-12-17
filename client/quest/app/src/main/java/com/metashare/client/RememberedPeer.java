package com.metashare.client;

import android.content.Context;
import java.io.IOException;
import java.security.GeneralSecurityException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;

/** No bearer credentials and no legacy retry. Reload the handle on every new handshake. */
final class RememberedPeer {
    final String pin;
    final PeerRoute route;
    private final Context app;
    RememberedPeer(Context context, String pin, PeerRoute route) {
        this.pin = HostEndpoint.fingerprint(pin);
        this.route = java.util.Objects.requireNonNull(route);
        app = context.getApplicationContext();
    }
    boolean hasLegacyDigestOnly() {
        try { return AndroidPeerKeys.hasLegacyDigestOnly(app,pin); }
        catch(IOException | GeneralSecurityException | RuntimeException unavailable) { return false; }
    }
    SSLSocket socket(String expected) throws IOException {
        if (!pin.equals(expected)) throw new SSLHandshakeException("Wrong PC");
        try { return TrustedChannel.authenticatedSocket(AndroidPeerKeys.load(app, pin), pin); }
        catch (IOException | GeneralSecurityException | RuntimeException e) {
            SSLHandshakeException failure = new SSLHandshakeException("Headset key unavailable");
            failure.initCause(e);
            throw failure;
        }
    }
}
