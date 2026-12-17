package com.metashare.client;
import android.media.MediaCodec;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
public final class LooperWakeProbe {
    private static final byte[] FRAME={0,0,0,1,0x65,1};
    private static void await(CountDownLatch c) {
        try { if(!c.await(3, TimeUnit.SECONDS)) throw new AssertionError("owner barrier timed out"); }
        catch(InterruptedException e) { throw new AssertionError(e); }
    }
    private static void idle(MediaCodec codec) {
        var complete=new CountDownLatch(1); codec.handler.post(complete::countDown); await(complete);
    }
    private static int q(MediaCodec c) { return Collections.frequency(c.calls,"queue"); }
    private static void expireOrFinish(MediaCodec c) { for(int n=0;n<3;n++) idle(c); }
    private static void verifyTimer(boolean inputReturns) throws Exception {
        // A disjoint expiry message must still wake a real starvation; an
        // on-time codec input callback must instead consume the queued IDR.
        var decoder=new VideoDecoder();
        var requested=new CountDownLatch(1);
        decoder.setKeyframeRequester(requested::countDown);
        SystemClock.modeledMs=80_000L;
        decoder.init(new Surface(),"h264",1920,1080,null);
        MediaCodec codec=MediaCodec.instances.get(MediaCodec.instances.size()-1);
        try {
            decoder.feed(FRAME, 0, true);
            idle(codec);
            if(q(codec)!=0) throw new AssertionError("submitted without a MediaCodec index");
            if(inputReturns) {
                SystemClock.modeledMs=80_015L;
                codec.handler.post(()->codec.callback.onInputBufferAvailable(codec, 0));
                idle(codec);
                if(q(codec)!=1 || requested.getCount()!=1)
                    throw new AssertionError("available input did not submit the queued IDR");
            } else {
                SystemClock.modeledMs=80_060L;
                await(requested);
                if(q(codec)!=0) throw new AssertionError("expired IDR submitted");
            }
        } finally { decoder.release(); }
    }

    private static void verifyRecovery() throws Exception {
        var decoder=new VideoDecoder();
        AtomicInteger requested=new AtomicInteger();
        decoder.setKeyframeRequester(requested::incrementAndGet);
        SystemClock.modeledMs=90_000L;
        decoder.init(new Surface(),"h264",1920,1080,null);
        MediaCodec codec=MediaCodec.instances.get(MediaCodec.instances.size()-1);
        try {
            decoder.feed(FRAME, 0, true);
            idle(codec); // Stale timer for the old decoder generation.
            codec.handler.post(()->codec.callback.onError(codec, new MediaCodec.CodecException()));
            expireOrFinish(codec);
            if(!codec.calls.contains("reset")) throw new AssertionError("recovery did not reset codec");
            SystemClock.modeledMs=90_017L;
            decoder.feed(FRAME, 10_000, true);
            codec.handler.post(()->codec.callback.onInputBufferAvailable(codec, 0));
            expireOrFinish(codec);
            if(q(codec)!=1 || codec.handler.pendingForTest()!=0 || requested.get()!=0)
                throw new AssertionError("stale generation interfered with new input");
        } finally { decoder.release(); }
    }

    private static void verifyClosedHandler() throws Exception {
        var decoder=new VideoDecoder();
        SystemClock.modeledMs=100_000L;
        decoder.init(new Surface(),"h264",1920,1080,null);
        MediaCodec codec=MediaCodec.instances.get(MediaCodec.instances.size()-1);
        var hold=new CountDownLatch(1);
        var entered=new CountDownLatch(1);
        codec.handler.post(()->{entered.countDown(); await(hold);});
        await(entered);
        var closing=new Thread(decoder::release,"close-after-one-pending-drain");
        closing.setDaemon(true);
        try {
            for(int i=0;i<4;i++) decoder.feed(FRAME, i*16_667L, i==0);
            if(codec.handler.pendingForTest()!=1)
                throw new AssertionError("more than one input wake queued before close");
            closing.start();
            long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(codec.handler.pendingForTest()!=2 && System.nanoTime()<limit) Thread.sleep(1);
            if(codec.handler.pendingForTest()!=2)
                throw new AssertionError("close barrier missing behind pending wake");
            decoder.feed(FRAME, 90_000, true);
            if(codec.handler.pendingForTest()!=2)
                throw new AssertionError("closed decoder admitted a new input wake");
        } finally {
            hold.countDown();
            if(closing.isAlive()) closing.join(3000);
            decoder.release();
        }
        if(closing.isAlive() || !codec.released || q(codec)!=0 || codec.handler.pendingForTest()!=0)
            throw new AssertionError("obsolete wake submitted input or leaked after owner close");
    }

    public static void main(String[] args)throws Exception{
        final boolean shouldDeliver=Boolean.parseBoolean(args[0]);
        var decoder=new VideoDecoder();
        AtomicInteger pli=new AtomicInteger();
        decoder.setKeyframeRequester(pli::incrementAndGet);
        decoder.init(new Surface(),"h264",1920,1080,null);
        MediaCodec codec=MediaCodec.instances.get(0);
        try {
            int adverseDelivered=0, withNoNewPacket=0, maxPli=0;
            for(int turn=0;turn<120;turn++) {
                final int i=turn; final long tick=10_000L + (turn/2)*1_000L + (turn%2)*100L;
                final boolean aLaterInput=turn%2==0;
                var hold=new CountDownLatch(1); var entered=new CountDownLatch(1);
                var holdNewerCodecWork=new CountDownLatch(1); var enteredNewerCodecWork=new CountDownLatch(1);
                SystemClock.modeledMs=tick;
                codec.handler.post(()->{
                    // A free index exists and is ready before this frame.
                    codec.callback.onInputBufferAvailable(codec, i*2);
                    codec.callback.onInputBufferAvailable(codec, i*2+1);
                    entered.countDown(); await(hold);
                });
                await(entered);
                int before=q(codec), beforePli=pli.get();
                decoder.feed(FRAME, i*40_000L, true);
                codec.handler.post(()->{
                    enteredNewerCodecWork.countDown(); await(holdNewerCodecWork);
                    codec.callback.onOutputFormatChanged(codec,android.media.MediaFormat.createVideoFormat("video/avc",1920,1080));
                });
                SystemClock.modeledMs=tick+17;
                if(aLaterInput) decoder.feed(FRAME,i*40_000L+16_667L,false);
                hold.countDown();
                await(enteredNewerCodecWork);
                if(q(codec)>before) {
                    if(aLaterInput) adverseDelivered++; else withNoNewPacket++;
                }
                SystemClock.modeledMs=tick+60;
                holdNewerCodecWork.countDown();
                expireOrFinish(codec);
                maxPli=Math.max(maxPli,pli.get()-beforePli);
            }
            if (Looper.failure!=null) throw new AssertionError(Looper.failure);
            if(withNoNewPacket!=60 || adverseDelivered!=(shouldDeliver?60:0)) throw new AssertionError(
                    "expected owner wake order, adverse="+adverseDelivered+", normal="+withNoNewPacket);
            System.out.printf("60-second modeled mixed motion, 120 windows; early submission with later RTP %d/60; control %d/60; PLI %d (max %d/window), codec queued %d%n",
                    adverseDelivered,withNoNewPacket,pli.get(),maxPli,q(codec));
        } finally { decoder.release(); }
        verifyTimer(true);
        verifyTimer(false);
        verifyRecovery();
        verifyClosedHandler();
        if (Looper.failure!=null) throw new AssertionError(Looper.failure);
        System.out.println("Codec input, true expiry, recovery generation and closed-handler checks passed.");
    }
}
