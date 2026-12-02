package com.datadiff.controller;

import com.datadiff.engine.MismatchClassifier;
import com.datadiff.engine.MismatchClassifier.Note;
import com.datadiff.engine.Normalizer;
import com.datadiff.model.DirectionSummary;
import com.datadiff.model.RecordView;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Right-side "Record Details" panel: field summary and Source / Target values column by column. */
final class RecordPanel extends VBox {
    private final Button prev = Ui.button("\u2039 Previous", "pager-button");
    private final Button next = Ui.button("Next \u203A", "pager-button");
    private final Label counter = Ui.label("", "muted", "small");
    private final VBox fields = new VBox();
    private final VBox rows = new VBox();
    private final CheckBox changedOnly = new CheckBox("Changed columns only");
    private final ScrollPane scroll = new ScrollPane();

    private RecordView current;
    private DirectionSummary dir;
    private boolean keyMode;
    private boolean sourceSide;
    private String keyColumn;
    private long index;
    private long total;

    RecordPanel(IntConsumer onStep, Runnable onClose) {
        getStyleClass().add("record-panel");
        Label title = Ui.label("Record Details", "panel-title");
        Button copy = Ui.button("Copy", "icon");
        Ui.tip(copy, "Copy record with column names");
        copy.setOnAction(e -> copyRecord());
        Button close = Ui.button("\u2715", "icon");
        Ui.tip(close, "Close (Esc)");
        close.setOnAction(e -> onClose.run());
        HBox head = new HBox(6, title, Ui.grow(), copy, close);
        head.getStyleClass().add("panel-head");

        prev.setOnAction(e -> onStep.accept(-1));
        next.setOnAction(e -> onStep.accept(1));
        HBox nav = new HBox(8, prev, counter, Ui.grow(), next);
        nav.getStyleClass().add("panel-nav");

        fields.getStyleClass().add("panel-fields");
        changedOnly.setPadding(new Insets(6, 16, 0, 16));
        changedOnly.setOnAction(e -> rebuildRows());
        Label section = Ui.label("SOURCE AND TARGET", "panel-section");
        VBox content = new VBox(fields, section, changedOnly, rows);
        scroll.setContent(content);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().addAll(head, nav, scroll);
        setFocusTraversable(true);
    }

    void show(RecordView r, DirectionSummary d, boolean key, boolean srcSide, String keyCol, long idx, long tot) {
        this.current = r;
        this.dir = d;
        this.keyMode = key;
        this.sourceSide = srcSide;
        this.keyColumn = keyCol;
        this.index = idx;
        this.total = tot;
        prev.setDisable(idx <= 0);
        next.setDisable(idx >= tot - 1);
        counter.setText(Ui.num(idx + 1) + " of " + Ui.num(tot));
        buildFields();
        rebuildRows();
        scroll.setVvalue(0);
    }

    private void buildFields() {
        fields.getChildren().clear();
        RecordView a = current;
        if (keyMode) {
            fields.getChildren().add(field("Key \u00B7 " + keyColumn, a.cells.length > 0 ? a.cells[0] : ""));
        }
        VBox result = new VBox(3, Ui.label("Result", "panel-field-label"), Ui.pill(a.statusText()));
        fields.getChildren().add(result);
        if (keyMode) {
            List<String> names = new ArrayList<>();
            for (String[] d : a.diffs) {
                names.add(d[0]);
            }
            fields.getChildren().add(field("Failed columns", names.isEmpty() ? "\u2014" : String.join(", ", names)));
        }
        fields.getChildren().add(field("Duplicate", "N/A".equals(a.dup) ? "\u2014" : a.dup));
        if (a.matchedRow > 0) {
            fields.getChildren().add(field("Matched row", "Row " + Ui.num(a.matchedRow) + " in "
                    + (sourceSide ? "Target" : "Source")));
        }
        String issue;
        if (a.status == RecordView.FAIL) {
            issue = a.diffs.isEmpty() ? a.details : "Column Data Mismatch";
        } else if (a.status == RecordView.IGNORED) {
            issue = "Repeated record ignored (Ignore Duplicates).";
        } else {
            issue = "\u2014";
        }
        fields.getChildren().add(field("Issue", issue));
    }

    private static Node field(String label, String value) {
        Label v = Ui.label(value == null ? "" : value, "panel-field-value");
        v.setWrapText(true);
        return new VBox(3, Ui.label(label, "panel-field-label"), v);
    }

    private void rebuildRows() {
        rows.getChildren().clear();
        if (current == null || dir == null) {
            return;
        }
        RecordView a = current;
        boolean notFound = a.allFlags && a.status == RecordView.FAIL;
        int w = Math.max(dir.width, a.cells.length);
        for (int i = 0; i < w; i++) {
            String[] x = a.diffAt(i);
            if (changedOnly.isSelected() && x == null && !(notFound)) {
                continue;
            }
            String own = i < a.cells.length ? a.cells[i] : null;
            String oth = notFound ? null : (x != null ? (sourceSide ? x[2] : x[1]) : own);
            String srcV = sourceSide ? own : oth;
            String tgtV = sourceSide ? oth : own;
            rows.getChildren().add(buildRow(Normalizer.headerName(dir.header, i), srcV, tgtV, x != null));
        }
    }

    private Node buildRow(String name, String srcV, String tgtV, boolean changed) {
        Label nameLabel = Ui.label(name, "panel-col-name");
        nameLabel.setWrapText(true);
        HBox top = new HBox(6, nameLabel);
        top.setAlignment(Pos.CENTER_LEFT);
        if (changed) {
            Note n = MismatchClassifier.classify(srcV, tgtV);
            if (n != null) {
                Label tag = Ui.label(n.label, "tag");
                Ui.tip(tag, n.label + "\n" + n.tip);
                top.getChildren().add(tag);
            }
        }
        GridPane g = new GridPane();
        g.setHgap(14);
        g.setVgap(2);
        g.add(Ui.label("Source", "panel-col-cap"), 0, 0);
        g.add(Ui.label("Target", "panel-col-cap"), 1, 0);
        g.add(valueNode(srcV, changed), 0, 1);
        g.add(valueNode(tgtV, changed), 1, 1);
        javafx.scene.layout.ColumnConstraints c = new javafx.scene.layout.ColumnConstraints();
        c.setPercentWidth(50);
        g.getColumnConstraints().addAll(c, c);
        VBox row = new VBox(4, top, g);
        row.getStyleClass().add("panel-row");
        if (changed) {
            row.getStyleClass().add("changed");
        }
        return row;
    }

    private static Node valueNode(String v, boolean changed) {
        if (v == null) {
            return Ui.label("\u2014", "panel-value", "muted");
        }
        if (changed) {
            TextFlow flow = marked(v);
            flow.getStyleClass().add("value-box-changed");
            flow.setMaxWidth(190);
            return flow;
        }
        Label l = Ui.label(v.trim().isEmpty() ? "(blank)" : v, "panel-value");
        l.setWrapText(true);
        l.setMaxWidth(190);
        return l;
    }

    /** Changed cells only: spaces, tabs and line breaks are drawn as small marks, as in the original report. */
    static TextFlow marked(String v) {
        TextFlow flow = new TextFlow();
        if (v.isEmpty()) {
            Text t = new Text("(blank)");
            t.getStyleClass().add("muted");
            flow.getChildren().add(t);
            return flow;
        }
        int a = 0;
        int b = v.length();
        while (a < b && v.charAt(a) == ' ') {
            a++;
        }
        while (b > a && v.charAt(b - 1) == ' ') {
            b--;
        }
        addMark(flow, repeat('\u00B7', a));
        StringBuilder plain = new StringBuilder();
        int i = a;
        while (i < b) {
            char c = v.charAt(i);
            if (c == ' ' && i + 1 < b && v.charAt(i + 1) == ' ') {
                int j = i;
                while (j < b && v.charAt(j) == ' ') {
                    j++;
                }
                flush(flow, plain);
                addMark(flow, repeat('\u00B7', j - i));
                i = j;
            } else if (c == '\t') {
                flush(flow, plain);
                addMark(flow, "\u2192");
                i++;
            } else if (c == '\r' || c == '\n') {
                flush(flow, plain);
                addMark(flow, "\u21B5");
                i += (c == '\r' && i + 1 < b && v.charAt(i + 1) == '\n') ? 2 : 1;
            } else if (c == '\u00A0') {
                flush(flow, plain);
                addMark(flow, "nbsp");
                i++;
            } else {
                plain.append(c);
                i++;
            }
        }
        flush(flow, plain);
        addMark(flow, repeat('\u00B7', v.length() - b));
        return flow;
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private static void flush(TextFlow f, StringBuilder sb) {
        if (sb.length() > 0) {
            Text t = new Text(sb.toString());
            t.getStyleClass().add("panel-value-changed");
            f.getChildren().add(t);
            sb.setLength(0);
        }
    }

    private static void addMark(TextFlow f, String s) {
        if (!s.isEmpty()) {
            Text t = new Text(s);
            t.getStyleClass().add("ws");
            f.getChildren().add(t);
        }
    }

    private void copyRecord() {
        if (current == null || dir == null) {
            return;
        }
        StringBuilder names = new StringBuilder();
        StringBuilder vals = new StringBuilder();
        for (int i = 0; i < current.cells.length; i++) {
            if (i > 0) {
                names.append('\t');
                vals.append('\t');
            }
            names.append(tsv(Normalizer.headerName(dir.header, i)));
            vals.append(tsv(current.cells[i]));
        }
        ClipboardContent cc = new ClipboardContent();
        cc.putString(names + "\n" + vals);
        Clipboard.getSystemClipboard().setContent(cc);
    }

    private static String tsv(String v) {
        v = v == null ? "" : v;
        return v.indexOf('\t') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0 || v.indexOf('"') >= 0
                ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }
}
