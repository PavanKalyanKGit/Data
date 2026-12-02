package com.datadiff.application;

import com.datadiff.controller.MainController;
import com.datadiff.storage.TempArea;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;

public final class DataDiffApp extends Application {
    private MainController controller;

    @Override
    public void start(Stage stage) {
        Thread purge = new Thread(TempArea::purgeStale, "datadiff-purge");
        purge.setDaemon(true);
        purge.start();

        controller = new MainController();
        Scene scene = new Scene(controller.root(), 1360, 820);
        scene.getStylesheets().add(getClass().getResource("/css/datadiff.css").toExternalForm());
        stage.setTitle("DataDiff Studio");
        stage.getIcons().add(new Image(getClass().getResourceAsStream("/icons/datadiff-256.png")));
        stage.setMinWidth(980);
        stage.setMinHeight(600);
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> controller.shutdown());
        stage.show();
    }

    @Override
    public void stop() {
        if (controller != null) {
            controller.shutdown();
        }
    }
}
