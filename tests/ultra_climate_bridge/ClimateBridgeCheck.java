package com.shilapi.xcertplay;

import android.content.Context;
import android.os.Build;
import com.ecarx.xui.adaptapi.hvac.Hvac;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class ClimateBridgeCheck {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Map<Object,Object> map(Object... pairs) {
        Map<Object,Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put(pairs[i], pairs[i + 1]);
        return result;
    }

    private static Map<?,?> decode(byte[] bytes) {
        Map<?,?> envelope = (Map<?,?>) E01ClimateOpack.decode(bytes);
        return (Map<?,?>) E01ClimateOpack.decode((byte[]) envelope.get("pluginData"));
    }

    private static byte[] request(String name, Object values) {
        byte[] body = E01ClimateOpack.encode(map("command", name, "transactionID", 5L, "values", values));
        return E01ClimateOpack.encode(map("pluginID", 0L, "pluginData", body));
    }

    private static Map<?,?> reply(E01ClimateBridge bridge, String name, Object values) {
        BlockingQueue<Map<?,?>> result = new LinkedBlockingQueue<>();
        bridge.receive(false, request(name, values), (high, data) -> {
            check(!high, "response moved away from request lane");
            return result.offer(decode(data));
        });
        Map<?,?> response = result.poll();
        check(response != null && Long.valueOf(5).equals(response.get("transactionID")), "missing transaction");
        return response;
    }

    private static Object value(Map<?,?> message, String key, long iid) {
        return ((Map<?,?>) message.get(key)).get(iid);
    }

    public static void main(String[] args) throws Exception {
        Context context = new Context();
        Build.DEVICE = "tablet";
        check(E01ClimateBridge.prepare(context) == null, "announced climate on a tablet");
        Build.DEVICE = "BX11QJ";
        Hvac.seed.driver = 21.5;
        Hvac.seed.passenger = 24;
        Hvac.seed.fan = 3;
        Hvac.seed.ac = true;
        Hvac.seed.power = true;

        E01ClimateBridge bridge = E01ClimateBridge.prepare(context);
        check(bridge != null, "failed to prepare vehicle");
        CountDownLatch discover = new CountDownLatch(1);
        AtomicReferenceArray<Map<String,Object>> profiles = new AtomicReferenceArray<>(4);
        Thread[] readers = new Thread[profiles.length()];
        for (int i = 0; i < readers.length; i++) {
            final int index = i;
            readers[i] = new Thread(() -> {
                try {
                    discover.await();
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                    do {
                        Map<String,Object> profile = bridge.info();
                        if (!profile.isEmpty()) { profiles.set(index, profile); return; }
                        Thread.sleep(2);
                    } while (System.nanoTime() < deadline);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
            });
            readers[i].start();
        }
        discover.countDown();
        for (Thread reader : readers) reader.join(3000);
        Map<String,Object> preview = profiles.get(0);
        check(preview != null && preview.containsKey("vehicleStateProtocolInfo"), "no early /info profile");
        for (int i = 1; i < profiles.length(); i++)
            check(preview == profiles.get(i), "concurrent /info rebuilt the vehicle profile");
        for (Thread thread : Thread.getAllStackTraces().keySet())
            check(!"06Link-Climate-Updates".equals(thread.getName()), "early /info started notifications");
        bridge.receive(false, request("writeRequest", map(520L, 28.0)), (high, data) -> {
            throw new AssertionError("responded before negotiation");
        });
        check(Hvac.instance.writes == 0, "early /info enabled vehicle commands");
        BlockingQueue<Map<?,?>> updates = new LinkedBlockingQueue<>();
        CountDownLatch dropped = new CountDownLatch(1);
        AtomicBoolean connected = new AtomicBoolean(false);
        E01ClimateWire.Output output = (high, data) -> {
            check(high, "update sent with wrong priority");
            if (!connected.get()) {
                dropped.countDown();
                return false;
            }
            return updates.offer(decode(data));
        };
        // This driver stands in for the RTSP session worker that negotiates the connection.
        AtomicBoolean activated = new AtomicBoolean();
        Thread worker = new Thread(() -> activated.set(bridge.activate(output)), "rtsp-worker");
        worker.start();
        worker.join(2500);
        check(activated.get() && bridge.info() == preview, "negotiation replaced the advertised vehicle profile");
        try {
            reply(bridge, "configRequest", null);
            reply(bridge, "configRequest", null);
            bridge.receive(false, request("readRequest", "wrong type"), (high, body) -> {
                throw new AssertionError("answered malformed read");
            });
            Map<?,?> registered = reply(bridge, "registerRequest", Arrays.asList(520L, 534L, 525L, 515L));
            check(Double.valueOf(21.5).equals(value(registered, "values", 520)), "driver initial state");
            check(repliedOK(reply(bridge, "writeRequest", map(520L, 22.5)), 520), "refused valid temperature");
            Hvac car = Hvac.instance;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (car.writes == 0 && System.nanoTime() < deadline) Thread.sleep(5);
            check("driverC".equals(car.lastField) && car.lastValue == 22.5, "driver command did not reach car");
            Map<?,?> beforeCarReports = reply(bridge, "readRequest", Arrays.asList(520L));
            checkLog(context);
            check(Double.valueOf(21.5).equals(value(beforeCarReports, "values", 520)), "optimistic update");
            car.report(22.5, 23.5, 4, false, true);
            check(dropped.await(3, TimeUnit.SECONDS), "did not attempt to deliver vehicle update");
            car.report(23, 24.5, 5, true, true);
            connected.set(true);
            Map<?,?> next = updates.poll(4, TimeUnit.SECONDS);
            check(next != null && "updateNotify".equals(next.get("command")), "missing update after reconnect");
            check(Double.valueOf(23).equals(value(next, "values", 520)) &&
                    Double.valueOf(24.5).equals(value(next, "values", 534)) &&
                    Long.valueOf(5).equals(value(next, "values", 525)) &&
                    Boolean.TRUE.equals(value(next, "values", 515)), "stale or incomplete state after reconnect");
            car.callback.onHvacAvailable(false);
            Map<?,?> offline = updates.poll(3, TimeUnit.SECONDS);
            check(offline != null && ((Map<?,?>)offline.get("values")).containsKey(520L)
                    && value(offline, "values", 520) == null, "missing offline driver reading");
            check(bridge.info() == preview, "temporary loss of readings removed negotiated capabilities");
            check(!repliedOK(reply(bridge, "writeRequest", map(520L, 27.0)), 520), "accepted an offline write");
        } finally {
            bridge.close();
        }
        check(bridge.info().isEmpty() && !bridge.activate(output), "session remained active");
        bridge.receive(false, request("writeRequest", map(520L, 28.0)), (high, data) -> {
            throw new AssertionError("responded to stale phone");
        });
        check(Hvac.instance.writes == 1, "wrote to car after disconnect");
        System.out.println("PASS Ultra bridge: cold negotiation, bidirectional state, delivery retry, teardown");
    }

    private static void checkLog(Context context) throws Exception {
        String[] expected = {"手机请求空调配置", "配置包含后窗和后视镜加热",
                "手机订阅空调状态", "手机读取空调状态"};
        java.io.File file = new java.io.File(context.getExternalFilesDir(null), "06link.log");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        String text = "";
        while (System.nanoTime() < deadline) {
            if (file.isFile()) text = new String(java.nio.file.Files.readAllBytes(file.toPath()), "UTF-8");
            if (text.contains(expected[expected.length - 1])) break;
            Thread.sleep(10);
        }
        for (String event : expected) {
            check(text.indexOf(event) >= 0 && text.indexOf(event) == text.lastIndexOf(event),
                    "missing or repeated retained event " + event);
        }
        check(!text.contains("21.5") && !text.contains("transactionID") && !text.contains("wrong type"),
                "logged request content");
        check(E01LogPolicy.readUi(context).size() == expected.length, "UI lost or duplicated evidence");
    }

    private static boolean repliedOK(Map<?,?> message, long iid) {
        return Long.valueOf(0).equals(value(message, "errors", iid));
    }
}
