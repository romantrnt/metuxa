package com.metashare.client;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;

/** Explicit, foreground-only NCM request. Network callbacks and owner changes
 * run on the main thread. Do not retain the requesting Activity in a session. */
final class UsbNetwork implements PeerRoute {
    interface Result { void ready(Network network, int linkKbps); void failed(String reason); }
    private final ConnectivityManager manager;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile Network selected;
    private volatile int index;
    private volatile boolean closed;
    private int linkKbps;
    private boolean requested;
    private Result result;
    private Runnable loss;
    private final Runnable timeout = () -> fail("No USB link. Check the data cable and grant USB network access.");

    UsbNetwork(Context app) { manager = app.getApplicationContext().getSystemService(ConnectivityManager.class); }

    static NetworkRequest spec() {
        return new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_USB)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED).build();
    }
    void request(Result listener) {
        if (closed || requested) throw new IllegalStateException("USB request already used");
        result = listener;
        try {
            manager.requestNetwork(spec(), callback, ui, 30000);
            requested = true;
            ui.postDelayed(timeout, 35000);
        } catch (RuntimeException unavailable) { fail("USB networking is unavailable on this headset."); }
    }
    private final ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) {
            if (closed) return;
            if (selected != null && !selected.equals(network)) { fail("USB device changed. Connect again."); return; }
            selected = network;
        }
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            if (closed || !network.equals(selected)) return;
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_USB)) { fail("The USB route is no longer available."); return; }
            linkKbps = Math.max(0, caps.getLinkDownstreamBandwidthKbps());
        }
        @Override public void onLinkPropertiesChanged(Network network, LinkProperties properties) {
            if (closed || !network.equals(selected)) return;
            boolean linkLocal = false;
            for (LinkAddress address : properties.getLinkAddresses()) {
                if (address.getAddress() instanceof Inet6Address && address.getAddress().isLinkLocalAddress()) {
                    linkLocal = true; break;
                }
            }
            if (!linkLocal || properties.getInterfaceName() == null) {
                if (index > 0) fail("USB address lost. Connect again.");
                return;
            }
            try {
                NetworkInterface iface = NetworkInterface.getByName(properties.getInterfaceName());
                if (iface == null || iface.getIndex() <= 0) { fail("Cannot identify the USB link."); return; }
                if (index > 0 && index != iface.getIndex()) { fail("USB interface changed. Connect again."); return; }
                index = iface.getIndex();
            } catch (IOException | RuntimeException e) { fail("Cannot identify the USB link."); return; }
            if (result != null) {
                Result ready = result; result = null;
                ui.removeCallbacks(timeout);
                ready.ready(network, linkKbps);
            }
        }
        @Override public void onLost(Network network) {
            if (!closed && network.equals(selected)) fail("USB disconnected. Check the cable and connect again.");
        }
        @Override public void onUnavailable() {
            // Android has already released the request in this callback.
            requested = false;
            if (!closed) fail("USB access was not granted. Reopen USB cable to try again.");
        }
    };
    private void fail(String message) {
        if (closed) return;
        Result pending = result;
        Runnable lost = loss;
        close();
        if (pending != null) pending.failed(message);
        else if (lost != null) lost.run();
    }
    private Network requireLink() throws IOException {
        Network current = selected;
        if (closed || current == null || index <= 0) throw new IOException("USB link unavailable");
        return current;
    }
    int interfaceIndex() throws IOException {
        requireLink();
        int current = index;
        if (current <= 0) throw new IOException("USB link lost");
        return current;
    }
    @Override public InetAddress resolve(String host) throws IOException {
        requireLink(); return UsbEndpoint.scoped(host, index);
    }
    @Override public void bind(Socket socket) throws IOException { requireLink().bindSocket(socket); }
    @Override public void bind(DatagramSocket socket) throws IOException { requireLink().bindSocket(socket); }
    @Override public void watch(Runnable onLoss) {
        if (closed) { ui.post(onLoss); return; }
        loss = onLoss;
    }
    @Override public void close() {
        if (closed) return;
        closed = true; loss = null; result = null;
        ui.removeCallbacks(timeout); selected = null; index = 0;
        if (requested) {
            requested = false;
            try { manager.unregisterNetworkCallback(callback); } catch (RuntimeException ignored) { /* released */ }
        }
    }
}
