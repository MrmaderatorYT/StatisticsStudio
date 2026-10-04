package com.ccs.statisticstudio.engine;

public class StatEngineFactory {
    private static StatEngine defaultEngine = null;

    public static synchronized StatEngine getEngine() {
        if (defaultEngine == null) {
            if (NativeStatEngine.isAvailable()) {
                defaultEngine = new NativeStatEngine();
            } else {
                defaultEngine = new JavaStatEngine();
            }
        }
        return defaultEngine;
    }

    public static StatEngine getJavaEngine() {
        return new JavaStatEngine();
    }

    public static StatEngine getNativeEngine() {
        return new NativeStatEngine();
    }
}
