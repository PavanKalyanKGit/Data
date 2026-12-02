package com.datadiff.service;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Execution history: one line of metadata per run (file paths, options, duration, status). No CSV content. */
public final class HistoryStore {
    private static final int MAX_ENTRIES = 500;

    public static final class Entry {
        public final String when;
        public final String source;
        public final String target;
        public final String mode;
        public final String direction;
        public final long millis;
        public final String status; // PASS / FAIL / ERROR

        public Entry(String when, String source, String target, String mode, String direction, long millis,
                String status) {
            this.when = when;
            this.source = source;
            this.target = target;
            this.mode = mode;
            this.direction = direction;
            this.millis = millis;
            this.status = status;
        }
    }

    private final File file = new File(AppPaths.dataDir(), "history.tsv");

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "");
    }

    private static String unesc(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                sb.append(n == 't' ? '\t' : n == 'n' ? '\n' : n);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public synchronized List<Entry> load() {
        List<Entry> out = new ArrayList<>();
        if (!file.isFile()) {
            return out;
        }
        try (BufferedReader r = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] f = line.split("\t", -1);
                if (f.length >= 7) {
                    long ms;
                    try {
                        ms = Long.parseLong(f[5]);
                    } catch (NumberFormatException e) {
                        ms = 0;
                    }
                    out.add(new Entry(unesc(f[0]), unesc(f[1]), unesc(f[2]), unesc(f[3]), unesc(f[4]), ms, f[6]));
                }
            }
        } catch (IOException ignored) {
            // empty history
        }
        Collections.reverse(out); // newest first
        return out;
    }

    public synchronized void add(Entry e) {
        List<Entry> all = load();
        Collections.reverse(all); // oldest first
        all.add(e);
        while (all.size() > MAX_ENTRIES) {
            all.remove(0);
        }
        try (BufferedWriter w = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            for (Entry x : all) {
                w.write(esc(x.when) + "\t" + esc(x.source) + "\t" + esc(x.target) + "\t" + esc(x.mode) + "\t"
                        + esc(x.direction) + "\t" + x.millis + "\t" + x.status + "\n");
            }
        } catch (IOException ignored) {
            // history is optional
        }
    }

    public synchronized void clear() {
        file.delete();
    }
}
