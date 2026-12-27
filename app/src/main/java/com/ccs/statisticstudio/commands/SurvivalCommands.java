package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.clip;
import static com.ccs.statisticstudio.commands.CommandTools.general;
import static com.ccs.statisticstudio.commands.CommandTools.number;
import static com.ccs.statisticstudio.commands.CommandTools.numlist;
import static com.ccs.statisticstudio.commands.CommandTools.paragraph;
import static com.ccs.statisticstudio.commands.CommandTools.table;

import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.Nonparametric;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.Survival;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.graph.StudyPainters;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.AdvancedOutputFormatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Time to an event with incomplete follow-up: {@code stset}, {@code sts}, {@code stsum} and
 * {@code stcox}. As in Stata, {@code stset} leaves its result in the variables _st, _d, _t
 * and _t0, which the other commands read, so it survives saving and sorting.
 */
public final class SurvivalCommands {

    private static final String SURVIVOR_TITLE = "Kaplan-Meier survival estimates";
    private static final String FAILURE_TITLE = "Kaplan-Meier failure estimates";
    private static final String SURVIVOR_AXIS = "Share without the event";
    private static final String FAILURE_AXIS = "Share with the event";
    private static final String TIME_AXIS = "Analysis time";

    private static final String[] ST_VARS = {"_st", "_d", "_t", "_t0"};
    /** More marks than this turn the curve into a hedge. */
    private static final int MAX_MARKS = 150;

    /** The last Cox model with its residuals, for estat phtest. */
    private static final Map<ExecutionContext, Object[]> LAST_COX = Collections.synchronizedMap(new WeakHashMap<>());

    private SurvivalCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "stset":
                handleSet(cmd, context);
                return true;
            case "sts":
                handleSts(cmd, context);
                return true;
            case "stsum":
                handleSum(cmd, context);
                return true;
            case "stcox":
                handleCox(cmd, context);
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ stset

    private static void handleSet(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        if (cmd.hasOption("clear")) {
            for (String v : ST_VARS) if (df.hasColumn(v)) df.dropColumn(v);
            context.setActiveDataFrame(df);
            context.log("(survival-time settings cleared)");
            return;
        }
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            Data d = data(df, null, null);
            context.log(settings(df.getColumn("_d").getMeta().getLabel(), df.getColumn("_t").getMeta().getLabel(),
                    df.getRowCount(), df.getRowCount() - d.time.length, d));
            return;
        }
        if (vars.size() != 1) {
            throw new IllegalArgumentException("syntax: stset timevar [if] [in] [, failure(var[==numlist]) scale(#)]\n"
                    + "r(198);");
        }
        if (cmd.getOptionValue("enter") != null || cmd.getOptionValue("origin") != null
                || cmd.getOptionValue("exit") != null) {
            throw new IllegalArgumentException("enter(), origin() and exit() are not supported: "
                    + "the time must be counted from the start of follow-up\nr(198);");
        }
        String timeVar = vars.get(0);
        Series time = NonparamCommands.numeric(df, timeVar);
        double scale = number(cmd, "scale", 1);
        if (!(scale > 0)) throw new IllegalArgumentException("scale() must be positive\nr(198);");
        requireOneRecordEach(cmd, df);
        Failure failure = Failure.parse(cmd.getOptionValue("failure"), df);
        boolean[] mask = CommandTools.mask(cmd, df, context);

        int n = df.getRowCount();
        double[][] made = new double[4][n];
        int used = 0;
        int notPositive = 0;
        for (int i = 0; i < n; i++) {
            double t = time.getDouble(i);
            boolean ok = mask[i] && !StatMissingValue.isMissing(t);
            if (ok && t <= 0) {
                notPositive++;
                ok = false;
            }
            Boolean event = ok ? failure.at(i) : null;
            ok &= event != null;
            made[0][i] = ok ? 1 : 0;
            made[1][i] = ok ? (event ? 1 : 0) : StatMissingValue.SYSTEM;
            made[2][i] = ok ? t / scale : StatMissingValue.SYSTEM;
            made[3][i] = ok ? 0 : StatMissingValue.SYSTEM;
            if (ok) used++;
        }
        if (used == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        String[] labels = {"1 if the observation is used", failure.text, scale == 1 ? timeVar
                : timeVar + "/" + general(scale), "start of follow-up"};
        for (int v = 0; v < ST_VARS.length; v++) {
            if (df.hasColumn(ST_VARS[v])) df.dropColumn(ST_VARS[v]);
            Series s = new Series(new VariableMeta(ST_VARS[v], ColumnType.NUMERIC), made[v]);
            s.getMeta().setLabel(labels[v]);
            df.addColumn(s);
        }
        context.setActiveDataFrame(df);
        Data d = data(df, null, null);
        String text = settings(labels[1], labels[2], n, n - used, d);
        if (notPositive > 0) text += "(" + notPositive + " excluded because the time is zero or negative)\n";
        if (d.failures == 0) text += "(no failures: check failure())\n";
        context.log(text);
    }

    private static String settings(String failure, String time, int total, int excluded, Data d) {
        double risk = 0;
        double last = 0;
        for (double t : d.time) {
            risk += t;
            last = Math.max(last, t);
        }
        StringBuilder sb = new StringBuilder("\nSurvival-time data settings\n\n");
        sb.append("         Failure event: ").append(failure).append('\n');
        sb.append("Observed time interval: (0, ").append(time).append("]\n");
        String rule = "--------------------------------------------------------------------------\n";
        sb.append(rule);
        sb.append(String.format(Locale.US, "%11d  total observations%n%11d  exclusions%n", total, excluded)).append(rule);
        sb.append(String.format(Locale.US, "%11d  observations remaining, representing%n", d.time.length));
        sb.append(String.format(Locale.US, "%11d  failures%n", d.failures));
        sb.append(String.format(Locale.US, "%11d  followed to the end without failing (censored)%n",
                d.time.length - d.failures));
        sb.append(String.format(Locale.US, "%11s  total analysis time at risk%n", general(risk)));
        sb.append(String.format(Locale.US, "%11s  last observed exit%n", general(last)));
        return sb.toString();
    }

    /** id() is accepted when it only names the subjects; several records of one are not. */
    private static void requireOneRecordEach(ParsedCommand cmd, DataFrame df) {
        String id = cmd.getOptionValue("id");
        if (id == null) return;
        if (!df.hasColumn(id)) throw new IllegalArgumentException("variable " + id + " not found\nr(111);");
        NonparamCommands.Groups g = NonparamCommands.groups(df, id, null);
        for (List<Integer> rows : g.rows) {
            if (rows.size() > 1) {
                throw new IllegalArgumentException("several records per subject are not supported; "
                        + "keep one row per " + id + "\nr(459);");
            }
        }
    }

    /** What counts as the event: every row, a nonzero value, or one of the listed values. */
    private static final class Failure {
        Series series;
        double[] codes;
        String text = "every observation ends with the event";

        static Failure parse(String option, DataFrame df) {
            Failure f = new Failure();
            if (option == null) return f;
            int eq = option.indexOf('=');
            String name = (eq < 0 ? option : option.substring(0, eq)).trim();
            f.series = NonparamCommands.numeric(df, name);
            if (eq < 0) {
                f.text = name + "!=0 & " + name + "<.";
                return f;
            }
            String codes = option.substring(eq + 1).replaceFirst("^=", "").trim();
            f.codes = numlist(codes, "failure");
            f.text = name + "==" + codes;
            return f;
        }

        /** Null when unknown. */
        Boolean at(int row) {
            if (series == null) return true;
            double v = series.getDouble(row);
            if (StatMissingValue.isMissing(v)) return codes == null ? null : (Boolean) false;
            if (codes == null) return v != 0;
            for (double c : codes) if (c == v) return true;
            return false;
        }
    }

    // ------------------------------------------------------------------ data

    /** Usable observations: time, whether it ended with the event, and the group. */
    private static final class Data {
        double[] time;
        boolean[] event;
        int[] group;
        String[] labels;
        int failures;
        String timeName;

        /** The curve of one group. */
        Survival.Curve curve(int g, double level) {
            int n = 0;
            for (int v : group) if (v == g) n++;
            double[] t = new double[n];
            boolean[] e = new boolean[n];
            for (int i = 0, at = 0; i < time.length; i++) {
                if (group[i] != g) continue;
                t[at] = time[i];
                e[at++] = event[i];
            }
            return Survival.kaplanMeier(t, e, level);
        }
    }

    /** From stset's variables, or from a time variable and a failure() given directly. */
    private static Data data(DataFrame df, String by, String[] direct) {
        Data d = new Data();
        Series time;
        Failure failure;
        Series used = null;
        if (direct == null) {
            for (String v : ST_VARS) {
                if (!df.hasColumn(v)) {
                    throw new IllegalArgumentException("data not st: declare them first, for example\n"
                            + "    stset time, failure(died)\nr(119);");
                }
            }
            used = df.getColumn("_st");
            time = df.getColumn("_t");
            failure = Failure.parse("_d", df);
            String label = time.getMeta().getLabel();
            d.timeName = label == null || label.isEmpty() ? TIME_AXIS : label;
        } else {
            time = NonparamCommands.numeric(df, direct[0]);
            failure = Failure.parse(direct[1], df);
            d.timeName = direct[0];
        }
        NonparamCommands.Groups g = by == null ? null : NonparamCommands.groups(df, by, null);
        int[] group = new int[df.getRowCount()];
        if (g != null) {
            if (g.labels.size() > PlotCommands.MAX_COLOUR_GROUPS) {
                throw new IllegalArgumentException(by + " has " + g.labels.size() + " values; at most "
                        + PlotCommands.MAX_COLOUR_GROUPS + " groups can be compared\nr(198);");
            }
            Arrays.fill(group, -1);
            for (int k = 0; k < g.rows.size(); k++) for (int row : g.rows.get(k)) group[row] = k;
        }
        int n = 0;
        int[] rows = new int[df.getRowCount()];
        for (int i = 0; i < rows.length; i++) {
            double t = time.getDouble(i);
            if (group[i] < 0 || StatMissingValue.isMissing(t) || t <= 0 || failure.at(i) == null) continue;
            if (used != null && used.getDouble(i) != 1) continue;
            rows[n++] = i;
        }
        if (n == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        // Groups that lost all their observations are left out.
        int groups = g == null ? 1 : g.labels.size();
        int[] renumbered = new int[groups];
        boolean[] seen = new boolean[groups];
        for (int i = 0; i < n; i++) seen[group[rows[i]]] = true;
        List<String> labels = new ArrayList<>();
        for (int k = 0; k < groups; k++) {
            renumbered[k] = labels.size();
            if (seen[k]) labels.add(g == null ? "" : named(df.getColumn(by), g.labels.get(k)));
        }
        d.labels = labels.toArray(new String[0]);
        d.time = new double[n];
        d.event = new boolean[n];
        d.group = new int[n];
        for (int i = 0; i < n; i++) {
            d.time[i] = time.getDouble(rows[i]);
            d.event[i] = failure.at(rows[i]);
            d.group[i] = renumbered[group[rows[i]]];
            if (d.event[i]) d.failures++;
        }
        return d;
    }

    /** "drug = 1", but only the label where the values have one. */
    private static String named(Series s, String label) {
        if (!s.isNumeric()) return label;
        try {
            Double.parseDouble(label);
            return s.getName() + " = " + label;
        } catch (NumberFormatException labelled) {
            return label;
        }
    }

    // ------------------------------------------------------------------ sts

    private static void handleSts(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> vars = new ArrayList<>(cmd.getVarList());
        String sub = vars.isEmpty() ? "graph" : vars.remove(0).toLowerCase(Locale.ROOT);
        switch (sub) {
            case "graph":
            case "gr":
            case "g":
                graph(cmd, context, data(df, cmd.getOptionValue("by"), direct(cmd, vars)));
                return;
            case "list":
            case "l":
                list(cmd, context, data(df, cmd.getOptionValue("by"), direct(cmd, vars)));
                return;
            case "test":
            case "t": {
                String by = cmd.getOptionValue("by");
                if (by == null && !vars.isEmpty()) by = vars.remove(vars.size() - 1);
                if (by == null) throw new IllegalArgumentException("syntax: sts test groupvar [, wilcoxon]\nr(198);");
                test(cmd, context, by, data(df, by, direct(cmd, vars)));
                return;
            }
            default:
                throw new IllegalArgumentException("syntax: sts graph|list|test ...\nr(198);");
        }
    }

    /** {@code sts graph time, failure(died)} works without a stset. */
    private static String[] direct(ParsedCommand cmd, List<String> vars) {
        if (vars.isEmpty()) return null;
        if (vars.size() > 1) throw new IllegalArgumentException("too many variables specified\nr(103);");
        return new String[]{vars.get(0), cmd.getOptionValue("failure")};
    }

    private static void graph(ParsedCommand cmd, ExecutionContext context, Data d) {
        double level = NonparamCommands.level(cmd) / 100;
        boolean failure = cmd.hasOption("failure");
        int groups = d.labels.length;
        Survival.Curve[] curves = new Survival.Curve[groups];
        StudyPainters.Steps[] steps = new StudyPainters.Steps[groups];
        double last = 0;
        for (int g = 0; g < groups; g++) {
            curves[g] = d.curve(g, level);
            steps[g] = steps(d.labels[g], curves[g], failure);
            last = Math.max(last, curves[g].time[curves[g].time.length - 1]);
        }
        boolean risk = cmd.hasOption("risktable") || cmd.hasOption("atrisk");
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(failure ? FAILURE_TITLE : SURVIVOR_TITLE))
                .setXTitle(TIME_AXIS.equals(d.timeName) ? GraphText.of(TIME_AXIS) : d.timeName).setYTitle(GraphText.of(failure ? FAILURE_AXIS : SURVIVOR_AXIS));
        if (cmd.hasOption("ci")) {
            spec.setNote(GraphText.format("Bands: %s%% confidence. Ticks: follow-up ended without the event.",
                    NonparamCommands.fmtLevel(Math.round(1e6 * level) / 1e4)));
        }
        spec.setPainter(new StudyPainters.Survivors(steps, last, cmd.hasOption("ci"),
                risk ? (g, t) -> curves[g].atRisk(t) : null));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    private static StudyPainters.Steps steps(String name, Survival.Curve c, boolean failure) {
        int n = c.time.length;
        double[] time = new double[n + 1];
        double[][] v = new double[3][n + 1];
        v[0][0] = 1;
        v[1][0] = Double.NaN;
        v[2][0] = Double.NaN;
        int censored = 0;
        for (int i = 0; i < n; i++) if (c.censored[i] > 0) censored++;
        double[] marks = new double[censored <= MAX_MARKS ? censored : 0];
        for (int i = 0, at = 0; i < n; i++) {
            time[i + 1] = c.time[i];
            v[0][i + 1] = c.survival[i];
            v[1][i + 1] = c.low[i];
            v[2][i + 1] = c.high[i];
            if (marks.length > 0 && c.censored[i] > 0) marks[at++] = c.time[i];
        }
        if (failure) {
            for (double[] series : v) for (int i = 0; i <= n; i++) series[i] = 1 - series[i];
            double[] swap = v[1];
            v[1] = v[2];
            v[2] = swap;
        }
        return new StudyPainters.Steps(name, time, v[0], v[1], v[2], marks);
    }

    private static void list(ParsedCommand cmd, ExecutionContext context, Data d) {
        double level = NonparamCommands.level(cmd) / 100;
        String at = cmd.getOptionValue("at");
        StringBuilder sb = new StringBuilder("\nKaplan-Meier survivor function\n");
        for (int g = 0; g < d.labels.length; g++) {
            Survival.Curve c = d.curve(g, level);
            if (!d.labels[g].isEmpty()) sb.append('\n').append(d.labels[g]).append('\n');
            List<String[]> rows = new ArrayList<>();
            if (at == null) {
                for (int i = 0; i < c.time.length; i++) rows.add(row(c, c.time[i], c.atRisk[i], i, i));
            } else {
                int from = 0;
                for (double t : numlist(at, "at")) {
                    int i = -1;
                    while (i + 1 < c.time.length && c.time[i + 1] <= t) i++;
                    rows.add(row(c, t, c.atRisk(t), from, i));
                    from = i + 1;
                }
            }
            sb.append('\n').append(table(Arrays.asList("Time", "At risk", "Fail", "Lost", "Survivor", "Std. err.",
                    "[" + NonparamCommands.fmtLevel(Math.round(1e6 * level) / 1e4) + "% conf.", "int.]"), rows, false));
        }
        context.log(sb.toString());
    }

    /** The state at time {@code t}, with the events of the steps {@code from..to}. */
    private static String[] row(Survival.Curve c, double t, int atRisk, int from, int to) {
        int failed = 0;
        int lost = 0;
        for (int i = from; i <= to; i++) {
            failed += c.events[i];
            lost += c.censored[i];
        }
        if (to < 0) return new String[]{general(t), String.valueOf(atRisk), "0", "0", "1.0000", "", "", ""};
        return new String[]{general(t), String.valueOf(atRisk), String.valueOf(failed), String.valueOf(lost),
                four(c.survival[to]), four(c.se[to]), four(c.low[to]), four(c.high[to])};
    }

    private static String four(double v) {
        return Double.isNaN(v) ? "." : String.format(Locale.US, "%.4f", v);
    }

    private static void test(ParsedCommand cmd, ExecutionContext context, String by, Data d) {
        if (d.labels.length < 2) {
            throw new IllegalArgumentException("only one group with observations; nothing to compare\nr(420);");
        }
        if (d.failures == 0) throw new IllegalArgumentException("no failures\nr(2000);");
        boolean wilcoxon = cmd.hasOption("wilcoxon") || cmd.hasOption("w");
        Survival.Test r = Survival.compare(d.time, d.event, d.group, d.labels.length, wilcoxon);
        StringBuilder sb = new StringBuilder("\nEquality of survivor functions\n");
        sb.append(wilcoxon ? "Wilcoxon-Breslow test\n\n" : "Log-rank test\n\n");
        List<String[]> rows = new ArrayList<>();
        double expected = 0;
        for (int g = 0; g < d.labels.length; g++) {
            rows.add(new String[]{clip(d.labels[g], 20), String.format(Locale.US, "%.0f", r.observed[g]),
                    String.format(Locale.US, "%.2f", r.expected[g])});
            expected += r.expected[g];
        }
        rows.add(new String[]{"Total", String.valueOf(d.failures), String.format(Locale.US, "%.2f", expected)});
        sb.append(table(Arrays.asList(clip(by, 20), "Observed events", "Expected events"), rows, true));
        sb.append(String.format(Locale.US, "%n     chi2(%d) = %8.2f%n     Pr>chi2 = %8.4f%n", r.df, r.chi2, r.p));
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("df", r.df);
        ret.setR("chi2", r.chi2);
        ret.setR("p", r.p);
        Finding f = new Finding(Finding.Kind.SURVIVAL, cmd.getRawCommand()).with("by", by).with("p", r.p)
                .with("n", d.time.length).with("events", d.failures).with("groups", d.labels.length)
                .with("time", d.timeName);
        for (int g = 0; g < d.labels.length; g++) {
            f.with("label" + g, d.labels[g]).with("median" + g, d.curve(g, 0.95).percentile(0.5))
                    .with("ratio" + g, r.observed[g] / r.expected[g]);
        }
        Explain.remember(context, f);
    }

    // ------------------------------------------------------------------ stsum

    private static void handleSum(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        String by = cmd.getOptionValue("by");
        Data d = data(df, by, null);
        List<String[]> rows = new ArrayList<>();
        double[] total = new double[2];
        for (int g = 0; g < d.labels.length; g++) {
            Survival.Curve c = d.curve(g, 0.95);
            rows.add(summary(d.labels[g].isEmpty() ? "Total" : d.labels[g], c));
            total[0] += c.timeAtRisk;
            total[1] += c.totalEvents;
        }
        Data everybody = data(df, null, null);
        Survival.Curve all = everybody.curve(0, 0.95);
        if (by != null) rows.add(summary("Total", all));
        context.log("\n         Failure _d: " + df.getColumn("_d").getMeta().getLabel()
                + "\n   Analysis time _t: " + df.getColumn("_t").getMeta().getLabel() + "\n\n"
                + table(Arrays.asList(by == null ? "" : clip(by, 20), "Time at risk", "Incidence rate", "Subjects",
                "25%", "Median", "75%"), rows, true)
                + "\n" + paragraph(context, "A quantile is the time by which that share has had the event; "
                + "a dot means it was not reached."));
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("risk", total[0]);
        ret.setR("N_fail", total[1]);
        ret.setR("ir", total[1] / total[0]);
        ret.setR("p50", all.percentile(0.5));
    }

    private static String[] summary(String name, Survival.Curve c) {
        return new String[]{clip(name, 20), general(c.timeAtRisk),
                String.format(Locale.US, "%.5f", c.totalEvents / c.timeAtRisk), String.valueOf(c.n),
                general(c.percentile(0.25)), general(c.percentile(0.5)), general(c.percentile(0.75))};
    }

    // ------------------------------------------------------------------ stcox

    private static void handleCox(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> terms = cmd.getVarList();
        if (terms.isEmpty()) {
            throw new IllegalArgumentException("syntax: stcox varlist [if] [in] [, nohr efron]\nr(102);");
        }
        data(df, null, null);
        Series used = df.getColumn("_st");
        boolean[] mask = new boolean[df.getRowCount()];
        for (int i = 0; i < mask.length; i++) mask[i] = used.getDouble(i) == 1;
        DesignMatrix dm = DesignMatrix.build(df, terms, "_t", Collections.singletonList("_d"), mask);
        int n = dm.getRowCount();
        int p = dm.getColumns().size();
        if (n == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        double[] time = new double[n];
        boolean[] event = new boolean[n];
        double[][] x = new double[n][p];
        int[] rows = dm.getRowIndices();
        double risk = 0;
        int failures = 0;
        for (int i = 0; i < n; i++) {
            time[i] = df.getColumn("_t").getDouble(rows[i]);
            event[i] = df.getColumn("_d").getDouble(rows[i]) != 0;
            risk += time[i];
            if (event[i]) failures++;
            for (int j = 0; j < p; j++) x[i][j] = dm.getColumns().get(j)[i];
        }
        if (failures == 0) throw new IllegalArgumentException("no failures\nr(2000);");
        boolean efron = cmd.hasOption("efron");
        Survival.Cox fit = Survival.cox(time, event, x, efron, () -> context.getInterrupt().check());

        double level = NonparamCommands.level(cmd) / 100;
        double z = LinAlg.normalInverseCdf(0.5 + level / 2);
        double[] se = new double[p];
        double[] stat = new double[p];
        double[] pv = new double[p];
        double[] low = new double[p];
        double[] high = new double[p];
        for (int j = 0; j < p; j++) {
            se[j] = Math.sqrt(fit.covariance[j][j]);
            stat[j] = fit.beta[j] / se[j];
            pv[j] = LinAlg.normalTwoSidedPval(stat[j]);
            low[j] = fit.beta[j] - z * se[j];
            high[j] = fit.beta[j] + z * se[j];
        }
        double chi2 = 2 * (fit.logLik - fit.logLikNull);
        double pChi2 = Distributions.chi2tail(p, chi2);
        double pseudo = 1 - fit.logLik / fit.logLikNull;
        RegressionResult r = new RegressionResult("_t", dm.getColumnNames(), n, p, fit.beta, se, stat, pv, low, high,
                fit.covariance, 0, 0, 0, p, n - p, n - 1, 0, 0, chi2, pChi2, pseudo, pseudo, 0, false);
        r.setModelTitle("Cox regression with " + (efron ? "Efron" : "Breslow") + " method for ties");
        r.setEstimatorKind("cox");
        r.setUseNormalInference(true);
        r.setHasConstant(false);
        r.setLayout(dm.getLayout());
        r.putExtraStat("ll", fit.logLik);
        r.putExtraStat("level", 100 * level);
        r.putExtraStat("ll_0", fit.logLikNull);
        r.putExtraStat("chi2", chi2);
        r.putExtraStat("chi2_df", p);
        r.putExtraStat("chi2_p", pChi2);
        r.putExtraStat("r2_p", pseudo);
        r.putExtraStat("N_fail", failures);
        r.putExtraStat("risk", risk);
        r.putExtraStat("concordance", fit.concordance);
        if (!cmd.hasOption("nohr")) r.putExtraLabel("eform", "Haz. ratio");
        ModelFit record = PostEstimationCommands.record(context, "cox", "_t", terms, r);
        LAST_COX.put(context, new Object[]{record, fit});
        AdvancedCommands.storeEstimationResults(r, context);
        StringBuilder sb = new StringBuilder("\n         Failure _d: ").append(df.getColumn("_d").getMeta().getLabel())
                .append("\n   Analysis time _t: ").append(df.getColumn("_t").getMeta().getLabel()).append('\n');
        sb.append(AdvancedOutputFormatter.formatEstimation(r));
        if (!fit.converged) sb.append("convergence not achieved\n");
        context.log(sb.toString());
    }

    /** {@code estat phtest} and {@code estat concordance}. */
    static void estat(String sub, ParsedCommand cmd, ExecutionContext context) {
        Object[] last = LAST_COX.get(context);
        if (last == null || last[0] != context.getLastModelFit()) {
            throw new IllegalArgumentException("last estimates not found: run stcox first\nr(301);");
        }
        ModelFit record = (ModelFit) last[0];
        Survival.Cox fit = (Survival.Cox) last[1];
        ReturnContext ret = context.getReturns();
        if (sub.equals("concordance")) {
            context.log(String.format(Locale.US, "%nHarrell's C = %.4f%n%n", fit.concordance)
                    + paragraph(context, String.format(Locale.US, "When one of two subjects has the event before the "
                    + "other, the model gives that one the higher hazard in %.1f%% of such pairs; guessing gives 50%%.",
                    100 * fit.concordance)));
            ret.clearR();
            ret.setR("C", fit.concordance);
            return;
        }
        String scale = cmd.hasOption("log") ? "Log(t)" : cmd.hasOption("rank") ? "Rank(t)" : "Analysis time";
        Survival.Proportionality r = Survival.proportionality(fit, transformed(cmd, fit));
        List<String[]> rows = new ArrayList<>();
        int p = fit.beta.length;
        List<String> names = record.result.getIndepVarNames();
        for (int j = 0; j < p; j++) {
            rows.add(new String[]{clip(names.get(j), 20), String.format(Locale.US, "%.4f", r.rho[j]),
                    String.format(Locale.US, "%.2f", r.chi2[j]), "1", four(Distributions.chi2tail(1, r.chi2[j]))});
        }
        double pGlobal = Distributions.chi2tail(p, r.global);
        rows.add(new String[]{"Global test", "", String.format(Locale.US, "%.2f", r.global), String.valueOf(p),
                four(pGlobal)});
        context.log("\nTest of proportional-hazards assumption\n\nTime function: " + scale + "\n\n"
                + table(Arrays.asList("", "rho", "chi2", "df", "Prob>chi2"), rows, true)
                + "\n" + paragraph(context, "A small probability means that the hazard ratio changes with time."));
        ret.clearR();
        ret.setR("chi2", r.global);
        ret.setR("df", p);
        ret.setR("p", pGlobal);
    }

    private static double[] transformed(ParsedCommand cmd, Survival.Cox fit) {
        double[] t = fit.eventTimes.clone();
        if (cmd.hasOption("rank")) return Nonparametric.ranks(t);
        if (cmd.hasOption("log")) for (int i = 0; i < t.length; i++) t[i] = Math.log(t[i]);
        return t;
    }
}
