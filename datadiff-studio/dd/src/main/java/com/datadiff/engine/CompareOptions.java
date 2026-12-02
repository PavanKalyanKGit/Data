package com.datadiff.engine;

import java.util.ArrayList;
import java.util.List;

/** All options of the original command, minus the HTML/timeout settings. */
public final class CompareOptions {
    public static final String MODE_FULL_ROW = "Full Row Match";
    public static final String MODE_KEY = "Key Match (First Column)";

    public enum Direction {
        SOURCE_TO_TARGET("Source to Target"), TARGET_TO_SOURCE("Target to Source"), BOTH("Both (Source \u21C4 Target)");

        private final String label;

        Direction(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean srcToTgt() {
            return this != TARGET_TO_SOURCE;
        }

        public boolean tgtToSrc() {
            return this != SOURCE_TO_TARGET;
        }
    }

    public String sourcePath;
    public String targetPath;
    public boolean keyMode;               // false = Full Row Match
    public Direction direction = Direction.SOURCE_TO_TARGET;
    public boolean ignoreDuplicates;      // true = "Ignore Duplicates", false = "Compare Duplicates"
    public boolean ignoreCase;            // "Equal Ignore Case"
    public boolean validateHeader;        // header mode "Including"
    public List<String> ignoredValues = new ArrayList<>();

    public String modeLabel() {
        return keyMode ? MODE_KEY : MODE_FULL_ROW;
    }

    public String ignoredDescription() {
        List<String> parts = new ArrayList<>();
        for (String v : ignoredValues) {
            if (v != null && !v.trim().isEmpty()) {
                parts.add(v.trim());
            }
        }
        return parts.isEmpty() ? "None" : String.join(", ", parts);
    }

    /** Parses "Null, Blank" style text. */
    public static List<String> parseIgnored(String text) {
        List<String> out = new ArrayList<>();
        if (text != null) {
            for (String p : text.split(",")) {
                if (!p.trim().isEmpty()) {
                    out.add(p.trim());
                }
            }
        }
        return out;
    }
}
