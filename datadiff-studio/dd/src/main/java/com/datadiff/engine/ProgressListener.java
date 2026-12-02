package com.datadiff.engine;

@FunctionalInterface
public interface ProgressListener {
    ProgressListener NONE = (f, m) -> { };

    /** @param fraction 0..1 overall progress, @param message short phase text */
    void onProgress(double fraction, String message);
}
