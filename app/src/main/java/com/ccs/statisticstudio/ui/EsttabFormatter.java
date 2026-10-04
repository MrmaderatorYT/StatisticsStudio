package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.engine.EstimatesStore;
import com.ccs.statisticstudio.engine.RegressionResult;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Builds side-by-side regression tables from stored estimates, in the shape journals
 * expect: coefficients with significance stars, standard errors (or t statistics) in
 * parentheses underneath, and a footer of model fit statistics.
 *
 * <p>Three renderings share one layout pass: fixed-width text for the console, LaTeX for
 * a manuscript, and CSV for a spreadsheet.
 */
public final class EsttabFormatter {

    /** Which quantity is printed in parentheses beneath each coefficient. */
    public enum Uncertainty {
        STANDARD_ERROR, T_STATISTIC, P_VALUE
    }

    /** Rendering options mirroring the common {@code esttab} switches. */
    public static class Options {
        public Uncertainty uncertainty = Uncertainty.STANDARD_ERROR;
        public boolean stars = true;
        public int decimals = 3;
        public String title = "";
        /** Column headings; defaults to the stored model names. */
        public List<String> customHeaders = new ArrayList<>();
    }

    private EsttabFormatter() {
    }

    /** Marks a coefficient with Stata's conventional significance stars. */
    public static String starsFor(double pValue) {
        if (Double.isNaN(pValue)) return "";
        if (pValue < 0.01) return "***";
        if (pValue < 0.05) return "**";
        if (pValue < 0.10) return "*";
        return "";
    }

    /** The union of coefficient names across models, in first-appearance order. */
    private static List<String> unionOfTerms(List<EstimatesStore.StoredModel> models) {
        Set<String> seen = new LinkedHashSet<>();
        for (EstimatesStore.StoredModel m : models) {
            seen.addAll(m.result.getIndepVarNames());
        }
        List<String> terms = new ArrayList<>(seen);
        // The intercept always sits at the bottom of a published table.
        terms.add("_cons");
        return terms;
    }

    /** Index of {@code term} in a model's coefficient vector, or -1 when it is absent. */
    private static int coefIndex(RegressionResult r, String term) {
        if ("_cons".equals(term)) {
            return r.hasConstant() ? r.getIndepVarNames().size() : -1;
        }
        List<String> names = r.getIndepVarNames();
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).equalsIgnoreCase(term)) return i;
        }
        return -1;
    }

    private static double uncertaintyValue(RegressionResult r, int idx, Uncertainty kind) {
        switch (kind) {
            case T_STATISTIC:
                return r.getTStats()[idx];
            case P_VALUE:
                return r.getPValues()[idx];
            case STANDARD_ERROR:
            default:
                return r.getStdErrors()[idx];
        }
    }

    // =====================================================================
    // Fixed-width console rendering
    // =====================================================================

    /** Renders the comparison table for the results terminal. */
    public static String formatText(List<EstimatesStore.StoredModel> models, Options options) {
        final Options opts = (options != null) ? options : new Options();
        List<String> terms = unionOfTerms(models);
        int nCols = models.size();

        int nameWidth = 16;
        for (String t : terms) {
            nameWidth = Math.max(nameWidth, Math.min(24, t.length() + 2));
        }
        int colWidth = 14;

        StringBuilder sb = new StringBuilder();
        sb.append('\n');
        if (opts.title != null && !opts.title.isEmpty()) {
            sb.append(opts.title).append('\n');
        }

        String rule = repeat('-', nameWidth + nCols * colWidth);
        sb.append(rule).append('\n');

        sb.append(pad("", nameWidth));
        for (int c = 0; c < nCols; c++) {
            String head = (c < opts.customHeaders.size())
                    ? opts.customHeaders.get(c)
                    : "(" + (c + 1) + ")";
            sb.append(padLeft(head, colWidth));
        }
        sb.append('\n');

        sb.append(pad("", nameWidth));
        for (EstimatesStore.StoredModel m : models) {
            sb.append(padLeft(truncate(m.result.getDepVarName(), colWidth - 2), colWidth));
        }
        sb.append('\n');
        sb.append(rule).append('\n');

        for (String term : terms) {
            boolean present = false;
            for (EstimatesStore.StoredModel m : models) {
                if (coefIndex(m.result, term) >= 0) {
                    present = true;
                    break;
                }
            }
            if (!present) continue;

            // Coefficient row.
            sb.append(pad(truncate(term, nameWidth - 1), nameWidth));
            for (EstimatesStore.StoredModel m : models) {
                int idx = coefIndex(m.result, term);
                if (idx < 0) {
                    sb.append(padLeft("", colWidth));
                } else {
                    String value = fmt(m.result.getCoefficients()[idx], opts.decimals);
                    if (opts.stars) value += starsFor(m.result.getPValues()[idx]);
                    sb.append(padLeft(value, colWidth));
                }
            }
            sb.append('\n');

            // Uncertainty row, in parentheses.
            sb.append(pad("", nameWidth));
            boolean any = false;
            StringBuilder line = new StringBuilder();
            for (EstimatesStore.StoredModel m : models) {
                int idx = coefIndex(m.result, term);
                if (idx < 0) {
                    line.append(padLeft("", colWidth));
                } else {
                    any = true;
                    double u = uncertaintyValue(m.result, idx, opts.uncertainty);
                    line.append(padLeft("(" + fmt(u, opts.decimals) + ")", colWidth));
                }
            }
            if (any) {
                sb.append(line).append('\n');
            } else {
                sb.setLength(sb.length() - nameWidth);
            }
        }

        sb.append(rule).append('\n');

        appendStatRow(sb, models, nameWidth, colWidth, "N", m -> String.valueOf(m.result.getNObs()));
        appendStatRow(sb, models, nameWidth, colWidth, "R-sq", m ->
                isLikelihoodModel(m.result) ? "" : fmt(m.result.getR2(), opts.decimals));
        appendStatRow(sb, models, nameWidth, colWidth, "adj. R-sq", m ->
                isLikelihoodModel(m.result) ? "" : fmt(m.result.getAdjR2(), opts.decimals));
        appendStatRow(sb, models, nameWidth, colWidth, "F", m ->
                isLikelihoodModel(m.result) ? "" : fmt(m.result.getFStat(), 2));
        appendStatRow(sb, models, nameWidth, colWidth, "Pseudo R-sq", m ->
                isLikelihoodModel(m.result) ? fmt(m.result.getExtraStat("r2_p", Double.NaN), opts.decimals) : "");
        appendStatRow(sb, models, nameWidth, colWidth, "Log lik.", m ->
                isLikelihoodModel(m.result) ? fmt(m.result.getExtraStat("ll", Double.NaN), 2) : "");

        sb.append(rule).append('\n');
        if (opts.stars) {
            sb.append(uncertaintyLegend(opts.uncertainty)).append('\n');
            sb.append("* p<0.10, ** p<0.05, *** p<0.01\n");
        }
        return sb.toString();
    }

    private interface StatExtractor {
        String extract(EstimatesStore.StoredModel model);
    }

    private static void appendStatRow(StringBuilder sb, List<EstimatesStore.StoredModel> models,
                                      int nameWidth, int colWidth, String label, StatExtractor fn) {
        List<String> values = new ArrayList<>();
        boolean any = false;
        for (EstimatesStore.StoredModel m : models) {
            String v = fn.extract(m);
            if (v != null && !v.isEmpty()) any = true;
            values.add(v == null ? "" : v);
        }
        if (!any) return;

        sb.append(pad(label, nameWidth));
        for (String v : values) {
            sb.append(padLeft(v, colWidth));
        }
        sb.append('\n');
    }

    private static boolean isLikelihoodModel(RegressionResult r) {
        String kind = r.getEstimatorKind();
        return "logit".equals(kind) || "probit".equals(kind);
    }

    private static String uncertaintyLegend(Uncertainty u) {
        switch (u) {
            case T_STATISTIC: return "t statistics in parentheses";
            case P_VALUE: return "p-values in parentheses";
            case STANDARD_ERROR:
            default: return "Standard errors in parentheses";
        }
    }

    // =====================================================================
    // LaTeX
    // =====================================================================

    /** Renders the same table as a self-contained LaTeX {@code table} environment. */
    public static String formatLatex(List<EstimatesStore.StoredModel> models, Options opts) {
        if (opts == null) opts = new Options();
        List<String> terms = unionOfTerms(models);
        int nCols = models.size();

        StringBuilder sb = new StringBuilder();
        sb.append("\\begin{table}[htbp]\\centering\n");
        String caption = (opts.title == null || opts.title.isEmpty()) ? "Regression results" : opts.title;
        sb.append("\\caption{").append(escapeLatex(caption)).append("}\n");
        sb.append("\\begin{tabular}{l").append(repeat('c', nCols)).append("}\n");
        sb.append("\\hline\\hline\n");

        sb.append("            ");
        for (int c = 0; c < nCols; c++) {
            String head = (c < opts.customHeaders.size()) ? opts.customHeaders.get(c) : "(" + (c + 1) + ")";
            sb.append("&").append(escapeLatex(head)).append(' ');
        }
        sb.append("\\\\\n");

        sb.append("            ");
        for (EstimatesStore.StoredModel m : models) {
            sb.append("&").append(escapeLatex(m.result.getDepVarName())).append(' ');
        }
        sb.append("\\\\\n\\hline\n");

        for (String term : terms) {
            sb.append(escapeLatex(term)).append(' ');
            for (EstimatesStore.StoredModel m : models) {
                int idx = coefIndex(m.result, term);
                if (idx < 0) {
                    sb.append("&        ");
                } else {
                    String value = fmt(m.result.getCoefficients()[idx], opts.decimals);
                    if (opts.stars) {
                        String st = starsFor(m.result.getPValues()[idx]);
                        if (!st.isEmpty()) value += "\\sym{" + st + "}";
                    }
                    sb.append('&').append(value).append(' ');
                }
            }
            sb.append("\\\\\n");

            sb.append("            ");
            for (EstimatesStore.StoredModel m : models) {
                int idx = coefIndex(m.result, term);
                if (idx < 0) {
                    sb.append("&        ");
                } else {
                    double u = uncertaintyValue(m.result, idx, opts.uncertainty);
                    sb.append("&(").append(fmt(u, opts.decimals)).append(") ");
                }
            }
            sb.append("\\\\\n");
        }

        sb.append("\\hline\n");
        sb.append("Observations ");
        for (EstimatesStore.StoredModel m : models) {
            sb.append('&').append(m.result.getNObs()).append(' ');
        }
        sb.append("\\\\\n");

        boolean anyLinear = false;
        for (EstimatesStore.StoredModel m : models) {
            if (!isLikelihoodModel(m.result)) anyLinear = true;
        }
        if (anyLinear) {
            sb.append("$R^2$ ");
            for (EstimatesStore.StoredModel m : models) {
                sb.append('&').append(isLikelihoodModel(m.result) ? "" : fmt(m.result.getR2(), opts.decimals)).append(' ');
            }
            sb.append("\\\\\n");
        }

        sb.append("\\hline\\hline\n");
        sb.append("\\multicolumn{").append(nCols + 1).append("}{l}{\\footnotesize ")
                .append(uncertaintyLegend(opts.uncertainty)).append("}\\\\\n");
        if (opts.stars) {
            sb.append("\\multicolumn{").append(nCols + 1)
                    .append("}{l}{\\footnotesize \\sym{*} \\(p<0.10\\), \\sym{**} \\(p<0.05\\), \\sym{***} \\(p<0.01\\)}\\\\\n");
        }
        sb.append("\\end{tabular}\n");
        sb.append("\\end{table}\n");
        return sb.toString();
    }

    // =====================================================================
    // CSV
    // =====================================================================

    /** Renders the table as CSV, one row per coefficient and per uncertainty line. */
    public static String formatCsv(List<EstimatesStore.StoredModel> models, Options opts) {
        if (opts == null) opts = new Options();
        List<String> terms = unionOfTerms(models);

        StringBuilder sb = new StringBuilder();
        sb.append("term");
        for (int c = 0; c < models.size(); c++) {
            String head = (c < opts.customHeaders.size()) ? opts.customHeaders.get(c) : "(" + (c + 1) + ")";
            sb.append(',').append(csvEscape(head));
        }
        sb.append('\n');

        sb.append("depvar");
        for (EstimatesStore.StoredModel m : models) {
            sb.append(',').append(csvEscape(m.result.getDepVarName()));
        }
        sb.append('\n');

        for (String term : terms) {
            sb.append(csvEscape(term));
            for (EstimatesStore.StoredModel m : models) {
                int idx = coefIndex(m.result, term);
                if (idx < 0) {
                    sb.append(',');
                } else {
                    String value = fmt(m.result.getCoefficients()[idx], opts.decimals);
                    if (opts.stars) value += starsFor(m.result.getPValues()[idx]);
                    sb.append(',').append(csvEscape(value));
                }
            }
            sb.append('\n');

            sb.append(csvEscape(term + "_se"));
            for (EstimatesStore.StoredModel m : models) {
                int idx = coefIndex(m.result, term);
                if (idx < 0) {
                    sb.append(',');
                } else {
                    sb.append(',').append(fmt(uncertaintyValue(m.result, idx, opts.uncertainty), opts.decimals));
                }
            }
            sb.append('\n');
        }

        sb.append("N");
        for (EstimatesStore.StoredModel m : models) {
            sb.append(',').append(m.result.getNObs());
        }
        sb.append('\n');

        sb.append("r2");
        for (EstimatesStore.StoredModel m : models) {
            sb.append(',').append(isLikelihoodModel(m.result) ? "" : fmt(m.result.getR2(), opts.decimals));
        }
        sb.append('\n');
        return sb.toString();
    }

    // ---- Small formatting helpers ----

    private static String fmt(double v, int decimals) {
        if (Double.isNaN(v)) return "";
        if (Double.isInfinite(v)) return v > 0 ? "inf" : "-inf";
        return String.format(Locale.US, "%." + decimals + "f", v);
    }

    private static String pad(String s, int width) {
        if (s.length() >= width) return s;
        return s + repeat(' ', width - s.length());
    }

    private static String padLeft(String s, int width) {
        if (s.length() >= width) return s;
        return repeat(' ', width - s.length()) + s;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return (s.length() <= max) ? s : s.substring(0, max);
    }

    private static String repeat(char c, int n) {
        if (n <= 0) return "";
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    private static String escapeLatex(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\textbackslash{}")
                .replace("_", "\\_")
                .replace("&", "\\&")
                .replace("%", "\\%")
                .replace("#", "\\#")
                .replace("$", "\\$");
    }

    private static String csvEscape(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
