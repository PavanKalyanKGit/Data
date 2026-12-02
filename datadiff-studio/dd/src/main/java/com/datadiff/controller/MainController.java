package com.datadiff.controller;

import com.datadiff.engine.CompareOptions;
import com.datadiff.engine.ComparisonCancelledException;
import com.datadiff.model.ComparisonResult;
import com.datadiff.service.CompareService;
import com.datadiff.service.HistoryStore;
import com.datadiff.service.Settings;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Builds the main window (navigation + screens) and coordinates a comparison run with the UI. */
public final class MainController {
    private static final int COMPARE = 0;
    private static final int SUMMARY = 1;
    private static final int S2T = 2;
    private static final int T2S = 3;
    private static final int SETTINGS = 4;
    private static final int HISTORY = 5;

    private final Settings settings = new Settings();
    private final HistoryStore history = new HistoryStore();
    private final CompareService service = new CompareService();
    private final BorderPane root = new BorderPane();
    private final ToggleGroup navGroup = new ToggleGroup();
    private final ToggleButton[] nav = new ToggleButton[6];
    private final Node[] screens = new Node[6];
    private final StackPane stack = new StackPane();

    private final CompareScreen compare;
    private final SummaryScreen summary;
    private final ResultsScreen s2t;
    private final ResultsScreen t2s;
    private final HistoryScreen historyScreen;

    private ComparisonResult result;
    private CompareService.Run run;

    public MainController() {
        compare = new CompareScreen(settings, this::start, this::cancel);
        summary = new SummaryScreen((sourceSide, filter) -> openResults(sourceSide, filter));
        s2t = new ResultsScreen(true, settings, service);
        t2s = new ResultsScreen(false, settings, service);
        historyScreen = new HistoryScreen(history);
        SettingsScreen settingsScreen = new SettingsScreen(settings, compare::applyDefaults);

        screens[COMPARE] = compare;
        screens[SUMMARY] = summary;
        screens[S2T] = s2t;
        screens[T2S] = t2s;
        screens[SETTINGS] = settingsScreen;
        screens[HISTORY] = historyScreen;
        stack.getChildren().addAll(screens);

        String[] names = { "Compare Files", "Comparison Summary", "Source-to-Target", "Target-to-Source", "Settings",
                "Execution History" };
        HBox bar = new HBox();
        bar.getStyleClass().add("nav-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        ImageView logo = new ImageView(new Image(MainController.class.getResourceAsStream("/icons/datadiff-64.png")));
        logo.setFitWidth(22);
        logo.setFitHeight(22);
        javafx.scene.control.Label brand = new javafx.scene.control.Label("DataDiff Studio");
        brand.getStyleClass().add("nav-brand");
        HBox brandBox = new HBox(8, logo, brand);
        brandBox.setAlignment(Pos.CENTER_LEFT);
        javafx.scene.layout.Region sep = new javafx.scene.layout.Region();
        sep.getStyleClass().add("nav-sep");
        bar.getChildren().addAll(brandBox, sep);
        for (int i = 0; i < nav.length; i++) {
            final int idx = i;
            ToggleButton b = new ToggleButton(names[i]);
            b.getStyleClass().add("nav-button");
            b.setToggleGroup(navGroup);
            b.setFocusTraversable(false);
            b.setOnAction(e -> select(idx));
            nav[i] = b;
            bar.getChildren().add(b);
            if (i == 3) {
                javafx.scene.layout.Region gap = new javafx.scene.layout.Region();
                gap.setMinWidth(14);
                bar.getChildren().add(gap);
            }
        }
        root.setTop(bar);
        root.setCenter(stack);
        resetTabs();
        select(COMPARE);
    }

    public BorderPane root() {
        return root;
    }

    private void select(int idx) {
        for (int i = 0; i < screens.length; i++) {
            screens[i].setVisible(i == idx);
            screens[i].setManaged(i == idx);
        }
        nav[idx].setSelected(true);
        if (idx == HISTORY) {
            historyScreen.refresh();
        }
    }

    private void resetTabs() {
        nav[SUMMARY].setDisable(true);
        nav[S2T].setDisable(true);
        nav[T2S].setDisable(true);
    }

    // ------------------------------------------------------------------ run

    private void start(CompareOptions o) {
        if (run != null) {
            return;
        }
        compare.setRunning(true);
        final long t0 = System.nanoTime();
        run = service.start(o);
        compare.bind(run.task);
        run.task.setOnSucceeded(e -> {
            ComparisonResult r = run.task.getValue();
            run = null;
            compare.setRunning(false);
            setResult(r);
            history.add(entry(o, (System.nanoTime() - t0) / 1_000_000L, r.passed() ? "PASS" : "FAIL"));
            select(SUMMARY);
        });
        run.task.setOnFailed(e -> {
            Throwable ex = run.task.getException();
            run = null;
            compare.setRunning(false);
            if (ex instanceof ComparisonCancelledException) {
                compare.showError("The comparison was cancelled. Temporary files were removed.");
            } else {
                String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                if (ex instanceof OutOfMemoryError) {
                    msg = "Out of memory. Close other applications, compare fewer rows, or start DataDiff Studio with a "
                            + "larger heap (see README, 'Memory').";
                }
                compare.showError(msg);
                history.add(entry(o, (System.nanoTime() - t0) / 1_000_000L, "ERROR"));
            }
        });
    }

    private void cancel() {
        if (run != null) {
            run.cancel();
        }
    }

    private HistoryStore.Entry entry(CompareOptions o, long ms, String status) {
        return new HistoryStore.Entry(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
                o.sourcePath, o.targetPath, o.modeLabel(), o.direction.label(), ms, status);
    }

    private void setResult(ComparisonResult r) {
        s2t.clear();
        t2s.clear();
        if (result != null) {
            result.close();
        }
        result = r;
        summary.show(r);
        nav[SUMMARY].setDisable(false);
        nav[S2T].setDisable(r.s2t == null);
        nav[T2S].setDisable(r.t2s == null);
        if (r.s2t != null) {
            s2t.show(r, 0);
        }
        if (r.t2s != null) {
            t2s.show(r, 0);
        }
    }

    private void openResults(boolean sourceSide, int filter) {
        if (result == null) {
            return;
        }
        if (sourceSide) {
            s2t.show(result, filter);
            select(S2T);
        } else {
            t2s.show(result, filter);
            select(T2S);
        }
    }

    /** Called when the window closes: stops a running comparison and removes all temporary files. */
    public void shutdown() {
        if (run != null) {
            run.cancel();
        }
        s2t.clear();
        t2s.clear();
        if (result != null) {
            result.close();
            result = null;
        }
        service.shutdown();
    }
}
