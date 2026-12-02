package com.datadiff.model;

import com.datadiff.engine.CompareOptions;
import com.datadiff.storage.ResultStore;

import java.io.Closeable;
import java.time.LocalDateTime;

/** Outcome of one comparison. Owns the disk-backed result stores; close() removes their files. */
public final class ComparisonResult implements Closeable {
    public final CompareOptions options;
    public final String sourceName;
    public final String targetName;
    public final long sourceRecords;
    public final long targetRecords;
    public final long sourceDuplicates;
    public final long targetDuplicates;
    public final String keyColumn;           // null in Full Row Match
    public final DirectionSummary s2t;       // null when not compared
    public final DirectionSummary t2s;       // null when not compared
    public final ResultStore s2tStore;
    public final ResultStore t2sStore;
    public final Timings timings;
    public final long elapsedNanos;
    public final LocalDateTime finishedAt = LocalDateTime.now();

    public ComparisonResult(CompareOptions options, String sourceName, String targetName, long sourceRecords,
            long targetRecords, long sourceDuplicates, long targetDuplicates, String keyColumn, DirectionSummary s2t,
            DirectionSummary t2s, ResultStore s2tStore, ResultStore t2sStore, Timings timings, long elapsedNanos) {
        this.options = options;
        this.sourceName = sourceName;
        this.targetName = targetName;
        this.sourceRecords = sourceRecords;
        this.targetRecords = targetRecords;
        this.sourceDuplicates = sourceDuplicates;
        this.targetDuplicates = targetDuplicates;
        this.keyColumn = keyColumn;
        this.s2t = s2t;
        this.t2s = t2s;
        this.s2tStore = s2tStore;
        this.t2sStore = t2sStore;
        this.timings = timings;
        this.elapsedNanos = elapsedNanos;
    }

    public long totalFailed() {
        return (s2t != null ? s2t.fail : 0) + (t2s != null ? t2s.fail : 0);
    }

    /** PASS when no direction has a failed record (same rule as the original: totalMismatches == 0). */
    public boolean passed() {
        return totalFailed() == 0;
    }

    @Override
    public void close() {
        if (s2tStore != null) {
            s2tStore.close();
        }
        if (t2sStore != null) {
            t2sStore.close();
        }
    }
}
