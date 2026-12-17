package android.os;
public final class SystemClock {
    public static volatile long modeledMs = -1;
    public static long uptimeMillis() { return modeledMs<0 ? System.nanoTime()/1_000_000 : modeledMs; }
    public static long elapsedRealtime() { return uptimeMillis(); }
}
