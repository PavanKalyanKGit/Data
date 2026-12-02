package com.datadiff.storage;

/** An ordered list of record numbers (1-based) - all records, or a filtered / searched subset kept on disk. */
public interface RecordList {
    long size();

    /** Record number at position i (0-based). */
    long get(long i);

    /** Record numbers for positions [from, from+count), clipped to the list size. */
    default long[] slice(long from, int count) {
        long n = Math.max(0, Math.min(count, size() - from));
        long[] out = new long[(int) n];
        for (int i = 0; i < n; i++) {
            out[i] = get(from + i);
        }
        return out;
    }
}
