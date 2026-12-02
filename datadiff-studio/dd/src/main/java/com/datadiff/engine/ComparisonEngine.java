package com.datadiff.engine;

import com.datadiff.model.ComparisonResult;
import com.datadiff.model.DirectionSummary;
import com.datadiff.model.RecordView;
import com.datadiff.model.Timings;
import com.datadiff.parser.CsvFiles;
import com.datadiff.storage.ResultStore;
import com.opencsv.CSVReader;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The comparison engine. Same two-pass design as the original command:
 * pass 1 reads both files once, indexes every key / row and keeps the parsed rows in a temporary disk file;
 * pass 2 walks the rows again from that file, marks each record and writes it to a disk-backed result store.
 * No UI classes are used here. Every run has its own temp folders, so runs can execute concurrently.
 */
public final class ComparisonEngine {

    public ComparisonResult run(CompareOptions o, CancellationToken token, ProgressListener progress) throws Exception {
        final ProgressListener pl = progress == null ? ProgressListener.NONE : progress;
        final long t0 = System.nanoTime();
        final Timings timings = new Timings();
        validateFile(o.sourcePath, "Source");
        validateFile(o.targetPath, "Target");

        final boolean s2t = o.direction.srcToTgt();
        final boolean t2s = o.direction.tgtToSrc();
        final boolean keyMode = o.keyMode;
        Set<String> ignored = Normalizer.buildIgnored(o.ignoredValues);

        IndexedFile src = null;
        IndexedFile tgt = null;
        ResultStore.Writer w1 = null;
        ResultStore.Writer w2 = null;
        ExecTemp tmp = new ExecTemp();
        boolean ok = false;
        String stampBefore = stamp(o.sourcePath) + "|" + stamp(o.targetPath);
        try {
            // Pass 1. Key Match: the source rows are needed by the target side and the other way round (to compare
            // columns). Full Row Match: each side needs only its own rows, and no key-column work is done.
            IndexedFile[] maps = buildMaps(o, ignored, keyMode, s2t || (keyMode && t2s), t2s || (keyMode && s2t),
                    token, tmp, timings, pl);
            src = maps[0];
            tgt = maps[1];
            token.check();

            if (src.totalRowsRead == 0 || tgt.totalRowsRead == 0) {
                throw new ComparisonException(
                        "Source or Target file is completely empty. Both files must contain at least one record.");
            }
            if (src.totalRowsRead <= 1 || tgt.totalRowsRead <= 1) {
                throw new ComparisonException(o.validateHeader
                        ? "Header Mode is Including. Source and Target files must contain at least one header row and at least one data record. A file containing only a header is not allowed."
                        : "Source or Target file is completely empty. Both files must contain at least one record, excluding the header");
            }
            String[] h1 = src.header;
            String[] h2 = tgt.header;
            String n1 = new File(o.sourcePath).getName();
            String n2 = new File(o.targetPath).getName();
            if (o.validateHeader && !Normalizer.headersMatch(h1, h2)) {
                throw new ComparisonException("Header validation failed: headers of \"" + n1 + "\" and \"" + n2
                        + "\" do not match (or have a different number of columns).");
            }

            // Link both sides (keys are then not needed any more)
            long tLink = System.nanoTime();
            pl.onProgress(0.46, "Linking records");
            DirectionPass pS = s2t ? new DirectionPass(true, src, tgt, h1, h2, keyMode, o.ignoreCase,
                    o.ignoreDuplicates, ignored, token) : null;
            DirectionPass pT = t2s ? new DirectionPass(false, tgt, src, h1, h2, keyMode, o.ignoreCase,
                    o.ignoreDuplicates, ignored, token) : null;
            src.positions.clear();
            tgt.positions.clear();
            timings.put("link-keys", System.nanoTime() - tLink);

            // Pass 2: match and write results
            long total = (pS != null ? src.recordCount : 0) + (t2s ? tgt.recordCount : 0);
            long[] done = { 0 };
            DirectionSummary sumS = null;
            DirectionSummary sumT = null;
            if (pS != null) {
                w1 = new ResultStore.Writer(true);
                drain(pS, w1, total, done, token, timings, pl);
                sumS = summary(true, pS, src, h1, "Source to Target");
            }
            if (pT != null) {
                w2 = new ResultStore.Writer(false);
                drain(pT, w2, total, done, token, timings, pl);
                sumT = summary(false, pT, tgt, h2, "Target to Source");
            }
            token.check();
            if (!stampBefore.equals(stamp(o.sourcePath) + "|" + stamp(o.targetPath))) {
                throw new ComparisonException("The Source or Target file was changed while it was being compared. "
                        + "The result was discarded, run the comparison again.");
            }
            ResultStore st1 = w1 != null ? w1.finish() : null;
            ResultStore st2 = w2 != null ? w2.finish() : null;
            w1 = null;
            w2 = null;
            timings.put("total", System.nanoTime() - t0);
            pl.onProgress(1.0, "Done");
            ok = true;
            return new ComparisonResult(o, n1, n2, src.recordCount, tgt.recordCount, src.duplicateCount,
                    tgt.duplicateCount, keyMode ? Normalizer.columnName(h1, h2, 0) : null, sumS, sumT, st1, st2,
                    timings, System.nanoTime() - t0);
        } finally {
            if (w1 != null) {
                w1.close();
            }
            if (w2 != null) {
                w2.close();
            }
            if (src != null) {
                src.release();
            }
            if (tgt != null) {
                tgt.release();
            }
            tmp.close(); // all readers are finished or cancelled by now
            if (!ok) {
                // nothing else to clean: result stores of a failed run were closed above
            }
        }
    }

    private static DirectionSummary summary(boolean srcSide, DirectionPass p, IndexedFile f, String[] header,
            String name) {
        DirectionSummary s = new DirectionSummary(srcSide, header, f.maxCols);
        s.records = f.recordCount;
        s.duplicates = f.duplicateCount;
        s.pass = p.pass;
        s.fail = p.fail;
        s.ignored = p.ignoredCount;
        s.notFoundKey = p.ftKey;
        s.notFoundDup = p.ftDup;
        s.columnMismatch = p.ftMis;
        s.failedColumns = new ArrayList<>(p.failedCols);
        return s;
    }

    private static void drain(DirectionPass p, ResultStore.Writer w, long total, long[] done, CancellationToken token,
            Timings timings, ProgressListener pl) throws Exception {
        long matchNs = 0;
        long writeNs = 0;
        RecordView r;
        long n = 0;
        while (true) {
            long a = System.nanoTime();
            r = p.next();
            long b = System.nanoTime();
            if (r == null) {
                matchNs += b - a;
                break;
            }
            w.add(r);
            long c = System.nanoTime();
            matchNs += b - a;
            writeNs += c - b;
            done[0]++;
            if ((++n & 0x3FFF) == 0) {
                pl.onProgress(0.5 + 0.5 * (total == 0 ? 1 : (double) done[0] / total),
                        (p.isSource ? "Source to Target" : "Target to Source") + ": " + done[0] + " records");
            }
        }
        timings.add("match", matchNs);
        timings.add("result-generation", writeNs);
    }

    // ------------------------------------------------------------ pass 1

    private IndexedFile[] buildMaps(CompareOptions o, Set<String> ignored, boolean keyMode, boolean keepSrc,
            boolean keepTgt, CancellationToken token, ExecTemp tmp, Timings timings, ProgressListener pl)
            throws Exception {
        final AtomicLong bytesS = new AtomicLong();
        final AtomicLong bytesT = new AtomicLong();
        final long sizeAll = Math.max(1, new File(o.sourcePath).length() + new File(o.targetPath).length());
        ExecutorService ex = Executors.newFixedThreadPool(2, r -> {
            Thread th = new Thread(r, "datadiff-reader");
            th.setDaemon(true);
            return th;
        });
        Future<IndexedFile> fs = ex.submit(() -> buildIndex("source", o.sourcePath, o, ignored, keyMode, keepSrc,
                token, tmp, timings, bytesS));
        Future<IndexedFile> ft = ex.submit(() -> buildIndex("target", o.targetPath, o, ignored, keyMode, keepTgt,
                token, tmp, timings, bytesT));
        try {
            IndexedFile s = await(fs, token, () -> pl.onProgress(0.45 * (bytesS.get() + bytesT.get()) / sizeAll,
                    "Reading and indexing files"));
            IndexedFile t = await(ft, token, () -> pl.onProgress(0.45 * (bytesS.get() + bytesT.get()) / sizeAll,
                    "Reading and indexing files"));
            return new IndexedFile[] { s, t };
        } catch (Throwable e) {
            token.cancel(); // helpers stop at their next row
            releaseIfDone(fs);
            releaseIfDone(ft);
            throw e;
        } finally {
            ex.shutdownNow();
            boolean interrupted = Thread.interrupted();
            try {
                ex.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                interrupted = true;
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private static IndexedFile await(Future<IndexedFile> f, CancellationToken token, Runnable tick) throws Exception {
        while (true) {
            try {
                return f.get(150, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                if (token.isCancelled()) {
                    token.cancel();
                    throw new ComparisonCancelledException();
                }
                tick.run();
            } catch (InterruptedException ie) {
                token.cancel();
                Thread.currentThread().interrupt();
                throw new ComparisonCancelledException();
            } catch (ExecutionException ee) {
                Throwable c = ee.getCause();
                if (c instanceof ComparisonException) {
                    throw (ComparisonException) c;
                }
                if (c instanceof Error) {
                    throw (Error) c;
                }
                throw new ComparisonException(c == null || c.getMessage() == null ? "Error reading CSV file."
                        : c.getMessage(), c);
            }
        }
    }

    private static void releaseIfDone(Future<IndexedFile> f) {
        if (f.isDone() && !f.isCancelled()) {
            try {
                f.get().release();
            } catch (Exception ignoredEx) {
                // that build failed and already deleted its own temp file
            }
        }
    }

    /** Reads one CSV file once: parse (reader time) and index (key building + hashing) are timed separately. */
    private IndexedFile buildIndex(String label, String path, CompareOptions o, Set<String> ignored, boolean keyOnly,
            boolean keepRows, CancellationToken token, ExecTemp tmp, Timings timings, AtomicLong bytes)
            throws Exception {
        Map<String, PosList> positions = new HashMap<>(1 << 16);
        RowStore store = keepRows ? new RowStore(tmp) : null;
        long duplicateCount = 0;
        long recordCount = 0;
        long totalRowsRead = 0;
        int maxCols = 0;
        String[] header = null;
        PosList[] rowEntry = new PosList[1 << 12];
        long parseNs = 0;
        long indexNs = 0;
        try (CSVReader reader = CsvFiles.open(path, bytes)) {
            boolean first = true;
            while (true) {
                long a = System.nanoTime();
                String[] row = reader.readNext();
                long b = System.nanoTime();
                parseNs += b - a;
                if (row == null) {
                    break;
                }
                token.check();
                totalRowsRead++;
                if (row.length > maxCols) {
                    maxCols = row.length;
                }
                if (first) {
                    first = false;
                    header = row;
                    continue;
                }
                recordCount++;
                if (recordCount > Integer.MAX_VALUE - 8) {
                    throw new ComparisonException("File has more than " + (Integer.MAX_VALUE - 8)
                            + " data rows; row indexes cannot be tracked: " + path);
                }
                String key = Normalizer.recordKey(row, keyOnly, o.ignoreCase, ignored);
                PosList pl = new PosList();
                PosList seen = positions.putIfAbsent(key, pl);
                if (seen == null) {
                    pl.add((int) recordCount);
                } else {
                    pl = seen;
                    duplicateCount++;
                    if (!o.ignoreDuplicates) {
                        pl.add((int) recordCount);
                    }
                }
                pl.total++;
                if (recordCount > rowEntry.length) {
                    rowEntry = Arrays.copyOf(rowEntry,
                            (int) Math.min(Integer.MAX_VALUE - 8L, rowEntry.length * 3L / 2 + 16));
                }
                rowEntry[(int) recordCount - 1] = pl;
                if (store != null) {
                    store.append((int) recordCount, row);
                }
                indexNs += System.nanoTime() - b;
            }
            if (store != null) {
                store.seal();
            }
        } catch (ComparisonException ce) {
            closeStore(store);
            throw ce;
        } catch (Error err) {
            closeStore(store);
            throw err;
        } catch (Exception e) {
            closeStore(store);
            throw new ComparisonException("Error reading CSV file: " + path + " - " + e.getMessage()
                    + " (after record " + totalRowsRead + ")", e);
        }
        timings.add("parse-" + label, parseNs);
        timings.add("index-" + label, indexNs);
        IndexedFile res = new IndexedFile(positions, header, duplicateCount, recordCount, totalRowsRead, maxCols, store);
        res.rowEntry = rowEntry;
        return res;
    }

    private static void closeStore(RowStore s) {
        if (s != null) {
            try {
                s.close();
            } catch (Exception ignored) {
                // best effort
            }
        }
    }

    private static void validateFile(String path, String what) {
        if (path == null || path.trim().isEmpty()) {
            throw new ComparisonException(what + " file cannot be empty.");
        }
        File f = new File(path);
        if (!f.exists() || !f.isFile()) {
            throw new ComparisonException("File not found: " + path);
        }
        if (!f.canRead()) {
            throw new ComparisonException("File not readable: " + path);
        }
    }

    private static String stamp(String path) {
        File f = new File(path);
        return f.length() + ":" + f.lastModified();
    }
}
