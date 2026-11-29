package com.ecarx.xui.adaptapi.hvac;

public interface IHvacState {
    public static final int TYPE_LEFT_TEMPERATURE=39, TYPE_RIGHT_TEMPERATURE=31, TYPE_FAN_SPEED=43, TYPE_AC=37;
    int TYPE_AIR_CONDITIONER_AUTO=44, TYPE_DUAL=11, TYPE_FRONT_DEFROST=7, TYPE_REAR_DEFROST=9, TYPE_AC_MAX=6;
    int TYPE_AUTOMATIC_SEAT_HEAT_LEVEL=18, TYPE_AUTOMATIC_SEAT_VENTILATION_LEVEL=19, TYPE_SEAT_MASSAGE=33;
    int TYPE_SEAT_HEATER = 0x0c;
    int TYPE_ION=29, TYPE_PARKING_AIR_PRE_CONDITIONING=22, TYPE_AC_PTC_HEAT=91, TYPE_PM25_WARNING=34;
    int TYPE_INDOOR_PM25=36, TYPE_AMBIENT_PM25=35, TYPE_AC_CO2=92;
    int TYPE_REAR_LOCK=30, TYPE_AC_RCP=94, TYPE_AC_THRID_PANEL=95;
    int getIonsMode();
    boolean isParkingAirPreConditioningOn();
    boolean isAcPTCHeat();
    boolean isPm25Warning();
    boolean isHvacControlLockedInSpecifiedRow(int row);
    boolean getHvacOnOffInVehicleZone(int zone);
    int TYPE_ECO_SWITCH=58, TYPE_AQS=28;
    boolean isAirConditionerAutoModeOn();
    boolean isDualAreaSeparatelyControllOn();
    boolean isFrontDefrosting();
    boolean isRearDefrosting();
    boolean isAcMax();
    boolean isAcEco();
    boolean isAqsOn();
    int getLoopMode();
    int getBlowingMode();
    int getSeatHeatingLevel(int zone);
    int getSeatVentilationLevel(int zone);
    int getSeatMassageLevel(int zone);
    double getLeftAreaTemperature();
    double getRightAreaTemperature();
    int getBlowingLevel();
    boolean isAcOn();
    boolean isHvacOn();
    boolean isACLostConnection();
}
