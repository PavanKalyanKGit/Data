package com.datadiff.engine;

import java.util.Arrays;

final class PosList {
        int first;
        int[] rest;
        int n; // positions stored
        int total; // all occurrences
        int own; // how many were already used while reading
        PosList link; // the entry of the same key on the other side (set before the second pass), null if it is missing there

        void add(int p) {
            if (n == 0) {
                first = p;
            } else if (rest == null) {
                rest = new int[2];
                rest[0] = p;
            } else {
                if (n - 1 == rest.length) {
                    rest = Arrays.copyOf(rest, rest.length * 2);
                }
                rest[n - 1] = p;
            }
            n++;
        }

        int get(int i) {
            return i == 0 ? first : rest[i - 1];
        }
    }
