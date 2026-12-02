package com.datadiff;

import com.datadiff.engine.CancellationToken;
import com.datadiff.engine.CompareOptions;
import com.datadiff.engine.ComparisonEngine;
import com.datadiff.model.ComparisonResult;

import java.io.BufferedWriter;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Manual benchmark, not run by the build.  Usage (after mvn test-compile):
 *   java -Xmx4g -cp "target/classes:target/test-classes:&lt;deps&gt;" com.datadiff.Benchmark 5000000 12
 * Generates two CSV files of N rows x C columns (about 1 % of the target rows differ) and prints the step timings of
 * Full Row Match and Key Match separately.
 */
public final class Benchmark {
    public static void main(String[] args) throws Exception {
        long rows = args.length > 0 ? Long.parseLong(args[0]) : 1_000_000L;
        int cols = args.length > 1 ? Integer.parseInt(args[1]) : 8;
        File dir = Files.createTempDirectory("datadiff-bench-").toFile();
        File s = new File(dir, "source.csv");
        File t = new File(dir, "target.csv");
        gen(s, rows, cols, false);
        gen(t, rows, cols, true);
        System.out.printf("Generated %,d rows x %d columns (%,d MB per file)%n", rows, cols, s.length() >> 20);
        for (boolean key : new boolean[] { false, true }) {
            CompareOptions o = new CompareOptions();
            o.sourcePath = s.getPath();
            o.targetPath = t.getPath();
            o.keyMode = key;
            o.direction = CompareOptions.Direction.BOTH;
            long t0 = System.nanoTime();
            try (ComparisonResult r = new ComparisonEngine().run(o, new CancellationToken(), null)) {
                System.out.printf("%s: %,d ms total, failed S->T %,d, T->S %,d%n  %s%n  heap used after run: %,d MB%n",
                        o.modeLabel(), (System.nanoTime() - t0) / 1_000_000, r.s2t.fail, r.t2s.fail, r.timings.text(),
                        (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20);
            }
        }
        s.delete();
        t.delete();
        dir.delete();
    }

    private static void gen(File f, long rows, int cols, boolean mutate) throws Exception {
        try (BufferedWriter w = Files.newBufferedWriter(f.toPath(), StandardCharsets.UTF_8)) {
            w.write("id");
            for (int c = 1; c < cols; c++) {
                w.write(",col" + c);
            }
            w.write('\n');
            StringBuilder sb = new StringBuilder();
            for (long i = 0; i < rows; i++) {
                sb.setLength(0);
                sb.append(i);
                for (int c = 1; c < cols; c++) {
                    sb.append(",value_").append(c).append('_').append(i % 9973);
                }
                if (mutate && i % 100 == 7) {
                    sb.append("_x");
                }
                sb.append('\n');
                w.write(sb.toString());
            }
        }
    }
}
