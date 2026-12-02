package com.datadiff.engine;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Disk-backed copy of the parsed rows (copied unchanged from the original RowStore). */
final class RowStore implements Closeable {
        private final File file;
        private long[] offsets = new long[1024];
        private DataOutputStream out;
        private RandomAccessFile raf;
        private long pos;

        private final ExecTemp tmp;

        RowStore(ExecTemp tmp) throws IOException {
            this.tmp = tmp;
            this.file = tmp.newFile(".rows");
            this.out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file), 1 << 17));
        }

        // One row = 4 bytes length, 4 bytes column count, then for every column 4 bytes length + the text (length -1 = null).
        // Built in one reusable byte array, so there are no small temporary objects for every cell.
        private byte[] rb = new byte[1 << 16];
        private int rl;

        private void need(int n) {
            if (rl + n > rb.length) {
                rb = Arrays.copyOf(rb, Math.max(rb.length * 2, rl + n));
            }
        }

        private void putInt(int v) {
            need(4);
            rb[rl++] = (byte) (v >>> 24);
            rb[rl++] = (byte) (v >>> 16);
            rb[rl++] = (byte) (v >>> 8);
            rb[rl++] = (byte) v;
        }

        void append(int rowIdx, String[] cells) throws IOException {
            if (rowIdx >= offsets.length) {
                int newLen = (int) Math.min((long) offsets.length * 2, Integer.MAX_VALUE - 8);
                offsets = Arrays.copyOf(offsets, Math.max(newLen, rowIdx + 1));
            }
            rl = 4; // the first 4 bytes are filled with the row length at the end
            putInt(cells.length);
            for (String c : cells) {
                if (c == null) {
                    putInt(-1);
                    continue;
                }
                int n = c.length();
                need(4 + n);
                int lenAt = rl;
                rl += 4;
                int start = rl;
                int i = 0;
                for (; i < n; i++) {
                    char ch = c.charAt(i);
                    if (ch >= 0x80) {
                        break;
                    }
                    rb[rl++] = (byte) ch;
                }
                if (i < n) { // text with non-ASCII characters: let Java encode the whole text
                    rl = start;
                    byte[] b = c.getBytes(StandardCharsets.UTF_8);
                    need(b.length);
                    System.arraycopy(b, 0, rb, rl, b.length);
                    rl += b.length;
                }
                int len = rl - start;
                rb[lenAt] = (byte) (len >>> 24);
                rb[lenAt + 1] = (byte) (len >>> 16);
                rb[lenAt + 2] = (byte) (len >>> 8);
                rb[lenAt + 3] = (byte) len;
            }
            int body = rl - 4;
            rb[0] = (byte) (body >>> 24);
            rb[1] = (byte) (body >>> 16);
            rb[2] = (byte) (body >>> 8);
            rb[3] = (byte) body;
            offsets[rowIdx] = pos;
            out.write(rb, 0, rl);
            pos += rl;
        }

        void seal() throws IOException {
            if (out != null) {
                out.flush();
                out.close();
                out = null;
            }
            raf = new RandomAccessFile(file, "r");
        }

        // Read ahead: rows are mostly asked in file order, so one disk read gives many rows
        // (reading with readInt alone makes four system calls)
        private static final int WINDOW = 1 << 18;
        private byte[] win = new byte[WINDOW];
        private long winStart = 0;
        private int winLen = 0;

        private void refill(long off, int need) throws IOException {
            int size = Math.max(WINDOW, need);
            if (win.length < size) {
                win = new byte[size];
            }
            raf.seek(off);
            int got = 0;
            while (got < size) {
                int r = raf.read(win, got, size - got);
                if (r < 0) {
                    break;
                }
                got += r;
            }
            if (got < need) {
                throw new IOException("Temporary row file is shorter than expected.");
            }
            winStart = off;
            winLen = got;
        }

        private static int intAt(byte[] b, int p) {
            return ((b[p] & 0xFF) << 24) | ((b[p + 1] & 0xFF) << 16) | ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
        }

        String[] get(int rowIdx) throws IOException {
            long off = offsets[rowIdx];
            if (off < winStart || off + 4 > winStart + winLen) {
                refill(off, 4);
            }
            int at = (int) (off - winStart);
            int len = ((win[at] & 0xFF) << 24) | ((win[at + 1] & 0xFF) << 16) | ((win[at + 2] & 0xFF) << 8) | (win[at + 3] & 0xFF);
            if (at + 4 + len > winLen) {
                refill(off, 4 + len);
                at = 0;
            }
            int p = at + 4;
            int n = intAt(win, p);
            p += 4;
            String[] cells = new String[n];
            for (int i = 0; i < n; i++) {
                int l = intAt(win, p);
                p += 4;
                if (l >= 0) {
                    cells[i] = new String(win, p, l, StandardCharsets.UTF_8);
                    p += l;
                }
            }
            return cells;
        }

        @Override
        public void close() throws IOException {
            try {
                if (out != null) {
                    out.close();
                }
            } finally {
                try {
                    if (raf != null) {
                        raf.close();
                    }
                } finally {
                    tmp.delete(file);
                }
            }
        }
    }


