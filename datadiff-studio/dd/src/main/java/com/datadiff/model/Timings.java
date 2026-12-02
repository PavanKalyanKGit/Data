package com.datadiff.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** Step timings of one run in nanoseconds (parsing, indexing, matching, result generation, total). */
public final class Timings {
    private final Map<String, Long> nanos = new LinkedHashMap<>();

    public synchronized void add(String step, long n) {
        nanos.merge(step, n, Long::sum);
    }

    public synchronized void put(String step, long n) {
        nanos.put(step, n);
    }

    public synchronized Map<String, Long> asMap() {
        return new LinkedHashMap<>(nanos);
    }

    public synchronized String text() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Long> e : nanos.entrySet()) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(e.getKey()).append('=').append(e.getValue() / 1_000_000L).append(" ms");
        }
        return sb.toString();
    }
}
