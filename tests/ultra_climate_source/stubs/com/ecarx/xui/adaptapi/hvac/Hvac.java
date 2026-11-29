package com.ecarx.xui.adaptapi.hvac;

import android.content.Context;

public final class Hvac {
    public enum Support { active, notavailable; }
    public static volatile Hvac instance;
    public static abstract class Readings implements IHvacState {
        public volatile double driver = 17, passenger = 17;
        public volatile int fan, loop=2, direction=3;
        public volatile boolean independent=true;
        public volatile boolean ac, power, lost;
    }
    private static final class VendorState extends Readings {
        public double getLeftAreaTemperature() { return driver; }
        public double getRightAreaTemperature() { return passenger; }
        public int getBlowingLevel() { return fan; }
        public boolean isAcOn() { return ac; }
        public boolean isHvacOn() { return power; }
        public boolean isAirConditionerAutoModeOn() { return true; }
        public boolean isDualAreaSeparatelyControllOn() { return independent; }
        public boolean isFrontDefrosting() { return false; }
        public boolean isRearDefrosting() {
            if (rearReadUnavailable) throw new IllegalStateException();
            return false;
        }
        public boolean isAcMax() { return false; }
        public int getIonsMode() { return 0x80; }
        public boolean isParkingAirPreConditioningOn() { return false; }
        public boolean isAcPTCHeat() { return true; }
        public boolean isPm25Warning() { return true; }
        public boolean getHvacOnOffInVehicleZone(int zone) { return zone == 0x20; }
        public boolean isHvacControlLockedInSpecifiedRow(int row) { return true; }
        public boolean isAcEco() { return false; }
        public boolean isAqsOn() { return false; }
        public int getLoopMode() { return loop; }
        public int getBlowingMode() { return direction; }
        public int getSeatHeatingLevel(int zone) { return zone == 1 ? 0x7ffffffd : 0; }
        public int getSeatVentilationLevel(int zone) { return 0; }
        public int getSeatMassageLevel(int zone) { return 0; }
        public boolean isACLostConnection() { return lost; }
    }
    public static Readings emptyState() { return new VendorState(); }
    public static volatile Readings seed = emptyState();
    public static volatile boolean rejected, failCreate, failWrite, dual = true;
    public static volatile int unsupported = -1;
    public static volatile boolean rearReadUnavailable;
    public static volatile boolean badAqs;
    public static volatile int unsupportedHeaterZone;
    public static volatile int unsupportedBlowingMode = 7;
    public volatile int lastZone;
    public final Readings state = seed;
    public volatile boolean enabled = true, removed;
    public volatile int reads, writes;
    public volatile double lastValue;
    public volatile String lastField;
    public volatile IHvacCallback callback;

    public static Hvac create(Context context) {
        if (failCreate) throw new SecurityException("denied");
        return instance = new Hvac();
    }
    public double[] getLeftTemperatureRange() { return new double[]{17.5, 31.5}; }
    public double[] getRightTemperatureRange() { return getLeftTemperatureRange(); }
    public int getMaxBlowingLevel() { return 7; }
    public double getTemperatureAdjustStepping() { return 0.5; }
    public boolean isSupportDual() { return dual; }
    public Support isFunctionSupported(int n) { return n == unsupported ? Support.notavailable : Support.active; }
    public void setCallback(IHvacCallback cb) { callback = cb; }
    public void unsetCallback(IHvacCallback cb) {
        if (cb != callback) throw new AssertionError("removed someone else's listener");
        callback = null;
        removed = true;
    }
    public boolean isHavcAvailable() { return enabled; }
    public IHvacState getHvacState() { reads++; return state; }
    private boolean sent(String field, double value) {
        if (failWrite) throw new SecurityException("write denied");
        lastField = field;
        lastValue = value;
        writes++;
        return !rejected;
    }
    public boolean setLeftAreaTemperature(double value) { return sent("driverC", value); }
    public boolean setRightAreaTemperature(double value) { return sent("passengerC", value); }
    public boolean setBlowingLevel(int value) { return sent("fanLevel", value); }
    public boolean isSeatHeatingSupported(int zone) { return true; }
    public boolean isSeatVentilationSupported(int zone) { return zone == 1; }
    public boolean isSeatMassageSupported(int zone) { return true; }
    public int[] getSupportedFunctionSubs(int type) {
        if (type == IHvacState.TYPE_AUTOMATIC_SEAT_VENTILATION_LEVEL) return new int[]{0,0x7ffffffd,0x7ffffffe,0x7fffffff};
        return new int[]{0,0x7ffffffd,0x7ffffffe};
    }
    public Support isSupportBlowingMode(int mode) { return mode == unsupportedBlowingMode ? Support.notavailable : Support.active; }
    public boolean setHavcPower(boolean v) { return sent("hvacOn", v ? 1 : 0); }
    public boolean setAirCoditionerAutoMode(boolean v) { return sent("autoOn", v ? 1 : 0); }
    public boolean setDual(boolean v) { return sent("dual",v ? 1 : 0); }
    public boolean setAcMax(boolean v) { return sent("maxAcOn",v ? 1 : 0); }
    public boolean setFrontDefrosting(boolean v) { return sent("frontDefrost",v ? 1 : 0); }
    public boolean setRearDefrosting(boolean v) { return sent("rearDefrost",v ? 1 : 0); }
    public boolean setIonsMode(int v) { return sent("ion",v); }
    public boolean setParkingAirPreConditioningOnOff(boolean v) { return sent("parked", v ? 1 : 0); }
    public boolean setAcPTCHeat(boolean v) { return sent("ptc",v ? 1 : 0); }
    public boolean setPm25Warning(boolean v) { return sent("pmwarn",v ? 1 : 0); }
    public boolean setHvacOnOffInVehicleZone(int zone, boolean v) { lastZone=zone; return sent("zonePower",v ? 1 : 0); }
    public boolean setHvacControlLockedInRow(int row, boolean v) { lastZone=row; return sent("rowLock",v ? 1 : 0); }
    public Support isFunctionSupportedByTarget(int capability, int zone) {
        return capability == IHvacState.TYPE_SEAT_HEATER && zone != unsupportedHeaterZone
                && (zone == 1 || zone == 4) ? Support.active : Support.notavailable;
    }
    public static volatile int pmState;
    public final IAQSState air = new IAQSState() {
        public boolean isAqsOn() { if (badAqs) throw new IllegalStateException(); return true; }
        public int getPM2_5SendorState() { return pmState; }
        public int getPM2_5AQI() { return 0; }
        public int getAmbientPM2_5AQI() { return 65535; }
        public int getCO2Value() { return 280; }
    };
    public IAQSState getAQSState() { return air; }
    public boolean setAcEco(boolean v) { return sent("acEco",v ? 1 : 0); }
    public boolean setAQS(boolean v) { return sent("aqsOn",v ? 1 : 0); }
    public boolean setLoopMode(int v) { return sent("loop",v); }
    public boolean setBlowingMode(int v) { return sent("direction",v); }
    public boolean setSeatHeating(int v,int zone) { lastZone=zone; return sent("heat",v); }
    public boolean setSeatVentilation(int v,int zone) { lastZone=zone; return sent("seatVent",v); }
    public boolean setSeatMassage(int v,int zone) { lastZone=zone; return sent("massage",v); }
    public boolean setAc(boolean value) { return sent("acOn", value ? 1 : 0); }
    public void report(double driver, double passenger, int fan, boolean ac, boolean power) {
        state.driver=driver; state.passenger=passenger; state.fan=fan; state.ac=ac; state.power=power;
        if (callback != null) callback.onStateChanged(state);
    }
}
