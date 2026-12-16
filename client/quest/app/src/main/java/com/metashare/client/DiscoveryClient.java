package com.metashare.client;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Bounded, cancellable discovery of untrusted hints. It never opens a stream. */
final class DiscoveryClient {
    interface Listener {
        void found(HostEndpoint endpoint, int monitors, String name);
        default void found(HostEndpoint endpoint, int monitors, String name, LanDiscoveryOffer.Hint hint) {
            found(endpoint, monitors, name);
        }
        void complete(String status);
    }
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile DatagramSocket socket;
    private volatile boolean cancelled;
    DiscoveryClient(Context context) { this.context = context.getApplicationContext(); }
    void start(Listener listener) { new Thread(() -> scan(listener), "metuxa-discovery").start(); }
    void cancel() { cancelled = true; DatagramSocket s = socket; if (s != null) s.close(); }
    private void scan(Listener listener) {
        WifiManager.MulticastLock lock = null;
        int found = 0;
        String result;
        try (DatagramSocket s = new DatagramSocket()) {
            socket = s;
            if (cancelled) return;
            WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) { lock = wifi.createMulticastLock("metuxa-discovery"); lock.setReferenceCounted(false); lock.acquire(); }
            s.setBroadcast(true); s.setSoTimeout(350);
            // Old hosts ignore the request cookie and still return an 80-byte offer.
            final int cookie = LanDiscoveryOffer.cookie(ThreadLocalRandom.current().nextInt(1, 65536));
            byte[] probe = LanDiscoveryOffer.probe(cookie);
            Set<String> targets = new HashSet<>(); targets.add("255.255.255.255");
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InterfaceAddress a : n.getInterfaceAddresses()) if (a.getBroadcast() instanceof Inet4Address) targets.add(a.getBroadcast().getHostAddress());
            }
            DiscoveryBudget budget = new DiscoveryBudget();
            long end = android.os.SystemClock.elapsedRealtime() + 4000, nextProbe = 0;
            while (!cancelled && budget.hasCapacity() && android.os.SystemClock.elapsedRealtime() < end) {
                long now = android.os.SystemClock.elapsedRealtime();
                if (now >= nextProbe) {
                    for (String target : targets) try { s.send(new DatagramPacket(probe, probe.length, InetAddress.getByName(target), 7877)); } catch (Exception ignored) { }
                    nextProbe = now + 1200;
                }
                byte[] data = new byte[256]; DatagramPacket packet = new DatagramPacket(data, data.length);
                try { s.receive(packet); } catch (SocketTimeoutException e) { continue; }
                if (!budget.consumeResponse()) break;
                InetAddress address = packet.getAddress();
                if (!(address instanceof Inet4Address) || address.isAnyLocalAddress() || address.isLoopbackAddress() ||
                        address.isMulticastAddress() || packet.getPort() != 7877) continue;
                LanDiscoveryOffer offer = LanDiscoveryOffer.parse(data, packet.getOffset(), packet.getLength(), cookie);
                if (offer == null) continue;
                HostEndpoint endpoint = new HostEndpoint(address.getHostAddress(), offer.port);
                if (!budget.addHost(endpoint.key())) continue;
                found++;
                main.post(() -> {
                    if (!cancelled) listener.found(endpoint, offer.monitors, offer.label, offer.hint);
                });
            }
            result = found == 0 ? "No PCs found. Start the metuxa server on the same LAN, or enter its address below." : "Scan complete. Nearby PCs are unverified. Check the code shown on both devices when pairing.";
        } catch (Exception e) {
            result = "Discovery unavailable. You can still connect with a manual address.";
        } finally { socket = null; if (lock != null && lock.isHeld()) lock.release(); }
        final String status = result;
        main.post(() -> { if (!cancelled) listener.complete(status); });
    }
}
