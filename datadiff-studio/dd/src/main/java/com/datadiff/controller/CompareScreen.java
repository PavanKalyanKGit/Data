package com.datadiff.controller;

import com.datadiff.engine.CompareOptions;
import com.datadiff.engine.Normalizer;
import com.datadiff.parser.CsvFiles;
import com.datadiff.service.Settings;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.util.List;
import java.util.function.Consumer;

/** "Compare Files": Source / Target selection, comparison configuration, Start / Cancel, progress. */
final class CompareScreen extends ScrollPane {
    private final Settings settings;
    private final Consumer<CompareOptions> onStart;
    private final Runnable onCancel;

    private final TextField sourceField = new TextField();
    private final TextField targetField = new TextField();
    private final Label sourceInfo = Ui.label("No file selected", "muted", "small");
    private final Label targetInfo = Ui.label("No file selected", "muted", "small");
    private final Label headerNote = new Label();
    private final HBox headerStrip = new HBox(headerNote);

    private final ToggleGroup modeGroup = new ToggleGroup();
    private final RadioButton keyMode = new RadioButton("Key Match (First Column)");
    private final RadioButton fullRow = new RadioButton("Full Row Match");
    private final Label modeHelp = Ui.label("", "muted", "small");
    private final ToggleGroup dirGroup = new ToggleGroup();
    private final RadioButton s2t = new RadioButton("Source-to-Target");
    private final RadioButton t2s = new RadioButton("Target-to-Source");
    private final RadioButton both = new RadioButton("Both");
    private final ToggleGroup dupGroup = new ToggleGroup();
    private final RadioButton ignoreDup = new RadioButton("Ignore Duplicates");
    private final RadioButton compareDup = new RadioButton("Compare Duplicates");
    private final CheckBox validateHeader = new CheckBox("Validate headers (both files must have matching headers)");
    private final CheckBox ignoreCase = new CheckBox("Case-insensitive comparison");
    private final TextField ignored = new TextField();

    private final Button start = Ui.button("Start Comparison", "primary");
    private final Button cancel = Ui.button("Cancel Comparison");
    private final ProgressBar progress = new ProgressBar(0);
    private final Label progressText = Ui.label("", "muted", "small");
    private final Label error = new Label();
    private final HBox errorBox = new HBox(error);

    private String[] sourceHeader;
    private String[] targetHeader;

    CompareScreen(Settings settings, Consumer<CompareOptions> onStart, Runnable onCancel) {
        this.settings = settings;
        this.onStart = onStart;
        this.onCancel = onCancel;
        setFitToWidth(true);

        VBox page = new VBox(16);
        page.getStyleClass().add("page");
        page.setMaxWidth(980);

        Label title = Ui.label("Compare Files", "page-title");

        VBox files = new VBox(14, fileRow("Source CSV file", sourceField, sourceInfo, true),
                fileRow("Target CSV file", targetField, targetInfo, false));
        headerStrip.setVisible(false);
        headerStrip.setManaged(false);
        errorBox.getStyleClass().add("msg-error");
        errorBox.setVisible(false);
        errorBox.setManaged(false);
        error.setWrapText(true);
        headerNote.setWrapText(true);

        // configuration
        keyMode.setToggleGroup(modeGroup);
        fullRow.setToggleGroup(modeGroup);
        s2t.setToggleGroup(dirGroup);
        t2s.setToggleGroup(dirGroup);
        both.setToggleGroup(dirGroup);
        ignoreDup.setToggleGroup(dupGroup);
        compareDup.setToggleGroup(dupGroup);
        (settings.keyMode() ? keyMode : fullRow).setSelected(true);
        switch (settings.direction()) {
            case TARGET_TO_SOURCE:
                t2s.setSelected(true);
                break;
            case BOTH:
                both.setSelected(true);
                break;
            default:
                s2t.setSelected(true);
        }
        (settings.ignoreDuplicates() ? ignoreDup : compareDup).setSelected(true);
        validateHeader.setSelected(settings.validateHeader());
        ignoreCase.setSelected(settings.ignoreCase());
        ignored.setText(settings.ignoredValues());
        ignored.setPromptText("e.g. Null, Blank");
        ignored.setPrefWidth(320);
        modeGroup.selectedToggleProperty().addListener((o, a, b) -> updateModeHelp());
        updateModeHelp();
        validateHeader.setOnAction(e -> updateHeaderNote());

        VBox config = new VBox(14,
                group("COMPARISON MODE", row(keyMode, fullRow), modeHelp),
                group("COMPARISON DIRECTION", row(s2t, t2s, both)),
                group("DUPLICATE HANDLING", row(ignoreDup, compareDup)),
                group("OPTIONS", validateHeader, ignoreCase,
                        Ui.row(8, Ui.label("Ignored values", "muted"), ignored)));
        config.getStyleClass().add("strip");

        start.setOnAction(e -> begin());
        start.setDisable(true);
        cancel.setOnAction(e -> this.onCancel.run());
        cancel.setDisable(true);
        progress.setPrefWidth(320);
        progress.setVisible(false);
        HBox run = new HBox(10, start, cancel, progress, progressText);
        run.setAlignment(Pos.CENTER_LEFT);

        page.getChildren().addAll(title, files, headerStrip, config, run, errorBox);
        setContent(page);
    }

    private static HBox row(javafx.scene.Node... n) {
        HBox h = new HBox(22, n);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    private static VBox group(String title, javafx.scene.Node... n) {
        VBox v = new VBox(7);
        v.getChildren().add(Ui.label(title, "section-title"));
        v.getChildren().addAll(n);
        return v;
    }

    private VBox fileRow(String caption, TextField field, Label info, boolean source) {
        field.setEditable(false);
        field.getStyleClass().add("path");
        field.setPromptText("Select a CSV file or drop one here");
        HBox.setHgrow(field, Priority.ALWAYS);
        Button browse = Ui.button("Browse\u2026");
        browse.setOnAction(e -> browse(source, browse.getScene() == null ? null : browse.getScene().getWindow()));
        field.setOnDragOver((DragEvent e) -> {
            if (e.getDragboard().hasFiles()) {
                e.acceptTransferModes(TransferMode.COPY);
            }
            e.consume();
        });
        field.setOnDragDropped((DragEvent e) -> {
            List<File> files = e.getDragboard().getFiles();
            if (files != null && !files.isEmpty()) {
                choose(source, files.get(0));
                e.setDropCompleted(true);
            }
            e.consume();
        });
        HBox r = new HBox(8, field, browse);
        r.setAlignment(Pos.CENTER_LEFT);
        return new VBox(5, Ui.label(caption, "section-title"), r, info);
    }

    private void browse(boolean source, Window owner) {
        FileChooser fc = new FileChooser();
        fc.setTitle(source ? "Select Source CSV file" : "Select Target CSV file");
        fc.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("CSV files", "*.csv", "*.txt"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        String cur = (source ? sourceField : targetField).getText();
        String other = (source ? targetField : sourceField).getText();
        String seed = cur != null && !cur.isEmpty() ? cur : other;
        if (seed != null && !seed.isEmpty() && new File(seed).getParentFile() != null
                && new File(seed).getParentFile().isDirectory()) {
            fc.setInitialDirectory(new File(seed).getParentFile());
        }
        File f = fc.showOpenDialog(owner);
        if (f != null) {
            choose(source, f);
        }
    }

    private void choose(boolean source, File f) {
        (source ? sourceField : targetField).setText(f.getAbsolutePath());
        Label info = source ? sourceInfo : targetInfo;
        info.setText("Reading header\u2026");
        if (source) {
            sourceHeader = null;
        } else {
            targetHeader = null;
        }
        updateStart();
        Thread t = new Thread(() -> {
            String text;
            String[] header = null;
            try {
                header = CsvFiles.readHeader(f.getPath());
                if (header == null) {
                    text = Ui.bytes(f.length()) + " \u00B7 file is empty";
                } else {
                    StringBuilder names = new StringBuilder();
                    for (int i = 0; i < header.length && i < 8; i++) {
                        if (i > 0) {
                            names.append(", ");
                        }
                        names.append(Normalizer.headerName(header, i));
                    }
                    text = Ui.bytes(f.length()) + " \u00B7 " + header.length + " column" + (header.length == 1 ? "" : "s")
                            + ": " + names + (header.length > 8 ? ", \u2026" : "");
                }
            } catch (Exception ex) {
                text = Ui.bytes(f.length()) + " \u00B7 could not read header: " + ex.getMessage();
            }
            final String shown = text;
            final String[] h = header;
            Platform.runLater(() -> {
                // ignore the result when another file was chosen meanwhile
                if (!f.getAbsolutePath().equals((source ? sourceField : targetField).getText())) {
                    return;
                }
                info.setText(shown);
                if (source) {
                    sourceHeader = h;
                } else {
                    targetHeader = h;
                }
                updateHeaderNote();
            });
        }, "datadiff-header");
        t.setDaemon(true);
        t.start();
    }

    private void updateHeaderNote() {
        headerStrip.getStyleClass().removeAll("msg-ok", "msg-error", "msg-warn");
        if (sourceHeader == null || targetHeader == null) {
            headerStrip.setVisible(false);
            headerStrip.setManaged(false);
            return;
        }
        boolean match = Normalizer.headersMatch(sourceHeader, targetHeader);
        String text = null;
        String style = null;
        if (validateHeader.isSelected()) {
            text = match ? "Header validation: the headers of both files match."
                    : "Header validation: the headers do not match (names or number of columns differ). The comparison will stop with an error.";
            style = match ? "msg-ok" : "msg-error";
        } else if (sourceHeader.length != targetHeader.length) {
            text = "The files have a different number of columns (" + sourceHeader.length + " and "
                    + targetHeader.length + "). Missing values are treated as blank.";
            style = "msg-warn";
        }
        headerStrip.setVisible(text != null);
        headerStrip.setManaged(text != null);
        if (text != null) {
            headerNote.setText(text);
            headerStrip.getStyleClass().add(style);
        }
    }

    private void updateModeHelp() {
        modeHelp.setText(keyMode.isSelected()
                ? "Records are matched on the first column; matched records are then compared column by column."
                : "The whole row identifies a record; a row passes when an identical row exists in the other file.");
    }

    private void updateStart() {
        boolean ok = !sourceField.getText().isEmpty() && !targetField.getText().isEmpty();
        start.setDisable(!ok || !cancel.isDisabled());
    }

    CompareOptions options() {
        CompareOptions o = new CompareOptions();
        o.sourcePath = sourceField.getText();
        o.targetPath = targetField.getText();
        o.keyMode = keyMode.isSelected();
        o.direction = s2t.isSelected() ? CompareOptions.Direction.SOURCE_TO_TARGET
                : t2s.isSelected() ? CompareOptions.Direction.TARGET_TO_SOURCE : CompareOptions.Direction.BOTH;
        o.ignoreDuplicates = ignoreDup.isSelected();
        o.ignoreCase = ignoreCase.isSelected();
        o.validateHeader = validateHeader.isSelected();
        o.ignoredValues = CompareOptions.parseIgnored(ignored.getText());
        return o;
    }

    private void begin() {
        clearError();
        onStart.accept(options());
    }

    void setRunning(boolean running) {
        cancel.setDisable(!running);
        start.setDisable(running || sourceField.getText().isEmpty() || targetField.getText().isEmpty());
        progress.setVisible(running);
        if (!running) {
            progress.progressProperty().unbind();
            progress.setProgress(0);
            progressText.textProperty().unbind();
            progressText.setText("");
        }
        sourceField.setDisable(running);
        targetField.setDisable(running);
    }

    void bind(javafx.concurrent.Task<?> task) {
        progress.progressProperty().bind(task.progressProperty());
        progressText.textProperty().bind(task.messageProperty());
    }

    void showError(String message) {
        error.setText(message);
        errorBox.setVisible(true);
        errorBox.setManaged(true);
    }

    void clearError() {
        errorBox.setVisible(false);
        errorBox.setManaged(false);
    }

    /** Applies the defaults chosen in Settings to the controls (called after Save). */
    void applyDefaults() {
        (settings.keyMode() ? keyMode : fullRow).setSelected(true);
        switch (settings.direction()) {
            case TARGET_TO_SOURCE:
                t2s.setSelected(true);
                break;
            case BOTH:
                both.setSelected(true);
                break;
            default:
                s2t.setSelected(true);
        }
        (settings.ignoreDuplicates() ? ignoreDup : compareDup).setSelected(true);
        validateHeader.setSelected(settings.validateHeader());
        ignoreCase.setSelected(settings.ignoreCase());
        ignored.setText(settings.ignoredValues());
        updateHeaderNote();
    }
}
