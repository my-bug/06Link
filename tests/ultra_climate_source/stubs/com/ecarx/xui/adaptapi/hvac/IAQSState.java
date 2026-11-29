package com.ecarx.xui.adaptapi.hvac;

public interface IAQSState {
    boolean isAqsOn();
    int getPM2_5SendorState();
    int getPM2_5AQI();
    int getAmbientPM2_5AQI();
    int getCO2Value();
}
