package com.metashare.client;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;

/** One selected path for lookup, TLS, media and the reverse feedback channel.
 * Bind at socket level only: never change routing for the rest of the app. */
interface PeerRoute extends AutoCloseable {
    InetAddress resolve(String host) throws IOException;
    void bind(Socket socket) throws IOException;
    void bind(DatagramSocket socket) throws IOException;
    // A dial hint is neither a credential nor proof of device identity.
    // Ephemeral link-local scopes are never persisted.
    default String hintKey(String pin) { return null; }
    default void watch(Runnable onLoss) {}
    @Override default void close() {}
    PeerRoute LAN = new PeerRoute() {
        public String hintKey(String pin) { return pin; }
        public InetAddress resolve(String host) throws IOException { return InetAddress.getByName(host); }
        public void bind(Socket socket) {}
        public void bind(DatagramSocket socket) {}
    };
}
