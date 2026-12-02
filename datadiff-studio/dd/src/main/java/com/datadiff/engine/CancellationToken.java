package com.datadiff.engine;

/** Cooperative cancellation. check() is cheap enough to call for every row. */
public final class CancellationToken {
    private volatile boolean cancelled;
    private int ticks; // not volatile on purpose: it only spaces out the checks

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled || Thread.currentThread().isInterrupted();
    }

    /** Throws when cancelled. The volatile flag is read once in 64 calls (always when already cancelled). */
    public void check() {
        if ((++ticks & 63) != 0 && !cancelled) {
            return;
        }
        if (isCancelled()) {
            cancelled = true;
            throw new ComparisonCancelledException();
        }
    }
}
