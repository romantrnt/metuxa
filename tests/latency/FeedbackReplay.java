package com.metashare.client;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HexFormat;

public final class FeedbackReplay {
    private static int checks;
    private static final long MS = 1_000_000;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("check " + checks);
        checks++;
    }
    private static ByteBuffer report(VideoFeedback feedback, long now) {
        byte[] out = new byte[52];
        feedback.fill(out, now);
        return ByteBuffer.wrap(out);
    }
    private static void replay(String label, int burst, int reorderMs, int rttMs, int missingMs,
                               boolean originals, boolean repairs) {
        VideoFeedback f = new VideoFeedback();
        // 50 groups of 20 packets; each has the same holes in sender order.
        // The send counter deliberately jumps over audio/SR records.
        long base = 65520;
        long high = -1;
        int requests = 0;
        long[] repairUs = new long[1000];
        int observations = 0;
        for (int b = 0; b < 50; b++) {
            long now = (b * 200L + 1) * MS;
            long seq = base + b * 20L;
            long ctr = 1 + 100 * b;
            long ts = (0xfffffff0L + b * 18_000L) & 0xffffffffL;
            f.observe(seq, high, ctr, ts, now);
            high = seq;
            // No reorder grace is introduced before requesting recovery.
            long nackNs = now + MS;
            for (int i = burst + 1; i < 20; i++) {
                if (seq + i > high + 1) requests += (int)(seq + i - high - 1);
                f.observe(seq + i, high, ctr + i * 2L, ts, nackNs);
                high = seq + i;
            }
            f.sentNack(seq + 1, seq + 1 + burst, nackNs);
            int rtt = rttMs + (b % 5) * missingMs;
            for (int which = 0; which < 2; which++) {
                boolean original = (which == 0) == (reorderMs <= rtt);
                if (!(original ? originals : repairs)) continue;
                long at = nackNs + MS * (original ? reorderMs : rtt);
                for (int i = 1; i <= burst; i++) {
                    f.observe(seq + i, high, original ? ctr + i * 2L : ctr + 50 + i, ts, at);
                    if (!original && !originals && at - nackNs < 30 * MS)
                        repairUs[observations++] = (at - nackNs) / 1000;
                }
            }
        }
        ByteBuffer out = report(f, 10_080 * MS);
        check(out.getInt(32) == VideoFeedback.EXTENSION && out.getInt(36) == 1000);
        check(out.getInt(40) == (originals && reorderMs < 30 ? requests : 0));
        check(out.getInt(44) == observations);
        check(out.getInt(48) == requests - out.getInt(40) - out.getInt(44));
        Arrays.sort(repairUs, 0, observations);
        String pct = observations == 0 ? "-" :
            repairUs[(observations - 1) / 2] + "/" +
            repairUs[(observations * 95 - 1) / 100] + "/" + repairUs[(observations * 99 - 1) / 100];
        if (label.equals("lossJitter")) {
            check(f.timing().contains("nack_to_rtx=24000/28000/28000(n=60)"));
            check(f.timing().contains("nack_to_late_rtx=32000/36000/36000(n=40)"));
        } else if (label.equals("late100ms")) {
            check(f.timing().contains("nack_to_rtx=- "));
            check(f.timing().contains("nack_to_late_rtx=120000/140000/140000(n=50)"));
        }
        System.err.println(label + " " + f.timing());
        System.out.println(label + " " + requests + " " + pct + " " +
                HexFormat.of().formatHex(out.array(), 8, 52));
        check(report(f, 11_000 * MS).getInt(36) == 0);
    }
    public static void main(String[] args) {
        replay("clean", 0, 0, 3, 0, true, false);
        replay("reorder1", 1, 1, 3, 1, true, true);
        replay("reorderBurst", 4, 10, 17, 1, true, true);
        replay("reorderAfterRTX", 1, 20, 3, 1, true, true);
        replay("loss", 1, 0, 3, 1, false, true);
        replay("lossBurst", 4, 0, 8, 3, false, true);
        replay("lossJitter", 2, 0, 20, 4, false, true);
        replay("late100ms", 1, 0, 100, 10, false, true);
        replay("noRTX", 1, 0, 0, 0, false, false);
        VideoFeedback f = new VideoFeedback();
        f.observe(65535, -1, 0xfffffffeL, 0xffffffffL - 899, 100 * MS);
        f.observe(65536, 65535, 0xffffffffL, 0, 110 * MS);
        check(report(f, 120 * MS).getInt(20) == 0);
        // One lost packet straddles the report boundary; reordering is not
        // permanent loss and no pending slot is counted twice.
        f.observe(65538, 65536, 7, 1800, 150 * MS);
        check(report(f, 151 * MS).getInt(36) == 1);
        f.observe(65537, 65538, 4, 900, 159 * MS);
        ByteBuffer crossing = report(f, 190 * MS);
        check(crossing.getInt(36) == 1 && crossing.getInt(40) == 1);
        // SR echo needs the right authenticated video SSRC and a recent SR.
        byte[] sr = new byte[28];
        ByteBuffer.wrap(sr).putInt(0x80c80006).putInt(55).putLong(0x1122334455667788L);
        check(!f.senderReport(sr, 77, 200 * MS));
        check(!f.senderReport(new byte[12], 55, 200 * MS));
        check(f.senderReport(sr, 55, 200 * MS));
        ByteBuffer got = report(f, 450 * MS);
        check(got.getInt(24) == 0x33445566 && got.getInt(28) == 16384);
        check(report(f, 5500 * MS).getInt(24) == 0);
        byte[] legacy = new byte[32];
        f.fill(legacy, 5600 * MS);
        check(legacy[3] == 7);
        // Huge gap, replay-window pressure, expired reorder, independent restart.
        VideoFeedback storm = new VideoFeedback();
        storm.observe(0,-1,1,0,0);
        long end = 0;
        for (int i=1; i<=100; i++) {
            storm.observe(end+257,end,1 + 257L*i,i,100*i);
            end += 257;
        }
        storm.observe(end+301,end,1+end+301,0,11*MS);
        ByteBuffer totals = report(storm, 80*MS);
        check(totals.getInt(36) == end+302 && totals.getInt(48) == 25_900);
        check(report(new VideoFeedback(), 100*MS).getInt(36) == 0);
        VideoReorder<Integer> queue = new VideoReorder<>();
        queue.put(5, 50, 10*MS);
        queue.put(4, 40, 20*MS);
        queue.put(3, 30, 32*MS);
        queue.put(2, 20, 39*MS);
        queue.put(2, 2000, 39*MS); // duplicate cannot extend deadline or replace first
        check(queue.poll(1,39*MS) == null && queue.timeoutMs(39*MS) == 1);
        check(queue.poll(1,40*MS).getValue() == 20); // 30ms from 5, not 30ms from 2
        for (int i=3;i<=5;i++) check(queue.poll(i,40*MS).getValue() == i*10);
        check(queue.empty() && queue.timeoutMs(41*MS) == 10);
        queue.put(2, 2, 80*MS);
        queue.put(4, 4, 88*MS);
        check(queue.poll(2,89*MS).getValue() == 2);
        check(queue.poll(3,110*MS) == null && queue.timeoutMs(110*MS)==8);
        check(queue.poll(3,118*MS).getValue()==4);
        for (int i=0;i<=VideoReorder.MAX;i++) queue.put(10+i, i, 200*MS);
        check(queue.poll(6,201*MS).getValue()==0);
        StreamTimings.Cadence cadence = new StreamTimings.Cadence();
        long stamp = Long.MAX_VALUE - 2 * MS;
        cadence.record(stamp);
        cadence.record(stamp); // duplicate callbacks must not inflate cadence
        cadence.record(stamp - MS);
        cadence.record(stamp += 40_000 * MS);
        for (int i = 0; i < 128; i++) cadence.record(stamp += 13_889_000L);
        check(cadence.summary().equals("130@72.0Hz,max_gap_us=40000000,over50ms=1"));
        StreamTimings t = new StreamTimings();
        t.submit(8, 2*MS, 4*MS);
        t.decoded(5*MS, true);
        t.released(6*MS, 5*MS);
        t.replaced();
        t.nonForward();
        t.output(8, 5*MS, 13*MS, false);
        check(!t.rendered(8, 4*MS));
        check(t.rendered(8, 16*MS));
        check(!t.rendered(8, 17*MS));
        check(t.summary().contains("handoff=1000/1000/1000(n=1)"));
        check(t.summary().contains("behind=1 superseded=1 non_forward=1"));
        check(t.summary().contains("surface=1@"));
        check(t.summary().contains("decoder_queue=2000/2000/2000(n=1)"));
        check(t.summary().contains("codec=1000/1000/1000(n=1)"));
        check(t.summary().contains("scheduled=8000/8000/8000(n=1)"));
        check(t.summary().contains("to_surface=11000/11000/11000(n=1)"));
        t.submit(9, 4*MS, 5*MS);
        t.clearPending();
        t.output(9, 10*MS, 11*MS, false);
        check(!t.rendered(9, 15*MS));
        // Independent timestamps, including a media arrival before the TCP
        // reply and a Surface event delivered in a delayed callback batch.
        for (StreamTimings.Startup.Path path : StreamTimings.Startup.Path.values()) {
            long base = Long.MAX_VALUE - 2 * MS;
            var join = new StreamTimings.Startup(path,base);
            join.mark(StreamTimings.Startup.Event.RESOLVE,base - 4*MS);
            join.mark(StreamTimings.Startup.Event.CONNECT,base + 3*MS);
            join.mark(StreamTimings.Startup.Event.TLS,base + 4*MS);
            join.mark(StreamTimings.Startup.Event.HELLO,base + 5*MS);
            join.mark(StreamTimings.Startup.Event.READY,base + 6*MS);
            join.mark(StreamTimings.Startup.Event.VIDEO,base + 7*MS);
            join.mark(StreamTimings.Startup.Event.VIDEO,base + 11*MS);
            join.mark(StreamTimings.Startup.Event.UNIT,base + 8*MS);
            join.mark(StreamTimings.Startup.Event.OUTPUT,base + 9*MS);
            join.mark(StreamTimings.Startup.Event.SURFACE,base + 10*MS);
            check(join.report(false) == null);
            join.mark(StreamTimings.Startup.Event.START,base + 12*MS);
            check(("join_us path=" + path + " RESOLVE=- CONNECT=3000 TLS=4000 HELLO=5000 " +
                   "READY=6000 START=12000 VIDEO=7000 UNIT=8000 OUTPUT=9000 SURFACE=10000")
                   .equals(join.report(false)));
            check(join.report(true) == null);
            var early = new StreamTimings.Startup(path,base);
            early.mark(StreamTimings.Startup.Event.START,base + MS);
            check(early.report(false) == null);
            check(early.report(true).endsWith("START=1000 VIDEO=- UNIT=- OUTPUT=- SURFACE=-"));
            early.mark(StreamTimings.Startup.Event.SURFACE,base + 8*MS);
            check(early.report(true) == null);
        }
        check(t.summary().contains("to_surface=11000/11000/11000(n=1)"));
        System.err.println("Java timing & network classification: " + checks + " checks");
    }
}
