package com.metashare.client;

import java.lang.reflect.Field;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Production MXG1, receiver, reorder buffer, NACK and SR/RR over loopback.
 * No frame, key, credential, endpoint or user content is written to disk. */
public final class EncryptedReplay {
    private static final SecureRandom random = new SecureRandom();
    private static final int VIDEO = 0x92345678, AUDIO = 56;
    private static int checks;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
    private static String randomHex(int bytes) {
        byte[] out = new byte[bytes];
        random.nextBytes(out);
        return HexFormat.of().formatHex(out);
    }
    private static byte[] frame(int seq, int stamp, boolean video) {
        return ByteBuffer.allocate(14).put((byte)128).put((byte)(128 + (video ? 96 : 111)))
            .putShort((short)seq).putInt(stamp).putInt(video ? VIDEO : AUDIO)
            .put((byte)0x65).put((byte)seq).array();
    }
    private static void send(DatagramSocket wire, RtpReceiver r, byte[] data) throws Exception {
        wire.send(new DatagramPacket(data, data.length, InetAddress.getLoopbackAddress(), r.getLocalPort()));
    }
    private static ByteBuffer next(DatagramSocket wire, SecureTransport.MediaCipher rx) throws Exception {
        byte[] buf = new byte[128];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        wire.receive(p);
        byte[] feedback = rx.open(buf, 0, p.getLength());
        check(feedback != null, "authenticated incoming receiver feedback");
        return ByteBuffer.wrap(feedback);
    }
    private static byte[] stream(byte[] stale, boolean extended) throws Exception {
        String media = randomHex(32), mediaIv = randomHex(4), reports = randomHex(32), reportsIv = randomHex(4);
        try (DatagramSocket wire = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             SecureTransport.MediaCipher tx = new SecureTransport.MediaCipher(media, mediaIv, 1);
             SecureTransport.MediaCipher rx = new SecureTransport.MediaCipher(reports, reportsIv, 2)) {
            wire.setSoTimeout(2500);
            LinkedBlockingQueue<Integer> frames = new LinkedBlockingQueue<>();
            RtpReceiver r = new RtpReceiver((au, pts, idr) -> frames.add(au[au.length-1] & 255), null);
            r.configure(VIDEO,96,"h264",90000,AUDIO,111,48000);
            r.enableExtendedFeedback(extended);
            StreamTimings.Startup join = new StreamTimings.Startup(StreamTimings.Startup.Path.LAN, System.nanoTime());
            r.observeStartup(join);
            long visibilityOrigin=System.nanoTime();
            VideoProgress progress=new VideoProgress();
            r.observeProgress(progress);
            r.configureSecurity(InetAddress.getLoopbackAddress(),wire.getLocalPort(),
                    new SecureTransport.MediaCipher(media, mediaIv, 1),
                    new SecureTransport.MediaCipher(reports, reportsIv, 2));
            try {
                r.start(0);
                if (stale != null) send(wire,r,stale);
                byte[] first = tx.seal(frame(65534, 0, true));
                byte[] corrupt = first.clone(); corrupt[corrupt.length-1] ^= 1;
                send(wire,r,corrupt);
                check(frames.poll(75,TimeUnit.MILLISECONDS)==null, "corrupt or stale packet cannot become a frame");
                VideoProgress.Snapshot untrusted=progress.sample(visibilityOrigin,System.nanoTime(),VideoProgress.NOT_OBSERVABLE);
                check(untrusted.ageMs(VideoProgress.Stage.PACKET)==VideoProgress.UNSEEN &&
                      untrusted.ageMs(VideoProgress.Stage.UNIT)==VideoProgress.UNSEEN,
                      "rejected ciphertext cannot claim video liveness");
                send(wire,r,first); send(wire,r,first);
                check(Integer.valueOf(254).equals(frames.poll(1,TimeUnit.SECONDS)), "first accepted once");
                VideoProgress.Snapshot authenticated=progress.sample(visibilityOrigin,System.nanoTime(),VideoProgress.NOT_OBSERVABLE);
                check(authenticated.ageMs(VideoProgress.Stage.PACKET)>=0 && authenticated.ageMs(VideoProgress.Stage.UNIT)>=0 &&
                      authenticated.ageMs(VideoProgress.Stage.RELEASED)==VideoProgress.UNSEEN,
                      "real packet ingress and complete unit observed; no local decode assumed");
                byte[] sr = ByteBuffer.allocate(28).putInt(0x80c80006).putInt(VIDEO)
                        .putLong(0x1122334455667788L).array();
                send(wire,r,tx.seal(sr));
                byte[] reordered = tx.seal(frame(65535, 1500, true));
                send(wire,r,tx.seal(frame(1, 900, false)));
                send(wire,r,tx.seal(frame(0, 3000, true)));
                send(wire,r,reordered);
                send(wire,r,tx.seal(frame(65535, 1500, true))); // redundant RTX
                check(Integer.valueOf(255).equals(frames.poll(1,TimeUnit.SECONDS)), "reordered output delivered");
                check(Integer.valueOf(0).equals(frames.poll(1,TimeUnit.SECONDS)), "sequence wrap");
                tx.seal(frame(1, 4500, true)); // actual lost original
                send(wire,r,tx.seal(frame(2, 6000, true)));
                int requested = 0, reorderedCount = 0, repaired = 0, expired = 0;
                boolean srSeen = false;
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
                while (System.nanoTime() < deadline) {
                    ByteBuffer feedback = next(wire,rx);
                    int type = feedback.get(1) & 255;
                    if (type == 205) {
                        int seq = feedback.getShort(12) & 65535;
                        check(feedback.getInt(8) == VIDEO && feedback.getShort(14) == 0, "NACK stream");
                        check(seq == 65535 || seq == 1, "NACK actual missing sequence");
                        if (seq == 1) send(wire,r,tx.seal(frame(1, 4500, true)));
                        requested++;
                    } else if (type == 201) {
                        check(feedback.remaining() == (extended ? 52 : 32), "negotiated RR length");
                        check(feedback.getInt(8) == VIDEO, "expected SSRC");
                        if (feedback.getInt(24) == 0x33445566 && feedback.getInt(28) > 0) srSeen = true;
                        if (extended) {
                            check(feedback.getInt(32) == VideoFeedback.EXTENSION, "MXQ1 marker");
                            reorderedCount += feedback.getInt(40);
                            repaired += feedback.getInt(44);
                            expired += feedback.getInt(48);
                        }
                        if (requested == 2 && srSeen && (!extended || reorderedCount + repaired + expired >= 2)) break;
                    }
                }
                check(srSeen && requested == 2, "SR echo and immediate loss requests");
                if (extended) check(reorderedCount == 1 && repaired == 1 && expired == 0,
                        "separate original, retransmission and expiry");
                check(Integer.valueOf(1).equals(frames.poll(1,TimeUnit.SECONDS)), "one true repair");
                check(Integer.valueOf(2).equals(frames.poll(1,TimeUnit.SECONDS)), "protected sequence progresses");
                check(frames.isEmpty(), "no duplicate, cross-stream or stale replay");
                check(join.report(false) == null, "UDP alone must not claim a surface");
                String timing = join.report(true);
                check(timing.matches("join_us path=LAN RESOLVE=- CONNECT=- TLS=- HELLO=- READY=- START=- " +
                                "VIDEO=[0-9]+ UNIT=[0-9]+ OUTPUT=- SURFACE=-"),
                        "receiver reports only authenticated video packet and complete access unit");
                check(join.report(true) == null, "a closed observer cannot repeat or contaminate the retry");
                return tx.seal(frame(3, 7500, true));
            } finally { r.stop(); }
        }
    }
    private static void boundary() throws Exception {
        String k = randomHex(32), iv = randomHex(4);
        try (SecureTransport.MediaCipher tx = new SecureTransport.MediaCipher(k, iv, 1);
             SecureTransport.MediaCipher rx = new SecureTransport.MediaCipher(k, iv, 1)) {
            Field next = SecureTransport.MediaCipher.class.getDeclaredField("next");
            next.setAccessible(true);
            next.setLong(tx, 0xffffffffL); // move forward, never reuse an IV
            byte[] p = tx.seal(frame(4, 22, true));
            check(rx.open(p,0,p.length) != null && rx.open(p,0,p.length) == null, "counter ceiling & replay");
            try {
                tx.seal(frame(5, 33, true));
                throw new AssertionError("counter wrapped");
            } catch (GeneralSecurityException expected) { checks++; }
        }
    }
    public static void main(String[] args) throws Exception {
        byte[] old = stream(null, true);
        stream(old, false);
        boundary();
        System.out.println("Encrypted UDP, repaired original, replay, counter, SR and reconnect: " + checks + " checks");
    }
}
