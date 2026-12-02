package com.datadiff;

import com.datadiff.engine.CancellationToken;
import com.datadiff.engine.CompareOptions;
import com.datadiff.engine.ComparisonEngine;
import com.datadiff.model.ComparisonResult;
import com.datadiff.model.RecordView;
import com.datadiff.storage.ResultStore;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class TestSupport {
    static final Path TMP;

    static {
        try {
            TMP = Files.createTempDirectory("datadiff-tests-");
            System.setProperty("datadiff.tmpdir", TMP.toString());
            Runtime.getRuntime().addShutdownHook(new Thread(() -> com.datadiff.storage.TempArea.deleteTree(TMP)));
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private TestSupport() {
    }

    static String csv(String name, String content) throws IOException {
        Path dir = Files.createTempDirectory(TMP.resolve(".."), "datadiff-in-");
        dir.toFile().deleteOnExit();
        File f = new File(dir.toFile(), name);
        Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
        f.deleteOnExit();
        return f.getPath();
    }

    static CompareOptions opts(String src, String tgt, boolean key, CompareOptions.Direction d) {
        CompareOptions o = new CompareOptions();
        o.sourcePath = src;
        o.targetPath = tgt;
        o.keyMode = key;
        o.direction = d;
        return o;
    }

    static ComparisonResult run(CompareOptions o) throws Exception {
        return new ComparisonEngine().run(o, new CancellationToken(), null);
    }

    static List<RecordView> all(ResultStore s) {
        return s.page(s.list(ResultStore.ALL), 0, (int) Math.min(Integer.MAX_VALUE, s.count()));
    }

    /** Number of leftover temp folders of the application (must be 1: only the tests' own root is outside). */
    static int leftoverRunDirs() {
        String[] n = TMP.toFile().list();
        return n == null ? 0 : n.length;
    }
}
