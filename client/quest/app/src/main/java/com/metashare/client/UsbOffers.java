package com.metashare.client;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Scoped to exactly one foreground search. A live cable beacon takes precedence
 * over older mDNS data for the same address; neither establishes trust. */
final class UsbOffers {
    private static final long LEASE_MS = 3000;
    private static final class Seen {
        final HostEndpoint endpoint;
        final long lastSeen;
        Seen(HostEndpoint endpoint, long lastSeen) { this.endpoint = endpoint; this.lastSeen = lastSeen; }
    }
    private final Map<String, Seen> direct = new LinkedHashMap<>();
    private final Map<String, HostEndpoint> mdns = new LinkedHashMap<>();

    void seen(HostEndpoint endpoint, long now) {
        expire(now);
        if (direct.size() < 8 || direct.containsKey(endpoint.host)) {
            mdns.values().removeIf(previous -> endpoint.host.equals(previous.host) && previous.port != endpoint.port);
            direct.put(endpoint.host, new Seen(endpoint, now));
        }
    }
    void update(String key, HostEndpoint endpoint) {
        if (endpoint == null) mdns.remove(key);
        else if (mdns.size() < 8 || mdns.containsKey(key)) mdns.put(key, endpoint);
    }
    void clearMdns() { mdns.clear(); }
    private void expire(long now) { direct.values().removeIf(item -> now - item.lastSeen >= LEASE_MS); }
    List<HostEndpoint> visible(long now) {
        expire(now);
        Map<String,HostEndpoint> peers = new LinkedHashMap<>();
        for (Seen live : direct.values()) peers.put(live.endpoint.host, live.endpoint);
        for (HostEndpoint peer : mdns.values()) if (peers.size() < 8) peers.putIfAbsent(peer.host, peer);
        return new ArrayList<>(peers.values());
    }
}
