package com.datadiff.model;

import java.util.List;

/** Counts and headers of one comparison direction. */
public final class DirectionSummary {
    public final boolean sourceSide;      // true = Source to Target
    public final String name;             // "Source to Target" / "Target to Source"
    public final String[] header;         // headers of the rows listed in this direction
    public final int width;               // number of data columns
    public long records;
    public long duplicates;               // repeated occurrences of an already seen key / row
    public long pass;
    public long fail;
    public long ignored;
    public long notFoundKey;              // key / row not found on the other side
    public long notFoundDup;              // duplicate occurrence not found on the other side
    public long columnMismatch;           // key found, column values differ (Key Match)
    public List<String> failedColumns = new java.util.ArrayList<>();

    public DirectionSummary(boolean sourceSide, String[] header, int width) {
        this.sourceSide = sourceSide;
        this.name = sourceSide ? "Source to Target" : "Target to Source";
        this.header = header;
        this.width = width;
    }

    /** Records that have a counterpart on the other side. */
    public long matched() {
        return pass + columnMismatch;
    }

    /** Records with no counterpart (key / row or duplicate occurrence). */
    public long missing() {
        return notFoundKey + notFoundDup;
    }
}
