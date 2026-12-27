package io.github.abdulmoueed6alvi.minisearch;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Text handling as JavaScript does it: MiniSearch's tokenizer, toLowerCase and toString. */
final class Text {
    private Text() {
    }

    /** text.split(/[\n\r\p{Z}\p{P}]+/u): MiniSearch's default tokenizer. */
    static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        int start = 0;
        int i = 0;
        int n = text.length();
        while (i < n) {
            int cp = text.codePointAt(i);
            int width = Character.charCount(cp);
            if (Character.isSurrogate(text.charAt(i)) && width == 1) {
                cp = -1; // a lone surrogate is never a separator
            }
            if (cp >= 0 && in(UnicodeData.SEPARATORS, cp)) {
                tokens.add(text.substring(start, i));
                int j = i + width;
                while (j < n) {
                    int next = text.codePointAt(j);
                    if (Character.isSurrogate(text.charAt(j)) && Character.charCount(next) == 1) {
                        break;
                    }
                    if (!in(UnicodeData.SEPARATORS, next)) {
                        break;
                    }
                    j += Character.charCount(next);
                }
                i = j;
                start = j;
            } else {
                i += width;
            }
        }
        tokens.add(text.substring(start));
        return tokens;
    }

    /** String.prototype.toLowerCase, with the Unicode data of Node.js (see {@link UnicodeData}). */
    static String toLowerCase(String text) {
        StringBuilder out = null;
        int n = text.length();
        for (int i = 0; i < n; ) {
            int cp = text.codePointAt(i);
            int width = Character.charCount(cp);
            String replacement = null;
            if (cp == 0x130) {
                replacement = "i\u0307";
            } else if (cp == 0x3A3) {
                replacement = isFinalSigma(text, i) ? "\u03C2" : "\u03C3";
            } else {
                int lower = lowerCodePoint(cp);
                if (lower != cp) {
                    replacement = new String(Character.toChars(lower));
                }
            }
            if (replacement != null && out == null) {
                out = new StringBuilder(n);
                out.append(text, 0, i);
            }
            if (out != null) {
                if (replacement != null) {
                    out.append(replacement);
                } else {
                    out.append(text, i, i + width);
                }
            }
            i += width;
        }
        return out == null ? text : out.toString();
    }

    static int lowerCodePoint(int cp) {
        int[] runs = UnicodeData.LOWERCASE;
        int lo = 0;
        int hi = runs.length / 4 - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int first = runs[mid * 4];
            int last = runs[mid * 4 + 1];
            if (cp < first) {
                hi = mid - 1;
            } else if (cp > last) {
                lo = mid + 1;
            } else {
                int step = runs[mid * 4 + 2];
                return (cp - first) % step == 0 ? cp + runs[mid * 4 + 3] : cp;
            }
        }
        return cp;
    }

    // Final_Sigma as ICU checks it: a cased letter before (skipping case-ignorable
    // characters) and none after.
    private static boolean isFinalSigma(String text, int index) {
        int i = index;
        boolean casedBefore = false;
        while (i > 0) {
            int cp = text.codePointBefore(i);
            i -= Character.charCount(cp);
            if (in(UnicodeData.CASE_IGNORABLE, cp)) {
                continue;
            }
            casedBefore = in(UnicodeData.CASED, cp);
            break;
        }
        if (!casedBefore) {
            return false;
        }
        int j = index + 1;
        while (j < text.length()) {
            int cp = text.codePointAt(j);
            j += Character.charCount(cp);
            if (in(UnicodeData.CASE_IGNORABLE, cp)) {
                continue;
            }
            return !in(UnicodeData.CASED, cp);
        }
        return true;
    }

    static boolean in(int[] ranges, int cp) {
        int lo = 0;
        int hi = ranges.length / 2 - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (cp < ranges[mid * 2]) {
                hi = mid - 1;
            } else if (cp > ranges[mid * 2 + 1]) {
                lo = mid + 1;
            } else {
                return true;
            }
        }
        return false;
    }

    /** value.toString() as JavaScript writes it, for the default stringifyField. */
    static String jsString(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof String) {
            return (String) value;
        }
        if (value instanceof Character || value instanceof Boolean || value instanceof java.math.BigInteger) {
            return value.toString();
        }
        if (value instanceof Number) {
            return Num.format((Number) value);
        }
        if (value instanceof Enum) {
            return ((Enum<?>) value).name();
        }
        if (value instanceof Collection || value.getClass().isArray()) {
            StringBuilder out = new StringBuilder();
            boolean first = true;
            for (Object item : items(value)) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(jsString(item));
            }
            return out.toString();
        }
        if (value instanceof Map) {
            return "[object Object]";
        }
        return value.toString();
    }

    static List<Object> items(Object listOrArray) {
        List<Object> out = new ArrayList<>();
        if (listOrArray instanceof Collection) {
            out.addAll((Collection<?>) listOrArray);
        } else {
            int n = Array.getLength(listOrArray);
            for (int i = 0; i < n; i++) {
                out.add(Array.get(listOrArray, i));
            }
        }
        return out;
    }
}
