// SPDX-License-Identifier: GPL-3.0-or-later
// Based on LIVI by Lasse Heitgres (https://github.com/f-io/LIVI), via Tarmac v0.5.0.
package com.shilapi.xcertplay;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Apple OPACK values used on the two vehicle-state data streams. */
final class E01ClimateOpack {
    static final int MAX_PACKET = 64 * 1024;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private E01ClimateOpack() {}

    static Object decode(byte[] bytes) {
        if (bytes == null || bytes.length > MAX_PACKET) throw invalid();
        Reader reader = new Reader(bytes);
        Object value = reader.value(0);
        if (reader.at != bytes.length) throw invalid();
        return value;
    }

    static byte[] encode(Object value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, value);
        return out.toByteArray();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid vehicle-state OPACK");
    }

    private static final class Reader {
        final byte[] bytes;
        final List<Object> refs = new ArrayList<Object>();
        int at;
        int count;

        Reader(byte[] bytes) { this.bytes = bytes; }

        long little(int width) {
            if (width > bytes.length - at) throw invalid();
            long n = 0;
            for (int i = 0; i < width; i++) n |= (long)(bytes[at++] & 255) << (8 * i);
            return n;
        }

        Object remember(Object value) {
            refs.add(value);
            return value;
        }

        Object value(int depth) {
            if (depth > 48 || ++count > 8192) throw invalid();
            int tag = (int)little(1);
            switch (tag) {
            case 1: return Boolean.TRUE;
            case 2: return Boolean.FALSE;
            case 4: return null;
            case 5:
                if (bytes.length - at < 16) throw invalid();
                ByteBuffer id = ByteBuffer.wrap(bytes, at, 16);
                at += 16;
                return remember(new UUID(id.getLong(), id.getLong()));
            case 6:
            case 0x36: return remember(Double.longBitsToDouble(little(8)));
            case 0x35: return remember((double)Float.intBitsToFloat((int)little(4)));
            default: break;
            }
            if (tag >= 8 && tag < 0x30) return (long)(tag - 8);
            if (tag >= 0x30 && tag <= 0x33) {
                int width = 1 << (tag - 0x30);
                int shift = 64 - width * 8;
                return remember((little(width) << shift) >> shift);
            }
            boolean string = tag >= 0x40 && tag <= 0x64;
            if (string || (tag >= 0x70 && tag <= 0x94)) {
                int encoded = tag - (string ? 0x40 : 0x70);
                long length = encoded <= 32 ? encoded : little(encoded - 32);
                if (length > bytes.length - at) throw invalid();
                int start = at;
                at += (int)length;
                return remember(string ? new String(bytes, start, (int)length, UTF8) :
                    Arrays.copyOfRange(bytes, start, at));
            }
            if (tag >= 0xa0 && tag <= 0xc4) {
                long index = tag <= 0xc0 ? tag - 0xa0 : little(tag - 0xc0);
                if (index >= refs.size()) throw invalid();
                return refs.get((int)index);
            }
            if (tag >= 0xd0 && tag <= 0xef) {
                boolean dictionary = tag >= 0xe0;
                int size = tag & 15;
                Map<Object,Object> map = dictionary ? new LinkedHashMap<Object,Object>() : null;
                List<Object> list = dictionary ? null : new ArrayList<Object>();
                for (int i = 0; size == 15 || i < size; i++) {
                    if (size == 15 && at < bytes.length && bytes[at] == 3) {
                        at++;
                        break;
                    }
                    Object item = value(depth + 1);
                    if (dictionary) {
                        // Vehicle-state dictionary keys are either names or integer instance IDs.
                        if (!(item instanceof String || item instanceof Long) || map.containsKey(item)) throw invalid();
                        map.put(item, value(depth + 1));
                    } else list.add(item);
                }
                return dictionary ? map : list;
            }
            throw invalid();
        }
    }

    private static void little(ByteArrayOutputStream out, long n, int width) {
        for (int i = 0; i < width; i++) out.write((int)(n >>> (8 * i)) & 255);
    }

    private static void integer(ByteArrayOutputStream out, long n) {
        if (n >= 0 && n < 40) {
            out.write(8 + (int)n);
            return;
        }
        int width = n == (byte)n ? 1 : n == (short)n ? 2 : n == (int)n ? 4 : 8;
        out.write(0x30 + Integer.numberOfTrailingZeros(width));
        little(out, n, width);
    }

    private static void blob(ByteArrayOutputStream out, int base, byte[] data) {
        if (data.length <= 32) out.write(base + data.length);
        else {
            int width = data.length <= 255 ? 1 : data.length <= 65535 ? 2 : data.length <= 16777215 ? 3 : 4;
            out.write(base + 32 + width);
            little(out, data.length, width);
        }
        out.write(data, 0, data.length);
    }

    private static void write(ByteArrayOutputStream out, Object value) {
        if (value == null) out.write(4);
        else if (value instanceof Boolean) out.write(Boolean.TRUE.equals(value) ? 1 : 2);
        else if (value instanceof Double || value instanceof Float) {
            out.write(0x36);
            little(out, Double.doubleToRawLongBits(((Number)value).doubleValue()), 8);
        } else if (value instanceof Number) integer(out, ((Number)value).longValue());
        else if (value instanceof String) blob(out, 0x40, ((String)value).getBytes(UTF8));
        else if (value instanceof byte[]) blob(out, 0x70, (byte[])value);
        else if (value instanceof UUID) {
            UUID id = (UUID)value;
            out.write(5);
            byte[] bytes = ByteBuffer.allocate(16).putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits()).array();
            out.write(bytes, 0, bytes.length);
        } else if (value instanceof List) {
            List<?> list = (List<?>)value;
            out.write(0xd0 + Math.min(15, list.size()));
            for (Object item : list) write(out, item);
            if (list.size() >= 15) out.write(3);
        } else if (value instanceof Map) {
            Map<?,?> map = (Map<?,?>)value;
            out.write(0xe0 + Math.min(15, map.size()));
            for (Map.Entry<?,?> entry : map.entrySet()) {
                write(out, entry.getKey());
                write(out, entry.getValue());
            }
            if (map.size() >= 15) out.write(3);
        } else throw invalid();
    }
}
