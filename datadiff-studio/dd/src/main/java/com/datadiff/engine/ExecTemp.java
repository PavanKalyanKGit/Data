package com.datadiff.engine;

import com.datadiff.storage.TempArea;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The temporary folder of ONE comparison run: its own new folder with a random name, removed on close(). */
final class ExecTemp implements Closeable {
    private final Path dir;
    private final List<File> files = new ArrayList<>();
    private int counter;

    ExecTemp() throws IOException {
        this.dir = TempArea.newRunDir("work");
    }

    synchronized File newFile(String suffix) throws IOException {
        File f = new File(dir.toFile(), "f" + (++counter) + suffix);
        files.add(f);
        return f;
    }

    synchronized void delete(File f) {
        f.delete();
        files.remove(f);
    }

    @Override
    public synchronized void close() {
        TempArea.deleteTree(dir);
        files.clear();
    }
}
