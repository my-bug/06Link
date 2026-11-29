package com.ecarx.xui.adaptapi.hvac;

public interface IHvacCallback {
    void onAQSStateChanged(IAQSState state);
    void onStateChanged(IHvacState state);
    void onHvacAvailable(boolean available);
}
