package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.general;
import static com.ccs.statisticstudio.commands.CommandTools.number;
import static com.ccs.statisticstudio.commands.CommandTools.paragraph;
import static com.ccs.statisticstudio.commands.CommandTools.table;

import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.Postestimation;
import com.ccs.statisticstudio.engine.Roc;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * How well something tells two groups apart: a measurement ({@code roctab}), several of them
 * ({@code roccomp}), or the last fitted model ({@code lroc}, {@code lsens},
 * {@code estat classification}).
 */
public final class RocCommands {

    private static final String ROC_TITLE = "ROC curve";
    private static final String COMPARE_TITLE = "ROC curves";
    private static final String CUTOFF_TITLE = "Sensitivity and specificity";
    private static final String X_TITLE = "1 - specificity";
    private static final String Y_TITLE = "Sensitivity";
    private static final int MAX_DETAIL = 60;

    private RocCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "roctab":
                handleRoctab(cmd, context);
                return true;
            case "roccomp":
                handleRoccomp(cmd, context);
                return true;
            case "lroc":
                handleLroc(cmd, context);
                return true;
            case "lsens":
                handleLsens(cmd, context);
                return true;
            default:
                return false;
        }
    }

    /** A score for every observation used, the group it should point to and how to call both. */
    static final class Scored {
        String title;
        String outcome;
        /** Printed values of the group that is looked for and of the other one. */
        String positiveLabel;
        String negativeLabel;
        boolean[] positive;
        double[] score;
        /** Scores at or above this are called positive. */
        double cutoff;
        /** Whether the score is a probability, so that cutoff() is one as well. */
        boolean probability;
    }

    // ------------------------------------------------------------------ data

    /** Complete cases of a two-valued reference variable and the scores. */
    private static final class Reference {
        boolean[] positive;
        double[][] scores;
        String positiveLabel;
        String negativeLabel;
    }

    private static Reference reference(DataFrame df, String ref, List<String> scores) {
        Series y = NonparamCommands.numeric(df, ref);
        Series[] x = new Series[scores.size()];
        for (int k = 0; k < x.length; k++) x[k] = NonparamCommands.numeric(df, scores.get(k));
        List<Integer> rows = new ArrayList<>();
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < df.getRowCount(); i++) {
            boolean missing = StatMissingValue.isMissing(y.getDouble(i));
            for (Series s : x) missing |= StatMissingValue.isMissing(s.getDouble(i));
            if (missing) continue;
            rows.add(i);
            low = Math.min(low, y.getDouble(i));
            high = Math.max(high, y.getDouble(i));
        }
        if (rows.isEmpty()) throw new IllegalArgumentException("no observations\nr(2000);");
        if (low == high) throw new IllegalArgumentException("outcome does not vary\nr(2000);");
        Reference r = new Reference();
        r.positive = new boolean[rows.size()];
        r.scores = new double[x.length][rows.size()];
        for (int i = 0; i < r.positive.length; i++) {
            double v = y.getDouble(rows.get(i));
            if (v != low && v != high) {
                throw new IllegalArgumentException("true status variable " + ref + " must have two values\nr(198);");
            }
            r.positive[i] = v == high;
            if (r.positive[i]) r.positiveLabel = PlotCommands.valueLabel(y, rows.get(i));
            else r.negativeLabel = PlotCommands.valueLabel(y, rows.get(i));
            for (int k = 0; k < x.length; k++) r.scores[k][i] = x[k].getDouble(rows.get(i));
        }
        return r;
    }

    /** The scores of whichever came last: a two-group tree or vector machine, logit or probit. */
    private static Scored lastModel(ExecutionContext context) {
        ModelFit fit = context.getLastModelFit();
        boolean binary = fit != null && fit.result != null
                && (fit.kind.equals("logit") || fit.kind.equals("probit") || fit.kind.equals("cloglog"));
        Scored learned = LearnCommands.lastScores(context, binary ? fit : null);
        if (learned != null) return learned;
        if (!binary) {
            throw new IllegalArgumentException("last estimates not found: run logit, probit, or dtree or svm with "
                    + "two groups first\nr(301);");
        }
        DataFrame df = GraphCommands.requireData(context);
        Series y = NonparamCommands.numeric(df, fit.depVar);
        double[] p = Postestimation.predict(fit, df, Postestimation.Statistic.PR, Double.NaN);
        List<Integer> rows = new ArrayList<>();
        for (int i = 0; i < p.length; i++) {
            if (!StatMissingValue.isMissing(p[i]) && !StatMissingValue.isMissing(y.getDouble(i))) rows.add(i);
        }
        int n = rows.size();
        Scored s = new Scored();
        s.positive = new boolean[n];
        s.score = new double[n];
        s.positiveLabel = "1";
        s.negativeLabel = "0";
        for (int i = 0; i < n; i++) {
            int row = rows.get(i);
            // As in estimation, anything but zero is a positive outcome.
            s.positive[i] = y.getDouble(row) != 0;
            s.score[i] = p[row];
            String label = PlotCommands.valueLabel(y, row);
            if (s.positive[i]) s.positiveLabel = label;
            else s.negativeLabel = label;
        }
        s.title = fit.kind.equals("logit") ? "Logistic model" : fit.kind.equals("probit") ? "Probit model"
                : "Complementary log-log model";
        s.outcome = fit.depVar;
        s.cutoff = 0.5;
        s.probability = true;
        requireBoth(s);
        return s;
    }

    private static void requireBoth(Scored s) {
        boolean yes = false;
        boolean no = false;
        for (boolean p : s.positive) {
            yes |= p;
            no |= !p;
        }
        if (!yes || !no) throw new IllegalArgumentException("outcome does not vary\nr(2000);");
    }

    // ------------------------------------------------------------------ roctab, lroc

    private static void handleRoctab(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() != 2) {
            throw new IllegalArgumentException("syntax: roctab refvar classvar [if] [in] [, graph detail]\nr(198);");
        }
        Reference r = reference(df, vars.get(0), vars.subList(1, 2));
        Roc roc = Roc.of(r.positive, r.scores[0]);
        String about = vars.get(1) + " as a sign of " + named(vars.get(0), r.positiveLabel);
        report(cmd, context, roc, about, vars.get(1), vars.get(0), r.positiveLabel);
    }

    private static void handleLroc(ParsedCommand cmd, ExecutionContext context) {
        Scored s = lastModel(context);
        Roc roc = Roc.of(s.positive, s.score);
        report(cmd, context, roc, s.title + " for " + named(s.outcome, s.positiveLabel),
                s.probability ? "the probability" : "the score", s.outcome, s.positiveLabel);
        // The curve is what lroc is for.
        if (!cmd.hasOption("graph") && !cmd.hasOption("nograph")) {
            GraphCommands.show(context, curve(cmd, roc, ROC_TITLE));
        }
    }

    private static void report(ParsedCommand cmd, ExecutionContext context, Roc roc, String about, String score,
                               String outcome, String positiveLabel) {
        double level = NonparamCommands.level(cmd) / 100;
        double z = LinAlg.normalInverseCdf(0.5 + level / 2);
        double low = Math.max(0, roc.area - z * roc.se);
        double high = Math.min(1, roc.area + z * roc.se);
        Roc.Cut best = roc.best();
        StringBuilder sb = new StringBuilder("\n").append(paragraph(context, about)).append('\n');
        if (cmd.hasOption("detail")) {
            List<String[]> rows = new ArrayList<>();
            // A long table keeps the ends and evenly spaced cutoffs between them.
            int step = Math.max(1, (int) Math.ceil((double) roc.cuts.length / MAX_DETAIL));
            for (int i = 0; i < roc.cuts.length; i++) {
                Roc.Cut c = roc.cuts[i];
                if (i % step != 0 && i != roc.cuts.length - 1 && c != best) continue;
                double lrPlus = c.sensitivity / (1 - c.specificity);
                double lrMinus = (1 - c.sensitivity) / c.specificity;
                rows.add(new String[]{Double.isInfinite(c.threshold) ? "> " + general(roc.cuts[i - 1].threshold)
                        : ">= " + general(c.threshold), percent(c.sensitivity), percent(c.specificity),
                        percent(c.correct), ratio(lrPlus), ratio(lrMinus)});
            }
            sb.append("Detailed report of sensitivity and specificity\n\n");
            sb.append(table(Arrays.asList("Cutpoint", "Sensitivity", "Specificity", "Correct", "LR+", "LR-"), rows,
                    false)).append('\n');
        }
        List<String[]> row = new ArrayList<>();
        row.add(new String[]{String.valueOf(roc.positives + roc.negatives), String.format(Locale.US, "%.4f", roc.area),
                String.format(Locale.US, "%.4f", roc.se), String.format(Locale.US, "%.4f", low),
                String.format(Locale.US, "%.4f", high)});
        sb.append(table(Arrays.asList("Obs", "ROC area", "Std. err.", "[" + NonparamCommands.fmtLevel(
                Math.round(1e6 * level) / 1e4) + "% conf.", "interval]"), row, false));
        if (roc.area >= 0.5) {
            sb.append('\n').append(paragraph(context, "Best balance: call it " + positiveLabel + " when " + score
                            + " is at least " + general(best.threshold)))
                    .append(paragraph(context, "  ", "  ", "sensitivity " + percent(best.sensitivity) + ", specificity "
                            + percent(best.specificity) + ", correct " + percent(best.correct)));
        } else {
            sb.append('\n').append(paragraph(context,
                    "The area is below one half: low rather than high values point to " + positiveLabel + "."));
        }
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", roc.positives + roc.negatives);
        ret.setR("area", roc.area);
        ret.setR("se", roc.se);
        ret.setR("lb", low);
        ret.setR("ub", high);
        ret.setR("cutoff", best.threshold);
        ret.setR("sens", best.sensitivity);
        ret.setR("spec", best.specificity);
        Explain.remember(context, new Finding(Finding.Kind.ROC, cmd.getRawCommand()).with("score", score)
                .with("outcome", outcome).with("positive", positiveLabel).with("area", roc.area)
                .with("low", low).with("high", high).with("level", level).with("cutoff", best.threshold)
                .with("sens", best.sensitivity).with("spec", best.specificity)
                .with("positives", roc.positives).with("negatives", roc.negatives));
        if (cmd.hasOption("graph")) GraphCommands.show(context, curve(cmd, roc, ROC_TITLE));
    }

    /** "foreign = Foreign"; a value without a label already comes as "relapse = 1". */
    private static String named(String variable, String label) {
        return label.startsWith(variable + " = ") ? label : variable + " = " + label;
    }

    private static String percent(double share) {
        return String.format(Locale.US, "%.1f%%", 100 * share);
    }

    private static String ratio(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? "" : String.format(Locale.US, "%.2f", v);
    }

    private static GraphSpec curve(ParsedCommand cmd, Roc roc, String title) {
        GraphSpec spec = axes(title).setSubtitle(GraphText.format("area = %.3f", roc.area));
        addCurve(spec, roc, "ROC", 0);
        Roc.Cut best = roc.best();
        if (best.youden() > 0 && !Double.isInfinite(best.threshold)) {
            GraphLayer mark = new GraphLayer(GraphLayer.Kind.SCATTER, "best", "");
            mark.setData(new double[]{1 - best.specificity}, new double[]{best.sensitivity});
            mark.setColorIndex(1);
            mark.setMarkerSize(mark.getMarkerSize() * 1.6f);
            spec.addLayer(mark);
            mark.setLegendLabel(GraphText.format("cutoff %s", general(best.threshold)));
        }
        addGuess(spec, 2);
        GraphCommands.applyOptions(cmd, spec);
        return spec;
    }

    private static GraphSpec axes(String title) {
        return new GraphSpec().setTitle(GraphText.of(title)).setXTitle(GraphText.of(X_TITLE)).setYTitle(GraphText.of(Y_TITLE)).setRanges(-0.01, 1.01, -0.01, 1.02);
    }

    private static void addCurve(GraphSpec spec, Roc roc, String name, int color) {
        int n = roc.cuts.length;
        double[] x = new double[n];
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = 1 - roc.cuts[n - 1 - i].specificity;
            y[i] = roc.cuts[n - 1 - i].sensitivity;
        }
        GraphLayer line = new GraphLayer(GraphLayer.Kind.LINE, name, "");
        line.setData(x, y);
        line.setColorIndex(color);
        spec.addLayer(line);
        line.setLegendLabel(name);
        spec.setRanges(-0.01, 1.01, -0.01, 1.02);
    }

    private static void addGuess(GraphSpec spec, int color) {
        GraphLayer guess = new GraphLayer(GraphLayer.Kind.LINE, "guessing", "");
        guess.setData(new double[]{0, 1}, new double[]{0, 1});
        guess.setColorIndex(color);
        guess.setLineWidth(guess.getLineWidth() * 0.6f);
        spec.addLayer(guess);
        guess.setLegendLabel(GraphText.of("guessing"));
        spec.setRanges(-0.01, 1.01, -0.01, 1.02);
    }

    // ------------------------------------------------------------------ roccomp

    private static void handleRoccomp(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        if (vars.size() < 3) {
            throw new IllegalArgumentException("syntax: roccomp refvar classvar1 classvar2 [...] [, graph]\nr(198);");
        }
        List<String> names = vars.subList(1, vars.size());
        Reference r = reference(df, vars.get(0), names);
        Roc[] roc = new Roc[names.size()];
        for (int k = 0; k < roc.length; k++) roc[k] = Roc.of(r.positive, r.scores[k]);
        Roc.Comparison c = Roc.compare(roc);
        double level = NonparamCommands.level(cmd) / 100;
        double z = LinAlg.normalInverseCdf(0.5 + level / 2);
        List<String[]> rows = new ArrayList<>();
        for (int k = 0; k < roc.length; k++) {
            rows.add(new String[]{CommandTools.clip(names.get(k), 20), String.valueOf(r.positive.length),
                    String.format(Locale.US, "%.4f", roc[k].area), String.format(Locale.US, "%.4f", roc[k].se),
                    String.format(Locale.US, "%.4f", Math.max(0, roc[k].area - z * roc[k].se)),
                    String.format(Locale.US, "%.4f", Math.min(1, roc[k].area + z * roc[k].se))});
        }
        StringBuilder sb = new StringBuilder("\nOutcome: " + named(vars.get(0), r.positiveLabel) + "\n\n");
        sb.append(table(Arrays.asList("", "Obs", "ROC area", "Std. err.", "[" + NonparamCommands.fmtLevel(
                Math.round(1e6 * level) / 1e4) + "% conf.", "interval]"), rows, true));
        sb.append("\nH0: the areas are equal\n");
        if (Double.isNaN(c.chi2)) sb.append("    not tested, because the variables rank the observations alike\n");
        else sb.append(String.format(Locale.US, "    chi2(%d) = %8.2f     Prob > chi2 = %6.4f%n", c.df, c.chi2, c.p));
        for (int k = 0; k < roc.length; k++) {
            if (roc[k].area + z * roc[k].se >= 0.5) continue;
            sb.append("\nLow values of ").append(names.get(k)).append(" point to ").append(r.positiveLabel)
                    .append(": change its sign for a fair comparison.\n");
        }
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N_g", roc.length);
        ret.setR("chi2", c.chi2);
        ret.setR("df", c.df);
        ret.setR("p", c.p);
        ret.setRMatrix("V", c.covariance);
        int best = 0;
        int worst = 0;
        for (int k = 1; k < roc.length; k++) {
            if (roc[k].area > roc[best].area) best = k;
            if (roc[k].area < roc[worst].area) worst = k;
        }
        Explain.remember(context, new Finding(Finding.Kind.ROC, cmd.getRawCommand())
                .with("mode", "compare").with("outcome", vars.get(0)).with("positive", r.positiveLabel)
                .with("score", names.get(best)).with("area", roc[best].area)
                .with("other", names.get(worst)).with("otherArea", roc[worst].area)
                .with("curves", roc.length).with("p", c.p).with("level", level));
        if (cmd.hasOption("graph")) {
            GraphSpec spec = axes(COMPARE_TITLE);
            for (int k = 0; k < roc.length; k++) {
                addCurve(spec, roc[k], GraphText.format("%s, area %.3f", names.get(k), roc[k].area), k);
            }
            addGuess(spec, roc.length);
            GraphCommands.applyOptions(cmd, spec);
            GraphCommands.show(context, spec);
        }
    }

    // ------------------------------------------------------------------ lsens

    private static void handleLsens(ParsedCommand cmd, ExecutionContext context) {
        Scored s = lastModel(context);
        Roc roc = Roc.of(s.positive, s.score);
        int n = roc.cuts.length;
        double[] at = new double[n];
        double[] sens = new double[n];
        double[] spec = new double[n];
        for (int i = 0; i < n; i++) {
            Roc.Cut c = roc.cuts[i];
            at[i] = Double.isInfinite(c.threshold) ? (s.probability ? 1 : roc.cuts[n - 2].threshold) : c.threshold;
            sens[i] = c.sensitivity;
            spec[i] = c.specificity;
        }
        GraphSpec graph = new GraphSpec().setTitle(GraphText.of(CUTOFF_TITLE)).setSubtitle(GraphText.of(s.title))
                .setXTitle(GraphText.of(s.probability ? "Probability cutoff" : "Score cutoff")).setYTitle(GraphText.of("Share"));
        String[] names = {GraphText.of("Sensitivity"), GraphText.of("Specificity")};
        double[][] values = {sens, spec};
        for (int k = 0; k < 2; k++) {
            GraphLayer line = new GraphLayer(GraphLayer.Kind.LINE, names[k], "");
            line.setData(at.clone(), values[k]);
            line.setColorIndex(k);
            graph.addLayer(line);
            line.setLegendLabel(names[k]);
        }
        graph.setRanges(s.probability ? 0 : at[0], s.probability ? 1 : at[n - 1], -0.01, 1.02);
        GraphCommands.applyOptions(cmd, graph);
        GraphCommands.show(context, graph);
    }

    // ------------------------------------------------------------------ estat classification

    static void classification(ParsedCommand cmd, ExecutionContext context) {
        Scored s = lastModel(context);
        double cutoff = number(cmd, "cutoff", s.cutoff);
        if (s.probability && !(cutoff >= 0 && cutoff <= 1)) {
            throw new IllegalArgumentException("cutoff() must be between 0 and 1\nr(198);");
        }
        long tp = 0;
        long fp = 0;
        long fn = 0;
        long tn = 0;
        for (int i = 0; i < s.score.length; i++) {
            boolean called = s.score[i] >= cutoff;
            if (called && s.positive[i]) tp++;
            else if (called) fp++;
            else if (s.positive[i]) fn++;
            else tn++;
        }
        StringBuilder sb = new StringBuilder("\n").append(s.title).append(" for ").append(s.outcome).append("\n\n");
        sb.append("              -------- True --------\n");
        sb.append("Classified |         D            ~D  |      Total\n");
        String rule = "-----------+--------------------------+-----------\n";
        sb.append(rule);
        sb.append(String.format(Locale.US, "     +     |%10d    %10d  |%11d%n", tp, fp, tp + fp));
        sb.append(String.format(Locale.US, "     -     |%10d    %10d  |%11d%n", fn, tn, fn + tn));
        sb.append(rule);
        sb.append(String.format(Locale.US, "   Total   |%10d    %10d  |%11d%n%n", tp + fn, fp + tn, s.score.length));
        sb.append("Classified + if ").append(s.probability ? "predicted Pr(D)" : "the score").append(" >= ")
                .append(general(cutoff)).append('\n');
        sb.append("True D defined as ").append(named(s.outcome, s.positiveLabel)).append('\n');
        String line = "--------------------------------------------------\n";
        sb.append(line);
        sb.append(rate("Sensitivity", "Pr( +| D)", tp, tp + fn)).append(rate("Specificity", "Pr( -|~D)", tn, tn + fp));
        sb.append(rate("Positive predictive value", "Pr( D| +)", tp, tp + fp));
        sb.append(rate("Negative predictive value", "Pr(~D| -)", tn, tn + fn)).append(line);
        sb.append(rate("False + rate for true ~D", "Pr( +|~D)", fp, tn + fp));
        sb.append(rate("False - rate for true D", "Pr( -| D)", fn, tp + fn));
        sb.append(rate("False + rate for classified +", "Pr(~D| +)", fp, tp + fp));
        sb.append(rate("False - rate for classified -", "Pr( D| -)", fn, tn + fn)).append(line);
        sb.append(rate("Correctly classified", "", tp + tn, s.score.length)).append(line);
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("P_corr", 100.0 * (tp + tn) / s.score.length);
        ret.setR("P_p1", 100.0 * tp / (tp + fn));
        ret.setR("P_n0", 100.0 * tn / (tn + fp));
        if (tp + fp > 0) ret.setR("P_1p", 100.0 * tp / (tp + fp));
        if (tn + fn > 0) ret.setR("P_0n", 100.0 * tn / (tn + fn));
        ret.setRMatrix("ctable", new double[][]{{tp, fp}, {fn, tn}});
    }

    private static String rate(String name, String symbol, long part, long whole) {
        String v = whole == 0 ? "." : String.format(Locale.US, "%.2f%%", 100.0 * part / whole);
        return String.format(Locale.US, "%-30s %10s %8s%n", name, symbol, v);
    }
}
