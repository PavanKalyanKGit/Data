package com.datadiff.engine;

import com.datadiff.model.RecordView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pass 2 for one direction: walks the rows of one file in order and checks each against the other file.
 * This is the original "Side.next()" with the same matching rules, duplicate handling and column comparison.
 */
final class DirectionPass {
    final boolean isSource;
    private final RowStore ownStore;
    private final long ownCount;
    private int ownRow;
    private final int width;
    private final RowStore oppStore;
    private final PosList[] rowEntry;
    private int rowNo;
    private final String[] h1;
    private final String[] h2;
    private final boolean keyMode;
    private final boolean ignoreCase;
    private final boolean ignoreDuplicates;
    private final Set<String> ignored;
    private final CancellationToken token;
    private final String oppName;

    long pass;
    long fail;
    long ignoredCount;
    long repeats;
    long ftKey;
    long ftDup;
    long ftMis;
    final Set<String> failedCols = new LinkedHashSet<>();

    DirectionPass(boolean isSource, IndexedFile own, IndexedFile opp, String[] h1, String[] h2, boolean keyMode,
            boolean ignoreCase, boolean ignoreDuplicates, Set<String> ignored, CancellationToken token) {
        this.isSource = isSource;
        this.rowEntry = own.rowEntry;
        this.ownStore = own.store;
        this.ownCount = own.recordCount;
        this.width = own.maxCols;
        this.oppStore = opp.store;
        this.h1 = h1;
        this.h2 = h2;
        this.keyMode = keyMode;
        this.ignoreCase = ignoreCase;
        this.ignoreDuplicates = ignoreDuplicates;
        this.ignored = ignored;
        this.token = token;
        this.oppName = isSource ? "Target" : "Source";
        // Every key of this side is looked up on the other side once here, so pass 2 does not have to build
        // the key of every row again (normalize, join, hash) and look it up twice.
        int done = 0;
        for (Map.Entry<String, PosList> e : own.positions.entrySet()) {
            e.getValue().link = opp.positions.get(e.getKey());
            if ((++done & 0xFFFFF) == 0) {
                token.check();
            }
        }
    }

    long width() {
        return width;
    }

    /** Next record, or null at the end of the file. */
    RecordView next() throws IOException {
        token.check();
        if (ownRow >= ownCount) {
            return null;
        }
        String[] r = ownStore.get(++ownRow);
        RecordView a = new RecordView();
        a.recordNo = ownRow;
        a.cells = r.length == width ? r : Arrays.copyOf(r, width); // short rows are filled with null (blank)

        if (rowNo >= ownCount) {
            throw new ComparisonException("The " + (isSource ? "Source" : "Target")
                    + " file has more records than when it was first read (it was changed during the comparison).");
        }
        PosList mine = rowEntry[rowNo++];
        PosList other = mine.link;

        int k = mine.own++;
        int total = mine.total;
        if (total > 1) {
            String label = keyMode ? "Unique Key : " + firstCell(r) : "Row";
            a.dup = label + " - occurrence " + (k + 1) + " of " + total
                    + (ignoreDuplicates && k >= 1 ? " (ignored)" : "");
        }
        if (total > 1 && k >= 1) {
            a.repeat = true;
            repeats++;
        }

        if (ignoreDuplicates && k >= 1) {
            a.status = RecordView.IGNORED;
            ignoredCount++;
            return a;
        }

        int oIdx = other != null && k < other.n ? other.get(k) : -1;
        a.matchedRow = oIdx;

        if (oIdx < 0) {
            a.status = RecordView.FAIL;
            a.allFlags = true;
            a.details = (other == null ? (keyMode ? "Key" : "Row") + " not found in "
                    : "Duplicate occurrence not found in ") + oppName;
            if (other == null) {
                ftKey++;
            } else {
                ftDup++;
            }
            fail++;
            return a;
        }

        if (!keyMode) {
            a.status = RecordView.PASS;
            pass++;
            return a;
        }

        // Key Match: compare the columns with the matched record
        String[] o = oppStore.get(oIdx);
        StringBuilder details = null;
        List<String[]> dfList = null;
        int diffs = 0;
        int w = Math.max(r.length, o.length);
        for (int j = 0; j < w; j++) {
            boolean hasA = j < r.length;
            boolean hasB = j < o.length;
            if (hasA && hasB) {
                String x = r[j];
                String y = o[j];
                if (x == y || (x != null && x.equals(y))) {
                    continue;
                }
            }
            boolean differs = hasA != hasB
                    || !Normalizer.normalize(hasA ? r[j] : null, ignoreCase, ignored)
                            .equals(Normalizer.normalize(hasB ? o[j] : null, ignoreCase, ignored));
            if (!differs) {
                continue;
            }
            if (diffs == 0) {
                details = new StringBuilder();
                dfList = new ArrayList<>();
            }
            diffs++;
            String name = Normalizer.columnName(h1, h2, j);
            String ownVal = hasA ? r[j] : null;
            String otherVal = hasB ? o[j] : null;
            String srcVal = isSource ? ownVal : otherVal;
            String tgtVal = isSource ? otherVal : ownVal;
            if (diffs > 1) {
                details.append("; ");
            }
            details.append(name).append(": Source=").append(disp(srcVal)).append(" | Target=").append(disp(tgtVal));
            dfList.add(new String[] { name, nz(srcVal), nz(tgtVal), String.valueOf(j) });
            failedCols.add(name);
        }
        if (diffs == 0) {
            a.status = RecordView.PASS;
            pass++;
        } else {
            a.status = RecordView.FAIL;
            a.details = details.toString();
            a.diffs = dfList;
            ftMis++;
            fail++;
        }
        return a;
    }

    private static String firstCell(String[] r) {
        return r != null && r.length > 0 && r[0] != null ? r[0] : "";
    }

    private static String disp(String v) {
        return v == null || v.trim().isEmpty() ? "(blank)" : v;
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }
}
