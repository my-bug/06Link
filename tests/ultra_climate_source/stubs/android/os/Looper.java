package android.os;

import java.util.concurrent.ScheduledThreadPoolExecutor;

public final class Looper {
    public static Looper myLooper() { return null; }
    public static Looper getMainLooper() { return null; }
    final ScheduledThreadPoolExecutor queue = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r);
        t.setDaemon(true);
        return t;
    });
}
