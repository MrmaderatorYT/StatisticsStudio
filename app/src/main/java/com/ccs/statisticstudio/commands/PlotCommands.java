package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.graph.ChartPainters;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.graph.GraphStats;
import com.ccs.statisticstudio.graph.GroupPainters;
import com.ccs.statisticstudio.graph.TwowayBuilder;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The grouped forms of the everyday graphs, and the charts that exist only to compare
 * groups.
 *
 * <p>Two options run through all of them and always mean the same thing: {@code over(var)}
 * puts the groups on one pair of axes, told apart by colour or position, and
 * {@code by(var)} draws one panel per group on common axes. The plain forms without any
 * option stay with the code that has always drawn them.
 */
public final class PlotCommands {

    /** Titles inside graphs are Stata's, in English, whatever the interface language. */
    private static final String KDE_TITLE = "Kernel density estimate";
    private static final String HEATMAP_TITLE = "Correlation";

    /** Colours stop being distinguishable long before this, but the legend still fits. */
    static final int MAX_COLOUR_GROUPS = 12;
    static final int MAX_CATEGORIES = 40;
    static final int MAX_PANELS = 20;
    static final int MAX_HEATMAP = 24;
    private static final int VIOLIN_POINTS = 64;
    private static final int DEFAULT_BINS = 10;

    /** Builds a graph for {@code part}; {@code full} is the data all panels are cut from. */
    interface Builder {
        GraphSpec build(DataFrame part, DataFrame full);
    }

    private PlotCommands() {
    }

    // =====================================================================
    // Entry points
    // =====================================================================

    /**
     * Handles {@code scatter}, {@code line}, {@code histogram} and {@code box} when they
     * ask for more than one plain plot.
     *
     * @return false when the simple form was typed, which the dispatcher draws itself
     */
    static boolean intercept(ParsedCommand cmd, ExecutionContext context) {
        String name = cmd.getCommandName();
        int plainVars = name.equals("scatter") || name.equals("line") ? 2 : 1;
        if (cmd.getOptions().isEmpty() && cmd.getVarList().size() <= plainVars) return false;
        DataFrame df = GraphCommands.requireData(context);
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        Builder b;
        switch (name) {
            case "scatter":
                b = (part, full) -> scatter(part, full, vars, single(cmd, "over", full),
                        !cmd.hasOption("nofit"), cmd.hasOption("lfit"));
                break;
            case "line":
                b = (part, full) -> line(part, full, vars, single(cmd, "over", full));
                break;
            case "histogram":
                b = (part, full) -> histogram(part, full, first(vars, "histogram varname"),
                        single(cmd, "over", full), binsOption(cmd), histogramScale(cmd));
                break;
            case "box":
                b = (part, full) -> box(part, full, vars, single(cmd, "over", full), cmd.hasOption("horizontal"));
                break;
            default:
                return false;
        }
        draw(cmd, context, df, b);
        return true;
    }

    /** {@code graph box|hbox|violin|pyramid|heatmap}; {@code rest} follows the subcommand. */
    static boolean graph(String sub, String rest, ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> tokens = new ArrayList<>();
        for (String t : rest.split("\\s+")) if (!t.isEmpty()) tokens.add(t);
        List<String> vars = CommandSupport.expandVarList(tokens, df);
        switch (sub) {
            case "box":
            case "hbox":
                draw(cmd, context, df, (part, full) -> box(part, full, vars, single(cmd, "over", full),
                        sub.equals("hbox")));
                return true;
            case "violin":
                draw(cmd, context, df, (part, full) -> violin(part, full, vars, single(cmd, "over", full)));
                return true;
            case "pyramid":
                rejectBy(cmd, "graph pyramid");
                draw(cmd, context, df, (part, full) -> pyramid(part, vars, single(cmd, "over", full),
                        intOption(cmd, "bins"), cmd.hasOption("percent")));
                return true;
            case "heatmap":
                rejectBy(cmd, "graph heatmap");
                GraphSpec spec = heatmap(df, vars, cmd.hasOption("half"), cmd.hasOption("listwise"));
                GraphCommands.applyOptions(cmd, spec);
                GraphCommands.show(context, spec);
                double[][] r = ((GroupPainters.Heatmap) spec.getPainter()).getValues();
                context.getReturns().clearR();
                context.getReturns().setRMatrix("C", r);
                return true;
            default:
                return false;
        }
    }

    private static void rejectBy(ParsedCommand cmd, String name) {
        if (cmd.getOptionValue("by") != null) {
            throw new IllegalArgumentException("by() is not allowed with " + name + "\nr(198);");
        }
    }

    private static void draw(ParsedCommand cmd, ExecutionContext context, DataFrame df, Builder b) {
        GraphSpec spec = build(cmd, df, b, context);
        GraphCommands.show(context, spec);
    }

    /** Builds one graph, or one panel per group of {@code by()}, with the title options applied. */
    static GraphSpec build(ParsedCommand cmd, DataFrame df, Builder b, ExecutionContext context) {
        String by = single(cmd, "by", df);
        if (by == null) {
            GraphSpec spec = b.build(df, df);
            GraphCommands.applyOptions(cmd, spec);
            return spec;
        }
        Map<String, List<Integer>> groups = groups(df, by, MAX_PANELS, "by()");
        List<GraphSpec> panels = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        String title = "";
        for (Map.Entry<String, List<Integer>> g : groups.entrySet()) {
            boolean[] mask = new boolean[df.getRowCount()];
            for (int row : g.getValue()) mask[row] = true;
            DataFrame part = df.copy();
            part.keepRows(mask);
            GraphSpec panel;
            try {
                panel = b.build(part, df);
            } catch (IllegalArgumentException tooFew) {
                // A mistyped name fails for every panel and is reported below; a group
                // that is merely too small must not take the others down with it.
                skipped.add(g.getKey());
                if (skipped.size() == groups.size()) throw tooFew;
                continue;
            }
            if (title.isEmpty()) title = panel.getTitle();
            GraphCommands.applyOptions(cmd, panel);
            panel.setTitle(g.getKey()).setSubtitle("").setNote("");
            panels.add(panel);
        }
        if (!skipped.isEmpty() && context != null) {
            context.log("note: too few observations to draw " + by + ": " + String.join(", ", skipped));
        }
        GraphSpec spec = new GraphSpec();
        spec.setTitle(title);
        spec.setPainter(new GroupPainters.Panels(panels));
        GraphCommands.applyOptions(cmd, spec);
        return spec;
    }

    // =====================================================================
    // scatter / line
    // =====================================================================

    public static GraphSpec scatter(DataFrame df, DataFrame full, List<String> vars, String over,
                                    boolean fitAll, boolean fitGroups) {
        return points(df, full, vars, over, GraphLayer.Kind.SCATTER, fitAll, fitGroups);
    }

    public static GraphSpec line(DataFrame df, DataFrame full, List<String> vars, String over) {
        return points(df, full, vars, over, GraphLayer.Kind.LINE, false, false);
    }

    private static GraphSpec points(DataFrame df, DataFrame full, List<String> vars, String over,
                                    GraphLayer.Kind kind, boolean fitAll, boolean fitGroups) {
        String word = kind == GraphLayer.Kind.LINE ? "line" : "scatter";
        if (vars.size() < 2) throw new IllegalArgumentException("syntax: " + word + " yvar xvar\nr(102);");
        for (String v : vars) CommandSupport.requireNumeric(df, v);
        String x = vars.get(vars.size() - 1);
        List<String> ys = vars.subList(0, vars.size() - 1);
        if (over != null && ys.size() > 1) {
            throw new IllegalArgumentException("only one y variable allowed with over()\nr(103);");
        }
        GraphSpec spec = new GraphSpec();
        spec.setXTitle(x).setYTitle(ys.size() == 1 ? ys.get(0) : "");
        spec.setTitle(GraphText.format(kind == GraphLayer.Kind.LINE ? "%s over %s" : "%s vs %s", String.join(", ", ys), x));
        if (over == null) {
            for (int k = 0; k < ys.size(); k++) {
                add(spec, TwowayBuilder.buildLayer(df, kind, ys.get(k), x), k, ys.get(k));
            }
            if (ys.size() == 1 && kind == GraphLayer.Kind.SCATTER && (fitAll || fitGroups)) {
                GraphLayer fit = fitOrNull(df, ys.get(0), x);
                if (fit != null) add(spec, fit, 1, fit.getLegendLabel());
            }
            return spec;
        }
        String y = ys.get(0);
        List<String> labels = new ArrayList<>(groups(full, over, MAX_COLOUR_GROUPS, "over()").keySet());
        Map<String, List<Integer>> rows = groups(df, over, MAX_COLOUR_GROUPS, "over()");
        for (int g = 0; g < labels.size(); g++) {
            List<Integer> r = rows.get(labels.get(g));
            if (r == null) continue;
            DataFrame part = subset(df, r);
            GraphLayer layer;
            try {
                layer = TwowayBuilder.buildLayer(part, kind, y, x);
            } catch (IllegalArgumentException noPairs) {
                continue;
            }
            add(spec, layer, g, labels.get(g));
            if (fitGroups) {
                GraphLayer fit = fitOrNull(part, y, x);
                if (fit != null) add(spec, fit, g, labels.get(g));
            }
        }
        if (spec.isEmpty()) throw new IllegalArgumentException("no observations\nr(2000);");
        return spec;
    }

    private static void add(GraphSpec spec, GraphLayer layer, int colour, String label) {
        spec.addLayer(layer);
        layer.setColorIndex(colour);
        layer.setLegendLabel(label);
        layer.setGrouped(true);
    }

    private static GraphLayer fitOrNull(DataFrame df, String y, String x) {
        try {
            return TwowayBuilder.buildLayer(df, GraphLayer.Kind.LFIT, y, x);
        } catch (RuntimeException degenerate) {
            // A group with one point or a constant x has no line; its points still count.
            return null;
        }
    }

    // =====================================================================
    // histogram / kdensity
    // =====================================================================

    enum HistogramScale { FREQUENCY, PERCENT, DENSITY }

    private static HistogramScale histogramScale(ParsedCommand cmd) {
        if (cmd.hasOption("percent")) return HistogramScale.PERCENT;
        if (cmd.hasOption("density")) return HistogramScale.DENSITY;
        return HistogramScale.FREQUENCY;
    }

    private static int binsOption(ParsedCommand cmd) {
        Integer b = intOption(cmd, "bins");
        if (b == null) b = intOption(cmd, "bin");
        if (b == null) return DEFAULT_BINS;
        if (b < 1 || b > 500) throw new IllegalArgumentException("bins() must be between 1 and 500\nr(198);");
        return b;
    }

    public static GraphSpec histogram(DataFrame df, DataFrame full, String var, String over, int bins,
                                      HistogramScale scale) {
        CommandSupport.requireNumeric(df, var);
        double[] all = GraphStats.sortedFinite(GraphCommands.column(full, var));
        if (all.length == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        double lo = all[0];
        double hi = all[all.length - 1];
        if (!(hi > lo)) {
            lo -= 1;
            hi += 1;
        }
        double width = (hi - lo) / bins;
        double[] col = GraphCommands.column(df, var);
        List<String> labels = over == null ? Collections.singletonList("")
                : new ArrayList<>(groups(full, over, MAX_COLOUR_GROUPS, "over()").keySet());
        Map<String, List<Integer>> rows = over == null ? null : groups(df, over, MAX_COLOUR_GROUPS, "over()");
        String yTitle = scale == HistogramScale.PERCENT ? GraphText.of("Percent")
                : GraphText.of(scale == HistogramScale.DENSITY ? "Density" : "Frequency");
        GraphSpec spec = new GraphSpec().setTitle(var).setXTitle(var).setYTitle(yTitle);
        double top = 0;
        for (int g = 0; g < labels.size(); g++) {
            double[] v = GraphStats.sortedFinite(over == null ? col : pick(col, rows.get(labels.get(g))));
            if (v.length == 0) continue;
            int[] counts = com.ccs.statisticstudio.graph.LegacyGraphs.binCounts(v, lo, hi, bins);
            double[] at = new double[bins];
            double[] y = new double[bins];
            for (int i = 0; i < bins; i++) {
                at[i] = lo + (i + 0.5) * width;
                y[i] = scale == HistogramScale.PERCENT ? 100.0 * counts[i] / v.length
                        : scale == HistogramScale.DENSITY ? counts[i] / (v.length * width) : counts[i];
                top = Math.max(top, y[i]);
            }
            GraphLayer bars = new GraphLayer(GraphLayer.Kind.BAR, var, var);
            bars.setData(at, y);
            bars.setBarWidth(width * (over == null ? 0.94 : 1.0));
            bars.setFillAlpha(over == null ? 0.45f : 0.38f);
            bars.setValueLabels(over == null && scale == HistogramScale.FREQUENCY && bins <= 15);
            add(spec, bars, g, over == null ? yTitle : labels.get(g));
        }
        if (spec.isEmpty()) throw new IllegalArgumentException("no observations\nr(2000);");
        spec.setRanges(lo, hi, 0, top * 1.12);
        return spec;
    }

    /** One density curve per group. */
    public static GraphSpec kdensity(DataFrame df, DataFrame full, String var, String over,
                                     GraphStats.Kernel kernel, Double bw, int points) {
        CommandSupport.requireNumeric(df, var);
        double[] col = GraphCommands.column(df, var);
        List<String> labels = new ArrayList<>(groups(full, over, MAX_COLOUR_GROUPS, "over()").keySet());
        Map<String, List<Integer>> rows = groups(df, over, MAX_COLOUR_GROUPS, "over()");
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(KDE_TITLE)).setXTitle(var).setYTitle(GraphText.of("Density"));
        for (int g = 0; g < labels.size(); g++) {
            double[] v = GraphStats.sortedFinite(pick(col, rows.get(labels.get(g))));
            double h = v.length < 2 ? 0 : bw != null ? bw : GraphStats.defaultBandwidth(v);
            if (!(h > 0)) continue;
            // Past the data by the kernel's reach, so each curve comes down to zero.
            double[] at = GraphStats.grid(v[0] - 2.5 * h, v[v.length - 1] + 2.5 * h, points > 1 ? points : 100);
            GraphLayer curve = new GraphLayer(GraphLayer.Kind.AREA, var, var);
            curve.setData(at, GraphStats.kde(v, at, kernel, h));
            add(spec, curve, g, labels.get(g));
        }
        if (spec.isEmpty()) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        spec.setNote(GraphText.format("kernel = %s", kernel.token));
        return spec;
    }

    // =====================================================================
    // box / violin
    // =====================================================================

    /** Values of {@code vars} split by the categories of {@code over}: {@code [var][category]}. */
    private static double[][][] split(DataFrame df, List<String> vars, List<String> cats, String over) {
        Map<String, List<Integer>> rows = over == null ? null : categoryRows(df, over);
        double[][][] out = new double[vars.size()][cats.size()][];
        for (int k = 0; k < vars.size(); k++) {
            CommandSupport.requireNumeric(df, vars.get(k));
            double[] col = GraphCommands.column(df, vars.get(k));
            for (int c = 0; c < cats.size(); c++) {
                out[k][c] = GraphStats.sortedFinite(over == null ? col : pick(col, rows.get(cats.get(c))));
            }
        }
        return out;
    }

    private static List<String> categories(DataFrame full, String over) {
        return over == null ? Collections.singletonList("")
                : new ArrayList<>(categoryRows(full, over).keySet());
    }

    /** Groups for an axis: plain values, because the axis title already names the variable. */
    private static Map<String, List<Integer>> categoryRows(DataFrame df, String var) {
        Map<String, List<Integer>> rows = GraphCommands.groupRows(df, var);
        if (rows.size() > MAX_CATEGORIES) throw tooMany(var, rows.size(), MAX_CATEGORIES, "over()");
        return rows;
    }

    private static void requireSome(double[][][] values, List<String> vars, String syntax) {
        if (vars.isEmpty()) throw new IllegalArgumentException("syntax: " + syntax + "\nr(100);");
        for (double[][] perVar : values) for (double[] v : perVar) if (v.length > 0) return;
        throw new IllegalArgumentException("no observations\nr(2000);");
    }

    /** Whiskers reach the last value within 1.5 IQR; quartiles as in summarize, detail. */
    static double[] boxStats(double[] sorted) {
        return com.ccs.statisticstudio.graph.LegacyGraphs.fiveNumber(sorted);
    }

    public static GraphSpec box(DataFrame df, DataFrame full, List<String> vars, String over, boolean horizontal) {
        List<String> cats = categories(full, over);
        double[][][] v = split(df, vars, cats, over);
        requireSome(v, vars, "graph box varlist [, over(varname)]");
        double[][][] stats = new double[vars.size()][cats.size()][];
        double[][][] out = new double[vars.size()][cats.size()][];
        for (int k = 0; k < vars.size(); k++) {
            for (int c = 0; c < cats.size(); c++) {
                out[k][c] = new double[0];
                if (v[k][c].length == 0) continue;
                double[] st = boxStats(v[k][c]);
                stats[k][c] = st;
                List<Double> o = new ArrayList<>();
                for (double d : v[k][c]) if (d < st[0] || d > st[4]) o.add(d);
                out[k][c] = toArray(o);
            }
        }
        GraphSpec spec = new GraphSpec().setTitle(comparisonTitle(vars, over));
        if (over != null) spec.setXTitle(over);
        spec.setPainter(new GroupPainters.Boxes(cats.toArray(new String[0]), vars.toArray(new String[0]), stats, out,
                horizontal, vars.size() == 1 ? vars.get(0) : ""));
        return spec;
    }

    public static GraphSpec violin(DataFrame df, DataFrame full, List<String> vars, String over) {
        List<String> cats = categories(full, over);
        double[][][] v = split(df, vars, cats, over);
        requireSome(v, vars, "graph violin varlist [, over(varname)]");
        double[][][] at = new double[vars.size()][cats.size()][];
        double[][][] den = new double[vars.size()][cats.size()][];
        double[][][] stats = new double[vars.size()][cats.size()][];
        boolean any = false;
        for (int k = 0; k < vars.size(); k++) {
            for (int c = 0; c < cats.size(); c++) {
                double[] x = v[k][c];
                double h = x.length < 2 ? 0 : GraphStats.defaultBandwidth(x);
                if (!(h > 0)) continue;
                at[k][c] = GraphStats.grid(x[0], x[x.length - 1], VIOLIN_POINTS);
                den[k][c] = GraphStats.kde(x, at[k][c], GraphStats.Kernel.GAUSSIAN, h);
                stats[k][c] = boxStats(x);
                any = true;
            }
        }
        if (!any) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        GraphSpec spec = new GraphSpec().setTitle(comparisonTitle(vars, over));
        if (over != null) spec.setXTitle(over);
        spec.setPainter(new GroupPainters.Violin(cats.toArray(new String[0]), vars.toArray(new String[0]), at, den,
                stats, vars.size() == 1 ? vars.get(0) : ""));
        return spec;
    }

    private static String comparisonTitle(List<String> vars, String over) {
        String v = String.join(", ", vars);
        return over == null ? v : GraphText.format("%s by %s", v, over);
    }

    // =====================================================================
    // pyramid
    // =====================================================================

    /** {@code vars}: the category or binned variable and, optionally, one to add up. */
    public static GraphSpec pyramid(DataFrame df, List<String> vars, String over, Integer bins, boolean percent) {
        if (vars.isEmpty() || vars.size() > 2 || over == null) {
            throw new IllegalArgumentException(
                    "syntax: graph pyramid varname [totalvar], over(groupvar) [bins(#) percent]\nr(198);");
        }
        Map<String, List<Integer>> sides = groups(df, over, MAX_CATEGORIES, "over()");
        if (sides.size() != 2) {
            throw new IllegalArgumentException("over() must have exactly two groups; " + over + " has "
                    + sides.size() + "\nr(420);");
        }
        int[] cat = new int[df.getRowCount()];
        String[] labels = pyramidRows(df, vars.get(0), bins, cat);
        double[] total = null;
        if (vars.size() == 2) {
            CommandSupport.requireNumeric(df, vars.get(1));
            total = GraphCommands.column(df, vars.get(1));
        }
        double[][] v = new double[2][labels.length];
        int k = 0;
        for (List<Integer> rows : sides.values()) {
            double sum = 0;
            for (int row : rows) {
                if (cat[row] < 0) continue;
                double add = total == null ? 1 : total[row];
                if (Double.isNaN(add)) continue;
                if (add < 0) throw new IllegalArgumentException(vars.get(1) + " must be non-negative\nr(411);");
                v[k][cat[row]] += add;
                sum += add;
            }
            if (percent && sum > 0) for (int c = 0; c < labels.length; c++) v[k][c] *= 100 / sum;
            k++;
        }
        GraphSpec spec = new GraphSpec().setTitle(comparisonTitle(vars.subList(0, 1), over));
        spec.setYTitle(vars.get(0));
        String unit = percent ? GraphText.of("Percent of group") : total == null ? GraphText.of("Frequency")
                : GraphText.format("Sum of %s", vars.get(1));
        spec.setPainter(new GroupPainters.Pyramid(labels, sides.keySet().toArray(new String[0]), v, unit));
        return spec;
    }

    /** Assigns each row to a pyramid row, by value for a few categories and by bin otherwise. */
    private static String[] pyramidRows(DataFrame df, String var, Integer bins, int[] cat) {
        Series s = df.getColumn(var);
        if (s == null) throw new IllegalArgumentException("variable " + var + " not found\nr(111);");
        java.util.Arrays.fill(cat, -1);
        double[] sorted = s.isNumeric() ? GraphStats.sortedFinite(GraphCommands.column(df, var)) : null;
        int distinct = 0;
        boolean integers = true;
        if (sorted != null) {
            for (int i = 0; i < sorted.length; i++) {
                if (i == 0 || sorted[i] != sorted[i - 1]) distinct++;
                integers &= sorted[i] == Math.rint(sorted[i]);
            }
        }
        boolean labelled = sorted != null && sorted.length > 0
                && s.getMeta().getLabelForValue(sorted[0]) != null;
        if (sorted == null || labelled || (bins == null && integers && distinct <= 12)) {
            Map<String, List<Integer>> rows = GraphCommands.groupRows(df, var);
            if (rows.size() > MAX_CATEGORIES) throw tooMany(var, rows.size(), MAX_CATEGORIES, "the pyramid");
            int c = 0;
            for (List<Integer> r : rows.values()) {
                for (int row : r) cat[row] = c;
                c++;
            }
            return rows.keySet().toArray(new String[0]);
        }
        if (sorted.length == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        int want = bins == null ? 12 : bins;
        if (want < 2 || want > MAX_CATEGORIES) {
            throw new IllegalArgumentException("bins() must be between 2 and " + MAX_CATEGORIES + "\nr(198);");
        }
        double lo = sorted[0];
        double hi = sorted[sorted.length - 1];
        // Round class limits (20, 25, 30) read better than exactly the number asked for.
        double[] ticks = GraphRenderer.niceTicks(lo, hi, want);
        double step = ticks.length > 1 ? ticks[1] - ticks[0] : Math.max(1, hi - lo);
        if (integers) step = Math.max(1, Math.rint(step));
        double start = Math.floor(lo / step + 1e-9) * step;
        int n = (int) Math.floor((hi - start) / step + 1e-9) + 1;
        String[] labels = new String[n];
        for (int c = 0; c < n; c++) {
            double a = start + c * step;
            double b = integers ? a + step - 1 : a + step;
            String from = GraphRenderer.formatTick(a);
            String to = GraphRenderer.formatTick(b);
            labels[c] = from.equals(to) ? from : from + "\u2013" + to;
        }
        double[] col = GraphCommands.column(df, var);
        for (int i = 0; i < cat.length; i++) {
            if (Double.isNaN(col[i])) continue;
            cat[i] = Math.max(0, Math.min(n - 1, (int) Math.floor((col[i] - start) / step + 1e-9)));
        }
        return labels;
    }

    // =====================================================================
    // heat map
    // =====================================================================

    /** Correlations between {@code vars}, or between all numeric variables when it is empty. */
    public static GraphSpec heatmap(DataFrame df, List<String> vars, boolean half, boolean listwise) {
        List<String> names = new ArrayList<>(vars);
        if (names.isEmpty()) {
            for (Series s : df.getColumns()) if (s.isNumeric()) names.add(s.getName());
        }
        if (names.size() < 2) {
            throw new IllegalArgumentException("graph heatmap needs at least two variables\nr(102);");
        }
        if (names.size() > MAX_HEATMAP) {
            throw new IllegalArgumentException("graph heatmap shows at most " + MAX_HEATMAP + " variables; "
                    + names.size() + " specified\nr(103);");
        }
        int k = names.size();
        double[][] cols = new double[k][];
        for (int j = 0; j < k; j++) {
            CommandSupport.requireNumeric(df, names.get(j));
            cols[j] = GraphCommands.column(df, names.get(j));
        }
        if (listwise) {
            for (int i = 0; i < df.getRowCount(); i++) {
                boolean missing = false;
                for (double[] c : cols) missing |= Double.isNaN(c[i]);
                if (missing) for (double[] c : cols) c[i] = Double.NaN;
            }
        }
        double[][] r = new double[k][k];
        for (int a = 0; a < k; a++) {
            for (int b = a; b < k; b++) {
                r[a][b] = correlation(cols[a], cols[b]);
                r[b][a] = r[a][b];
            }
        }
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(HEATMAP_TITLE));
        spec.setPainter(new GroupPainters.Heatmap(names.toArray(new String[0]), r, half));
        return spec;
    }

    /** Pearson correlation over the pairs where both values are present; NaN when undefined. */
    static double correlation(double[] x, double[] y) {
        int n = 0;
        double mx = 0;
        double my = 0;
        double sxx = 0;
        double syy = 0;
        double sxy = 0;
        for (int i = 0; i < x.length; i++) {
            if (Double.isNaN(x[i]) || Double.isNaN(y[i])) continue;
            n++;
            double dx = x[i] - mx;
            double dy = y[i] - my;
            mx += dx / n;
            my += dy / n;
            sxx += dx * (x[i] - mx);
            syy += dy * (y[i] - my);
            sxy += dx * (y[i] - my);
        }
        if (n < 2 || !(sxx > 0) || !(syy > 0)) return Double.NaN;
        return Math.max(-1, Math.min(1, sxy / Math.sqrt(sxx * syy)));
    }

    // =====================================================================
    // bar with two over() options
    // =====================================================================

    /**
     * {@code graph bar} with a second {@code over()}, {@code stack} or {@code percent}. As
     * in Stata the first {@code over()} varies fastest: its groups are the coloured bars
     * inside each category of the second.
     */
    public static GraphSpec bars(DataFrame df, DataFrame full, String list, List<String> overs, boolean horizontal,
                                 boolean stacked, boolean percent) {
        List<GraphCommands.BarSeries> stats = GraphCommands.parseBarList(list);
        for (GraphCommands.BarSeries b : stats) CommandSupport.requireNumeric(df, b.var);
        if (overs.size() > 2) throw new IllegalArgumentException("at most two over() options allowed\nr(198);");
        boolean two = overs.size() == 2;
        if (two && stats.size() > 1) {
            throw new IllegalArgumentException("only one variable allowed with two over() options\nr(103);");
        }
        if (overs.isEmpty() && stats.isEmpty()) {
            throw new IllegalArgumentException("varlist required, or specify over()\nr(100);");
        }
        String catVar = overs.isEmpty() ? null : overs.get(overs.size() - 1);
        List<String> cats = categories(full, catVar);
        String[] names;
        double[][] v;
        String unit;
        if (two) {
            names = groups(full, overs.get(0), MAX_COLOUR_GROUPS, "over()").keySet().toArray(new String[0]);
            Map<String, List<Integer>> inner = groups(df, overs.get(0), MAX_COLOUR_GROUPS, "over()");
            Map<String, List<Integer>> outer = categoryRows(df, catVar);
            double[] col = stats.isEmpty() ? null : GraphCommands.column(df, stats.get(0).var);
            v = new double[names.length][cats.size()];
            int total = 0;
            for (int c = 0; c < cats.size(); c++) {
                java.util.Set<Integer> inCat = new java.util.HashSet<>(rowsOf(outer, cats.get(c)));
                for (int k = 0; k < names.length; k++) {
                    List<Integer> cell = new ArrayList<>();
                    for (int row : rowsOf(inner, names[k])) if (inCat.contains(row)) cell.add(row);
                    total += cell.size();
                    v[k][c] = col == null ? cell.size()
                            : cell.isEmpty() ? Double.NaN : GraphStats.statistic(stats.get(0).stat, pick(col, cell));
                }
            }
            if (col == null && !percent) {
                for (double[] row : v) for (int c = 0; c < row.length; c++) row[c] *= 100.0 / Math.max(1, total);
            }
            unit = col == null ? GraphText.of("percent") : stats.get(0).label();
        } else {
            Map<String, List<Integer>> outer = catVar == null ? null : categoryRows(df, catVar);
            int ns = Math.max(1, stats.size());
            names = new String[ns];
            v = new double[ns][cats.size()];
            int total = 0;
            if (stats.isEmpty()) for (List<Integer> r : outer.values()) total += r.size();
            for (int k = 0; k < ns; k++) {
                names[k] = stats.isEmpty() ? GraphText.of("percent") : stats.get(k).label();
                double[] col = stats.isEmpty() ? null : GraphCommands.column(df, stats.get(k).var);
                for (int c = 0; c < cats.size(); c++) {
                    List<Integer> r = outer == null ? null : rowsOf(outer, cats.get(c));
                    if (col == null) v[k][c] = 100.0 * r.size() / Math.max(1, total);
                    else v[k][c] = GraphStats.statistic(stats.get(k).stat, r == null ? col : pick(col, r));
                }
            }
            unit = ns == 1 ? names[0] : "";
        }
        if (percent) {
            for (int c = 0; c < cats.size(); c++) {
                double sum = 0;
                for (double[] row : v) if (!Double.isNaN(row[c])) sum += Math.abs(row[c]);
                if (sum > 0) for (double[] row : v) row[c] *= 100 / sum;
            }
            unit = GraphText.of("percent");
        }
        GraphSpec spec = new GraphSpec();
        if (catVar != null) spec.setXTitle(catVar);
        ChartPainters.Bar painter =
                new ChartPainters.Bar(cats.toArray(new String[0]), names, v, horizontal, unit, stacked);
        // Shares of a whole end at 100; padding the axis beyond it would suggest otherwise.
        if (percent && stacked) painter.fixValueRange(new double[]{0, 100});
        spec.setPainter(painter);
        return spec;
    }

    private static List<Integer> rowsOf(Map<String, List<Integer>> groups, String label) {
        List<Integer> r = groups.get(label);
        return r == null ? Collections.emptyList() : r;
    }

    // =====================================================================
    // helpers
    // =====================================================================

    /** The variable named by {@code option(...)}, or null when the option is absent. */
    static String single(ParsedCommand cmd, String option, DataFrame df) {
        List<String> all = all(cmd, option, df);
        if (all.isEmpty()) return null;
        if (all.size() > 1) {
            throw new IllegalArgumentException("only one " + option + "() variable allowed here\nr(198);");
        }
        return all.get(0);
    }

    /** The variables of every {@code option(...)}, in the order they were typed. */
    static List<String> all(ParsedCommand cmd, String option, DataFrame df) {
        List<String> out = new ArrayList<>();
        String prefix = option + "(";
        for (String o : cmd.getOptions()) {
            if (!o.toLowerCase(Locale.ROOT).startsWith(prefix) || !o.endsWith(")")) continue;
            String v = o.substring(prefix.length(), o.length() - 1);
            int comma = v.indexOf(',');
            if (comma >= 0) v = v.substring(0, comma);
            for (String name : v.trim().split("\\s+")) {
                if (name.isEmpty()) throw new IllegalArgumentException(option + "() requires a variable\nr(100);");
                Series s = df.getColumn(name);
                if (s == null) throw new IllegalArgumentException("variable " + name + " not found\nr(111);");
                out.add(s.getName());
            }
        }
        return out;
    }

    /**
     * Rows of each group, labelled for a reader: a value label or string as it is, a bare
     * number together with its variable, since "0" and "1" in a legend explain nothing.
     */
    static Map<String, List<Integer>> groups(DataFrame df, String var, int max, String what) {
        Map<String, List<Integer>> raw = GraphCommands.groupRows(df, var);
        if (raw.size() > max) throw tooMany(var, raw.size(), max, what);
        Series s = df.getColumn(var);
        Map<String, List<Integer>> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<Integer>> e : raw.entrySet()) {
            int row = e.getValue().get(0);
            boolean bare = s.isNumeric() && s.getMeta().getLabelForValue(s.getDouble(row)) == null;
            out.put(bare ? valueLabel(s, row) : e.getKey(), e.getValue());
        }
        return out;
    }

    /** {@code Foreign} for a labelled value or a string, {@code foreign = 1} for a bare number. */
    static String valueLabel(Series s, int row) {
        String text = s.getString(row);
        if (!s.isNumeric() || s.getMeta().getLabelForValue(s.getDouble(row)) != null) return text;
        return s.getName() + " = " + text;
    }

    private static IllegalArgumentException tooMany(String var, int found, int max, String what) {
        return new IllegalArgumentException(var + " has " + found + " distinct values; " + what
                + " allows at most " + max + "\nr(149);");
    }

    static double[] pick(double[] col, List<Integer> rows) {
        if (rows == null) return new double[0];
        double[] out = new double[rows.size()];
        for (int i = 0; i < out.length; i++) out[i] = col[rows.get(i)];
        return out;
    }

    private static DataFrame subset(DataFrame df, List<Integer> rows) {
        boolean[] mask = new boolean[df.getRowCount()];
        for (int r : rows) mask[r] = true;
        DataFrame part = df.copy();
        part.keepRows(mask);
        return part;
    }

    static double[] toArray(List<Double> v) {
        double[] out = new double[v.size()];
        for (int i = 0; i < out.length; i++) out[i] = v.get(i);
        return out;
    }

    private static String first(List<String> vars, String syntax) {
        if (vars.isEmpty()) throw new IllegalArgumentException("syntax: " + syntax + "\nr(102);");
        return vars.get(0);
    }

    static Integer intOption(ParsedCommand cmd, String name) {
        return GraphCommands.intOption(cmd, name);
    }
}
