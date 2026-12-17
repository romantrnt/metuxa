package com.metashare.client;

import android.media.*;
import android.os.Looper;
import android.view.Surface;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

/** Deterministic ownership/race tests against the production decoders, not hardware emulation. */
public final class MediaLifecycleTests {
    private static int checks;
    private static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);if(Looper.failure!=null)throw new AssertionError("Callback failed",Looper.failure);}
    private static void await(CountDownLatch latch)throws Exception{check(latch.await(3,TimeUnit.SECONDS),"Timed out waiting for test checkpoint");}
    private static void join(Thread thread)throws Exception{thread.join(3000);check(!thread.isAlive(),"Worker did not terminate");}
    private static MediaCodec latest(){return MediaCodec.instances.get(MediaCodec.instances.size()-1);}
    private static void idle(MediaCodec codec)throws Exception{CountDownLatch done=new CountDownLatch(1);check(codec.handler.post(done::countDown),"Callback handler accepts checkpoint");await(done);}
    private static VideoDecoder video(Surface surface,AtomicInteger notifications)throws Exception{
        VideoDecoder decoder=new VideoDecoder();decoder.init(surface,"h265",1920,1080,new VideoDecoder.Listener(){public void onFirstFrameSubmitted(){notifications.incrementAndGet();}public void onFrameResolutionChanged(int w,int h){notifications.incrementAndGet();}});return decoder;
    }
    private static void lateCallbacks(MediaCodec codec){
        codec.callback.onInputBufferAvailable(codec,0);
        codec.callback.onOutputBufferAvailable(codec,0,new MediaCodec.BufferInfo());
        codec.callback.onOutputFormatChanged(codec,MediaFormat.createVideoFormat("hevc",100,100));
        codec.callback.onError(codec,new MediaCodec.CodecException());
    }
    private static void releaseRecoveryRace()throws Exception{
        AtomicInteger notices=new AtomicInteger();VideoDecoder decoder=video(new Surface(),notices);MediaCodec codec=latest();
        codec.resetEntered=new CountDownLatch(1);codec.resetContinue=new CountDownLatch(1);
        codec.handler.post(()->codec.callback.onError(codec,new MediaCodec.CodecException()));await(codec.resetEntered);
        CountDownLatch closing=new CountDownLatch(1);Thread release=new Thread(()->{closing.countDown();decoder.release();},"release-test");release.start();await(closing);
        Thread duplicate=new Thread(decoder::release,"duplicate-release");duplicate.start();Thread.sleep(40);
        check(release.isAlive()&&!codec.released,"Teardown waits behind in-flight recovery");
        release.interrupt();codec.resetContinue.countDown();join(release);join(duplicate);
        check(release.isInterrupted(),"Cleanup preserves interrupt status");
        check(codec.calls.stream().filter("release"::equals).count()==1,"Codec released exactly once");
        check(codec.calls.get(codec.calls.size()-1).equals("release"),"No codec work after release");
        int callCount=codec.calls.size();lateCallbacks(codec);decoder.feed(new byte[]{1},0,true);decoder.setSurface(new Surface());
        check(codec.calls.size()==callCount&&notices.get()==0,"Late callback/input/surface work suppressed");
    }
    private static void deferredRecovery()throws Exception{
        Surface surface=new Surface();VideoDecoder decoder=video(surface,new AtomicInteger());MediaCodec codec=latest();surface.valid=false;
        codec.handler.post(()->codec.callback.onError(codec,new MediaCodec.CodecException()));idle(codec);decoder.release();surface.valid=true;Thread.sleep(240);
        check(!codec.calls.contains("reset"),"Delayed recovery cancelled on close");
    }
    private static void partialInitialization()throws Exception{
        MediaCodec.failConfigure=true;VideoDecoder decoder=new VideoDecoder();boolean failed=false;
        try{decoder.init(new Surface(),"h264",100,100,null);}catch(IllegalStateException expected){failed=true;}
        MediaCodec codec=latest();decoder.release();decoder.release();check(failed&&codec.released,"Partial initialization cleaned up once");
        VideoDecoder neverStarted=new VideoDecoder();neverStarted.release();neverStarted.release();
        boolean rejected=false;try{neverStarted.init(new Surface(),"h264",100,100,null);}catch(IllegalStateException expected){rejected=true;}
        check(rejected,"Initialization after release rejected");
    }
    private static void closeDuringInitialization()throws Exception{
        MediaCodec.configureEntered=new CountDownLatch(1);MediaCodec.configureContinue=new CountDownLatch(1);
        VideoDecoder decoder=new VideoDecoder();AtomicBoolean rejected=new AtomicBoolean();
        Thread initializing=new Thread(()->{try{decoder.init(new Surface(),"h265",100,100,null);}catch(Exception expected){rejected.set(true);}},"init-test");initializing.start();await(MediaCodec.configureEntered);
        Thread closing=new Thread(decoder::release,"close-test");closing.start();Thread.sleep(30);check(closing.isAlive(),"Close cannot race pending configure");
        MediaCodec.configureContinue.countDown();join(initializing);join(closing);check(rejected.get()&&latest().released,"Concurrent initialization fails closed and cleans up");
        MediaCodec.configureEntered=null;MediaCodec.configureContinue=null;
    }
    private static void surfaceDuringInitialization()throws Exception{
        MediaCodec.configureEntered=new CountDownLatch(1);MediaCodec.configureContinue=new CountDownLatch(1);
        VideoDecoder decoder=new VideoDecoder();Surface original=new Surface(),replacement=new Surface();
        java.util.concurrent.atomic.AtomicReference<Exception> failure=new java.util.concurrent.atomic.AtomicReference<>();
        Thread initializing=new Thread(()->{try{decoder.init(original,"h265",100,100,null);}catch(Exception error){failure.set(error);}},"surface-init");initializing.start();await(MediaCodec.configureEntered);
        decoder.setSurface(replacement);MediaCodec.configureContinue.countDown();join(initializing);MediaCodec codec=latest();idle(codec);
        check(failure.get()==null&&codec.outputSurface==replacement,"Surface replacement during configure is applied after initialization");decoder.release();
        MediaCodec.configureEntered=null;MediaCodec.configureContinue=null;
    }
    private static void callbackThreadClose()throws Exception{
        VideoDecoder decoder=new VideoDecoder();CountDownLatch closed=new CountDownLatch(1);
        decoder.init(new Surface(),"h264",100,100,new VideoDecoder.Listener(){public void onFirstFrameSubmitted(){decoder.release();closed.countDown();}public void onFrameResolutionChanged(int w,int h){}});
        MediaCodec codec=latest();codec.handler.post(()->codec.callback.onOutputBufferAvailable(codec,0,new MediaCodec.BufferInfo()));await(closed);
        check(codec.released,"Release on callback thread does not deadlock");decoder.release();
    }
    private static void presentationIsNotSubmission() throws Exception {
        var decoder = new VideoDecoder();
        var submitted = new AtomicInteger();
        var frames = new AtomicInteger();
        var renderedAt = new java.util.concurrent.atomic.AtomicLong();
        decoder.init(new Surface(), "h264", 100, 100, new VideoDecoder.Listener() {
            public void onFirstFrameSubmitted() { submitted.incrementAndGet(); }
            public void onFirstSurfaceFrame(long ns) { renderedAt.set(ns); frames.incrementAndGet(); }
            public void onFrameResolutionChanged(int w,int h) {}
        });
        MediaCodec codec = latest();
        try {
            decoder.feed(new byte[]{0,0,0,1,0x65,1}, 55, true);
            codec.handler.post(()->codec.callback.onInputBufferAvailable(codec,0));
            idle(codec);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            info.presentationTimeUs=55;
            info.size=6;
            codec.handler.post(()->codec.callback.onOutputBufferAvailable(codec,0,info));
            idle(codec);
            check(submitted.get()==1 && frames.get()==0, "Output alone is not a displayed frame");
            long when = System.nanoTime();
            codec.handler.post(()->{
                codec.rendered.onFrameRendered(codec,Long.MAX_VALUE,when);
                codec.rendered.onFrameRendered(codec,56,when);
            });
            idle(codec);
            check(frames.get()==0, "Unmatched timestamps ignored");
            codec.handler.post(()->{
                codec.rendered.onFrameRendered(codec,55,when);
                codec.rendered.onFrameRendered(codec,55,when+1000);
            });
            idle(codec);
            check(frames.get()==1 && renderedAt.get()==when, "Use Surface timestamp, not callback arrival");
        } finally { decoder.release(); }
        codec.rendered.onFrameRendered(codec,55,System.nanoTime());
        check(frames.get()==1, "No stale Surface callback after release");
    }
    private static void independentVideoProgress() throws Exception {
        VideoProgress progress = new VideoProgress();
        VideoDecoder decoder = new VideoDecoder(progress);
        decoder.init(new Surface(),"h265",1920,1080,null);
        MediaCodec codec = latest();
        var lines = new java.util.concurrent.ArrayBlockingQueue<String>(8);
        long before = System.nanoTime();
        VideoProgress.Watch watch = progress.new Watch(() -> VideoProgress.NOT_OBSERVABLE, lines::add);
        CountDownLatch blocked = new CountDownLatch(1), proceed = new CountDownLatch(1);
        try {
            progress.mark(VideoProgress.Stage.PACKET,System.nanoTime());
            progress.mark(VideoProgress.Stage.UNIT,System.nanoTime());
            batch(codec, () -> input(decoder,codec,15_000,true));
            VideoProgress.Snapshot admitted = progress.sample(before,System.nanoTime(),VideoProgress.NOT_OBSERVABLE);
            check(admitted.ageMs(VideoProgress.Stage.SUBMITTED) >= 0 &&
                    admitted.ageMs(VideoProgress.Stage.READY) == VideoProgress.UNSEEN,
                    "Actual decoder signals successful input separately from output");
            batch(codec, () -> {
                var config = new MediaCodec.BufferInfo();
                config.flags = MediaCodec.BUFFER_FLAG_CODEC_CONFIG;
                codec.callback.onOutputBufferAvailable(codec,1,config);
            });
            check(progress.sample(before,System.nanoTime(),VideoProgress.NOT_OBSERVABLE)
                    .ageMs(VideoProgress.Stage.READY) == VideoProgress.UNSEEN,
                    "Codec config never claims ready video");
            batch(codec, () -> output(codec,2,15_000));
            VideoProgress.Snapshot handed = progress.sample(before,System.nanoTime(),VideoProgress.NOT_OBSERVABLE);
            check(handed.ageMs(VideoProgress.Stage.READY) >= 0 &&
                    handed.ageMs(VideoProgress.Stage.RELEASED) >= 0 &&
                    handed.ageMs(VideoProgress.Stage.SURFACE_CALLBACK) == VideoProgress.UNSEEN &&
                    handed.releasedDebtUs == 0, "Actual release is not a Surface notification");
            batch(codec, () -> codec.rendered.onFrameRendered(codec,15_000,System.nanoTime()));
            check(progress.sample(before,System.nanoTime(),VideoProgress.NOT_OBSERVABLE)
                    .ageMs(VideoProgress.Stage.SURFACE_CALLBACK) >= 0,
                    "Matched Android notification tracked separately");
            check(codec.handler.post(() -> MediaCodec.block(blocked,proceed)),
                    "Block the real decoder callback owner in the fake platform");
            await(blocked);
            String line = lines.poll(3,TimeUnit.SECONDS);
            check(line != null && line.contains("first_silent=PACKET") &&
                    line.contains("TEXTURE_age_ms=n/a"),
                    "Terminal gap is observed with no UDP, decoder or Texture callback");
            watch.close();
            long resumed = System.nanoTime();
            for (VideoProgress.Stage stage : VideoProgress.Stage.values()) progress.mark(stage,resumed);
            check(lines.poll(550,TimeUnit.MILLISECONDS) == null,
                    "Closing removes the independent sampler, even if stage changes");
        } finally {
            watch.close();
            proceed.countDown();
            decoder.release();
        }
    }
    /** Checkpoint *after* tasks posted by this batch of callbacks, not before. */
    private static void batch(MediaCodec codec, Runnable callbacks) throws Exception {
        var end = new CountDownLatch(1);
        check(codec.handler.post(() -> {
            try { callbacks.run(); }
            finally { codec.handler.post(end::countDown); }
        }), "callback batch admitted");
        await(end);
    }

    private static void input(VideoDecoder decoder, MediaCodec codec, long pts, boolean key) {
        decoder.feed(new byte[]{0, 0, 1, 0x26, 1}, pts, key);
        codec.callback.onInputBufferAvailable(codec, 0);
    }

    private static void output(MediaCodec codec, int index, long pts) {
        var info = new MediaCodec.BufferInfo();
        info.presentationTimeUs = pts;
        info.size = 5;
        codec.callback.onOutputBufferAvailable(codec, index, info);
    }

    private static void decoderDepthIsNotABacklog() throws Exception {
        var first = new AtomicInteger();
        var decoder = video(new Surface(), first);
        var codec = latest();
        try {
            // At 72 Hz the 4-input lead is 55.556 ms. There is a fresh decoded
            // frame every callback turn; none may be skipped just for this lag.
            for (int i = 0; i < 100; i++) {
                final int frame = i;
                batch(codec, () -> {
                    input(decoder, codec, frame * 13_889L, frame == 0);
                    if (frame >= 4) output(codec, (frame - 4) % 8, (frame - 4) * 13_889L);
                });
            }
            check(codec.submitted == 96 && codec.discarded == 0 && first.get() == 1,
                    "steady four-frame decode depth must not starve presentation");
            batch(codec, () -> {
                output(codec, 0, 96 * 13_889L);
                output(codec, 1, 96 * 13_889L);
                output(codec, 2, 95 * 13_889L);
                output(codec, 3, 97 * 13_889L);
            });
            check(codec.submitted == 98 && codec.discarded == 2 && codec.lastIndex == 3,
                    "duplicate and backward decoded timestamps cannot rewind the image");
        } finally { decoder.release(); }
    }

    private static void preferFreshDecodedOutput() throws Exception {
        var surface = new Surface();
        var decoder = video(surface, new AtomicInteger());
        var codec = latest();
        try {
            batch(codec, () -> {
                for (int i = 0; i < 8; i++) input(decoder, codec, i * 15_000L, i == 0);
                output(codec, 0, 0);
                output(codec, 1, 15_000);
                output(codec, 2, 30_000);
                output(codec, 3, 30_000);  // duplicate of pending
                output(codec, 4, 15_000);  // backward
                output(codec, 5, 75_000);  // caught up
                output(codec, 6, 90_000);
            });
            check(codec.submitted == 1 && codec.discarded == 6 && codec.lastIndex == 6,
                    "only the latest ready result of a delayed burst reaches the surface");
            batch(codec, () -> {
                input(decoder, codec, 200_000, true);
                output(codec, 0, 105_000);
                surface.valid = false;
            });
            check(codec.submitted == 1 && codec.discarded == 7, "surface loss rejects the held index");
            surface.valid = true;
            batch(codec, () -> {
                input(decoder, codec, 300_000, true);
                output(codec, 0, 200_000);
                codec.callback.onError(codec, new MediaCodec.CodecException());
            });
            check(codec.calls.contains("reset") && codec.submitted == 1,
                    "codec reset cancels the previous pending output");
            batch(codec, () -> {
                input(decoder, codec, 1, true);
                output(codec, 1, 1);
            });
            check(codec.submitted == 2 && codec.lastIndex == 1, "a new timeline follows codec recovery");
        } finally { decoder.release(); }
    }

    private static void nonFrameOutputsAndSurfaceSwap() throws Exception {
        var first = new AtomicInteger();
        var decoder = video(new Surface(), first);
        var codec = latest();
        try {
            batch(codec, () -> {
                input(decoder, codec, 0, true);
                var metadata = new MediaCodec.BufferInfo();
                metadata.flags = MediaCodec.BUFFER_FLAG_CODEC_CONFIG;
                metadata.size = 20;
                codec.callback.onOutputBufferAvailable(codec, 0, metadata);
                output(codec, 1, 0);
            });
            check(first.get() == 1 && codec.submitted == 1 && codec.lastIndex == 1 &&
                    codec.discarded == 1, "codec config PTS cannot hide the first real frame");

            Surface replacement = new Surface();
            batch(codec, () -> {
                input(decoder, codec, 10_000, false);
                input(decoder, codec, 120_000, false);
                decoder.setSurface(replacement); // queued before the pending output drain
                output(codec, 2, 10_000);
            });
            check(codec.submitted == 1 && codec.discarded == 2 && codec.outputSurface == replacement,
                    "surface swap frees the old pending index, exactly once");
            batch(codec, () -> {
                var eos = new MediaCodec.BufferInfo();
                eos.flags = MediaCodec.BUFFER_FLAG_END_OF_STREAM;
                eos.presentationTimeUs = 120_000;
                eos.size = 0;
                codec.callback.onOutputBufferAvailable(codec, 3, eos);
                eos.size = 8;
                codec.callback.onOutputBufferAvailable(codec, 4, eos);
            });
            check(codec.submitted == 2 && codec.discarded == 3 && codec.lastIndex == 4,
                    "empty EOS has no timestamp; EOS with frame data can still render");
        } finally { decoder.release(); }
    }

    private static void wrappingVideoClock() throws Exception {
        var decoder = video(new Surface(), new AtomicInteger());
        var codec = latest();
        try {
            long wrap = (1L << 32) * 1_000_000L / 90_000L;
            batch(codec, () -> {
                input(decoder, codec, wrap - 20_000, true);
                output(codec, 2, wrap - 20_000);
                input(decoder, codec, 5_000, false);
                output(codec, 3, 5_000);
                output(codec, 4, wrap - 10_000);
                input(decoder, codec, 18_889, false);
                output(codec, 5, 18_889);
            });
            check(codec.submitted == 3 && codec.lastIndex == 5 && codec.discarded == 1,
                    "RTP clock rollover moves forward; a delayed pre-wrap callback does not");
        } finally { decoder.release(); }
    }

    private static void audioOwnership()throws Exception{
        AudioDecoder decoder=new AudioDecoder();decoder.init(48000,2);MediaCodec codec=latest();AudioTrack track=AudioTrack.latest;
        codec.handler.post(()->codec.callback.onInputBufferAvailable(codec,0));idle(codec);decoder.feed(new byte[]{1,2,3},0,3,0);idle(codec);check(codec.calls.contains("queue"),"Audio feed is queued on codec owner thread");
        AudioTrack.writeEntered=new CountDownLatch(1);AudioTrack.writeContinue=new CountDownLatch(1);MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();info.size=4;
        codec.handler.post(()->codec.callback.onOutputBufferAvailable(codec,0,info));await(AudioTrack.writeEntered);
        Thread closing=new Thread(decoder::release,"audio-close");closing.start();Thread.sleep(30);check(closing.isAlive()&&!track.released,"Audio teardown waits for output callback");
        AudioTrack.writeContinue.countDown();join(closing);decoder.release();int calls=codec.calls.size();lateCallbacks(codec);decoder.feed(new byte[]{1},0,1,0);
        check(track.released&&codec.released&&codec.calls.size()==calls,"Audio late callbacks suppressed and all resources released");
        AudioTrack.writeEntered=null;AudioTrack.writeContinue=null;
        MediaCodec.failConfigure=true;AudioDecoder partial=new AudioDecoder();boolean failed=false;try{partial.init(48000,2);}catch(IllegalStateException expected){failed=true;}partial.release();check(failed&&latest().released,"Audio partial init cleaned up");
    }
    private static void monitorReplacement()throws Exception{
        MonitorSessionGate.acquire(0);AtomicBoolean entered=new AtomicBoolean();CountDownLatch waiting=new CountDownLatch(1);
        Thread replacement=new Thread(()->{waiting.countDown();try{MonitorSessionGate.acquire(0);entered.set(true);MonitorSessionGate.release(0);}catch(InterruptedException expected){Thread.currentThread().interrupt();}},"replacement");replacement.start();await(waiting);Thread.sleep(30);check(!entered.get(),"Replacement waits for old monitor owner");
        MonitorSessionGate.acquire(1);MonitorSessionGate.release(1);check(!entered.get(),"Other monitor remains independent");
        MonitorSessionGate.release(0);join(replacement);check(entered.get(),"Replacement starts only after old cleanup releases ownership");
        MonitorSessionGate.acquire(0);AtomicBoolean cancelled=new AtomicBoolean();Thread stale=new Thread(()->{try{MonitorSessionGate.acquire(0);MonitorSessionGate.release(0);}catch(InterruptedException expected){cancelled.set(true);}},"stale-replacement");stale.start();stale.interrupt();join(stale);check(cancelled.get(),"Stopped pending replacement exits promptly");MonitorSessionGate.release(0);
    }
    private static void asynchronousSocketShutdown()throws Exception{
        Thread caller=Thread.currentThread();CountDownLatch closeEntered=new CountDownLatch(1),allowClose=new CountDownLatch(1);
        AtomicInteger calls=new AtomicInteger();AtomicBoolean offCaller=new AtomicBoolean(),returned=new AtomicBoolean();
        java.net.Socket socket=new java.net.Socket(){@Override public void close(){calls.incrementAndGet();offCaller.set(Thread.currentThread()!=caller);closeEntered.countDown();MediaCodec.block(null,allowClose);}};
        SocketShutdown shutdown=new SocketShutdown(socket,"socket-close-test");shutdown.request();await(closeEntered);
        check(offCaller.get(),"TLS socket close never executes on requesting/UI thread");shutdown.request();
        Thread cleanup=new Thread(()->{shutdown.await();returned.set(true);},"socket-cleanup");cleanup.start();Thread.sleep(30);
        check(!returned.get(),"Background cleanup retains ownership while socket close is pending");
        cleanup.interrupt();allowClose.countDown();join(cleanup);shutdown.await();
        check(returned.get()&&cleanup.isInterrupted(),"Socket close barrier completes and preserves cancellation");
        check(calls.get()==1,"Repeated stop and cleanup close each socket exactly once");
        AtomicInteger failedCalls=new AtomicInteger();SocketShutdown failing=new SocketShutdown(new java.net.Socket(){@Override public void close()throws java.io.IOException{failedCalls.incrementAndGet();throw new java.io.IOException("injected close failure");}},"socket-close-failure");
        failing.await();failing.await();check(failedCalls.get()==1,"IOException still completes shutdown barrier");
    }
    public static void main(String[] args)throws Exception{
        releaseRecoveryRace();deferredRecovery();partialInitialization();closeDuringInitialization();surfaceDuringInitialization();callbackThreadClose();presentationIsNotSubmission();
        independentVideoProgress();
        decoderDepthIsNotABacklog(); preferFreshDecodedOutput(); wrappingVideoClock();
        nonFrameOutputsAndSurfaceSwap();
        audioOwnership();monitorReplacement();asynchronousSocketShutdown();
        check(Looper.failure==null,"No fake Android ownership violations");System.out.println("metuxa media lifecycle: "+checks+" checks passed (fake Android, not hardware)");
    }
}
