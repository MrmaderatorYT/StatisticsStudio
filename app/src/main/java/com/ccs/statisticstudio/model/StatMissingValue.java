package com.ccs.statisticstudio.model;

/**
 * Stata missing-value system.
 *
 * <p>Stata distinguishes the system missing value {@code .} from the 26 extended
 * missing values {@code .a} through {@code .z}. Internally this app stores every
 * numeric cell as a Java {@code double}, so the missing "letter" is carried inside
 * the payload bits of a quiet NaN:
 *
 * <pre>
 *   0x7FF8000000000000  -&gt; .    (system missing, identical to canonical Double.NaN)
 *   0x7FF8000000000001  -&gt; .a
 *   ...
 *   0x7FF800000000001A  -&gt; .z
 * </pre>
 *
 * Any arithmetic on those values collapses to the canonical NaN, which decodes back
 * to plain system missing — exactly the semantics Stata uses for {@code . + 1}.
 */
public final class StatMissingValue {

    /** Number of extended missing codes: {@code .a} .. {@code .z}. */
    public static final int EXTENDED_COUNT = 26;

    private static final long NAN_QUIET = 0x7FF8000000000000L;
    private static final long PAYLOAD_MASK = 0x000FFFFFFFFFFFFFL;

    /** The system missing value {@code .}. Bit-identical to {@link Double#NaN}. */
    public static final double SYSTEM = Double.longBitsToDouble(NAN_QUIET);

    // ---- Storage-type validity bounds as defined by the .dta specification ----
    public static final long BYTE_MAX_VALID = 100L;
    public static final long BYTE_MISSING_BASE = 101L;
    public static final long INT_MAX_VALID = 32740L;
    public static final long INT_MISSING_BASE = 32741L;
    public static final long LONG_MAX_VALID = 2147483620L;
    public static final long LONG_MISSING_BASE = 2147483621L;

    /** 2^127 — the first float bit pattern reserved for missing. */
    public static final int FLOAT_MISSING_BASE_BITS = 0x7F000000;
    /** Bit step between consecutive extended float missing codes. */
    public static final int FLOAT_MISSING_STEP = 0x00000800;

    /** 2^1023 — the first double bit pattern reserved for missing. */
    public static final long DOUBLE_MISSING_BASE_BITS = 0x7FE0000000000000L;
    /** Bit step between consecutive extended double missing codes. */
    public static final long DOUBLE_MISSING_STEP = 0x0000100000000000L;

    private StatMissingValue() {
    }

    /** True when {@code value} is any Stata missing value (system or extended). */
    public static boolean isMissing(double value) {
        return Double.isNaN(value);
    }

    /**
     * Builds a missing value.
     *
     * @param letterIndex -1 (or anything below 0) for system missing {@code .},
     *                    0 for {@code .a}, 25 for {@code .z}
     */
    public static double of(int letterIndex) {
        if (letterIndex < 0 || letterIndex >= EXTENDED_COUNT) {
            return SYSTEM;
        }
        return Double.longBitsToDouble(NAN_QUIET | (long) (letterIndex + 1));
    }

    /** Parses {@code "."}, {@code ".a"} .. {@code ".z"}; returns NaN-free {@code null} equivalent otherwise. */
    public static Double parse(String token) {
        if (token == null) return null;
        String t = token.trim();
        if (t.equals(".")) return SYSTEM;
        if (t.length() == 2 && t.charAt(0) == '.') {
            char c = Character.toLowerCase(t.charAt(1));
            if (c >= 'a' && c <= 'z') {
                return of(c - 'a');
            }
        }
        return null;
    }

    /**
     * Extracts the extended missing letter.
     *
     * @return -1 for system missing (or for a non-missing value), otherwise 0..25 for {@code .a}..{@code .z}
     */
    public static int letterIndexOf(double value) {
        if (!Double.isNaN(value)) return -1;
        long payload = Double.doubleToRawLongBits(value) & PAYLOAD_MASK;
        // Strip the quiet bit, leaving the code we stored.
        long code = payload & 0x0007FFFFFFFFFFFFL;
        if (code >= 1 && code <= EXTENDED_COUNT) {
            return (int) (code - 1);
        }
        return -1;
    }

    /** Renders a missing value the way Stata prints it: {@code .}, {@code .a} .. {@code .z}. */
    public static String format(double value) {
        int idx = letterIndexOf(value);
        if (idx < 0) return ".";
        return "." + (char) ('a' + idx);
    }

    /** Renders any numeric value, using Stata's missing notation when applicable. */
    public static String formatOrNull(double value) {
        return isMissing(value) ? format(value) : null;
    }

    // ---- Decoders used by the .dta readers ----

    /** Decodes a raw {@code byte} storage value, mapping 101..127 onto {@code .}..{@code .z}. */
    public static double decodeByte(long raw) {
        if (raw >= BYTE_MISSING_BASE) {
            return of((int) (raw - BYTE_MISSING_BASE) - 1);
        }
        return raw;
    }

    /** Decodes a raw {@code int} (2-byte) storage value. */
    public static double decodeInt(long raw) {
        if (raw >= INT_MISSING_BASE) {
            return of((int) (raw - INT_MISSING_BASE) - 1);
        }
        return raw;
    }

    /** Decodes a raw {@code long} (4-byte) storage value. */
    public static double decodeLong(long raw) {
        if (raw >= LONG_MISSING_BASE) {
            return of((int) (raw - LONG_MISSING_BASE) - 1);
        }
        return raw;
    }

    /**
     * Decodes a 4-byte IEEE {@code float}. Anything at or above 2^127 is missing; the
     * letter is recovered from the bit offset when it lands exactly on a step, and
     * otherwise degrades to system missing rather than to a bogus number.
     */
    public static double decodeFloat(float raw) {
        int bits = Float.floatToRawIntBits(raw);
        if (Float.isNaN(raw)) {
            return SYSTEM;
        }
        if (bits > 0 && bits >= FLOAT_MISSING_BASE_BITS) {
            int delta = bits - FLOAT_MISSING_BASE_BITS;
            if (delta == 0) return SYSTEM;
            if (delta % FLOAT_MISSING_STEP == 0) {
                int idx = delta / FLOAT_MISSING_STEP;
                if (idx >= 1 && idx <= EXTENDED_COUNT) {
                    return of(idx - 1);
                }
            }
            return SYSTEM;
        }
        return raw;
    }

    /** Decodes an 8-byte IEEE {@code double}; see {@link #decodeFloat(float)}. */
    public static double decodeDouble(double raw) {
        long bits = Double.doubleToRawLongBits(raw);
        if (Double.isNaN(raw)) {
            return SYSTEM;
        }
        if (bits > 0 && bits >= DOUBLE_MISSING_BASE_BITS) {
            long delta = bits - DOUBLE_MISSING_BASE_BITS;
            if (delta == 0) return SYSTEM;
            if (delta % DOUBLE_MISSING_STEP == 0) {
                long idx = delta / DOUBLE_MISSING_STEP;
                if (idx >= 1 && idx <= EXTENDED_COUNT) {
                    return of((int) idx - 1);
                }
            }
            return SYSTEM;
        }
        return raw;
    }

    // ---- Encoders used by the .dta writer ----

    /** Encodes a value for an 8-byte {@code double} field. */
    public static double encodeDouble(double value) {
        if (!isMissing(value)) return value;
        int idx = letterIndexOf(value);
        long bits = DOUBLE_MISSING_BASE_BITS + (idx < 0 ? 0L : (idx + 1L) * DOUBLE_MISSING_STEP);
        return Double.longBitsToDouble(bits);
    }

    /** Encodes a value for a 4-byte {@code float} field. */
    public static float encodeFloat(double value) {
        if (!isMissing(value)) return (float) value;
        int idx = letterIndexOf(value);
        int bits = FLOAT_MISSING_BASE_BITS + (idx < 0 ? 0 : (idx + 1) * FLOAT_MISSING_STEP);
        return Float.intBitsToFloat(bits);
    }
}
