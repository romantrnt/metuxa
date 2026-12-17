package com.metashare.client;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Hardware H.265/H.264 decoder backed by {@link MediaCodec} in async mode.
 * Accepts Annex B access units (start codes + NALs, parameter sets in-band) and
 * renders decoded frames directly to the supplied {@link Surface}.
 *
 * <p>Input buffers are recycled asynchronously. {@link #feed} queues complete
 * frames within a time and memory bound; codec callbacks submit them as soon
 * as an input buffer is available.
 */
public final class VideoDecoder {

    private static final String TAG = "VideoDecoder";
    private final StreamTimings timings = new StreamTimings();
    private final VideoProgress progress;

    public VideoDecoder() { this(null); }
    VideoDecoder(VideoProgress progress) { this.progress = progress; }

    public interface Listener {
        void onFirstFrameSubmitted();
        default void onFirstSurfaceFrame(long renderedNs) {}
        void onFrameResolutionChanged(int width, int height);
    }

    /** Asks the transport to make the streamer emit a fresh keyframe (PLI). */
    public interface KeyframeRequester {
        void request();
    }

    private static final long INPUT_BUDGET_MS = 40;
    private static final int MAX_PENDING_FRAMES = 4;
    private static final int MAX_PENDING_BYTES = 4 * 1024 * 1024;
    private final Object inputLock = new Object();
    private final ArrayDeque<PendingFrame> pendingInputs = new ArrayDeque<>();
    private final Runnable drainInputsTask = this::runPostedInputDrain;
    private final Runnable expireInputsTask = this::drainPendingInputs;
    // Guarded by inputLock. A later RTP frame must not move a queued wake
    // behind codec work that arrived after the oldest frame.
    private boolean inputDrainPosted;
    private int pendingBytes;
    // A queued IDR opens the dependency chain; any dropped input closes it.
    private boolean inputChainReady;

    private static final class PendingFrame {
        final byte[] data;
        final long ptsUsec;
        final boolean keyframe;
        final long queuedMs = SystemClock.uptimeMillis();
        final long queuedNs = System.nanoTime();
        PendingFrame(byte[] data, long ptsUsec, boolean keyframe) {
            this.data = data;
            this.ptsUsec = ptsUsec;
            this.keyframe = keyframe;
        }
    }

    // Client-side playout (dejitter) cushion. Decoded output used to be released
    // ASAP, so any arrival/decode timing variance — which Mutter's damage-driven
    // virtual monitors have in abundance — showed straight through as judder even
    // though the streamer stamps a perfectly even PTS. Instead of releasing
    // immediately we schedule each frame for a wall-clock render time derived
    // from its PTS, holding this much lead so early/late arrivals are absorbed.
    // MediaCodec/SurfaceFlinger composites the held buffer at the requested
    // vsync, so this costs no extra thread. But a future render time keeps the
    // output buffer parked in the surface's BufferQueue until then, and that
    // queue is only a few deep and shared by all three HEVC decoders on the
    // Quest — hold ~2.4 frames (40ms@60fps) and the queue exhausts, the codec
    // can't dequeue output, stops draining input, and feed() drops incoming
    // (reference!) frames → artifacts. So keep the lead well under one frame:
    // enough to nudge a frame off "right now" onto the next vsync, not enough
    // to park buffers. Larger = more jitter absorbed but more latency AND more
    // starvation risk on the shared decoder.
    private static final long LEAD_MS = 8;
    // Bound future holding even when a stalled decoder emits a burst.
    private static final long MAX_LEAD_MS = 16;
    private static final long COALESCE_LAG_US = 50_000;
    private volatile long latestQueuedPtsUsec = Long.MIN_VALUE;

    // Once behind, coalesce outputs already waiting on the callback looper.
    // An *input* queued ahead of us is not evidence of a fresher *output*.
    // Only one output index may be held, only until the next handler turn.
    // Never retain the platform-owned BufferInfo or extend the playout lead.
    private final Runnable presentLatest = this::presentPendingOutput;
    private int pendingOutput = -1;
    private long pendingPtsUs, pendingDecodedNs;
    private long newestDecodedPtsUs = Long.MIN_VALUE;

    // Video RTP timestamps are 32-bit 90 kHz ticks converted to microseconds by
    // RtpReceiver. Compare nearby timestamps modulo wrap; session restart and
    // codec recovery establish a new sequence, independently of the host clock.
    private static final long PERIOD_US = (1L << 32) * 1_000_000L / 90_000L;
    private static long distanceUs(long newer, long older) {
        long d = newer - older;
        if (d < -PERIOD_US / 2) return d + PERIOD_US;
        if (d > PERIOD_US / 2) return d - PERIOD_US;
        return d;
    }

    private MediaCodec codec;
    private final CodecLifecycle lifecycle = new CodecLifecycle("VideoDecoderCb");
    private volatile boolean initialized;
    private final ConcurrentLinkedQueue<Integer> freeInputs = new ConcurrentLinkedQueue<>();
    private volatile boolean firstFrameDone = false;
    private boolean firstSurfaceDone;
    private volatile boolean released = false;
    private Listener listener;
    private volatile KeyframeRequester keyframeRequester;

    // Diagnostics: count client-side frame drops (no free input buffer) and how
    // many of those were inter frames, logged ~1 Hz. A non-zero inter-drop rate
    // with 0% network loss explains a "rewinding" picture: dropping a P-frame
    // orphans every P-frame after it until the next keyframe.
    private long diagDrops = 0;
    private long diagInterDrops = 0;
    private long diagFed = 0;
    private long diagLastLogMs = 0;

    // Saved configuration so we can rebuild the codec if it hits a fatal error
    // (see onError → recover()). `surface` is volatile because setSurface()
    // updates it from the UI thread while the codec callbacks read it on cbHandler.
    private volatile Surface surface;
    private String mime;
    private int width;
    private int height;
    private Handler cbHandler;
    private volatile boolean recovering = false;

    // Self-heal a wedged codec. A codec can stop delivering input buffers for
    // good — it errored while the surface was momentarily invalid (so recover()
    // had to defer), or a shared hardware instance stalled. Nothing re-inits us
    // mid-session, so without this the decoder drops every keyframe for lack of a
    // buffer, the input gate never clears, and it PLI-loops on a frozen picture
    // forever. Two signals drive recovery: consecutive keyframes we could not
    // queue (codec isn't recycling buffers), and a deferred recover() waiting for
    // the surface to come back.
    private int keyframeDropStreak = 0;
    private static final int WEDGE_RESET_AFTER_KEYFRAME_DROPS = 2;
    private int recoverRetries = 0;
    private static final int RECOVER_MAX_RETRIES = 50;  // ~10s at 200ms
    private static final long RECOVER_RETRY_MS = 200;

    // Playout anchor mapping the sender's PTS timeline onto this device's
    // System.nanoTime() render clock (see scheduleRender). Established on the
    // first output frame and re-established on any discontinuity or codec reset.
    // Touched only from the codec callback thread (onOutputBufferAvailable and
    // recover both run on cbHandler), so no synchronization is needed.
    private boolean haveAnchor = false;
    private long anchorPtsUsec = 0;
    private long anchorRenderNs = 0;
    // The render time handed to the last frame. Every frame is scheduled at
    // strictly >= this, so frames only ever move forward on the surface — a late
    // or re-anchored frame is nudged up to the present instead of being placed
    // before the frame already queued ahead of it (which would flip the picture
    // back to an older frame: the "flicker between frames" we must never do).
    private long lastRenderNs = 0;

    public void init(Surface surface, String codecName, int width, int height,
                     Listener listener) throws Exception {
        this.listener = listener;
        this.surface = surface;
        this.width = width;
        this.height = height;
        this.haveAnchor = false;
        this.lastRenderNs = 0;
        this.latestQueuedPtsUsec = Long.MIN_VALUE;
        this.newestDecodedPtsUs = Long.MIN_VALUE;
        this.mime = "h265".equalsIgnoreCase(codecName)
                ? MediaFormat.MIMETYPE_VIDEO_HEVC
                : MediaFormat.MIMETYPE_VIDEO_AVC;

        lifecycle.initialize(() -> {
            cbHandler = lifecycle.handler();
            codec = MediaCodec.createDecoderByType(mime);
            codec.setCallback(callback, cbHandler);
            codec.configure(buildFormat(), this.surface, null, 0);
            observeRender();
            codec.start();
            initialized = true;
        });
        Log.i(TAG, "opened " + mime + " " + width + "x" + height);
    }

    private void observeRender() {
        timings.clearPending();
        try {
            codec.setOnFrameRenderedListener((owner, pts, ns) -> {
                if (owner == codec && !released && !recovering && !lifecycle.isClosed() &&
                        pts != Long.MAX_VALUE && timings.rendered(pts, ns)) {
                    if (progress != null) progress.mark(VideoProgress.Stage.SURFACE_CALLBACK, System.nanoTime());
                    if (!firstSurfaceDone) {
                        firstSurfaceDone = true;
                        if (listener != null) listener.onFirstSurfaceFrame(ns);
                    }
                }
            }, cbHandler);
        } catch (IllegalStateException | UnsupportedOperationException unsupported) {
            // A device without render notifications still decodes normally.
            Log.w(TAG, "Surface timing unavailable");
        }
    }

    private MediaFormat buildFormat() {
        MediaFormat fmt = MediaFormat.createVideoFormat(mime,
                Math.max(1, width), Math.max(1, height));
        fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4 * 1024 * 1024);
        if (codec.getCodecInfo().getCapabilitiesForType(mime).isFeatureSupported(
                MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) {
            fmt.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
        }
        return fmt;
    }

    /**
     * Rebuild the codec after a fatal error. A single malformed access unit (or
     * a transient hardware hiccup while several HEVC decoders share the Quest's
     * decoder) can push MediaCodec into an unrecoverable Error state, after which
     * every feed() just fails against a dead codec — a permanent black window,
     * since the session loop only reconnects on a *signaling* drop, not a decoder
     * fault. Reset back to a fresh, re-gated decoder and let the next keyframe
     * (the streamer emits them periodically) bring the picture back. Runs on the
     * callback thread so it is serialized with the codec's other callbacks.
     */
    private void recover() {
        if (released || lifecycle.isClosed() || codec == null) return;
        // onError invalidated its indices already. A watchdog-triggered
        // recovery still owns any valid output until reset.
        cancelPendingOutput(true);
        // If the output surface is gone (window closed/recreated), there is
        // nothing to render to — reconfiguring would just fail. Leave the gate
        // armed and let the Activity's surface-recreation path re-init us.
        if (surface == null || !surface.isValid()) {
            // The surface is momentarily gone (panel/window churn). We can't
            // reconfigure onto an invalid surface, but nothing else re-inits us
            // mid-session, so don't drop the recovery on the floor — re-check
            // shortly and rebuild once the surface is valid again. Keep
            // recovering=true across the wait so feed()/onError don't re-trigger.
            if (++recoverRetries <= RECOVER_MAX_RETRIES) {
                Log.i(TAG, "codec error but surface invalid — retrying recover ("
                        + recoverRetries + ")");
                cbHandler.postDelayed(this::recover, RECOVER_RETRY_MS);
                return;
            }
            Log.w(TAG, "surface still invalid after " + recoverRetries
                    + " retries — giving up recovery until re-init");
            recoverRetries = 0;
            recovering = false;
            return;
        }
        try {
            freeInputs.clear();
            synchronized (inputLock) { clearPendingInputs(); }
            firstFrameDone = false;
            haveAnchor = false;        // new IDR re-anchors the playout timeline
            lastRenderNs = 0;          // and restarts the forward-only clock
            latestQueuedPtsUsec = Long.MIN_VALUE;
            newestDecodedPtsUs = Long.MIN_VALUE;
            if (progress != null) progress.resetDebt();
            keyframeDropStreak = 0;
            recoverRetries = 0;
            codec.reset();
            codec.setCallback(callback, cbHandler);
            codec.configure(buildFormat(), surface, null, 0);
            observeRender();
            codec.start();
            Log.i(TAG, "codec recovered (reset + awaiting keyframe)");
        } catch (Exception e) {
            Log.e(TAG, "codec recovery failed: " + e.getMessage());
        } finally {
            recovering = false;
        }
    }

    private final MediaCodec.Callback callback = new MediaCodec.Callback() {
        @Override
        public void onInputBufferAvailable(MediaCodec c, int index) {
            if (released || lifecycle.isClosed() || recovering || c != codec) return;
            freeInputs.add(index);
            drainPendingInputs();
        }

        @Override
        public void onOutputBufferAvailable(MediaCodec c, int index,
                                            MediaCodec.BufferInfo info) {
            if (released || lifecycle.isClosed() || recovering || c != codec) return;
            // Config and empty EOS timestamps are not frame timestamps. Do not
            // retire a pending frame or let a placeholder PTS hide real video.
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0 ||
                    ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 && info.size == 0)) {
                releaseDiscardedIndex(index);
                return;
            }
            final long pts = info.presentationTimeUs;
            final long decodedNs = System.nanoTime();
            timings.decoded(decodedNs, behind(pts));
            if (progress != null) progress.mark(VideoProgress.Stage.READY, decodedNs);
            if (newestDecodedPtsUs != Long.MIN_VALUE && distanceUs(pts, newestDecodedPtsUs) <= 0) {
                timings.nonForward();
                discardOutput(index, pts, decodedNs);
                return;
            }
            newestDecodedPtsUs = pts;
            if (pendingOutput < 0 && !behind(pts)) {
                presentOutput(index, pts, decodedNs);
                return;
            }
            boolean alreadyPosted = pendingOutput >= 0;
            if (alreadyPosted) {
                // Another decoded output is genuinely ready. Keep only the
                // freshest, without postponing the already queued drain task.
                timings.replaced();
                discardOutput(pendingOutput, pendingPtsUs, pendingDecodedNs);
            }
            pendingOutput = index;
            pendingPtsUs = pts;
            pendingDecodedNs = decodedNs;
            if (!alreadyPosted && !cbHandler.post(presentLatest)) presentPendingOutput();
        }

        @Override
        public void onOutputFormatChanged(MediaCodec c, MediaFormat format) {
            if (released || lifecycle.isClosed() || recovering || c != codec) return;
            try {
                int w = format.getInteger(MediaFormat.KEY_WIDTH);
                int h = format.getInteger(MediaFormat.KEY_HEIGHT);
                int rotation = 0;
                if (format.containsKey("rotation-degrees"))
                    rotation = format.getInteger("rotation-degrees");
                int reportedW = (rotation == 90 || rotation == 270) ? h : w;
                int reportedH = (rotation == 90 || rotation == 270) ? w : h;
                Log.i(TAG, "format changed " + w + "x" + h + " rot=" + rotation);
                if (listener != null)
                    listener.onFrameResolutionChanged(reportedW, reportedH);
            } catch (Exception e) {
                Log.w(TAG, "format change parse failed: " + e.getMessage());
            }
        }

        @Override
        public void onError(MediaCodec c, MediaCodec.CodecException e) {
            if (released || lifecycle.isClosed() || c != codec) return;
            cancelPendingOutput(false);
            // Re-arm the gate: whatever comes next, don't feed inter frames until
            // a keyframe re-establishes decodable state.
            synchronized (inputLock) { clearPendingInputs(); }
            Log.e(TAG, "codec error: " + e.getErrorCode() + " " + e.getMessage()
                    + " recoverable=" + e.isRecoverable()
                    + " transient=" + e.isTransient());
            // Rebuild the codec so it doesn't stay wedged forever. Serialized on
            // this (callback) thread via post to avoid reentrancy with the codec.
            if (released || lifecycle.isClosed() || recovering || c != codec) return;
            recovering = true;
            cbHandler.post(VideoDecoder.this::recover);
        }
    };

    private boolean behind(long pts) {
        return latestQueuedPtsUsec != Long.MIN_VALUE &&
                distanceUs(latestQueuedPtsUsec, pts) > COALESCE_LAG_US;
    }

    // All output operations are serialized on cbHandler, including reset and
    // surface replacement. Never submit an old index to a new codec generation.
    private void discardOutput(int index, long pts, long decodedNs) {
        // A duplicate must not consume the timing entry of the original,
        // which can still be waiting in this callback batch.
        if (pendingOutput < 0 || pendingPtsUs != pts || pendingOutput == index)
            timings.output(pts, decodedNs, 0, true);
        releaseDiscardedIndex(index);
    }

    private void releaseDiscardedIndex(int index) {
        try { codec.releaseOutputBuffer(index, false); }
        catch (IllegalStateException | IllegalArgumentException ignored) { /* invalidated by codec error */ }
    }

    private void cancelPendingOutput(boolean validIndex) {
        if (pendingOutput < 0) return;
        cbHandler.removeCallbacks(presentLatest);
        int index = pendingOutput;
        pendingOutput = -1;
        if (validIndex) discardOutput(index, pendingPtsUs, pendingDecodedNs);
    }

    private void presentPendingOutput() {
        int index = pendingOutput;
        pendingOutput = -1;
        if (index < 0 || released || lifecycle.isClosed()) return;
        if (recovering) {
            discardOutput(index, pendingPtsUs, pendingDecodedNs);
            return;
        }
        presentOutput(index, pendingPtsUs, pendingDecodedNs);
    }

    private void presentOutput(int index, long pts, long decodedNs) {
        if (surface == null || !surface.isValid()) {
            discardOutput(index, pts, decodedNs);
            return;
        }
        final long renderNs;
        if (behind(pts)) {
            // No newer decoded frame arrived. Keep moving, with no additional
            // jitter cushion while behind; never schedule before a held frame.
            haveAnchor = false;
            renderNs = lastRenderNs = Math.max(System.nanoTime(), lastRenderNs + 1);
        } else {
            renderNs = scheduleRender(pts);
        }
        try {
            codec.releaseOutputBuffer(index, renderNs);
        } catch (IllegalStateException | IllegalArgumentException e) {
            timings.output(pts, decodedNs, 0, true);
            return;
        }
        long releasedNs = System.nanoTime();
        timings.released(releasedNs, decodedNs);
        if (progress != null) progress.released(releasedNs, latestQueuedPtsUsec == Long.MIN_VALUE ?
                VideoProgress.UNSEEN : Math.max(0, distanceUs(latestQueuedPtsUsec, pts)));
        timings.output(pts, decodedNs, renderNs, false);
        if (!released && !lifecycle.isClosed() && !firstFrameDone) {
            firstFrameDone = true;
            if (listener != null) listener.onFirstFrameSubmitted();
        }
    }

    /**
     * Map a decoded frame's PTS to a target render time on the system monotonic
     * clock ({@link System#nanoTime}), the timebase the 3-arg {@link
     * MediaCodec#releaseOutputBuffer(int, long)} schedules against. Always
     * returns a concrete render time that is >= now and >= the previous frame's,
     * so playout only ever advances.
     *
     * <p>The streamer stamps an even PTS, so honouring that spacing here — rather
     * than rendering whenever the decoder happens to emit a frame — is what turns
     * jittery arrival into smooth playout. Runs only on the codec callback thread.
     */
    private long scheduleRender(long ptsUsec) {
        long nowNs = System.nanoTime();
        long targetNs = 0;  // always overwritten below; set for definite-assignment
        // Normal case: place the frame on the established PTS timeline.
        boolean onTimeline = haveAnchor && ptsUsec >= anchorPtsUsec;
        if (onTimeline) {
            targetNs = anchorRenderNs + (ptsUsec - anchorPtsUsec) * 1000L;
            long window = MAX_LEAD_MS * 1_000_000L;
            if (targetNs > nowNs + window || targetNs < nowNs - window) {
                onTimeline = false;  // timeline broke (stall / wrap / drift)
            }
        }
        if (!onTimeline) {
            // (Re)anchor: build a fresh LEAD_MS cushion on this frame and peg the
            // PTS timeline to it. A backward PTS jump (stream reset / RTP-ts wrap)
            // also lands here.
            anchorPtsUsec = ptsUsec;
            anchorRenderNs = nowNs + LEAD_MS * 1_000_000L;
            haveAnchor = true;
            targetNs = anchorRenderNs;
        }
        // Forward-only floor: never before the present, never before the frame
        // already queued ahead of this one. A frame that arrived late is nudged
        // to "as soon as possible, but after its predecessor"; the surface then
        // shows the newest frame due at each vsync and simply skips the ones that
        // bunched up — moving forward, never back.
        long floorNs = Math.max(nowNs, lastRenderNs + 1);
        if (targetNs < floorNs) targetNs = floorNs;
        lastRenderNs = targetNs;
        return targetNs;
    }

    /** Hand off a bounded, dependency-preserving queue without waiting on RTP. */
    public void feed(byte[] annexB, long ptsUsec, boolean keyframe) {
        if (released || lifecycle.isClosed() || recovering || !initialized) return;
        synchronized (inputLock) {
            if (released || lifecycle.isClosed() || recovering) return;
            PendingFrame oldest = pendingInputs.peekFirst();
            if (pendingInputs.size() >= MAX_PENDING_FRAMES ||
                    pendingBytes + annexB.length > MAX_PENDING_BYTES ||
                    (oldest != null && SystemClock.uptimeMillis() - oldest.queuedMs >= INPUT_BUDGET_MS)) {
                dropPendingInputs();
            }
            if (annexB.length > MAX_PENDING_BYTES) return;
            if (!inputChainReady && !keyframe) return;
            inputChainReady = true;
            pendingInputs.addLast(new PendingFrame(annexB, ptsUsec, keyframe));
            pendingBytes += annexB.length;
            if (!inputDrainPosted) inputDrainPosted = cbHandler.post(drainInputsTask);
        }
    }

    // Called with inputLock held. Codec work remains on the callback thread.
    private void clearPendingInputs() {
        pendingInputs.clear();
        pendingBytes = 0;
        inputChainReady = false;
    }

    private void dropPendingInputs() {
        boolean lostKeyframe = false;
        for (PendingFrame pending : pendingInputs) {
            diagDrops++;
            if (pending.keyframe) lostKeyframe = true;
            else diagInterDrops++;
        }
        clearPendingInputs();
        if (lostKeyframe && ++keyframeDropStreak >= WEDGE_RESET_AFTER_KEYFRAME_DROPS && !recovering) {
            recovering = true;
            cbHandler.post(this::recover);
        }
        // Post feedback too: feed() never waits for codec buffers or socket I/O.
        cbHandler.post(() -> {
            if (!released && !lifecycle.isClosed() && keyframeRequester != null) keyframeRequester.request();
        });
    }

    private void runPostedInputDrain() {
        // Reset only when this immediate message is taken by the owner.
        // Input-buffer callbacks and the stale timer have independent lifetimes.
        synchronized (inputLock) { inputDrainPosted = false; }
        drainPendingInputs();
    }

    private void drainPendingInputs() {
        while (!released && !recovering) {
            PendingFrame pending;
            Integer idx;
            synchronized (inputLock) {
                cbHandler.removeCallbacks(expireInputsTask);
                pending = pendingInputs.peekFirst();
                if (pending == null) return;
                long remaining = INPUT_BUDGET_MS - (SystemClock.uptimeMillis() - pending.queuedMs);
                if (remaining <= 0) {
                    dropPendingInputs();
                    return;
                }
                idx = freeInputs.poll();
                if (idx == null) {
                    // Input callbacks wake this immediately; the timer only
                    // expires stale work if the codec stops returning buffers.
                    cbHandler.postDelayed(expireInputsTask, remaining);
                    return;
                }
                pendingInputs.removeFirst();
                pendingBytes -= pending.data.length;
            }
            try {
                ByteBuffer buf = codec.getInputBuffer(idx);
                if (buf == null || pending.data.length > buf.capacity()) {
                    codec.queueInputBuffer(idx, 0, 0, pending.ptsUsec, 0);
                    synchronized (inputLock) { dropPendingInputs(); }
                    continue;
                }
                buf.clear();
                buf.put(pending.data);
                int flags = pending.keyframe ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                long submittedNs = System.nanoTime();
                codec.queueInputBuffer(idx, 0, pending.data.length, pending.ptsUsec, flags);
                if (progress != null) progress.mark(VideoProgress.Stage.SUBMITTED, System.nanoTime());
                timings.submit(pending.ptsUsec, pending.queuedNs, submittedNs);
                if (timings.due(submittedNs)) Log.i(TAG, timings.summary());
                latestQueuedPtsUsec = pending.ptsUsec;
                keyframeDropStreak = 0;
                diagFed++;
                maybeLogDiag();
            } catch (Exception e) {
                synchronized (inputLock) { dropPendingInputs(); }
                Log.w(TAG, "feed failed: " + e.getMessage());
            }
        }
    }

    /** Wire the transport used to request a fresh keyframe on a dropped IDR. */
    public void setKeyframeRequester(KeyframeRequester requester) {
        this.keyframeRequester = requester;
    }

    /**
     * Rebind the codec to a recreated output surface. The Quest destroys and
     * recreates a SurfaceView's Surface during normal panel churn; the codec
     * bound to the old (now invalid) Surface errors and — with nothing else
     * re-initing it mid-session — wedges permanently. Prefer a live {@link
     * MediaCodec#setOutputSurface} swap (seamless, no keyframe wait); if the
     * codec already errored on the dead surface that throws, so fall back to a
     * full reset onto the new surface. Runs the codec work on cbHandler so it is
     * serialized with the codec's error/output callbacks.
     */
    public void setSurface(Surface s) {
        if (released || s == null || !s.isValid()) return;
        this.surface = s;
        // Synchronizes with handler setup, including a swap requested while
        // initialize is still configuring the codec on its owner thread.
        lifecycle.post(() -> {
            if (released || lifecycle.isClosed() || codec == null) return;
            cancelPendingOutput(true);
            Surface cur = surface;
            if (cur == null || !cur.isValid()) return;
            if (!recovering) {
                try {
                    codec.setOutputSurface(cur);
                    recoverRetries = 0;
                    Log.i(TAG, "output surface swapped (no reset)");
                    return;
                } catch (Exception e) {
                    Log.w(TAG, "setOutputSurface failed (" + e.getMessage()
                            + ") — full reset onto new surface");
                }
            }
            // Codec was already errored/wedged on the dead surface: rebuild it
            // onto the new one. recover() re-reads `surface`, now valid.
            recovering = true;
            recover();
        });
    }

    private void maybeLogDiag() {
        long now = SystemClock.uptimeMillis();
        if (diagLastLogMs == 0) { diagLastLogMs = now; return; }
        if (now - diagLastLogMs < 1000) return;
        if (diagDrops > 0) {
            Log.w(TAG, "feed 1s: fed=" + diagFed + " dropped=" + diagDrops
                    + " (inter=" + diagInterDrops + ") — input-buffer starvation");
        }
        diagFed = 0; diagDrops = 0; diagInterDrops = 0;
        diagLastLogMs = now;
    }

    public void release() {
        released = true;
        initialized = false;
        synchronized (inputLock) { clearPendingInputs(); }
        lifecycle.close(() -> {
            cancelPendingOutput(false);
            keyframeRequester = null;
            freeInputs.clear();
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) { }
                try { codec.release(); } catch (Exception ignored) { }
                codec = null;
            }
            listener = null;
            surface = null;
        });
    }
}
