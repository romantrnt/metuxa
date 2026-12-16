package com.metashare.client;

import android.annotation.TargetApi;
import android.content.Context;
import android.net.Network;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/** Optional mDNS alongside direct cable discovery. All callbacks run on the UI
 * executor; a withdrawn service cannot resurrect itself via a late update. */
@TargetApi(34)
final class UsbDiscovery implements NsdManager.DiscoveryListener, AutoCloseable {
    interface Result {
        void changed(String service, HostEndpoint endpoint);
        void unavailable();
    }
    private final NsdManager manager;
    private final Network network;
    private final int index;
    private final Executor main;
    private final Map<String, Service> active = new LinkedHashMap<>();
    private Result result;
    private boolean registered;

    UsbDiscovery(Context context, Network network, int index, Result result) {
        Context app = context.getApplicationContext();
        manager = app.getSystemService(NsdManager.class);
        this.network = network;
        this.index = index;
        this.result = result;
        main = app.getMainExecutor();
    }
    void start() {
        try {
            registered = true;
            manager.discoverServices("_metuxa._tcp", NsdManager.PROTOCOL_DNS_SD, network, main, this);
        } catch (RuntimeException unavailable) { failed(); }
    }

    private final class Service implements NsdManager.ServiceInfoCallback {
        final String name;
        Service(String name) { this.name = name; }
        private boolean current() { return result != null && active.get(name) == this; }
        @Override public void onServiceUpdated(NsdServiceInfo peer) {
            if (!current()) return;
            if (!network.equals(peer.getNetwork()) || !name.equals(peer.getServiceName())) {
                remove(this, true); return;
            }
            for (InetAddress address : peer.getHostAddresses()) {
                if (!(address instanceof Inet6Address)) continue;
                int scope = ((Inet6Address)address).getScopeId();
                if (scope != 0 && scope != index) continue;
                try {
                    result.changed(name, UsbEndpoint.peer(address, peer.getPort()));
                    return;
                } catch (IOException ignored) { /* Wait for an IPv6 link-local record. */ }
            }
            result.changed(name, null);
        }
        @Override public void onServiceLost() { remove(this, true); }
        @Override public void onServiceInfoCallbackRegistrationFailed(int error) { remove(this, false); }
        @Override public void onServiceInfoCallbackUnregistered() { remove(this, false); }
    }
    private void remove(Service service, boolean unregister) {
        if (service == null || !active.remove(service.name, service)) return;
        if (result != null) result.changed(service.name, null);
        if (unregister) {
            try { manager.unregisterServiceInfoCallback(service); }
            catch (RuntimeException ignored) { /* already stopped */ }
        }
    }
    @Override public void onServiceFound(NsdServiceInfo info) {
        if (result == null || !network.equals(info.getNetwork()) || active.size() >= 8) return;
        String name = info.getServiceName();
        if (name == null || name.isEmpty() || name.length() > 64 || active.containsKey(name)) return;
        Service service = new Service(name); active.put(name, service);
        try { manager.registerServiceInfoCallback(info, main, service); }
        catch (RuntimeException unavailable) { remove(service, false); }
    }
    @Override public void onServiceLost(NsdServiceInfo info) {
        if (result != null && network.equals(info.getNetwork())) remove(active.get(info.getServiceName()), true);
    }
    private void failed() {
        Result listener = result; close();
        if (listener != null) listener.unavailable();
    }
    @Override public void onStartDiscoveryFailed(String type, int error) { registered = false; failed(); }
    @Override public void onStopDiscoveryFailed(String type, int error) { registered = false; failed(); }
    @Override public void onDiscoveryStarted(String type) {}
    @Override public void onDiscoveryStopped(String type) { registered = false; failed(); }
    @Override public void close() {
        result = null;
        for (Service service : new java.util.ArrayList<>(active.values())) remove(service, true);
        if (registered) {
            registered = false;
            try { manager.stopServiceDiscovery(this); } catch (RuntimeException ignored) { /* already stopped */ }
        }
    }
}
