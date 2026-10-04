package com.ccs.statisticstudio.parser;

import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stata display formats: {@code %9.2f}, {@code %-9.0g}, {@code %12.4e}, {@code %8.0gc}
 * and the string form {@code %-15s}.
 *
 * <p>The pieces Stata borrows from C behave the same way here, with two deliberate
 * differences that matter in practice:
 *
 * <ul>
 *   <li>{@code g} is Stata's "general" format, which prefers a plain decimal rendering
 *       and only falls back to exponential notation when the value will not fit in the
 *       requested width — C's {@code %g} switches on the exponent instead;</li>
 *   <li>the trailing {@code c} modifier inserts thousands separators.</li>
 * </ul>
 */
public final class StatFormat {

    private static final Pattern FORMAT = Pattern.compile(
            "^%(-)?(0)?(\\d+)?(?:\\.(\\d+))?([fgesx])(c)?$", Pattern.CASE_INSENSITIVE);

    private StatFormat() {
    }

    /** True when {@code fmt} is a display format this class understands. */
    public static boolean isValid(String fmt) {
        if (fmt == null) return false;
        return StatDate.isDateFormat(fmt) || FORMAT.matcher(fmt.trim()).matches();
    }

    /** True when {@code fmt} formats text rather than numbers. */
    public static boolean isStringFormat(String fmt) {
        if (fmt == null) return false;
        String f = fmt.trim().toLowerCase(Locale.US);
        return f.endsWith("s");
    }

    /**
     * Renders {@code value} according to {@code fmt}, padded to the format's width.
     * An unparseable format falls back to {@code %9.0g}, which is what Stata assigns to
     * a numeric variable that has never been given one.
     */
    public static String apply(String fmt, double value) {
        // A date format is handled by the calendar rather than by the numeric machinery
        // below, which would print 22000 where the user asked for 03mar2020.
        if (StatDate.isDateFormat(fmt)) {
            return StatDate.format(fmt, value);
        }
        Matcher m = (fmt == null) ? null : FORMAT.matcher(fmt.trim());
        if (m == null || !m.matches()) {
            return apply("%9.0g", value);
        }

        boolean leftAlign = m.group(1) != null;
        boolean zeroPad = m.group(2) != null;
        int width = (m.group(3) != null) ? Integer.parseInt(m.group(3)) : 9;
        Integer precision = (m.group(4) != null) ? Integer.parseInt(m.group(4)) : null;
        char kind = Character.toLowerCase(m.group(5).charAt(0));
        boolean commas = m.group(6) != null;

        if (kind == 's') {
            return pad(StatMissingValue.isMissing(value)
                    ? StatMissingValue.format(value) : trimNumber(value), width, leftAlign, false);
        }

        if (StatMissingValue.isMissing(value)) {
            return pad(StatMissingValue.format(value), width, leftAlign, false);
        }

        String body;
        switch (kind) {
            case 'f':
                body = String.format(Locale.US, "%." + (precision != null ? precision : 2) + "f", value);
                break;
            case 'e':
                body = String.format(Locale.US, "%." + (precision != null ? precision : 6) + "e", value);
                break;
            case 'x':
                body = Long.toHexString(Math.round(value));
                break;
            case 'g':
            default:
                body = general(value, width, precision);
                break;
        }

        if (commas) body = insertThousands(body);
        return pad(body, width, leftAlign, zeroPad);
    }

    /** Renders text according to a string format such as {@code %-15s}. */
    public static String applyString(String fmt, String value) {
        String v = (value != null) ? value : "";
        Matcher m = (fmt == null) ? null : FORMAT.matcher(fmt.trim());
        if (m == null || !m.matches()) return v;
        boolean leftAlign = m.group(1) != null;
        int width = (m.group(3) != null) ? Integer.parseInt(m.group(3)) : v.length();
        // Stata truncates a value that exceeds the format width rather than widening it.
        if (v.length() > width) v = v.substring(0, width);
        return pad(v, width, leftAlign, false);
    }

    /**
     * Stata's general format: as many significant digits as fit in {@code width},
     * without a trailing run of zeros, falling back to exponential notation only when
     * the plain rendering would not fit.
     */
    private static String general(double value, int width, Integer precision) {
        int significant = (precision != null && precision > 0) ? precision : Math.max(1, width - 2);
        if (value == 0.0) return "0";

        double abs = Math.abs(value);
        int exponent = (int) Math.floor(Math.log10(abs));

        // A plain decimal rendering is preferred whenever it fits the requested width.
        if (exponent >= -4 && exponent < significant) {
            int decimals = Math.max(0, significant - 1 - exponent);
            String plain = String.format(Locale.US, "%." + decimals + "f", value);
            plain = stripTrailingZeros(plain);
            if (plain.length() <= Math.max(width, 1)) return plain;
        }

        String sci = String.format(Locale.US, "%." + Math.max(0, significant - 1) + "e", value);
        return compactExponent(stripTrailingZerosBeforeExponent(sci));
    }

    private static String stripTrailingZeros(String s) {
        if (s.indexOf('.') < 0) return s;
        s = s.replaceAll("0+$", "");
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String stripTrailingZerosBeforeExponent(String s) {
        int e = s.indexOf('e');
        if (e < 0) return stripTrailingZeros(s);
        return stripTrailingZeros(s.substring(0, e)) + s.substring(e);
    }

    /** Stata prints {@code 1.5e+09}, not Java's {@code 1.5e+9}: the exponent keeps two digits. */
    private static String compactExponent(String s) {
        int e = s.indexOf('e');
        if (e < 0) return s;
        String mantissa = s.substring(0, e);
        String exp = s.substring(e + 1);
        char sign = '+';
        if (exp.startsWith("+") || exp.startsWith("-")) {
            sign = exp.charAt(0);
            exp = exp.substring(1);
        }
        while (exp.length() > 2 && exp.charAt(0) == '0') exp = exp.substring(1);
        while (exp.length() < 2) exp = "0" + exp;
        return mantissa + "e" + sign + exp;
    }

    private static String insertThousands(String body) {
        int dot = body.indexOf('.');
        String intPart = (dot < 0) ? body : body.substring(0, dot);
        String rest = (dot < 0) ? "" : body.substring(dot);
        String sign = "";
        if (intPart.startsWith("-") || intPart.startsWith("+")) {
            sign = intPart.substring(0, 1);
            intPart = intPart.substring(1);
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (int i = intPart.length() - 1; i >= 0; i--) {
            sb.append(intPart.charAt(i));
            if (++count % 3 == 0 && i > 0) sb.append(',');
        }
        return sign + sb.reverse() + rest;
    }

    private static String pad(String s, int width, boolean leftAlign, boolean zeroPad) {
        if (s.length() >= width) return s;
        StringBuilder sb = new StringBuilder();
        int fill = width - s.length();
        if (leftAlign) {
            sb.append(s);
            for (int i = 0; i < fill; i++) sb.append(' ');
            return sb.toString();
        }
        if (zeroPad && !s.isEmpty() && (Character.isDigit(s.charAt(0)) || s.charAt(0) == '-')) {
            String sign = s.startsWith("-") ? "-" : "";
            String digits = sign.isEmpty() ? s : s.substring(1);
            for (int i = 0; i < fill; i++) sb.append('0');
            return sign + sb + digits;
        }
        for (int i = 0; i < fill; i++) sb.append(' ');
        return sb + s;
    }

    /** Shortest faithful rendering of a number, used when no format applies. */
    public static String trimNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) {
            return String.valueOf((long) Math.rint(v));
        }
        return stripTrailingZeros(String.format(Locale.US, "%.6f", v));
    }
}
