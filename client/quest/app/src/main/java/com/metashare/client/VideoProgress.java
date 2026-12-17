package com.metashare.client;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Per-attempt liveness evidence, not a recovery policy. Each progress point is
 * a single-producer mailbox. Snapshots do not wait on the receiver, codec or
 * View threads. All ages are from one device's monotonic clock.
 */
final class VideoProgress {
    static final long UNSEEN = Long.MIN_VALUE, NOT_OBSERVABLE = Long.MAX_VALUE;
    static final int SAMPLE_MS = 250;
    static final long STALE_NS = 750_000_000L;
    private static final long HEARTBEAT_NS = 5_000_000_000L;

    enum Stage {
        PACKET, UNIT, SUBMITTED, READY, RELEASED, TEXTURE, SURFACE_CALLBACK
    }

    private static final Stage[] STAGES = Stage.values();
    private final AtomicLongArray latest = new AtomicLongArray(STAGES.length);
    // Relative sender PTS only, never the timestamp or the other device clock.
    private volatile long releasedDebtUs = UNSEEN;

    VideoProgress() {
        for (Stage stage : STAGES) latest.set(stage.ordinal(), UNSEEN);
    }

    void mark(Stage stage, long nowNs) { latest.set(stage.ordinal(), nowNs); }

    void released(long nowNs, long debtUs) {
        releasedDebtUs = debtUs >= 0 && debtUs <= 60_000_000L ? debtUs : UNSEEN;
        mark(Stage.RELEASED, nowNs);
    }

    void resetDebt() { releasedDebtUs = UNSEEN; }

    static final class Snapshot {
        final Stage firstSilent;
        final long elapsedMs, releasedDebtUs;
        private final long[] ageNs;

        Snapshot(Stage firstSilent, long elapsedMs, long releasedDebtUs, long[] ageNs) {
            this.firstSilent = firstSilent;
            this.elapsedMs = elapsedMs;
            this.releasedDebtUs = releasedDebtUs;
            this.ageNs = ageNs;
        }

        long ageMs(Stage stage) {
            long value = ageNs[stage.ordinal()];
            return value == UNSEEN || value == NOT_OBSERVABLE ? value : value / 1_000_000L;
        }

        String summary() {
            StringBuilder out = new StringBuilder("elapsed_ms=").append(elapsedMs)
                    .append(" first_silent=").append(firstSilent == null ? "-" : firstSilent)
                    .append(" released_pts_debt_us=").append(releasedDebtUs == UNSEEN ? "-" : Long.toString(releasedDebtUs));
            for (Stage stage : STAGES) {
                long age = ageMs(stage);
                out.append(' ').append(stage).append("_age_ms=").append(age == UNSEEN ? "-" :
                        age == NOT_OBSERVABLE ? "n/a" : Long.toString(age));
            }
            return out.toString();
        }
    }

    Snapshot sample(long startNs, long nowNs, long textureNs) {
        long elapsedNs = Math.max(0, nowNs - startNs);
        long[] ages = new long[STAGES.length];
        Stage firstSilent = null;
        for (Stage stage : STAGES) {
            long seen = stage == Stage.TEXTURE ? textureNs : latest.get(stage.ordinal());
            long age = seen == NOT_OBSERVABLE ? NOT_OBSERVABLE :
                    seen == UNSEEN || seen - startNs < 0 ? UNSEEN : Math.max(0, nowNs - seen);
            ages[stage.ordinal()] = age;
            // MediaCodec Surface callbacks are optional, delayed and/or batched.
            // Neither their existence nor TextureView updates measure scanout.
            if (firstSilent == null && stage != Stage.SURFACE_CALLBACK && age != NOT_OBSERVABLE &&
                    (age == UNSEEN ? elapsedNs : age) >= STALE_NS) firstSilent = stage;
        }
        long debt = ages[Stage.RELEASED.ordinal()] == UNSEEN ? UNSEEN : releasedDebtUs;
        return new Snapshot(firstSilent, elapsedNs / 1_000_000L, debt, ages);
    }

    /** Thread-confined report policy. Other workers only publish mailboxes. */
    static final class Reporter {
        private Stage previous;
        private long lastReportNs;

        Reporter(long startNs) { lastReportNs = startNs; }

        boolean due(Snapshot snapshot, long nowNs) {
            if (snapshot.firstSilent == previous && nowNs - lastReportNs < HEARTBEAT_NS) return false;
            previous = snapshot.firstSilent;
            lastReportNs = nowNs;
            return true;
        }
    }

    private static final class Timer {
        static final ScheduledThreadPoolExecutor INSTANCE = create();
        private static ScheduledThreadPoolExecutor create() {
            ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1, task -> {
                Thread thread = new Thread(task, "MetuxaProgress");
                thread.setDaemon(true);
                return thread;
            });
            timer.setRemoveOnCancelPolicy(true);
            return timer;
        }
    }

    final class Watch implements AutoCloseable {
        private final ScheduledFuture<?> task;
        private volatile boolean closed;

        Watch(LongSupplier texture, Consumer<String> report) {
            long started = System.nanoTime();
            Reporter reporter = new Reporter(started);
            task = Timer.INSTANCE.scheduleWithFixedDelay(() -> {
                if (closed) return;
                long now = System.nanoTime();
                Snapshot snapshot = sample(started, now, texture.getAsLong());
                if (reporter.due(snapshot, now) && !closed) report.accept(snapshot.summary());
            }, SAMPLE_MS, SAMPLE_MS, TimeUnit.MILLISECONDS);
        }

        @Override public void close() {
            closed = true;
            task.cancel(false);
        }
    }
}
