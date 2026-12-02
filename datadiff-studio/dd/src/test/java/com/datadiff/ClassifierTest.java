package com.datadiff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.datadiff.engine.MismatchClassifier;
import com.datadiff.engine.MismatchClassifier.Note;
import org.junit.jupiter.api.Test;

class ClassifierTest {
    private static String label(String s, String t) {
        Note n = MismatchClassifier.classify(s, t);
        return n == null ? null : n.label;
    }

    @Test
    void labelsMatchTheOriginalReport() {
        assertEquals("Case Mismatch", label("abc", "ABC"));
        assertEquals("Special / Hidden Character Mismatch", label("ab\u200Bc", "abc"));
        assertEquals("Whitespace Mismatch", label("a b", "a  b"));
        assertEquals("Case & Whitespace Mismatch", label("A b", "a  B"));
        assertEquals("Null / Blank Mismatch", label("NULL", ""));
        assertEquals("Boolean Representation Mismatch", label("Y", "true"));
        assertEquals("Date Format Mismatch", label("2024-03-05", "05/03/2024"));
        assertEquals("Date Format Mismatch", label("05-Mar-2024", "2024-03-05"));
        assertEquals("Currency / Unit Mismatch", label("$1,200", "1200"));
        assertEquals("Currency / Unit Mismatch", label("5 kg", "5"));
        assertEquals("Scientific Notation Mismatch", label("1.2E3", "1200"));
        assertEquals("Numeric Format Mismatch", label("120.5", "120.50"));
        assertEquals("Numeric Format Mismatch", label("007", "7"));
        assertEquals("Numeric Precision Mismatch", label("1.234", "1.23"));
        assertEquals("Numeric Value Mismatch \u0394 +2.5", label("10", "12.5"));
        assertEquals("Numeric Value Mismatch \u0394 -3", label("10", "7"));
        assertEquals("Word Sequence Mismatch", label("John Smith", "Smith John"));
        assertEquals("Punctuation Mismatch", label("O'Brien", "OBrien"));
        assertEquals("Text Truncation Mismatch", label("Internation", "International"));
        assertEquals("Additional / Missing Text", label("Smith", "John Smith"));
        assertEquals("Single-Character Mismatch (position 3)", label("abcd", "abxd"));
        assertNull(label("abcd", "wxyz"));
        assertNull(MismatchClassifier.classify(null, "x"));
    }
}
