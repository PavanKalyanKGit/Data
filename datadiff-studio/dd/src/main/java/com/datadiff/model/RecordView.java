package com.datadiff.model;

import java.util.Collections;
import java.util.List;

/** One compared record of one direction (the equivalent of the original "Annotated"). */
public final class RecordView {
    public static final byte PASS = 0;
    public static final byte FAIL = 1;
    public static final byte IGNORED = 2;

    public long recordNo;            // 1-based data row number in its own file
    public byte status;
    public String dup = "N/A";
    public boolean allFlags;         // no matching record found: every column is highlighted
    public boolean repeat;           // second or later occurrence of a repeated key / row
    public int matchedRow = -1;      // data row number on the other side, -1 when none
    public String details = "";      // "Column: Source=x | Target=y" or "Key not found in Target"
    public String[] cells = new String[0];
    /** {column name, source value, target value, column index} for every failed column (Key Match). */
    public List<String[]> diffs = Collections.emptyList();

    private String classification;   // lazily computed, display only

    public String statusText() {
        return status == PASS ? "PASS" : status == FAIL ? "FAIL" : "IGNORED";
    }

    public boolean isFailedColumn(int j) {
        for (String[] d : diffs) {
            if (Integer.parseInt(d[3]) == j) {
                return true;
            }
        }
        return false;
    }

    public String[] diffAt(int j) {
        for (String[] d : diffs) {
            if (Integer.parseInt(d[3]) == j) {
                return d;
            }
        }
        return null;
    }

    public String classification(boolean isSource) {
        if (classification == null) {
            classification = com.datadiff.engine.MismatchClassifier.summarize(this, isSource);
        }
        return classification;
    }
}
