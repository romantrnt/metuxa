package com.metashare.client;

import android.annotation.TargetApi;
import android.content.Context;
import android.net.Network;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import java.io.IOException;
import java.net.InetAddress;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;

/** Network-scoped mDNS is a dial hint only. Keep manual entry on older OSes. */
@TargetApi(34)
final class UsbDiscovery implements NsdManager.DiscoveryListener, AutoCloseable {
    interface Found { void address(HostEndpoint endpoint); }
    private final NsdManager manager;
    private final Network network;
    private final Executor main;
    private final Set<String> seen = new HashSet<>();
    private Found found;
    private boolean registered;
    private int remaining = 8;
    UsbDiscovery(Context context, Network network, Found found) {
        Context app = context.getApplicationContext();
        manager = app.getSystemService(NsdManager.class);
        this.network = network;
        this.found = found;
        main = app.getMainExecutor();
    }
    void start() {
        try {
            manager.discoverServices("_metuxa._tcp", NsdManager.PROTOCOL_DNS_SD, network, main, this);
            registered = true;
        } catch (RuntimeException ignored) { close(); }
    }
    @Override public void onServiceFound(NsdServiceInfo info) {
        if (found == null || remaining <= 0 || !network.equals(info.getNetwork())) return;
        remaining--;
        try {
            manager.resolveService(info, main, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo ignored, int error) {}
                @Override public void onServiceResolved(NsdServiceInfo peer) {
                    if (found == null || !network.equals(peer.getNetwork())) return;
                    for (InetAddress address : peer.getHostAddresses()) {
                        if (seen.size() >= 8) return;
                        try {
                            HostEndpoint next = UsbEndpoint.peer(address, peer.getPort());
                            if (seen.add(next.key())) found.address(next);
                        } catch (IOException ignored) { /* Never offer a LAN or unscoped target. */ }
                    }
                }
            });
        } catch (RuntimeException ignored) { /* Manual IPv6 entry remains available. */ }
    }
    @Override public void onStartDiscoveryFailed(String type, int error) { registered = false; found = null; }
    @Override public void onStopDiscoveryFailed(String type, int error) { found = null; }
    @Override public void onDiscoveryStarted(String type) {}
    @Override public void onDiscoveryStopped(String type) { registered = false; found = null; }
    @Override public void onServiceLost(NsdServiceInfo info) {}
    @Override public void close() {
        found = null;
        if (registered) {
            registered = false;
            try { manager.stopServiceDiscovery(this); } catch (RuntimeException ignored) { /* already stopped */ }
        }
    }
}
