package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.engine.MarginsResult;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.Postestimation;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.StatFormat;

import java.util.List;
import java.util.Locale;

/**
 * Console rendering for the postestimation commands.
 *
 * <p>The margins table states, in its header, exactly what was computed — the expression
 * being differentiated, and whether the effect was averaged over the sample or evaluated
 * at one point. Those two facts change the number by a lot in a non-linear model, and a
 * table that omits them is easy to misread.
 */
public final class PostEstimationFormatter {

    private static final String RULE =
            "------------------------------------------------------------------------------";
    private static final String SPLIT =
            "-------------+----------------------------------------------------------------";

    private PostEstimationFormatter() {
    }

    // =====================================================================
    // margins
    // =====================================================================

    /** How Stata names the estimation's variance estimator in the margins header. */
    static String vceLabel(ModelFit fit) {
        String vce = fit.result != null ? fit.result.getExtraLabel("vce") : null;
        if ("bootstrap".equalsIgnoreCase(vce)) return "Bootstrap";
        if ("jackknife".equalsIgnoreCase(vce)) return "Jackknife";
        if ("conventional".equalsIgnoreCase(vce)) return "Conventional";
        if (fit.result != null && fit.result.isRobust()) return "Robust";
        String kind = fit.kind == null ? "" : fit.kind;
        switch (kind) {
            case "ols":
            case "areg":
                return "OLS";
            case "ivregress":
                return "Unadjusted";
            case "qreg":
                return "IID";
            case "fe":
            case "re":
            case "be":
                return "Conventional";
            default:
                // Maximum-likelihood models: logit, probit, poisson, tobit, mlogit, ...
                return "OIM";
        }
    }

    public static String formatMargins(ModelFit fit, List<Postestimation.MarginsTable> tables,
                                       Postestimation.MarginsSpec spec) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append(spec.atMeans
                ? "Conditional marginal effects" : "Average marginal effects");
        sb.append(String.format(Locale.US, "%28sNumber of obs = %9d%n",
                "", tables.get(0).result.getNObs()));
        sb.append("Model VCE: ").append(vceLabel(fit)).append("\n\n");

        sb.append("Expression: ").append(expressionLabel(fit, spec)).append('\n');
        sb.append("dy/dx wrt:  ").append(String.join(" ", tables.get(0).result.getVarNames()))
          .append('\n');
        if (!spec.at.isEmpty()) {
            StringBuilder at = new StringBuilder();
            for (java.util.Map.Entry<String, Double> e : spec.at.entrySet()) {
                if (at.length() > 0) at.append(", ");
                at.append(e.getKey()).append(" = ").append(StatFormat.trimNumber(e.getValue()));
            }
            sb.append("At:         ").append(at).append('\n');
        } else if (spec.atMeans) {
            sb.append("At:         all regressors held at their means\n");
        }

        for (Postestimation.MarginsTable table : tables) {
            if (table.groupLabel != null) {
                sb.append('\n').append("-> ").append(table.groupLabel).append('\n');
            }
            sb.append(marginsTable(table.result));
        }
        return sb.toString();
    }

    /** What the effects are effects <em>on</em>. */
    private static String expressionLabel(ModelFit fit, Postestimation.MarginsSpec spec) {
        if (fit.isOrdered() || fit.isMultiEquation()) {
            int index = Postestimation.resolveOutcome(fit, spec.outcome);
            return "Pr(" + fit.depVar + " == " + StatFormat.trimNumber(fit.outcomes[index])
                    + "), predict(outcome(" + StatFormat.trimNumber(fit.outcomes[index]) + "))";
        }
        return fit.response().label() + ", predict()";
    }

    private static String marginsTable(MarginsResult m) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append(RULE).append('\n');
        sb.append(String.format(Locale.US,
                "             |            Delta-method%n"));
        sb.append(String.format(Locale.US,
                "             |      dy/dx   std. err.       z    P>|z|     [95%% conf. interval]%n"));
        sb.append(SPLIT).append('\n');

        double[] effects = m.getEffects();
        double[] se = m.getStdErrors();
        double[] z = m.getZStats();
        double[] p = m.getPValues();
        double[] lo = m.getCiLow();
        double[] hi = m.getCiHigh();

        List<com.ccs.statisticstudio.engine.DesignMatrix.CoefRow> layout = m.getLayout();
        if (layout != null && !layout.isEmpty()) {
            for (com.ccs.statisticstudio.engine.DesignMatrix.CoefRow row : layout) {
                if (row.isHeader) {
                    sb.append(String.format(Locale.US, "%12s |%n", truncate(row.label, 12)));
                } else if (row.isBase) {
                    sb.append(String.format(Locale.US, "%12s | %10s %11s%n",
                            truncate(row.label, 12), "0", "(base)"));
                } else if (row.betaIndex < effects.length) {
                    int i = row.betaIndex;
                    sb.append(line(row.label, effects[i], se[i], z[i], p[i], lo[i], hi[i]));
                }
            }
        } else {
            List<String> names = m.getVarNames();
            for (int i = 0; i < names.size() && i < effects.length; i++) {
                sb.append(line(names.get(i), effects[i], se[i], z[i], p[i], lo[i], hi[i]));
            }
        }
        sb.append(RULE).append('\n');

        if (m.hasDiscreteEffects()) {
            sb.append("Note: dy/dx for factor levels is the discrete change "
                    + "from the base level.\n");
        }
        return sb.toString();
    }

    private static String line(String name, double b, double se, double z,
                               double p, double lo, double hi) {
        return String.format(Locale.US,
                "%12s | %10.6f %11.6f %7.2f %8.3f %11.6f %11.6f%n",
                truncate(name, 12), b, se, z, p, lo, hi);
    }

    // =====================================================================
    // lincom / nlcom
    // =====================================================================

    public static String formatCombination(ModelFit fit, String expression,
                                           Postestimation.Combination c) {
        String statLabel = c.normalInference ? "z" : "t";
        String pLabel = c.normalInference ? "P>|z|" : "P>|t|";

        StringBuilder sb = new StringBuilder("\n");
        sb.append(" ( 1)  ").append(expression.trim()).append("\n\n");
        sb.append(RULE).append('\n');
        sb.append(String.format(Locale.US,
                "%12s |     Coef.   Std. err. %6s   %-8s [95%% conf. interval]%n",
                truncate(fit.depVar, 12), statLabel, pLabel));
        sb.append(SPLIT).append('\n');
        sb.append(String.format(Locale.US,
                "%12s | %10.6f %10.6f %7.2f %8.3f %11.6f %11.6f%n",
                "(1)", c.estimate, c.stdError, c.statistic, c.pValue, c.ciLow, c.ciHigh));
        sb.append(RULE).append('\n');
        return sb.toString();
    }

    // =====================================================================
    // estat
    // =====================================================================

    public static String formatInformationCriteria(ModelFit fit,
                                                   Postestimation.InformationCriteria ic) {
        StringBuilder sb = new StringBuilder("\nAkaike's information criterion and "
                + "Bayesian information criterion\n\n");
        sb.append("-----------------------------------------------------------------------------\n");
        sb.append("       Model |          N   ll(null)  ll(model)      df        AIC        BIC\n");
        sb.append("-------------+---------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "%12s | %10d %10s %10.4f %7d %10.4f %10.4f%n",
                truncate(fit.commandName(), 12),
                ic.nObs,
                Double.isNaN(ic.logLikelihoodNull) ? "." : String.format(Locale.US, "%.4f", ic.logLikelihoodNull),
                ic.logLikelihood, ic.dfModel, ic.aic, ic.bic));
        sb.append("-----------------------------------------------------------------------------\n");
        sb.append("Note: BIC uses N = number of observations.\n");
        return sb.toString();
    }

    public static String formatCovarianceMatrix(ModelFit fit) {
        RegressionResult r = fit.result;
        double[][] v = r.getCovMatrix();
        List<String> names = new java.util.ArrayList<>(r.getIndepVarNames());
        if (r.hasConstant()) names.add("_cons");

        StringBuilder sb = new StringBuilder("\nCovariance matrix of coefficients\n\n");
        int shown = Math.min(names.size(), v.length);

        sb.append(String.format(Locale.US, "%12s |", ""));
        for (int j = 0; j < shown; j++) {
            sb.append(String.format(Locale.US, " %12s", truncate(names.get(j), 12)));
        }
        sb.append('\n');
        sb.append("-------------+");
        for (int j = 0; j < shown; j++) sb.append("-------------");
        sb.append('\n');

        for (int i = 0; i < shown; i++) {
            sb.append(String.format(Locale.US, "%12s |", truncate(names.get(i), 12)));
            for (int j = 0; j <= i; j++) {
                sb.append(String.format(Locale.US, " %12.6g", v[i][j]));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /**
     * Summary statistics over the estimation sample, which is what makes
     * {@code estat summarize} different from plain {@code summarize}: it describes the
     * observations the model actually used.
     */
    public static String formatEstimationSample(ModelFit fit, DataFrame df) {
        Postestimation.Design d = Postestimation.rebuild(fit, df, true);

        StringBuilder sb = new StringBuilder("\n    Estimation sample "
                + fit.commandName() + "\n");
        sb.append(String.format(Locale.US, "%38sNumber of obs = %d%n%n", "", d.n));
        sb.append("---------------------------------------------------------------\n");
        sb.append("    Variable |       Mean   Std. dev.        Min        Max\n");
        sb.append("-------------+-------------------------------------------------\n");

        List<String> variables = new java.util.ArrayList<>();
        variables.add(fit.depVar);
        variables.addAll(d.names);

        for (String name : variables) {
            double[] values = valuesOverSample(name, df, d);
            if (values == null) continue;
            sb.append(String.format(Locale.US, "%12s | %10.4f %10.4f %10.4f %10.4f%n",
                    truncate(name, 12), mean(values), sd(values), min(values), max(values)));
        }
        sb.append("---------------------------------------------------------------\n");
        return sb.toString();
    }

    /**
     * Values of one model variable over the estimation sample. A name that is not a real
     * variable — an expanded factor level such as {@code 3.rep78} — is read from the
     * design matrix column instead.
     */
    private static double[] valuesOverSample(String name, DataFrame df, Postestimation.Design d) {
        Series s = df.getColumn(name);
        if (s != null && s.isNumeric()) {
            double[] out = new double[d.n];
            for (int i = 0; i < d.n; i++) out[i] = s.getDouble(d.rows[i]);
            return out;
        }
        int column = d.names.indexOf(name);
        if (column < 0) return null;
        double[] out = new double[d.n];
        System.arraycopy(d.z[column], 0, out, 0, d.n);
        return out;
    }

    private static double mean(double[] v) {
        double acc = 0.0;
        for (double x : v) acc += x;
        return v.length > 0 ? acc / v.length : Double.NaN;
    }

    private static double sd(double[] v) {
        if (v.length < 2) return 0.0;
        double m = mean(v);
        double ss = 0.0;
        for (double x : v) ss += (x - m) * (x - m);
        return Math.sqrt(ss / (v.length - 1));
    }

    private static double min(double[] v) {
        double m = Double.POSITIVE_INFINITY;
        for (double x : v) m = Math.min(m, x);
        return m;
    }

    private static double max(double[] v) {
        double m = Double.NEGATIVE_INFINITY;
        for (double x : v) m = Math.max(m, x);
        return m;
    }

    private static String truncate(String s, int width) {
        if (s == null) return "";
        return (s.length() > width) ? s.substring(0, width) : s;
    }
    /** A chi-squared diagnostic, laid out the way Stata prints estat hettest. */
    public static String formatChiSquareTest(com.ccs.statisticstudio.engine.Diagnostics.ChiSquareTest test) {
        return String.format(java.util.Locale.US,
                "%n%s%n%s%n%n%9s%s%n%9s%s%n",
                test.title,
                test.hypothesis,
                "chi2(" + test.df + ")", String.format(java.util.Locale.US, " = %10.2f", test.statistic),
                "Prob > chi2", String.format(java.util.Locale.US, " = %10.4f", test.pValue));
    }

    /** An F diagnostic, laid out the way Stata prints estat ovtest. */
    public static String formatFTest(com.ccs.statisticstudio.engine.Diagnostics.FTest test) {
        return String.format(java.util.Locale.US,
                "%n%s%n%s%n%n%16s = %10.2f%n%16s = %10.4f%n",
                test.title,
                test.hypothesis,
                "F(" + test.df1 + ", " + test.df2 + ")", test.statistic,
                "Prob > F", test.pValue);
    }

    /** The variance inflation factor table, highest factor first as Stata orders it. */
    public static String formatVif(java.util.List<com.ccs.statisticstudio.engine.Diagnostics.Vif> factors) {
        java.util.List<com.ccs.statisticstudio.engine.Diagnostics.Vif> sorted =
                new java.util.ArrayList<>(factors);
        sorted.sort((a, b) -> Double.compare(b.vif, a.vif));

        StringBuilder sb = new StringBuilder("\n");
        sb.append(String.format(java.util.Locale.US, "%16s %8s %10s%n", "Variable", "VIF", "1/VIF"));
        sb.append("    -------------+----------------------\n");
        double total = 0;
        for (com.ccs.statisticstudio.engine.Diagnostics.Vif factor : sorted) {
            total += factor.vif;
            sb.append(String.format(java.util.Locale.US, "%16s %8.2f %10.6f%n",
                    factor.name, factor.vif, factor.tolerance()));
        }
        sb.append("    -------------+----------------------\n");
        sb.append(String.format(java.util.Locale.US, "%16s %8.2f%n",
                "Mean VIF", total / Math.max(1, sorted.size())));
        return sb.toString();
    }

    /** The Cameron-Trivedi decomposition table of estat imtest. */
    public static String formatImTest(com.ccs.statisticstudio.engine.Diagnostics.ChiSquareTest[] parts) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append("Cameron & Trivedi's decomposition of IM-test\n\n");
        sb.append(String.format(java.util.Locale.US, "%24s %10s %6s %10s%n",
                "Source", "chi2", "df", "p"));
        sb.append("    ---------------------+------------------------------\n");
        double total = 0;
        int totalDf = 0;
        for (com.ccs.statisticstudio.engine.Diagnostics.ChiSquareTest part : parts) {
            sb.append(String.format(java.util.Locale.US, "%24s %10.2f %6d %10.4f%n",
                    part.hypothesis, part.statistic, part.df, part.pValue));
            if (!part.hypothesis.equals("Heteroskedasticity")) {
                total += part.statistic;
                totalDf += part.df;
            }
        }
        // The total line repeats heteroskedasticity plus the two extra moments, which is
        // what makes the table add up to the full information-matrix test.
        double grand = parts[0].statistic + total;
        int grandDf = parts[0].df + totalDf;
        sb.append("    ---------------------+------------------------------\n");
        sb.append(String.format(java.util.Locale.US, "%24s %10.2f %6d %10.4f%n",
                "Total", grand, grandDf,
                com.ccs.statisticstudio.engine.Distributions.chi2tail(grandDf, grand)));
        return sb.toString();
    }
}
