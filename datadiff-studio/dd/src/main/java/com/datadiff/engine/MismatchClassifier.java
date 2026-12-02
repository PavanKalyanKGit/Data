package com.datadiff.engine;

import com.datadiff.model.RecordView;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Descriptive mismatch classification, a port of the report's dnote() function (same checks, same order, same
 * labels and tooltips). Display only: it never changes PASS / FAIL.
 */
public final class MismatchClassifier {
    private MismatchClassifier() {
    }

    /** Colour class: c = case, s = whitespace, b = both, o = other (all drawn in the same magenta tag, as originally). */
    public static final class Note {
        public final String label;
        public final String cls;
        public final String tip;

        Note(String label, String cls, String tip) {
            this.label = label;
            this.cls = cls;
            this.tip = tip;
        }
    }

    // JS \s
    private static final String JS_WS = "\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF";
    private static final Pattern WS = Pattern.compile("[" + JS_WS + "]+");
    private static final Pattern HIDDEN = Pattern.compile("[\\u00A0\\u200B-\\u200D\\u2060\\u00AD\\uFEFF\\t\\r\\n]");
    private static final Pattern NUM = Pattern.compile("^[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?\\z");
    private static final Pattern DECS = Pattern.compile("\\.(\\d+)");
    private static final Pattern EXP_TAIL = Pattern.compile("[eE].*$", Pattern.DOTALL);
    private static final Pattern SYM = Pattern.compile("[$\u20AC\u00A3\u00A5\u20B9]");
    private static final Pattern UNIT = Pattern.compile(
            "[" + JS_WS + "]*(USD|EUR|GBP|INR|JPY|CAD|AUD|%|kg|km|cm|mm|lbs?|pcs|units?)[" + JS_WS + "]*\\z",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WORD_SPLIT = Pattern.compile("[" + JS_WS + ",;|/\\-]+");
    private static final Pattern NOT_ALNUM = Pattern.compile("[^\\p{L}\\p{N}]");
    private static final Pattern D_YMD = Pattern.compile("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(.*)\\z");
    private static final Pattern D_DMY = Pattern.compile("^(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})(.*)\\z");
    private static final Pattern D_DMON = Pattern.compile("^(\\d{1,2})[- ]([A-Za-z]{3})[a-z]*[- ,]+(\\d{4})(.*)\\z");
    private static final Pattern D_MOND = Pattern.compile("^([A-Za-z]{3})[a-z]*\\.? (\\d{1,2}),? (\\d{4})(.*)\\z");
    private static final List<String> MON = Arrays.asList("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug",
            "sep", "oct", "nov", "dec");

    /** JavaScript String.prototype.trim(). */
    static String jsTrim(String s) {
        int a = 0;
        int b = s.length();
        while (a < b && isJsWs(s.charAt(a))) {
            a++;
        }
        while (b > a && isJsWs(s.charAt(b - 1))) {
            b--;
        }
        return s.substring(a, b);
    }

    private static boolean isJsWs(char c) {
        return c == ' ' || (c >= 9 && c <= 13) || c == 0xA0 || c == 0x1680 || (c >= 0x2000 && c <= 0x200A)
                || c == 0x2028 || c == 0x2029 || c == 0x202F || c == 0x205F || c == 0x3000 || c == 0xFEFF;
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    private static String hidc(String x) {
        return HIDDEN.matcher(x).replaceAll("");
    }

    private static Double numv(String x) {
        String c = jsTrim(x).replace(",", "");
        return NUM.matcher(c).find() ? Double.valueOf(Double.parseDouble(c)) : null;
    }

    private static int decs(String x) {
        Matcher m = DECS.matcher(EXP_TAIL.matcher(x).replaceAll(""));
        return m.find() ? m.group(1).length() : 0;
    }

    private static String symc(String x) {
        String t = SYM.matcher(jsTrim(x)).replaceAll("");
        t = UNIT.matcher(t).replaceAll("");
        return jsTrim(t);
    }

    private static int boolv(String x) {
        String t = lower(jsTrim(x));
        switch (t) {
            case "y": case "yes": case "true": case "t": case "1":
                return 1;
            case "n": case "no": case "false": case "f": case "0":
                return 0;
            default:
                return -1;
        }
    }

    private static List<String> dkeys(String in) {
        List<String> ks = new ArrayList<>();
        String x = jsTrim(in);
        Matcher m = D_YMD.matcher(x);
        if (m.find()) {
            if (Integer.parseInt(m.group(2)) <= 12 && Integer.parseInt(m.group(3)) <= 31) {
                ks.add(Integer.parseInt(m.group(1)) + "-" + Integer.parseInt(m.group(2)) + "-"
                        + Integer.parseInt(m.group(3)) + "|" + jsTrim(m.group(4)).replaceFirst("^T", ""));
            }
            return ks;
        }
        m = D_DMY.matcher(x);
        if (m.find()) {
            int p1 = Integer.parseInt(m.group(1));
            int p2 = Integer.parseInt(m.group(2));
            String tail = jsTrim(m.group(4));
            if (p2 <= 12 && p1 <= 31) {
                ks.add(m.group(3) + "-" + p2 + "-" + p1 + "|" + tail);
            }
            if (p1 <= 12 && p2 <= 31) {
                ks.add(m.group(3) + "-" + p1 + "-" + p2 + "|" + tail);
            }
            return ks;
        }
        m = D_DMON.matcher(x);
        if (m.find()) {
            int mi = MON.indexOf(lower(m.group(2)));
            if (mi >= 0) {
                ks.add(m.group(3) + "-" + (mi + 1) + "-" + Integer.parseInt(m.group(1)) + "|" + jsTrim(m.group(4)));
            }
            return ks;
        }
        m = D_MOND.matcher(x);
        if (m.find()) {
            int mi = MON.indexOf(lower(m.group(1)));
            if (mi >= 0) {
                ks.add(m.group(3) + "-" + (mi + 1) + "-" + Integer.parseInt(m.group(2)) + "|" + jsTrim(m.group(4)));
            }
        }
        return ks;
    }

    private static boolean sameDate(String s, String t) {
        List<String> a = dkeys(s);
        List<String> b = dkeys(t);
        for (String k : a) {
            if (b.contains(k)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> words(String x) {
        List<String> out = new ArrayList<>();
        for (String w : WORD_SPLIT.split(lower(x))) {
            if (!w.isEmpty()) {
                out.add(w);
            }
        }
        return out;
    }

    private static String wordKey(String x) {
        List<String> w = words(x);
        java.util.Collections.sort(w);
        return String.join(" ", w);
    }

    /** JS (d).toFixed(6) then parseFloat then default number to string. */
    private static String fmtDelta(double d) {
        BigDecimal bd = new BigDecimal(d).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.signum() == 0 ? "0" : bd.toPlainString();
    }

    /** Returns the note for a changed cell, or null. Mirrors dnote(s, t) of the original report. */
    public static Note classify(String s, String t) {
        if (s == null || t == null) {
            return null;
        }
        if (lower(s).equals(lower(t))) {
            return new Note("Case Mismatch", "c", "Uppercase vs. lowercase: the values are the same except for letter case.");
        }
        if (!hidc(s).equals(s) || !hidc(t).equals(t)) {
            if (hidc(s).equals(hidc(t))) {
                return new Note("Special / Hidden Character Mismatch", "o",
                        "One value has a tab, line break, non-breaking space or zero-width character that the other does not.");
            }
        }
        String a = WS.matcher(s).replaceAll("");
        String b = WS.matcher(t).replaceAll("");
        if (a.equals(b)) {
            return new Note("Whitespace Mismatch", "s", "Leading, trailing or multiple spaces: the values are the same except for spaces.");
        }
        if (lower(a).equals(lower(b))) {
            return new Note("Case & Whitespace Mismatch", "b", "Both letter case and spacing differ; the text is otherwise the same.");
        }
        if (isNullOrBlank(s) && isNullOrBlank(t)) {
            return new Note("Null / Blank Mismatch", "o", "One value is empty (or blank) and the other is NULL.");
        }
        if (boolv(s) >= 0 && boolv(s) == boolv(t)) {
            return new Note("Boolean Representation Mismatch", "o",
                    "Both mean the same true / false value but are written differently (TRUE/FALSE, Y/N, 1/0).");
        }
        if (sameDate(s, t)) {
            return new Note("Date Format Mismatch", "o", "Both are the same date, written in different date formats.");
        }
        String ca = symc(s);
        String cb = symc(t);
        Double na = numv(ca);
        if ((!ca.equals(jsTrim(s)) || !cb.equals(jsTrim(t))) && na != null && na.equals(numv(cb))) {
            return new Note("Currency / Unit Mismatch", "o",
                    "The number is the same; a currency symbol or measurement unit (for example $, USD, %, kg) is added or missing.");
        }
        Double da = numv(s);
        Double db = numv(t);
        if (da != null && db != null) {
            if (da.doubleValue() == db.doubleValue()) {
                boolean es = lower(s).indexOf('e') >= 0;
                boolean et = lower(t).indexOf('e') >= 0;
                return es != et
                        ? new Note("Scientific Notation Mismatch", "o",
                                "The number is the same; one value uses scientific notation (for example 1.2E3 and 1200).")
                        : new Note("Numeric Format Mismatch", "o",
                                "The number is the same; only the format differs (for example 120.5 and 120.50, 007 and 7, 1,200 and 1200).");
            }
            double d = db - da;
            if (Math.abs(d) <= 0.0100001 && decs(s) != decs(t)) {
                return new Note("Numeric Precision Mismatch", "o",
                        "The numbers are almost the same (0.01 or less apart) with a different number of decimals (rounding).");
            }
            String ds = fmtDelta(d);
            boolean positive = !"0".equals(ds) && !ds.startsWith("-");
            return new Note("Numeric Value Mismatch \u0394 " + (positive ? "+" : "") + ds, "o",
                    "The numbers have different values. \u0394 is Target minus Source.");
        }
        if (words(s).size() > 1 && wordKey(s).equals(wordKey(t))
                && !String.join(" ", words(s)).equals(String.join(" ", words(t)))) {
            return new Note("Word Sequence Mismatch", "o", "The same words are used in a different order.");
        }
        String pa = NOT_ALNUM.matcher(s).replaceAll("");
        String pb = NOT_ALNUM.matcher(t).replaceAll("");
        if (!pa.isEmpty() && pa.equals(pb)) {
            return new Note("Punctuation Mismatch", "o", "Commas, hyphens, periods or symbols differ; the text is otherwise the same.");
        }
        String ls = jsTrim(lower(s));
        String lt = jsTrim(lower(t));
        if (!ls.isEmpty() && !lt.isEmpty()) {
            if (lt.indexOf(ls) == 0 || ls.indexOf(lt) == 0) {
                return new Note("Text Truncation Mismatch", "o", "One value is only the beginning of the other: the text is cut off.");
            }
            if (lt.contains(ls) || ls.contains(lt)) {
                return new Note("Additional / Missing Text", "o", "One value contains the other plus extra words or characters.");
            }
        }
        if (s.length() == t.length() && s.length() > 1) {
            int n = 0;
            int p = -1;
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) != t.charAt(i)) {
                    n++;
                    p = i;
                    if (n > 1) {
                        break;
                    }
                }
            }
            if (n == 1) {
                return new Note("Single-Character Mismatch (position " + (p + 1) + ")", "o",
                        "Only one character differs, at position " + (p + 1) + ".");
            }
        }
        return null;
    }

    private static boolean isNullOrBlank(String x) {
        String t = lower(jsTrim(x));
        return t.isEmpty() || t.equals("null");
    }

    /** Text for the "Mismatch" column: the distinct column tags, or the failure reason. */
    public static String summarize(RecordView r, boolean isSource) {
        if (r.status == RecordView.PASS) {
            return "\u2014";
        }
        if (r.status == RecordView.IGNORED) {
            return "Repeated record ignored";
        }
        if (r.diffs.isEmpty()) {
            return r.details;
        }
        Set<String> labels = new LinkedHashSet<>();
        for (String[] d : r.diffs) {
            Note n = classify(d[1], d[2]);
            if (n != null) {
                labels.add(n.label);
            }
        }
        return labels.isEmpty() ? "Column Data Mismatch" : String.join("; ", labels);
    }
}
