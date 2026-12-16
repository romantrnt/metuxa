package com.metashare.client;

import java.util.Map;
import java.util.TreeMap;

/** Inject identical sequences and event times. No sleeps, no media, no clocks
 * from another device. The baseline predicate is the one in v0.4.2.
 */
public final class DeadlineReplay {
    private static final long MS = 1_000_000L;
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("check " + checks);
        ++checks;
    }
    private static final class Replay {
        final boolean legacy;
        private final TreeMap<Long,Long> old = new TreeMap<>();
        private final VideoReorder<Long> actual = new VideoReorder<>();
        private long next;
        int useful, late;
        final StreamTimings.Window waits = new StreamTimings.Window();
        final StreamTimings.Window onTime = new StreamTimings.Window();
        final StreamTimings.Window tooLate = new StreamTimings.Window();

        Replay(boolean legacy) { this.legacy = legacy; }

        private boolean present() { return legacy ? !old.isEmpty() : !actual.empty(); }

        private Map.Entry<Long,Long> pop(long now) {
            if (!legacy) return actual.poll(next,now);
            var e = old.firstEntry();
            return (e.getKey()==next || old.size()>512 || now-e.getValue()>=30*MS)
                    ? old.pollFirstEntry() : null;
        }
        private void drain(long t) {
            while (present()) {
                Map.Entry<Long,Long> p = pop(t);
                if (p == null) break;
                check(p.getKey()>=next);
                next = p.getKey()+1;
            }
        }
        void trace(long first, long begin, int rtt) {
            next=first;
            int held = -1;
            for (int ms=0;ms<=150;ms++) {
                long t = begin+ms*MS;
                drain(t);
                int step = switch(ms) {
                    case 0 -> 4;
                    case 9 -> 3;
                    case 20 -> 2;
                    case 29 -> 1;
                    default -> -1;
                };
                if (step>0) {
                    if (legacy) old.put(first+step,t);
                    else actual.put(first+step,t,t);
                }
                if (ms==rtt) {
                    if (next==first) {
                        ++next;
                        ++useful;
                        onTime.addNs(t-begin);
                    } else {
                        ++late;
                        tooLate.addNs(t-begin);
                    }
                }
                drain(t);
                if (held<0 && next>first) held=ms;
            }
            check(next==first+5 && !present());
            waits.addNs(held*MS);
        }

        public String toString() {
            return "useful="+useful+" late="+late+" repair="+onTime.summary()+
                    " late_rtx="+tooLate.summary()+" unblock="+waits.summary();
        }
    }

    public static void main(String[] args) {
        int[] rtts = {20,24,28,32,36,100,110,120,130,140};
        Replay old=new Replay(true), revised=new Replay(false);
        for (int i=0;i<100;i++) {
            long seq = 65532 + i*8L;
            // Include signed nanoTime wrap-around.
            long t = Long.MAX_VALUE - (50-i*200L)*MS;
            old.trace(seq,t,rtts[i%rtts.length]);
            revised.trace(seq,t,rtts[i%rtts.length]);
        }
        check(old.useful==50 && old.late==50 && revised.useful==30 && revised.late==70);
        check(old.waits.summary().equals("36000/59000/59000(n=100)"));
        check(revised.waits.summary().equals("30000/30000/30000(n=100)"));
        check(old.onTime.summary().equals("28000/36000/36000(n=50)"));
        check(revised.onTime.summary().equals("24000/28000/28000(n=30)"));
        check(old.tooLate.summary().equals("120000/140000/140000(n=50)"));
        check(revised.tooLate.summary().equals("110000/140000/140000(n=70)"));
        System.out.println("Injected reverse bursts, p50/95/99_us");
        System.out.println("legacy "+old);
        System.out.println("bounded "+revised);
        // Separate deadlines for independently detected holes on the same peer,
        // immediate progress for a second peer, no global waits, no reset by dup.
        VideoReorder<Integer> a=new VideoReorder<>(), b=new VideoReorder<>();
        a.put(65535,1,0);
        a.put(65537,2,9*MS);
        a.put(65539,3,21*MS);
        check(a.poll(65534,29*MS)==null && !a.expired(30*MS-1));
        b.put(3,4,29*MS);
        check(b.poll(3,29*MS).getValue()==4 && b.empty());
        check(a.expired(30*MS) && a.poll(65534,30*MS).getValue()==1);
        check(a.poll(65536,30*MS)==null && a.timeoutMs(30*MS)==9);
        check(a.poll(65536,39*MS).getValue()==2);
        check(a.poll(65538,50*MS)==null && a.poll(65538,51*MS).getValue()==3);
        check(a.empty());
        System.out.println("Deadline replay: "+checks+" checks");
    }
}
