package com.shilapi.xcertplay;

import android.app.Presentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import com.ecarx.xui.adaptapi.diminteraction.INaviTransListener;
import com.ecarx.xui.adaptapi.diminteraction.NaviInfoModel;
import com.neusoft.alfus.RpcManager;
import com.shilapi.xcertplay.hud.BydAppleManeuver;
import com.shilapi.xcertplay.hud.BydHudRouteState;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;

public final class IpkCardTest {
    private static final String SERVICE = "com.ecarx.xui.adaptapi.diminteraction.NaviService";
    private static final String PACKAGE = "com.neusoft.shockwave.instrumentserver";
    private static final String ROAD = "前方沿测试道路继续直行后向右转";
    private static final ComponentName TARGET = new ComponentName(PACKAGE, SERVICE);
    private static int checks;

    public static final class Endpoint extends Binder implements INaviTransListener {
        final List<NaviInfoModel> models = new ArrayList<>();
        boolean dropReply;
        public String getInterfaceDescriptor() { return INaviTransListener.class.getName(); }
        public void updateNavigationInfo(NaviInfoModel model) {
            models.add(model);
            if (dropReply) throw new IllegalStateException("simulated lost reply");
        }
        NaviInfoModel last() { return models.get(models.size() - 1); }
    }

    private static final class Car extends Context {
        int binds, unbinds;
        ServiceConnection connection;
        public boolean bindService(Intent intent, ServiceConnection client, int flags) {
            ComponentName component = intent.getComponent();
            check(component != null && PACKAGE.equals(component.getPackageName())
                    && SERVICE.equals(component.getClassName()), "bind to instrument service, independent of LBS");
            binds++;
            connection = client;
            return true;
        }
        public void unbindService(ServiceConnection client) {
            check(client == connection, "release the binding that was opened");
            unbinds++;
        }
        void deliver(Endpoint endpoint) { connection.onServiceConnected(TARGET, endpoint); }
    }

    private static final class Turn extends BydAppleManeuver {
        private String road = ROAD;
        public int getType() { return 2; }
        public String getRoad() { return road; }
        public int getDistanceMeters() { return 84; }
        public Long getRemainingMeters() { return 12345L; }
        public Long getRemainingSeconds() { return 1380L; }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static Field field(String name) throws Exception {
        Field f = E01ClusterMode.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void tick() throws Exception {
        Method method = E01ClusterMode.class.getDeclaredMethod("tick");
        method.setAccessible(true);
        method.invoke(null);
    }

    private static void ready() throws Exception {
        field("readyAt").setLong(null, 0L);
        tick();
    }

    private static int count(String key) { return Collections.frequency(RpcManager.messages, key); }

    private static int roadWrites() {
        int writes = 0;
        for (String entry : RpcManager.messages) if (entry.startsWith("76b:14:")) writes++;
        return writes;
    }

    private static void bridge() {
        Car car = new Car();
        Endpoint endpoint = new Endpoint();
        E01IpkCard card = new E01IpkCard();
        Turn turn = new Turn();
        byte[][] data = E01TbtPackets.encode(turn);
        int[] lanes = {10, 11};
        long now = 100000;
        check(!card.update(car, data, 1, lanes, now), "pending binding cannot report accepted content");
        check(car.binds == 1, "first update starts one binding");
        car.deliver(endpoint);
        check(card.update(car, data, 1, lanes, now + 1100), "current route delivered after asynchronous connection");
        NaviInfoModel model = endpoint.last();
        check(model.status == 1 && model.next == 84 && model.remaining == 12300 && model.seconds == 1380
                && ROAD.equals(model.road), "real route units and multi-part UTF-16 road survive conversion");
        check(model.areaType == -1, "unavailable service area uses factory sentinel");
        check(model.laneCount == 2 && model.positions.equals(Arrays.asList(0, 1))
                && model.icons.get(0) == 10 && model.icons.get(1) == 11, "all lanes accompany the route");
        card.update(car, data, 1, lanes, now + 60000);
        check(endpoint.models.size() == 1, "time alone cannot repeat a card write");
        card.update(car, data, 2, lanes, now + 62000);
        check(endpoint.models.size() == 2, "fresh phone revision can restore overwritten unchanged fields");
        card.update(car, data, 2, new int[0], now + 64000);
        check(endpoint.models.size() == 3 && endpoint.last().laneCount == 0,
                "lane-only withdrawal refreshes the IPK model");
        card.close();
        check(car.unbinds == 1 && endpoint.last().status == 0, "relinquish owned navigation and release service");
        int writes = endpoint.models.size();
        car.deliver(endpoint);
        card.close();
        check(endpoint.models.size() == writes && car.unbinds == 1,
                "late callback after closing cannot revive the previous session");
    }

    private static void ipcFailureRecovery() {
        Car car = new Car();
        Endpoint endpoint = new Endpoint();
        E01IpkCard card = new E01IpkCard();
        Turn turn = new Turn();
        byte[][] packets = E01TbtPackets.encode(turn);
        int[] lanes = {};
        card.update(car, packets, 1, lanes, 100000);
        car.deliver(endpoint);
        endpoint.dropReply = true;
        check(!card.update(car, packets, 1, lanes, 100001), "lost IPC reply is not a confirmed update");
        turn.road = "最新路线";
        packets = E01TbtPackets.encode(turn);
        endpoint.dropReply = false;
        check(!card.update(car, packets, 2, lanes, 100200) && endpoint.models.size() == 1,
                "failed IPC does not cause a fast write loop");
        check(card.update(car, packets, 2, lanes, 104000) && turn.road.equals(endpoint.last().road),
                "retry delivers the latest route after a lost reply");
        card.invalidate();
        check(card.update(car, packets, 2, lanes, 108000) && endpoint.models.size() == 3,
                "after an instrument power reset the last accepted route must be sent again");
        endpoint.dropReply = true;
        check(!card.close() && car.unbinds == 0, "loss of stop confirmation retains cleanup ownership");
        int attempts = endpoint.models.size();
        check(!card.close() && endpoint.models.size() == attempts, "defer a second stop during cooldown");
        endpoint.dropReply = false;
        android.os.SystemClock.now += 4000;
        check(card.close() && car.unbinds == 1 && endpoint.last().status == 0, "retry clears state and unbinds");
    }

    private static void worker() throws Exception {
        Car car = new Car();
        Endpoint endpoint = new Endpoint();
        Turn turn = new Turn();
        Presentation display = new Presentation() {
            public Context getContext() { return car; }
        };
        ScheduledThreadPoolExecutor scheduler = new ScheduledThreadPoolExecutor(1) {
            public void execute(Runnable task) {}
        };
        field("worker").set(null, scheduler);
        field("route").set(null, new BydHudRouteState() {
            public BydAppleManeuver currentApple() { return turn; }
        });
        car.getSharedPreferences("xcertplay_airplay", 0).edit().putBoolean("cluster_map_enabled", true).commit();
        E01ClusterMode.initialize(car);
        try {
            E01ClusterMode.sessionStarted(car);
            E01ClusterMode.setActive(display, true);
            tick();
            ready();
            check(car.binds == 0 && roadWrites() > 0 && count("75d:74:1") == 1,
                    "with switch unset the original card and picture path is preserved");

            E01AmapOutput.cardTakeover = true;
            tick();
            check(car.binds == 0, "changing the switch waits for the next CarPlay session");
            E01ClusterMode.endNow();
            tick();
            RpcManager.messages.clear();

            E01ClusterMode.sessionStarted(car);
            E01ClusterMode.setActive(display, true);
            tick();
            ready();
            check(car.binds == 1 && count("75d:74:1") == 1, "picture opens while IPK binding is pending");
            check(roadWrites() == 1 && count("76b:13:6") == 1,
                    "direct RPC only carries the cold-start label while IPK is selected");
            car.deliver(endpoint);
            tick();
            check(ROAD.equals(endpoint.last().road), "IPK receives latest actual phone guidance");
            turn.road = "换一个路口";
            field("routeRevision").setInt(null, 2);
            tick();
            check(turn.road.equals(endpoint.last().road) && roadWrites() == 1,
                    "new road is delivered on one transport without replaying initialization");
            E01ClusterMode.setActive(display, false);
            tick();
            check(car.unbinds == 0 && count("75d:74:2") == 1, "losing only the map stream keeps card ownership");
            E01AmapOutput.cardTakeover = false;
            E01ClusterMode.endNow();
            tick();
            check(endpoint.last().status == 0 && car.unbinds == 1, "disconnect releases native card");
            RpcManager.messages.clear();
            E01ClusterMode.sessionStarted(car);
            E01ClusterMode.setActive(display, true);
            tick();
            ready();
            check(car.binds == 1 && roadWrites() > 0 && count("75d:74:1") == 1,
                    "switch OFF restores the old CarPlay card after reconnect");
        } finally {
            scheduler.shutdownNow();
        }
    }

    public static void main(String[] args) throws Exception {
        bridge();
        ipcFailureRecovery();
        worker();
        System.out.println("PASS " + checks + " instrument card takeover checks");
    }
}
