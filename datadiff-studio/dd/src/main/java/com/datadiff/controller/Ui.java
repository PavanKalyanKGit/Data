package com.datadiff.controller;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.text.NumberFormat;
import java.util.Locale;

/** Small helpers shared by the screens. */
final class Ui {
    private static final NumberFormat INT = NumberFormat.getIntegerInstance(Locale.getDefault());

    private Ui() {
    }

    static String num(long n) {
        return INT.format(n);
    }

    static String bytes(long b) {
        if (b < 1024) {
            return b + " B";
        }
        double v = b;
        String[] u = { "KB", "MB", "GB", "TB" };
        int i = -1;
        while (v >= 1024 && i < u.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(Locale.ROOT, v >= 100 ? "%.0f %s" : "%.1f %s", v, u[i]);
    }

    static String duration(long nanos) {
        long ms = nanos / 1_000_000L;
        if (ms < 1000) {
            return ms + " ms";
        }
        double s = ms / 1000.0;
        if (s < 60) {
            return String.format(Locale.ROOT, "%.2f s", s);
        }
        long m = (long) (s / 60);
        return m + " min " + String.format(Locale.ROOT, "%.0f s", s - m * 60);
    }

    static Label label(String text, String... styles) {
        Label l = new Label(text);
        l.getStyleClass().addAll(styles);
        return l;
    }

    static Button button(String text, String... styles) {
        Button b = new Button(text);
        b.getStyleClass().addAll(styles);
        return b;
    }

    static Label pill(String status) {
        Label l = new Label(status);
        l.getStyleClass().addAll("pill", "PASS".equals(status) ? "pill-pass"
                : "FAIL".equals(status) ? "pill-fail" : "ERROR".equals(status) ? "pill-error" : "pill-ignored");
        return l;
    }

    static Region grow() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    static Region divider() {
        Region r = new Region();
        r.getStyleClass().add("divider");
        r.setMaxWidth(Double.MAX_VALUE);
        return r;
    }

    static HBox row(double spacing, Node... nodes) {
        HBox h = new HBox(spacing, nodes);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    static VBox column(double spacing, Node... nodes) {
        return new VBox(spacing, nodes);
    }

    static Insets pad(double top, double right, double bottom, double left) {
        return new Insets(top, right, bottom, left);
    }

    static void tip(Node n, String text) {
        Tooltip.install(n, new Tooltip(text));
    }
}
