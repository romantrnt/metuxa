package com.metashare.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Virtual time, one panel. 12s still, 60s deterministic motion, 8s still. */
public final class VideoContinuityReplay {
    private static final long MS = 1_000_000L, SECOND = 1000 * MS;
    private static final long START = 31 * SECOND, END = 80 * SECOND;
    private static final long TERMINAL = 42 * SECOND;
    private static final long[] STAGE_OFFSETS_MS = {0, 1, 2, 6, 7, 13, 9};
    private static int checks;

    private record Event(long ns, VideoProgress.Stage stage, long debtUs) {}
    private record Result(VideoProgress.Snapshot first, int stalls, int recoveries,
                          long maxDebtUs, long terminalDebtUs, boolean oldTerminalSilent,
                          String lastOldTexture, int healthReports) {}

    private static void check(boolean condition, String description) {
        ++checks;
        if (!condition) throw new AssertionError(description);
    }

    private static Result replay(int fps, VideoProgress.Stage cutAt, long cutNs, long recoverNs,
                                 boolean hide, boolean omitSurfaceCallback, boolean drift) {
        List<Event> events = new ArrayList<>();
        for (long frame = 0; frame * SECOND / fps < END; frame++) {
            long sourceNs = frame * SECOND / fps;
            long driftNs = drift ? Math.max(0, sourceNs - 22 * SECOND) / 80 : 0;
            for (VideoProgress.Stage stage : VideoProgress.Stage.values()) {
                if (omitSurfaceCallback && stage == VideoProgress.Stage.SURFACE_CALLBACK) continue;
                long ns = sourceNs + STAGE_OFFSETS_MS[stage.ordinal()] * MS +
                        (stage.ordinal() >= VideoProgress.Stage.READY.ordinal() ? driftNs : 0);
                if (cutAt != null && stage.ordinal() >= cutAt.ordinal() &&
                        !(stage == VideoProgress.Stage.SURFACE_CALLBACK &&
                                cutAt == VideoProgress.Stage.TEXTURE) &&
                        ns >= cutNs && ns < recoverNs) continue;
                events.add(new Event(ns, stage, driftNs / 1000));
            }
        }
        events.sort(Comparator.comparingLong(Event::ns));
        VideoProgress progress = new VideoProgress();
        VideoProgress.Reporter reporter = new VideoProgress.Reporter(START);
        StreamTimings.Cadence oldTexture = new StreamTimings.Cadence();
        StreamTimings oldDecoder = new StreamTimings();
        int index = 0, stalls = 0, recoveries = 0, healthReports = 0, oldReports = 0;
        long texture = hide ? VideoProgress.NOT_OBSERVABLE : VideoProgress.UNSEEN;
        long peakDebt = 0, tailDebt = 0;
        int oldReportsAtCut = -1;
        String oldTextureAtCut = null;
        VideoProgress.Stage last = null;
        VideoProgress.Snapshot first = null;
        for (long now = 0; now <= END; now += VideoProgress.SAMPLE_MS * MS) {
            while (index < events.size() && events.get(index).ns() <= now) {
                Event e = events.get(index++);
                long t = START + e.ns();
                if (e.stage() == VideoProgress.Stage.TEXTURE) {
                    if (!hide) {
                        texture = t;
                        oldTexture.record(t);
                    }
                } else if (e.stage() == VideoProgress.Stage.RELEASED) {
                    progress.released(t, e.debtUs());
                } else {
                    progress.mark(e.stage(), t);
                    if (e.stage() == VideoProgress.Stage.SUBMITTED && oldDecoder.due(t)) ++oldReports;
                }
            }
            if (now == cutNs) {
                oldTextureAtCut = oldTexture.summary();
                oldReportsAtCut = oldReports;
            }
            VideoProgress.Snapshot observed = progress.sample(START, START + now, texture);
            if (observed.firstSilent != last) {
                if (observed.firstSilent == null) recoveries++;
                else {
                    stalls++;
                    if (first == null) first = observed;
                }
                last = observed.firstSilent;
            }
            if (reporter.due(observed, START + now) && observed.firstSilent == null) healthReports++;
            peakDebt = Math.max(peakDebt, observed.releasedDebtUs);
            tailDebt = observed.releasedDebtUs;
        }
        return new Result(first, stalls, recoveries, peakDebt, tailDebt,
                oldReportsAtCut == oldReports && oldTexture.summary().equals(oldTextureAtCut),
                oldTexture.summary(), healthReports);
    }

    private static void terminal(VideoProgress.Stage stage) {
        Result r = replay(72, stage, TERMINAL, Long.MAX_VALUE, false, false, false);
        check(r.first != null && r.first.firstSilent == stage, "Detect first silent stage " + stage);
        check(r.first.elapsedMs >= (TERMINAL / MS) + 500 &&
                r.first.elapsedMs <= (TERMINAL / MS) + 1000, "Bound terminal detection at " + stage);
        check(r.stalls == 1 && r.recoveries == 0, "Terminal does not require next event " + stage);
        if (stage == VideoProgress.Stage.PACKET) {
            check(r.oldTerminalSilent && r.lastOldTexture.contains("over50ms=0"),
                    "Stable event-conditioned reporters remain silent with no completed long interval");
        }
        System.out.println("terminal " + r.first.summary());
    }

    public static void main(String[] args) {
        Result normal = replay(72, null, 0, 0, false, false, false);
        check(normal.stalls == 0 && normal.healthReports == 16, "Normal phases stay flowing");
        Result low = replay(15, null, 0, 0, false, false, false);
        check(low.stalls == 0 && !low.lastOldTexture.contains("over50ms=0"),
                "Even a regular 15fps control has completed intervals over 50 ms, not a terminal gap");
        check(replay(2, null, 0, 0, false, false, false).stalls == 0,
                "Regular 2fps synthetic stress control is not called stalled");
        check(replay(72, null, 0, 0, false, true, false).stalls == 0,
                "Optional Surface callbacks may be absent");
        check(replay(72, null, 0, 0, true, false, false).stalls == 0,
                "Hidden/ineligible Texture does not become a false stall");
        for (VideoProgress.Stage s : VideoProgress.Stage.values()) {
            if (s != VideoProgress.Stage.SURFACE_CALLBACK) terminal(s);
        }
        Result brief = replay(72, VideoProgress.Stage.PACKET, TERMINAL,
                TERMINAL + 200 * MS, false, false, false);
        check(brief.stalls == 0 && !brief.lastOldTexture.contains("over50ms=0"),
                "Completed short freeze stays in cadence, not ongoing-silence count");
        Result recovered = replay(72, VideoProgress.Stage.PACKET, TERMINAL,
                TERMINAL + 1200 * MS, false, false, false);
        check(recovered.stalls == 1 && recovered.recoveries == 1, "A real gap can later recover");
        Result debt = replay(72, null, 0, 0, false, false, true);
        check(debt.stalls == 0 && debt.maxDebtUs > 700_000 && debt.terminalDebtUs == debt.maxDebtUs
                && debt.lastOldTexture.contains("over50ms=0"), "Growing PTS debt is not a freeze");
        System.out.println("regular-low " + low.lastOldTexture + " terminal=0");
        System.out.println("bounded-200ms " + brief.lastOldTexture + " terminal=0");
        System.out.println("growing-debt peak_us=" + debt.maxDebtUs + " " + debt.lastOldTexture + " terminal=0");
        VideoProgress reset = new VideoProgress();
        reset.mark(VideoProgress.Stage.PACKET, START - 1);
        reset.released(START + 1, 50_000);
        reset.resetDebt();
        VideoProgress.Snapshot isolated = reset.sample(START, START + MS, VideoProgress.NOT_OBSERVABLE);
        check(isolated.ageMs(VideoProgress.Stage.PACKET) == VideoProgress.UNSEEN &&
                isolated.ageMs(VideoProgress.Stage.TEXTURE) == VideoProgress.NOT_OBSERVABLE &&
                isolated.releasedDebtUs == VideoProgress.UNSEEN,
                "Reset and prior attempt ages are not reused");
        System.out.println("Video continuity replay passed: " + checks + " assertions");
    }
}
