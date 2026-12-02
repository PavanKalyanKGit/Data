package com.datadiff.engine;

import java.util.Map;

/** Result of pass 1 for one file (the original FrequencyMapResult). */
final class IndexedFile {
    final Map<String, PosList> positions;
    final String[] header;
    final long duplicateCount;   // how many times an already seen key or row is repeated
    final long recordCount;
    final long totalRowsRead;
    final int maxCols;
    final RowStore store;        // rows saved to disk for pass 2 (null when this side is not listed)
    PosList[] rowEntry;          // entry of every data row (row 1 is index 0)

    IndexedFile(Map<String, PosList> positions, String[] header, long duplicateCount, long recordCount,
            long totalRowsRead, int maxCols, RowStore store) {
        this.positions = positions;
        this.header = header;
        this.duplicateCount = duplicateCount;
        this.recordCount = recordCount;
        this.totalRowsRead = totalRowsRead;
        this.maxCols = maxCols;
        this.store = store;
    }

    void release() {
        if (store != null) {
            try {
                store.close();
            } catch (Exception ignored) {
                // best effort: delete the temp file
            }
        }
        positions.clear();
        rowEntry = null;
    }
}
