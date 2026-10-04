package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * {@code egen} — the extended generator.
 *
 * <p>Where {@code generate} evaluates an expression one observation at a time,
 * {@code egen} computes statistics that need the whole column (or the whole group) in
 * view: {@code egen avg = mean(price), by(rep78)} writes the group mean onto every row
 * of the group.
 *
 * <p>Two families live here:
 *
 * <ul>
 *   <li><b>Row functions</b> ({@code rowmean}, {@code rowtotal}, …) summarise several
 *       variables within one observation;</li>
 *   <li><b>Column functions</b> ({@code mean}, {@code sd}, {@code median}, {@code rank},
 *       …) summarise one expression across observations, optionally within groups.</li>
 * </ul>
 *
 * <p>Both respect {@code if}/{@code in}: observations outside the sample contribute
 * nothing to a statistic and receive missing, which is what Stata does.
 */
public final class EgenCommands {

    private EgenCommands() {
    }

    /** Runs one {@code egen} command. */
    public static void execute(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        String newVar = cmd.getAssignmentVar();
        String spec = cmd.getAssignmentExp();
        if (newVar == null || spec == null || spec.trim().isEmpty()) {
            context.error("syntax error: egen newvar = fcn(arguments) [, by(varlist)]\nr(198);");
            return;
        }
        if (df.hasColumn(newVar)) {
            context.error("variable " + newVar + " already defined\nr(110);");
            return;
        }

        int open = spec.indexOf('(');
        if (open <= 0 || !spec.trim().endsWith(")")) {
            context.error("invalid egen function \"" + spec + "\"\nr(133);");
            return;
        }
        String fn = spec.substring(0, open).trim().toLowerCase(Locale.US);
        String argText = spec.trim().substring(open + 1, spec.trim().length() - 1).trim();

        boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
        boolean[] restriction = context.getByRestriction();
        if (restriction != null) {
            for (int i = 0; i < mask.length; i++) mask[i] &= restriction[i];
        }

        List<String> byVars = new ArrayList<>();
        String byOpt = cmd.getOptionValue("by");
        if (byOpt != null) {
            for (String t : byOpt.trim().split("[\\s,]+")) {
                if (!t.isEmpty()) byVars.add(t);
            }
        }

        int n = df.getRowCount();

        // concat() and ends() build text, so they cannot go through the numeric path at
        // all: the result is a string variable, not a number that happens to print.
        if (fn.equals("concat") || fn.equals("ends")) {
            try {
                List<String> text = computeStringFunction(fn, argText, df, mask, cmd, context);
                df.addColumn(new Series(new VariableMeta(newVar, ColumnType.STRING), text));
                context.setActiveDataFrame(df);
                int blank = 0;
                for (String value : text) if (value == null || value.isEmpty()) blank++;
                context.log(String.format(Locale.US, "(%d missing value%s generated)",
                        blank, blank == 1 ? "" : "s"));
            } catch (IllegalArgumentException e) {
                context.error(e.getMessage());
            }
            return;
        }

        double[] out = new double[n];
        Arrays.fill(out, StatMissingValue.SYSTEM);

        try {
            if (fn.startsWith("row") && !fn.equals("rowdiff")) {
                computeRowFunction(fn, argText, df, mask, out, context);
            } else {
                computeColumnFunction(fn, argText, df, mask, byVars, out, cmd, context);
            }
        } catch (IllegalArgumentException e) {
            context.error(e.getMessage());
            return;
        }

        ColumnType type = isIntegerValued(out) ? ColumnType.INTEGER : ColumnType.NUMERIC;
        Series series = new Series(new VariableMeta(newVar, type), out);
        df.addColumn(series);
        context.setActiveDataFrame(df);

        int missing = 0;
        for (double v : out) if (Double.isNaN(v)) missing++;
        context.log(String.format(Locale.US, "(%d missing value%s generated)",
                missing, missing == 1 ? "" : "s"));
    }

    // =====================================================================
    // Row functions
    // =====================================================================

    private static void computeRowFunction(String fn, String argText, DataFrame df,
                                           boolean[] mask, double[] out, ExecutionContext context) {
        List<String> vars = CommandSupport.expandVarList(
                Arrays.asList(argText.split("[\\s,]+")), df);
        CommandSupport.requireVars(df, vars);
        List<Series> cols = new ArrayList<>();
        for (String v : vars) cols.add(CommandSupport.requireNumeric(df, v));

        for (int i = 0; i < df.getRowCount(); i++) {
            if (!mask[i]) continue;
            double sum = 0.0;
            double sumSq = 0.0;
            int count = 0;
            int missing = 0;
            double max = Double.NEGATIVE_INFINITY;
            double min = Double.POSITIVE_INFINITY;
            for (Series s : cols) {
                double v = s.getDouble(i);
                if (Double.isNaN(v)) {
                    missing++;
                    continue;
                }
                count++;
                sum += v;
                sumSq += v * v;
                max = Math.max(max, v);
                min = Math.min(min, v);
            }

            switch (fn) {
                case "rowtotal":
                    // rowtotal treats missing as zero and so is defined even for an
                    // all-missing row, unlike rowmean.
                    out[i] = sum;
                    break;
                case "rowmean":
                    out[i] = (count > 0) ? sum / count : StatMissingValue.SYSTEM;
                    break;
                case "rowmax":
                    out[i] = (count > 0) ? max : StatMissingValue.SYSTEM;
                    break;
                case "rowmin":
                    out[i] = (count > 0) ? min : StatMissingValue.SYSTEM;
                    break;
                case "rowsd": {
                    if (count < 2) {
                        out[i] = StatMissingValue.SYSTEM;
                    } else {
                        double mean = sum / count;
                        double var = (sumSq - count * mean * mean) / (count - 1);
                        out[i] = (var > 0) ? Math.sqrt(var) : 0.0;
                    }
                    break;
                }
                case "rowmiss":
                    out[i] = missing;
                    break;
                case "rownonmiss":
                    out[i] = count;
                    break;
                case "rowfirst": {
                    out[i] = StatMissingValue.SYSTEM;
                    for (Series s : cols) {
                        double v = s.getDouble(i);
                        if (!Double.isNaN(v)) {
                            out[i] = v;
                            break;
                        }
                    }
                    break;
                }
                case "rowlast": {
                    out[i] = StatMissingValue.SYSTEM;
                    for (int j = cols.size() - 1; j >= 0; j--) {
                        double v = cols.get(j).getDouble(i);
                        if (!Double.isNaN(v)) {
                            out[i] = v;
                            break;
                        }
                    }
                    break;
                }
                default:
                    throw new IllegalArgumentException("unknown egen function " + fn + "()\nr(133);");
            }
        }
    }

    // =====================================================================
    // Column functions
    // =====================================================================

    private static void computeColumnFunction(String fn, String argText, DataFrame df,
                                              boolean[] mask, List<String> byVars, double[] out,
                                              ParsedCommand cmd, ExecutionContext context) {
        int n = df.getRowCount();

        // group() and tag() key on a variable list, not on a numeric expression.
        if (fn.equals("group") || fn.equals("tag")) {
            List<String> keys = CommandSupport.expandVarList(
                    Arrays.asList(argText.split("[\\s,]+")), df);
            CommandSupport.requireVars(df, keys);
            int[] ids = CommandSupport.groupIds(df, keys, mask);
            if (fn.equals("group")) {
                for (int i = 0; i < n; i++) {
                    out[i] = (ids[i] >= 0) ? ids[i] + 1 : StatMissingValue.SYSTEM;
                }
            } else {
                boolean[] seen = new boolean[CommandSupport.groupCount(ids) + 1];
                for (int i = 0; i < n; i++) {
                    if (ids[i] < 0) continue;
                    // tag() marks exactly one observation per group, so a count of the
                    // tagged rows is a count of the groups.
                    out[i] = seen[ids[i]] ? 0.0 : 1.0;
                    seen[ids[i]] = true;
                }
            }
            return;
        }

        if (fn.equals("cut")) {
            computeCut(argText, df, mask, cmd, out, context);
            return;
        }

        if (fn.equals("fill")) {
            computeFill(argText, df, mask, out);
            return;
        }

        if (fn.equals("diff") || fn.equals("rowdiff")) {
            List<String> vars = CommandSupport.expandVarList(
                    Arrays.asList(argText.split("[\\s,]+")), df);
            CommandSupport.requireVars(df, vars);
            if (vars.size() < 2) {
                throw new IllegalArgumentException("diff() needs at least two variables\nr(198);");
            }
            List<Series> cols = new ArrayList<>();
            for (String v : vars) cols.add(df.getColumn(v));
            for (int i = 0; i < n; i++) {
                if (!mask[i]) continue;
                boolean differs = false;
                for (int j = 1; j < cols.size() && !differs; j++) {
                    differs = !sameValue(cols.get(0), cols.get(j), i);
                }
                out[i] = differs ? 1.0 : 0.0;
            }
            return;
        }

        if (fn.equals("seq")) {
            int[] ids = byVars.isEmpty() ? new int[n] : CommandSupport.groupIds(df, byVars, mask);
            int[] counters = new int[CommandSupport.groupCount(ids) + 1];
            for (int i = 0; i < n; i++) {
                if (!mask[i] || ids[i] < 0) continue;
                out[i] = ++counters[ids[i]];
            }
            return;
        }

        // Everything else summarises one numeric expression.
        double[] values = new double[n];
        ExpressionEvaluator.ObsContext obs = context.getObsContext();
        for (int i = 0; i < n; i++) {
            values[i] = mask[i]
                    ? ExpressionEvaluator.evaluateForRow(argText, df, i, context.getReturns(), obs)
                    : StatMissingValue.SYSTEM;
        }

        int[] groups;
        int nGroups;
        if (byVars.isEmpty()) {
            groups = new int[n];
            for (int i = 0; i < n; i++) groups[i] = mask[i] ? 0 : -1;
            nGroups = 1;
        } else {
            CommandSupport.requireVars(df, byVars);
            groups = CommandSupport.groupIds(df, byVars, mask);
            nGroups = CommandSupport.groupCount(groups);
        }

        for (int g = 0; g < Math.max(nGroups, 1); g++) {
            List<Integer> rows = new ArrayList<>();
            List<Double> present = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (groups[i] != g) continue;
                rows.add(i);
                if (!Double.isNaN(values[i])) present.add(values[i]);
            }
            if (rows.isEmpty()) continue;
            applyStatistic(fn, cmd, rows, present, values, out);
        }
    }

    private static void applyStatistic(String fn, ParsedCommand cmd, List<Integer> rows,
                                       List<Double> present, double[] values, double[] out) {
        double[] sorted = new double[present.size()];
        for (int i = 0; i < present.size(); i++) sorted[i] = present.get(i);
        Arrays.sort(sorted);
        int count = sorted.length;

        double sum = 0.0;
        for (double v : sorted) sum += v;
        double mean = (count > 0) ? sum / count : Double.NaN;
        double sd = Double.NaN;
        if (count > 1) {
            double ss = 0.0;
            for (double v : sorted) ss += (v - mean) * (v - mean);
            sd = Math.sqrt(ss / (count - 1));
        }

        Double scalar = null;
        switch (fn) {
            case "mean": scalar = (count > 0) ? mean : null; break;
            case "sum":
            case "total": scalar = sum; break;
            case "max": scalar = (count > 0) ? sorted[count - 1] : null; break;
            case "min": scalar = (count > 0) ? sorted[0] : null; break;
            case "sd": scalar = (count > 1) ? sd : null; break;
            case "count": scalar = (double) count; break;
            case "median": scalar = (count > 0) ? percentile(sorted, 50) : null; break;
            case "iqr": scalar = (count > 0) ? percentile(sorted, 75) - percentile(sorted, 25) : null; break;
            case "pctile": {
                double p = 50.0;
                String pOpt = cmd.getOptionValue("p");
                if (pOpt != null) {
                    try {
                        p = Double.parseDouble(pOpt.trim());
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("invalid p() value\nr(198);");
                    }
                }
                scalar = (count > 0) ? percentile(sorted, p) : null;
                break;
            }
            case "mode": {
                // The most common value; a tie goes to the smallest, which is what egen's
                // default does, and an all-distinct column has no mode at all.
                if (count == 0) break;
                double best = Double.NaN;
                int bestRun = 0;
                int i = 0;
                while (i < count) {
                    int j = i;
                    while (j + 1 < count && Math.abs(sorted[j + 1] - sorted[i]) < 1e-12) j++;
                    int run = j - i + 1;
                    if (run > bestRun) {
                        bestRun = run;
                        best = sorted[i];
                    }
                    i = j + 1;
                }
                scalar = (bestRun > 1) ? best : null;
                break;
            }
            case "skew": {
                if (count < 3 || sd <= 0) break;
                // Population moments, as Stata's summarize, detail reports them.
                double m2 = 0;
                double m3 = 0;
                for (double v : sorted) {
                    double d = v - mean;
                    m2 += d * d;
                    m3 += d * d * d;
                }
                m2 /= count;
                m3 /= count;
                scalar = (m2 > 0) ? m3 / Math.pow(m2, 1.5) : null;
                break;
            }
            case "kurt": {
                if (count < 4 || sd <= 0) break;
                double m2 = 0;
                double m4 = 0;
                for (double v : sorted) {
                    double d = v - mean;
                    m2 += d * d;
                    m4 += d * d * d * d;
                }
                m2 /= count;
                m4 /= count;
                // Not excess kurtosis: Stata reports 3 for a normal distribution.
                scalar = (m2 > 0) ? m4 / (m2 * m2) : null;
                break;
            }
            case "mad": {
                if (count == 0) break;
                double med = percentile(sorted, 50);
                double[] dev = new double[count];
                for (int i = 0; i < count; i++) dev[i] = Math.abs(sorted[i] - med);
                Arrays.sort(dev);
                scalar = percentile(dev, 50);
                break;
            }
            case "std": {
                // Standardisation is per-observation, not a single scalar.
                if (count > 1 && sd > 0) {
                    for (int i : rows) {
                        out[i] = Double.isNaN(values[i]) ? StatMissingValue.SYSTEM : (values[i] - mean) / sd;
                    }
                }
                return;
            }
            case "rank": {
                // Ties share the average of the ranks they span, matching egen's default.
                List<Integer> valid = new ArrayList<>();
                for (int i : rows) {
                    if (!Double.isNaN(values[i])) valid.add(i);
                }
                valid.sort((a, b) -> Double.compare(values[a], values[b]));
                int i = 0;
                while (i < valid.size()) {
                    int j = i;
                    while (j + 1 < valid.size()
                            && Math.abs(values[valid.get(j + 1)] - values[valid.get(i)]) < 1e-12) {
                        j++;
                    }
                    double rank = (i + j) / 2.0 + 1.0;
                    for (int k = i; k <= j; k++) out[valid.get(k)] = rank;
                    i = j + 1;
                }
                return;
            }
            default:
                throw new IllegalArgumentException("unknown egen function " + fn + "()\nr(133);");
        }

        double filled = (scalar != null) ? scalar : StatMissingValue.SYSTEM;
        for (int i : rows) out[i] = filled;
    }

    /** True when two variables hold the same value at one observation. */
    private static boolean sameValue(Series a, Series b, int row) {
        if (a.isNumeric() && b.isNumeric()) {
            double x = a.getDouble(row);
            double y = b.getDouble(row);
            if (Double.isNaN(x) && Double.isNaN(y)) return true;
            if (Double.isNaN(x) || Double.isNaN(y)) return false;
            return Math.abs(x - y) < 1e-12;
        }
        return a.getString(row).equals(b.getString(row));
    }

    /**
     * {@code egen band = cut(income), at(0 10 20 30)} or {@code , group(4)}.
     *
     * <p>The value written is the lower edge of the interval the observation falls in,
     * which is what makes the result usable as a group identifier and as a label. The
     * intervals are half open on the right, so a value equal to the top edge falls
     * outside — Stata does the same, and it is the reason the last cut point has to be
     * above the maximum rather than equal to it.
     */
    private static void computeCut(String argText, DataFrame df, boolean[] mask,
                                   ParsedCommand cmd, double[] out, ExecutionContext context) {
        int n = df.getRowCount();
        double[] values = new double[n];
        ExpressionEvaluator.ObsContext obs = context.getObsContext();
        for (int i = 0; i < n; i++) {
            values[i] = mask[i]
                    ? ExpressionEvaluator.evaluateForRow(argText, df, i, context.getReturns(), obs)
                    : StatMissingValue.SYSTEM;
        }

        String atOption = cmd.getOptionValue("at");
        String groupOption = cmd.getOptionValue("group");
        double[] edges;

        if (atOption != null) {
            String[] parts = atOption.trim().split("[\\s,]+");
            List<Double> parsed = new ArrayList<>();
            for (String part : parts) {
                if (part.isEmpty()) continue;
                try {
                    parsed.add(Double.parseDouble(part));
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException(
                            "invalid at() value \"" + part + "\"\nr(198);");
                }
            }
            if (parsed.size() < 2) {
                throw new IllegalArgumentException("at() needs at least two cut points\nr(198);");
            }
            edges = new double[parsed.size()];
            for (int i = 0; i < edges.length; i++) edges[i] = parsed.get(i);
            Arrays.sort(edges);
        } else if (groupOption != null) {
            int groups;
            try {
                groups = Integer.parseInt(groupOption.trim());
            } catch (NumberFormatException invalid) {
                throw new IllegalArgumentException(
                        "invalid group() value \"" + groupOption + "\"\nr(198);");
            }
            if (groups < 2) {
                throw new IllegalArgumentException("group() must be at least 2\nr(198);");
            }
            List<Double> present = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (!Double.isNaN(values[i])) present.add(values[i]);
            }
            if (present.isEmpty()) {
                throw new IllegalArgumentException("no observations\nr(2000);");
            }
            double[] sorted = new double[present.size()];
            for (int i = 0; i < sorted.length; i++) sorted[i] = present.get(i);
            Arrays.sort(sorted);
            // Quantile edges, with the top edge pushed just past the maximum so that the
            // largest observation lands in the last group instead of falling off it.
            edges = new double[groups + 1];
            for (int g = 0; g < groups; g++) {
                edges[g] = percentile(sorted, 100.0 * g / groups);
            }
            edges[groups] = Math.nextUp(sorted[sorted.length - 1]);
        } else {
            throw new IllegalArgumentException("cut() requires at() or group()\nr(198);");
        }

        for (int i = 0; i < n; i++) {
            if (!mask[i] || Double.isNaN(values[i])) continue;
            for (int e = 0; e + 1 < edges.length; e++) {
                if (values[i] >= edges[e] && values[i] < edges[e + 1]) {
                    out[i] = edges[e];
                    break;
                }
            }
        }
    }

    /**
     * {@code egen cycle = fill(1 2 3)} — repeats a pattern down the observations.
     *
     * <p>Two numbers are read as the start and step of an arithmetic sequence that runs
     * to the end of the data; three or more repeat verbatim. That is Stata's rule, and it
     * is why {@code fill(1 2)} counts on forever while {@code fill(1 2 1)} alternates.
     */
    private static void computeFill(String argText, DataFrame df, boolean[] mask, double[] out) {
        String[] parts = argText.trim().split("[\\s,]+");
        List<Double> pattern = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            try {
                pattern.add(Double.parseDouble(part));
            } catch (NumberFormatException invalid) {
                throw new IllegalArgumentException("fill() takes numbers\nr(198);");
            }
        }
        if (pattern.isEmpty()) {
            throw new IllegalArgumentException("fill() needs a pattern\nr(198);");
        }

        int step = 0;
        for (int i = 0; i < df.getRowCount(); i++) {
            if (!mask[i]) continue;
            if (pattern.size() == 2) {
                double start = pattern.get(0);
                double increment = pattern.get(1) - pattern.get(0);
                out[i] = start + step * increment;
            } else {
                out[i] = pattern.get(step % pattern.size());
            }
            step++;
        }
    }

    /**
     * The {@code egen} functions that produce text: {@code concat} and {@code ends}.
     *
     * @return one string per observation, empty outside the sample
     */
    private static List<String> computeStringFunction(String fn, String argText, DataFrame df,
                                                      boolean[] mask, ParsedCommand cmd,
                                                      ExecutionContext context) {
        int n = df.getRowCount();
        List<String> out = new ArrayList<>(n);

        if (fn.equals("concat")) {
            List<String> vars = CommandSupport.expandVarList(
                    Arrays.asList(argText.split("[\\s,]+")), df);
            CommandSupport.requireVars(df, vars);
            String punctuation = cmd.getOptionValue("punct");
            String separator = (punctuation == null) ? "" : unquote(punctuation);

            for (int i = 0; i < n; i++) {
                if (!mask[i]) {
                    out.add("");
                    continue;
                }
                StringBuilder joined = new StringBuilder();
                for (int j = 0; j < vars.size(); j++) {
                    if (j > 0) joined.append(separator);
                    joined.append(cellText(df.getColumn(vars.get(j)), i));
                }
                out.add(joined.toString());
            }
            return out;
        }

        // ends(): the first word by default, the last with last, the rest with tail.
        Series source = df.getColumn(argText.trim());
        if (source == null) {
            throw new IllegalArgumentException("variable " + argText.trim()
                    + " not found\nr(111);");
        }
        String punctuation = cmd.getOptionValue("punct");
        String separator = (punctuation == null) ? " " : unquote(punctuation);
        boolean last = cmd.hasOption("last");
        boolean tail = cmd.hasOption("tail");
        boolean head = cmd.hasOption("head") || (!last && !tail);

        for (int i = 0; i < n; i++) {
            if (!mask[i]) {
                out.add("");
                continue;
            }
            String text = cellText(source, i);
            int first = text.indexOf(separator);
            int lastIndex = text.lastIndexOf(separator);
            if (head) {
                out.add(first < 0 ? text : text.substring(0, first));
            } else if (last) {
                out.add(lastIndex < 0 ? text : text.substring(lastIndex + separator.length()));
            } else {
                out.add(first < 0 ? "" : text.substring(first + separator.length()));
            }
        }
        return out;
    }

    /** A cell as text, numbers rendered the way display would render them. */
    private static String cellText(Series column, int row) {
        if (column == null) return "";
        if (!column.isNumeric()) return column.getString(row);
        double value = column.getDouble(row);
        return Double.isNaN(value) ? "" : com.ccs.statisticstudio.parser.StatFormat.trimNumber(value);
    }

    private static String unquote(String text) {
        String t = text.trim();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    /** Stata's percentile: the smallest order statistic reaching the requested share. */
    private static double percentile(double[] sorted, double p) {
        int n = sorted.length;
        if (n == 0) return StatMissingValue.SYSTEM;
        if (n == 1) return sorted[0];
        double pos = n * p / 100.0;
        int idx = (int) Math.floor(pos);
        if (Math.abs(pos - idx) < 1e-12) {
            // Exactly on a boundary: Stata averages the two neighbouring values.
            if (idx >= 1 && idx < n) return (sorted[idx - 1] + sorted[idx]) / 2.0;
        }
        int k = Math.min(n - 1, Math.max(0, idx));
        return sorted[k];
    }

    private static boolean isIntegerValued(double[] values) {
        for (double v : values) {
            if (Double.isNaN(v)) continue;
            if (Math.abs(v - Math.rint(v)) > 1e-9) return false;
            if (Math.abs(v) > 2.0e9) return false;
        }
        return true;
    }
}
