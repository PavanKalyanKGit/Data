package com.datadiff.controller;

import com.datadiff.service.HistoryStore;
import com.datadiff.service.HistoryStore.Entry;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.function.Function;

/** Execution history: when, files, mode, direction, duration, PASS / FAIL (metadata only). */
final class HistoryScreen extends BorderPane {
    private final HistoryStore store;
    private final TableView<Entry> table = new TableView<>();

    HistoryScreen(HistoryStore store) {
        this.store = store;
        getStyleClass().add("page");
        Button clear = Ui.button("Clear history");
        clear.setOnAction(e -> {
            store.clear();
            refresh();
        });
        HBox head = new HBox(10, Ui.label("Execution History", "page-title"), Ui.grow(), clear);
        head.setAlignment(Pos.CENTER_LEFT);

        table.getColumns().add(text("Date and time", 150, x -> x.when));
        table.getColumns().add(text("Source file", 260, x -> x.source));
        table.getColumns().add(text("Target file", 260, x -> x.target));
        table.getColumns().add(text("Mode", 160, x -> x.mode));
        table.getColumns().add(text("Direction", 150, x -> x.direction));
        table.getColumns().add(text("Duration", 90, x -> Ui.duration(x.millis * 1_000_000L)));
        TableColumn<Entry, String> st = new TableColumn<>("Status");
        st.setCellValueFactory(v -> new ReadOnlyObjectWrapper<>(v.getValue().status));
        st.setCellFactory(c -> new TableCell<Entry, String>() {
            @Override
            protected void updateItem(String s, boolean empty) {
                super.updateItem(s, empty);
                setText(null);
                setGraphic(empty || s == null ? null : Ui.pill(s));
            }
        });
        st.setPrefWidth(80);
        table.getColumns().add(st);
        table.setPlaceholder(Ui.label("No comparisons yet.", "muted"));
        table.setFixedCellSize(30);
        VBox.setVgrow(table, Priority.ALWAYS);
        BorderPane.setMargin(table, new javafx.geometry.Insets(12, 0, 0, 0));
        setTop(head);
        setCenter(table);
        refresh();
    }

    private static TableColumn<Entry, String> text(String title, double w, Function<Entry, String> f) {
        TableColumn<Entry, String> c = new TableColumn<>(title);
        c.setCellValueFactory(v -> new ReadOnlyStringWrapper(f.apply(v.getValue())));
        c.setPrefWidth(w);
        return c;
    }

    void refresh() {
        table.getItems().setAll(store.load());
    }

}
