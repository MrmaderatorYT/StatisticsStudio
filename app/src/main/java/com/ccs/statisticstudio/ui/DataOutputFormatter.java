package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.StatFormat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Console rendering for the data-management commands: {@code codebook}, {@code inspect},
 * {@code duplicates report} and the row listings they produce.
 *
 * <p>Layout follows Stata's fixed-width output closely enough that a user can compare
 * this app's log with a desktop one line by line, which is the whole point of matching
 * the output format rather than inventing a nicer one.
 */
public final class DataOutputFormatter {

    private static final String RULE =
            "-------------------------------------------------------------------------------";

    private DataOutputFormatter() {
    }

    // =====================================================================
    // codebook
    // =====================================================================

    public static String formatCodebook(DataFrame df, List<String> vars) {
        StringBuilder sb = new StringBuilder("\n");
        for (String name : vars) {
            Series s = df.getColumn(name);
            if (s == null) continue;
            VariableMeta m = s.getMeta();

            sb.append(RULE).append('\n');
            String label = m.getLabel().equals(m.getName()) ? "" : m.getLabel();
            sb.append(String.format(Locale.US, "%-30s %s%n", m.getName(), label));
            sb.append(RULE).append("\n\n");

            if (s.isNumeric()) {
                appendNumericCodebook(sb, s, m, df.getRowCount());
            } else {
                appendStringCodebook(sb, s, df.getRowCount());
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static void appendNumericCodebook(StringBuilder sb, Series s, VariableMeta m, int n) {
        List<Double> present = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double v = s.getDouble(i);
            if (!Double.isNaN(v)) present.add(v);
        }
        int missing = n - present.size();

        java.util.TreeSet<Double> distinct = new java.util.TreeSet<>(present);
        String type = (m.getType() == ColumnType.INTEGER) ? "int" : "double";
        sb.append(String.format(Locale.US, "%20s:  %s%n", "type", "numeric (" + type + ")"));
        if (!m.getValueLabelName().isEmpty()) {
            sb.append(String.format(Locale.US, "%20s:  %s%n", "label", m.getValueLabelName()));
        }
        sb.append('\n');

        if (present.isEmpty()) {
            sb.append(String.format(Locale.US, "%20s:  %s%n", "range", "no observations"));
        } else {
            sb.append(String.format(Locale.US, "%20s:  [%s,%s]%n", "range",
                    StatFormat.trimNumber(distinct.first()), StatFormat.trimNumber(distinct.last())));
        }
        sb.append(String.format(Locale.US, "%20s:  %d%n", "unique values", distinct.size()));
        sb.append(String.format(Locale.US, "%20s:  %d/%d%n", "missing .", missing, n));
        sb.append('\n');

        // Few distinct values means the variable is categorical in practice, and Stata
        // then prints the tabulation rather than the quantiles.
        if (distinct.size() <= 9 && !distinct.isEmpty()) {
            sb.append(String.format(Locale.US, "%20s:%n", "tabulation"));
            sb.append(String.format(Locale.US, "%24s  %10s  %s%n", "Freq.", "Value", "Label"));
            Map<Double, Integer> counts = new TreeMap<>();
            for (double v : present) counts.merge(v, 1, Integer::sum);
            for (Map.Entry<Double, Integer> e : counts.entrySet()) {
                String vlabel = m.getLabelForValue(e.getKey());
                sb.append(String.format(Locale.US, "%24d  %10s  %s%n",
                        e.getValue(), StatFormat.trimNumber(e.getKey()), vlabel != null ? vlabel : ""));
            }
            if (missing > 0) {
                sb.append(String.format(Locale.US, "%24d  %10s%n", missing, "."));
            }
            return;
        }

        double[] sorted = new double[present.size()];
        for (int i = 0; i < present.size(); i++) sorted[i] = present.get(i);
        Arrays.sort(sorted);
        double sum = 0.0;
        for (double v : sorted) sum += v;
        double mean = sum / sorted.length;
        double ss = 0.0;
        for (double v : sorted) ss += (v - mean) * (v - mean);
        double sd = (sorted.length > 1) ? Math.sqrt(ss / (sorted.length - 1)) : 0.0;

        sb.append(String.format(Locale.US, "%20s:  %s%n", "mean", StatFormat.apply("%9.0g", mean).trim()));
        sb.append(String.format(Locale.US, "%20s:  %s%n", "std. dev.", StatFormat.apply("%9.0g", sd).trim()));
        sb.append('\n');
        sb.append(String.format(Locale.US, "%20s:  10%%    25%%    50%%    75%%    90%%%n", "percentiles"));
        sb.append(String.format(Locale.US, "%20s   %s%n", "",
                String.format(Locale.US, "%-6s %-6s %-6s %-6s %-6s",
                        StatFormat.trimNumber(quantile(sorted, 10)),
                        StatFormat.trimNumber(quantile(sorted, 25)),
                        StatFormat.trimNumber(quantile(sorted, 50)),
                        StatFormat.trimNumber(quantile(sorted, 75)),
                        StatFormat.trimNumber(quantile(sorted, 90)))));
    }

    private static void appendStringCodebook(StringBuilder sb, Series s, int n) {
        java.util.TreeMap<String, Integer> counts = new java.util.TreeMap<>();
        int missing = 0;
        int maxLength = 0;
        for (int i = 0; i < n; i++) {
            String v = s.getString(i);
            if (v == null || v.isEmpty()) {
                missing++;
                continue;
            }
            maxLength = Math.max(maxLength, v.length());
            counts.merge(v, 1, Integer::sum);
        }

        sb.append(String.format(Locale.US, "%20s:  string (str%d)%n", "type", Math.max(maxLength, 1)));
        sb.append('\n');
        sb.append(String.format(Locale.US, "%20s:  %d%n", "unique values", counts.size()));
        sb.append(String.format(Locale.US, "%20s:  %d/%d%n", "missing \"\"", missing, n));
        sb.append('\n');

        if (counts.size() <= 10) {
            sb.append(String.format(Locale.US, "%20s:%n", "tabulation"));
            sb.append(String.format(Locale.US, "%24s  %s%n", "Freq.", "Value"));
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                sb.append(String.format(Locale.US, "%24d  \"%s\"%n", e.getValue(), e.getKey()));
            }
        } else {
            List<Map.Entry<String, Integer>> top = new ArrayList<>(counts.entrySet());
            top.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            sb.append(String.format(Locale.US, "%20s:  %s%n", "examples",
                    top.get(0).getKey()));
            for (int i = 1; i < Math.min(4, top.size()); i++) {
                sb.append(String.format(Locale.US, "%20s   %s%n", "", top.get(i).getKey()));
            }
        }
    }

    // =====================================================================
    // inspect
    // =====================================================================

    public static String formatInspect(DataFrame df, List<String> vars) {
        StringBuilder sb = new StringBuilder();
        int n = df.getRowCount();

        for (String name : vars) {
            Series s = df.getColumn(name);
            if (s == null || !s.isNumeric()) continue;

            int negative = 0;
            int zero = 0;
            int positive = 0;
            int missing = 0;
            int integers = 0;
            int nonIntegers = 0;
            java.util.TreeSet<Double> distinct = new java.util.TreeSet<>();
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;

            for (int i = 0; i < n; i++) {
                double v = s.getDouble(i);
                if (Double.isNaN(v)) {
                    missing++;
                    continue;
                }
                distinct.add(v);
                min = Math.min(min, v);
                max = Math.max(max, v);
                if (v < 0) negative++;
                else if (v == 0) zero++;
                else positive++;
                if (Math.abs(v - Math.rint(v)) < 1e-9) integers++;
                else nonIntegers++;
            }

            String label = s.getMeta().getLabel().equals(name) ? "" : s.getMeta().getLabel();
            sb.append(String.format(Locale.US, "%n%-16s%s%n", name, label));
            sb.append("                              Number of Observations\n");
            sb.append("                     ------------------------------------------\n");
            sb.append("           Total   Integers   Nonintegers\n");
            sb.append(String.format(Locale.US, "  Negative %6d %10d %13d%n",
                    negative, countIn(s, n, true, false), negative - countIn(s, n, true, false)));
            sb.append(String.format(Locale.US, "  Zero     %6d %10d %13s%n", zero, zero, "-"));
            sb.append(String.format(Locale.US, "  Positive %6d %10d %13d%n",
                    positive, countIn(s, n, false, true), positive - countIn(s, n, false, true)));
            sb.append("                     ------------------------------------------\n");
            sb.append(String.format(Locale.US, "  Total    %6d %10d %13d%n",
                    negative + zero + positive, integers, nonIntegers));
            sb.append(String.format(Locale.US, "  Missing  %6d%n", missing));
            sb.append(String.format(Locale.US, "           %6d%n", n));
            sb.append(String.format(Locale.US, "  (%d unique value%s)", distinct.size(),
                    distinct.size() == 1 ? "" : "s"));
            if (!distinct.isEmpty()) {
                sb.append(String.format(Locale.US, "   range: [%s, %s]",
                        StatFormat.trimNumber(min), StatFormat.trimNumber(max)));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** Counts integer-valued observations that are negative, or positive, as asked. */
    private static int countIn(Series s, int n, boolean wantNegative, boolean wantPositive) {
        int c = 0;
        for (int i = 0; i < n; i++) {
            double v = s.getDouble(i);
            if (Double.isNaN(v)) continue;
            if (Math.abs(v - Math.rint(v)) > 1e-9) continue;
            if (wantNegative && v < 0) c++;
            if (wantPositive && v > 0) c++;
        }
        return c;
    }

    // =====================================================================
    // duplicates
    // =====================================================================

    /** @param histogram copies-per-group mapped to how many groups have that many copies */
    public static String formatDuplicatesReport(Map<Integer, Integer> histogram) {
        StringBuilder sb = new StringBuilder("\nDuplicates in terms of all variables\n\n");
        sb.append("--------------------------------------\n");
        sb.append("   copies | observations       surplus\n");
        sb.append("----------+---------------------------\n");
        List<Integer> sizes = new ArrayList<>(new TreeMap<>(histogram).keySet());
        for (int copies : sizes) {
            int groups = histogram.get(copies);
            int observations = copies * groups;
            int surplus = (copies - 1) * groups;
            sb.append(String.format(Locale.US, "%9d | %12d %13d%n", copies, observations, surplus));
        }
        sb.append("--------------------------------------\n");
        return sb.toString();
    }

    /** Compact listing of selected observations, used by {@code duplicates list}. */
    public static String formatRows(DataFrame df, List<String> vars, List<Integer> rows) {
        StringBuilder sb = new StringBuilder("\n");
        Map<String, Integer> widths = new LinkedHashMap<>();
        for (String v : vars) {
            int w = v.length();
            for (int r : rows) {
                Series s = df.getColumn(v);
                if (s != null) w = Math.max(w, s.getString(r).length());
            }
            widths.put(v, Math.min(Math.max(w, 5), 16));
        }

        sb.append("  obs |");
        for (String v : vars) {
            sb.append(String.format(Locale.US, " %" + widths.get(v) + "s", truncate(v, widths.get(v))));
        }
        sb.append('\n');
        sb.append("------+");
        for (String v : vars) {
            for (int i = 0; i <= widths.get(v); i++) sb.append('-');
        }
        sb.append('\n');

        for (int r : rows) {
            sb.append(String.format(Locale.US, "%5d |", r + 1));
            for (String v : vars) {
                Series s = df.getColumn(v);
                String val = (s != null) ? s.getString(r) : ".";
                sb.append(String.format(Locale.US, " %" + widths.get(v) + "s",
                        truncate(val, widths.get(v))));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String truncate(String s, int width) {
        return (s.length() > width) ? s.substring(0, width) : s;
    }

    private static double quantile(double[] sorted, double p) {
        int n = sorted.length;
        if (n == 0) return Double.NaN;
        if (n == 1) return sorted[0];
        double pos = n * p / 100.0;
        int idx = (int) Math.floor(pos);
        if (Math.abs(pos - idx) < 1e-12 && idx >= 1 && idx < n) {
            return (sorted[idx - 1] + sorted[idx]) / 2.0;
        }
        return sorted[Math.min(n - 1, Math.max(0, idx))];
    }
}
