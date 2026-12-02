package com.datadiff.controller;

import com.datadiff.model.ComparisonResult;
import com.datadiff.model.DirectionSummary;
import com.datadiff.storage.ResultStore;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.Map;
import java.util.function.BiConsumer;

/** Compact comparison summary (no KPI cards, no charts). */
final class SummaryScreen extends ScrollPane {
    private final VBox page = new VBox(16);
    private final BiConsumer<Boolean, Integer> navigate; // (sourceSide, filter)

    SummaryScreen(BiConsumer<Boolean, Integer> navigate) {
        this.navigate = navigate;
        setFitToWidth(true);
        page.getStyleClass().add("page");
        page.setMaxWidth(980);
        setContent(page);
        showEmpty();
    }

    void showEmpty() {
        page.getChildren().setAll(Ui.label("Comparison Summary", "page-title"),
                Ui.label("Run a comparison to see its summary here.", "muted"));
    }

    void show(ComparisonResult r) {
        page.getChildren().clear();
        Label title = Ui.label("Comparison Summary", "page-title");
        HBox head = new HBox(10, title, Ui.pill(r.passed() ? "PASS" : "FAIL"));
        head.setAlignment(Pos.CENTER_LEFT);

        FlowPane meta = new FlowPane(22, 6);
        meta.getStyleClass().add("strip");
        meta.getChildren().addAll(
                kv("Source", r.sourceName), kv("Target", r.targetName),
                kv("Comparison mode", r.options.modeLabel()),
                kv("Direction", r.options.direction.label()),
                kv("Header", r.options.validateHeader ? "Including" : "Excluding"),
                kv("Content match", r.options.ignoreCase ? "Equal Ignore Case" : "Equal"),
                kv("Duplicates", r.options.ignoreDuplicates ? "Ignore" : "Compare"),
                kv("Execution time", Ui.duration(r.elapsedNanos)));
        if (r.keyColumn != null) {
            meta.getChildren().add(kv("Key column", r.keyColumn));
        }
        if (!"None".equals(r.options.ignoredDescription())) {
            meta.getChildren().add(kv("Ignored values", r.options.ignoredDescription()));
        }

        GridPane t = new GridPane();
        t.getStyleClass().add("stat-table");
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setPercentWidth(40);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setPercentWidth(30);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setPercentWidth(30);
        t.getColumnConstraints().addAll(c0, c1, c2);
        int row = 0;
        t.add(head("Metric"), 0, row);
        t.add(head("Source to Target"), 1, row);
        t.add(head("Target to Source"), 2, row++);
        DirectionSummary a = r.s2t;
        DirectionSummary b = r.t2s;
        row = stat(t, row, "Source record count", Ui.num(r.sourceRecords), Ui.num(r.sourceRecords), null);
        row = stat(t, row, "Target record count", Ui.num(r.targetRecords), Ui.num(r.targetRecords), null);
        row = stat(t, row, "Matched records", val(a, a == null ? 0 : a.matched()), val(b, b == null ? 0 : b.matched()), null);
        row = stat(t, row, "Missing records (not found)", val(a, a == null ? 0 : a.missing()), val(b, b == null ? 0 : b.missing()), null);
        row = stat(t, row, "Passed records", val(a, a == null ? 0 : a.pass), val(b, b == null ? 0 : b.pass), "pass");
        row = stat(t, row, "Failed records", val(a, a == null ? 0 : a.fail), val(b, b == null ? 0 : b.fail), "fail");
        row = stat(t, row, "Duplicate records", Ui.num(r.sourceDuplicates), Ui.num(r.targetDuplicates), null);
        if (r.options.ignoreDuplicates) {
            row = stat(t, row, "Ignored duplicates", val(a, a == null ? 0 : a.ignored), val(b, b == null ? 0 : b.ignored), null);
        }
        if (r.options.keyMode) {
            row = stat(t, row, "Matched keys with column differences", val(a, a == null ? 0 : a.columnMismatch),
                    val(b, b == null ? 0 : b.columnMismatch), null);
        }

        HBox links = new HBox(16);
        links.setAlignment(Pos.CENTER_LEFT);
        if (a != null && a.fail > 0) {
            javafx.scene.control.Button l = Ui.button("View failed records: Source to Target", "link");
            l.setOnAction(e -> navigate.accept(true, ResultStore.FAILED));
            links.getChildren().add(l);
        }
        if (b != null && b.fail > 0) {
            javafx.scene.control.Button l = Ui.button("View failed records: Target to Source", "link");
            l.setOnAction(e -> navigate.accept(false, ResultStore.FAILED));
            links.getChildren().add(l);
        }

        VBox timings = new VBox(4, Ui.label("TIMINGS", "section-title"), timingsLabel(r));
        page.getChildren().addAll(head, meta, t, links, timings);
    }

    private static Label timingsLabel(ComparisonResult r) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Long> e : r.timings.asMap().entrySet()) {
            if (sb.length() > 0) {
                sb.append("   \u00B7   ");
            }
            sb.append(e.getKey()).append(' ').append(Ui.duration(e.getValue()));
        }
        Label l = Ui.label(sb.toString(), "muted", "small");
        l.setWrapText(true);
        return l;
    }

    private static String val(DirectionSummary d, long v) {
        return d == null ? "\u2014" : Ui.num(v);
    }

    private static Node kv(String k, String v) {
        HBox h = new HBox(5, Ui.label(k, "meta-key"), Ui.label(v, "meta-val"));
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    private static Node head(String s) {
        StackPane p = new StackPane(Ui.label(s));
        p.setAlignment(Pos.CENTER_LEFT);
        p.getStyleClass().add("stat-head");
        return p;
    }

    private static int stat(GridPane t, int row, String name, String a, String b, String style) {
        t.add(cell(name, null), 0, row);
        t.add(cell(a, style), 1, row);
        t.add(cell(b, style), 2, row);
        return row + 1;
    }

    private static Node cell(String s, String style) {
        StackPane p = new StackPane(Ui.label(s));
        p.setAlignment(Pos.CENTER_LEFT);
        p.getStyleClass().add("stat-cell");
        if (style != null) {
            p.getStyleClass().add(style);
        }
        return p;
    }
}
