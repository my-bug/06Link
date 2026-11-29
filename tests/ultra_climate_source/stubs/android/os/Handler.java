package android.os;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

public class Handler {
    private final Looper looper;
    public Handler(Looper looper) { this.looper = looper; }
    public boolean post(Runnable run) { return postDelayed(run, 0); }
    public boolean postDelayed(Runnable run, long ms) {
        try { looper.queue.schedule(run, ms, TimeUnit.MILLISECONDS); return true; }
        catch (RejectedExecutionException stopped) { return false; }
    }
}
