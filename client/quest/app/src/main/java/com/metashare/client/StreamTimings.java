package com.metashare.client;

import java.util.Arrays;

/** Per-instance, single-owner rolling timings. Never retains media, endpoints,
 * input values, keyboard data or absolute wall-clock timestamps. */
final class StreamTimings {
    /** One per connection attempt. Independent event offsets, not a sum:
     * authenticated RTP may arrive before the TCP START acknowledgement.
     * No identifier, address, absolute timestamp, payload or PTS is exported. */
    static final class Startup {
        enum Path { LAN, USB, VPN, OTHER }
        enum Event { RESOLVE, CONNECT, TLS, HELLO, READY, START, VIDEO, UNIT, OUTPUT, SURFACE }
        private final long originNs;
        private final Path route;
        private final long[] offsetsUs = new long[Event.values().length];
        private boolean reported;

        Startup(Path route, long originNs) {
            this.route = route;
            this.originNs = originNs;
            Arrays.fill(offsetsUs, -1);
        }

        synchronized void mark(Event event, long timeNs) {
            long elapsedNs = timeNs - originNs;
            if (reported || elapsedNs < 0 || offsetsUs[event.ordinal()] >= 0) return;
            offsetsUs[event.ordinal()] = elapsedNs / 1000;
        }

        synchronized String report(boolean closing) {
            if (reported || (!closing && (offsetsUs[Event.START.ordinal()] < 0 ||
                    offsetsUs[Event.SURFACE.ordinal()] < 0))) return null;
            reported = true;
            StringBuilder out = new StringBuilder("join_us path=").append(route);
            for (Event tag : Event.values()) {
                long value = offsetsUs[tag.ordinal()];
                out.append(' ').append(tag).append('=');
                if (value >= 0) out.append(value);
                else out.append('-');
            }
            return out.toString();
        }
    }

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

    // A percentile over delivered frames can be excellent during a complete
    // freeze. Keep lifetime event/long-gap counts and the worst gap as well as
    // a rate over the last 128 intervals. No media identifiers or wall clocks.
    static final class Cadence {
        private final long[] intervals = new long[128];
        private long lastNs, totalNs, seen, worstNs, longGaps;
        void record(long nowNs) {
            if (seen != 0) {
                long gap = nowNs - lastNs;
                if (gap <= 0) return; // batched or delayed surface notification
                int slot = (int)((seen - 1) % intervals.length);
                totalNs += gap - intervals[slot];
                intervals[slot] = gap;
                worstNs = Math.max(worstNs, gap);
                if (gap > 50_000_000L) longGaps++;
            }
            seen++;
            lastNs = nowNs;
        }
        String summary() {
            long tenths = totalNs <= 0 ? 0 :
                    (Math.min(seen - 1, intervals.length) * 10_000_000_000L + totalNs / 2) / totalNs;
            return seen + "@" + tenths / 10 + "." + tenths % 10 + "Hz,max_gap_us=" +
                    worstNs / 1000 + ",over50ms=" + longGaps;
        }
    }
    private final Cadence ready = new Cadence(), releases = new Cadence(), presented = new Cadence();
    private final Window handoff = new Window();
    private long behind, superseded, outOfOrder;
    void decoded(long nowNs, boolean lagging) {
        ready.record(nowNs);
        if (lagging) behind++;
    }
    void replaced() { superseded++; }
    void nonForward() { outOfOrder++; }
    void released(long nowNs, long decodedNs) {
        releases.record(nowNs);
        handoff.addNs(nowNs - decodedNs);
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
    boolean rendered(long pts, long renderedNs) {
        for (Frame f : pending) {
            if (f.active && f.decoded && f.pts == pts) {
                if (renderedNs - f.decodedNs < 0) return false;
                surface.addNs(renderedNs - f.decodedNs);
                presented.record(renderedNs);
                f.active = false;
                return true;
            }
        }
        return false;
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
                + " handoff=" + handoff.summary() + " stale=" + stale + " unmatched=" + evicted
                + " behind=" + behind + " superseded=" + superseded + " non_forward=" + outOfOrder
                + " ready=" + ready.summary() + " released=" + releases.summary()
                + " surface=" + presented.summary();
    }
}
