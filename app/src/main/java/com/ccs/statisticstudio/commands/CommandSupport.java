package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Cross-cutting pieces of Stata's command syntax that almost every command needs and
 * that would otherwise be re-implemented, slightly differently, in each handler:
 * the {@code if}/{@code in} sample restriction, weights, and variable-list shorthand.
 *
 * <p>Keeping them here means {@code summarize x if foreign, ...} and
 * {@code regress y x if foreign} agree about which observations are in the sample, and
 * that {@code pr*} means the same thing everywhere.
 */
public final class CommandSupport {

    private CommandSupport() {
    }

    // =====================================================================
    // Sample restriction
    // =====================================================================

    /**
     * Builds the {@code if}/{@code in} sample mask for {@code cmd}.
     *
     * <p>The result has one entry per observation; an absent qualifier leaves every
     * observation in the sample, which is what Stata does.
     */
    public static boolean[] sampleMask(ParsedCommand cmd, DataFrame df, ExecutionContext context) {
        int n = df.getRowCount();
        boolean[] mask = new boolean[n];
        Arrays.fill(mask, true);

        String range = cmd.getInRange();
        if (range != null && !range.trim().isEmpty()) {
            int[] bounds = parseInRange(range, n);
            for (int i = 0; i < n; i++) {
                // `in` counts observations from 1, so shift into zero-based indices here.
                if (i + 1 < bounds[0] || i + 1 > bounds[1]) mask[i] = false;
            }
        }

        String cond = cmd.getIfCondition();
        if (cond != null && !cond.trim().isEmpty()) {
            ReturnContext ret = (context != null) ? context.getReturns() : null;
            for (int i = 0; i < n; i++) {
                if (context != null) context.getInterrupt().checkEvery(i);
                if (!mask[i]) continue;
                double v = ExpressionEvaluator.evaluateForRow(cond, df, i, ret);
                // Missing is not true: `if x > .` style conditions must not sneak in.
                mask[i] = (!Double.isNaN(v) && v != 0.0);
            }
        }
        return mask;
    }

    /** Parses {@code 5}, {@code 1/20}, {@code f/10} and {@code 10/l} into 1-based bounds. */
    public static int[] parseInRange(String range, int n) {
        String r = range.trim().toLowerCase(Locale.US);
        int slash = r.indexOf('/');
        if (slash < 0) {
            int one = parseBound(r, n);
            if (one < 1 || one > n) throw new IllegalArgumentException("Obs. nos. out of range\nr(198);");
            return new int[]{one, one};
        }
        int lo = parseBound(r.substring(0, slash).trim(), n);
        int hi = parseBound(r.substring(slash + 1).trim(), n);
        // Stata refuses a range that reaches outside the data instead of trimming it.
        if (lo < 1 || hi > n) {
            throw new IllegalArgumentException("Obs. nos. out of range\nr(198);");
        }
        if (lo > hi) {
            throw new IllegalArgumentException("invalid `in' range\nr(198);");
        }
        return new int[]{lo, hi};
    }

    private static int parseBound(String token, int n) {
        if (token.equals("f")) return 1;
        if (token.equals("l")) return n;
        try {
            int v = Integer.parseInt(token);
            // Stata counts negatives from the end: -1 is the last observation.
            if (v < 0) {
                if (n + v + 1 < 1) throw new IllegalArgumentException("Obs. nos. out of range\nr(198);");
                return n + v + 1;
            }
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid `in' range\nr(198);");
        }
    }

    /** Number of observations selected by {@code mask}. */
    public static int countTrue(boolean[] mask) {
        int c = 0;
        for (boolean b : mask) if (b) c++;
        return c;
    }

    /** The 0-based indices selected by {@code mask}, in order. */
    public static int[] selectedRows(boolean[] mask) {
        int[] out = new int[countTrue(mask)];
        int k = 0;
        for (int i = 0; i < mask.length; i++) {
            if (mask[i]) out[k++] = i;
        }
        return out;
    }

    // =====================================================================
    // Weights
    // =====================================================================

    /** A parsed {@code [aweight = w]} clause. */
    public static class Weights {
        public enum Kind {
            /** Analytic: observation is a mean of {@code w} underlying units. */
            AWEIGHT("aweight"),
            /** Frequency: observation stands for {@code w} identical observations. */
            FWEIGHT("fweight"),
            /** Importance weight, treated like an analytic weight when fitting. */
            IWEIGHT("iweight"),
            /** Sampling weight; implies robust standard errors. */
            PWEIGHT("pweight");

            private final String spelling;

            Kind(String spelling) {
                this.spelling = spelling;
            }

            public String getSpelling() {
                return spelling;
            }
        }

        public final Kind kind;
        public final String expression;
        /** One weight per observation of the full dataset. */
        public final double[] values;

        Weights(Kind kind, String expression, double[] values) {
            this.kind = kind;
            this.expression = expression;
            this.values = values;
        }

        public boolean impliesRobust() {
            return kind == Kind.PWEIGHT;
        }

        /** Frequency weights count as observations; the others do not. */
        public boolean countsAsObservations() {
            return kind == Kind.FWEIGHT;
        }
    }

    /**
     * Extracts a {@code [pweight = exp]} clause from a raw command line.
     *
     * @return the line with the clause removed, or the original line when there is none
     */
    public static String stripWeightClause(String line, String[] captured) {
        captured[0] = null;
        int open = line.indexOf('[');
        if (open < 0) return line;
        int close = line.indexOf(']', open);
        if (close < 0) return line;
        String inside = line.substring(open + 1, close).trim();
        if (!inside.toLowerCase(Locale.US).matches("(a|f|i|p)?weight\\s*=.*")) return line;
        captured[0] = inside;
        String head = line.substring(0, open).trim();
        String tail = line.substring(close + 1).trim();
        return (head + " " + tail).trim();
    }

    /** Evaluates a weight clause such as {@code fweight = pop} against {@code df}. */
    public static Weights parseWeights(String clause, DataFrame df, ExecutionContext context) {
        if (clause == null || clause.trim().isEmpty()) return null;
        int eq = clause.indexOf('=');
        if (eq < 0) {
            throw new IllegalArgumentException("weight specification is invalid\nr(198);");
        }
        String kindToken = clause.substring(0, eq).trim().toLowerCase(Locale.US);
        String exp = clause.substring(eq + 1).trim();

        Weights.Kind kind;
        switch (kindToken) {
            case "fweight": case "fw": kind = Weights.Kind.FWEIGHT; break;
            case "pweight": case "pw": kind = Weights.Kind.PWEIGHT; break;
            case "iweight": case "iw": kind = Weights.Kind.IWEIGHT; break;
            case "aweight": case "aw": case "weight": case "": kind = Weights.Kind.AWEIGHT; break;
            default:
                throw new IllegalArgumentException("weight type " + kindToken + " is not allowed\nr(101);");
        }

        int n = df.getRowCount();
        double[] w = new double[n];
        ReturnContext ret = (context != null) ? context.getReturns() : null;
        for (int i = 0; i < n; i++) {
            double v = ExpressionEvaluator.evaluateForRow(exp, df, i, ret);
            if (Double.isNaN(v)) {
                // A missing weight excludes the observation, exactly as in Stata.
                w[i] = Double.NaN;
                continue;
            }
            if (v < 0) {
                throw new IllegalArgumentException("negative weights encountered\nr(402);");
            }
            if (kind == Weights.Kind.FWEIGHT && Math.abs(v - Math.rint(v)) > 1e-9) {
                throw new IllegalArgumentException("may not use noninteger frequency weights\nr(401);");
            }
            w[i] = v;
        }
        return new Weights(kind, exp, w);
    }

    // =====================================================================
    // Variable lists
    // =====================================================================

    /**
     * Expands Stata's variable-list shorthand against the dataset:
     * {@code *} and {@code pr*} wildcards, {@code price-weight} positional ranges, and
     * the special names {@code _all} and {@code *}.
     *
     * <p>Tokens that name no variable are returned unchanged, so a caller that accepts
     * factor notation ({@code i.rep78}) or a filename still sees what the user typed.
     */
    public static List<String> expandVarList(List<String> tokens, DataFrame df) {
        List<String> all = df.getColumnNames();
        Set<String> out = new LinkedHashSet<>();
        for (String raw : tokens) {
            String t = raw.trim();
            if (t.isEmpty()) continue;

            if (t.equals("*") || t.equalsIgnoreCase("_all")) {
                out.addAll(all);
                continue;
            }

            // A hyphen between two real variables selects everything between them.
            int dash = t.indexOf('-');
            if (dash > 0 && dash < t.length() - 1) {
                String lo = t.substring(0, dash).trim();
                String hi = t.substring(dash + 1).trim();
                int i1 = indexOfIgnoreCase(all, lo);
                int i2 = indexOfIgnoreCase(all, hi);
                if (i1 >= 0 && i2 >= 0) {
                    int from = Math.min(i1, i2);
                    int to = Math.max(i1, i2);
                    for (int i = from; i <= to; i++) out.add(all.get(i));
                    continue;
                }
            }

            if (t.indexOf('*') >= 0 || t.indexOf('?') >= 0) {
                String regex = wildcardToRegex(t);
                boolean matched = false;
                for (String name : all) {
                    if (name.toLowerCase(Locale.US).matches(regex)) {
                        out.add(name);
                        matched = true;
                    }
                }
                if (!matched) {
                    throw new IllegalArgumentException("no variables defined by " + t + "\nr(111);");
                }
                continue;
            }

            String key = matchIgnoreCase(all, t);
            out.add(key != null ? key : t);
        }
        return new ArrayList<>(out);
    }

    private static String wildcardToRegex(String pattern) {
        StringBuilder sb = new StringBuilder();
        for (char c : pattern.toLowerCase(Locale.US).toCharArray()) {
            if (c == '*') sb.append(".*");
            else if (c == '?') sb.append('.');
            else if ("\\.[]{}()+-^$|".indexOf(c) >= 0) sb.append('\\').append(c);
            else sb.append(c);
        }
        return sb.toString();
    }

    private static int indexOfIgnoreCase(List<String> names, String target) {
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).equalsIgnoreCase(target)) return i;
        }
        return -1;
    }

    private static String matchIgnoreCase(List<String> names, String target) {
        int i = indexOfIgnoreCase(names, target);
        return (i >= 0) ? names.get(i) : null;
    }

    /** Throws the standard Stata error unless every name in {@code vars} exists. */
    public static void requireVars(DataFrame df, List<String> vars) {
        for (String v : vars) {
            if (!df.hasColumn(v)) {
                throw new IllegalArgumentException("variable " + v + " not found\nr(111);");
            }
        }
    }

    /** Throws unless {@code name} exists and holds numbers. */
    public static Series requireNumeric(DataFrame df, String name) {
        Series s = df.getColumn(name);
        if (s == null) {
            throw new IllegalArgumentException("variable " + name + " not found\nr(111);");
        }
        if (!s.isNumeric()) {
            throw new IllegalArgumentException(name + " is a string variable\nr(109);");
        }
        return s;
    }

    // =====================================================================
    // Grouping
    // =====================================================================

    /**
     * Assigns a group number to every observation, keyed on the values of {@code byVars}.
     * Group numbers follow the sorted order of the key, which is what {@code egen group()}
     * and the {@code by:} prefix both promise.
     *
     * @return {@code groupIds[i]} in {@code 0..g-1}, or {@code -1} when a key value is missing
     */
    public static int[] groupIds(DataFrame df, List<String> byVars, boolean[] mask) {
        int n = df.getRowCount();
        int[] ids = new int[n];
        Arrays.fill(ids, -1);

        List<Series> keys = new ArrayList<>();
        for (String v : byVars) {
            Series s = df.getColumn(v);
            if (s == null) {
                throw new IllegalArgumentException("variable " + v + " not found\nr(111);");
            }
            keys.add(s);
        }

        java.util.TreeMap<String, List<Integer>> buckets = new java.util.TreeMap<>();
        for (int i = 0; i < n; i++) {
            if (mask != null && !mask[i]) continue;
            String key = groupKey(keys, i);
            if (key == null) continue;
            buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
        }

        int g = 0;
        for (List<Integer> rows : buckets.values()) {
            for (int i : rows) ids[i] = g;
            g++;
        }
        return ids;
    }

    /** Number of distinct groups in an id array produced by {@link #groupIds}. */
    public static int groupCount(int[] ids) {
        int max = -1;
        for (int id : ids) max = Math.max(max, id);
        return max + 1;
    }

    /**
     * Builds the sort key for one observation. Numeric parts are zero-padded through a
     * fixed-width encoding so that the natural string order of the key matches the
     * numeric order of the values.
     */
    /** Separator that cannot occur inside a string value, so keys stay unambiguous. */
    private static final char KEY_SEP = '\u0001';

    private static String groupKey(List<Series> keys, int row) {
        StringBuilder sb = new StringBuilder();
        for (Series s : keys) {
            if (s.isNumeric()) {
                double v = s.getDouble(row);
                if (Double.isNaN(v)) return null;
                sb.append(sortableNumber(v));
            } else {
                String v = s.getString(row);
                if (v == null || v.isEmpty()) return null;
                sb.append(v);
            }
            sb.append(KEY_SEP);
        }
        return sb.toString();
    }

    /**
     * Encodes a double so that lexicographic comparison of the encodings reproduces
     * numeric comparison, including for negatives.
     */
    private static String sortableNumber(double v) {
        long bits = Double.doubleToLongBits(v);
        // Flip the sign bit for positives, and every bit for negatives, which is the
        // standard trick for making IEEE-754 doubles order correctly as unsigned longs.
        bits = (bits < 0) ? ~bits : (bits ^ 0x8000000000000000L);
        return String.format(Locale.US, "%016x", bits);
    }

    private static final String OPERATORS = "+-*/^&|<>=!~";

    /**
     * Where the expression starting at {@code from} ends in a line that goes on after it, as in
     * {@code if _rc > 0 display 1} or {@code display 2 + 3 " apples"}: at the first gap, or edge
     * of a quoted text, that no operator bridges.
     */
    static int expressionEnd(String s, int from) {
        boolean inQuotes = false;
        int depth = 0;
        char last = 0;
        int end = from;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inQuotes) {
                inQuotes = c != '"';
            } else if (Character.isWhitespace(c)) {
                continue;
            } else {
                boolean edge = i > end || last == '"' || c == '"';
                // Nothing is taken away from text, so a minus after it starts a new number.
                boolean bridged = OPERATORS.indexOf(last) >= 0
                        || (OPERATORS.indexOf(c) >= 0 && !(c == '-' && last == '"'));
                if (last != 0 && depth == 0 && edge && !bridged) return end;
                if (c == '"') inQuotes = true;
                else if (c == '(' || c == '[') depth++;
                else if (c == ')' || c == ']') depth--;
            }
            last = c;
            end = i + 1;
        }
        return s.length();
    }
}
