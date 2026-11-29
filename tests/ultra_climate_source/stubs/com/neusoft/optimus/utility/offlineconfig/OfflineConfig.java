package com.neusoft.optimus.utility.offlineconfig;

public final class OfflineConfig {
    public static volatile int windMode8 = 1;
    public static volatile boolean unavailable;

    public static int getE01OfflineConfig(int feature) {
        if (unavailable) throw new IllegalStateException("Vehicle configuration unavailable");
        return feature == 0xf5 ? windMode8 : -1;
    }
}
