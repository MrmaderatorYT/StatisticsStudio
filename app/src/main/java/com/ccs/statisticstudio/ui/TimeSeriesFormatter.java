package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.TimeSeriesModels;

import java.util.List;
import java.util.Locale;

/** Stata-style console layouts for the time-series commands. */
public final class TimeSeriesFormatter {

    private static final String RULE = repeat('-', 78);
    private static final String TOP = repeat('-', 13) + "+" + repeat('-', 64);

    private TimeSeriesFormatter() {
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    private static String num(double v, int width, int dec) {
        if (Double.isNaN(v)) return String.format(Locale.US, "%" + width + "s", ".");
        return String.format(Locale.US, "%" + width + "." + dec + "f", v);
    }

    /** Stata-like %9.0g: as many significant digits as fit in nine characters. */
    static String g(double v) {
        if (Double.isNaN(v)) return ".";
        for (int d = 7; d >= 1; d--) {
            String t = String.format(Locale.US, "%." + d + "g", v);
            if (t.contains("e")) continue;
            if (t.contains(".")) t = t.replaceAll("0+$", "").replaceAll("\\.$", "");
            if (t.length() <= 9) return t;
        }
        return String.format(Locale.US, "%.3e", v);
    }

    private static String abbrev(String s, int w) {
        if (s.length() <= w) return s;
        return s.substring(0, w - 1) + "~";
    }

    // =====================================================================
    // Unit-root tests
    // =====================================================================

    public static String formatUnitRoot(TimeSeriesModels.UnitRootResult r, String var, boolean regress) {
        StringBuilder sb = new StringBuilder("\n");
        boolean pp = "pperron".equals(r.test);
        String title = pp ? "Phillips-Perron test for unit root"
                : (r.lags > 0 ? "Augmented Dickey-Fuller test for unit root" : "Dickey-Fuller test for unit root");
        sb.append(String.format(Locale.US, "%-50s Number of obs   = %10d%n", title, r.nObs));
        if (pp) sb.append(String.format(Locale.US, "%-50s Newey-West lags = %10d%n", "", r.lags));
        sb.append('\n');
        boolean drift = r.det == TimeSeriesModels.Deterministic.DRIFT;
        sb.append(drift ? "                               ----------- Z(t) has t-distribution -----------\n"
                : "                               ---------- Interpolated Dickey-Fuller ---------\n");
        sb.append("                  Test         1% critical       5% critical      10% critical\n");
        sb.append("               Statistic           value             value             value\n");
        sb.append(RULE).append('\n');
        if (pp) {
            sb.append(String.format(Locale.US, " Z(rho)    %12.3f      %12.3f      %12.3f      %12.3f%n",
                    r.zRho, r.cvRho[0], r.cvRho[1], r.cvRho[2]));
        }
        sb.append(String.format(Locale.US, " Z(t)      %12.3f      %12.3f      %12.3f      %12.3f%n",
                r.stat, r.cv[0], r.cv[1], r.cv[2]));
        sb.append(RULE).append('\n');
        if (drift) {
            sb.append(String.format(Locale.US, "p-value for Z(t) = %.4f%n", r.pValue));
        } else {
            sb.append(String.format(Locale.US, "MacKinnon approximate p-value for Z(t) = %.4f%n", r.pValue));
        }
        if (regress) {
            TimeSeriesModels.Ols o = r.regression;
            String dep = pp ? var : "D." + var;
            sb.append('\n').append(TOP.replace('+', '-')).append('\n');
            sb.append(String.format(Locale.US, "%12s | Coefficient  Std. err.      t    P>|t|     [95%% conf. interval]%n",
                    abbrev(dep, 12)));
            sb.append(TOP).append('\n');
            double tc = Distributions.invttail(o.n - o.k, 0.025);
            for (int j = 0; j < o.k; j++) {
                String nm = r.names.get(j);
                String label = nm.endsWith(".") ? nm + abbrev(var, 12 - nm.length()) : nm;
                double t = o.b[j] / o.se[j];
                double p = 2 * Distributions.ttail(o.n - o.k, Math.abs(t));
                sb.append(String.format(Locale.US, "%12s | %10s  %10s %8.2f   %6.3f    %10s  %10s%n",
                        abbrev(label, 12), g(o.b[j]), g(o.se[j]), t, p, g(o.b[j] - tc * o.se[j]), g(o.b[j] + tc * o.se[j])));
            }
            sb.append(TOP.replace('+', '-')).append('\n');
        }
        return sb.toString();
    }

    // =====================================================================
    // corrgram
    // =====================================================================

    public static String formatCorrgram(TimeSeriesModels.Corrgram c, boolean plot) {
        StringBuilder sb = new StringBuilder("\n");
        if (plot) {
            sb.append("                                          -1       0       1 -1       0       1\n");
            sb.append(" LAG       AC       PAC      Q     Prob>Q  [Autocorrelation]  [Partial autocor]\n");
        } else {
            sb.append(" LAG       AC       PAC      Q     Prob>Q\n");
        }
        sb.append(plot ? repeat('-', 79) : repeat('-', 41)).append('\n');
        for (int k = 0; k < c.ac.length; k++) {
            sb.append(String.format(Locale.US, "%-4d %9.4f %9.4f %8.4g %7.4f", k + 1, c.ac[k], c.pac[k], c.q[k], c.pq[k]));
            if (plot) sb.append("  ").append(bar(c.ac[k])).append(" ").append(bar(c.pac[k]));
            sb.append('\n');
        }
        return sb.toString();
    }

    /** A 17-character bar centred on '|', eight characters per unit either side. */
    static String bar(double v) {
        char[] cells = repeat(' ', 17).toCharArray();
        cells[8] = '|';
        if (!Double.isNaN(v)) {
            int len = (int) Math.round(Math.min(1, Math.abs(v)) * 8);
            for (int i = 1; i <= len; i++) cells[v > 0 ? 8 + i : 8 - i] = '-';
        }
        return new String(cells);
    }

    // =====================================================================
    // arima
    // =====================================================================

    public static String formatArima(TimeSeriesModels.ArimaResult r, String depName, List<String> xNames,
                                     TimeSeriesModels.ArimaSpec spec, String sample, String prefix) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append("ARIMA regression\n\n");
        int np = r.b.length;
        // Wald test of all parameters except the constant and sigma.
        int nb = xNames.size() + (spec.constant ? 1 : 0);
        int[] idx = new int[np - 1 - (spec.constant ? 1 : 0)];
        int c = 0;
        for (int j = 0; j < np - 1; j++) {
            if (spec.constant && j == xNames.size()) continue;
            idx[c++] = j;
        }
        double wald = Double.NaN;
        if (idx.length > 0 && r.V != null) {
            double[][] sub = new double[idx.length][idx.length];
            double[] bb = new double[idx.length];
            for (int a = 0; a < idx.length; a++) {
                bb[a] = r.b[idx[a]];
                for (int d = 0; d < idx.length; d++) sub[a][d] = r.V[idx[a]][idx[d]];
            }
            double[][] inv = com.ccs.statisticstudio.engine.LinAlg.invert(sub);
            if (inv != null) wald = com.ccs.statisticstudio.engine.LinAlg.quadraticForm(bb, inv);
        }
        sb.append(String.format(Locale.US, "%-48s Number of obs     = %10d%n", "Sample: " + sample, r.nObs));
        sb.append(String.format(Locale.US, "%-48s %-17s = %10s%n", "", "Wald chi2(" + idx.length + ")",
                num(wald, 10, 2).trim()));
        sb.append(String.format(Locale.US, "%-48s Prob > chi2       = %10s%n",
                "Log likelihood = " + String.format(Locale.US, "%.4f", r.ll),
                Double.isNaN(wald) ? "." : String.format(Locale.US, "%.4f", Distributions.chi2tail(idx.length, wald))));
        sb.append('\n').append(TOP.replace('+', '-')).append('\n');
        sb.append(String.format(Locale.US, "%12s |%28s%n", "", r.vceType));
        sb.append(String.format(Locale.US, "%12s | Coefficient  std. err.      z    P>|z|     [95%% conf. interval]%n",
                abbrev(depName, 12)));
        sb.append(TOP).append('\n');
        if (nb > 0) {
            sb.append(String.format(Locale.US, "%-12s |%n", abbrev(depName.substring(prefix.length()), 12)));
            for (int j = 0; j < xNames.size(); j++) row(sb, abbrev(prefix + xNames.get(j), 12), r.b[j], r.se[j]);
            if (spec.constant) row(sb, "_cons", r.b[xNames.size()], r.se[xNames.size()]);
            sb.append(TOP).append('\n');
        }
        if (spec.arLags.length + spec.maLags.length > 0) {
            sb.append(String.format(Locale.US, "%-12s |%n", "ARMA"));
            int k = nb;
            if (spec.arLags.length > 0) {
                sb.append(String.format(Locale.US, "%12s |%n", "ar"));
                for (int l : spec.arLags) { row(sb, "L" + l + ".", r.b[k], r.se[k]); k++; }
            }
            if (spec.maLags.length > 0) {
                sb.append(String.format(Locale.US, "%12s |%n", "ma"));
                for (int l : spec.maLags) { row(sb, "L" + l + ".", r.b[k], r.se[k]); k++; }
            }
            sb.append(TOP).append('\n');
        }
        double sigma = r.b[np - 1], sse = r.se[np - 1];
        double zc = Distributions.invnormal(0.975);
        sb.append(String.format(Locale.US, "%12s | %10s  %10s %8.2f   %6.3f    %10s  %10s%n",
                "/sigma", g(sigma), g(sse), sigma / sse, 2 * (1 - Distributions.normal(Math.abs(sigma / sse))),
                g(Math.max(0, sigma - zc * sse)), g(sigma + zc * sse)));
        sb.append(TOP.replace('+', '-')).append('\n');
        sb.append("Note: The test of the variance against zero is one sided, and the two-sided\n");
        sb.append("      confidence interval is truncated at zero.\n");
        if (!r.converged) sb.append("convergence not achieved\n");
        return sb.toString();
    }

    private static void row(StringBuilder sb, String label, double b, double se) {
        double z = b / se;
        double p = 2 * (1 - Distributions.normal(Math.abs(z)));
        double zc = Distributions.invnormal(0.975);
        sb.append(String.format(Locale.US, "%12s | %10s  %10s %8.2f   %6.3f    %10s  %10s%n",
                label, g(b), g(se), z, p, g(b - zc * se), g(b + zc * se)));
    }

    // =====================================================================
    // var
    // =====================================================================

    public static String formatVar(TimeSeriesModels.VarResult v, String sample) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append("Vector autoregression\n\n");
        int K = v.endog.size();
        sb.append(String.format(Locale.US, "%-47s Number of obs     = %10d%n", "Sample: " + sample, v.nObs));
        sb.append(String.format(Locale.US, "%-47s AIC               = %10.6g%n",
                "Log likelihood = " + String.format(Locale.US, "%.6g", v.ll), v.aic));
        sb.append(String.format(Locale.US, "%-47s HQIC              = %10.6g%n",
                "FPE            = " + String.format(Locale.US, "%.6g", v.fpe), v.hqic));
        sb.append(String.format(Locale.US, "%-47s SBIC              = %10.6g%n",
                "Det(Sigma_ml)  = " + String.format(Locale.US, "%.6g", v.detSigmaMl), v.sbic));
        sb.append('\n');
        sb.append("Equation           Parms      RMSE     R-sq      chi2     P>chi2\n");
        sb.append(repeat('-', 64)).append('\n');
        for (int k = 0; k < K; k++) {
            sb.append(String.format(Locale.US, "%-16s %6d  %9.6g  %7.4f  %8.6g   %7.4f%n",
                    abbrev(v.endog.get(k), 16), v.parmsPerEq, v.rmse[k], v.r2[k], v.chi2[k], v.pChi2[k]));
        }
        sb.append(repeat('-', 64)).append("\n\n");
        sb.append(TOP.replace('+', '-')).append('\n');
        sb.append(String.format(Locale.US, "%12s | Coefficient  Std. err.      z    P>|z|     [95%% conf. interval]%n", ""));
        sb.append(TOP).append('\n');
        for (int k = 0; k < K; k++) {
            sb.append(String.format(Locale.US, "%-12s |%n", abbrev(v.endog.get(k), 12)));
            String lastVar = null;
            for (int j = 0; j < v.parmsPerEq; j++) {
                String nm = v.coefNames.get(j);
                if (nm.equals("_cons")) {
                    row(sb, "_cons", v.coef[k][j], v.se[k][j]);
                    continue;
                }
                int dot = nm.indexOf('.');
                String varName = nm.substring(dot + 1);
                if (!varName.equals(lastVar)) {
                    sb.append(String.format(Locale.US, "%12s |%n", abbrev(varName, 12)));
                    lastVar = varName;
                }
                String op = nm.substring(0, dot);
                if (op.equals("L")) op = "L1";
                row(sb, op + ".", v.coef[k][j], v.se[k][j]);
            }
            sb.append(TOP).append('\n');
        }
        return sb.toString();
    }

    // =====================================================================
    // irf table
    // =====================================================================

    public static String formatIrfTable(TimeSeriesModels.Irf irf, double[][][] m, String stat, String name,
                                        List<String> impulses, List<String> responses) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append("Results from ").append(name).append("\n\n");
        int cols = impulses.size() * responses.size();
        StringBuilder head = new StringBuilder(String.format(Locale.US, "%6s", "step"));
        StringBuilder sub = new StringBuilder(String.format(Locale.US, "%6s", ""));
        int col = 1;
        StringBuilder key = new StringBuilder();
        for (String imp : impulses) {
            for (String resp : responses) {
                head.append(String.format(Locale.US, " | %11s", "(" + col + ")"));
                sub.append(String.format(Locale.US, " | %11s", stat));
                key.append(String.format(Locale.US, "(%d) irfname = %s, impulse = %s, and response = %s%n",
                        col, name, imp, resp));
                col++;
            }
        }
        String line = repeat('-', head.length());
        sb.append(line).append('\n').append(head).append('\n').append(sub).append('\n').append(line).append('\n');
        for (int s = 0; s <= irf.steps; s++) {
            sb.append(String.format(Locale.US, "%6d", s));
            for (String imp : impulses) {
                for (String resp : responses) {
                    int i = irf.names.indexOf(imp), r = irf.names.indexOf(resp);
                    sb.append(String.format(Locale.US, " | %11.6g", m[s][r][i]));
                }
            }
            sb.append('\n');
        }
        sb.append(line).append('\n').append(key);
        if (cols == 0) sb.append("(nothing to tabulate)\n");
        return sb.toString();
    }
}
