package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.paragraph;

import com.ccs.statisticstudio.engine.EffectSizes;
import com.ccs.statisticstudio.engine.EffectSizes.Estimate;
import com.ccs.statisticstudio.engine.Nonparametric;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.List;
import java.util.Locale;

/** {@code esize}: how large a difference or an association is, whatever its p-value. */
public final class EffectCommands {

    private static final String SYNTAX = "syntax: esize twosample varname, by(groupvar)\n"
            + "        esize unpaired var1 == var2\n"
            + "        esize paired var1 == var2\n"
            + "        esize anova varname, by(groupvar)\n"
            + "        esize table var1 var2\nr(198);";

    private EffectCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "esize":
                handleEsize(cmd, context);
                return true;
            default:
                return false;
        }
    }

    private static void handleEsize(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> vars = cmd.getVarList();
        String what = vars.isEmpty() ? "" : vars.get(0).toLowerCase(Locale.ROOT);
        switch (what) {
            case "twosample": {
                String by = required(cmd, "by");
                if (vars.size() != 2) throw new IllegalArgumentException(SYNTAX);
                Series s = NonparamCommands.numeric(df, vars.get(1));
                NonparamCommands.Groups g = NonparamCommands.twoGroups(df, by, vars.get(1));
                independent(cmd, context, vars.get(1), g.labels.get(0), g.labels.get(1),
                        NonparamCommands.values(s, g.rows.get(0)), NonparamCommands.values(s, g.rows.get(1)));
                return;
            }
            case "unpaired": {
                String[] names = twoVariables(cmd, what);
                independent(cmd, context, names[0] + " - " + names[1], names[0], names[1],
                        NonparamCommands.values(NonparamCommands.numeric(df, names[0]), NonparamCommands.allRows(df)),
                        NonparamCommands.values(NonparamCommands.numeric(df, names[1]), NonparamCommands.allRows(df)));
                return;
            }
            case "paired":
                paired(cmd, context, df, twoVariables(cmd, what));
                return;
            case "anova":
                if (vars.size() != 2) throw new IllegalArgumentException(SYNTAX);
                variance(cmd, context, df, vars.get(1), required(cmd, "by"));
                return;
            case "table":
                if (vars.size() != 3) throw new IllegalArgumentException(SYNTAX);
                table(cmd, context, df, vars.get(1), vars.get(2));
                return;
            default:
                throw new IllegalArgumentException(SYNTAX);
        }
    }

    private static String required(ParsedCommand cmd, String option) {
        String v = cmd.getOptionValue(option);
        if (v == null || v.isEmpty()) throw new IllegalArgumentException("option " + option + "() required\nr(198);");
        return v;
    }

    private static String[] twoVariables(ParsedCommand cmd, String keyword) {
        String[] eq = NonparamCommands.equation(cmd);
        if (eq == null) throw new IllegalArgumentException(SYNTAX);
        String left = eq[0].substring(Math.min(keyword.length(), eq[0].length())).trim();
        if (left.isEmpty() || eq[1].isEmpty()) throw new IllegalArgumentException(SYNTAX);
        return new String[]{left, eq[1]};
    }

    // ------------------------------------------------------------------ means

    private static void independent(ParsedCommand cmd, ExecutionContext context, String var, String l1, String l2,
                                    double[] a, double[] b) {
        double level = NonparamCommands.level(cmd) / 100;
        double[] m1 = moments(a);
        double[] m2 = moments(b);
        requireSpread(m1[1] + m2[1]);
        EffectSizes.TwoGroups r = EffectSizes.twoGroups(a.length, m1[0], m1[1], b.length, m2[0], m2[1], level);
        double above = EffectSizes.superiority(a, b);

        StringBuilder sb = new StringBuilder("\n" + paragraph(context,
                "Effect size based on mean comparison, " + var) + "\n");
        sb.append(groupLine("Obs per group", l1, a.length)).append(groupLine("", l2, b.length)).append('\n');
        sb.append(tableHead(level));
        sb.append(row("Cohen's d", r.cohen)).append(row("Hedges's g", r.hedges));
        if (cmd.hasOption("all") || cmd.hasOption("glassdelta")) {
            sb.append(row("Glass's delta 1", r.glass1)).append(row("Glass's delta 2", r.glass2));
        }
        if (cmd.hasOption("all") || cmd.hasOption("pbcorr")) {
            sb.append(row("Point-biserial r", r.pointBiserial));
        }
        sb.append(RULE);
        sb.append(scale(EffectSizes.ofDifference(r.cohen.value), "0.2 small, 0.5 medium, 0.8 large"));
        sb.append(paragraph(context, String.format(Locale.US,
                "Chance that a random value of %s exceeds one of %s: %.1f%%", l1, l2, 100 * above)));
        context.log(sb.toString());

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N_1", a.length);
        ret.setR("N_2", b.length);
        publish(ret, "d", r.cohen);
        publish(ret, "g", r.hedges);
        publish(ret, "delta1", r.glass1);
        publish(ret, "delta2", r.glass2);
        publish(ret, "r_pb", r.pointBiserial);
        ret.setR("porder", above);
        ret.setR("level", 100 * level);
    }

    private static void paired(ParsedCommand cmd, ExecutionContext context, DataFrame df, String[] names) {
        double level = NonparamCommands.level(cmd) / 100;
        double[][] v = TTestCommand.pairs(NonparamCommands.numeric(df, names[0]), NonparamCommands.numeric(df, names[1]));
        int n = v[0].length;
        double[] d = new double[n];
        for (int i = 0; i < n; i++) d[i] = v[0][i] - v[1][i];
        double[] m = moments(d);
        requireSpread(m[1]);
        double s1 = moments(v[0])[1];
        double s2 = moments(v[1])[1];
        Estimate dz = EffectSizes.paired(n, m[0], m[1], level);
        double dav = m[0] / Math.sqrt((s1 * s1 + s2 * s2) / 2);

        StringBuilder sb = new StringBuilder("\n" + paragraph(context,
                "Effect size for paired values, " + names[0] + " - " + names[1]) + "\n");
        sb.append(groupLine("Number of pairs", "", n)).append('\n').append(tableHead(level));
        sb.append(row("d of the changes", dz));
        sb.append(row("Hedges's g", new Estimate(dz.value * EffectSizes.hedgesCorrection(n - 1.0),
                dz.low * EffectSizes.hedgesCorrection(n - 1.0), dz.high * EffectSizes.hedgesCorrection(n - 1.0))));
        sb.append(row("d of the levels", new Estimate(dav, Double.NaN, Double.NaN))).append(RULE);
        sb.append(scale(EffectSizes.ofDifference(dz.value), "0.2 small, 0.5 medium, 0.8 large"));
        sb.append(paragraph(context, "The first divides the mean change by the SD of the changes, "
                + "the last by the average SD of the two measurements."));
        context.log(sb.toString());

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", n);
        publish(ret, "d", dz);
        ret.setR("d_av", dav);
        ret.setR("level", 100 * level);
    }

    private static void variance(ParsedCommand cmd, ExecutionContext context, DataFrame df, String var, String by) {
        double level = NonparamCommands.level(cmd) / 100;
        Series s = NonparamCommands.numeric(df, var);
        NonparamCommands.Groups g = NonparamCommands.groups(df, by, var);
        int k = g.labels.size();
        if (k < 2) throw new IllegalArgumentException("1 group found, at least 2 required\nr(420);");
        double[][] v = new double[k][];
        for (int j = 0; j < k; j++) v[j] = NonparamCommands.values(s, g.rows.get(j));
        double[] ss = sumsOfSquares(v);
        int n = 0;
        for (double[] x : v) n += x.length;
        if (n <= k) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        requireSpread(ss[1]);
        EffectSizes.Variance r = EffectSizes.variance(ss[0], ss[1], k - 1.0, n - (double) k, level);

        StringBuilder sb = new StringBuilder("\nEffect size of a grouping, " + var + " by " + by + "\n\n");
        sb.append(groupLine("Obs", "", n)).append(groupLine("Groups", "", k)).append('\n').append(tableHead(level));
        sb.append(row("Eta-squared", r.eta)).append(row("Epsilon-squared", r.epsilon));
        sb.append(row("Omega-squared", r.omega)).append(RULE);
        sb.append(scale(EffectSizes.ofShare(r.omega.value), "0.01 small, 0.06 medium, 0.14 large"));
        sb.append(String.format(Locale.US, "F(%d, %d) = %.2f, Prob > F = %.4f\n", k - 1, n - k, r.f, r.p));
        sb.append(paragraph(context, String.format(Locale.US,
                "The groups account for %.1f%% of the variation in this sample.", 100 * r.eta.value)));
        context.log(sb.toString());

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", n);
        ret.setR("k", k);
        publish(ret, "eta2", r.eta);
        publish(ret, "epsilon2", r.epsilon);
        publish(ret, "omega2", r.omega);
        ret.setR("F", r.f);
        ret.setR("p", r.p);
        ret.setR("level", 100 * level);
    }

    /** Between- and within-group sums of squares. */
    static double[] sumsOfSquares(double[][] v) {
        double grand = 0;
        int n = 0;
        for (double[] g : v) {
            for (double x : g) grand += x;
            n += g.length;
        }
        grand /= n;
        double between = 0;
        double within = 0;
        for (double[] g : v) {
            double mean = 0;
            for (double x : g) mean += x;
            mean /= g.length;
            between += g.length * (mean - grand) * (mean - grand);
            for (double x : g) within += (x - mean) * (x - mean);
        }
        return new double[]{between, within};
    }

    private static double[] moments(double[] v) {
        if (v.length < 2) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        double mean = 0;
        for (double x : v) mean += x;
        mean /= v.length;
        double ss = 0;
        for (double x : v) ss += (x - mean) * (x - mean);
        return new double[]{mean, Math.sqrt(ss / (v.length - 1))};
    }

    private static void requireSpread(double spread) {
        if (!(spread > 0)) {
            throw new IllegalArgumentException("the values do not vary, so a difference cannot be standardized\nr(459);");
        }
    }

    // ------------------------------------------------------------------ tables

    private static void table(ParsedCommand cmd, ExecutionContext context, DataFrame df, String rv, String cv) {
        double level = NonparamCommands.level(cmd) / 100;
        NonparamCommands.Table t = NonparamCommands.crosstab(df, rv, cv, false);
        int r = t.rows.size();
        int c = t.cols.size();
        if (r < 2 || c < 2) throw new IllegalArgumentException("the table has one row or column\nr(459);");
        double v = Nonparametric.cramersV(t.counts);
        double plain = Math.abs(v);

        StringBuilder sb = new StringBuilder("\n" + paragraph(context,
                "Effect size of an association, " + rv + " by " + cv) + "\n");
        sb.append(groupLine("Obs", "", t.n)).append('\n').append(tableHead(level));
        sb.append(row(r == 2 && c == 2 ? "phi" : "Cramer's V", new Estimate(r == 2 && c == 2 ? v : plain,
                Double.NaN, Double.NaN)));
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", t.n);
        ret.setR("V", plain);
        ret.setR("level", 100 * level);
        if (r == 2 && c == 2) {
            EffectSizes.Risks k = EffectSizes.risks(t.counts, level);
            sb.append(row("Difference of shares", k.difference)).append(row("Risk ratio", k.ratio));
            sb.append(row("Odds ratio", k.oddsRatio)).append(RULE);
            sb.append(scale(EffectSizes.ofCramersV(v, r, c), "phi 0.1 small, 0.3 medium, 0.5 large"));
            sb.append(paragraph(context, String.format(Locale.US,
                    "Share of %s = %s: %.1f%% where %s = %s, %.1f%% where %s = %s.",
                    cv, t.cols.get(1), 100 * k.risk1, rv, t.rows.get(0), 100 * k.risk2, rv, t.rows.get(1))));
            sb.append(paragraph(context, "The comparisons are the second row against the first."));
            if (k.corrected) {
                sb.append(paragraph(context, "The ratios have 0.5 added to every cell, because one of them is empty."));
            }
            publish(ret, "rd", k.difference);
            publish(ret, "rr", k.ratio);
            publish(ret, "or", k.oddsRatio);
        } else {
            sb.append(RULE);
            sb.append(scale(EffectSizes.ofCramersV(v, r, c), String.format(Locale.US,
                    "%.2f small, %.2f medium, %.2f large for this table", 0.1 / Math.sqrt(Math.min(r, c) - 1),
                    0.3 / Math.sqrt(Math.min(r, c) - 1), 0.5 / Math.sqrt(Math.min(r, c) - 1))));
        }
        context.log(sb.toString());
    }

    // ------------------------------------------------------------------ layout

    private static final String RULE = "---------------------------------------------------------------\n";

    private static String tableHead(double level) {
        return RULE + String.format(Locale.US, "%24s |   Estimate   [%s%% conf. interval]\n", "Effect size",
                NonparamCommands.fmtLevel(Math.round(1e6 * level) / 1e4))
                + "-------------------------+-------------------------------------\n";
    }

    private static String row(String name, Estimate e) {
        String limits = Double.isNaN(e.low) ? "" : String.format(Locale.US, "  %10.4f  %10.4f", e.low, e.high);
        return String.format(Locale.US, "%24s | %10.4f%s\n", name, e.value, limits);
    }

    private static String groupLine(String title, String label, int n) {
        String left = title.isEmpty() ? label : label.isEmpty() ? title : title + ": " + label;
        return String.format(Locale.US, "%45s = %8d\n", left, n);
    }

    private static String scale(EffectSizes.Magnitude m, String limits) {
        return "By convention " + m.name().toLowerCase(Locale.ROOT) + " (" + limits + ").\n";
    }

    private static void publish(ReturnContext ret, String name, Estimate e) {
        if (Double.isNaN(e.value)) return;
        ret.setR(name, e.value);
        if (Double.isNaN(e.low)) return;
        ret.setR("lb_" + name, e.low);
        ret.setR("ub_" + name, e.high);
    }
}
