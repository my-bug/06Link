package com.shilapi.xcertplay;

import android.content.Context;
import com.shilapi.xcertplay.airplay.AirPlaySession;
import com.shilapi.xcertplay.airplay.ControlCipher;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class E01ClimateBridge {
    static E01ClimateBridge instance;
    static boolean ready;
    E01ClimateWire.Output output;
    volatile E01ClimateWire.Output lastReply;
    boolean closed;
    static E01ClimateBridge prepare(Context ignored) {
        instance = new E01ClimateBridge();
        return instance;
    }
    boolean activate(E01ClimateWire.Output sender) {
        if (!ready) return false;
        output = sender;
        return true;
    }
    Map<String,Object> info() {
        return ready ? Collections.singletonMap("vehicleStateProtocolInfo", Collections.singletonMap("pluginConfigs", Collections.singletonList(1))) : Collections.emptyMap();
    }
    void receive(boolean high, byte[] body, E01ClimateWire.Output reply) {
        lastReply = reply;
        reply.send(high, body);
    }
    final java.util.Map<String,String> evidence = new java.util.HashMap<>();
    void logOnce(String event, String detail) { evidence.putIfAbsent(event, detail); }
    void close() { closed = true; }
}

public final class ClimateWireCheck {
    private static final String FEATURE = "vehicleStateProtocol";
    private static final String NORMAL = "3E2F3C61-AAD0-42CB-A8AA-BF22186DA62E";
    private static final String HIGH = "FF4A6720-F2BE-4F56-A3E1-DB3B4E37D634";
    private static final List<String> BASE = Collections.singletonList("videoPlayback");

    static void check(boolean holds, String what) {
        if (!holds) throw new AssertionError(what);
    }

    static Map<String,Object> request(String uuid, long connection) {
        Map<String,Object> stream = new HashMap<>();
        stream.put("clientTypeUUID", uuid);
        stream.put("seed", 17);
        stream.put("type", 130);
        stream.put("streamConnectionID", connection);
        return stream;
    }

    static Socket connect(Map<String,Object> response, long id, long connection) throws Exception {
        check(response.get("streamID").equals(id) && response.get("streamConnectionID").equals(connection), "response identity");
        Socket socket = new Socket(InetAddress.getLoopbackAddress(), (Integer) response.get("dataPort"));
        socket.setSoTimeout(3000);
        return socket;
    }

    static byte[] packet(String kind, byte[] body) {
        byte[] p = new byte[32 + body.length];
        ByteBuffer.wrap(p).putInt(p.length).put(kind.getBytes(StandardCharsets.US_ASCII)).putLong(20, 1234L);
        System.arraycopy(body, 0, p, 32, body.length);
        return p;
    }

    static byte[] readPacket(Socket s) throws Exception {
        DataInputStream in = new DataInputStream(s.getInputStream());
        ByteArrayOutputStream chunks = new ByteArrayOutputStream();
        do {
            int size = in.readUnsignedByte() | (in.readUnsignedByte() << 8);
            byte[] chunk = new byte[size];
            in.readFully(chunk);
            in.readFully(new byte[16]);
            chunks.write(chunk);
        } while (chunks.size() < ByteBuffer.wrap(chunks.toByteArray()).getInt());
        return chunks.toByteArray();
    }

    static void roundTrip(Socket socket, byte[] body) throws Exception {
        byte[] sync = packet("sync", body);
        socket.getOutputStream().write(ControlCipher.frame(Arrays.copyOf(sync, 7)));
        socket.getOutputStream().write(ControlCipher.frame(Arrays.copyOfRange(sync, 7, sync.length)));
        byte[] ack = readPacket(socket);
        check(ack.length == 32 && "rply".equals(new String(ack, 4, 4, "US-ASCII"))
                && ByteBuffer.wrap(ack).getLong(20) == 1234L, "sync reply preserves sequence");
        byte[] out = readPacket(socket);
        check("asyn".equals(new String(out, 4, 4, "US-ASCII")) && "cmnd".equals(new String(out, 16, 4, "US-ASCII"))
                && Arrays.equals(Arrays.copyOfRange(out, 32, out.length), body), "vehicle body was altered");
    }

    static Map<?,?> localPanel(E01ClimateWire wire, Map<String,Object> info, int count, int width) {
        Map<String,Object> more = wire.describe(info);
        List<?> panels = (List<?>) more.get("displayPanels");
        check(more.containsKey("vehicleStateProtocolInfo") && panels.size() == count, "display panel count");
        Map<?,?> local = (Map<?,?>) panels.get(count - 1);
        Map<?,?> plugin = (Map<?,?>) ((List<?>) local.get("displayPlugins")).get(0);
        check(Collections.singletonList("showsInstruments").equals(local.get("properties"))
                && Collections.emptyList().equals(local.get("initialVideoStreams"))
                && Collections.emptyList().equals(plugin.get("videoStreams"))
                && Integer.valueOf(width).equals(local.get("widthPixels")), "local instrument panel");
        for (int i = 0; i < count - 1; i++) {
            Map<?,?> panel = (Map<?,?>) panels.get(i);
            check(!local.get("uid").equals(panel.get("uid")) && !panel.containsKey("displayPlugins")
                    && ((List<?>)panel.get("initialVideoStreams")).size() == 1, "streamed panel");
        }
        return local;
    }

    public static void main(String[] args) throws Exception {
        AirPlaySession session = new AirPlaySession();
        E01ClimateWire missing = E01ClimateWire.prepare(null);
        Map<String,Object> before = Collections.emptyMap();
        check(missing.describe(before) == before, "no early /info entry without vehicle state");
        check(missing.negotiate(Collections.singletonList(FEATURE), BASE) == BASE, "no real data");
        check(missing.describe(before) == before, "no /info entry while vehicle state unavailable");
        E01ClimateBridge.ready = true;
        check(missing.negotiate(Collections.singletonList(FEATURE), BASE).contains(FEATURE),
                "next proposed SETUP retries vehicle state");
        missing.close();
        check(missing.negotiate(Collections.singletonList(FEATURE), BASE) == BASE,
                "late proposal cannot revive closed session");
        E01ClimateWire legacy = E01ClimateWire.prepare(null);
        check(legacy.negotiate(null, BASE) == BASE, "no proposal yet");
        check(legacy.describe(before).containsKey("vehicleStateProtocolInfo"), "missing list allows discovery");
        check(legacy.negotiate(Collections.emptyList(), BASE) == BASE, "unproposed feature");
        check(legacy.negotiate(null, BASE) == BASE, "missing list cannot undo explicit omission");
        check(legacy.describe(before) == before && legacy.open(session, request(NORMAL, 7), 3) == null,
                "explicit omission suppresses discovery and channels");
        check(legacy.negotiate(Collections.singletonList(FEATURE), BASE).contains(FEATURE),
                "late feature proposal on same session");
        check(legacy.describe(before).containsKey("vehicleStateProtocolInfo"), "late negotiated /info entry");
        check(legacy.negotiate(Collections.emptyList(), BASE) == BASE && legacy.describe(before) == before,
                "remove features after active negotiation is withdrawn");
        legacy.close();
        E01ClimateWire wire = E01ClimateWire.prepare(null);
        Map<String,Object> main = new HashMap<>();
        main.put("uuid", "main");
        main.put("widthPixels", 1920);
        Map<String,Object> info = Collections.singletonMap("displays", Collections.singletonList(main));
        Map<?,?> earlyPanel = localPanel(wire, info, 2, 1920);
        check(E01ClimateBridge.instance.output == null && wire.open(session, request(NORMAL, 7), 3) == null,
                "early /info must not activate the bridge or open data streams");
        check(wire.negotiate(Collections.singletonList(FEATURE), BASE).size() == 2, "negotiation");
        Map<?,?> local = localPanel(wire, info, 2, 1920);
        check(local.equals(earlyPanel), "panel profile changed between discovery and activation");
        Map<String,Object> cluster = new HashMap<>();
        cluster.put("uuid", "cluster");
        cluster.put("widthPixels", 1280);
        cluster.put("type", 111);
        Map<?,?> withMap = localPanel(wire, Collections.singletonMap("displays", Arrays.asList(main, cluster)), 3, 1280);
        check(local.get("uid").equals(withMap.get("uid"))
                && local.get("displayPlugins").equals(withMap.get("displayPlugins")), "stable local instrument identity");
        check(wire.open(session, request("existing iAP stream", 7), 3) == null, "other type 130 stream");
        try (Socket normal = connect(wire.open(session, request(NORMAL, 73), 3), 3, 73);
             Socket high = connect(wire.open(session, request(HIGH, 74), 4), 4, 74)) {
            Map<String,String> evidence = E01ClimateBridge.instance.evidence;
            check(evidence.containsKey("手机提议车辆状态") && evidence.containsKey("已接受车辆状态提议"), "missing SETUP evidence");
            check(" /info 面板=2 插件=1".equals(evidence.get("已公布车辆状态")), "wrong /info counts");
            check(evidence.containsKey("手机请求普通空调通道（130）") && evidence.containsKey("已分配高优先级空调通道（130）"),
                    "missing lane evidence");
            byte[] body = new byte[3000];
            Arrays.fill(body, (byte) 0xA4);
            check(wire.negotiate(null, BASE).contains(FEATURE), "SETUP without a list retains negotiated feature");
            check(wire.describe(before).containsKey("vehicleStateProtocolInfo"), "missing list removed active profile");
            roundTrip(normal, body);
            roundTrip(high, new byte[]{3});
            E01ClimateWire.Output oldReply = E01ClimateBridge.instance.lastReply;
            try (Socket replacement = connect(wire.open(session, request(HIGH, 75), 5), 5, 75)) {
                check(high.getInputStream().read() < 0, "old high lane replaced");
                roundTrip(replacement, new byte[]{8});
                check(!oldReply.send(true, new byte[]{9}), "stale response crossed onto new lane");
                Map<String,Object> stale = request(HIGH, 74);
                stale.put("streamID", 4L);
                wire.teardown(Collections.singletonMap("streams", Collections.singletonList(stale)));
                roundTrip(replacement, new byte[]{7});
                Map<String,Object> closeHigh = request(HIGH, 75);
                closeHigh.put("streamID", 5L);
                wire.teardown(Collections.singletonMap("streams", Collections.singletonList(closeHigh)));
                check(replacement.getInputStream().read() < 0, "high lane teardown");
            }
            try (Socket faulty = connect(wire.open(session, request(HIGH, 76), 6), 6, 76)) {
                byte[] invalid = ControlCipher.frame(packet("asyn", new byte[]{4}));
                invalid[invalid.length - 1] = 1;
                faulty.getOutputStream().write(invalid);
                check(android.util.Log.rejected.await(2, java.util.concurrent.TimeUnit.SECONDS), "authentication failure escaped worker");
                check(faulty.getInputStream().read() < 0, "invalid record did not close lane");
                roundTrip(normal, new byte[]{4});
            }
            check(E01ClimateBridge.instance.output.send(true, body), "normal lane fallback");
            check(readPacket(normal).length == body.length + 32, "fallback packet");
            wire.close();
            check(E01ClimateBridge.instance.closed && normal.getInputStream().read() < 0, "session cleanup");
            check(wire.describe(info) == info, "closed session still advertises climate");
            check(!E01ClimateBridge.instance.output.send(false, body), "late send");
        }
        System.out.println("Climate transport negotiation, two lanes, framing, fallback and teardown passed");
    }
}
