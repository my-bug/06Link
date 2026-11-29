// SPDX-License-Identifier: GPL-3.0-or-later
// Based on LIVI by Lasse Heitgres (https://github.com/f-io/LIVI), via Tarmac v0.5.0.
package com.shilapi.xcertplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One iPhone vehicle-state session, describing only equipment reported by this car. */
public final class E01ClimateProtocol {
    interface RequestObserver {
        void received(String event);
    }
    public interface Commands {
        boolean request(String field, double value);
    }

    private static final long NO_VALUE = -6727;
    private static final long NO_COMMAND = -6735;
    private static final long HVAC_ON = 514;
    private static final long DRIVER_ON = 519;
    private static final long PASSENGER_ON = 533;
    private static final long AC = 515;
    private static final long DRIVER = 520;
    private static final long FAN_ON = 524;
    private static final long FAN = 525;
    private static final long PASSENGER = 534;
    private static final long REAR_DEFROST_SERVICE = 544;
    private static final long REAR_DEFROST_LEVEL = REAR_DEFROST_SERVICE + 1;
    private enum FrontOutlet {
        FACE(570, 16), FEET(575, 4), WINDSHIELD(580, 1);

        final long serviceId;
        final int bit;

        FrontOutlet(long serviceId, int bit) {
            this.serviceId = serviceId;
            this.bit = bit;
        }

        long switchId() { return serviceId + 3; }
        Boolean isOn(int mask) { return mask == 0 ? null : (mask & bit) != 0; }
    }

    // The bridge samples once a second. Keep successive taps relative to the last requested
    // mode while the ECU is catching up, without publishing it as a vehicle reading.
    private static final long VENT_REPLY_WINDOW_NS = 2_000_000_000L;
    private int requestedVentMask;
    private long ventWriteTime;
    private final Set<Integer> earlierVentMasks = new HashSet<>();

    private final Commands commands;
    private E01ClimateSource.Snapshot lastReading;
    private final List<Map<String,Object>> accessories;
    private final Map<Long,Object> readings = new LinkedHashMap<Long,Object>();
    private final Map<Long,String> fields = new LinkedHashMap<Long,String>();
    private final Set<Long> followed = new HashSet<Long>();
    private final Set<Long> reportAgain = new HashSet<Long>();
    private final Map<Long,Object> pending = new LinkedHashMap<Long,Object>();
    private final Map<Long,Long> lastPositiveLevel = new LinkedHashMap<>();
    private static final long SWITCH_TYPE = 0x30000002;
    private final Map<Long,Map<String,Object>> definitions = new LinkedHashMap<>();
    private final double minC, maxC, stepC;
    private final int maxFan;

    public E01ClimateProtocol(E01ClimateSource.Snapshot first, Commands commands) {
        if (first == null) throw new IllegalArgumentException("Missing E01 climate state");
        this.commands = commands;
        lastReading = first;
        minC = first.minC;
        maxC = first.maxC;
        stepC = first.stepC;
        maxFan = first.maxFan;
        List<Map<String,Object>> services = new ArrayList<Map<String,Object>>();
        List<Map<String,Object>> system = new ArrayList<Map<String,Object>>();
        if (first.hvacOn != null)
            system.add(Boolean.TRUE.equals(first.extras.get("powerWritable"))
                ? characteristic(HVAC_ON, 0x31000002, 0, "hvacOn", first.hvacOn)
                : readOnlySwitch(HVAC_ON, 0x31000002, first.hvacOn));
        if (first.acOn != null)
            system.add(characteristic(AC, 0x31000003, 0, "acOn", first.acOn));
        addSwitch(system, 516, 0x31000022, "maxAcOn", first);
        if (!system.isEmpty())
            services.add(map("iid", 513L, "type", 0x11000001L, "characteristics", system));
        if (first.driverC != null)
            services.add(zone(518, DRIVER, "driverC", first.driverC, first.hvacOn, "seat_front_left"));
        if (first.passengerC != null)
            services.add(zone(532, PASSENGER, "passengerC", first.passengerC, first.hvacOn, "seat_front_right"));
        if (first.fanLevel != null && maxFan > 0) {
            Map<String,Object> fan = characteristic(FAN, 0x31000012, 1, "fanLevel", first.fanLevel.longValue());
            range(fan, 0L, (long)maxFan, 1L);
            Map<String,Object> fanOn = characteristic(FAN_ON, SWITCH_TYPE, 0, "fanLevel", first.fanLevel > 0);
            rememberLevel(FAN, first.fanLevel);
            List<Map<String,Object>> fanControls = new ArrayList<>();
            fanControls.add(fanOn);
            fanControls.add(fan);
            addSwitch(fanControls, 526, 0x3000005f, "autoOn", first, false);
            fanControls.add(layout(531, "seat_front"));
            services.add(map("iid", 523L, "type", 0x11000007L, "characteristics", fanControls));
        }
        addSwitchService(services, 527, 0x11000011, "recircOn", first);
        addSwitchService(services, 529, 0x11000008, "autoOn", first);
        addWindow(services, 540, "frontDefrost", "windshield_front", 1, first);
        addWindow(services, REAR_DEFROST_SERVICE, "rearDefrost", "windshield_rear", 2, first);
        for (FrontOutlet outlet : FrontOutlet.values()) {
            if (!first.accepts("ventMask", outlet.bit)) continue;
            long iid = outlet.serviceId;
            Map<String,Object> direction = characteristic(iid + 1, 0x31000025, 12, null,
                    Collections.singletonList(outlet.bit));
            direction.put("maximumLength", 32L);
            Map<String,Object> index = characteristic(iid + 2, 0x30000038, 3, null, 0L);
            range(index, 0L, 0L, 1L);
            Map<String,Object> on = characteristic(outlet.switchId(), SWITCH_TYPE, 0, "ventMask",
                    outlet.isOn(reportedVentMask(first)));
            services.add(service(iid, 0x11000006, direction, index, on, layout(iid + 4, "seat_front")));
        }
        if (services.isEmpty()) throw new IllegalArgumentException("No supported E01 climate controls");
        Map<String,Object> climate = accessory(512, 0x01000001, services);
        Map<String,Object> style = characteristic(770, 0x48000004, 10, null, "5Seater");
        Map<String,Object> resources = accessory(768, 0x01200002,
            Collections.singletonList(service(769, 0x20000001, style)));
        accessories = new ArrayList<>();
        accessories.add(climate);
        accessories.add(resources);
        addSeatAccessory(first, 1024, 1025, "driverSeatHeat", "seat_front_left");
        addSeatAccessory(first, 1056, 1029, "passengerSeatHeat", "seat_front_right");
        Map<String,Object> settings = E01VehicleSettings.accessory(first);
        accessories.add(settings);
        for (Object group : (List<?>)settings.get("services")) {
            for (Object item : (List<?>)((Map<?,?>)group).get("characteristics")) {
                @SuppressWarnings("unchecked")
                Map<String,Object> row = (Map<String,Object>)item;
                long iid = (Long)row.get("iid");
                readings.put(iid, row.get("initialValue"));
                definitions.put(iid, row);
                if (Boolean.TRUE.equals(row.get("writable"))) {
                    String field = E01VehicleSettings.writableField(iid);
                    if (field != null) fields.put(iid, field);
                }
            }
        }
    }

    private static int reportedVentMask(E01ClimateSource.Snapshot state) {
        if (state == null) return 0;
        Object mask = state.extras.get("ventMask");
        return mask instanceof Integer && state.accepts("ventMask", (Integer)mask) ? (Integer)mask : 0;
    }

    private void addSwitch(List<Map<String,Object>> controls, long iid, long type,
                           String field, E01ClimateSource.Snapshot state) {
        addSwitch(controls, iid, type, field, state, true);
    }

    private void addSwitch(List<Map<String,Object>> controls, long iid, long type,
                           String field, E01ClimateSource.Snapshot state, boolean writable) {
        Object value = state.extras.get(field);
        if (value instanceof Boolean)
            controls.add(writable ? characteristic(iid, type, 0, field, value)
                                  : readOnlySwitch(iid, type, (Boolean)value));
    }

    private void addSwitchService(List<Map<String,Object>> services, long iid, long type, String field,
                                  E01ClimateSource.Snapshot state) {
        List<Map<String,Object>> controls = new ArrayList<>();
        addSwitch(controls, iid + 1, SWITCH_TYPE, field, state);
        if (controls.isEmpty()) return;
        services.add(map("iid", iid, "type", type, "characteristics", controls));
    }

    private void addSeatAccessory(E01ClimateSource.Snapshot state, long accessoryId, long iid,
                                  String field, String position) {
        Object initial = state.extras.get(field);
        Object max = state.extras.get(field + "Max");
        if (!(initial instanceof Integer) || !(max instanceof Integer) || (Integer)max <= 0) return;
        long level = ((Integer)initial).longValue();
        Map<String,Object> control = characteristic(iid + 1, 0x31000021, 7, field, level);
        range(control, 0L, ((Integer)max).longValue(), 1L);
        rememberLevel(iid + 1, (Integer)initial);
        Map<String,Object> heater = service(iid, 0x22000001, control,
                characteristic(iid + 2, SWITCH_TYPE, 0, field, level > 0), layout(iid + 3, position));
        accessories.add(accessory(accessoryId, 0x01500001, Collections.singletonList(heater)));
    }

    private void addWindow(List<Map<String,Object>> services, long iid, String field, String position,
                           long type, E01ClimateSource.Snapshot state) {
        Object on = state.extras.get(field);
        if (!(on instanceof Boolean) && !Boolean.TRUE.equals(state.extras.get(field + "Supported"))) return;
        Long initial = on instanceof Boolean ? ((Boolean)on ? 1L : 0L) : null;
        Map<String,Object> level = characteristic(iid + 1, 0x30000004, 1, field, initial);
        range(level, 0L, 1L, 1L);
        Map<String,Object> method = characteristic(iid + 2, 0x31000014, 1, null, type);
        range(method, 0L, 7L, 1L);
        services.add(service(iid, 0x11000005, level, method, layout(iid + 3, position)));
    }

    static Map<String,Object> map(Object... pairs) {
        Map<String,Object> result = new LinkedHashMap<String,Object>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String)pairs[i], pairs[i + 1]);
        return result;
    }

    private Map<String,Object> characteristic(long iid, long type, long format, String field, Object initial) {
        readings.put(iid, initial);
        if (field != null) fields.put(iid, field);
        Map<String,Object> result = map("iid", iid, "type", type, "format", format, "mutable", field != null,
            "writable", field != null, "oemWritable", true, "priority", 1L);
        if (initial != null) result.put("initialValue", initial);
        definitions.put(iid, result);
        if (format == 10 || format == 13) result.put("maximumLength", 65535L);
        if (field != null) result.put("supportsInvalid", true);
        return result;
    }

    private Map<String,Object> readOnlySwitch(long iid, long type, boolean initial) {
        Map<String,Object> control = characteristic(iid, type, 0, null, initial);
        control.put("mutable", true);
        control.put("supportsInvalid", true);
        return control;
    }

    private Map<String,Object> layout(long iid, String key) {
        return characteristic(iid, 0x36000065, 10, null, key);
    }

    static void range(Map<String,Object> target, Number lo, Number hi, Number step) {
        target.put("minimumValue", lo);
        target.put("maximumValue", hi);
        target.put("stepValue", step);
    }

    private Map<String,Object> zone(long serviceId, long targetId, String field, double temp, Boolean systemOn, String seat) {
        Map<String,Object> target = characteristic(targetId, 0x31000017, 9, field, temp);
        range(target, minC, maxC, stepC);
        target.put("units", 1082L);
        Map<String,Object> position = layout(serviceId + 4, seat);
        if (systemOn != null)
            return service(serviceId, 0x11000002, readOnlySwitch(serviceId + 1, 0x30000002, systemOn), target, position);
        return service(serviceId, 0x11000002, target, position);
    }

    @SafeVarargs
    static Map<String,Object> service(long iid, long type, Map<String,Object>... characteristics) {
        return map("iid", iid, "type", type, "characteristics", Arrays.asList(characteristics));
    }

    static Map<String,Object> accessory(long iid, long type, List<Map<String,Object>> services) {
        return map("iid", iid, "type", type, "version", "1.0", "services", services);
    }

    /** Value of vehicleStateProtocolInfo in /info, in binary-plist-compatible types. */
    public Map<String,Object> info() {
        Map<String,Object> config = map("name", "06Link", "pluginID", 0L, "accessories", accessories);
        return map("protocolVersion", "1.0", "pluginCount", 1L, "pluginMapping", map("06Link", 0L),
            "pluginConfigs", Collections.singletonList(config));
    }

    private static byte[] wrap(Map<String,Object> message) {
        return E01ClimateOpack.encode(map("pluginID", 0L, "pluginData", E01ClimateOpack.encode(message)));
    }

    /** One OPACK request and its same-lane reply. The transport owns the data stream header. */
    public byte[] receive(byte[] bytes) {
        return receive(bytes, null);
    }

    synchronized byte[] receive(byte[] bytes, RequestObserver observer) {
        try {
            Object outer = E01ClimateOpack.decode(bytes);
            if (!(outer instanceof Map)) return null;
            Map<?,?> envelope = (Map<?,?>)outer;
            if (!Long.valueOf(0).equals(envelope.get("pluginID")) || !(envelope.get("pluginData") instanceof byte[]))
                return null;
            Object inner = E01ClimateOpack.decode((byte[])envelope.get("pluginData"));
            if (!(inner instanceof Map)) return null;
            Map<?,?> request = (Map<?,?>)inner;
            Object txn = request.get("transactionID");
            if (!(txn == null || txn instanceof Long || txn instanceof UUID ||
                  (txn instanceof String && ((String)txn).length() <= 128))) return null;
            Object command = request.get("command");
            Object values = request.get("values");
            if ("configRequest".equals(command)) {
                if (observer != null) {
                    observer.received("手机请求空调配置");
                    observer.received(definitions.containsKey(REAR_DEFROST_LEVEL)
                            ? "配置包含后窗和后视镜加热" : "配置未包含后窗和后视镜加热");
                }
                return wrap(map("command", "configResponse", "transactionID", txn, "values", map("accessories", accessories)));
            }
            if ("readRequest".equals(command) || "registerRequest".equals(command)) {
                if (!(values instanceof List)) return null;
                boolean subscribe = "registerRequest".equals(command);
                if (observer != null) {
                    observer.received(subscribe ? "手机订阅空调状态" : "手机读取空调状态");
                    if (((List<?>)values).contains(REAR_DEFROST_LEVEL))
                        observer.received(subscribe ? "手机订阅后窗加热状态" : "手机读取后窗加热状态");
                }
                return answer(subscribe, txn, (List<?>)values);
            }
            if ("writeRequest".equals(command) && values instanceof Map)
                return write(txn, (Map<?,?>)values);
            if ("controlRequest".equals(command) && values instanceof Map) {
                Map<Long,Long> refused = new LinkedHashMap<Long,Long>();
                for (Object id : ((Map<?,?>)values).keySet()) if (id instanceof Long) refused.put((Long)id, NO_COMMAND);
                return wrap(map("command", "controlResponse", "transactionID", txn, "errors", refused));
            }
        } catch (IllegalArgumentException malformed) {
            // Malformed vehicle-state packets are confined to their lane.
        }
        return null;
    }

    private byte[] answer(boolean register, Object txn, List<?> ids) {
        Map<Long,Object> available = new LinkedHashMap<Long,Object>();
        Map<Long,Long> missing = new LinkedHashMap<Long,Long>();
        for (Object id : ids) {
            if (!(id instanceof Long)) continue;
            long iid = (Long)id;
            if (readings.containsKey(iid)) {
                if (register) followed.add(iid);
                Object value = readings.get(iid);
                if (value != null) {
                    available.put(iid, value);
                    continue;
                }
            }
            missing.put(iid, NO_VALUE);
        }
        Map<String,Object> result = map("command", register ? "registerResponse" : "readResponse",
            "transactionID", txn, "values", available);
        if (!missing.isEmpty()) result.put("errors", missing);
        return wrap(result);
    }

    private Object normalize(long iid, Object value) {
        Map<String,Object> desc = definitions.get(iid);
        if (desc == null || !Boolean.TRUE.equals(desc.get("writable"))) return null;
        if (Long.valueOf(0).equals(desc.get("format"))) return value instanceof Boolean ? value : null;
        if (!(value instanceof Number) || !(desc.get("minimumValue") instanceof Number)) return null;
        if (!Long.valueOf(9).equals(desc.get("format")) && !(value instanceof Long)) return null;
        double n = ((Number)value).doubleValue();
        double lo = ((Number)desc.get("minimumValue")).doubleValue();
        double hi = ((Number)desc.get("maximumValue")).doubleValue();
        double step = ((Number)desc.get("stepValue")).doubleValue();
        double steps = (n - lo) / step;
        if (!(n >= lo && n <= hi && Math.abs(steps - Math.rint(steps)) < 0.000001)) return null;
        if (Long.valueOf(9).equals(desc.get("format"))) return n;
        return (long)n;
    }

    private byte[] write(Object txn, Map<?,?> requested) {
        Map<Long,Long> result = new LinkedHashMap<Long,Long>();
        writeFrontOutlets(requested, result);
        writeLevelSwitch(requested, result, FAN_ON, FAN);
        writeLevelSwitch(requested, result, 1027, 1026);
        writeLevelSwitch(requested, result, 1031, 1030);
        for (Map.Entry<?,?> entry : requested.entrySet()) {
            if (!(entry.getKey() instanceof Long)) continue;
            long iid = (Long)entry.getKey();
            if (result.containsKey(iid)) continue;
            String field = fields.get(iid);
            Object n = normalize(iid, entry.getValue());
            boolean accepted = false;
            if (lastReading != null && field != null && n != null && readings.get(iid) != null) {
                if (pending.containsKey(iid) ? n.equals(pending.get(iid)) : n.equals(readings.get(iid))) accepted = true;
                else {
                    accepted = requestValue(iid, field, n);
                }
            }
            if (field != null) reportAgain.add(iid);
            result.put(iid, accepted ? 0L : NO_VALUE);
        }
        return wrap(map("command", "writeResponse", "transactionID", txn, "errors", result));
    }

    // All three touch targets operate the same physical front-row mode. Apply related
    // switches in a single write so turning one off and another on is order independent.
    private void writeFrontOutlets(Map<?,?> requested, Map<Long,Long> result) {
        int enable = 0, disable = 0;
        boolean valid = lastReading != null;
        for (FrontOutlet outlet : FrontOutlet.values()) {
            long iid = outlet.switchId();
            if (!requested.containsKey(iid)) continue;
            Object value = requested.get(iid);
            if (!fields.containsKey(iid) || !(value instanceof Boolean)
                    || lastReading == null || !lastReading.accepts("ventMask", outlet.bit)) valid = false;
            else if ((Boolean)value) enable |= outlet.bit;
            else disable |= outlet.bit;
            result.put(iid, NO_VALUE);
            reportAgain.add(iid);
        }
        if (!valid || (enable | disable) == 0) return;
        int actual = reportedVentMask(lastReading);
        boolean pendingFresh = requestedVentMask != 0 && System.nanoTime() - ventWriteTime < VENT_REPLY_WINDOW_NS;
        if (!pendingFresh) {
            requestedVentMask = 0;
            earlierVentMasks.clear();
        }
        int base = pendingFresh ? requestedVentMask : actual;
        int target = (base | enable) & ~disable;
        if (target == 0) return;  // The factory panel always retains the last open outlet.
        if (!lastReading.accepts("ventMask", target)) {
            // Five-mode cars cannot mix face and windshield. The factory switches to the
            // newly selected direction when the driver taps either one in that situation.
            int faceAndWindshield = FrontOutlet.FACE.bit | FrontOutlet.WINDSHIELD.bit;
            if (disable != 0 || (target & faceAndWindshield) != faceAndWindshield
                    || (enable != FrontOutlet.FACE.bit && enable != FrontOutlet.WINDSHIELD.bit)
                    || (base & enable) != 0) return;
            target = enable;
        }
        if (target != base) {
            if (!commands.request("ventMask", target)) return;
            earlierVentMasks.add(base);
            requestedVentMask = target;
            ventWriteTime = System.nanoTime();
        }
        for (FrontOutlet outlet : FrontOutlet.values())
            if (requested.containsKey(outlet.switchId())) result.put(outlet.switchId(), 0L);
    }

    private void reconcileVentRequest(E01ClimateSource.Snapshot current, int actual) {
        if (requestedVentMask == 0) return;
        if (current == null || !current.accepts("ventMask", requestedVentMask) || actual == requestedVentMask
                || System.nanoTime() - ventWriteTime >= VENT_REPLY_WINDOW_NS || !earlierVentMasks.contains(actual)) {
            requestedVentMask = 0;
            earlierVentMasks.clear();
        }
    }

    private boolean requestValue(long iid, String field, Object value) {
        if (lastReading == null) return false;
        double n = value instanceof Boolean ? ((Boolean)value ? 1.0 : 0.0) : ((Number)value).doubleValue();
        if (!commands.request(field, n)) return false;
        pending.put(iid, value);
        return true;
    }

    private void rememberLevel(long id, Integer level) {
        if (level != null && level > 0) lastPositiveLevel.put(id, level.longValue());
    }

    // Power and level may be sent together. Send one request per actual fan or seat.
    private void writeLevelSwitch(Map<?,?> requested, Map<Long,Long> result, long power, long level) {
        if (!requested.containsKey(power)) return;
        Object on = requested.get(power);
        Object previous = pending.containsKey(level) ? pending.get(level) : readings.get(level);
        boolean accepted = false;
        if (fields.containsKey(power) && previous instanceof Long && on instanceof Boolean) {
            boolean enabled = (Boolean)on;
            Object next = requested.containsKey(level) ? normalize(level, requested.get(level)) : null;
            if (!requested.containsKey(level)) {
                long resume = lastPositiveLevel.containsKey(level) ? lastPositiveLevel.get(level) : 1L;
                next = enabled ? ((Long)previous > 0 ? (Long)previous : resume) : 0L;
            }
            if (next instanceof Long && enabled == ((Long)next > 0))
                accepted = next.equals(previous) || requestValue(level, fields.get(level), next);
        }
        result.put(power, accepted ? 0L : NO_VALUE);
        reportAgain.add(power);
        if (requested.containsKey(level)) {
            result.put(level, accepted ? 0L : NO_VALUE);
            reportAgain.add(level);
        }
    }

    /** Send on the high-priority lane. Only an OEM reading can change a control's reported value. */
    public byte[] update(E01ClimateSource.Snapshot current) {
        return update(current, false);
    }

    synchronized byte[] update(E01ClimateSource.Snapshot current, boolean resendCurrentState) {
        lastReading = current;
        if (resendCurrentState) reportAgain.addAll(followed);
        Map<Long,Object> changed = new LinkedHashMap<Long,Object>();
        record(changed, DRIVER, current == null ? null : current.driverC);
        record(changed, PASSENGER, current == null ? null : current.passengerC);
        Boolean systemOn = current == null ? null : current.hvacOn;
        record(changed, HVAC_ON, systemOn);
        record(changed, DRIVER_ON, systemOn);
        record(changed, PASSENGER_ON, systemOn);
        record(changed, AC, current == null ? null : current.acOn);
        Integer fan = current == null ? null : current.fanLevel;
        rememberLevel(FAN, fan);
        record(changed, FAN, fan == null ? null : fan.longValue());
        record(changed, FAN_ON, fan == null ? null : fan > 0);
        Map<String,Object> extra = current == null ? Collections.<String,Object>emptyMap() : current.extras;
        record(changed, 516, extra.get("maxAcOn"));
        Boolean front = (Boolean)extra.get("frontDefrost");
        record(changed, 541, front == null ? null : (front ? 1L : 0L));
        record(changed, 526, extra.get("autoOn"));
        record(changed, 528, extra.get("recircOn"));
        record(changed, 530, extra.get("autoOn"));
        Boolean rear = (Boolean)extra.get("rearDefrost");
        record(changed, REAR_DEFROST_LEVEL, rear == null ? null : (rear ? 1L : 0L));
        int ventMask = reportedVentMask(current);
        reconcileVentRequest(current, ventMask);
        for (FrontOutlet outlet : FrontOutlet.values())
            record(changed, outlet.switchId(), outlet.isOn(ventMask));
        updateSeat(changed, 1025, (Integer)extra.get("driverSeatHeat"));
        updateSeat(changed, 1029, (Integer)extra.get("passengerSeatHeat"));
        for (long iid : E01VehicleSettings.DYNAMIC_IDS)
            if (readings.containsKey(iid)) record(changed, iid, E01VehicleSettings.reading(iid, current));
        pending.clear();
        reportAgain.clear();
        return changed.isEmpty() ? null : wrap(map("command", "updateNotify", "values", changed));
    }

    private void updateSeat(Map<Long,Object> changed, long serviceId, Integer level) {
        rememberLevel(serviceId + 1, level);
        record(changed, serviceId + 1, level == null ? null : level.longValue());
        record(changed, serviceId + 2, level == null ? null : level > 0);
    }

    private void record(Map<Long,Object> changed, long iid, Object next) {
        if (!readings.containsKey(iid)) return;
        Object previous = readings.put(iid, next);
        if (followed.contains(iid) && (reportAgain.contains(iid) || !(next == null ? previous == null : next.equals(previous))))
            changed.put(iid, next);
    }
}
