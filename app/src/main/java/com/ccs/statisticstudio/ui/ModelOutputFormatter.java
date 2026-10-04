package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.engine.LinearModels;
import com.ccs.statisticstudio.engine.RegressionResult;

import java.util.List;
import java.util.Locale;

/**
 * Console rendering for the estimators added on top of OLS, panel and binary choice.
 *
 * <p>Each model's header block carries the statistics that make its own estimates
 * interpretable — the dispersion parameter for {@code nbreg}, the censoring counts for
 * {@code tobit}, the first-stage F for {@code ivregress} — because a table that omits
 * them invites the reader to trust numbers they cannot check. The coefficient table
 * itself is delegated to {@link AdvancedOutputFormatter}, which already knows how to
 * honour factor-variable and multi-equation layouts.
 */
public final class ModelOutputFormatter {

    private static final String RULE =
            "------------------------------------------------------------------------------";

    private ModelOutputFormatter() {
    }

    /** {@code poisson} and {@code nbreg}. */
    public static String formatCountModel(RegressionResult r) {
        StringBuilder sb = new StringBuilder(AdvancedOutputFormatter.formatEstimation(r));

        if ("nbreg".equals(r.getEstimatorKind())) {
            double alpha = r.getExtraStat("alpha", Double.NaN);
            double lnAlpha = r.getExtraStat("lnalpha", Double.NaN);
            double seLnAlpha = r.getExtraStat("se_lnalpha", Double.NaN);
            sb.append(String.format(Locale.US, "%12s | %11.4f %10.4f %31s%n",
                    "/lnalpha", lnAlpha, seLnAlpha,
                    String.format(Locale.US, "%10.4f  %10.4f",
                            lnAlpha - 1.96 * seLnAlpha, lnAlpha + 1.96 * seLnAlpha)));
            sb.append(String.format(Locale.US, "%12s | %11.4f %10.4f %31s%n",
                    "alpha", alpha, alpha * seLnAlpha,
                    String.format(Locale.US, "%10.4f  %10.4f",
                            r.getExtraStat("alpha_ci_low", Double.NaN),
                            r.getExtraStat("alpha_ci_high", Double.NaN))));
            sb.append(RULE).append('\n');
            sb.append(String.format(Locale.US,
                    "LR test of alpha=0: chibar2(01) = %.2f%14sProb >= chibar2 = %.3f%n",
                    r.getExtraStat("lr_alpha", 0), "", r.getExtraStat("lr_alpha_p", 1)));
        }
        return sb.toString();
    }

    /** {@code tobit}, whose header has to state what was censored and where. */
    public static String formatTobit(RegressionResult r) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append(String.format(Locale.US, "Tobit regression%32sNumber of obs  = %9d%n",
                "", r.getNObs()));
        sb.append(String.format(Locale.US, "%48sUncensored     = %9.0f%n",
                "", r.getExtraStat("n_uncensored", 0)));

        double left = r.getExtraStat("n_left", 0);
        double right = r.getExtraStat("n_right", 0);
        double llLimit = r.getExtraStat("llopt", Double.NaN);
        double ulLimit = r.getExtraStat("ulopt", Double.NaN);
        sb.append(String.format(Locale.US, "Limits: lower = %-12s%20sLeft-censored  = %9.0f%n",
                Double.isNaN(llLimit) ? "-inf" : trim(llLimit), "", left));
        sb.append(String.format(Locale.US, "        upper = %-12s%20sRight-censored = %9.0f%n",
                Double.isNaN(ulLimit) ? "+inf" : trim(ulLimit), "", right));
        sb.append('\n');
        sb.append(String.format(Locale.US, "%48sLR chi2(%d)     = %9.2f%n",
                "", (int) r.getExtraStat("chi2_df", 0), r.getExtraStat("chi2", 0)));
        sb.append(String.format(Locale.US, "%48sProb > chi2    = %9.4f%n",
                "", r.getExtraStat("chi2_p", 1)));
        sb.append(String.format(Locale.US, "Log likelihood = %-14.5f%19sPseudo R2      = %9.4f%n",
                r.getExtraStat("ll", Double.NaN), "", r.getExtraStat("r2_p", 0)));
        sb.append('\n');

        sb.append(coefficientTable(r));
        double sigma = r.getExtraStat("sigma", Double.NaN);
        sb.append(String.format(Locale.US, "%12s | %11.4f %10.4f%n",
                "var(e.)", sigma * sigma, 2.0 * sigma * r.getExtraStat("se_sigma", 0)));
        sb.append(RULE).append('\n');
        return sb.toString();
    }

    /** {@code mlogit}, which needs its base outcome named under the table. */
    public static String formatMultinomial(RegressionResult r) {
        StringBuilder sb = new StringBuilder(AdvancedOutputFormatter.formatEstimation(r));
        String base = r.getExtraLabel("baseout");
        if (base != null && !base.isEmpty()) {
            sb.append("(").append(base).append(" is the base outcome)\n");
        }
        return sb.toString();
    }

    /** {@code ivregress 2sls}, with the weak-instrument diagnostic attached. */
    public static String formatIv(RegressionResult r) {
        StringBuilder sb = new StringBuilder(AdvancedOutputFormatter.formatEstimation(r));
        sb.append("Instrumented:  ").append(nullToEmpty(r.getExtraLabel("instd"))).append('\n');
        sb.append("Instruments:   ").append(nullToEmpty(r.getExtraLabel("insts"))).append('\n');

        double firstStageF = r.getExtraStat("first_stage_F", Double.NaN);
        if (!Double.isNaN(firstStageF)) {
            sb.append(String.format(Locale.US, "%nFirst-stage F on the excluded instruments: %.2f%n",
                    firstStageF));
            if (firstStageF < 10.0) {
                // The conventional threshold. Saying so is more useful than printing the
                // number and leaving the reader to remember the rule of thumb.
                sb.append("Warning: F < 10 suggests weak instruments; "
                        + "the 2SLS estimates may be badly biased.\n");
            }
        }
        return sb.toString();
    }

    /** {@code areg}, which reports the absorbed degrees of freedom and their joint test. */
    public static String formatAreg(RegressionResult r) {
        StringBuilder sb = new StringBuilder(AdvancedOutputFormatter.formatEstimation(r));
        sb.append(String.format(Locale.US, "%s absorbed (%.0f categories)%n",
                nullToEmpty(r.getExtraLabel("absvar")), r.getExtraStat("n_groups", 0)));

        double f = r.getExtraStat("f_absorb", Double.NaN);
        if (!Double.isNaN(f)) {
            sb.append(String.format(Locale.US,
                    "F test that all absorbed effects are 0: F(%.0f, %.0f) = %.2f, Prob > F = %.4f%n",
                    r.getExtraStat("f_absorb_df1", 0), r.getExtraStat("f_absorb_df2", 0),
                    f, r.getExtraStat("f_absorb_p", 1)));
        }
        return sb.toString();
    }

    // =====================================================================
    // Analysis of variance
    // =====================================================================

    public static String formatOneway(LinearModels.OnewayResult r, boolean tabulate) {
        StringBuilder sb = new StringBuilder("\n");

        if (tabulate) {
            sb.append(String.format(Locale.US, "%18s | %s%n", r.groupVar,
                    "  Summary of " + r.depVar));
            sb.append(String.format(Locale.US, "%18s | %10s %10s %8s%n", "", "Mean", "Std. dev.", "Freq."));
            sb.append("-------------------+--------------------------------\n");
            for (int i = 0; i < r.groupStats.size(); i++) {
                double[] stat = r.groupStats.get(i);
                sb.append(String.format(Locale.US, "%18s | %10.4f %10.4f %8.0f%n",
                        truncate(r.groupLabels.get(i), 18), stat[0], stat[1], stat[2]));
            }
            sb.append("-------------------+--------------------------------\n\n");
        }

        sb.append("                        Analysis of Variance\n");
        sb.append("    Source              SS         df      MS            F     Prob > F\n");
        sb.append("------------------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "Between groups %14.4f %8d %12.4f %9.2f %10.4f%n",
                r.ssBetween, r.dfBetween, r.msBetween, r.f, r.p));
        sb.append(String.format(Locale.US, " Within groups %14.4f %8d %12.4f%n",
                r.ssWithin, r.dfWithin, r.msWithin));
        sb.append("------------------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "         Total %14.4f %8d %12.4f%n",
                r.ssTotal, r.dfBetween + r.dfWithin, r.ssTotal / (r.dfBetween + r.dfWithin)));
        sb.append('\n');
        sb.append(String.format(Locale.US,
                "Bartlett's equal-variances test: chi2(%d) = %.4f   Prob > chi2 = %.3f%n",
                r.groups - 1, r.bartlett, r.bartlettP));
        return sb.toString();
    }

    public static String formatAnova(LinearModels.AnovaResult r) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append(String.format(Locale.US, "%42sNumber of obs = %9d%n", "", r.nObs));
        sb.append(String.format(Locale.US, "%42sR-squared     = %9.4f%n", "", r.r2));
        sb.append(String.format(Locale.US, "%42sAdj R-squared = %9.4f%n", "", r.adjR2));
        sb.append(String.format(Locale.US, "%42sRoot MSE      = %9.4f%n", "", r.rootMse));
        sb.append('\n');
        sb.append("                  Number of obs        Partial SS         df         MS\n");
        sb.append("              ------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "%14s %18.4f %10d %12.4f %8.2f %8.4f%n",
                "Model", r.ssModel, r.dfModel, r.ssModel / Math.max(1, r.dfModel), r.f, r.p));
        sb.append("              ------------------------------------------------------------\n");

        for (int i = 0; i < r.termNames.size(); i++) {
            double[] stat = r.termStats.get(i);
            sb.append(String.format(Locale.US, "%14s %18.4f %10.0f %12.4f %8.2f %8.4f%n",
                    truncate(r.termNames.get(i), 14), stat[0], stat[1], stat[2], stat[3], stat[4]));
        }
        sb.append("              ------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "%14s %18.4f %10d %12.4f%n",
                "Residual", r.ssResidual, r.dfResidual,
                r.ssResidual / Math.max(1, r.dfResidual)));
        sb.append("              ------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "%14s %18.4f %10d %12.4f%n",
                "Total", r.ssTotal, r.dfModel + r.dfResidual,
                r.ssTotal / Math.max(1, r.dfModel + r.dfResidual)));
        return sb.toString();
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    /** Just the coefficient block, for models whose header this class writes itself. */
    private static String coefficientTable(RegressionResult r) {
        String full = AdvancedOutputFormatter.formatEstimation(r);
        int start = full.indexOf(RULE.substring(0, 40));
        return (start >= 0) ? full.substring(start) : full;
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.format(Locale.US, "%.4f", v);
    }

    private static String truncate(String s, int width) {
        if (s == null) return "";
        return (s.length() > width) ? s.substring(0, width) : s;
    }

    private static String nullToEmpty(String s) {
        return (s != null) ? s : "";
    }
}
