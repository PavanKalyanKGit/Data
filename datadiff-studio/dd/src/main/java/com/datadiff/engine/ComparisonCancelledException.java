package com.datadiff.engine;

public class ComparisonCancelledException extends ComparisonException {
    private static final long serialVersionUID = 1L;

    public ComparisonCancelledException() {
        super("Comparison was cancelled.");
    }
}
