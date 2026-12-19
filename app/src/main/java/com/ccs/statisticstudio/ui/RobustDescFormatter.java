package com.ccs.statisticstudio.ui;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Locale;

/**
 * Console layouts for the replication prefixes ({@code bootstrap}, {@code jackknife}) and
 * the descriptive tables ({@code tabstat}, {@code table}, {@code pwcorr}).
 */
public final class RobustDescFormatter {

    public static final String RULE =
            "------------------------------------------------------------------------------";
    public static final String SPLIT =
            "-------------+----------------------------------------------------------------";

    private RobustDescFormatter() {
    }

    /**
     * Approximates Stata's {@code %9.0g}: up to seven significant digits, trailing zeros
     * dropped, switching to exponent form when the number does not fit the width.
     */
    public static String g(double v, int width) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return ".";
        if (v == 0) return "0";
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e9) {
            return String.format(Locale.US, "%.0f", v);
        }
        String s = new BigDecimal(v).round(new MathContext(7)).stripTrailingZeros().toPlainString();
        if (s.startsWith("0.")) s = s.substring(1);
        else if (s.startsWith("-0.")) s = "-" + s.substring(2);
        if (s.length() > width) {
            s = String.format(Locale.US, "%." + Math.max(1, width - 7) + "e", v);
        }
        return s;
    }

    /** Applies a user {@code format(%9.2f)}-style format when Java can read it, else {@link #g}. */
    public static String fmt(double v, String userFormat, int width) {
        if (userFormat != null && !Double.isNaN(v)) {
            String f = userFormat.trim().replace(",", "");
            if (f.matches("%-?\\d*\\.\\d+[fe]")) {
                return String.format(Locale.US, f, v).trim();
            }
        }
        return g(v, width);
    }

    public static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    public static String truncate(String s, int width) {
        if (s == null) return "";
        if (s.length() <= width) return s;
        return "~" + s.substring(s.length() - width + 1);
    }

    /** One header line "caption ... key = value" in the estimation-header layout. */
    public static String headerLine(String left, String key, String value) {
        return String.format(Locale.US, "%-48s%-16s= %9s%n", left, key, value);
    }

    /**
     * The coefficient table of a replication-based estimate.
     *
     * @param method   "Bootstrap" or "Jackknife"
     * @param normal   z statistics and normal-based intervals (bootstrap) rather than t
     * @param dfT      degrees of freedom of the t distribution when {@code normal} is false
     */
    public static String coefTable(String depName, String method, boolean normal, double dfT,
                                   List<String> names, double[] b, double[] se, double level) {
        StringBuilder sb = new StringBuilder();
        sb.append(RULE).append('\n');
        if (normal) {
            sb.append(String.format(Locale.US, "             |   Observed  %10s%26s%n",
                    method, "Normal-based"));
        } else {
            sb.append(String.format(Locale.US, "             |%22s%n", method));
        }
        String stat = normal ? "z" : "t";
        String pl = normal ? "P>|z|" : "P>|t|";
        sb.append(String.format(Locale.US,
                "%12s | Coefficient  std. err. %6s    %-8s [%.0f%% conf. interval]%n",
                truncate(depName == null ? "" : depName, 12), stat, pl, level));
        sb.append(SPLIT).append('\n');
        double alpha = (100.0 - level) / 200.0;
        double crit = normal
                ? com.ccs.statisticstudio.engine.Distributions.invnormal(1 - alpha)
                : com.ccs.statisticstudio.engine.Distributions.invttail(dfT, alpha);
        for (int i = 0; i < names.size(); i++) {
            double s = se[i];
            double t = (s > 0) ? b[i] / s : Double.NaN;
            double p = Double.NaN;
            if (!Double.isNaN(t)) {
                p = normal
                        ? 2 * (1 - com.ccs.statisticstudio.engine.Distributions.normal(Math.abs(t)))
                        : 2 * com.ccs.statisticstudio.engine.Distributions.ttail(dfT, Math.abs(t));
            }
            sb.append(String.format(Locale.US, "%12s | %11.4f %10.4f %7.2f   %6.3f    %10.4f  %10.4f%n",
                    truncate(names.get(i), 12), b[i], s, t, p, b[i] - crit * s, b[i] + crit * s));
        }
        sb.append(RULE).append('\n');
        return sb.toString();
    }
}
