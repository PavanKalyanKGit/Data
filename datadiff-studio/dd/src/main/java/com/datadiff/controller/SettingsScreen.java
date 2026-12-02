package com.datadiff.controller;

import com.datadiff.engine.CompareOptions;
import com.datadiff.service.Settings;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;

import java.io.File;

/** Compact settings: comparison defaults, page size and temp folder. */
final class SettingsScreen extends ScrollPane {
    private final Settings settings;
    private final Runnable onChanged;
    private final ComboBox<String> mode = new ComboBox<>();
    private final ComboBox<String> direction = new ComboBox<>();
    private final ComboBox<String> dup = new ComboBox<>();
    private final CheckBox header = new CheckBox("Validate headers by default");
    private final CheckBox ignoreCase = new CheckBox("Case-insensitive by default");
    private final TextField ignored = new TextField();
    private final ComboBox<Integer> pageSize = new ComboBox<>();
    private final TextField tempDir = new TextField();
    private final Label saved = Ui.label("", "muted", "small");

    SettingsScreen(Settings settings, Runnable onChanged) {
        this.settings = settings;
        this.onChanged = onChanged;
        setFitToWidth(true);
        mode.getItems().addAll(CompareOptions.MODE_KEY, CompareOptions.MODE_FULL_ROW);
        direction.getItems().addAll("Source-to-Target", "Target-to-Source", "Both");
        dup.getItems().addAll("Ignore Duplicates", "Compare Duplicates");
        pageSize.getItems().addAll(100, 250, 500, 1000, 2000);
        ignored.setPromptText("e.g. Null, Blank");
        tempDir.setPromptText("System temp folder");
        Button browse = Ui.button("Browse\u2026");
        browse.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(browse.getScene().getWindow());
            if (f != null) {
                tempDir.setText(f.getAbsolutePath());
            }
        });

        GridPane g = new GridPane();
        g.setHgap(14);
        g.setVgap(12);
        int r = 0;
        g.add(Ui.label("Default comparison mode", "muted"), 0, r);
        g.add(mode, 1, r++);
        g.add(Ui.label("Default direction", "muted"), 0, r);
        g.add(direction, 1, r++);
        g.add(Ui.label("Default duplicate handling", "muted"), 0, r);
        g.add(dup, 1, r++);
        g.add(header, 1, r++);
        g.add(ignoreCase, 1, r++);
        g.add(Ui.label("Default ignored values", "muted"), 0, r);
        g.add(ignored, 1, r++);
        g.add(Ui.label("Records per page", "muted"), 0, r);
        g.add(pageSize, 1, r++);
        g.add(Ui.label("Temporary files folder", "muted"), 0, r);
        g.add(new HBox(8, tempDir, browse), 1, r++);
        tempDir.setPrefWidth(320);

        Button save = Ui.button("Save", "primary");
        save.setOnAction(e -> save());
        Button reset = Ui.button("Restore defaults");
        reset.setOnAction(e -> {
            settings.reset();
            load();
            saved.setText("Defaults restored.");
            onChanged.run();
        });
        HBox buttons = new HBox(10, save, reset, saved);
        buttons.setAlignment(Pos.CENTER_LEFT);

        Label note = Ui.label("Temporary files hold the parsed rows and the comparison results of the current run. "
                + "A fast local disk with free space of about the size of both CSV files is recommended for very large files.",
                "muted", "small");
        note.setWrapText(true);
        note.setMaxWidth(640);

        VBox page = new VBox(16, Ui.label("Settings", "page-title"), g, buttons, Ui.divider(), note);
        page.getStyleClass().add("page");
        page.setMaxWidth(980);
        setContent(page);
        load();
    }

    private void load() {
        mode.getSelectionModel().select(settings.keyMode() ? CompareOptions.MODE_KEY : CompareOptions.MODE_FULL_ROW);
        direction.getSelectionModel().select(settings.direction() == CompareOptions.Direction.BOTH ? 2
                : settings.direction() == CompareOptions.Direction.TARGET_TO_SOURCE ? 1 : 0);
        dup.getSelectionModel().select(settings.ignoreDuplicates() ? 0 : 1);
        header.setSelected(settings.validateHeader());
        ignoreCase.setSelected(settings.ignoreCase());
        ignored.setText(settings.ignoredValues());
        pageSize.getSelectionModel().select(Integer.valueOf(settings.pageSize()));
        if (pageSize.getSelectionModel().getSelectedItem() == null) {
            pageSize.getSelectionModel().select(Integer.valueOf(500));
        }
        tempDir.setText(settings.tempDir());
    }

    private void save() {
        settings.set("keyMode", CompareOptions.MODE_KEY.equals(mode.getValue()));
        int d = direction.getSelectionModel().getSelectedIndex();
        settings.set("direction", d == 2 ? "BOTH" : d == 1 ? "TARGET_TO_SOURCE" : "SOURCE_TO_TARGET");
        settings.set("ignoreDuplicates", dup.getSelectionModel().getSelectedIndex() == 0);
        settings.set("validateHeader", header.isSelected());
        settings.set("ignoreCase", ignoreCase.isSelected());
        settings.set("ignoredValues", ignored.getText() == null ? "" : ignored.getText());
        settings.set("pageSize", pageSize.getValue() == null ? 500 : pageSize.getValue());
        settings.set("tempDir", tempDir.getText() == null ? "" : tempDir.getText().trim());
        settings.save();
        saved.setText("Saved.");
        onChanged.run();
    }
}
