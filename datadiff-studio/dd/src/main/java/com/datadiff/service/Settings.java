package com.datadiff.service;

import com.datadiff.engine.CompareOptions;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;

/** User preferences (comparison defaults, page size, temp folder). Stored as a small properties file. */
public final class Settings {
    private final Properties p = new Properties();
    private final File file = new File(AppPaths.dataDir(), "settings.properties");

    public Settings() {
        if (file.isFile()) {
            try (InputStream in = new FileInputStream(file)) {
                p.load(in);
            } catch (IOException ignored) {
                // defaults are used
            }
        }
        applyTempDir();
    }

    public boolean keyMode() {
        return Boolean.parseBoolean(p.getProperty("keyMode", "false"));
    }

    public CompareOptions.Direction direction() {
        try {
            return CompareOptions.Direction.valueOf(p.getProperty("direction", "SOURCE_TO_TARGET"));
        } catch (IllegalArgumentException e) {
            return CompareOptions.Direction.SOURCE_TO_TARGET;
        }
    }

    public boolean ignoreDuplicates() {
        return Boolean.parseBoolean(p.getProperty("ignoreDuplicates", "false"));
    }

    public boolean ignoreCase() {
        return Boolean.parseBoolean(p.getProperty("ignoreCase", "false"));
    }

    public boolean validateHeader() {
        return Boolean.parseBoolean(p.getProperty("validateHeader", "false"));
    }

    public String ignoredValues() {
        return p.getProperty("ignoredValues", "");
    }

    public int pageSize() {
        try {
            int n = Integer.parseInt(p.getProperty("pageSize", "500"));
            return Math.max(50, Math.min(5000, n));
        } catch (NumberFormatException e) {
            return 500;
        }
    }

    public String tempDir() {
        return p.getProperty("tempDir", "");
    }

    public void set(String key, Object value) {
        p.setProperty(key, String.valueOf(value));
    }

    public void save() {
        try (OutputStream out = new FileOutputStream(file)) {
            p.store(out, "DataDiff Studio settings");
        } catch (IOException ignored) {
            // not fatal
        }
        applyTempDir();
    }

    public void reset() {
        p.clear();
        save();
    }

    /** Temporary files go to the system temp folder unless a folder is chosen here (useful for a fast / big disk). */
    private void applyTempDir() {
        String t = tempDir();
        if (t != null && !t.trim().isEmpty() && new File(t).isDirectory()) {
            System.setProperty("datadiff.tmpdir", t);
        } else {
            System.clearProperty("datadiff.tmpdir");
        }
    }
}
