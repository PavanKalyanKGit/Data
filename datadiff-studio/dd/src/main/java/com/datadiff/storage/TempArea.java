package com.datadiff.storage;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Where temporary files of the application live. Every comparison run gets its own new directory with a random
 * name, so concurrent runs never share or delete each other's files.
 */
public final class TempArea {
    public static final String PREFIX = "datadiff-";
    private static final long STALE_HOURS = 24;

    private TempArea() {
    }

    public static Path baseDir() {
        String custom = System.getProperty("datadiff.tmpdir");
        return new File(custom != null && !custom.isEmpty() ? custom : System.getProperty("java.io.tmpdir")).toPath();
    }

    public static Path newRunDir(String kind) throws IOException {
        Path base = baseDir();
        Files.createDirectories(base);
        return Files.createTempDirectory(base, PREFIX + kind + "-");
    }

    public static void deleteTree(Path dir) {
        if (dir == null) {
            return;
        }
        File[] kids = dir.toFile().listFiles();
        if (kids != null) {
            for (File k : kids) {
                if (k.isDirectory()) {
                    deleteTree(k.toPath());
                } else {
                    k.delete();
                }
            }
        }
        dir.toFile().delete();
    }

    /** Removes leftovers of runs that were killed (older than 24 h). Safe to call at start-up. */
    public static void purgeStale() {
        long limit = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(STALE_HOURS);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(baseDir(), PREFIX + "*")) {
            for (Path p : ds) {
                if (Files.isDirectory(p) && p.toFile().lastModified() < limit) {
                    deleteTree(p);
                }
            }
        } catch (Exception ignored) {
            // best effort
        }
    }
}
