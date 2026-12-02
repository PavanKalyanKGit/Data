package com.datadiff;

import static com.datadiff.TestSupport.all;
import static com.datadiff.TestSupport.csv;
import static com.datadiff.TestSupport.opts;
import static com.datadiff.TestSupport.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.datadiff.engine.CancellationToken;
import com.datadiff.engine.CompareOptions;
import com.datadiff.engine.CompareOptions.Direction;
import com.datadiff.engine.ComparisonCancelledException;
import com.datadiff.engine.ComparisonEngine;
import com.datadiff.engine.ComparisonException;
import com.datadiff.model.ComparisonResult;
import com.datadiff.model.RecordView;
import com.datadiff.storage.ResultStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class EngineTest {

    @Test
    void fullRowIdenticalFilesPass() throws Exception {
        String a = csv("a.csv", "id,name\n1,Ann\n2,Bob\n");
        String b = csv("b.csv", "id,name\n2,Bob\n1,Ann\n");
        try (ComparisonResult r = run(opts(a, b, false, Direction.BOTH))) {
            assertTrue(r.passed());
            assertEquals(2, r.sourceRecords);
            assertEquals(2, r.s2t.pass);
            assertEquals(2, r.t2s.pass);
            assertNull(r.keyColumn);
        }
    }

    @Test
    void fullRowMissingRowsBothDirections() throws Exception {
        String a = csv("a.csv", "id,name\n1,Ann\n2,Bob\n3,Cy\n");
        String b = csv("b.csv", "id,name\n1,Ann\n2,Bob\n4,Di\n");
        try (ComparisonResult r = run(opts(a, b, false, Direction.BOTH))) {
            assertFalse(r.passed());
            assertEquals(1, r.s2t.fail);
            assertEquals(1, r.t2s.fail);
            assertEquals(1, r.s2t.notFoundKey);
            List<RecordView> rows = all(r.s2tStore);
            assertEquals("PASS", rows.get(0).statusText());
            assertEquals("FAIL", rows.get(2).statusText());
            assertEquals("Row not found in Target", rows.get(2).details);
            assertEquals("Row not found in Source", all(r.t2sStore).get(2).details);
        }
    }

    @Test
    void directionSourceToTargetOnlyHasNoTargetSide() throws Exception {
        String a = csv("a.csv", "id\n1\n2\n");
        String b = csv("b.csv", "id\n1\n");
        try (ComparisonResult r = run(opts(a, b, false, Direction.SOURCE_TO_TARGET))) {
            assertEquals(1, r.s2t.fail);
            assertNull(r.t2s);
            assertNull(r.t2sStore);
        }
    }

    @Test
    void keyMatchColumnDifferencesAndNormalization() throws Exception {
        String a = csv("a.csv", "id,name,amt\n1,Ann,1.0\n2,Bob,10\n3,Cy,5\n");
        String b = csv("b.csv", "id,name,amt\n1,ANN,1.00\n2,Bob,10\n3,Cy,9\n4,Di,1\n");
        try (ComparisonResult r = run(opts(a, b, true, Direction.BOTH))) {
            assertEquals("id", r.keyColumn);
            List<RecordView> s = all(r.s2tStore);
            assertEquals("FAIL", s.get(0).statusText());                 // "Ann" vs "ANN" (case-sensitive)
            assertEquals("name: Source=Ann | Target=ANN", s.get(0).details);
            assertEquals("PASS", s.get(1).statusText());
            assertEquals("FAIL", s.get(2).statusText());
            assertEquals("amt: Source=5 | Target=9", s.get(2).details);
            assertEquals("Numeric Value Mismatch \u0394 +4", s.get(2).classification(true));
            assertEquals("Case Mismatch", s.get(0).classification(true));
            assertEquals(2, r.s2t.columnMismatch);
            assertEquals(1, r.t2s.notFoundKey);                           // key 4 is missing in source
            assertEquals("Key not found in Source", all(r.t2sStore).get(3).details);
        }
    }

    @Test
    void ignoreCaseTurnsCaseDifferencesIntoPass() throws Exception {
        String a = csv("a.csv", "id,name\n1,Ann\n");
        String b = csv("b.csv", "id,name\n1,ANN\n");
        CompareOptions o = opts(a, b, true, Direction.SOURCE_TO_TARGET);
        o.ignoreCase = true;
        try (ComparisonResult r = run(o)) {
            assertTrue(r.passed());
        }
    }

    @Test
    void duplicatesCompareVersusIgnore() throws Exception {
        String a = csv("a.csv", "id,v\n1,x\n1,x\n2,y\n");
        String b = csv("b.csv", "id,v\n1,x\n2,y\n");
        try (ComparisonResult r = run(opts(a, b, false, Direction.SOURCE_TO_TARGET))) {
            assertEquals(1, r.s2t.fail);
            assertEquals(1, r.s2t.notFoundDup);
            assertEquals(1, r.sourceDuplicates);
            List<RecordView> rows = all(r.s2tStore);
            assertEquals("Duplicate occurrence not found in Target", rows.get(1).details);
            assertEquals("Row - occurrence 2 of 2", rows.get(1).dup);
            assertTrue(rows.get(1).repeat);
            assertEquals(1, r.s2tStore.list(ResultStore.DUPLICATES).size());
        }
        CompareOptions o = opts(a, b, false, Direction.SOURCE_TO_TARGET);
        o.ignoreDuplicates = true;
        try (ComparisonResult r = run(o)) {
            assertTrue(r.passed());
            assertEquals(1, r.s2t.ignored);
            assertEquals("IGNORED", all(r.s2tStore).get(1).statusText());
            assertEquals("Row - occurrence 2 of 2 (ignored)", all(r.s2tStore).get(1).dup);
        }
    }

    @Test
    void ignoredValuesAreTreatedAsBlank() throws Exception {
        String a = csv("a.csv", "id,v\n1,NULL\n");
        String b = csv("b.csv", "id,v\n1,\n");
        try (ComparisonResult r = run(opts(a, b, true, Direction.SOURCE_TO_TARGET))) {
            assertFalse(r.passed());
        }
        CompareOptions o = opts(a, b, true, Direction.SOURCE_TO_TARGET);
        o.ignoredValues = CompareOptions.parseIgnored("Null, Blank");
        try (ComparisonResult r = run(o)) {
            assertTrue(r.passed());
        }
    }

    @Test
    void quotedFieldsUnicodeAndBom() throws Exception {
        String content = "\uFEFFid,text\n1,\"a,b\"\n2,\"he said \"\"hi\"\"\"\n3,\u00e9\u4e2d\u6587\n4,\"multi\nline\"\n";
        String a = csv("a.csv", content);
        String b = csv("b.csv", content);
        try (ComparisonResult r = run(opts(a, b, false, Direction.BOTH))) {
            assertTrue(r.passed());
            assertEquals(4, r.sourceRecords);
            assertEquals("id", r.s2t.header[0]);            // BOM must not leak into the first header
            assertEquals("he said \"hi\"", all(r.s2tStore).get(1).cells[1]);
            assertEquals("multi\nline", all(r.s2tStore).get(3).cells[1]);
        }
    }

    @Test
    void shortRowsArePaddedAndDifferentColumnCountsAreCompared() throws Exception {
        String a = csv("a.csv", "id,a,b\n1,x\n2,y,z\n");
        String b = csv("b.csv", "id,a,b\n1,x,\n2,y,z\n");
        try (ComparisonResult r = run(opts(a, b, true, Direction.SOURCE_TO_TARGET))) {
            // a short row has no value for column b; the target has a blank there: key match reports it as a
            // column difference only when the value differs after normalization (hasA != hasB counts as a difference)
            assertEquals(3, all(r.s2tStore).get(0).cells.length);
            assertEquals(1, r.s2t.fail);
        }
    }

    @Test
    void emptyAndHeaderOnlyFilesAreRejected() throws Exception {
        String empty = csv("e.csv", "");
        String header = csv("h.csv", "id,name\n");
        String ok = csv("o.csv", "id,name\n1,a\n");
        ComparisonException e1 = assertThrows(ComparisonException.class,
                () -> run(opts(empty, ok, false, Direction.BOTH)));
        assertTrue(e1.getMessage().contains("completely empty"));
        ComparisonException e2 = assertThrows(ComparisonException.class,
                () -> run(opts(header, ok, false, Direction.BOTH)));
        assertTrue(e2.getMessage().contains("excluding the header"));
        CompareOptions inc = opts(header, ok, false, Direction.BOTH);
        inc.validateHeader = true;
        ComparisonException e3 = assertThrows(ComparisonException.class, () -> run(inc));
        assertTrue(e3.getMessage().contains("header row"));
    }

    @Test
    void headerValidation() throws Exception {
        String a = csv("a.csv", "id,name\n1,a\n");
        String b = csv("b.csv", "ID, Name \n1,a\n");
        String c = csv("c.csv", "id,title\n1,a\n");
        CompareOptions ok = opts(a, b, false, Direction.BOTH);
        ok.validateHeader = true;
        try (ComparisonResult r = run(ok)) {
            assertTrue(r.passed());
        }
        CompareOptions bad = opts(a, c, false, Direction.BOTH);
        bad.validateHeader = true;
        assertTrue(assertThrows(ComparisonException.class, () -> run(bad)).getMessage()
                .startsWith("Header validation failed"));
        bad.validateHeader = false;
        try (ComparisonResult r = run(bad)) {
            assertTrue(r.passed());
        }
    }

    @Test
    void missingFileIsReported() {
        assertTrue(assertThrows(ComparisonException.class,
                () -> run(opts("/no/such/file.csv", "/no/such/other.csv", false, Direction.BOTH))).getMessage()
                .startsWith("File not found"));
    }

    @Test
    void cancellationLeavesNoTempFiles() throws Exception {
        StringBuilder sb = new StringBuilder("id,v\n");
        for (int i = 0; i < 50000; i++) {
            sb.append(i).append(",v").append(i).append('\n');
        }
        String a = csv("a.csv", sb.toString());
        String b = csv("b.csv", sb.toString());
        CancellationToken t = new CancellationToken();
        t.cancel();
        assertThrows(ComparisonCancelledException.class,
                () -> new ComparisonEngine().run(opts(a, b, true, Direction.BOTH), t, null));
        assertEquals(0, TestSupport.leftoverRunDirs(), "temp folders left after cancel");
    }

    @Test
    void failedRunLeavesNoTempFiles() throws Exception {
        String ok = csv("o.csv", "id,name\n1,a\n");
        String empty = csv("e.csv", "");
        assertThrows(ComparisonException.class, () -> run(opts(empty, ok, true, Direction.BOTH)));
        assertEquals(0, TestSupport.leftoverRunDirs());
    }

    @Test
    void resultStoreCloseRemovesFiles() throws Exception {
        String a = csv("a.csv", "id\n1\n2\n");
        ComparisonResult r = run(opts(a, a, false, Direction.BOTH));
        assertTrue(TestSupport.leftoverRunDirs() > 0);
        r.close();
        assertEquals(0, TestSupport.leftoverRunDirs());
    }

    @Test
    void concurrentIndependentRuns() throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(6);
        List<Future<long[]>> fs = new ArrayList<>();
        for (int t = 0; t < 6; t++) {
            final int n = 2000 + t * 500;
            fs.add(ex.submit((Callable<long[]>) () -> {
                StringBuilder s = new StringBuilder("id,v\n");
                StringBuilder g = new StringBuilder("id,v\n");
                for (int i = 0; i < n; i++) {
                    s.append(i).append(",v").append(i).append('\n');
                    if (i % 10 != 0) {
                        g.append(i).append(",v").append(i).append('\n');
                    }
                }
                try (ComparisonResult r = run(opts(csv("s.csv", s.toString()), csv("t.csv", g.toString()),
                        n % 2 == 0, Direction.BOTH))) {
                    return new long[] { n, r.sourceRecords, r.s2t.fail, r.t2s.fail };
                }
            }));
        }
        for (Future<long[]> f : fs) {
            long[] v = f.get();
            assertEquals(v[0], v[1]);
            assertEquals((v[0] + 9) / 10, v[2]);   // every 10th row is missing from the target
            assertEquals(0, v[3]);
        }
        ex.shutdown();
        assertEquals(0, TestSupport.leftoverRunDirs());
    }

    @Test
    void resultStorePagingFiltersAndSearch() throws Exception {
        StringBuilder s = new StringBuilder("id,v\n");
        StringBuilder g = new StringBuilder("id,v\n");
        for (int i = 1; i <= 1000; i++) {
            s.append(i).append(",value").append(i).append('\n');
            g.append(i).append(',').append(i % 100 == 0 ? "other" + i : "value" + i).append('\n');
        }
        try (ComparisonResult r = run(opts(csv("s.csv", s.toString()), csv("t.csv", g.toString()), true,
                Direction.SOURCE_TO_TARGET))) {
            ResultStore st = r.s2tStore;
            assertEquals(1000, st.count());
            assertEquals(10, r.s2t.fail);
            assertEquals(10, st.list(ResultStore.FAILED).size());
            assertEquals(990, st.list(ResultStore.PASSED).size());
            List<RecordView> page = st.page(st.list(ResultStore.ALL), 250, 100);
            assertEquals(100, page.size());
            assertEquals(251, page.get(0).recordNo);
            assertEquals(100, st.page(st.list(ResultStore.FAILED), 0, 50).get(0).recordNo);
            var hits = st.search(st.list(ResultStore.ALL), "other300", new CancellationToken(), null);
            assertEquals(1, hits.size());
            assertEquals(300, hits.get(0));
            var inFailed = st.search(st.list(ResultStore.FAILED), "other", new CancellationToken(), null);
            assertEquals(10, inFailed.size());
        }
    }

    @Test
    void mediumFileCountsAreExact() throws Exception {
        int n = 200_000;
        StringBuilder s = new StringBuilder("id,a,b,c\n");
        StringBuilder g = new StringBuilder("id,a,b,c\n");
        for (int i = 0; i < n; i++) {
            s.append(i).append(",a").append(i).append(",").append(i * 3).append(",x\n");
            g.append(i).append(",a").append(i).append(",").append(i % 1000 == 0 ? i * 3 + 1 : i * 3).append(",x\n");
        }
        for (boolean key : new boolean[] { false, true }) {
            try (ComparisonResult r = run(opts(csv("s.csv", s.toString()), csv("t.csv", g.toString()), key,
                    Direction.BOTH))) {
                assertEquals(n, r.sourceRecords);
                assertEquals(n, r.targetRecords);
                assertEquals(200, r.s2t.fail);
                assertEquals(200, r.t2s.fail);
                assertTrue(r.timings.asMap().containsKey("parse-source"));
                assertTrue(r.timings.asMap().containsKey("match"));
                if (key) {
                    assertEquals(200, r.s2t.columnMismatch);
                } else {
                    assertEquals(200, r.s2t.notFoundKey);
                }
            }
        }
    }
}
