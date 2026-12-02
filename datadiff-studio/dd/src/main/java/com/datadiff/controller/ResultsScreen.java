package com.datadiff.controller;

import com.datadiff.engine.CancellationToken;
import com.datadiff.engine.ComparisonCancelledException;
import com.datadiff.engine.Normalizer;
import com.datadiff.model.ComparisonResult;
import com.datadiff.model.DirectionSummary;
import com.datadiff.model.RecordView;
import com.datadiff.service.CompareService;
import com.datadiff.service.Settings;
import com.datadiff.storage.RecordList;
import com.datadiff.storage.ResultStore;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Results of one direction: a TableView that only ever holds ONE page of records (loaded on a background thread from
 * the disk-backed store), a pager, status filter, text search and the right-hand record details panel.
 */
final class ResultsScreen extends BorderPane {
    private static final String[] FILTERS = { "All records", "Failed", "Passed", "Ignored duplicates", "Duplicates" };

    private final boolean sourceSide;
    private final Settings settings;
    private final CompareService service;

    private final TableView<RecordView> table = new TableView<>();
    private final ComboBox<String> filterBox = new ComboBox<>();
    private final TextField searchField = new TextField();
    private final Label countLabel = Ui.label("", "muted", "small");
    private final Label pageLabel = Ui.label("", "muted", "small");
    private final TextField jumpField = new TextField();
    private final Button first = Ui.button("\u00AB First", "pager-button");
    private final Button prev = Ui.button("\u2039 Prev", "pager-button");
    private final Button next = Ui.button("Next \u203A", "pager-button");
    private final Button last = Ui.button("Last \u00BB", "pager-button");
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Label emptyNote = Ui.label("", "muted");
    private final RecordPanel panel;
    private final PauseTransition debounce = new PauseTransition(Duration.millis(450));

    private ComparisonResult result;
    private ResultStore store;
    private DirectionSummary dir;
    private RecordList list;
    private int pageSize = 500;
    private long pageIndex;
    private int pendingSelect = -1;
    private long loadSeq;
    private long searchSeq;
    private CancellationToken searchToken;
    private boolean panelOpen;
    private boolean updatingFilter;
    private boolean sizing;

    ResultsScreen(boolean sourceSide, Settings settings, CompareService service) {
        this.sourceSide = sourceSide;
        this.settings = settings;
        this.service = service;
        getStyleClass().add("page");
        panel = new RecordPanel(this::step, this::closePanel);

        Label title = Ui.label(sourceSide ? "Source to Target" : "Target to Source", "page-title");
        filterBox.getItems().addAll(FILTERS);
        filterBox.getSelectionModel().select(0);
        filterBox.setOnAction(e -> {
            if (!updatingFilter) {
                applyFilter();
            }
        });
        searchField.setPromptText("Search records\u2026");
        searchField.setPrefWidth(280);
        searchField.textProperty().addListener((o, a, b) -> debounce.playFromStart());
        searchField.setOnAction(e -> {
            debounce.stop();
            applyFilter();
        });
        debounce.setOnFinished(e -> applyFilter());
        Button clear = Ui.button("\u2715", "icon");
        Ui.tip(clear, "Clear search");
        clear.setOnAction(e -> {
            searchField.clear();
            debounce.stop();
            applyFilter();
        });
        HBox tools = new HBox(8, title, Ui.grow(), Ui.label("Show", "muted", "small"), filterBox, searchField, clear);
        tools.setAlignment(Pos.CENTER_LEFT);

        table.setPlaceholder(emptyNote);
        table.setFixedCellSize(30);
        table.getSelectionModel().selectedIndexProperty().addListener((o, a, b) -> onSelection(b.intValue()));
        table.setOnKeyPressed(this::tableKey);
        table.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && table.getSelectionModel().getSelectedItem() != null) {
                openPanel();
            }
        });
        busy.setMaxSize(32, 32);
        busy.setVisible(false);
        StackPane tableHolder = new StackPane(table, busy);
        StackPane.setAlignment(busy, Pos.CENTER);

        first.setOnAction(e -> goToPage(0));
        prev.setOnAction(e -> goToPage(pageIndex - 1));
        next.setOnAction(e -> goToPage(pageIndex + 1));
        last.setOnAction(e -> goToPage(pageCount() - 1));
        jumpField.setPrefWidth(64);
        jumpField.setPromptText("Page");
        jumpField.setOnAction(e -> {
            try {
                goToPage(Long.parseLong(jumpField.getText().trim().replace(",", "")) - 1);
            } catch (NumberFormatException ex) {
                jumpField.clear();
            }
        });
        HBox pager = new HBox(6, countLabel, Ui.grow(), first, prev, pageLabel, next, last, jumpField);
        pager.getStyleClass().add("pager");

        BorderPane main = new BorderPane();
        main.setTop(tools);
        BorderPane.setMargin(tableHolder, new javafx.geometry.Insets(12, 0, 0, 0));
        main.setCenter(tableHolder);
        main.setBottom(pager);
        setCenter(main);
        setStyle("-fx-padding: 22 0 18 28;");

        panel.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                closePanel();
                e.consume();
            } else if (e.getCode() == KeyCode.UP || e.getCode() == KeyCode.LEFT) {
                step(-1);
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN || e.getCode() == KeyCode.RIGHT) {
                step(1);
                e.consume();
            }
        });
        main.setPadding(new javafx.geometry.Insets(0, 28, 0, 0));
    }

    // ------------------------------------------------------------------ data

    void show(ComparisonResult r, int initialFilter) {
        closePanel();
        this.result = r;
        this.store = sourceSide ? r.s2tStore : r.t2sStore;
        this.dir = sourceSide ? r.s2t : r.t2s;
        this.pageSize = settings.pageSize();
        searchField.clear();
        buildColumns();
        updatingFilter = true;
        filterBox.getItems().clear();
        for (int i = 0; i < FILTERS.length; i++) {
            filterBox.getItems().add(FILTERS[i] + " (" + Ui.num(store.list(i).size()) + ")");
        }
        filterBox.getSelectionModel().select(initialFilter);
        updatingFilter = false;
        applyFilter();
    }

    void clear() {
        closePanel();
        loadSeq++;
        searchSeq++;
        if (searchToken != null) {
            searchToken.cancel();
        }
        result = null;
        store = null;
        dir = null;
        list = null;
        table.getItems().clear();
        table.getColumns().clear();
        countLabel.setText("");
        pageLabel.setText("");
    }

    private void applyFilter() {
        if (store == null) {
            return;
        }
        int f = Math.max(0, filterBox.getSelectionModel().getSelectedIndex());
        RecordList base = store.list(f);
        String text = searchField.getText() == null ? "" : searchField.getText().trim();
        final long mySearch = ++searchSeq;
        if (searchToken != null) {
            searchToken.cancel();
        }
        if (text.isEmpty()) {
            setList(base);
            return;
        }
        final CancellationToken tok = new CancellationToken();
        searchToken = tok;
        busy.setVisible(true);
        countLabel.setText("Searching\u2026");
        final ResultStore st = store;
        Task<RecordList> t = new Task<RecordList>() {
            @Override
            protected RecordList call() throws Exception {
                return st.search(base, text, tok, null);
            }
        };
        t.setOnSucceeded(e -> {
            if (mySearch == searchSeq) {
                busy.setVisible(false);
                setList(t.getValue());
            }
        });
        t.setOnFailed(e -> {
            if (mySearch == searchSeq) {
                busy.setVisible(false);
                if (!(t.getException() instanceof ComparisonCancelledException)) {
                    countLabel.setText("Search failed: " + t.getException().getMessage());
                }
            }
        });
        service.submit(t);
    }

    private void setList(RecordList l) {
        this.list = l;
        this.pageIndex = 0;
        this.pendingSelect = -1;
        emptyNote.setText(store != null && store.count() == 0 ? "No records." : "No records match.");
        loadPage();
    }

    private long pageCount() {
        long n = list == null ? 0 : list.size();
        return Math.max(1, (n + pageSize - 1) / pageSize);
    }

    private void goToPage(long p) {
        if (list == null) {
            return;
        }
        long c = pageCount();
        pageIndex = Math.max(0, Math.min(c - 1, p));
        pendingSelect = -1;
        loadPage();
    }

    private void loadPage() {
        if (store == null || list == null) {
            return;
        }
        final long my = ++loadSeq;
        final ResultStore st = store;
        final RecordList l = list;
        final long from = pageIndex * pageSize;
        busy.setVisible(true);
        Task<List<RecordView>> t = new Task<List<RecordView>>() {
            @Override
            protected List<RecordView> call() {
                return st.page(l, from, pageSize);
            }
        };
        t.setOnSucceeded(e -> {
            if (my != loadSeq) {
                return;
            }
            busy.setVisible(false);
            sizing = true;
            table.getItems().setAll(t.getValue());
            sizing = false;
            updatePager();
            if (pendingSelect >= 0 && pendingSelect < table.getItems().size()) {
                table.getSelectionModel().clearAndSelect(pendingSelect);
                table.scrollTo(Math.max(0, pendingSelect - 3));
            } else {
                table.getSelectionModel().clearSelection();
                table.scrollTo(0);
            }
            pendingSelect = -1;
        });
        t.setOnFailed(e -> {
            if (my == loadSeq) {
                busy.setVisible(false);
                countLabel.setText("Could not load records: " + t.getException().getMessage());
            }
        });
        service.submit(t);
    }

    private void updatePager() {
        long n = list.size();
        long from = pageIndex * pageSize;
        long to = Math.min(n, from + pageSize);
        countLabel.setText(n == 0 ? "0 records" : Ui.num(from + 1) + " \u2013 " + Ui.num(to) + " of " + Ui.num(n) + " records");
        pageLabel.setText("Page " + Ui.num(pageIndex + 1) + " of " + Ui.num(pageCount()));
        first.setDisable(pageIndex == 0);
        prev.setDisable(pageIndex == 0);
        next.setDisable(pageIndex >= pageCount() - 1);
        last.setDisable(pageIndex >= pageCount() - 1);
    }

    // ------------------------------------------------------------------ columns

    private static final class RecordCell extends TableCell<RecordView, RecordView> {
        private final Function<RecordView, String> text;
        private final java.util.function.BiConsumer<RecordCell, RecordView> style;

        RecordCell(Function<RecordView, String> text, java.util.function.BiConsumer<RecordCell, RecordView> style) {
            this.text = text;
            this.style = style;
        }

        @Override
        protected void updateItem(RecordView item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("num", "cell-changed", "cell-missing", "cell-muted", "cell-fail");
            setGraphic(null);
            if (empty || item == null) {
                setText(null);
                return;
            }
            setText(text.apply(item));
            if (style != null) {
                style.accept(this, item);
            }
        }
    }

    private TableColumn<RecordView, RecordView> column(String title, double width,
            Function<RecordView, String> text, java.util.function.BiConsumer<RecordCell, RecordView> style) {
        TableColumn<RecordView, RecordView> c = new TableColumn<>(title);
        c.setCellValueFactory(v -> new ReadOnlyObjectWrapper<>(v.getValue()));
        c.setCellFactory(col -> new RecordCell(text, style));
        c.setPrefWidth(width);
        c.setMinWidth(50);
        c.setSortable(false);
        return c;
    }

    private void buildColumns() {
        table.getColumns().clear();
        boolean key = result.options.keyMode;
        table.getColumns().add(column("#", 70, r -> Ui.num(r.recordNo), (c, r) -> c.getStyleClass().add("num")));

        TableColumn<RecordView, RecordView> res = new TableColumn<>("Result");
        res.setCellValueFactory(v -> new ReadOnlyObjectWrapper<>(v.getValue()));
        res.setCellFactory(col -> new TableCell<RecordView, RecordView>() {
            @Override
            protected void updateItem(RecordView item, boolean empty) {
                super.updateItem(item, empty);
                setText(null);
                setGraphic(empty || item == null ? null : Ui.pill(item.statusText()));
            }
        });
        res.setPrefWidth(84);
        res.setSortable(false);
        table.getColumns().add(res);

        for (int j = 0; j < dir.width; j++) {
            final int col = j;
            String name = Normalizer.headerName(dir.header, j);
            double w = Math.max(90, Math.min(220, 24 + name.length() * 8.0));
            table.getColumns().add(column(name, w, r -> col < r.cells.length && r.cells[col] != null ? r.cells[col] : "",
                    (c, r) -> {
                        if (r.status != RecordView.FAIL) {
                            return;
                        }
                        if (r.allFlags) {
                            c.getStyleClass().add("cell-missing");
                        } else if (r.diffAt(col) != null) {
                            c.getStyleClass().add("cell-changed");
                        }
                    }));
        }
        if (key) {
            table.getColumns().add(column("Failed Columns", 160, r -> {
                List<String> n = new ArrayList<>();
                for (String[] d : r.diffs) {
                    n.add(d[0]);
                }
                return n.isEmpty() ? "\u2014" : String.join(", ", n);
            }, (c, r) -> {
                if (!r.diffs.isEmpty()) {
                    c.getStyleClass().add("cell-fail");
                }
            }));
            table.getColumns().add(column("Failure Details", 280, r -> r.details.isEmpty() ? "\u2014" : r.details, null));
        }
        table.getColumns().add(column("Mismatch", 230, r -> r.classification(sourceSide), (c, r) -> {
            if (r.status == RecordView.FAIL) {
                c.getStyleClass().add("cell-fail");
            } else {
                c.getStyleClass().add("cell-muted");
            }
        }));
        if (key) {
            table.getColumns().add(column("Duplicate", 190, r -> "N/A".equals(r.dup) ? "\u2014" : r.dup, null));
            table.getColumns().add(column("Matched Row", 100, r -> r.matchedRow > 0 ? Ui.num(r.matchedRow) : "\u2014",
                    (c, r) -> c.getStyleClass().add("num")));
        } else {
            table.getColumns().add(column("Matched Row", 100, r -> r.matchedRow > 0 ? Ui.num(r.matchedRow) : "\u2014",
                    (c, r) -> c.getStyleClass().add("num")));
            table.getColumns().add(column("Duplicate", 190, r -> "N/A".equals(r.dup) ? "\u2014" : r.dup, null));
        }
    }

    // ------------------------------------------------------------------ record panel

    private void onSelection(int idx) {
        if (sizing || idx < 0) {
            return;
        }
        if (panelOpen) {
            showPanel();
        }
    }

    private void tableKey(KeyEvent e) {
        if (e.getCode() == KeyCode.ENTER && table.getSelectionModel().getSelectedItem() != null) {
            openPanel();
            e.consume();
        } else if (e.getCode() == KeyCode.ESCAPE && panelOpen) {
            closePanel();
            e.consume();
        }
    }

    private void openPanel() {
        panelOpen = true;
        setRight(panel);
        showPanel();
    }

    private void showPanel() {
        RecordView r = table.getSelectionModel().getSelectedItem();
        if (r == null || list == null) {
            return;
        }
        long idx = pageIndex * pageSize + table.getSelectionModel().getSelectedIndex();
        panel.show(r, dir, result.options.keyMode, sourceSide, result.keyColumn, idx, list.size());
    }

    private void closePanel() {
        if (panelOpen) {
            panelOpen = false;
            setRight(null);
            table.requestFocus();
        }
    }

    /** Previous / next record across page boundaries (panel buttons and arrow keys). */
    private void step(int d) {
        if (list == null) {
            return;
        }
        int sel = table.getSelectionModel().getSelectedIndex();
        long cur = pageIndex * pageSize + Math.max(0, sel);
        long target = cur + d;
        if (target < 0 || target >= list.size()) {
            return;
        }
        long tp = target / pageSize;
        if (tp == pageIndex) {
            table.getSelectionModel().clearAndSelect((int) (target % pageSize));
            table.scrollTo(Math.max(0, (int) (target % pageSize) - 3));
        } else {
            pageIndex = tp;
            pendingSelect = (int) (target % pageSize);
            loadPage();
        }
    }
}
