import android.content.Context;
import android.os.Build;
import com.ecarx.xui.adaptapi.hvac.Hvac;
import com.ecarx.xui.adaptapi.hvac.IHvacCallback;
import com.ecarx.xui.adaptapi.hvac.IHvacState;
import com.neusoft.optimus.utility.offlineconfig.OfflineConfig;
import com.shilapi.xcertplay.E01ClimateSource;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

public class SourceCheck {
    static void check(boolean b) { if (!b) throw new AssertionError(); }
    static void await(BooleanSupplier expected) throws Exception {
        long end = System.nanoTime() + 2_000_000_000L;
        while (!expected.getAsBoolean() && System.nanoTime() < end) Thread.sleep(5);
        check(expected.getAsBoolean());
    }
    static void checkAirflowCapabilities(Context context, boolean extended) throws Exception {
        E01ClimateSource source = E01ClimateSource.open(context);
        await(() -> source.snapshot() != null);
        Hvac car = Hvac.instance;
        check((extended ? Arrays.asList(16,4,20,1,17,5,21) : Arrays.asList(16,4,20,1,5))
                .equals(source.snapshot().extras.get("ventModes")));
        for (int mode : new int[]{5,7}) {
            car.state.direction = mode;
            car.report(22.5,24,3,true,true);
            int mask = mode == 5 ? 17 : 21;
            if (extended) {
                await(() -> Integer.valueOf(mask).equals(source.snapshot().extras.get("ventMask")));
                int writes = car.writes;
                check(source.request("ventMask",mask));
                await(() -> car.writes == writes + 1);
                check("direction".equals(car.lastField) && car.lastValue == mode);
            } else {
                await(() -> !source.snapshot().extras.containsKey("ventMask"));
                check(!source.request("ventMask",mask));
                check(car.writes == 0);
            }
        }
        source.close();
        await(() -> car.removed);
        car.state.direction = 3;
    }

    public static void main(String[] args) throws Exception {
        Context context = new Context();
        Build.DEVICE = "tablet";
        check(E01ClimateSource.open(context) == null);
        Build.DEVICE = "BX11QJ";
        Hvac.rearReadUnavailable = true;
        E01ClimateSource source = E01ClimateSource.open(context);
        await(() -> Hvac.instance != null && Hvac.instance.reads > 0);
        Hvac car = Hvac.instance;
        check(source.snapshot() == null && !source.request("acOn", 1));
        Thread report = new Thread(() -> {
            try { Thread.sleep(35); } catch (InterruptedException e) { throw new AssertionError(e); }
            car.report(22, 24, 3, true, true);
        });
        report.start();
        check(source.awaitInitialSnapshot(600) != null);
        report.join();
        await(() -> source.snapshot() != null);
        E01ClimateSource.Snapshot s = source.snapshot();
        check(Boolean.TRUE.equals(s.extras.get("rearDefrostSupported")));
        check(!s.extras.containsKey("rearDefrost") && !source.request("rearDefrost",1));
        Hvac.rearReadUnavailable = false;
        car.report(22, 24, 3, true, true);
        await(() -> Boolean.FALSE.equals(source.snapshot().extras.get("rearDefrost")));
        check(s.driverC == 22 && s.passengerC == 24 && s.fanLevel == 3 && s.acOn && s.hvacOn);
        check(s.minC == 17 && s.maxC == 32 && s.stepC == 0.5 && s.maxFan == 7);
        for (double value : new double[]{16,32.5,22.3,Double.POSITIVE_INFINITY,Double.NaN})
            check(!source.request("driverC",value));
        check(!source.request("acOn",2) && !source.request("fanLevel",1.3) && !source.request("fanLevel",8));
        check(!source.request("hvacOn",2) && !source.request("unknown",1));
        check(source.request("driverC",22.5));
        await(() -> car.writes == 1);
        check(car.lastField.equals("driverC") && car.lastValue == 22.5 && source.snapshot().driverC == 22);
        car.report(22.5, 24, 3, true, true);
        await(() -> source.snapshot().driverC == 22.5);
        Hvac.rejected = true;
        check(source.request("fanLevel",5));
        await(() -> car.writes == 2);
        check(source.snapshot().fanLevel == 3);
        Hvac.rejected = false;
        check(s.extras.get("autoOn").equals(true) && s.extras.get("recircOn").equals(false));
        check(s.extras.get("syncOn").equals(false) && s.extras.get("driverSeatHeat").equals(1));
        check(s.extras.get("driverSeatHeatMax").equals(3));
        check(!source.request("driverSeatHeat", 4));
        check(s.extras.get("ventMask").equals(20) && !source.request("ventMask",21));
        check(java.util.Arrays.asList(16,4,20,1,17,5).equals(s.extras.get("ventModes")));
        for (int unavailable : new int[]{2,6,18,22})
            check(!source.request("ventMask",unavailable));
        check(!source.request("powerWritable",1) && !source.request("ventModes",1));
        check(!source.request("passengerSeatVent",2) && !source.request("frontDefrost",0.3));
        check(source.request("passengerSeatHeat",3));
        await(() -> car.writes == 3);
        check(car.lastField.equals("heat") && car.lastZone == 4 && car.lastValue == 0x7fffffff);
        check(source.request("ventMask",5));
        await(() -> car.writes == 4);
        check(car.lastField.equals("direction") && car.lastValue == 6);
        check(source.request("recircOn",1));
        await(() -> car.writes == 5);
        check(car.lastField.equals("loop") && car.lastValue == 4);
        check(source.request("hvacOn",0));
        await(() -> car.writes == 6);
        check(car.lastField.equals("hvacOn") && car.lastValue == 0);
        check(source.request("syncOn",1));
        check(source.request("syncOn",1));
        check(source.request("syncOn",0));
        // A second accepted command lets the worker drain all three sync taps before readback.
        check(source.request("acEco",1));
        await(() -> "acEco".equals(car.lastField));
        check(car.writes == 8 && source.snapshot().extras.get("syncOn").equals(false));
        car.state.independent = false;
        car.report(22.5, 24, 3, true, true);
        await(() -> car.writes == 9);
        check(car.lastField.equals("dual") && car.lastValue == 1);
        check(Boolean.TRUE.equals(source.snapshot().extras.get("aqsOn")));
        Hvac.badAqs = true;
        car.callback.onAQSStateChanged(car.air);
        car.state.independent = true;
        car.report(22.5, 24, 3, true, true);
        await(() -> !source.snapshot().extras.containsKey("aqsOn"));
        check(source.snapshot().extras.containsKey("autoOn") && !source.request("aqsOn",1));
        check(!source.request("parkingClimateOn",1) && !source.request("parkingClimateOn",0));
        check(!source.snapshot().extras.containsKey("parkingClimateOn"));
        Hvac.badAqs = false;
        car.callback.onAQSStateChanged(car.air);
        await(() -> Boolean.TRUE.equals(source.snapshot().extras.get("aqsOn")));
        check(source.snapshot().extras.get("ionOn").equals(true));
        check(!source.snapshot().extras.containsKey("indoorPm25") && !source.request("pmWarningOn",1));
        check(source.snapshot().extras.get("indoorPm25Supported").equals(true));
        for (String unsupported : new String[]{"driverSeatMassage", "driverSeatMassageMax", "driverSeatVent",
                "passengerSeatVent", "driverSeatVentMax", "passengerSeatVentMax", "ptcHeatOn", "rearPanelLocked", "rearClimateOn", "thirdClimateOn",
                "co2Value", "co2ValueSupported"}) {
            check(!s.extras.containsKey(unsupported) && !source.request(unsupported, 1));
        }
        Hvac.pmState = 2;
        car.callback.onAQSStateChanged(car.air);
        await(() -> source.snapshot().extras.containsKey("indoorPm25"));
        check(!source.snapshot().extras.containsKey("outdoorPm25") && !source.request("indoorPm25",1));
        check(Boolean.TRUE.equals(source.snapshot().extras.get("pmWarningOn")));
        Hvac.pmState = 3;
        car.callback.onAQSStateChanged(car.air);
        await(() -> Boolean.FALSE.equals(source.snapshot().extras.get("pmWarningOn")));
        Hvac.pmState = 1;
        car.callback.onAQSStateChanged(car.air);
        await(() -> Boolean.TRUE.equals(source.snapshot().extras.get("pmWarningOn")));
        Hvac.pmState = 99;
        car.callback.onAQSStateChanged(car.air);
        await(() -> !source.snapshot().extras.containsKey("pmWarningOn"));
        check(!source.request("pmWarningOn",1));
        Hvac.pmState = 2;
        car.callback.onAQSStateChanged(car.air);
        await(() -> Boolean.TRUE.equals(source.snapshot().extras.get("pmWarningOn")));
        check(source.request("ionOn",1));
        await(() -> car.writes == 10);
        check(car.lastField.equals("ion") && car.lastValue == 128);
        check(source.request("pmWarningOn",0));
        await(() -> car.writes == 11);
        check(car.lastField.equals("pmwarn") && car.lastValue == 0);
        car.report(17, 17, 0, false, false);
        await(() -> source.snapshot() != null && source.snapshot().driverC == 17);
        check(source.snapshot().passengerC == 17 && source.request("driverC",32));
        await(() -> car.writes == 12);
        check(car.lastField.equals("driverC") && car.lastValue == 32);
        car.report(17, -500, 2, true, true);
        await(() -> source.snapshot() != null && source.snapshot().passengerC == null);
        check(source.snapshot().passengerC == null && source.snapshot().fanLevel == 2);
        check(source.snapshot().acOn && !source.request("passengerC", 22));

        car.state.lost = true;
        car.report(22.5, 24, 3, true, true);
        await(() -> source.snapshot() == null);
        check(!source.request("acOn",0));
        car.state.lost = false;
        car.report(17, 17, 0, false, false);
        check(source.snapshot() == null);
        car.report(22.5, 24, 3, true, true);
        await(() -> source.snapshot() != null);
        car.enabled = false;
        car.callback.onHvacAvailable(false);
        await(() -> source.snapshot() == null);
        car.enabled = true;
        car.callback.onHvacAvailable(true);
        await(() -> source.snapshot() != null);
        IHvacCallback late = car.callback;
        source.close(); source.close();
        await(() -> car.removed);
        late.onStateChanged(car.state);
        check(source.snapshot() == null && !source.request("acOn",0));

        Hvac.unsupportedBlowingMode = -1; // The BX11 driver now reports every mode as active.
        checkAirflowCapabilities(context, true);
        OfflineConfig.windMode8 = 0;
        checkAirflowCapabilities(context, false);
        OfflineConfig.unavailable = true;
        checkAirflowCapabilities(context, false);
        OfflineConfig.unavailable = false;
        OfflineConfig.windMode8 = 1;

        Hvac.unsupported = IHvacState.TYPE_ECO_SWITCH;
        E01ClimateSource restricted = E01ClimateSource.open(context);
        await(() -> restricted.snapshot() != null);
        check(!restricted.snapshot().extras.containsKey("acEco") && !restricted.request("acEco",1));
        Hvac restrictedCar = Hvac.instance;
        restricted.close();
        await(() -> restrictedCar.removed);
        // The purifier feature gates both particulate readings, even if individual sensors report support.
        Hvac.unsupported = IHvacState.TYPE_PM25_WARNING;
        Hvac.unsupportedHeaterZone = 4;
        E01ClimateSource fewerOptions = E01ClimateSource.open(context);
        await(() -> fewerOptions.snapshot() != null);
        E01ClimateSource.Snapshot limited = fewerOptions.snapshot();
        for (String hidden : new String[]{"indoorPm25", "indoorPm25Supported", "outdoorPm25",
                "outdoorPm25Supported", "pmWarningOn", "passengerSeatHeat", "passengerSeatHeatMax"})
            check(!limited.extras.containsKey(hidden));
        check(!fewerOptions.request("passengerSeatHeat",1) && !fewerOptions.request("pmWarningOn",1));
        check(limited.extras.get("driverSeatHeatMax").equals(3));
        Hvac fewerOptionsCar = Hvac.instance;
        fewerOptions.close();
        await(() -> fewerOptionsCar.removed);
        Hvac.unsupportedHeaterZone = 0;
        Hvac.dual = false;
        Hvac.unsupported = IHvacState.TYPE_AC;
        E01ClimateSource single = E01ClimateSource.open(context);
        await(() -> single.snapshot() != null); // boot read of prior car state, without touching controls
        check(single.snapshot().passengerC == null && single.snapshot().acOn == null);
        check(!single.request("passengerC",23) && !single.request("acOn",0));
        Hvac.failWrite = true;
        check(single.request("driverC",23));
        await(() -> Hvac.instance.removed && single.snapshot() == null);
        Hvac.failCreate = true;
        E01ClimateSource denied = E01ClimateSource.open(context);
        check(denied.snapshot() == null && !denied.request("driverC",22));
        check(denied.awaitInitialSnapshot(1000) == null);
        denied.close();
        Hvac.failCreate = false;
        Hvac.seed = Hvac.emptyState();
        E01ClimateSource pending = E01ClimateSource.open(context);
        check(pending.awaitInitialSnapshot(30) == null);
        long before = System.nanoTime();
        check(pending.awaitInitialSnapshot(1000) == null && System.nanoTime() - before < 250_000_000L);
        pending.close();

        E01ClimateSource waiting = E01ClimateSource.open(context);
        Thread t = new Thread(() -> {
            check(waiting.awaitInitialSnapshot(1000) == null);
            check(Thread.currentThread().isInterrupted());
        });
        t.setUncaughtExceptionHandler((thread, error) -> Runtime.getRuntime().halt(2));
        t.start(); t.interrupt(); t.join(2000);
        check(!t.isAlive()); waiting.close();
        System.out.println("E01 HVAC: car readback, cold start, capability, writes, disconnect and teardown OK");
    }
}
