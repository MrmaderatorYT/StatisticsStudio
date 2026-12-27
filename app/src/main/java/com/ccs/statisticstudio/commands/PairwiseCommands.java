package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.general;
import static com.ccs.statisticstudio.commands.CommandTools.paragraph;
import static com.ccs.statisticstudio.commands.CommandTools.table;

import com.ccs.statisticstudio.engine.LinearModels;
import com.ccs.statisticstudio.engine.MultipleComparisons;
import com.ccs.statisticstudio.engine.MultipleComparisons.Method;
import com.ccs.statisticstudio.engine.MultipleComparisons.Pair;
import com.ccs.statisticstudio.graph.ChartPainters;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** {@code pwmean} and {@code dunntest}: which groups differ, allowing for the number of pairs. */
public final class PairwiseCommands {

    private static final String GRAPH_TITLE = "Pairwise comparisons";
    private static final int MAX_GROUPS = 30;
    private static final int MAX_DRAWN = 45;

    private PairwiseCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "pwmean":
                handlePwmean(cmd, context);
                return true;
            case "dunntest":
                handleDunn(cmd, context);
                return true;
            default:
                return false;
        }
    }

    /** The two variables, from {@code y, over(g)}, {@code y, by(g)} or {@code y g}. */
    private static String[] variables(ParsedCommand cmd, DataFrame df, String syntax) {
        String by = cmd.getOptionValue("over");
        if (by == null) by = cmd.getOptionValue("by");
        List<String> vars = cmd.getVarList();
        if (by == null && vars.size() == 2) by = vars.get(1);
        else if (vars.size() != 1) by = null;
        if (by == null) throw new IllegalArgumentException(syntax);
        List<String> found = CommandSupport.expandVarList(Arrays.asList(vars.get(0), by.trim()), df);
        CommandSupport.requireVars(df, found);
        if (found.size() != 2) throw new IllegalArgumentException(syntax);
        CommandSupport.requireNumeric(df, found.get(0));
        return found.toArray(new String[0]);
    }

    private static Method method(ParsedCommand cmd, String option, Method fallback, Method... allowed) {
        String name = cmd.getOptionValue(option);
        if (name == null) return fallback;
        Method m = Method.parse(name);
        List<Method> fits = allowed.length == 0 ? Arrays.asList(Method.values()) : Arrays.asList(allowed);
        if (m != null && fits.contains(m)) return m;
        StringBuilder sb = new StringBuilder();
        for (Method f : fits) sb.append(sb.length() > 0 ? ", " : "").append(f.option);
        throw new IllegalArgumentException(option + "(" + name + ") invalid; use " + sb + "\nr(198);");
    }

    private static void checkGroups(int groups) {
        if (groups < 2) throw new IllegalArgumentException("fewer than 2 groups with observations\nr(2000);");
        if (groups > MAX_GROUPS) {
            throw new IllegalArgumentException("too many groups: " + groups + ", at most " + MAX_GROUPS
                    + " can be compared in pairs\nr(134);");
        }
    }

    // ------------------------------------------------------------------ means

    private static void handlePwmean(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        String[] v = variables(cmd, df, "syntax: pwmean varname, over(groupvar) [mcompare(tukey|bonferroni|holm|"
                + "sidak|scheffe|noadjust) unequal graph]\nr(198);");
        Method method = method(cmd, "mcompare", Method.TUKEY);
        LinearModels.OnewayResult r = LinearModels.oneway(df, v[0], v[1]);
        means(cmd, context, r, method, cmd.hasOption("unequal"));
        if (cmd.hasOption("graph")) draw(cmd, context, r, method, cmd.hasOption("unequal"));
    }

    /** The table of {@code pwmean}, also printed by {@code oneway} with the name of a correction. */
    static void means(ParsedCommand cmd, ExecutionContext context, LinearModels.OnewayResult r, Method method,
                      boolean unequal) {
        checkGroups(r.groupStats.size());
        double level = NonparamCommands.level(cmd) / 100;
        List<Pair> pairs = MultipleComparisons.means(r.groupStats, method, unequal, level);
        boolean intervals = method != Method.HOLM;
        StringBuilder sb = new StringBuilder("\nPairwise comparisons of means: ").append(r.depVar).append(" over ")
                .append(r.groupVar).append("\n\n");
        sb.append(CommandTools.header("Correction: " + title(method, unequal), "Number of obs", String.valueOf(r.nObs)));
        sb.append(CommandTools.header("Variances: " + (unequal ? "each pair's own" : "assumed equal"),
                "Comparisons", String.valueOf(pairs.size()))).append('\n');

        List<String[]> groups = new ArrayList<>();
        for (int i = 0; i < r.groupStats.size(); i++) {
            double[] s = r.groupStats.get(i);
            groups.add(new String[]{CommandTools.clip(r.groupLabels.get(i), 20), general(s[0]), general(s[1]),
                    general(s[2])});
        }
        sb.append(table(Arrays.asList(CommandTools.clip(r.groupVar, 20), "Mean", "Std. dev.", "Obs"), groups, true))
                .append('\n');

        List<String[]> rows = new ArrayList<>();
        double[][] matrix = new double[pairs.size()][];
        for (int i = 0; i < pairs.size(); i++) {
            Pair p = pairs.get(i);
            String[] row = new String[intervals ? 7 : 5];
            row[0] = pairName(r.groupLabels, p);
            row[1] = general(p.difference);
            row[2] = general(p.stdError);
            row[3] = number(p.statistic, 2);
            row[4] = number(p.p, 3);
            if (intervals) {
                row[5] = general(p.low);
                row[6] = general(p.high);
            }
            rows.add(row);
            matrix[i] = new double[]{p.difference, p.stdError, p.statistic, p.p, p.low, p.high};
        }
        String percent = general(100 * level) + "%";
        List<String> head = intervals
                ? Arrays.asList(CommandTools.clip(r.groupVar, 20), "Difference", "Std. err.", "t", "P>|t|",
                percent + " from", "to")
                : Arrays.asList(CommandTools.clip(r.groupVar, 20), "Difference", "Std. err.", "t", "P>|t|");
        sb.append(table(head, rows, true));
        if (!intervals) {
            sb.append(paragraph(context, "Holm's method adjusts the p-values only; for intervals use mcompare(tukey) "
                    + "or mcompare(bonferroni)."));
        }
        context.log(sb.toString());
        store(context, pairs, matrix, r.nObs, r.groupStats.size(), method);

        Finding f = finding(cmd, r.depVar, r.groupVar, r.groupLabels, pairs, method, 1 - level);
        f.with("unequal", unequal ? 1 : 0);
        if (!unequal) f.with("bartlett", r.bartlettP);
        Explain.remember(context, f);
    }

    private static String title(Method method, boolean unequal) {
        return method == Method.TUKEY && unequal ? "Tukey (Games-Howell)" : method.title;
    }

    private static String number(double v, int digits) {
        return Double.isNaN(v) ? "." : String.format(Locale.US, "%." + digits + "f", v);
    }

    private static String pairName(List<String> labels, Pair p) {
        return CommandTools.clip(labels.get(p.b), 14) + " vs " + CommandTools.clip(labels.get(p.a), 14);
    }

    private static void store(ExecutionContext context, List<Pair> pairs, double[][] matrix, int n, int groups,
                              Method method) {
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", n);
        ret.setR("k_groups", groups);
        ret.setR("k_pairs", pairs.size());
        ret.setRMacro("mcompare", method.option);
        ret.setRMatrix("table", matrix);
    }

    private static Finding finding(ParsedCommand cmd, String var, String by, List<String> labels, List<Pair> pairs,
                                   Method method, double alpha) {
        List<Pair> order = new ArrayList<>(pairs);
        order.sort((x, y) -> Double.compare(x.p, y.p));
        Finding f = new Finding(Finding.Kind.PAIRS, cmd.getRawCommand()).with("var", var).with("by", by)
                .with("pairs", pairs.size()).with("groups", labels.size()).with("method", method.title)
                .with("adjusted", method == Method.NONE ? 0 : 1).with("level", 1 - alpha);
        int differ = 0;
        for (Pair p : order) {
            if (!(p.p < alpha)) break;
            if (differ < 4) {
                boolean up = p.difference >= 0;
                f.with("high" + differ, labels.get(up ? p.b : p.a)).with("low" + differ, labels.get(up ? p.a : p.b))
                        .with("d" + differ, Math.abs(p.difference)).with("p" + differ, p.p);
            }
            differ++;
        }
        return f.with("differ", differ).with("smallest", order.get(0).p);
    }

    private static void draw(ParsedCommand cmd, ExecutionContext context, LinearModels.OnewayResult r, Method method,
                             boolean unequal) {
        double percent = NonparamCommands.level(cmd);
        List<Pair> pairs = MultipleComparisons.means(r.groupStats, method, unequal, percent / 100);
        if (method == Method.HOLM) {
            throw new IllegalArgumentException("Holm's method has no intervals to draw; use mcompare(tukey) or "
                    + "mcompare(bonferroni)\nr(198);");
        }
        if (pairs.size() > MAX_DRAWN) {
            throw new IllegalArgumentException("too many pairs to draw: " + pairs.size() + ", at most " + MAX_DRAWN
                    + "\nr(134);");
        }
        int m = pairs.size();
        String[] names = new String[m];
        double[] mid = new double[m];
        double[] low = new double[m];
        double[] high = new double[m];
        for (int i = 0; i < m; i++) {
            Pair p = pairs.get(i);
            names[i] = pairName(r.groupLabels, p);
            mid[i] = p.difference;
            low[i] = p.low;
            high[i] = p.high;
        }
        GraphSpec spec = new GraphSpec();
        spec.setPainter(new ChartPainters.Interval(names, mid, low, high, true, false, 0.0,
                GraphText.format("Difference in mean %s with %s%% CI", r.depVar, general(percent))));
        spec.setTitle(GraphText.of(GRAPH_TITLE));
        spec.setSubtitle(GraphText.format("An interval that crosses zero leaves the difference in doubt"));
        spec.setNote(GraphText.format("Correction: %s", GraphText.of(title(method, unequal))));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    // ------------------------------------------------------------------ ranks

    private static void handleDunn(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        String[] v = variables(cmd, df,
                "syntax: dunntest varname, by(groupvar) [ma(holm|bonferroni|sidak|noadjust)]\nr(198);");
        Method method = method(cmd, "ma", Method.HOLM, Method.HOLM, Method.BONFERRONI, Method.SIDAK, Method.NONE);
        double alpha = 1 - NonparamCommands.level(cmd) / 100;
        double[] values = GraphCommands.column(df, v[0]);
        List<String> labels = new ArrayList<>();
        List<double[]> groups = new ArrayList<>();
        int n = 0;
        for (Map.Entry<String, List<Integer>> e : GraphCommands.groupRows(df, v[1]).entrySet()) {
            double[] g = e.getValue().stream().mapToDouble(i -> values[i]).filter(x -> !Double.isNaN(x)).toArray();
            if (g.length == 0) continue;
            labels.add(e.getKey());
            groups.add(g);
            n += g.length;
        }
        checkGroups(groups.size());
        List<Pair> pairs = MultipleComparisons.ranks(groups, method);
        StringBuilder sb = new StringBuilder("\nDunn's pairwise comparisons of ranks: ").append(v[0]).append(" by ")
                .append(v[1]).append("\n\n");
        sb.append(CommandTools.header("Correction: " + method.title, "Number of obs", String.valueOf(n)));
        sb.append(CommandTools.header("", "Comparisons", String.valueOf(pairs.size()))).append('\n');
        List<String[]> rows = new ArrayList<>();
        double[][] matrix = new double[pairs.size()][];
        for (int i = 0; i < pairs.size(); i++) {
            Pair p = pairs.get(i);
            rows.add(new String[]{pairName(labels, p), general(p.difference), number(p.statistic, 2), number(p.p, 3)});
            matrix[i] = new double[]{p.difference, p.stdError, p.statistic, p.p};
        }
        sb.append(table(Arrays.asList(CommandTools.clip(v[1], 20), "Rank difference", "z", "P>|z|"), rows, true));
        context.log(sb.toString());
        store(context, pairs, matrix, n, groups.size(), method);
        Explain.remember(context, finding(cmd, v[0], v[1], labels, pairs, method, alpha).with("ranks", 1));
    }
}
