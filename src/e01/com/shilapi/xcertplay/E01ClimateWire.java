// Vehicle-state transport adapted from Tarmac v0.5.0 and LIVI. See NOTICE.md.
package com.shilapi.xcertplay;

import android.content.Context;
import android.util.Log;
import com.shilapi.xcertplay.airplay.AirPlayCrypto;
import com.shilapi.xcertplay.airplay.AirPlaySession;
import com.shilapi.xcertplay.airplay.CarPlayMediaEngineKt;
import com.shilapi.xcertplay.airplay.ControlCipher;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A single control session owns its bridge and its normal and high-priority vehicle-state streams. */
public final class E01ClimateWire {
    public interface Output {
        boolean send(boolean high, byte[] body);
    }

    private static final String FEATURE = "vehicleStateProtocol";
    private static final String NORMAL = "3E2F3C61-AAD0-42CB-A8AA-BF22186DA62E";
    private static final String HIGH = "FF4A6720-F2BE-4F56-A3E1-DB3B4E37D634";
    private static final String LOCAL_CLUSTER = "b7e6c5a0-3333-4000-8000-000000000003";
    private static final String TAG = "06LinkClimate";
    private final E01ClimateBridge bridge;
    private final E01ClimateLane[] lanes = new E01ClimateLane[2];
    private volatile boolean awaitingFeatureList = true;
    private volatile boolean active;
    private volatile boolean closed;

    private E01ClimateWire(E01ClimateBridge bridge) {
        this.bridge = bridge;
    }

    public static E01ClimateWire prepare(Context context) {
        E01ClimateBridge bridge = E01ClimateBridge.prepare(context);
        return bridge == null ? null : new E01ClimateWire(bridge);
    }

    public synchronized List<?> negotiate(List<?> proposed, List<?> enabled) {
        if (closed) return enabled;
        if (proposed == null) {
            bridge.logOnce("本次协商没有功能列表", "");
        } else {
            awaitingFeatureList = false;
            bridge.logOnce(proposed.contains(FEATURE) ? "手机提议车辆状态" : "手机功能列表未包含车辆状态", "");
        }
        if (proposed != null && !proposed.contains(FEATURE)) {
            if (active) close();
            return enabled;
        }
        if (!active) {
            if (proposed == null) return enabled;
            if (!bridge.activate(this::send)) {
                bridge.logOnce("车辆状态尚未就绪", "");
                return enabled;
            }
            synchronized (lanes) {
                if (closed) return enabled;
                active = true;
            }
        }
        ArrayList<Object> result = new ArrayList<Object>(enabled);
        if (!result.contains(FEATURE)) result.add(FEATURE);
        bridge.logOnce("已接受车辆状态提议", "");
        return result;
    }

    public Map<String,Object> describe(Map<String,Object> info) {
        if (closed) return info;
        if (!active && !awaitingFeatureList) return reportInfo(info);
        Map<String,Object> vehicle = bridge.info();
        if (vehicle.isEmpty()) return reportInfo(info);
        Map<String,Object> result = new LinkedHashMap<String,Object>(info);
        result.put("displayPanels", panels(info));
        result.putAll(vehicle);
        return reportInfo(result);
    }

    private Map<String,Object> reportInfo(Map<String,Object> info) {
        Object panels = info.get("displayPanels");
        int panelCount = panels instanceof List ? ((List<?>) panels).size() : 0;
        Object vehicle = info.get("vehicleStateProtocolInfo");
        Object configs = vehicle instanceof Map ? ((Map<?,?>) vehicle).get("pluginConfigs") : null;
        int plugins = configs instanceof List ? ((List<?>) configs).size() : 0;
        String event = plugins > 0 ? "已公布车辆状态" : "尚未公布车辆状态";
        bridge.logOnce(event, " /info 面板=" + panelCount + " 插件=" + plugins);
        return info;
    }

    private static List<Map<String,Object>> panels(Map<String,Object> info) {
        List<Map<String,Object>> result = new ArrayList<Map<String,Object>>();
        Object value = info.get("displays");
        if (!(value instanceof List)) return result;
        Map<?,?> localSize = null;
        for (Object display : (List<?>) value) {
            if (!(display instanceof Map)) continue;
            Map<?,?> d = (Map<?,?>) display;
            Object uuid = d.get("uuid");
            if (!(uuid instanceof String)) continue;
            boolean cluster = d.get("type") instanceof Number && ((Number) d.get("type")).intValue() == 111;
            if (localSize == null || cluster) localSize = d;
            Map<String,Object> stream = new LinkedHashMap<String,Object>();
            stream.put("uuid", uuid);
            stream.put("originXPixels", 0);
            stream.put("originYPixels", 0);
            stream.put("zIndex", 0);
            Map<String,Object> panel = panel(d, uuid + "-panel", cluster);
            panel.put("initialVideoStreams", Collections.singletonList(stream));
            result.add(panel);
        }
        // The vehicle profile describes a car with local instruments. Its native instrument
        // panel remains present even when the optional instrument map stream is disabled.
        if (localSize != null) {
            Map<String,Object> local = panel(localSize, LOCAL_CLUSTER + "-panel", true);
            local.put("initialVideoStreams", Collections.emptyList());
            Map<String,Object> plugin = new LinkedHashMap<String,Object>();
            plugin.put("uid", LOCAL_CLUSTER + "-plugin");
            plugin.put("videoStreams", Collections.emptyList());
            local.put("displayPlugins", Collections.singletonList(plugin));
            result.add(local);
        }
        return result;
    }

    private static Map<String,Object> panel(Map<?,?> display, String uid, boolean instruments) {
        Map<String,Object> result = new LinkedHashMap<String,Object>();
        result.put("uid", uid);
        for (String size : new String[]{"widthPixels", "heightPixels", "widthPhysical", "heightPhysical"}) {
            result.put(size, display.get(size) != null ? display.get(size) : 0);
        }
        result.put("properties", instruments ? Collections.singletonList("showsInstruments") : Collections.emptyList());
        return result;
    }

    public Map<String,Object> open(AirPlaySession session, Map<?,?> stream, long id) {
        if (!active || closed) return null;
        Object uuid = stream.get("clientTypeUUID");
        if (!(uuid instanceof String)) return null;
        boolean high = HIGH.equalsIgnoreCase((String) uuid);
        if (!high && !NORMAL.equalsIgnoreCase((String) uuid)) return null;
        String lane = high ? "高优先级" : "普通";
        bridge.logOnce("手机请求" + lane + "空调通道（130）", "");
        byte[] shared = session.getSharedSecret();
        String seed = CarPlayMediaEngineKt.unsignedPlistDecimal(stream.get("seed"));
        InetAddress local = session.getLocalAddress();
        InetAddress peer = session.getRemoteAddress$shared_release();
        if (shared == null || seed == null || local == null || peer == null) return null;
        int index = high ? 1 : 0;
        E01ClimateLane channel = null;
        try {
            byte[] salt = ("DataStream-Salt" + seed).getBytes(StandardCharsets.US_ASCII);
            ControlCipher cipher = new ControlCipher(key(shared, salt, "Output"), key(shared, salt, "Input"));
            channel = new E01ClimateLane(this, high, id, stream.get("streamConnectionID"), cipher, peer, local);
            Map<String,Object> response = new LinkedHashMap<String,Object>();
            response.put("type", 130);
            response.put("streamID", id);
            response.put("dataPort", channel.port());
            if (channel.connectionId != null) response.put("streamConnectionID", channel.connectionId);
            E01ClimateLane previous;
            synchronized (lanes) {
                if (closed || !active) { channel.close(); return null; }
                previous = lanes[index];
                lanes[index] = channel;
            }
            if (previous != null) previous.close();
            channel.start();
            bridge.logOnce("已分配" + lane + "空调通道（130）", "");
            return response;
        } catch (Exception error) {
            if (channel != null) channel.close();
            Log.w(TAG, "空调数据通道未建立", error);
            return null;
        }
    }

    private static byte[] key(byte[] shared, byte[] salt, String direction) {
        byte[] name = ("DataStream-" + direction + "-Encryption-Key").getBytes(StandardCharsets.US_ASCII);
        return AirPlayCrypto.INSTANCE.hkdfSha512(shared, salt, name, 32);
    }

    void received(E01ClimateLane channel, byte[] body) {
        synchronized (lanes) {
            if (closed || lanes[channel.high ? 1 : 0] != channel) return;
        }
        bridge.receive(channel.high, body, (high, reply) -> {
            synchronized (lanes) {
                if (closed || high != channel.high || lanes[high ? 1 : 0] != channel) return false;
            }
            return channel.send(reply);
        });
    }

    private boolean send(boolean high, byte[] body) {
        E01ClimateLane lane;
        synchronized (lanes) {
            lane = lanes[high ? 1 : 0];
            if (lane == null || !lane.connected()) lane = lanes[high ? 0 : 1];
        }
        return !closed && lane != null && lane.send(body);
    }

    void ended(E01ClimateLane channel) {
        synchronized (lanes) {
            int index = channel.high ? 1 : 0;
            if (lanes[index] == channel) lanes[index] = null;
        }
    }

    public void teardown(Object request) {
        Object streams = request instanceof Map ? ((Map<?,?>) request).get("streams") : null;
        if (!(streams instanceof List) || ((List<?>) streams).isEmpty()) {
            close();
            return;
        }
        for (Object obj : (List<?>) streams) {
            if (!(obj instanceof Map)) continue;
            Map<?,?> stream = (Map<?,?>) obj;
            Object type = stream.get("type");
            if (!(type instanceof Number) || ((Number) type).intValue() != 130) continue;
            Object id = stream.get("streamID");
            Object connection = stream.get("streamConnectionID");
            String uuid = stream.get("clientTypeUUID") instanceof String ? (String) stream.get("clientTypeUUID") : null;
            E01ClimateLane[] snapshot;
            synchronized (lanes) { snapshot = lanes.clone(); }
            for (E01ClimateLane channel : snapshot) {
                if (channel == null) continue;
                if (id != null && (!(id instanceof Number) || ((Number) id).longValue() != channel.id)) continue;
                if (connection != null && !CarPlayMediaEngineKt.unsignedPlistInteger(connection).equals(channel.connectionId)) continue;
                if (uuid != null && !(channel.high ? HIGH : NORMAL).equalsIgnoreCase(uuid)) continue;
                channel.close();
            }
        }
    }

    public void close() {
        E01ClimateLane[] snapshot;
        synchronized (lanes) {
            if (closed) return;
            closed = true;
            snapshot = lanes.clone();
            lanes[0] = lanes[1] = null;
        }
        for (E01ClimateLane channel : snapshot) if (channel != null) channel.close();
        bridge.close();
    }
}
