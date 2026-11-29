package com.shilapi.xcertplay;

import android.content.Context;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Owns one CarPlay session's connection to the original E01 climate service. */
public final class E01ClimateBridge {
    private final E01ClimateSource source;
    private final Object messages = new Object();
    private volatile boolean closed;
    private volatile E01ClimateProtocol protocol;
    private volatile E01ClimateWire.Output output;
    private Map<String, Object> vehicleInfo;
    private ScheduledExecutorService updates;
    private boolean resendCurrentState;

    private final Set<String> logged = new HashSet<String>();
    private final File logFile;

    private E01ClimateBridge(E01ClimateSource source, Context context) {
        this.source = source;
        // The public diagnostics view also reads this app-specific, ADB-accessible log.
        File directory = null;
        try {
            directory = context.getExternalFilesDir(null);
            if (directory == null) directory = context.getFilesDir();
        } catch (RuntimeException unavailable) { }
        logFile = directory == null ? null : new File(directory, "06link.log");
    }

    public static E01ClimateBridge prepare(Context context) {
        E01ClimateSource source = E01ClimateSource.open(context);
        return source == null ? null : new E01ClimateBridge(source, context);
    }

    // All event labels are fixed at the call sites. Details contain local descriptor counts only.
    void logOnce(String event, String detail) {
        synchronized (logged) {
            if (closed || logFile == null || !logged.add(event)) return;
            E01LogPolicy.queueSession(logFile, "[空调连接] " + event + detail);
        }
    }

    public boolean activate(E01ClimateWire.Output output) {
        if (closed || output == null) return false;
        if (this.output != null) return true;
        // Negotiation runs on the control worker; allow the first vehicle callback at cold boot.
        E01ClimateSource.Snapshot first = source.awaitInitialSnapshot(1000);
        synchronized (this) {
            if (closed || first == null) return false;
            if (this.output != null) return true;
            start(first, output);
            return true;
        }
    }

    private void start(E01ClimateSource.Snapshot first, E01ClimateWire.Output output) {
        prepareProfile(first);
        protocol.update(first);
        this.output = output;
        updates = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "06Link-Climate-Updates");
            thread.setDaemon(true);
            return thread;
        });
        updates.scheduleWithFixedDelay(this::publish, 1, 1, TimeUnit.SECONDS);
    }

    // Called with the bridge lock. Both discovery and activation use the same accessory IDs.
    private void prepareProfile(E01ClimateSource.Snapshot first) {
        if (protocol != null) return;
        protocol = new E01ClimateProtocol(first, (field, value) ->
                !closed && output != null && source.request(field, value));
        vehicleInfo = Collections.<String, Object>singletonMap("vehicleStateProtocolInfo", protocol.info());
    }

    public synchronized Map<String, Object> info() {
        if (closed) return Collections.emptyMap();
        if (output != null) return vehicleInfo;
        E01ClimateSource.Snapshot current = source.snapshot();
        if (current == null) return Collections.emptyMap();
        prepareProfile(current);
        return vehicleInfo;
    }

    public void receive(boolean high, byte[] body, E01ClimateWire.Output replyTo) {
        synchronized (messages) {
            E01ClimateProtocol current = protocol;
            if (closed || output == null || current == null || body == null || replyTo == null) return;
            byte[] reply = current.receive(body, this::logRequest);
            if (!closed && reply != null) replyTo.send(high, reply);
        }
    }

    private void logRequest(String event) {
        logOnce(event, "");
    }

    private void publish() {
        synchronized (messages) {
            E01ClimateProtocol current = protocol;
            if (closed || current == null) return;
            byte[] notification = current.update(source.snapshot(), resendCurrentState);
            if (!closed && notification != null) {
                // The next connected lane needs the latest readings, even if the car changed offline.
                resendCurrentState = !output.send(true, notification);
            }
        }
    }

    // Shutdown never waits behind a write to a disconnected phone.
    public synchronized void close() {
        if (closed) return;
        closed = true;
        protocol = null;
        vehicleInfo = null;
        if (updates != null) updates.shutdownNow();
        source.close();
    }
}
