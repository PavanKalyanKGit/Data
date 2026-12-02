package com.datadiff;

import com.datadiff.application.DataDiffApp;
import javafx.application.Application;

/** Plain main class (does not extend Application) so the shaded JAR and jpackage can start JavaFX from the classpath. */
public final class Launcher {
    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(DataDiffApp.class, args);
    }
}
