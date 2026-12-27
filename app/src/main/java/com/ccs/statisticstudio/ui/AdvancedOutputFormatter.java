package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.data.DataTransform;
import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.EstimatesStore;
import com.ccs.statisticstudio.engine.MarginsResult;
import com.ccs.statisticstudio.engine.PanelEstimator;
import com.ccs.statisticstudio.engine.PanelSettings;
import com.ccs.statisticstudio.engine.RegressionResult;

import java.util.List;
import java.util.Locale;

/**
 * Console output for the estimators and data operations added on top of the original
 * command set: panel models, binary-choice models, marginal effects, the Hausman test,
 * and the {@code merge} / {@code reshape} / {@code collapse} reports.
 *
 * <p>The plain {@code regress} output stays with {@link StatOutputFormatter}; this class
 * takes over whenever a result carries a factor-variable layout or comes from a
 * non-linear or panel estimator, because those need base-level rows, {@code z} statistics
 * and their own header blocks.
 */
public final class AdvancedOutputFormatter {

    private static final String TABLE_RULE =
            "------------------------------------------------------------------------------";
    private static final String TABLE_SPLIT =
            "-------------+----------------------------------------------------------------";

    private AdvancedOutputFormatter() {
    }

    /** Renders any estimation result: header block plus coefficient table. */
    public static String formatEstimation(RegressionResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');

        String kind = r.getEstimatorKind();
        switch (kind) {
            case "fe":
            case "re":
            case "be":
                appendPanelHeader(sb, r);
                break;
            case "logit":
            case "probit":
            case "poisson":
            case "nbreg":
            case "tobit":
            case "ologit":
            case "oprobit":
            case "mlogit":
                appendMleHeader(sb, r);
                break;
            case "ivregress":
                appendWaldHeader(sb, r);
                break;
            case "cox":
                appendCoxHeader(sb, r);
                break;
            default:
                appendLinearHeader(sb, r);
                break;
        }

        appendCoefficientTable(sb, r);

        if ("fe".equals(kind) && !Double.isNaN(r.getExtraStat("f_u", Double.NaN))) {
            sb.append(String.format(Locale.US,
                    "F test that all u_i=0: F(%.0f, %.0f) = %.2f%18sProb > F = %.4f%n",
                    r.getExtraStat("f_u_df1", 0), r.getExtraStat("f_u_df2", 0),
                    r.getExtraStat("f_u", 0), "", r.getExtraStat("f_u_p", 1)));
        }
        return sb.toString();
    }

    /**
     * One line of the header block: a left-hand caption, then a fixed-width key and its
     * right-aligned value. Going through a single helper is what keeps the "=" signs of
     * the whole block in one column whatever the degrees of freedom happen to be.
     */
    private static String headerLine(String left, String key, String value, int keyWidth) {
        return String.format(Locale.US, "%-48s%-" + keyWidth + "s= %9s%n", left, key, value);
    }

    private static void appendLinearHeader(StringBuilder sb, RegressionResult r) {
        sb.append(headerLine(r.getModelTitle(), "Number of obs",
                String.valueOf(r.getNObs()), 16));
        sb.append(headerLine("", String.format(Locale.US, "F(%d, %d)", r.getDfModel(), r.getDfResidual()),
                String.format(Locale.US, "%.2f", r.getFStat()), 16));
        sb.append(headerLine("", "Prob > F", String.format(Locale.US, "%.4f", r.getProbF()), 16));
        sb.append(headerLine("", "R-squared", String.format(Locale.US, "%.4f", r.getR2()), 16));
        sb.append(headerLine("", "Adj R-squared", String.format(Locale.US, "%.4f", r.getAdjR2()), 16));
        sb.append(headerLine("", "Root MSE", String.format(Locale.US, "%.4f", r.getRootMse()), 16));
        sb.append('\n');
    }

    private static void appendMleHeader(StringBuilder sb, RegressionResult r) {
        sb.append(String.format(Locale.US, "Iteration %.0f:   log likelihood = %.6f%n%n",
                r.getExtraStat("iterations", 0), r.getExtraStat("ll", Double.NaN)));
        sb.append(headerLine(r.getModelTitle(), "Number of obs",
                String.valueOf(r.getNObs()), 16));
        sb.append(headerLine("", String.format(Locale.US, "LR chi2(%d)", (int) r.getExtraStat("chi2_df", 0)),
                String.format(Locale.US, "%.2f", r.getExtraStat("chi2", 0)), 16));
        sb.append(headerLine("", "Prob > chi2",
                String.format(Locale.US, "%.4f", r.getExtraStat("chi2_p", 1)), 16));
        sb.append(headerLine(String.format(Locale.US, "Log likelihood = %.5f", r.getExtraStat("ll", Double.NaN)),
                "Pseudo R2", String.format(Locale.US, "%.4f", r.getExtraStat("r2_p", 0)), 16));
        sb.append('\n');
    }

    private static void appendCoxHeader(StringBuilder sb, RegressionResult r) {
        sb.append(r.getModelTitle()).append("\n\n");
        sb.append(headerLine(String.format(Locale.US, "No. of failures = %9.0f", r.getExtraStat("N_fail", 0)),
                "Number of obs", String.valueOf(r.getNObs()), 16));
        sb.append(headerLine(String.format(Locale.US, "Time at risk    = %9.6g", r.getExtraStat("risk", 0)),
                String.format(Locale.US, "LR chi2(%d)", (int) r.getExtraStat("chi2_df", 0)),
                String.format(Locale.US, "%.2f", r.getExtraStat("chi2", 0)), 16));
        sb.append(headerLine(String.format(Locale.US, "Log likelihood = %.5f", r.getExtraStat("ll", Double.NaN)),
                "Prob > chi2", String.format(Locale.US, "%.4f", r.getExtraStat("chi2_p", 1)), 16));
        sb.append('\n');
    }

    /** Header for an estimator whose overall test is a Wald chi-square, not an F. */
    private static void appendWaldHeader(StringBuilder sb, RegressionResult r) {
        sb.append(headerLine(r.getModelTitle(), "Number of obs",
                String.valueOf(r.getNObs()), 16));
        sb.append(headerLine("", String.format(Locale.US, "Wald chi2(%d)", (int) r.getExtraStat("chi2_df", 0)),
                String.format(Locale.US, "%.2f", r.getExtraStat("chi2", 0)), 16));
        sb.append(headerLine("", "Prob > chi2",
                String.format(Locale.US, "%.4f", r.getExtraStat("chi2_p", 1)), 16));
        sb.append(headerLine("", "R-squared", String.format(Locale.US, "%.4f", r.getR2()), 16));
        sb.append(headerLine("", "Root MSE", String.format(Locale.US, "%.4f", r.getRootMse()), 16));
        sb.append('\n');
    }

    private static void appendPanelHeader(StringBuilder sb, RegressionResult r) {
        String panelVar = r.getExtraLabel("panelvar");
        sb.append(headerLine(r.getModelTitle(), "Number of obs", String.valueOf(r.getNObs()), 18));
        sb.append(headerLine("Group variable: " + panelVar, "Number of groups",
                String.format(Locale.US, "%.0f", r.getExtraStat("n_groups", 0)), 18));
        sb.append('\n');

        sb.append(String.format(Locale.US, "R-squared:%38sObs per group:%n", ""));
        sb.append(String.format(Locale.US, "     Within  = %-37.4fmin = %9.0f%n",
                r.getExtraStat("r2_within", 0), r.getExtraStat("t_min", 0)));
        sb.append(String.format(Locale.US, "     Between = %-37.4favg = %9.1f%n",
                r.getExtraStat("r2_between", 0), r.getExtraStat("t_avg", 0)));
        sb.append(String.format(Locale.US, "     Overall = %-37.4fmax = %9.0f%n",
                r.getExtraStat("r2_overall", 0), r.getExtraStat("t_max", 0)));
        sb.append('\n');

        if ("re".equals(r.getEstimatorKind())) {
            sb.append(headerLine("", String.format(Locale.US, "Wald chi2(%d)", (int) r.getExtraStat("chi2_df", 0)),
                    String.format(Locale.US, "%.2f", r.getExtraStat("chi2", 0)), 18));
            sb.append(headerLine("corr(u_i, X) = 0 (assumed)", "Prob > chi2",
                    String.format(Locale.US, "%.4f", r.getExtraStat("chi2_p", 1)), 18));
        } else {
            sb.append(headerLine("", String.format(Locale.US, "F(%d,%d)", r.getDfModel(), r.getDfResidual()),
                    String.format(Locale.US, "%.2f", r.getFStat()), 18));
            sb.append(headerLine("", "Prob > F", String.format(Locale.US, "%.4f", r.getProbF()), 18));
        }

        double theta = r.getExtraStat("theta", Double.NaN);
        if (!Double.isNaN(theta)) {
            sb.append(String.format(Locale.US, "theta            = %9.4f%n", theta));
        }
        sb.append('\n');
    }

    /** The coefficient table, honouring factor-variable headers and base-level rows. */
    private static double[] exp(double[] v) {
        double[] out = new double[v.length];
        for (int i = 0; i < v.length; i++) out[i] = Math.exp(v[i]);
        return out;
    }

    /** The coefficient table alone, for a command with a header of its own. */
    public static String coefficientTable(RegressionResult r) {
        StringBuilder sb = new StringBuilder();
        appendCoefficientTable(sb, r);
        return sb.toString();
    }

    private static void appendCoefficientTable(StringBuilder sb, RegressionResult r) {
        boolean normal = r.isUseNormalInference();
        String statLabel = normal ? "z" : "t";
        String pLabel = normal ? "P>|z|" : "P>|t|";
        String seLabel = r.isRobust() ? "Robust" : "";

        sb.append(TABLE_RULE).append('\n');
        if (!seLabel.isEmpty()) {
            sb.append(String.format(Locale.US, "             |%15s%n", seLabel));
        }
        String depName = truncate(r.getDepVarName(), 12);
        String ratio = r.getExtraLabel("eform");
        sb.append(String.format(Locale.US,
                "%12s | %11s  Std. err. %6s    %-8s [%s%% conf. interval]%n",
                depName, ratio.isEmpty() ? "Coefficient" : ratio, statLabel, pLabel,
                String.valueOf(r.getExtraStat("level", 95)).replaceAll("\\.0$", "")));
        sb.append(TABLE_SPLIT).append('\n');

        double[] b = r.getCoefficients();
        double[] se = r.getStdErrors();
        double[] t = r.getTStats();
        double[] p = r.getPValues();
        double[] lo = r.getCiLow();
        double[] hi = r.getCiHigh();
        if (!ratio.isEmpty()) {
            // Ratios are the exponents; the test and its p-value stay those of the coefficient.
            b = exp(b);
            se = se.clone();
            for (int i = 0; i < se.length; i++) se[i] *= b[i];
            lo = exp(lo);
            hi = exp(hi);
        }

        List<DesignMatrix.CoefRow> layout = r.getLayout();
        if (layout != null && !layout.isEmpty()) {
            for (DesignMatrix.CoefRow row : layout) {
                if (row.isHeader) {
                    sb.append(String.format(Locale.US, "%12s |%n", truncate(row.label, 12)));
                } else if (row.isBase) {
                    sb.append(String.format(Locale.US, "%12s | %11s %10s %7s   %6s    %10s  %10s%n",
                            truncate(row.label, 12), ratio.isEmpty() ? "0" : "1", "(base)", "", "", "", ""));
                } else {
                    int i = row.betaIndex;
                    sb.append(coefficientLine(truncate(row.label, 12), b[i], se[i], t[i], p[i], lo[i], hi[i]));
                }
            }
        } else {
            List<String> names = r.getIndepVarNames();
            for (int i = 0; i < names.size(); i++) {
                sb.append(coefficientLine(truncate(names.get(i), 12), b[i], se[i], t[i], p[i], lo[i], hi[i]));
            }
        }

        if (r.hasConstant()) {
            int c = r.getIndepVarNames().size();
            sb.append(coefficientLine("_cons", b[c], se[c], t[c], p[c], lo[c], hi[c]));
        }
        sb.append(TABLE_RULE).append('\n');

        // Variance components, printed underneath the table for panel models.
        double sigmaU = r.getExtraStat("sigma_u", Double.NaN);
        if (!Double.isNaN(sigmaU)) {
            sb.append(String.format(Locale.US, "     sigma_u | %11.5f%n", sigmaU));
            sb.append(String.format(Locale.US, "     sigma_e | %11.5f%n", r.getExtraStat("sigma_e", Double.NaN)));
            sb.append(String.format(Locale.US, "         rho | %11.5f   (fraction of variance due to u_i)%n",
                    r.getExtraStat("rho", Double.NaN)));
            sb.append(TABLE_RULE).append('\n');
        }
    }

    private static String coefficientLine(String name, double b, double se, double t,
                                          double p, double lo, double hi) {
        if (b == 0 && se == 0) return String.format(Locale.US, "%12s | %11s  (omitted)%n", name, "0");
        return String.format(Locale.US, "%12s | %11.4f %10.4f %7.2f   %6.3f    %10.4f  %10.4f%n",
                name, b, se, t, p, lo, hi);
    }

    // =====================================================================
    // margins
    // =====================================================================

    /** Table of average marginal effects. */
    public static String formatMargins(MarginsResult m) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        sb.append(String.format(Locale.US, "Average marginal effects%24sNumber of obs = %9d%n",
                "", m.getNObs()));
        sb.append(String.format(Locale.US, "Model VCE: OIM%n%n"));
        sb.append(String.format(Locale.US, "Expression: Pr(%s), predict()%n", m.getDepVarName()));
        sb.append(String.format(Locale.US, "dy/dx wrt:  %s%n%n", String.join(" ", m.getVarNames())));

        sb.append(TABLE_RULE).append('\n');
        sb.append("             |            Delta-method\n");
        sb.append(String.format(Locale.US,
                "             |      dy/dx   std. err.      z    P>|z|     [95%% conf. interval]%n"));
        sb.append(TABLE_SPLIT).append('\n');

        List<String> names = m.getVarNames();
        double[] dydx = m.getEffects();
        double[] se = m.getStdErrors();
        double[] z = m.getZStats();
        double[] p = m.getPValues();
        double[] lo = m.getCiLow();
        double[] hi = m.getCiHigh();

        for (int i = 0; i < names.size(); i++) {
            sb.append(String.format(Locale.US, "%12s | %11.6f %10.6f %7.2f   %6.3f    %10.6f  %10.6f%n",
                    truncate(names.get(i), 12), dydx[i], se[i], z[i], p[i], lo[i], hi[i]));
        }
        sb.append(TABLE_RULE).append('\n');

        if (m.hasDiscreteEffects()) {
            sb.append("Note: dy/dx for factor levels is the discrete change from the base level.\n");
        }
        return sb.toString();
    }

    // =====================================================================
    // hausman
    // =====================================================================

    /** The Hausman test's coefficient comparison and chi-squared statistic. */
    public static String formatHausman(PanelEstimator.HausmanResult h) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        sb.append("                 ---- Coefficients ----\n");
        sb.append(String.format(Locale.US, "             |      (b)          (B)            (b-B)     sqrt(diag(V_b-V_B))%n"));
        sb.append(String.format(Locale.US, "             | %10s %12s %14s %18s%n",
                h.estimatorConsistent, h.estimatorEfficient, "Difference", "Std. err."));
        sb.append(TABLE_SPLIT).append('\n');

        List<String> names = h.sharedVars;
        for (int i = 0; i < names.size(); i++) {
            double seDiff = h.seDiff[i];
            sb.append(String.format(Locale.US, "%12s | %10.5f %12.5f %14.5f %18s%n",
                    truncate(names.get(i), 12),
                    h.bConsistent[i], h.bEfficient[i], h.diff[i],
                    Double.isNaN(seDiff) ? "." : String.format(Locale.US, "%.5f", seDiff)));
        }
        sb.append(TABLE_RULE).append('\n');
        sb.append(String.format(Locale.US, "%n            b = Consistent under H0 and Ha; obtained from %s.%n",
                h.estimatorConsistent));
        sb.append(String.format(Locale.US,
                "            B = Inconsistent under Ha, efficient under H0; obtained from %s.%n%n",
                h.estimatorEfficient));
        sb.append("    Test of H0: Difference in coefficients not systematic\n\n");
        sb.append(String.format(Locale.US, "        chi2(%d) = (b-B)'[(V_b-V_B)^(-1)](b-B)%n", h.df));
        sb.append(String.format(Locale.US, "                = %8.2f%n", h.chi2));
        sb.append(String.format(Locale.US, "      Prob > chi2 = %6.4f%n", h.pValue));

        if (h.notPositiveDefinite) {
            sb.append("\nWarning: V_b-V_B is not positive definite; the statistic uses a\n");
            sb.append("         regularised inverse and should be read with caution.\n");
        }
        return sb.toString();
    }

    // =====================================================================
    // Panel declaration and description
    // =====================================================================

    /** Confirmation printed by {@code xtset}. */
    /**
     * What {@code tsset} prints: the time variable, its display format and the spacing
     * between periods, plus a note when periods are missing from the range.
     */
    public static String formatTsset(PanelSettings ps, com.ccs.statisticstudio.model.DataFrame df) {
        StringBuilder sb = new StringBuilder();
        if (ps.getPanelVar() != null) {
            sb.append("       panel variable:  ").append(ps.getPanelVar()).append('\n');
        }
        sb.append("        time variable:  ").append(ps.getTimeVar());

        com.ccs.statisticstudio.model.Series timeCol = df.getColumn(ps.getTimeVar());
        if (timeCol != null && timeCol.isNumeric() && timeCol.size() > 0) {
            String fmt = (timeCol.getMeta() != null) ? timeCol.getMeta().getFormat() : null;
            double min = Double.MAX_VALUE;
            double max = -Double.MAX_VALUE;
            int present = 0;
            for (int i = 0; i < timeCol.size(); i++) {
                double v = timeCol.getDouble(i);
                if (Double.isNaN(v)) continue;
                min = Math.min(min, v);
                max = Math.max(max, v);
                present++;
            }
            if (present > 0) {
                sb.append(", ").append(com.ccs.statisticstudio.parser.StatFormat.apply(fmt, min).trim())
                        .append(" to ")
                        .append(com.ccs.statisticstudio.parser.StatFormat.apply(fmt, max).trim());
                long expected = Math.round((max - min) / ps.getDelta()) + 1;
                if (expected > present) {
                    sb.append('\n').append("                        (")
                            .append(expected - present).append(" gaps)");
                }
            }
        }
        sb.append('\n').append("                delta:  ")
                .append(com.ccs.statisticstudio.parser.StatFormat.trimNumber(ps.getDelta()))
                .append(" unit");
        if (ps.getDelta() != 1) sb.append('s');
        sb.append('\n');
        return sb.toString();
    }

    public static String formatXtset(PanelSettings ps, PanelSettings.Structure st) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        sb.append(String.format(Locale.US, "Panel variable: %s (%s)%n",
                ps.getPanelVar(), st.balance.getLabel()));
        if (ps.hasTimeVar()) {
            sb.append(String.format(Locale.US, " Time variable: %s%n", ps.getTimeVar()));
            sb.append(String.format(Locale.US, "         Delta: %s unit%n",
                    trimNumber(ps.getDelta())));
        }
        return sb.toString();
    }

    /** The per-panel summary printed by {@code xtdescribe}. */
    public static String formatXtdescribe(PanelSettings ps, PanelSettings.Structure st) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        sb.append(String.format(Locale.US, "%12s:  %d groups, %d observations%n",
                ps.getPanelVar(), st.nGroups, st.nObs));
        if (ps.hasTimeVar()) {
            sb.append(String.format(Locale.US, "%12s:  %d distinct periods, delta = %s%n",
                    ps.getTimeVar(), st.nPeriods, trimNumber(ps.getDelta())));
        }
        sb.append(String.format(Locale.US, "%n           Panel is %s.%n", st.balance.getLabel()));
        sb.append('\n');
        sb.append("     Obs per group:\n");
        sb.append(String.format(Locale.US, "               min = %9d%n", st.tMin));
        sb.append(String.format(Locale.US, "               avg = %9.4f%n", st.tAvg));
        sb.append(String.format(Locale.US, "               max = %9d%n", st.tMax));
        return sb.toString();
    }

    // =====================================================================
    // Data transformation reports
    // =====================================================================

    /** The {@code _merge} frequency table Stata prints after a merge. */
    public static String formatMergeReport(DataTransform.MergeReport rep) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        sb.append("    Result                      Number of obs\n");
        sb.append("    -----------------------------------------\n");
        sb.append(String.format(Locale.US, "    Not matched                     %11d%n",
                rep.masterOnly + rep.usingOnly));
        sb.append(String.format(Locale.US, "        from master                 %11d  (_merge==1)%n",
                rep.masterOnly));
        sb.append(String.format(Locale.US, "        from using                  %11d  (_merge==2)%n",
                rep.usingOnly));
        sb.append('\n');
        sb.append(String.format(Locale.US, "    Matched                         %11d  (_merge==3)%n",
                rep.matched));
        sb.append("    -----------------------------------------\n");
        return sb.toString();
    }

    /** The before/after summary printed by {@code reshape}. */
    public static String formatReshapeReport(String direction, int obsBefore, int varsBefore,
                                             int obsAfter, int varsAfter, String jVar) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        sb.append(String.format(Locale.US, "Data%36s%s   ->   %s%n", "",
                direction.equals("long") ? "wide" : "long", direction));
        sb.append('\n');
        sb.append(String.format(Locale.US, "Number of observations%18s%-8d ->   %d%n", "",
                obsBefore, obsAfter));
        sb.append(String.format(Locale.US, "Number of variables%21s%-8d ->   %d%n", "",
                varsBefore, varsAfter));
        if (jVar != null && !jVar.isEmpty()) {
            sb.append(String.format(Locale.US, "j variable%30s->   %s%n", "", jVar));
        }
        return sb.toString();
    }

    /** The listing produced by {@code estimates dir}. */
    public static String formatEstimatesDir(List<EstimatesStore.StoredModel> models) {
        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        if (models.isEmpty()) {
            sb.append("(no stored estimation results)\n");
            return sb.toString();
        }
        sb.append("    ----------------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "    %-12s %-28s %-12s %s%n", "name", "command", "depvar", "N"));
        sb.append("    ----------------------------------------------------------------------\n");
        for (EstimatesStore.StoredModel m : models) {
            sb.append(String.format(Locale.US, "    %-12s %-28s %-12s %d%n",
                    m.name,
                    truncate(m.result.getModelTitle(), 28),
                    truncate(m.result.getDepVarName(), 12),
                    m.result.getNObs()));
        }
        sb.append("    ----------------------------------------------------------------------\n");
        return sb.toString();
    }

    // ---- helpers ----

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return (s.length() <= max) ? s : s.substring(0, max);
    }

    private static String trimNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.US, "%g", v);
    }
}
