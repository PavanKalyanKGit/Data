package com.datadiff.engine;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

/**
 * Value normalization and key building. The bodies of normalize / rowKey / recordKey / IgnoredSet and the
 * numeric fast paths are copied unchanged from DBComparisonViaCSVFilesCommand_Test.
 */
public final class Normalizer {
    private Normalizer() {
    }

    public static final class IgnoredSet extends HashSet<String> {
        private static final long serialVersionUID = 1L;
        int maxLen;
        private final boolean[] first = new boolean[128]; // first characters (lower case, ASCII) of the ignored values
        private boolean otherFirst; // an ignored value starts with a non-ASCII character

        @Override
        public boolean add(String s) {
            maxLen = Math.max(maxLen, s.length());
            char c = s.charAt(0);
            if (c < 128) {
                first[c] = true;
            } else {
                otherFirst = true;
            }
            return super.add(s);
        }

        // false only when v can not be one of the ignored values (so no lower-case copy is needed to find out)
        boolean mayMatch(String v) {
            if (v.length() > maxLen) {
                return false;
            }
            char c = v.charAt(0);
            if (c >= 128 || otherFirst || c == 'I' || c == 'i') {
                return true; // let the exact check decide (the lower case of these depends on the language)
            }
            return first[c >= 'A' && c <= 'Z' ? c + 32 : c];
        }
    }

    public static Set<String> buildIgnored(Iterable<String> ignoredValues) {
        Set<String> normalized = new IgnoredSet();
        if (ignoredValues != null) {
            for (String v : ignoredValues) {
                if (v != null) {
                    String trimmed = v.trim();
                    if (!trimmed.isEmpty()) {
                        normalized.add(trimmed.toLowerCase());
                    }
                }
            }
        }
        return normalized;
    }


    public static String rowKey(String[] row, boolean ignoreCase, Set<String> ignored) {
        StringBuilder key = new StringBuilder(row.length * 12 + 16);
        for (String col : row) {
            String val = normalize(col, ignoreCase, ignored);
            key.append(val.length()).append(':').append(val);
        }
        return key.toString();
    }

    // Key Match: only the first column, normalized
    public static String recordKey(String[] row, boolean keyOnly, boolean ignoreCase, Set<String> ignored) {
        if (!keyOnly) {
            return rowKey(row, ignoreCase, ignored);
        }
        String val = normalize(row.length > 0 ? row[0] : null, ignoreCase, ignored);
        return val.length() + ":" + val;
    }


    private static final int NUM_NO = 0; // can never be read by new BigDecimal(String)
    private static final int NUM_PLAIN = 1; // plain whole number without leading zeros, it is already in its normal form
    private static final int NUM_MAYBE = 2; // let BigDecimal decide

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean hasNonAscii(String v) {
        for (int i = 0; i < v.length(); i++) {
            if (v.charAt(i) > 127) {
                return true;
            }
        }
        return false;
    }

    // The normal form of a plain decimal number (optional "-", digits, optionally "." and digits), the same text that
    // new BigDecimal(v).stripTrailingZeros().toPlainString() gives (zero is "0"), without creating a BigDecimal.
    // Returns null for anything else (exponent, "+", ".5", "5.", other characters): BigDecimal decides those.
    private static String plainDecimal(String v) {
        int n = v.length();
        int i = 0;
        boolean neg = v.charAt(0) == '-';
        if (neg) {
            i = 1;
        }
        int intStart = i;
        while (i < n && isAsciiDigit(v.charAt(i))) {
            i++;
        }
        int intEnd = i;
        if (intEnd == intStart) {
            return null;
        }
        int fracStart = n;
        if (i < n) {
            if (v.charAt(i) != '.') {
                return null;
            }
            i++;
            fracStart = i;
            while (i < n && isAsciiDigit(v.charAt(i))) {
                i++;
            }
            if (i != n || fracStart == n) {
                return null;
            }
        }
        int fracEnd = n;
        while (fracEnd > fracStart && v.charAt(fracEnd - 1) == '0') {
            fracEnd--;
        }
        int intFrom = intStart;
        while (intFrom < intEnd - 1 && v.charAt(intFrom) == '0') {
            intFrom++;
        }
        boolean zero = v.charAt(intFrom) == '0' && intFrom == intEnd - 1 && fracEnd == fracStart;
        if (zero) {
            return "0";
        }
        if (intFrom == intStart && fracEnd == n) {
            return v; // already in the normal form
        }
        StringBuilder sb = new StringBuilder(n);
        if (neg) {
            sb.append('-');
        }
        sb.append(v, intFrom, intEnd);
        if (fracEnd > fracStart) {
            sb.append('.').append(v, fracStart, fracEnd);
        }
        return sb.toString();
    }

    // Quick check before using BigDecimal, so we avoid try/catch for normal text (not numbers)
    private static int numericKind(String v) {
        int n = v.length();
        int i = 0;
        char c0 = v.charAt(0);
        boolean signed = c0 == '+' || c0 == '-';
        if (signed) {
            i = 1;
        }
        int intStart = i;
        while (i < n && isAsciiDigit(v.charAt(i))) {
            i++;
        }
        int intDigits = i - intStart;
        if (i == n) {
            if (intDigits == 0) {
                return hasNonAscii(v) ? NUM_MAYBE : NUM_NO;
            }
            if (!signed && (c0 != '0' || n == 1)) {
                return NUM_PLAIN;
            }
            return NUM_MAYBE;
        }
        int fracDigits = 0;
        if (v.charAt(i) == '.') {
            i++;
            int fs = i;
            while (i < n && isAsciiDigit(v.charAt(i))) {
                i++;
            }
            fracDigits = i - fs;
        }
        if (intDigits + fracDigits == 0) {
            return hasNonAscii(v) ? NUM_MAYBE : NUM_NO;
        }
        if (i < n && (v.charAt(i) == 'e' || v.charAt(i) == 'E')) {
            i++;
            if (i < n && (v.charAt(i) == '+' || v.charAt(i) == '-')) {
                i++;
            }
            int es = i;
            while (i < n && isAsciiDigit(v.charAt(i))) {
                i++;
            }
            if (i == es) {
                return hasNonAscii(v) ? NUM_MAYBE : NUM_NO;
            }
        }
        if (i != n) {
            return hasNonAscii(v) ? NUM_MAYBE : NUM_NO;
        }
        return NUM_MAYBE;
    }

    public static String normalize(String value, boolean ignoreCase, Set<String> normalizedIgnoredValues) {
        if (value == null)
            return "";

        String v = value.trim();
        if (v.isEmpty())
            return "";

        if (!normalizedIgnoredValues.isEmpty()
                && (!(normalizedIgnoredValues instanceof IgnoredSet) || ((IgnoredSet) normalizedIgnoredValues).mayMatch(v))
                && normalizedIgnoredValues.contains(v.toLowerCase())) {
            return "";
        }

        int kind = numericKind(v);
        if (kind == NUM_PLAIN) {
            return v; // e.g. "1200" gives "1200" again after stripTrailingZeros().toPlainString()
        }
        if (kind == NUM_MAYBE) {
            String quick = plainDecimal(v);
            if (quick != null) {
                return quick;
            }
            try {
                BigDecimal bd = new BigDecimal(v).stripTrailingZeros();
                return bd.compareTo(BigDecimal.ZERO) == 0 ? "0" : bd.toPlainString();
            } catch (Exception ignored) {
                // Not a number (for example the exponent is too big)
            }
        }
        return ignoreCase ? v.toLowerCase() : v;
    }

    public static boolean headersMatch(String[] h1, String[] h2) {
        if (h1.length != h2.length) {
            return false;
        }
        for (int i = 0; i < h1.length; i++) {
            String a = h1[i] == null ? "" : h1[i].trim();
            String b = h2[i] == null ? "" : h2[i].trim();
            if (!a.equalsIgnoreCase(b)) {
                return false;
            }
        }
        return true;
    }

    /** Header name of column j: source header, target header, or "A / B" when they differ. */
    public static String columnName(String[] h1, String[] h2, int j) {
        String a = h1 != null && j < h1.length && h1[j] != null && !h1[j].trim().isEmpty() ? h1[j].trim() : null;
        String b = h2 != null && j < h2.length && h2[j] != null && !h2[j].trim().isEmpty() ? h2[j].trim() : null;
        if (a != null && b != null) {
            return a.equalsIgnoreCase(b) ? a : a + " / " + b;
        }
        if (a != null) {
            return a;
        }
        if (b != null) {
            return b;
        }
        return "Column " + (j + 1);
    }

    public static String headerName(String[] header, int j) {
        return header != null && j < header.length && header[j] != null && !header[j].trim().isEmpty()
                ? header[j].trim()
                : "Column " + (j + 1);
    }
}
