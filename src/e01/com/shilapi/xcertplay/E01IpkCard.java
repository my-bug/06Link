package com.shilapi.xcertplay;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.SystemClock;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;

/** Publishes CarPlay guidance through the E01 instrument service. Owned by the cluster worker. */
final class E01IpkCard {
    private static final String API = "com.ecarx.xui.adaptapi.diminteraction.";
    private static final String PACKAGE = "com.neusoft.shockwave.instrumentserver";
    private static final String SERVICE = API + "NaviService";
    private static final String INTERFACE = API + "INaviTransListener";
    private static final long BIND_RETRY_MS = 5000;
    private static final long WRITE_RETRY_MS = 3000;
    private static final int[] NO_LANES = new int[0];

    private Context context;
    private Connection connection;
    private OemApi api;
    private IBinder endpoint;
    private Object listener;
    private boolean owned;
    private byte[][] acceptedPackets;
    private int[] acceptedLanes;
    private int acceptedRevision, stopFailures;
    private Snapshot acceptedSnapshot;
    private long publishedAt, nextBind, nextWrite, nextStop;
    private String lastState = "";

    // Callbacks write only to their own Connection. A late callback after unbind
    // cannot resurrect this session or publish anything.
    private static final class Connection implements ServiceConnection {
        volatile IBinder binder;
        @Override public void onServiceConnected(ComponentName name, IBinder service) { binder = service; }
        @Override public void onServiceDisconnected(ComponentName name) { binder = null; }
    }

    void invalidate() {
        acceptedPackets = null;
        acceptedSnapshot = null;
        nextWrite = 0;
    }

    boolean update(Context c, byte[][] packets, int revision, int[] laneIcons, long now) {
        if (c == null) return false;
        IBinder binder = getBinder(c, now);
        if (binder == null) return false;
        if (endpoint != binder) {
            endpoint = binder;
            listener = null;
            owned = false;
            invalidate();
        }
        if (acceptedPackets != null && revision == acceptedRevision
                && Arrays.deepEquals(acceptedPackets, packets) && Arrays.equals(acceptedLanes, laneIcons)) return true;
        if (now < nextWrite) return false;
        Snapshot snapshot = decode(packets);
        if (acceptedSnapshot != null && now - publishedAt < 1000 && Arrays.equals(acceptedLanes, laneIcons)
                && snapshot.icon == acceptedSnapshot.icon && snapshot.text.equals(acceptedSnapshot.text)) return false;
        try {
            if (listener == null) {
                if (!INTERFACE.equals(binder.getInterfaceDescriptor()))
                    throw new IllegalStateException("unexpected instrument service");
                if (api == null) api = new OemApi(context.getClassLoader());
                listener = api.asInterface.invoke(null, binder);
                if (listener == null) throw new IllegalStateException("missing instrument publisher");
            }
            Object model = api.model(snapshot, 1, laneIcons);
            // Delivery can precede a lost binder reply. Remember the obligation to clear it.
            owned = true;
            api.update.invoke(listener, model);
            acceptedPackets = packets;
            acceptedSnapshot = snapshot;
            acceptedLanes = laneIcons.clone();
            acceptedRevision = revision;
            publishedAt = now;
            nextStop = 0;
            stopFailures = 0;
            state("已接管原厂路口卡片");
            return true;
        } catch (Exception | LinkageError error) {
            invalidate();
            nextWrite = now + WRITE_RETRY_MS;
            state("提交失败 " + error.getClass().getSimpleName());
            return false;
        }
    }

    private IBinder getBinder(Context c, long now) {
        IBinder binder = connection == null ? null : connection.binder;
        if (binder != null && binder.isBinderAlive()) return binder;
        if (now < nextBind) return null;
        unbind();
        nextBind = now + BIND_RETRY_MS;
        Context app = c.getApplicationContext();
        context = app != null ? app : c;
        Connection candidate = new Connection();
        Intent intent = new Intent(SERVICE).setClassName(PACKAGE, SERVICE);
        try {
            if (context.bindService(intent, candidate, Context.BIND_AUTO_CREATE)) {
                connection = candidate;
                state("等待原厂仪表服务连接");
            } else state("原厂仪表服务暂不可用");
        } catch (RuntimeException error) {
            state("绑定失败 " + error.getClass().getSimpleName());
        }
        return null;
    }

    /** On failure the caller retries on the worker. Never start an idle service just to clear it. */
    boolean close() {
        if (owned && endpoint != null && endpoint.isBinderAlive()) {
            long now = SystemClock.elapsedRealtime();
            if (now < nextStop) return false;
            try {
                api.update.invoke(listener, api.model(new Snapshot(), 0, NO_LANES));
                state("已释放原厂路口卡片");
            } catch (Exception | LinkageError error) {
                if (++stopFailures == 1) {
                    nextStop = now + WRITE_RETRY_MS;
                    state("释放失败，等待重试");
                    return false;
                }
                state("释放未确认，结束绑定");
            }
        }
        unbind();
        endpoint = null;
        listener = null;
        owned = false;
        stopFailures = 0;
        nextBind = nextStop = 0;
        invalidate();
        return true;
    }

    private void unbind() {
        Connection old = connection;
        connection = null;
        if (old != null) {
            try { context.unbindService(old); }
            catch (IllegalArgumentException error) { state("原厂仪表服务已解绑"); }
        }
    }

    /** Resolve the OEM API from the E01 framework, using its typed proxy and Parcelable together. */
    private static final class OemApi {
        final Constructor<?> newModel;
        final Method asInterface, update, setNavigation, setArea, setLanes;

        OemApi(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> modelType = Class.forName(API + "NaviInfoModel", true, loader);
            Class<?> contract = Class.forName(INTERFACE, true, loader);
            Class<?> stub = Class.forName(INTERFACE + "$Stub", true, loader);
            newModel = modelType.getConstructor();
            asInterface = stub.getMethod("asInterface", IBinder.class);
            update = contract.getMethod("updateNavigationInfo", modelType);
            setNavigation = modelType.getMethod("setNavigationInfo", int.class, long.class,
                    long.class, long.class, String.class, int.class, int.class);
            setArea = modelType.getMethod("setAreaInfo", int.class, String.class, int.class, int.class);
            setLanes = modelType.getMethod("setLaneInfo", ArrayList.class, HashMap.class, int.class);
        }

        Object model(Snapshot s, int status, int[] icons) throws ReflectiveOperationException {
            Object result = newModel.newInstance();
            setNavigation.invoke(result, ecarxIcon(s.icon), s.remaining, s.next, s.seconds, s.text, status, 0);
            // The original service publishes service-area and lane data on every update.
            // -1 encodes its "no service area" marker. Lane numbers index an eight-slot array.
            setArea.invoke(result, -1, "", -1, -1);
            ArrayList<Integer> lanes = new ArrayList<>();
            HashMap<Integer, Integer> laneIcons = new HashMap<>();
            if (icons.length > 8) throw new IllegalArgumentException("lane count");
            for (int index = 0; index < icons.length; index++) {
                if (icons[index] < 0 || icons[index] >= 0x54) throw new IllegalArgumentException("lane icon");
                lanes.add(index);
                laneIcons.put(index, icons[index]);
            }
            setLanes.invoke(result, lanes, laneIcons, lanes.size());
            return result;
        }
    }

    private static final class Snapshot {
        int icon;
        long remaining, next, seconds;
        String text = "";
    }

    /** Keep the same icon, units and UTF-16 road text as 06Link's existing instrument output. */
    private static Snapshot decode(byte[][] packets) {
        Snapshot snapshot = new Snapshot();
        int remainingUnit = 1, nextUnit = 1;
        StringBuilder text = new StringBuilder();
        for (byte[] packet : packets) {
            switch (packet[0] & 255) {
                case 7: snapshot.icon = packet[1] & 255; break;
                case 8: remainingUnit = packet[1] & 255; break;
                case 9: snapshot.remaining = meters(packet, remainingUnit); break;
                case 10: nextUnit = packet[1] & 255; break;
                case 11: snapshot.next = meters(packet, nextUnit); break;
                case 12: snapshot.seconds = word(packet) * 60L; break;
                case 14:
                    for (int i = 3; i + 1 < packet.length; i += 2)
                        text.append((char)((packet[i] & 255) | ((packet[i + 1] & 255) << 8)));
                    break;
                default: break;
            }
        }
        snapshot.text = text.toString();
        return snapshot;
    }

    private static int word(byte[] packet) { return ((packet[1] & 255) << 8) | (packet[2] & 255); }
    private static long meters(byte[] packet, int unit) {
        int value = word(packet);
        return unit == 0 ? value * 100L : value / 10L;
    }

    private static int ecarxIcon(int icon) {
        if (icon >= 1 && icon <= 10) return icon + 100;
        if (icon >= 11 && icon <= 20) return icon + 110;
        if (icon >= 25 && icon <= 34) return icon + 106;
        switch (icon) {
            case 23: return 115;
            case 35: return 111;
            case 36: return 112;
            case 37: return 117;
            case 38: return 118;
            case 39: return 119;
            default: return 0;
        }
    }

    private void state(String message) {
        if (!message.equals(lastState)) {
            lastState = message;
            E01ClusterMode.displayConfigured("[仪表卡片] " + message);
        }
    }
}
