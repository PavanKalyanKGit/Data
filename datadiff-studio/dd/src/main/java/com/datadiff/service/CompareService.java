package com.datadiff.service;

import com.datadiff.engine.CancellationToken;
import com.datadiff.engine.CompareOptions;
import com.datadiff.engine.ComparisonEngine;
import com.datadiff.model.ComparisonResult;
import javafx.concurrent.Task;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Runs comparisons on background threads (many independent runs are possible; each has its own temp folders). */
public final class CompareService {
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "datadiff-compare");
        t.setDaemon(true);
        return t;
    });

    /** A running comparison. cancel() is cooperative: the engine stops at the next row and removes its temp files. */
    public static final class Run {
        public final Task<ComparisonResult> task;
        private final CancellationToken token;

        Run(Task<ComparisonResult> task, CancellationToken token) {
            this.task = task;
            this.token = token;
        }

        public void cancel() {
            token.cancel();
        }
    }

    public Run start(CompareOptions options) {
        final CancellationToken token = new CancellationToken();
        Task<ComparisonResult> task = new Task<ComparisonResult>() {
            @Override
            protected ComparisonResult call() throws Exception {
                return new ComparisonEngine().run(options, token, (fraction, message) -> {
                    updateProgress(fraction, 1.0);
                    updateMessage(message);
                });
            }
        };
        pool.execute(task);
        return new Run(task, token);
    }

    public void shutdown() {
        pool.shutdownNow();
    }

    /** Runs any short background job (page loads, searches). */
    public void submit(Runnable r) {
        pool.execute(r);
    }
}
