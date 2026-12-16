package com.metashare.client;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet6Address;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.util.function.Consumer;

/** A receive-only, foreground search. Never bind the process, use Wi-Fi, or
 * resolve a host name. Received offers are untrusted PAIR2 dial hints. */
final class UsbBeacon implements AutoCloseable {
    private static final int PORT = 7877;
    private static final byte[] GROUP = {(byte)0xff,0x12,0,0,0,0,0,0,0,0,0,0,(byte)0xed,0x74,0x75,0x78};
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final UsbNetwork route;
    private final Consumer<HostEndpoint> found;
    private final Runnable unavailable;
    private volatile boolean closed;
    private volatile MulticastSocket socket;

    UsbBeacon(UsbNetwork route, Consumer<HostEndpoint> found, Runnable unavailable) {
        this.route = route; this.found = found; this.unavailable = unavailable;
    }

    void start() {
        Thread worker = new Thread(this::listen, "MetuxaUsbSearch");
        worker.setDaemon(true); worker.start();
    }

    private void listen() {
        try (MulticastSocket receiver = new MulticastSocket(null)) {
            socket = receiver;
            if (closed) return;
            int index = route.interfaceIndex();
            NetworkInterface iface = NetworkInterface.getByIndex(index);
            if (iface == null) throw new IOException("USB interface unavailable");
            route.bind(receiver);
            receiver.setReuseAddress(false);
            receiver.bind(new InetSocketAddress(Inet6Address.getByAddress(null, new byte[16], 0), PORT));
            receiver.setNetworkInterface(iface);
            Inet6Address group = Inet6Address.getByAddress(null, GROUP, index);
            receiver.joinGroup(new InetSocketAddress(group, PORT), iface);
            receiver.setSoTimeout(750);
            byte[] buf = new byte[13]; // Deliberately one more than a valid offer; reject truncation.
            DatagramPacket packet = new DatagramPacket(buf, buf.length);
            long until = SystemClock.elapsedRealtime() + 90_000;
            int budget = 512;
            while (!closed && SystemClock.elapsedRealtime() < until) {
                packet.setLength(buf.length);
                try { receiver.receive(packet); }
                catch (SocketTimeoutException timeout) { continue; }
                if (--budget < 0) throw new IOException("USB offers exceeded the search budget");
                if (closed || route.interfaceIndex() != index) return;
                HostEndpoint peer = UsbEndpoint.offer(packet.getAddress(), index, buf, packet.getLength());
                if (peer != null) ui.post(() -> { if (!closed) found.accept(peer); });
            }
        } catch (IOException | RuntimeException failed) {
            if (!closed) ui.post(() -> { if (!closed) unavailable.run(); });
        } finally { socket = null; }
    }

    @Override public void close() {
        closed = true;
        MulticastSocket active = socket;
        if (active != null) active.close();
    }
}
