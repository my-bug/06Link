// SPDX-License-Identifier: GPL-3.0-or-later
// Based on LIVI by Lasse Heitgres (https://github.com/f-io/LIVI), via Tarmac.
package com.shilapi.xcertplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.shilapi.xcertplay.E01ClimateProtocol.map;
import static com.shilapi.xcertplay.E01ClimateProtocol.range;
import static com.shilapi.xcertplay.E01ClimateProtocol.service;

/** Comfort controls and air-quality readings presented by the iPhone's Vehicle app. */
final class E01VehicleSettings {
    private static final String SECTION = "06Link";
    private enum Kind { SWITCH, PARTICULATES }

    private enum Row {
        DUAL_ZONE_SYNC(1524, "syncOn", "双区同步", Kind.SWITCH),
        ECO(1316, "acEco", "ECO", Kind.SWITCH),
        AIR_QUALITY(1324, "aqsOn", "AQS", Kind.SWITCH),
        ION(1404, "ionOn", "离子净化", Kind.SWITCH),
        PM_PURIFICATION(1434, "pmWarningOn", "PM2.5 自动净化", Kind.SWITCH),
        INDOOR_PM(1444, "indoorPm25", "车内 PM2.5", Kind.PARTICULATES),
        OUTDOOR_PM(1454, "outdoorPm25", "车外 PM2.5", Kind.PARTICULATES);

        final long valueIid;
        final String field, label;
        final Kind kind;

        Row(long valueIid, String field, String label, Kind kind) {
            this.valueIid = valueIid;
            this.field = field;
            this.label = label;
            this.kind = kind;
        }

        boolean isReading() {
            return kind == Kind.PARTICULATES;
        }

        Object read(E01ClimateSource.Snapshot state) {
            if (state == null) return null;
            Object value = state.extras.get(field);
            switch (kind) {
                case SWITCH:
                    return value instanceof Boolean ? value : null;
                case PARTICULATES:
                    if (!(value instanceof Integer)) return null;
                    int concentration = (Integer)value;
                    return concentration >= 0 && concentration <= 999 ? concentration + " μg/m³" : null;
                default:
                    throw new AssertionError(kind);
            }
        }
    }

    private static final Row[] ROWS = Row.values();
    static final long[] DYNAMIC_IDS = dynamicIds();

    private static long[] dynamicIds() {
        long[] ids = new long[ROWS.length];
        for (int i = 0; i < ROWS.length; i++) ids[i] = ROWS[i].valueIid;
        return ids;
    }

    private E01VehicleSettings() {}

    static Map<String, Object> accessory(E01ClimateSource.Snapshot first) {
        List<Map<String, Object>> services = new ArrayList<Map<String, Object>>();
        services.add(service(1281, 0x16000015,
            text(1282, 0x30000019, "SixLinkConnectionSoftware", false),
            text(1283, 0x30000001, "连接软件", false),
            text(1284, 0x30000017, "06Link", false),
            number(1285, 0x36000006, 0, 15),
            text(1286, 0x3000005e, "info.circle", false),
            number(1287, 0x30000003, 0, 100),
            text(1288, 0x36000028, SECTION, false)));
        for (Row row : ROWS) {
            Object initial = row.read(first);
            boolean awaitingSample = row.isReading() && Boolean.TRUE.equals(first.extras.get(row.field + "Supported"));
            if (initial != null || awaitingSample) {
                services.add(setting(row, initial, services.size()));
            }
        }
        services.add(service(1345, 0x16000020,
            text(1346, 0x30000019, SECTION, false),
            number(1347, 0x30000003, 0, 100),
            text(1348, 0x36000004, SECTION, false)));
        return E01ClimateProtocol.accessory(1280, 0x05000001, services);
    }

    static Object reading(long iid, E01ClimateSource.Snapshot state) {
        for (Row row : ROWS) if (row.valueIid == iid) return row.read(state);
        return null;
    }

    static String writableField(long iid) {
        for (Row row : ROWS) {
            if (row.valueIid == iid && !row.isReading()) return row.field;
        }
        return null;
    }

    private static Map<String, Object> setting(Row row, Object initial, int order) {
        long base = row.valueIid - 3;
        List<Map<String, Object>> fields = new ArrayList<Map<String, Object>>();
        fields.add(text(base + 1, 0x30000019, row.field, false));
        fields.add(text(base + 2, 0x30000001, row.label, false));
        fields.add(number(base + 6, 0x30000003, order, 100));
        fields.add(text(base + 7, 0x36000028, SECTION, false));
        long type;
        switch (row.kind) {
            case SWITCH:
                type = 0x16000001;
                fields.add(characteristic(row.valueIid, 0x30000002, 0, initial, true, true));
                break;
            case PARTICULATES:
                type = 0x16000015;
                fields.add(text(row.valueIid, 0x30000017, (String)initial, true));
                fields.add(number(base + 4, 0x36000006, 0, 15));
                fields.add(text(base + 5, 0x3000005e, "wind", false));
                break;
            default:
                throw new AssertionError(row.kind);
        }
        return map("iid", base, "type", type, "characteristics", fields);
    }

    private static Map<String, Object> characteristic(long iid, long type, long format, Object initial,
            boolean mutable, boolean writable) {
        Map<String, Object> field = map("iid", iid, "type", type, "format", format, "mutable", mutable,
            "writable", writable, "oemWritable", true, "priority", 1L);
        if (initial != null) field.put("initialValue", initial);
        if (mutable) field.put("supportsInvalid", true);
        return field;
    }

    private static Map<String, Object> text(long iid, long type, String value, boolean mutable) {
        Map<String, Object> field = characteristic(iid, type, 10L, value, mutable, false);
        field.put("maximumLength", 65535L);
        return field;
    }

    private static Map<String, Object> number(long iid, long type, long value, long maximum) {
        Map<String, Object> field = characteristic(iid, type, 1L, value, false, false);
        range(field, 0L, maximum, 1L);
        return field;
    }
}
