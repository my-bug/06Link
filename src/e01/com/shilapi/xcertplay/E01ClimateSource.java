package com.shilapi.xcertplay;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One CarPlay session's connection to the E01 framework's public climate API. */
public final class E01ClimateSource {
    private static final String SDK = "com.ecarx.xui.adaptapi.hvac.";
    private final HandlerThread thread;
    private final Handler handler;
    private volatile Snapshot current;
    private volatile boolean closed;
    private boolean initialWaitUsed, validFrameSeen, hasEndStops;
    private final Map<String, Object> airReadings = new LinkedHashMap<>();
    private Class<?> airType;
    private boolean indoorPm, outdoorPm;

    // These objects belong to the worker Looper. The OEM AcBean creates its Handler there.
    private Object hvac, callback;
    private Class<?> hvacType, callbackType, stateType;
    private boolean available, driverSupported, passengerSupported, fanSupported, acSupported;
    private double minC, maxC, stepC;
    private int maxFan;

    // ROM uses face=1, legs=2, glass=4. CarPlay uses middle=16, lower=4, window=1.
    private static final int[] VENT_MASK = {0, 16, 4, 20, 1, 17, 5, 21};
    private static final int OEM_LOW = 0x7ffffffd;
    private final Map<Control, Binding> controls = new EnumMap<>(Control.class);
    private Boolean syncInFlight, syncDesired;
    private long syncDeadline;

    // Controls exposed by the BX11 factory climate screen. The shared SDK covers other models too.
    private enum Control {
        POWER("hvacOn", null, "isHvacOn", "setHavcPower"),
        AUTO("autoOn", "TYPE_AIR_CONDITIONER_AUTO", "isAirConditionerAutoModeOn", "setAirCoditionerAutoMode"),
        RECIRC("recircOn", null, "getLoopMode", "setLoopMode"),
        SYNC("syncOn", "TYPE_DUAL", "isDualAreaSeparatelyControllOn", "setDual"),
        FRONT("frontDefrost", "TYPE_FRONT_DEFROST", "isFrontDefrosting", "setFrontDefrosting"),
        REAR("rearDefrost", "TYPE_REAR_DEFROST", "isRearDefrosting", "setRearDefrosting"),
        MAX_AC("maxAcOn", "TYPE_AC_MAX", "isAcMax", "setAcMax"),
        ECO("acEco", "TYPE_ECO_SWITCH", "isAcEco", "setAcEco"),
        AQS("aqsOn", "TYPE_AQS", "isAqsOn", "setAQS"),
        ION("ionOn", "TYPE_ION", "getIonsMode", "setIonsMode"),
        PM_WARNING("pmWarningOn", "TYPE_PM25_WARNING", "getPM2_5SendorState", "setPm25Warning"),
        DIRECTION("ventMask", null, "getBlowingMode", "setBlowingMode"),
        LEFT_HEAT("driverSeatHeat", "TYPE_SEAT_HEATER", "getSeatHeatingLevel", "setSeatHeating", 1),
        RIGHT_HEAT("passengerSeatHeat", "TYPE_SEAT_HEATER", "getSeatHeatingLevel", "setSeatHeating", 4);

        final String field, capability, read, write;
        final int zone;
        Control(String field, String capability, String read, String write) {
            this(field, capability, read, write, 0);
        }
        Control(String field, String capability, String read, String write, int zone) {
            this.field = field;
            this.capability = capability;
            this.read = read;
            this.write = write;
            this.zone = zone;
        }
        static Control named(String field) {
            for (Control control : values()) if (control.field.equals(field)) return control;
            return null;
        }
    }

    private static final class Binding {
        final Method reader, writer;
        final List<Integer> directions;
        Binding(Method reader, Method writer, List<Integer> directions) {
            this.reader = reader;
            this.writer = writer;
            this.directions = directions;
        }
    }

    public static final class Snapshot {
        public final Double driverC, passengerC;
        public final Integer fanLevel;
        public final Boolean acOn, hvacOn;
        public final double minC, maxC, stepC;
        public final int maxFan;

        public final Map<String, Object> extras;

        Snapshot(Double driver, Double passenger, Integer fan, Boolean ac, Boolean power,
                 double min, double max, double step, int maxFan) {
            this(driver, passenger, fan, ac, power, min, max, step, maxFan, Collections.<String, Object>emptyMap());
        }

        Snapshot(Double driver, Double passenger, Integer fan, Boolean ac, Boolean power,
                 double min, double max, double step, int maxFan, Map<String, Object> extra) {
            Map<String, Object> copy = new LinkedHashMap<>(extra);
            Object modes = copy.get("ventModes");
            if (modes instanceof List)
                copy.put("ventModes", Collections.unmodifiableList(new ArrayList<>((List<?>)modes)));
            extras = Collections.unmodifiableMap(copy);
            driverC = driver;
            passengerC = passenger;
            fanLevel = fan;
            acOn = ac;
            hvacOn = power;
            minC = min;
            maxC = max;
            stepC = step;
            this.maxFan = maxFan;
        }

        boolean accepts(String field, double value) {
            if ("driverC".equals(field) || "passengerC".equals(field)) {
                boolean present = ("driverC".equals(field) ? driverC : passengerC) != null;
                return present && onScale(value, minC, maxC, stepC);
            }
            if ("fanLevel".equals(field))
                return fanLevel != null && value >= 0 && value <= maxFan && value == (int)value;
            if ("acOn".equals(field)) return acOn != null && (value == 0 || value == 1);
            Control control = Control.named(field);
            if (control == null || value != (int)value) return false;
            if (control == Control.POWER)
                return hvacOn != null && Boolean.TRUE.equals(extras.get("powerWritable")) && (value == 0 || value == 1);
            if (control == Control.DIRECTION) {
                Object modes = extras.get("ventModes");
                return modes instanceof List && ((List<?>)modes).contains((int)value);
            }
            if (!extras.containsKey(field)) return false;
            if (control.zone != 0) {
                Object max = extras.get(field + "Max");
                return max instanceof Integer && value >= 0 && value <= (Integer)max;
            }
            return value == 0 || value == 1;
        }
    }

    private E01ClimateSource() {
        thread = new HandlerThread("06Link-climate");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    /** Starts the OEM reader asynchronously. snapshot() stays null until the car replies. */
    public static E01ClimateSource open(Context context) {
        if (context == null || Build.VERSION.SDK_INT != 22 || !"E01".equals(Build.MODEL)
                || !"BX11QJ".equals(Build.DEVICE)) return null;
        Context app = context.getApplicationContext();
        E01ClimateSource source = new E01ClimateSource();
        source.handler.post(() -> source.connect(app));
        return source;
    }

    private void connect(Context app) {
        if (closed) return;
        try {
            hvacType = Class.forName(SDK + "Hvac");
            callbackType = Class.forName(SDK + "IHvacCallback");
            stateType = Class.forName(SDK + "IHvacState");
            callback = Proxy.newProxyInstance(callbackType.getClassLoader(), new Class<?>[]{callbackType},
                    (proxy, method, args) -> onCallback(proxy, method, args));
            hvac = hvacType.getMethod("create", Context.class).invoke(null, app);
            if (hvac == null) throw new IllegalStateException("OEM API unavailable");
            double[] range = (double[])call("getLeftTemperatureRange");
            stepC = (Double)call("getTemperatureAdjustStepping");
            if (range == null || range.length != 2 || !(range[0] > 0 && range[0] < range[1]
                    && range[1] < 60 && stepC > 0 && stepC <= range[1] - range[0]))
                throw new IllegalStateException("invalid OEM temperature range");
            // The E01 publishes numeric steps 17.5..31.5, with raw 0/30 reserved for LO/HI.
            hasEndStops = range[0] == 17.5 && range[1] == 31.5 && stepC == 0.5;
            minC = hasEndStops ? 17.0 : range[0];
            maxC = hasEndStops ? 32.0 : range[1];
            driverSupported = supports("TYPE_LEFT_TEMPERATURE");
            passengerSupported = Boolean.TRUE.equals(call("isSupportDual"))
                    && supports("TYPE_RIGHT_TEMPERATURE");
            if (passengerSupported) {
                double[] right = (double[])call("getRightTemperatureRange");
                passengerSupported = right != null && right.length == 2 && right[0] == range[0] && right[1] == range[1];
            }
            maxFan = (Integer)call("getMaxBlowingLevel");
            fanSupported = maxFan > 0 && maxFan <= 8 && supports("TYPE_FAN_SPEED");
            acSupported = supports("TYPE_AC");
            try {
                airType = Class.forName(SDK + "IAQSState");
                if (optionalSupport("TYPE_PM25_WARNING")) {
                    indoorPm = optionalSupport("TYPE_INDOOR_PM25");
                    outdoorPm = optionalSupport("TYPE_AMBIENT_PM25");
                }
            } catch (ClassNotFoundException | LinkageError unavailable) { }
            for (Control control : Control.values()) {
                try {
                    Binding binding = bind(control);
                    if (binding != null) controls.put(control, binding);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
                    Log.w("06Link", "原车空调未提供 " + control.field);
                }
            }
            hvacType.getMethod("setCallback", callbackType).invoke(hvac, callback);
            initialRead(0);
        } catch (Exception | LinkageError unavailable) {
            fail(unavailable);
        }
    }

    private void initialRead(int attempt) {
        if (closed || current != null) return;
        refresh();
        if (!closed && current == null && attempt < 3)
            handler.postDelayed(() -> initialRead(attempt + 1), 1000);
    }

    private boolean supports(String constant) throws ReflectiveOperationException {
        int function = stateType.getField(constant).getInt(null);
        Object status = hvacType.getMethod("isFunctionSupported", int.class).invoke(hvac, function);
        return active(status);
    }

    private boolean optionalSupport(String capability) {
        try { return supports(capability); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return false; }
    }

    private static boolean active(Object status) {
        return status instanceof Enum && "active".equals(((Enum<?>)status).name());
    }

    private static boolean supportsCombinedFaceAndWindshield() {
        // The BX11 climate screen uses configuration 0xf5 in addition to SDK mode support.
        try {
            Class<?> config = Class.forName("com.neusoft.optimus.utility.offlineconfig.OfflineConfig");
            return Integer.valueOf(1).equals(config.getMethod("getE01OfflineConfig", int.class).invoke(null, 0xf5));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private Binding bind(Control control) throws ReflectiveOperationException {
        Class<?> argument = boolean.class;
        List<Integer> directions = null;
        if (control.zone != 0) {
            int function = stateType.getField(control.capability).getInt(null);
            if (!active(hvacType.getMethod("isFunctionSupportedByTarget", int.class, int.class)
                    .invoke(hvac, function, control.zone))) return null;
            // The manual heater cycles through OFF, LOW, MID and MAX.
            return new Binding(stateType.getMethod(control.read, int.class),
                    hvacType.getMethod(control.write, int.class, int.class), null);
        }
        if (control.capability != null && !supports(control.capability)) return null;
        if (control == Control.SYNC && !passengerSupported) return null;
        if (control == Control.AQS || control == Control.PM_WARNING) {
            return airType == null ? null : new Binding(airType.getMethod(control.read),
                    hvacType.getMethod(control.write, boolean.class), null);
        }
        if (control == Control.ION || control == Control.RECIRC || control == Control.DIRECTION) argument = int.class;
        if (control == Control.DIRECTION) {
            directions = new ArrayList<>();
            Method supported = hvacType.getMethod("isSupportBlowingMode", int.class);
            boolean faceAndWindshield = supportsCombinedFaceAndWindshield();
            for (int mode = 1; mode < VENT_MASK.length; mode++) {
                if (!faceAndWindshield && (mode == 5 || mode == 7)) continue;
                if (active(supported.invoke(hvac, mode))) directions.add(VENT_MASK[mode]);
            }
            if (directions.isEmpty()) return null;
        }
        return new Binding(stateType.getMethod(control.read), hvacType.getMethod(control.write, argument), directions);
    }

    private Map<String, Object> optionalValues(Object state) {
        Map<String, Object> out = new LinkedHashMap<>(airReadings);
        // Equipment is known once both OEM methods bind, even when a particular read fails.
        if (controls.containsKey(Control.REAR)) out.put("rearDefrostSupported", true);
        if (indoorPm) out.put("indoorPm25Supported", true);
        if (outdoorPm) out.put("outdoorPm25Supported", true);
        for (Map.Entry<Control, Binding> entry : controls.entrySet()) {
            Control control = entry.getKey();
            Binding binding = entry.getValue();
            try {
                if (control == Control.POWER) {
                    out.put("powerWritable", true);
                    continue;
                }
                if (control == Control.AQS || control == Control.PM_WARNING) continue;
                Object value;
                if (control.zone != 0) {
                    int raw = (Integer)binding.reader.invoke(state, control.zone);
                    int level = raw == 0 ? 0 : raw >= OEM_LOW ? raw - OEM_LOW + 1 : -1;
                    if (level < 0 || level > 3) continue;
                    value = level;
                    out.put(control.field + "Max", 3);
                } else {
                    value = binding.reader.invoke(state);
                    if (control == Control.RECIRC) {
                        if (!Integer.valueOf(2).equals(value) && !Integer.valueOf(4).equals(value)) continue;
                        value = Integer.valueOf(4).equals(value);
                    } else if (control == Control.ION) {
                        if (!Integer.valueOf(0).equals(value) && !Integer.valueOf(0x80).equals(value)) continue;
                        value = Integer.valueOf(0x80).equals(value);
                    } else if (control == Control.DIRECTION) {
                        out.put("ventModes", binding.directions);
                        int mode = (Integer)value;
                        if (mode <= 0 || mode >= VENT_MASK.length || !binding.directions.contains(VENT_MASK[mode])) continue;
                        value = VENT_MASK[mode];
                    } else if (control == Control.SYNC) {
                        value = !(Boolean)value;
                    }
                }
                out.put(control.field, value);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // An optional equipment reading may disappear independently of the main HVAC frame.
            }
        }
        return out;
    }

    private void readAirState(Object state) {
        airReadings.clear();
        if (state == null || airType == null) return;
        Binding aqs = controls.get(Control.AQS);
        if (aqs != null) {
            try { airReadings.put("aqsOn", (Boolean)aqs.reader.invoke(state)); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { }
        }
        Integer sensor = airValue(state, "getPM2_5SendorState");
        // PM25View allows switching off while sampling (1) or displaying (2), and on from idle (3).
        if (controls.containsKey(Control.PM_WARNING) && sensor != null && sensor >= 1 && sensor <= 3)
            airReadings.put("pmWarningOn", sensor != 3);
        if (Integer.valueOf(2).equals(sensor)) {
            if (indoorPm) addAirReading(state, "indoorPm25", "getPM2_5AQI", 0, 999);
            if (outdoorPm) addAirReading(state, "outdoorPm25", "getAmbientPM2_5AQI", 0, 999);
        }
    }

    private Integer airValue(Object state, String method) {
        try { return (Integer)airType.getMethod(method).invoke(state); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
    }

    private void addAirReading(Object state, String field, String method, int min, int max) {
        Integer value = airValue(state, method);
        if (value != null && value >= min && value <= max) airReadings.put(field, value);
    }

    private void clearReadings() {
        current = null;
        validFrameSeen = false;
        syncInFlight = syncDesired = null;
        airReadings.clear();
    }

    private Object call(String name) throws Exception {
        return hvacType.getMethod(name).invoke(hvac);
    }

    private void refresh() {
        if (closed) return;
        try {
            available = Boolean.TRUE.equals(call("isHavcAvailable"));
            if (available) {
                if (airType != null && (indoorPm || outdoorPm || controls.containsKey(Control.AQS)
                        || controls.containsKey(Control.PM_WARNING))) {
                    try { readAirState(call("getAQSState")); }
                    catch (Exception | LinkageError unavailable) { airReadings.clear(); }
                }
                publish(call("getHvacState"));
            } else clearReadings();
        } catch (Exception | LinkageError unavailable) {
            fail(unavailable);
        }
    }

    private Object onCallback(Object proxy, Method method, Object[] args) {
        String name = method.getName();
        if ("equals".equals(name)) return args != null && proxy == args[0];
        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
        if ("toString".equals(name)) return "06Link climate listener";
        if (closed || args == null || args.length != 1) return null;
        if ("onHvacAvailable".equals(name)) {
            if (Boolean.TRUE.equals(args[0])) handler.post(() -> { if (!available) refresh(); });
            else handler.post(() -> { available = false; clearReadings(); });
        } else if ("onAQSStateChanged".equals(name)) {
            Object air = args[0];
            handler.post(() -> {
                if (!closed && available) {
                    readAirState(air);
                    try { publish(call("getHvacState")); }
                    catch (Exception | LinkageError unavailable) { fail(unavailable); }
                }
            });
        } else if ("onStateChanged".equals(name)) {
            Object state = args[0];
            handler.post(() -> {
                if (!closed && available) {
                    try { publish(state); }
                    catch (Exception | LinkageError unavailable) { fail(unavailable); }
                }
            });
        }
        return null;
    }

    private static boolean onScale(double v, double lo, double hi, double step) {
        if (!(v >= lo && v <= hi)) return false;
        double increments = (v - lo) / step;
        return Math.abs(increments - Math.rint(increments)) < 0.000001;
    }

    private void publish(Object state) throws Exception {
        if (state == null || closed) { clearReadings(); return; }
        if (Boolean.TRUE.equals(stateType.getMethod("isACLostConnection").invoke(state))) { clearReadings(); return; }
        Double driver = driverSupported ? (Double)stateType.getMethod("getLeftAreaTemperature").invoke(state) : null;
        Double passenger = passengerSupported ? (Double)stateType.getMethod("getRightAreaTemperature").invoke(state) : null;
        if (driver != null && !onScale(driver, minC, maxC, stepC)) driver = null;
        if (passenger != null && !onScale(passenger, minC, maxC, stepC)) passenger = null;
        Integer fan = fanSupported ? (Integer)stateType.getMethod("getBlowingLevel").invoke(state) : null;
        if (fan != null && (fan < 0 || fan > maxFan)) fan = null;
        Boolean ac = acSupported ? (Boolean)stateType.getMethod("isAcOn").invoke(state) : null;
        Boolean power = (Boolean)stateType.getMethod("isHvacOn").invoke(state);
        // The two temperatures, fan, A/C and power share the OEM HVAC status frame.
        // Its uninitialized object reads 17°C, fan 0, A/C off and power off.
        // After the first valid frame, both zones may legitimately be at LO with power off.
        boolean driverUninitialized = driver == null || (hasEndStops && driver == minC);
        boolean passengerUninitialized = passenger == null || (hasEndStops && passenger == minC);
        if (!validFrameSeen && driverUninitialized && passengerUninitialized && (fan == null || fan == 0)
                && !Boolean.TRUE.equals(ac) && !Boolean.TRUE.equals(power)) {
            current = null;
            return;
        }
        validFrameSeen = true;
        Snapshot published = new Snapshot(driver, passenger, fan, ac, power, minC, maxC, stepC, maxFan, optionalValues(state));
        synchronized (this) {
            if (closed) return;
            current = published;
            initialWaitUsed = true;
            notifyAll();
        }
        if (syncInFlight != null && SystemClock.uptimeMillis() > syncDeadline) syncInFlight = syncDesired = null;
        if (!closed && syncInFlight != null && syncInFlight.equals(published.extras.get("syncOn"))) {
            syncInFlight = null;
            if (syncDesired != null && !syncDesired.equals(published.extras.get("syncOn")))
                writeSync(syncDesired);
        }
    }

    public Snapshot snapshot() { return closed ? null : current; }

    /** Gives a negotiating session one bounded wait for the initial OEM reading. */
    public synchronized Snapshot awaitInitialSnapshot(long timeoutMillis) {
        Looper caller = Looper.myLooper();
        if (closed || initialWaitUsed || timeoutMillis <= 0
                || (caller != null && (caller == Looper.getMainLooper() || caller == thread.getLooper())))
            return snapshot();
        initialWaitUsed = true;
        long remaining = Math.min(timeoutMillis, 1500);
        long deadline = SystemClock.uptimeMillis() + remaining;
        while (current == null && !closed && remaining > 0) {
            try {
                wait(remaining);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
            remaining = deadline - SystemClock.uptimeMillis();
        }
        return snapshot();
    }

    /** True means the worker accepted the request. Only a later vehicle reading changes the display. */
    public boolean request(String field, double value) {
        Snapshot state = snapshot();
        if (state == null || !state.accepts(field, value)) return false;
        long queued = SystemClock.uptimeMillis();
        return handler.post(() -> {
            Snapshot now = snapshot();
            if (now == null || !now.accepts(field, value) || SystemClock.uptimeMillis() - queued > 1000) return;
            try {
                boolean sent;
                switch (field) {
                    case "driverC": sent = set("setLeftAreaTemperature", double.class, value); break;
                    case "passengerC": sent = set("setRightAreaTemperature", double.class, value); break;
                    case "fanLevel": sent = set("setBlowingLevel", int.class, (int)value); break;
                    case "acOn": sent = set("setAc", boolean.class, value == 1); break;
                    default:
                        Control control = Control.named(field);
                        if (control == null) return;
                        try { sent = writeOptional(control, (int)value); }
                        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                            Log.w("06Link", "原车空调未接受 " + field);
                            return;
                        }
                        break;
                }
                if (!sent) Log.w("06Link", "原车未接受空调调节");
                // Re-read the car even if the OEM setter returned true but sent no notification.
                refresh();
            } catch (Exception | LinkageError unavailable) {
                fail(unavailable);
            }
        });
    }

    private boolean writeOptional(Control control, int value) throws ReflectiveOperationException {
        Binding binding = controls.get(control);
        if (binding == null) return false;
        if (control == Control.SYNC) return writeSync(value == 1);
        if (control == Control.ION) return Boolean.TRUE.equals(binding.writer.invoke(hvac, value == 1 ? 0x80 : 0));
        if (control.zone != 0) {
            int raw = value == 0 ? 0 : OEM_LOW + value - 1;
            return Boolean.TRUE.equals(binding.writer.invoke(hvac, raw, control.zone));
        }
        if (control == Control.RECIRC) return Boolean.TRUE.equals(binding.writer.invoke(hvac, value == 1 ? 4 : 2));
        if (control == Control.DIRECTION) {
            for (int mode = 1; mode < VENT_MASK.length; mode++)
                if (VENT_MASK[mode] == value) return Boolean.TRUE.equals(binding.writer.invoke(hvac, mode));
            return false;
        }
        return Boolean.TRUE.equals(binding.writer.invoke(hvac, value == 1));
    }

    // setDual ignores its boolean argument on this ROM and always sends one button press.
    // Coalesce repeated taps until the vehicle acknowledges the preceding press.
    private boolean writeSync(boolean desired) {
        syncDesired = desired;
        try {
            Binding binding = controls.get(Control.SYNC);
            boolean actual = !(Boolean)binding.reader.invoke(call("getHvacState"));
            if (syncInFlight != null && syncInFlight != actual && SystemClock.uptimeMillis() < syncDeadline) return true;
            syncInFlight = null;
            if (actual == desired) return true;
            if (!Boolean.TRUE.equals(binding.writer.invoke(hvac, !desired))) return false;
            syncInFlight = desired;
            syncDeadline = SystemClock.uptimeMillis() + 1500;
            return true;
        } catch (Exception | LinkageError unavailable) {
            return false;
        }
    }

    private boolean set(String name, Class<?> type, Object value) throws Exception {
        return Boolean.TRUE.equals(hvacType.getMethod(name, type).invoke(hvac, value));
    }

    private void fail(Throwable cause) {
        Log.w("06Link", "原车空调接口不可用：" + cause.getClass().getSimpleName());
        close();
    }

    public synchronized void close() {
        if (closed) return;
        closed = true;
        current = null;
        notifyAll();
        handler.post(() -> {
            try {
                if (hvac != null && callback != null)
                    hvacType.getMethod("unsetCallback", callbackType).invoke(hvac, callback);
            } catch (Exception | LinkageError unavailable) {
                Log.w("06Link", "原车空调监听已停止接收");
            } finally {
                callback = null;
                hvac = null;
                thread.quit();
            }
        });
    }
}
