package com.metashare.client;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * Video RTP feedback, owned by the receiver thread. No packet contents retained.
 * Never delay a NACK to decide whether a gap was caused by loss or reordering.
 * MXG1 authenticates a strictly increasing *send* counter; a retransmission uses
 * a new counter. A missing original therefore has a smaller counter than the
 * packet exposing its gap. An old packet outside the repair deadline is late,
 * even if a valid retransmission eventually arrives.
 */
final class VideoFeedback {
    static final int EXTENSION = 0x4d585131;  // MXQ1
    static final int MAX_GAP = 256;
    static final long REPAIR_MS = 30;
    private static final long WINDOW_NS = REPAIR_MS * 1_000_000L;
    private static final int CAPACITY = 2048;  // same bound as MXG1 replay window
    private final Gap[] missing = new Gap[CAPACITY];
    private final ArrayDeque<Gap> deadlines = new ArrayDeque<>();
    private long direct, reordered, repaired, expired;
    private long previousArrivalNs, previousTimestamp;
    private boolean haveArrival;
    private double jitter;
    private final StreamTimings.Window nackRtx = new StreamTimings.Window();
    private final StreamTimings.Window nackOriginal = new StreamTimings.Window();
    private long latePackets, lateRepairs;
    private final StreamTimings.Window nackLateRtx = new StreamTimings.Window();
    private final long[] lateNackNs = new long[CAPACITY];
    private final long[] lateSeq = new long[CAPACITY];
    private final long[] lateFence = new long[CAPACITY];
    String timing() {
        return "p50/95/99_us nack_to_rtx=" + nackRtx.summary() +
                " nack_to_original=" + nackOriginal.summary() +
                " nack_to_late_rtx=" + nackLateRtx.summary() +
                " late=" + latePackets + " late_rtx=" + lateRepairs;
    }
    private int lastSr;
    private long lastSrNs;

    private static final class Gap {
        final long seq, fence, deadline;
        boolean original, repair;
        long nackNs;
        Gap(long seq, long fence, long nowNs) {
            this.seq = seq;
            this.fence = fence;
            deadline = nowNs + WINDOW_NS;
        }
    }

    private void settle(Gap gap) {
        int index = (int)gap.seq & (CAPACITY - 1);
        if (missing[index] == gap) missing[index] = null;
        if (gap.original) reordered++;
        else if (gap.repair) repaired++;
        else {
            expired++;
            lateSeq[index] = gap.seq;
            lateFence[index] = gap.fence;
            lateNackNs[index] = gap.nackNs;
        }
    }

    private void expire(long nowNs) {
        while (!deadlines.isEmpty() && nowNs - deadlines.peekFirst().deadline >= 0)
            settle(deadlines.removeFirst());
    }

    void sentNack(long from, long end, long nowNs) {
        for (long seq = from; seq < end; seq++) {
            Gap g = missing[(int)seq & (CAPACITY - 1)];
            if (g != null && g.seq == seq && g.nackNs == 0) g.nackNs = nowNs;
        }
    }

    // ext and previousHigh are unwrapped RTP sequence numbers. MXG1 counters
    // are read only after authentication (never from untrusted datagrams).
    void observe(long ext, long previousHigh, long counter, long timestamp, long nowNs) {
        expire(nowNs);
        if (haveArrival) {
            double deltaTicks = (nowNs - previousArrivalNs) * 0.00009; // video: 90 kHz
            // Narrow only the delta, not the timestamp: RTP clock wraps at 2^32.
            double d = deltaTicks - (int)(timestamp - previousTimestamp);
            jitter += (Math.abs(d) - jitter) / 16.0;
        }
        haveArrival = true;
        previousArrivalNs = nowNs;
        previousTimestamp = timestamp;
        if (ext <= previousHigh) {
            Gap g = missing[(int)ext & (CAPACITY - 1)];
            if (g != null && g.seq == ext) {
                if (counter < g.fence) {
                    if (!g.original && g.nackNs != 0) nackOriginal.addNs(nowNs - g.nackNs);
                    g.original = true;
                } else {
                    if (!g.repair && g.nackNs != 0) nackRtx.addNs(nowNs - g.nackNs);
                    g.repair = true;
                }
            } else {
                int index = (int)ext & (CAPACITY - 1);
                if (lateFence[index] != 0 && lateSeq[index] == ext) {
                    latePackets++;
                    if (counter > lateFence[index]) {
                        lateRepairs++;
                        if (lateNackNs[index] != 0)
                            nackLateRtx.addNs(nowNs - lateNackNs[index]);
                    }
                    lateFence[index] = 0;
                }
            }
            return;
        }
        direct++;
        if (previousHigh < 0 || ext == previousHigh + 1) return;
        long gap = ext - previousHigh - 1;
        // Mirror the depacketizer: huge gaps trigger resync, not NACK.
        if (gap > MAX_GAP) { expired += gap; return; }
        for (long seq = previousHigh + 1; seq < ext; seq++) {
            int index = (int)seq & (CAPACITY - 1);
            // At capacity, retire the oldest slots. Do not widen the MXG1 replay window.
            while (missing[index] != null || deadlines.size() >= CAPACITY)
                settle(deadlines.removeFirst());
            Gap g = new Gap(seq, counter, nowNs);
            missing[index] = g;
            deadlines.addLast(g);
        }
    }

    boolean senderReport(byte[] packet, int videoSsrc, long nowNs) {
        if (packet.length != 28 || packet[0] != (byte)0x80 || packet[1] != (byte)200 ||
                packet[2] != 0 || packet[3] != 6) return false;
        ByteBuffer sr = ByteBuffer.wrap(packet);
        if (sr.getInt(4) != videoSsrc) return false;
        lastSr = sr.getInt(10); // middle 32 bits of the NTP timestamp
        lastSrNs = nowNs;
        return true;
    }

    // RFC 3550 section 6.4.1, followed only when negotiated by a profile extension.
    void fill(byte[] rr, long nowNs) {
        if (rr.length != 32 && rr.length != 52)
            throw new IllegalArgumentException("Unexpected video receiver report length");
        expire(nowNs);
        long age = nowNs - lastSrNs;
        boolean fresh = lastSr != 0 && age >= 0 && age < 5_000_000_000L;
        ByteBuffer out = ByteBuffer.wrap(rr);
        out.putShort(2, (short)(rr.length / 4 - 1));
        out.putInt(20, (int)Math.min(Integer.MAX_VALUE, jitter));
        out.putInt(24, fresh ? lastSr : 0);
        out.putInt(28, fresh ? (int)(age * 65536L / 1_000_000_000L) : 0);
        if (rr.length == 52) {
            out.putInt(32, EXTENSION);
            out.putInt(36, (int)(direct + reordered + repaired + expired));
            out.putInt(40, (int)reordered);
            out.putInt(44, (int)repaired);
            out.putInt(48, (int)expired);
        }
        direct = reordered = repaired = expired = 0;
    }
}
