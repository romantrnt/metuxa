package com.metashare.client;

import java.util.Arrays;

/** Per-instance, single-owner rolling timings. Never retains media, endpoints,
 * input values, keyboard data or absolute wall-clock timestamps. */
final class StreamTimings {
    static final class Window {
        private final long[] us = new long[128];
        private int next, count;
        void addNs(long ns) {
            if (ns < 0 || ns > 60_000_000_000L) return;
            us[next] = ns / 1000;
            next = (next + 1) % us.length;
            count = Math.min(count + 1, us.length);
        }
        private long rank(long[] copy, int percentile) {
            return copy[(count * percentile + 99) / 100 - 1];
        }
        String summary() {
            if (count == 0) return "-";
            long[] copy = Arrays.copyOf(us, count);
            Arrays.sort(copy);
            return rank(copy, 50) + "/" + rank(copy, 95) + "/" + rank(copy, 99) +
                    "(n=" + count + ")";
        }
    }

    // The output callback is not a render event. Keep the target and the
    // OnFrameRenderedListener timestamp distinct. A surface render timestamp
    // is not a measurement of the headset's optical scanout.
    private static final class Frame {
        long pts, submittedNs, decodedNs;
        boolean active, decoded;
    }
    private final Frame[] pending = new Frame[64];
    private final Window waiting = new Window(), decoding = new Window();
    private final Window scheduled = new Window(), surface = new Window();
    private int next;
    private long lastNs, evicted, stale;
    StreamTimings() {
        for (int i = 0; i < pending.length; i++) pending[i] = new Frame();
    }
    void submit(long pts, long queuedNs, long submittedNs) {
        Frame f = pending[next];
        next = (next + 1) % pending.length;
        if (f.active) evicted++;
        f.pts = pts;
        f.submittedNs = submittedNs;
        f.active = true;
        f.decoded = false;
        waiting.addNs(submittedNs - queuedNs);
    }
    void output(long pts, long nowNs, long targetNs, boolean dropped) {
        if (dropped) stale++;
        for (Frame f : pending) {
            if (f.active && !f.decoded && f.pts == pts) {
                decoding.addNs(nowNs - f.submittedNs);
                if (dropped) { f.active = false; return; }
                scheduled.addNs(targetNs - nowNs);
                f.decodedNs = nowNs;
                f.decoded = true;
                return;
            }
        }
    }
    void rendered(long pts, long renderedNs) {
        for (Frame f : pending) {
            if (f.active && f.decoded && f.pts == pts) {
                surface.addNs(renderedNs - f.decodedNs);
                f.active = false;
                return;
            }
        }
    }
    void clearPending() {
        for (Frame f : pending) f.active = false;
    }
    boolean due(long nowNs) {
        if (lastNs == 0) lastNs = nowNs;
        if (nowNs - lastNs < 2_000_000_000L) return false;
        lastNs = nowNs;
        return true;
    }
    String summary() {
        return "p50/95/99_us decoder_queue=" + waiting.summary() + " codec=" + decoding.summary()
                + " scheduled=" + scheduled.summary() + " to_surface=" + surface.summary()
                + " stale=" + stale + " unmatched=" + evicted;
    }
}
