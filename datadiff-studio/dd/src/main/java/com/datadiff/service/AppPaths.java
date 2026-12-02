package com.datadiff.service;

import java.io.File;

/** Per-user folder for settings and history (only small text files, never CSV contents). */
public final class AppPaths {
    private AppPaths() {
    }

    public static File dataDir() {
        String appData = System.getenv("APPDATA");
        File dir = appData != null && !appData.isEmpty() ? new File(appData, "DataDiffStudio")
                : new File(System.getProperty("user.home"), ".datadiffstudio");
        dir.mkdirs();
        return dir;
    }
}
