package com.metashare.client;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;

/** Use a VPN selected by the owner; do not establish a VPN, change process
 * routing, access tunnel credentials or select the underlying Wi-Fi path. */
final class PrivateTunnel implements PeerRoute {
    private final ConnectivityManager manager;
    private final Network selected;
    private final String iface;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean closed;
    private volatile InetAddress peer;
    private Runnable loss;

    static PrivateTunnel active(Context app) throws IOException {
        // API 32 cannot expose route exclusions to applications. An opt-in
        // transport must never treat an unknown or excluded route as usable.
        if (Build.VERSION.SDK_INT < 33)
            throw new IOException("Private VPN requires Android API 33 or newer.");
        try {
            ConnectivityManager manager = app.getApplicationContext().getSystemService(ConnectivityManager.class);
            Network network = manager.getActiveNetwork();
            NetworkCapabilities caps = network == null ? null : manager.getNetworkCapabilities(network);
            LinkProperties properties = network == null ? null : manager.getLinkProperties(network);
            if (!vpn(caps) || properties == null || properties.getInterfaceName() == null ||
                    properties.getInterfaceName().isEmpty() || !usableMtu(properties))
                throw new IOException("Enable a private VPN for Metuxa on this headset first.");
            return new PrivateTunnel(manager, network, properties.getInterfaceName());
        } catch (RuntimeException e) { throw new IOException("VPN routing unavailable.", e); }
    }
    private PrivateTunnel(ConnectivityManager manager, Network selected, String iface) {
        this.manager = manager;
        this.selected = selected;
        this.iface = iface;
        manager.registerDefaultNetworkCallback(callback, ui);
    }
    private static boolean vpn(NetworkCapabilities caps) {
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
    }
    private static boolean usableMtu(LinkProperties props) {
        return props.getMtu() == 0 || props.getMtu() >= 1280;
    }
    private boolean supports(LinkProperties props, InetAddress target) {
        if (Build.VERSION.SDK_INT < 33 || props == null || !iface.equals(props.getInterfaceName()) ||
                !usableMtu(props)) return false;
        if (target == null) return true;
        int longest = -1;
        boolean allowed = false;
        for (RouteInfo route : props.getRoutes()) {
            if (!route.matches(target)) continue;
            int prefix = route.getDestination().getPrefixLength();
            // Never prefer a default route over an explicit exclusion.
            boolean valid = route.getType() == RouteInfo.RTN_UNICAST &&
                (route.getInterface() == null || iface.equals(route.getInterface()));
            if (prefix > longest) {
                allowed = valid;
                longest = prefix;
            } else if (prefix == longest) allowed &= valid;
        }
        return allowed;
    }
    private void verify(InetAddress target) throws IOException {
        try {
            if (closed || !selected.equals(manager.getActiveNetwork()) ||
                !vpn(manager.getNetworkCapabilities(selected)) || !supports(manager.getLinkProperties(selected),target))
                throw new IOException("The selected VPN no longer routes to this PC.");
        } catch (RuntimeException e) { throw new IOException("VPN path unavailable.", e); }
    }
    @Override public String hintKey(String pin) { return pin + ".vpn"; }
    @Override public synchronized InetAddress resolve(String host) throws IOException {
        InetAddress next = TunnelEndpoint.parse(host);
        if (peer != null && !peer.equals(next)) throw new IOException("VPN endpoint changed.");
        verify(next);
        peer = next;
        return next;
    }
    private void verifySelected() throws IOException {
        InetAddress target = peer;
        if (target == null) throw new IOException("Missing private endpoint");
        verify(target);
    }
    @Override public void bind(Socket socket) throws IOException {
        verifySelected(); selected.bindSocket(socket); verifySelected();
    }
    @Override public void bind(DatagramSocket socket) throws IOException {
        verifySelected(); selected.bindSocket(socket); verifySelected();
    }
    private final ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) { if (!selected.equals(network)) lost(); }
        @Override public void onLost(Network network) { if (selected.equals(network)) lost(); }
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            if (selected.equals(network) && !vpn(caps)) lost();
        }
        @Override public void onLinkPropertiesChanged(Network network, LinkProperties props) {
            if (selected.equals(network) && !supports(props,peer)) lost();
        }
        @Override public void onBlockedStatusChanged(Network network, boolean blocked) {
            if (blocked && selected.equals(network)) lost();
        }
    };
    private void lost() {
        if (closed) return;
        Runnable notify = loss;
        close();
        if (notify != null) notify.run();
    }
    @Override public void watch(Runnable onLoss) {
        if (closed) ui.post(onLoss);
        else loss = onLoss;
    }
    @Override public void close() {
        if (closed) return;
        closed = true;
        loss = null;
        try { manager.unregisterNetworkCallback(callback); } catch (RuntimeException ignored) { /* released */ }
    }
}
