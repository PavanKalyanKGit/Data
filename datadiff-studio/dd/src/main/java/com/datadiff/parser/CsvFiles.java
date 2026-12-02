package com.datadiff.parser;

import com.opencsv.CSVReader;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

/** Opens CSV files exactly like the original command: UTF-8, BOM skipped, opencsv defaults. */
public final class CsvFiles {
    public static final int IO_BUFFER = 1 << 17;

    private CsvFiles() {
    }

    /** Counts the bytes that were read, so the progress bar can follow the position in the file. */
    private static final class CountingInputStream extends InputStream {
        private final InputStream in;
        private final AtomicLong counter;

        CountingInputStream(InputStream in, AtomicLong counter) {
            this.in = in;
            this.counter = counter;
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) {
                counter.incrementAndGet();
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n > 0) {
                counter.addAndGet(n);
            }
            return n;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    public static CSVReader open(String path, AtomicLong bytesRead) throws IOException {
        InputStream raw = new FileInputStream(path);
        if (bytesRead != null) {
            raw = new CountingInputStream(raw, bytesRead);
        }
        BufferedReader br = new BufferedReader(new InputStreamReader(raw, StandardCharsets.UTF_8), IO_BUFFER);
        try {
            br.mark(1);
            if (br.read() != 0xFEFF) {
                br.reset();
            }
            return new CSVReader(br);
        } catch (IOException | RuntimeException e) {
            br.close();
            throw e;
        }
    }

    public static CSVReader open(String path) throws IOException {
        return open(path, null);
    }

    /** Reads just the header row (null for an empty file). */
    public static String[] readHeader(String path) throws Exception {
        try (CSVReader r = open(path)) {
            return r.readNext();
        }
    }
}
