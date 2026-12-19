package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.ExtendedRegressions;
import com.ccs.statisticstudio.engine.LinAlg;

import java.util.Locale;

/**
 * Stata-style output for the multi-equation estimators in {@link ExtendedRegressions}:
 * a header block, a coefficient table grouped by equation, ancillary parameters and
 * footer tests.
 */
public final class RegressionsFormatter {

    private static final String RULE =
            "------------------------------------------------------------------------------";
    private static final String SPLIT =
            "-------------+----------------------------------------------------------------";

    private RegressionsFormatter() {
    }

    public static String format(ExtendedRegressions.MultiFit f) {
        StringBuilder sb = new StringBuilder("\n");
        for (String note : f.notes) sb.append(note).append('\n');
        if (!f.notes.isEmpty()) sb.append('\n');
        if (!Double.isNaN(f.ll) && f.iterations > 0) {
            sb.append(String.format(Locale.US, "Iteration %d:   log likelihood = %.6f%n%n",
                    f.iterations, f.ll));
        }
        for (String[] h : f.header) {
            if (h[1].isEmpty()) {
                sb.append(h[0]).append('\n');
            } else if (h[2].isEmpty()) {
                sb.append(String.format(Locale.US, "%-48s%s%n", h[0], h[1]));
            } else {
                sb.append(String.format(Locale.US, "%-48s%-17s= %9s%n", h[0], h[1], h[2]));
            }
        }
        sb.append('\n');

        String stat = f.tStats ? "t" : "z";
        String pl = f.tStats ? "P>|t|" : "P>|z|";
        double crit = f.tStats ? Distributions.invttail(f.dfResid, 0.025) : 1.959963984540054;
        sb.append(RULE).append('\n');
        sb.append(String.format(Locale.US,
                "%12s | Coefficient  Std. err. %6s    %-8s [95%% conf. interval]%n",
                trunc(f.depVar), stat, pl));
        sb.append(SPLIT).append('\n');

        String current = null;
        for (int j = 0; j < f.b.length; j++) {
            if (j == f.ancillaryStart) {
                sb.append(SPLIT).append('\n');
                current = null;
            }
            String eq = f.eq.get(j);
            if (!eq.isEmpty() && !eq.equals(current)) {
                if (current != null) sb.append(SPLIT).append('\n');
                sb.append(String.format(Locale.US, "%-12s |%n", trunc(eq)));
                current = eq;
            }
            double b = f.b[j], se = f.se(j);
            double z = se > 0 ? b / se : 0;
            double p = f.tStats ? 2 * Distributions.ttail(f.dfResid, Math.abs(z))
                    : LinAlg.normalTwoSidedPval(z);
            sb.append(String.format(Locale.US, "%12s | %11.7g %10.7g %7.2f   %6.3f    %10.7g  %10.7g%n",
                    trunc(f.labels.get(j)), b, se, z, p, b - crit * se, b + crit * se));
        }
        if (!f.aux.isEmpty()) {
            sb.append(SPLIT).append('\n');
            for (ExtendedRegressions.Aux a : f.aux) {
                if (Double.isNaN(a.se)) {
                    sb.append(String.format(Locale.US, "%12s | %11.7g%n", trunc(a.label), a.est));
                } else {
                    sb.append(String.format(Locale.US, "%12s | %11.7g %10.7g %24s%10.7g  %10.7g%n",
                            trunc(a.label), a.est, a.se, "", a.lo, a.hi));
                }
            }
        }
        sb.append(RULE).append('\n');
        for (String line : f.footer) sb.append(line).append('\n');
        return sb.toString();
    }

    private static String trunc(String s) {
        if (s == null) return "";
        return s.length() <= 12 ? s : s.substring(0, 10) + "~" + s.charAt(s.length() - 1);
    }
}
