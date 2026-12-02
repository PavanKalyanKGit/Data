package com.datadiff.storage;

import com.datadiff.engine.CancellationToken;
import com.datadiff.engine.ProgressListener;
import com.datadiff.model.RecordView;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Disk-backed result of one direction. Records are appended in file order; a fixed-width offset index gives O(1)
 * access to any record and small id files give O(1) paging of the Failed / Passed / Ignored / Duplicate filters.
 * Only the records of the visible page (plus a small bounded cache) are ever held in memory.
 */
public final class ResultStore implements Closeable {
    public static final int ALL = 0;
    public static final int FAILED = 1;
    public static final int PASSED = 2;
    public static final int IGNORED = 3;
    public static final int DUPLICATES = 4;
    private static final String[] LIST_FILES = { null, "fail.idx", "pass.idx", "ign.idx", "dup.idx" };
    private static final int CACHE_RECORDS = 2000;

    private final Path dir;
    private final boolean sourceSide;
    private final long count;
    private final RandomAccessFile records;
    private final RandomAccessFile offsets;
    private final Map<Long, RecordView> cache = new LinkedHashMap<Long, RecordView>(256, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, RecordView> e) {
            return size() > CACHE_RECORDS;
        }
    };
    private int searchSeq;
    private boolean closed;

    private ResultStore(Path dir, boolean sourceSide, long count) throws IOException {
        this.dir = dir;
        this.sourceSide = sourceSide;
        this.count = count;
        this.records = new RandomAccessFile(new File(dir.toFile(), "records.dat"), "r");
        this.offsets = new RandomAccessFile(new File(dir.toFile(), "offsets.idx"), "r");
    }

    public long count() {
        return count;
    }

    public boolean isSourceSide() {
        return sourceSide;
    }

    public RecordList list(int filter) {
        if (filter == ALL) {
            return new RecordList() {
                @Override
                public long size() {
                    return count;
                }

                @Override
                public long get(long i) {
                    return i + 1;
                }
            };
        }
        return new FileList(new File(dir.toFile(), LIST_FILES[filter]));
    }

    /** Record ids stored as 4-byte ints in a file. */
    private static final class FileList implements RecordList {
        private final File file;
        private final long size;
        private RandomAccessFile raf;

        FileList(File file) {
            this.file = file;
            this.size = file.length() / 4;
        }

        @Override
        public long size() {
            return size;
        }

        @Override
        public synchronized long get(long i) {
            long[] one = slice(i, 1);
            return one.length == 0 ? -1 : one[0];
        }

        @Override
        public synchronized long[] slice(long from, int cnt) {
            try {
                if (raf == null) {
                    raf = new RandomAccessFile(file, "r");
                }
                int n = (int) Math.max(0, Math.min(cnt, size - from));
                byte[] b = new byte[n * 4];
                raf.seek(from * 4);
                raf.readFully(b);
                long[] out = new long[n];
                for (int i = 0; i < n; i++) {
                    int p = i * 4;
                    out[i] = ((b[p] & 0xFF) << 24) | ((b[p + 1] & 0xFF) << 16) | ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
                }
                return out;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    public synchronized RecordView get(long recordNo) {
        if (closed || recordNo < 1 || recordNo > count) {
            return null;
        }
        RecordView hit = cache.get(recordNo);
        if (hit != null) {
            return hit;
        }
        try {
            offsets.seek((recordNo - 1) * 8L);
            long off = offsets.readLong();
            records.seek(off);
            int len = records.readInt();
            byte[] b = new byte[len];
            records.readFully(b);
            RecordView r = decode(b, recordNo);
            cache.put(recordNo, r);
            return r;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public List<RecordView> page(RecordList list, long from, int pageSize) {
        long[] ids = list.slice(from, pageSize);
        List<RecordView> out = new ArrayList<>(ids.length);
        for (long id : ids) {
            RecordView r = get(id);
            if (r != null) {
                out.add(r);
            }
        }
        return out;
    }

    /**
     * Text search over a list (case-insensitive, matches cells, details, classification, duplicate text and status).
     * The hits are written to a file, so even a search that matches millions of records uses little memory.
     */
    public RecordList search(RecordList base, String text, CancellationToken token, ProgressListener progress)
            throws IOException {
        String needle = text.toLowerCase(Locale.ROOT);
        File out;
        synchronized (this) {
            out = new File(dir.toFile(), "search" + (++searchSeq) + ".idx");
        }
        long n = base.size();
        try (DataOutputStream os = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(out), 1 << 16))) {
            final int block = 4096;
            for (long from = 0; from < n; from += block) {
                token.check();
                long[] ids = base.slice(from, block);
                for (long id : ids) {
                    RecordView r = readUncached(id);
                    if (r != null && matches(r, needle)) {
                        os.writeInt((int) id);
                    }
                }
                if (progress != null) {
                    progress.onProgress(n == 0 ? 1 : Math.min(1.0, (from + block) / (double) n), "Searching");
                }
            }
        } catch (RuntimeException e) {
            out.delete();
            throw e;
        }
        return new FileList(out);
    }

    private RecordView readUncached(long no) {
        synchronized (this) {
            RecordView c = cache.get(no);
            if (c != null) {
                return c;
            }
            try {
                offsets.seek((no - 1) * 8L);
                records.seek(offsets.readLong());
                int len = records.readInt();
                byte[] b = new byte[len];
                records.readFully(b);
                return decode(b, no);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private boolean matches(RecordView r, String needle) {
        if (r.statusText().toLowerCase(Locale.ROOT).contains(needle)
                || r.details.toLowerCase(Locale.ROOT).contains(needle)
                || r.dup.toLowerCase(Locale.ROOT).contains(needle)
                || String.valueOf(r.recordNo).equals(needle)) {
            return true;
        }
        for (String c : r.cells) {
            if (c != null && c.toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        for (String[] d : r.diffs) {
            if (d[1].toLowerCase(Locale.ROOT).contains(needle) || d[2].toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return r.classification(sourceSide).toLowerCase(Locale.ROOT).contains(needle);
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        cache.clear();
        try {
            records.close();
        } catch (IOException ignored) {
            // best effort
        }
        try {
            offsets.close();
        } catch (IOException ignored) {
            // best effort
        }
        TempArea.deleteTree(dir);
    }

    // ---------------------------------------------------------------- encoding

    private static RecordView decode(byte[] b, long no) {
        int[] p = { 0 };
        RecordView r = new RecordView();
        r.recordNo = no;
        r.status = b[p[0]++];
        int fl = b[p[0]++];
        r.allFlags = (fl & 1) != 0;
        r.repeat = (fl & 2) != 0;
        r.matchedRow = getInt(b, p);
        r.dup = getStr(b, p);
        r.details = getStr(b, p);
        int n = getInt(b, p);
        r.cells = new String[n];
        for (int i = 0; i < n; i++) {
            r.cells[i] = getStr(b, p);
        }
        int d = getInt(b, p);
        if (d > 0) {
            List<String[]> list = new ArrayList<>(d);
            for (int i = 0; i < d; i++) {
                list.add(new String[] { getStr(b, p), getStr(b, p), getStr(b, p), String.valueOf(getInt(b, p)) });
            }
            r.diffs = list;
        } else {
            r.diffs = Collections.emptyList();
        }
        return r;
    }

    private static int getInt(byte[] b, int[] p) {
        int i = p[0];
        p[0] += 4;
        return ((b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16) | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
    }

    private static String getStr(byte[] b, int[] p) {
        int len = getInt(b, p);
        if (len < 0) {
            return null;
        }
        String s = new String(b, p[0], len, StandardCharsets.UTF_8);
        p[0] += len;
        return s;
    }

    // ---------------------------------------------------------------- writer

    /** Appends records in order. Call finish() for the readable store, or abort() to delete everything. */
    public static final class Writer implements Closeable {
        private final Path dir;
        private final boolean sourceSide;
        private final DataOutputStream rec;
        private final DataOutputStream off;
        private final DataOutputStream[] lists = new DataOutputStream[5];
        private byte[] buf = new byte[1 << 14];
        private int len;
        private long pos;
        private long count;
        private boolean done;

        public Writer(boolean sourceSide) throws IOException {
            this.sourceSide = sourceSide;
            this.dir = TempArea.newRunDir("result");
            this.rec = open("records.dat", 1 << 18);
            this.off = open("offsets.idx", 1 << 16);
            for (int i = 1; i < 5; i++) {
                lists[i] = open(LIST_FILES[i], 1 << 15);
            }
        }

        private DataOutputStream open(String name, int buffer) throws IOException {
            return new DataOutputStream(new BufferedOutputStream(new FileOutputStream(new File(dir.toFile(), name)), buffer));
        }

        private void need(int n) {
            if (len + n > buf.length) {
                buf = Arrays.copyOf(buf, Math.max(buf.length * 2, len + n));
            }
        }

        private void putInt(int v) {
            need(4);
            buf[len++] = (byte) (v >>> 24);
            buf[len++] = (byte) (v >>> 16);
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) v;
        }

        private void putStr(String s) {
            if (s == null) {
                putInt(-1);
                return;
            }
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            putInt(b.length);
            need(b.length);
            System.arraycopy(b, 0, buf, len, b.length);
            len += b.length;
        }

        public void add(RecordView r) throws IOException {
            count++;
            len = 0;
            need(2);
            buf[len++] = r.status;
            buf[len++] = (byte) ((r.allFlags ? 1 : 0) | (r.repeat ? 2 : 0));
            putInt(r.matchedRow);
            putStr(r.dup);
            putStr(r.details);
            putInt(r.cells.length);
            for (String c : r.cells) {
                putStr(c);
            }
            putInt(r.diffs.size());
            for (String[] d : r.diffs) {
                putStr(d[0]);
                putStr(d[1]);
                putStr(d[2]);
                putInt(Integer.parseInt(d[3]));
            }
            off.writeLong(pos);
            rec.writeInt(len);
            rec.write(buf, 0, len);
            pos += 4 + len;
            int id = (int) count;
            if (r.status == RecordView.FAIL) {
                lists[FAILED].writeInt(id);
            } else if (r.status == RecordView.PASS) {
                lists[PASSED].writeInt(id);
            } else {
                lists[IGNORED].writeInt(id);
            }
            if (r.repeat) {
                lists[DUPLICATES].writeInt(id);
            }
        }

        public ResultStore finish() throws IOException {
            closeStreams();
            done = true;
            return new ResultStore(dir, sourceSide, count);
        }

        private void closeStreams() throws IOException {
            rec.close();
            off.close();
            for (int i = 1; i < 5; i++) {
                lists[i].close();
            }
        }

        /** Deletes everything (error / cancel). */
        @Override
        public void close() {
            if (done) {
                return;
            }
            try {
                closeStreams();
            } catch (IOException ignored) {
                // best effort
            }
            TempArea.deleteTree(dir);
            done = true;
        }
    }
}
