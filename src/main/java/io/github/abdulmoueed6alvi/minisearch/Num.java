package io.github.abdulmoueed6alvi.minisearch;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** Numbers as JavaScript sees them. */
final class Num {
    static final long MAX_SAFE = 9007199254740991L;

    private Num() {
    }

    /** Number.prototype.toString for a double. */
    static String format(double v) {
        if (Double.isNaN(v)) {
            return "NaN";
        }
        if (Double.isInfinite(v)) {
            return v > 0 ? "Infinity" : "-Infinity";
        }
        if (v == 0) {
            return "0";
        }
        String sign = v < 0 ? "-" : "";
        double abs = Math.abs(v);
        BigDecimal exact = new BigDecimal(abs);
        BigDecimal shortest = exact;
        for (int p = 1; p <= 17; p++) {
            BigDecimal r = exact.round(new MathContext(p, RoundingMode.HALF_EVEN));
            if (r.doubleValue() == abs) {
                shortest = r;
                break;
            }
        }
        String digits = shortest.unscaledValue().toString();
        int scale = shortest.scale();
        int stripped = digits.length();
        while (stripped > 1 && digits.charAt(stripped - 1) == '0') {
            stripped--;
        }
        scale -= digits.length() - stripped;
        digits = digits.substring(0, stripped);
        int k = digits.length();
        int n = k - scale; // decimal point position
        String body;
        if (k <= n && n <= 21) {
            body = digits + "0".repeat(n - k);
        } else if (n > 0 && n <= 21) {
            body = digits.substring(0, n) + "." + digits.substring(n);
        } else if (n > -6 && n <= 0) {
            body = "0." + "0".repeat(-n) + digits;
        } else {
            int e = n - 1;
            String es = e < 0 ? "-" + (-e) : "+" + e;
            body = k == 1 ? digits + "e" + es : digits.charAt(0) + "." + digits.substring(1) + "e" + es;
        }
        return sign + body;
    }

    /** A Java number as JavaScript's String(n). */
    static String format(Number n) {
        if (n instanceof Float) {
            // a float is meant as its shortest decimal (0.1f is 0.1, not 0.10000000149011612)
            float f = n.floatValue();
            return Float.isNaN(f) || Float.isInfinite(f) ? format(n.doubleValue()) : format(Double.parseDouble(Float.toString(f)));
        }
        if (n instanceof Integer || n instanceof Short || n instanceof Byte
            || ((n instanceof Long) && Math.abs(n.longValue()) <= MAX_SAFE)) {
            return Long.toString(n.longValue());
        }
        return format(n.doubleValue());
    }

    /** The JSON number as Java reads it: Integer, Long within the safe range, or Double. */
    static Number fromJson(String text) {
        if (text.equals("-0")) {
            return -0.0;
        }
        if (text.indexOf('.') < 0 && text.indexOf('e') < 0 && text.indexOf('E') < 0) {
            String digits = text.startsWith("-") ? text.substring(1) : text;
            if (digits.length() <= 16) {
                long v = Long.parseLong(text);
                if (Math.abs(v) <= MAX_SAFE) {
                    return v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE ? (Number) (int) v : (Number) v;
                }
            }
        }
        return Double.parseDouble(text);
    }

    /** A number as the plainest Java type: Integer, Long or Double. */
    static Number normalize(double d) {
        if (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) <= MAX_SAFE && !(d == 0 && 1 / d < 0)) {
            long v = (long) d;
            return v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE ? (Number) (int) v : (Number) v;
        }
        return d;
    }
}
