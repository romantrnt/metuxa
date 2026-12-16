package com.metashare.client;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Sequence order selects the next deliverable packet; arrival order limits the
 * age of a hole. Filling successive holes out of order must never restart the
 * deadline of a gap already known to the receiver. Access: receive thread only. */
final class VideoReorder<T> {
    static final int MAX = 512;
    private static final long LIMIT_NS = VideoFeedback.REPAIR_MS * 1_000_000L;
    private final TreeMap<Long, T> bySequence = new TreeMap<>();
    private final LinkedHashMap<Long, Long> byArrival = new LinkedHashMap<>();

    boolean contains(long seq) { return !bySequence.isEmpty() && bySequence.containsKey(seq); }
    boolean empty() { return bySequence.isEmpty(); }
    void put(long seq, T data, long nowNs) {
        if (bySequence.putIfAbsent(seq, data) == null) byArrival.put(seq, nowNs);
    }
    private long remaining(long nowNs) {
        return LIMIT_NS - (nowNs - byArrival.entrySet().iterator().next().getValue());
    }
    boolean expired(long nowNs) { return !empty() && remaining(nowNs) <= 0; }
    Map.Entry<Long,T> poll(long next, long nowNs) {
        if (empty()) return null;
        if (next >= 0 && bySequence.firstKey() != next &&
                bySequence.size() <= MAX && remaining(nowNs) > 0) return null;
        Map.Entry<Long,T> entry = bySequence.pollFirstEntry();
        byArrival.remove(entry.getKey());
        return entry;
    }
    // Socket timeout is a scheduling hint. Android may wake later; no new
    // deadline is introduced when it does, and no wait is added in order.
    int timeoutMs(long nowNs) {
        if (empty()) return 10;
        return (int)Math.max(1L, Math.min(10L, (remaining(nowNs) + 999_999L) / 1_000_000L));
    }
}
