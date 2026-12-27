package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.Nonparametric;
import com.ccs.statisticstudio.engine.Resampling;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Nonparametric tests and contingency-table statistics: ranksum, signrank, kwallis,
 * spearman, ktau, ksmirnov, swilk, prtest, sdtest and the twoway {@code tabulate}
 * options chi2, exact, lrchi2, V and expected.
 */
public final class NonparamCommands {

    private NonparamCommands() {
    }

    /** Commands that must receive an if/in/by-filtered dataframe. */
    public static final List<String> SAMPLE_RESTRICTED = Arrays.asList(
            "ranksum", "signrank", "kwallis", "spearman", "ktau", "ksmirnov", "swilk",
            "prtest", "sdtest");

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        try {
            switch (cmd.getCommandName()) {
                case "ranksum": ranksum(cmd, context); return true;
                case "signrank": signrank(cmd, context); return true;
                case "kwallis": kwallis(cmd, context); return true;
                case "spearman": spearman(cmd, context); return true;
                case "ktau": ktau(cmd, context); return true;
                case "ksmirnov": ksmirnov(cmd, context); return true;
                case "swilk": swilk(cmd, context); return true;
                case "prtest": prtest(cmd, context); return true;
                case "sdtest": sdtest(cmd, context); return true;
                default: return false;
            }
        } catch (CmdError e) {
            context.error(e.getMessage());
            return true;
        }
    }

    static final class CmdError extends RuntimeException {
        CmdError(String msg) {
            super(msg);
        }
    }

    // =====================================================================
    // Shared helpers
    // =====================================================================

    private static DataFrame data(ExecutionContext ctx) {
        DataFrame df = ctx.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) throw new CmdError("no observations\nr(2000);");
        return df;
    }

    static Series numeric(DataFrame df, String name) {
        if (!df.hasColumn(name)) throw new CmdError("variable " + name + " not found\nr(111);");
        Series s = df.getColumn(name);
        if (!s.isNumeric()) throw new CmdError(name + ": string variable not allowed\nr(109);");
        return s;
    }

    static boolean miss(double v) {
        return Double.isNaN(v) || StatMissingValue.isMissing(v);
    }

    private static double[] toArray(List<Double> l) {
        double[] a = new double[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return a;
    }

    /** Groups of {@code byVar}, in sort order: key label -> row indexes. */
    static final class Groups {
        final List<String> labels = new ArrayList<>();
        final List<List<Integer>> rows = new ArrayList<>();
    }

    static Groups groups(DataFrame df, String byVar, String valueVar) {
        return groups(df, byVar, valueVar, false);
    }

    /** @param missing make groups of the missing values too, after the others */
    private static Groups groups(DataFrame df, String byVar, String valueVar, boolean missing) {
        if (!df.hasColumn(byVar)) throw new CmdError("variable " + byVar + " not found\nr(111);");
        Series g = df.getColumn(byVar);
        Series v = valueVar == null ? null : numeric(df, valueVar);
        Map<Object, List<Integer>> map = new TreeMap<>((a, b) -> {
            if (a instanceof Double && b instanceof Double) return Double.compare((Double) a, (Double) b);
            if (a instanceof Double || b instanceof Double) return a instanceof Double ? -1 : 1;
            return a.toString().compareTo(b.toString());
        });
        Map<Object, String> lab = new LinkedHashMap<>();
        for (int i = 0; i < df.getRowCount(); i++) {
            if (v != null && miss(v.getDouble(i))) continue;
            Object key;
            if (g.isNumeric()) {
                double d = g.getDouble(i);
                if (miss(d) && !missing) continue;
                // As text, .a stays apart from the plain missing value.
                key = miss(d) ? (Object) g.getString(i) : (Object) d;
            } else {
                String s = g.getString(i);
                if ((s == null || s.isEmpty()) && !missing) continue;
                key = s == null ? "" : s;
            }
            map.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
            if (!lab.containsKey(key)) lab.put(key, g.getString(i));
        }
        Groups out = new Groups();
        for (Map.Entry<Object, List<Integer>> e : map.entrySet()) {
            out.labels.add(lab.get(e.getKey()));
            out.rows.add(e.getValue());
        }
        return out;
    }

    static Groups twoGroups(DataFrame df, String byVar, String valueVar) {
        Groups g = groups(df, byVar, valueVar);
        if (g.labels.size() > 2) throw new CmdError("more than 2 groups found, only 2 allowed\nr(420);");
        if (g.labels.size() < 2) throw new CmdError("1 group found, 2 required\nr(420);");
        return g;
    }

    static double[] values(Series s, List<Integer> rows) {
        List<Double> l = new ArrayList<>();
        for (int i : rows) {
            double d = s.getDouble(i);
            if (!miss(d)) l.add(d);
        }
        return toArray(l);
    }

    /**
     * Splits the command body (without name, qualifiers and options) at '=' or '=='.
     * Returns null when there is no equals sign.
     */
    static String[] equation(ParsedCommand cmd) {
        String body = body(cmd);
        int eq = body.indexOf('=');
        if (eq < 0) return null;
        String lhs = body.substring(0, eq).trim();
        String rhs = body.substring(eq + 1).trim();
        if (rhs.startsWith("=")) rhs = rhs.substring(1).trim();
        return new String[]{lhs, rhs};
    }

    private static String body(ParsedCommand cmd) {
        String raw = cmd.getRawCommand().trim();
        // cut options at the first top-level comma
        int depth = 0;
        boolean q = false;
        int cut = raw.length();
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '"') q = !q;
            else if (!q && ch == '(') depth++;
            else if (!q && ch == ')') depth--;
            else if (!q && depth == 0 && ch == ',') {
                cut = i;
                break;
            }
        }
        String s = raw.substring(0, cut);
        s = s.replaceFirst("^\\s*\\S+", "");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\s(if|in)\\s").matcher(" " + s + " ");
        if (m.find()) s = (" " + s + " ").substring(0, m.start()).trim();
        return s.trim();
    }

    static double parseNumber(String s, ExecutionContext ctx) {
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            double v = ExpressionEvaluator.evaluateForRow(s, ctx.getActiveDataFrame(), 0, ctx.getReturns());
            if (miss(v)) throw new CmdError("'" + s + "' found where number expected\nr(198);");
            return v;
        }
    }

    private static String label(String s, int w) {
        if (s.length() > w) s = s.substring(0, w - 1) + "~";
        return String.format(Locale.US, "%" + w + "s", s);
    }

    private static String fmtP(double p) {
        return String.format(Locale.US, "%.4f", p);
    }

    private static String g9(double v) {
        if (miss(v)) return "        .";
        double a = Math.abs(v);
        String s;
        if (a != 0 && (a >= 1e8 || a < 1e-4)) s = String.format(Locale.US, "%.3e", v);
        else {
            int intDigits = a < 1 ? 0 : (int) Math.floor(Math.log10(a)) + 1;
            int dec = Math.max(0, 7 - intDigits);
            s = String.format(Locale.US, "%." + dec + "f", v);
            if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
            if (s.startsWith("0.")) s = s.substring(1);
            else if (s.startsWith("-0.")) s = "-" + s.substring(2);
        }
        return String.format(Locale.US, "%9s", s);
    }

    private static ReturnContext returns(ExecutionContext ctx) {
        ReturnContext r = ctx.getReturns();
        r.clearR();
        return r;
    }

    // =====================================================================
    // ranksum
    // =====================================================================

    private static void ranksum(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        List<String> vars = cmd.getVarList();
        String by = cmd.getOptionValue("by");
        if (vars.isEmpty() || by == null) throw new CmdError("option by() required\nr(198);");
        String var = vars.get(0);
        Series s = numeric(df, var);
        Groups g = twoGroups(df, by, var);
        double[] a = values(s, g.rows.get(0));
        double[] b = values(s, g.rows.get(1));
        int n1 = a.length, n2 = b.length, n = n1 + n2;
        double[] all = new double[n];
        System.arraycopy(a, 0, all, 0, n1);
        System.arraycopy(b, 0, all, n1, n2);
        double[] r = Nonparametric.ranks(all);
        double r1 = 0;
        for (int i = 0; i < n1; i++) r1 += r[i];
        double r2 = (double) n * (n + 1) / 2 - r1;
        double e1 = n1 * (n + 1.0) / 2, e2 = n2 * (n + 1.0) / 2;
        double varU = (double) n1 * n2 * (n + 1) / 12.0;
        double adj = -(double) n1 * n2 * Nonparametric.tieSum(all) / (12.0 * n * (n - 1));
        double vadj = varU + adj;
        double z = (r1 - e1) / Math.sqrt(vadj);
        double p = 2 * (1 - Distributions.normal(Math.abs(z)));
        // P(group1 > group2) = U1 / (n1 n2)
        double porder = (r1 - n1 * (n1 + 1) / 2.0) / ((double) n1 * n2);

        StringBuilder sb = new StringBuilder();
        sb.append("\nTwo-sample Wilcoxon rank-sum (Mann-Whitney) test\n\n");
        sb.append(label(by, 12)).append(" |      Obs    Rank sum    Expected\n");
        sb.append("-------------+---------------------------------\n");
        sb.append(String.format(Locale.US, "%s | %8d %11s %11s\n", label(g.labels.get(0), 12), n1, num(r1), num(e1)));
        sb.append(String.format(Locale.US, "%s | %8d %11s %11s\n", label(g.labels.get(1), 12), n2, num(r2), num(e2)));
        sb.append("-------------+---------------------------------\n");
        sb.append(String.format(Locale.US, "%s | %8d %11s %11s\n\n", label("Combined", 12), n, num(r1 + r2), num(e1 + e2)));
        sb.append(String.format(Locale.US, "Unadjusted variance  %10.2f\n", varU));
        sb.append(String.format(Locale.US, "Adjustment for ties  %10.2f\n", adj));
        sb.append("                     ----------\n");
        sb.append(String.format(Locale.US, "Adjusted variance    %10.2f\n\n", vadj));
        sb.append("H0: ").append(var).append("(").append(by).append("==").append(g.labels.get(0))
                .append(") = ").append(var).append("(").append(by).append("==").append(g.labels.get(1)).append(")\n");
        sb.append(String.format(Locale.US, "         z = %7.3f\n", z));
        sb.append(String.format(Locale.US, "Prob > |z| = %7.4f\n", p));
        if (cmd.hasOption("porder")) {
            sb.append(String.format(Locale.US, "\nP{%s(%s==%s) > %s(%s==%s)} = %.3f\n",
                    var, by, g.labels.get(0), var, by, g.labels.get(1), porder));
        }
        ctx.log(sb.toString());
        ReturnContext ret = returns(ctx);
        ret.setR("N_1", n1);
        ret.setR("N_2", n2);
        ret.setR("z", z);
        ret.setR("p", p);
        ret.setR("Var_a", vadj);
        ret.setR("sum_obs", r1);
        ret.setR("sum_exp", e1);
        ret.setR("porder", porder);
        Explain.remember(ctx, new Finding(Finding.Kind.RANKS_TWO, cmd.getRawCommand()).with("var", var).with("by", by)
                .with("group1", g.labels.get(0)).with("group2", g.labels.get(1))
                .with("median1", median(a)).with("median2", median(b)).with("porder", porder).with("p", p));
    }

    private static String num(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) return String.format(Locale.US, "%.0f", v);
        return String.format(Locale.US, "%.1f", v);
    }

    // =====================================================================
    // signrank
    // =====================================================================

    private static void signrank(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        String[] eq = equation(cmd);
        if (eq == null || eq[0].isEmpty() || eq[1].isEmpty())
            throw new CmdError("syntax: signrank varname = exp\nr(198);");
        String var = eq[0];
        Series s = numeric(df, var);
        boolean rhsVar = df.hasColumn(eq[1]);
        Series t = rhsVar ? numeric(df, eq[1]) : null;
        double c = rhsVar ? 0 : parseNumber(eq[1], ctx);
        List<Double> dl = new ArrayList<>();
        for (int i = 0; i < df.getRowCount(); i++) {
            double x = s.getDouble(i);
            double y = rhsVar ? t.getDouble(i) : c;
            if (miss(x) || miss(y)) continue;
            dl.add(x - y);
        }
        double[] d = toArray(dl);
        int n = d.length;
        if (n == 0) throw new CmdError("no observations\nr(2000);");
        double[] ad = new double[n];
        for (int i = 0; i < n; i++) ad[i] = Math.abs(d[i]);
        double[] r = Nonparametric.ranks(ad);
        int npos = 0, nneg = 0, nzero = 0;
        double sp = 0, sn = 0, sz = 0;
        List<Double> nonzero = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (d[i] > 0) {
                npos++;
                sp += r[i];
                nonzero.add(ad[i]);
            } else if (d[i] < 0) {
                nneg++;
                sn += r[i];
                nonzero.add(ad[i]);
            } else {
                nzero++;
                sz += r[i];
            }
        }
        double total = n * (n + 1.0) / 2;
        double expd = (total - sz) / 2;
        double varU = n * (n + 1.0) * (2.0 * n + 1) / 24.0;
        double adjZero = -nzero * (nzero + 1.0) * (2.0 * nzero + 1) / 24.0;
        double adjTies = -Nonparametric.tieSum(toArray(nonzero)) / 48.0;
        double vadj = varU + adjZero + adjTies;
        double z = (sp - expd) / Math.sqrt(vadj);
        double p = 2 * (1 - Distributions.normal(Math.abs(z)));

        StringBuilder sb = new StringBuilder();
        sb.append("\nWilcoxon signed-rank test\n\n");
        sb.append("        Sign |      Obs   Sum ranks    Expected\n");
        sb.append("-------------+---------------------------------\n");
        sb.append(String.format(Locale.US, "    Positive | %8d %11s %11s\n", npos, num(sp), num(expd)));
        sb.append(String.format(Locale.US, "    Negative | %8d %11s %11s\n", nneg, num(sn), num(expd)));
        sb.append(String.format(Locale.US, "        Zero | %8d %11s %11s\n", nzero, num(sz), num(sz)));
        sb.append("-------------+---------------------------------\n");
        sb.append(String.format(Locale.US, "         All | %8d %11s %11s\n\n", n, num(total), num(total)));
        sb.append(String.format(Locale.US, "Unadjusted variance  %10.2f\n", varU));
        sb.append(String.format(Locale.US, "Adjustment for ties  %10.2f\n", adjTies));
        sb.append(String.format(Locale.US, "Adjustment for zeros %10.2f\n", adjZero));
        sb.append("                     ----------\n");
        sb.append(String.format(Locale.US, "Adjusted variance    %10.2f\n\n", vadj));
        sb.append("H0: ").append(var).append(" = ").append(eq[1]).append('\n');
        sb.append(String.format(Locale.US, "         z = %7.3f\n", z));
        sb.append(String.format(Locale.US, "Prob > |z| = %7.4f\n", p));
        ctx.log(sb.toString());
        ReturnContext ret = returns(ctx);
        ret.setR("N", n);
        ret.setR("N_pos", npos);
        ret.setR("N_neg", nneg);
        ret.setR("N_tie", nzero);
        ret.setR("sum_pos", sp);
        ret.setR("sum_neg", sn);
        ret.setR("z", z);
        ret.setR("p", p);
        ret.setR("Var_a", vadj);
        Explain.remember(ctx, new Finding(Finding.Kind.RANKS_PAIRED, cmd.getRawCommand()).with("var", var)
                .with("other", eq[1]).with("n", n).with("npos", npos).with("nneg", nneg).with("median", median(d))
                .with("rank", sp + sn > 0 ? (sp - sn) / (sp + sn) : 0).with("p", p));
    }

    // =====================================================================
    // kwallis
    // =====================================================================

    private static void kwallis(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        List<String> vars = cmd.getVarList();
        String by = cmd.getOptionValue("by");
        if (vars.isEmpty() || by == null) throw new CmdError("option by() required\nr(198);");
        String var = vars.get(0);
        Series s = numeric(df, var);
        Groups g = groups(df, by, var);
        int k = g.labels.size();
        if (k < 2) throw new CmdError("1 group found, 2 or more required\nr(420);");
        List<double[]> vals = new ArrayList<>();
        int n = 0;
        for (List<Integer> rows : g.rows) {
            double[] v = values(s, rows);
            vals.add(v);
            n += v.length;
        }
        double[] all = new double[n];
        int pos = 0;
        for (double[] v : vals) {
            System.arraycopy(v, 0, all, pos, v.length);
            pos += v.length;
        }
        double[] r = Nonparametric.ranks(all);
        double[] rs = new double[k];
        pos = 0;
        double h = 0;
        for (int j = 0; j < k; j++) {
            for (int i = 0; i < vals.get(j).length; i++) rs[j] += r[pos++];
            h += rs[j] * rs[j] / vals.get(j).length;
        }
        h = 12.0 / ((double) n * (n + 1)) * h - 3.0 * (n + 1);
        double ht = h / (1 - Nonparametric.tieSum(all) / ((double) n * n * n - n));
        int dfree = k - 1;
        double p = Distributions.chi2tail(dfree, h);
        double pt = Distributions.chi2tail(dfree, ht);

        StringBuilder sb = new StringBuilder();
        sb.append("\nKruskal-Wallis equality-of-populations rank test\n\n");
        sb.append("  +-------------------------------+\n");
        sb.append(String.format(Locale.US, "  | %s |  Obs |  Rank sum |\n", label(by, 12)));
        sb.append("  |--------------+------+-----------|\n");
        for (int j = 0; j < k; j++) {
            sb.append(String.format(Locale.US, "  | %s | %4d | %9s |\n", label(g.labels.get(j), 12),
                    vals.get(j).length, String.format(Locale.US, "%.2f", rs[j])));
        }
        sb.append("  +-------------------------------+\n\n");
        sb.append(String.format(Locale.US, "chi2(%d) = %8.3f\nProb    = %8.4f\n\n", dfree, h, p));
        sb.append(String.format(Locale.US, "chi2(%d) with ties = %8.3f\nProb              = %8.4f\n", dfree, ht, pt));
        ctx.log(sb.toString());
        ReturnContext ret = returns(ctx);
        ret.setR("df", dfree);
        ret.setR("chi2", h);
        ret.setR("chi2_adj", ht);
        ret.setR("p", p);
        ret.setR("p_adj", pt);
        double[] medians = new double[k];
        for (int j = 0; j < k; j++) medians[j] = median(vals.get(j));
        // Epsilon-squared: the share of the variation in ranks that lies between the groups.
        Explain.remember(ctx, manyGroups(Finding.Kind.RANKS_MANY, cmd, var, by, g.labels, medians)
                .with("share", ht / (n - 1.0)).with("p", pt));
    }

    static double median(double[] values) {
        double[] v = values.clone();
        Arrays.sort(v);
        return Resampling.percentile(v, 50);
    }

    /** The groups with the largest and the smallest {@code level}. */
    static Finding manyGroups(Finding.Kind kind, ParsedCommand cmd, String var, String by, List<String> labels,
                              double[] level) {
        int top = 0;
        int bottom = 0;
        for (int j = 1; j < level.length; j++) {
            if (level[j] > level[top]) top = j;
            if (level[j] < level[bottom]) bottom = j;
        }
        return new Finding(kind, cmd.getRawCommand()).with("var", var).with("by", by).with("groups", level.length)
                .with("top", labels.get(top)).with("topValue", level[top])
                .with("bottom", labels.get(bottom)).with("bottomValue", level[bottom]);
    }

    /** Remembers the strongest pair of a correlation matrix. */
    static void rememberCorrelation(ExecutionContext ctx, ParsedCommand cmd, List<String> vars, double[][] r,
                                    double[][] p, boolean ranks) {
        int a = -1;
        int b = -1;
        for (int i = 0; i < r.length; i++) {
            for (int j = 0; j < i; j++) {
                if (Double.isNaN(r[i][j])) continue;
                if (a < 0 || Math.abs(r[i][j]) > Math.abs(r[a][b])) {
                    a = i;
                    b = j;
                }
            }
        }
        if (a < 0) return;
        Explain.remember(ctx, new Finding(Finding.Kind.CORRELATION, cmd.getRawCommand())
                .with("a", vars.get(b)).with("b", vars.get(a)).with("r", r[a][b]).with("p", p[a][b])
                .with("pairs", vars.size() * (vars.size() - 1) / 2.0).with("method", ranks ? "ranks" : "line"));
    }

    // =====================================================================
    // spearman / ktau
    // =====================================================================

    private static List<String> corrVars(ParsedCommand cmd, DataFrame df) {
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        if (vars.size() < 2) throw new CmdError("too few variables specified\nr(102);");
        for (String v : vars) numeric(df, v);
        return vars;
    }

    /** Complete cases across all vars (listwise) or for a pair (pairwise). */
    private static double[][] pairData(DataFrame df, String a, String b, List<String> listwise) {
        List<Double> xs = new ArrayList<>(), ys = new ArrayList<>();
        Series sa = df.getColumn(a), sb = df.getColumn(b);
        outer:
        for (int i = 0; i < df.getRowCount(); i++) {
            if (listwise != null) {
                for (String v : listwise) if (miss(df.getColumn(v).getDouble(i))) continue outer;
            }
            double x = sa.getDouble(i), y = sb.getDouble(i);
            if (miss(x) || miss(y)) continue;
            xs.add(x);
            ys.add(y);
        }
        return new double[][]{toArray(xs), toArray(ys)};
    }

    private static double[] spearmanPair(double[] x, double[] y) {
        int n = x.length;
        double rho = Nonparametric.pearson(Nonparametric.ranks(x), Nonparametric.ranks(y));
        double t = rho * Math.sqrt((n - 2) / (1 - rho * rho));
        double p = Math.abs(rho) >= 1 ? 0 : 2 * Distributions.ttail(n - 2, Math.abs(t));
        return new double[]{rho, p, n};
    }

    private static void spearman(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        List<String> vars = corrVars(cmd, df);
        boolean pw = cmd.hasOption("pw");
        if (vars.size() == 2) {
            double[][] xy = pairData(df, vars.get(0), vars.get(1), null);
            int n = xy[0].length;
            if (n < 3) throw new CmdError("insufficient observations\nr(2001);");
            double[] r = spearmanPair(xy[0], xy[1]);
            StringBuilder sb = new StringBuilder();
            sb.append(String.format(Locale.US, "\n Number of obs = %8d\nSpearman's rho = %12.4f\n\n", n, r[0]));
            sb.append("Test of H0: ").append(vars.get(0)).append(" and ").append(vars.get(1))
                    .append(" are independent\n");
            sb.append(String.format(Locale.US, "    Prob > |t| = %12.4f\n", r[1]));
            ctx.log(sb.toString());
            ReturnContext ret = returns(ctx);
            ret.setR("N", n);
            ret.setR("rho", r[0]);
            ret.setR("p", r[1]);
            rememberCorrelation(ctx, cmd, vars, new double[][]{{1, r[0]}, {r[0], 1}},
                    new double[][]{{0, r[1]}, {r[1], 0}}, true);
            return;
        }
        String stats = cmd.getOptionValue("stats");
        boolean showP = stats != null && stats.contains("p");
        boolean showN = stats != null && stats.contains("obs");
        int k = vars.size();
        double[][] rho = new double[k][k], pv = new double[k][k], nn = new double[k][k];
        for (int i = 0; i < k; i++) {
            for (int j = 0; j <= i; j++) {
                double[][] xy = pairData(df, vars.get(i), vars.get(j), pw ? null : vars);
                double[] r = xy[0].length >= 3 ? spearmanPair(xy[0], xy[1])
                        : new double[]{Double.NaN, Double.NaN, xy[0].length};
                if (i == j) {
                    r[0] = 1;
                    r[1] = Double.NaN;
                }
                rho[i][j] = rho[j][i] = r[0];
                pv[i][j] = pv[j][i] = r[1];
                nn[i][j] = nn[j][i] = r[2];
            }
        }
        StringBuilder sb = new StringBuilder();
        if (!pw) sb.append(String.format(Locale.US, "\n(obs=%d)\n", (int) nn[0][0]));
        sb.append("\n             |");
        for (String v : vars) sb.append(label(v, 9)).append(' ');
        sb.append("\n-------------+");
        for (int j = 0; j < k; j++) sb.append("----------");
        sb.append('\n');
        for (int i = 0; i < k; i++) {
            sb.append(label(vars.get(i), 12)).append(" |");
            for (int j = 0; j <= i; j++) sb.append(String.format(Locale.US, "%9.4f ", rho[i][j]));
            sb.append('\n');
            if (showP) {
                sb.append("             |");
                for (int j = 0; j <= i; j++) {
                    sb.append(i == j ? "          " : String.format(Locale.US, "%9.4f ", pv[i][j]));
                }
                sb.append('\n');
            }
            if (showN) {
                sb.append("             |");
                for (int j = 0; j <= i; j++) sb.append(String.format(Locale.US, "%9d ", (int) nn[i][j]));
                sb.append('\n');
            }
            if (showP || showN) sb.append("             |\n");
        }
        ctx.log(sb.toString());
        ReturnContext ret = returns(ctx);
        ret.setR("N", nn[k - 1][k - 2]);
        ret.setR("rho", rho[k - 1][k - 2]);
        ret.setR("p", pv[k - 1][k - 2]);
        ret.setRMatrix("Rho", rho);
        ret.setRMatrix("P", pv);
        ret.setRMatrix("Nobs", nn);
        rememberCorrelation(ctx, cmd, vars, rho, pv, true);
    }

    private static void ktau(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        List<String> vars = corrVars(cmd, df);
        StringBuilder sb = new StringBuilder();
        ReturnContext ret = returns(ctx);
        double[][] tau = new double[vars.size()][vars.size()];
        double[][] pv = new double[vars.size()][vars.size()];
        for (int i = 0; i < vars.size(); i++) {
            for (int j = i + 1; j < vars.size(); j++) {
                double[][] xy = pairData(df, vars.get(i), vars.get(j), null);
                int n = xy[0].length;
                if (n < 2) throw new CmdError("insufficient observations\nr(2001);");
                double[] k = Nonparametric.kendall(xy[0], xy[1]);
                double z = (Math.abs(k[0]) - 1) / k[3];
                double p = k[0] == 0 ? 1 : Math.min(1, 2 * (1 - Distributions.normal(z)));
                sb.append(String.format(Locale.US, "\n  Number of obs = %8d\n", n));
                sb.append(String.format(Locale.US, "Kendall's tau-a = %12.4f\n", k[1]));
                sb.append(String.format(Locale.US, "Kendall's tau-b = %12.4f\n", k[2]));
                sb.append(String.format(Locale.US, "Kendall's score = %8.0f\n", k[0]));
                sb.append(String.format(Locale.US, "    SE of score = %12.3f   (corrected for ties)\n\n", k[3]));
                sb.append("Test of H0: ").append(vars.get(i)).append(" and ").append(vars.get(j))
                        .append(" are independent\n");
                sb.append(String.format(Locale.US, "     Prob > |z| = %12.4f  (continuity corrected)\n", p));
                ret.setR("N", n);
                ret.setR("tau_a", k[1]);
                ret.setR("tau_b", k[2]);
                ret.setR("score", k[0]);
                ret.setR("se_score", k[3]);
                ret.setR("p", p);
                tau[j][i] = k[2];
                pv[j][i] = p;
            }
        }
        ctx.log(sb.toString());
        rememberCorrelation(ctx, cmd, vars, tau, pv, true);
    }

    // =====================================================================
    // ksmirnov
    // =====================================================================

    private static void ksmirnov(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        String by = cmd.getOptionValue("by");
        if (by != null) {
            ksTwoSample(cmd, ctx, df, by);
            return;
        }
        String[] eq = equation(cmd);
        if (eq == null || eq[0].isEmpty() || eq[1].isEmpty())
            throw new CmdError("syntax: ksmirnov varname = exp  or  ksmirnov varname, by(groupvar)\nr(198);");
        String var = eq[0];
        Series s = numeric(df, var);
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i < df.getRowCount(); i++) {
            double x = s.getDouble(i);
            if (miss(x)) continue;
            double f = ExpressionEvaluator.evaluateForRow(eq[1], df, i, ctx.getReturns(), ctx.getObsContext());
            if (miss(f)) throw new CmdError("expression " + eq[1] + " evaluates to missing\nr(416);");
            if (f < 0 || f > 1) throw new CmdError("expression " + eq[1] + " is not a cumulative distribution (outside [0,1])\nr(459);");
            pts.add(new double[]{x, f});
        }
        int n = pts.size();
        if (n == 0) throw new CmdError("no observations\nr(2000);");
        pts.sort((a, b) -> Double.compare(a[0], b[0]));
        double dPlus = 0, dMinus = 0;
        int i = 0;
        while (i < n) {
            int j = i;
            while (j + 1 < n && pts.get(j + 1)[0] == pts.get(i)[0]) j++;
            double f = pts.get(i)[1];
            dPlus = Math.max(dPlus, (double) (j + 1) / n - f);
            dMinus = Math.max(dMinus, f - (double) i / n);
            i = j + 1;
        }
        double d = Math.max(dPlus, dMinus);
        double pPlus = Math.exp(-2.0 * n * dPlus * dPlus);
        double pMinus = Math.exp(-2.0 * n * dMinus * dMinus);
        double p = Nonparametric.kolmogorovTail(Math.sqrt(n) * d);

        StringBuilder sb = new StringBuilder();
        sb.append("\nOne-sample Kolmogorov-Smirnov test against theoretical distribution\n");
        sb.append("           ").append(eq[1]).append("\n\n");
        sb.append(" Smaller group       D     p-value\n");
        sb.append(" ----------------------------------\n");
        sb.append(String.format(Locale.US, " %-14s %8.4f %10.3f\n", var + ":", dPlus, pPlus));
        sb.append(String.format(Locale.US, " %-14s %8.4f %10.3f\n", "Cumulative:", -dMinus, pMinus));
        sb.append(String.format(Locale.US, " %-14s %8.4f %10.3f\n", "Combined K-S:", d, p));
        ctx.log(sb.toString());
        ReturnContext ret = returns(ctx);
        ret.setR("N", n);
        ret.setR("D", d);
        ret.setR("p", p);
        ret.setR("D_1", dPlus);
        ret.setR("p_1", pPlus);
        ret.setR("D_2", -dMinus);
        ret.setR("p_2", pMinus);
    }

    private static void ksTwoSample(ParsedCommand cmd, ExecutionContext ctx, DataFrame df, String by) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) throw new CmdError("varlist required\nr(100);");
        String var = vars.get(0);
        Series s = numeric(df, var);
        Groups g = twoGroups(df, by, var);
        double[] a = values(s, g.rows.get(0));
        double[] b = values(s, g.rows.get(1));
        Arrays.sort(a);
        Arrays.sort(b);
        int n1 = a.length, n2 = b.length, n = n1 + n2;
        double[] all = new double[n];
        System.arraycopy(a, 0, all, 0, n1);
        System.arraycopy(b, 0, all, n1, n2);
        Arrays.sort(all);
        double d1 = 0, d2 = 0;
        int ia = 0, ib = 0;
        boolean[] boundary = new boolean[n + 1];
        int unique = 0;
        for (int k = 0; k < n; k++) {
            if (k + 1 == n || all[k + 1] != all[k]) {
                boundary[k + 1] = true;
                unique++;
                double x = all[k];
                while (ia < n1 && a[ia] <= x) ia++;
                while (ib < n2 && b[ib] <= x) ib++;
                double diff = (double) ia / n1 - (double) ib / n2;
                d1 = Math.max(d1, diff);
                d2 = Math.min(d2, diff);
            }
        }
        double d = Math.max(d1, -d2);
        double m = (double) n1 * n2 / n;
        double p1 = Math.exp(-2 * m * d1 * d1);
        double p2 = Math.exp(-2 * m * d2 * d2);
        double pAsym = Nonparametric.kolmogorovTail(Math.sqrt(m) * d);
        double pExact = Double.NaN;
        if ((long) n1 * n2 <= 4_000_000L) pExact = Nonparametric.ksExact(n1, n2, d, boundary);

        StringBuilder sb = new StringBuilder();
        sb.append("\nTwo-sample Kolmogorov-Smirnov test for equality of distribution functions\n\n");
        sb.append(" Smaller group           D     p-value");
        sb.append(miss(pExact) ? "\n" : "   Exact\n");
        sb.append(" ---------------------------------------------\n");
        sb.append(String.format(Locale.US, " %-18s %8.4f %10.3f\n", g.labels.get(0) + ":", d1, p1));
        sb.append(String.format(Locale.US, " %-18s %8.4f %10.3f\n", g.labels.get(1) + ":", d2, p2));
        sb.append(String.format(Locale.US, " %-18s %8.4f %10.3f", "Combined K-S:", d, pAsym));
        if (!miss(pExact)) sb.append(String.format(Locale.US, " %8.3f", pExact));
        sb.append('\n');
        if (unique < n) {
            sb.append(String.format(Locale.US,
                    "\nNote: Ties exist in combined dataset;\n      there are %d unique values out of %d observations.\n",
                    unique, n));
        }
        ctx.log(sb.toString());
        ReturnContext ret = returns(ctx);
        ret.setR("D", d);
        ret.setR("p", pAsym);
        if (!miss(pExact)) ret.setR("p_exact", pExact);
        ret.setR("D_1", d1);
        ret.setR("p_1", p1);
        ret.setR("D_2", d2);
        ret.setR("p_2", p2);
        ret.setRMacro("group1", g.labels.get(0));
        ret.setRMacro("group2", g.labels.get(1));
    }

    // =====================================================================
    // swilk
    // =====================================================================

    private static void swilk(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        if (vars.isEmpty()) throw new CmdError("varlist required\nr(100);");
        StringBuilder sb = new StringBuilder();
        sb.append("\n                   Shapiro-Wilk W test for normal data\n\n");
        sb.append("    Variable |        Obs       W           V         z       Prob>z\n");
        sb.append("-------------+------------------------------------------------------\n");
        ReturnContext ret = returns(ctx);
        for (String v : vars) {
            Series s = numeric(df, v);
            List<Double> l = new ArrayList<>();
            for (int i = 0; i < df.getRowCount(); i++) {
                double x = s.getDouble(i);
                if (!miss(x)) l.add(x);
            }
            int n = l.size();
            if (n < 4) throw new CmdError("insufficient observations (" + v + ": need at least 4)\nr(2001);");
            if (n > 5000) sb.append("(note: n > 5000; p-value may be inaccurate)\n");
            double[] w = Nonparametric.swilk(toArray(l));
            sb.append(String.format(Locale.US, "%s | %10d %9.5f %9.3f %9.3f %10.5f\n",
                    label(v, 12), n, w[0], w[1], w[2], w[3]));
            ret.setR("N", n);
            ret.setR("W", w[0]);
            ret.setR("V", w[1]);
            ret.setR("z", w[2]);
            ret.setR("p", w[3]);
            Explain.remember(ctx, new Finding(Finding.Kind.NORMALITY, cmd.getRawCommand()).with("var", v).with("n", n)
                    .with("w", w[0]).with("p", w[3]));
        }
        ctx.log(sb.toString());
    }

    // =====================================================================
    // prtest
    // =====================================================================

    private static double[] proportion(Series s, List<Integer> rows, String name) {
        double n = 0, k = 0;
        for (int i : rows) {
            double x = s.getDouble(i);
            if (miss(x)) continue;
            if (x != 0 && x != 1) throw new CmdError(name + " is not a 0/1 variable\nr(450);");
            n++;
            k += x;
        }
        if (n == 0) throw new CmdError("no observations\nr(2000);");
        return new double[]{n, k / n};
    }

    static List<Integer> allRows(DataFrame df) {
        List<Integer> r = new ArrayList<>();
        for (int i = 0; i < df.getRowCount(); i++) r.add(i);
        return r;
    }

    static double level(ParsedCommand cmd) {
        String l = cmd.getOptionValue("level");
        if (l == null) return 95;
        try {
            double v = Double.parseDouble(l);
            if (v < 10 || v > 99.99) throw new CmdError("level() must be between 10 and 99.99 inclusive\nr(198);");
            return v;
        } catch (NumberFormatException e) {
            throw new CmdError("level() invalid\nr(198);");
        }
    }

    private static void prtest(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        double lvl = level(cmd);
        double zc = Distributions.invnormal(1 - (1 - lvl / 100) / 2);
        String by = cmd.getOptionValue("by");
        String[] eq = equation(cmd);
        String hdrCI = String.format(Locale.US, "[%s%% conf. interval]", fmtLevel(lvl));
        StringBuilder sb = new StringBuilder();
        ReturnContext ret;
        String sep = "------------------------------------------------------------------------------\n";
        if (by == null && eq != null && !df.hasColumn(eq[1])) {
            // one-sample
            String var = eq[0];
            Series s = numeric(df, var);
            double p0 = parseNumber(eq[1], ctx);
            if (p0 <= 0 || p0 >= 1) throw new CmdError("hypothesized proportion must be between 0 and 1\nr(198);");
            double[] pr = proportion(s, allRows(df), var);
            double n = pr[0], p = pr[1];
            double se = Math.sqrt(p * (1 - p) / n);
            double z = (p - p0) / Math.sqrt(p0 * (1 - p0) / n);
            sb.append(String.format(Locale.US, "\nOne-sample test of proportion %30s Number of obs = %6d\n", "", (int) n));
            sb.append(sep);
            sb.append(String.format(Locale.US, "    Variable |       Mean   Std. err.                     %s\n", hdrCI));
            sb.append("-------------+----------------------------------------------------------------\n");
            sb.append(String.format(Locale.US, "%s |%11s%11s%18s%12s%12s\n", label(var, 12), g9(p).trim(), g9(se).trim(), "",
                    g9(p - zc * se).trim(), g9(p + zc * se).trim()));
            sb.append(sep);
            sb.append(String.format(Locale.US, "    p = proportion(%s)%40s z = %8.4f\n", var, "", z));
            sb.append(String.format(Locale.US, "H0: p = %s\n\n", g9(p0).trim()));
            appendHa(sb, "p", g9(p0).trim(), Distributions.normal(z));
            ret = returns(ctx);
            ret.setR("N_1", n);
            ret.setR("P_1", p);
            ret.setR("z", z);
            ret.setR("p", 2 * (1 - Distributions.normal(Math.abs(z))));
            ret.setR("p_l", Distributions.normal(z));
            ret.setR("p_u", 1 - Distributions.normal(z));
            ctx.log(sb.toString());
            Explain.remember(ctx, new Finding(Finding.Kind.PROPORTIONS, cmd.getRawCommand()).with("p1", p).with("p2", p0)
                    .with("low", p - zc * se).with("high", p + zc * se).with("level", lvl / 100)
                    .with("p", 2 * (1 - Distributions.normal(Math.abs(z)))));
            return;
        }
        double n1, p1, n2, p2;
        String l1, l2, v1, v2;
        if (by != null) {
            List<String> vars = cmd.getVarList();
            if (vars.isEmpty()) throw new CmdError("varlist required\nr(100);");
            String var = vars.get(0);
            Series s = numeric(df, var);
            Groups g = twoGroups(df, by, var);
            double[] a = proportion(s, g.rows.get(0), var);
            double[] b = proportion(s, g.rows.get(1), var);
            n1 = a[0]; p1 = a[1]; n2 = b[0]; p2 = b[1];
            l1 = g.labels.get(0); l2 = g.labels.get(1);
            v1 = l1; v2 = l2;
        } else if (eq != null) {
            Series a = numeric(df, eq[0]);
            Series b = numeric(df, eq[1]);
            double[] pa = proportion(a, allRows(df), eq[0]);
            double[] pb = proportion(b, allRows(df), eq[1]);
            n1 = pa[0]; p1 = pa[1]; n2 = pb[0]; p2 = pb[1];
            l1 = eq[0]; l2 = eq[1];
            v1 = eq[0]; v2 = eq[1];
        } else {
            throw new CmdError("syntax: prtest varname == #p | prtest var1 == var2 | prtest varname, by(groupvar)\nr(198);");
        }
        double se1 = Math.sqrt(p1 * (1 - p1) / n1), se2 = Math.sqrt(p2 * (1 - p2) / n2);
        double diff = p1 - p2;
        double seD = Math.sqrt(se1 * se1 + se2 * se2);
        double pp = (p1 * n1 + p2 * n2) / (n1 + n2);
        double seH0 = Math.sqrt(pp * (1 - pp) * (1 / n1 + 1 / n2));
        double z = diff / seH0;
        sb.append(String.format(Locale.US, "\nTwo-sample test of proportions %20s %s: Number of obs = %6d\n", "", label(l1, 10).trim(), (int) n1));
        sb.append(String.format(Locale.US, "%51s %s: Number of obs = %6d\n", "", label(l2, 10).trim(), (int) n2));
        sb.append(sep);
        sb.append(String.format(Locale.US, "       Group |       Mean   Std. err.      z     P>|z|     %s\n", hdrCI));
        sb.append("-------------+----------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "%s |%11s%11s%18s%12s%12s\n", label(l1, 12), g9(p1).trim(), g9(se1).trim(), "",
                g9(p1 - zc * se1).trim(), g9(p1 + zc * se1).trim()));
        sb.append(String.format(Locale.US, "%s |%11s%11s%18s%12s%12s\n", label(l2, 12), g9(p2).trim(), g9(se2).trim(), "",
                g9(p2 - zc * se2).trim(), g9(p2 + zc * se2).trim()));
        sb.append("-------------+----------------------------------------------------------------\n");
        sb.append(String.format(Locale.US, "        diff |%11s%11s%18s%12s%12s\n", g9(diff).trim(), g9(seD).trim(), "",
                g9(diff - zc * seD).trim(), g9(diff + zc * seD).trim()));
        sb.append(String.format(Locale.US, "             |  under H0: %10s %7.2f %8.3f\n", g9(seH0).trim(), z,
                2 * (1 - Distributions.normal(Math.abs(z)))));
        sb.append(sep);
        sb.append(String.format(Locale.US, "        diff = prop(%s) - prop(%s)%25s z = %8.4f\n", v1, v2, "", z));
        sb.append("    H0: diff = 0\n\n");
        appendHa(sb, "diff", "0", Distributions.normal(z));
        ctx.log(sb.toString());
        ret = returns(ctx);
        ret.setR("N_1", n1);
        ret.setR("N_2", n2);
        ret.setR("P_1", p1);
        ret.setR("P_2", p2);
        ret.setR("z", z);
        ret.setR("p", 2 * (1 - Distributions.normal(Math.abs(z))));
        ret.setR("p_l", Distributions.normal(z));
        ret.setR("p_u", 1 - Distributions.normal(z));
        // The difference is told as larger minus smaller, so its limits are turned the same way.
        double sign = diff < 0 ? -1 : 1;
        Explain.remember(ctx, new Finding(Finding.Kind.PROPORTIONS, cmd.getRawCommand()).with("by", by == null ? "" : by)
                .with("group1", l1).with("group2", l2).with("p1", p1).with("p2", p2)
                .with("low", sign * diff - zc * seD).with("high", sign * diff + zc * seD).with("level", lvl / 100)
                .with("p", 2 * (1 - Distributions.normal(Math.abs(z)))));
    }

    static String fmtLevel(double lvl) {
        return lvl == Math.rint(lvl) ? String.valueOf((int) lvl) : String.valueOf(lvl);
    }

    /** Ha lines given the lower-tail probability of the statistic. */
    private static void appendHa(StringBuilder sb, String what, String val, double lower) {
        double two = 2 * Math.min(lower, 1 - lower);
        sb.append(String.format(Locale.US, "    Ha: %s < %s %16s Ha: %s != %s %16s Ha: %s > %s\n",
                what, val, "", what, val, "", what, val));
        sb.append(String.format(Locale.US, " Pr(Z < z) = %.4f         Pr(|Z| > |z|) = %.4f          Pr(Z > z) = %.4f\n",
                lower, two, 1 - lower));
    }

    // =====================================================================
    // sdtest
    // =====================================================================

    private static double[] moments(double[] v) {
        double n = v.length, m = 0;
        for (double x : v) m += x;
        m /= n;
        double ss = 0;
        for (double x : v) ss += (x - m) * (x - m);
        return new double[]{n, m, Math.sqrt(ss / (n - 1))};
    }

    private static String sdRow(String lab, double[] mo, double lvl) {
        double n = mo[0], se = mo[2] / Math.sqrt(n);
        double t = Distributions.invttail(n - 1, (1 - lvl / 100) / 2);
        return String.format(Locale.US, "%s | %8d %10s %10s %10s %11s %11s\n", label(lab, 12), (int) n,
                g9(mo[1]).trim(), g9(se).trim(), g9(mo[2]).trim(), g9(mo[1] - t * se).trim(), g9(mo[1] + t * se).trim());
    }

    private static void sdtest(ParsedCommand cmd, ExecutionContext ctx) {
        DataFrame df = data(ctx);
        double lvl = level(cmd);
        String by = cmd.getOptionValue("by");
        String[] eq = equation(cmd);
        String sep = "------------------------------------------------------------------------------\n";
        String head = String.format(Locale.US,
                "    Variable |      Obs       Mean   Std. err.  Std. dev.   [%s%% conf. interval]\n", fmtLevel(lvl));
        String mid = "-------------+----------------------------------------------------------------\n";
        StringBuilder sb = new StringBuilder();
        if (by == null && eq != null && !df.hasColumn(eq[1])) {
            String var = eq[0];
            Series s = numeric(df, var);
            double sd0 = parseNumber(eq[1], ctx);
            if (sd0 <= 0) throw new CmdError("hypothesized standard deviation must be positive\nr(198);");
            double[] mo = moments(values(s, allRows(df)));
            if (mo[0] < 2) throw new CmdError("insufficient observations\nr(2001);");
            double dfree = mo[0] - 1;
            double chi2 = dfree * mo[2] * mo[2] / (sd0 * sd0);
            double lower = Distributions.chi2(dfree, chi2);
            sb.append("\nOne-sample test of variance\n\n").append(sep).append(head.replace("Variable", "Variable"))
                    .append(mid).append(sdRow(var, mo, lvl)).append(sep);
            sb.append(String.format(Locale.US, "    sd = sd(%s)%38s c = chi2 = %9.4f\n", var, "", chi2));
            sb.append(String.format(Locale.US, "H0: sd = %s%38s Degrees of freedom = %8d\n\n", g9(sd0).trim(), "", (int) dfree));
            sb.append(String.format(Locale.US, "    Ha: sd < %s %13s Ha: sd != %s %13s Ha: sd > %s\n",
                    g9(sd0).trim(), "", g9(sd0).trim(), "", g9(sd0).trim()));
            sb.append(String.format(Locale.US, "  Pr(C < c) = %.4f         2*Pr(C < c) = %.4f           Pr(C > c) = %.4f\n",
                    lower, 2 * Math.min(lower, 1 - lower), 1 - lower));
            ctx.log(sb.toString());
            ReturnContext ret = returns(ctx);
            ret.setR("N", mo[0]);
            ret.setR("sd", mo[2]);
            ret.setR("chi2", chi2);
            ret.setR("df", dfree);
            ret.setR("p_l", lower);
            ret.setR("p_u", 1 - lower);
            ret.setR("p", 2 * Math.min(lower, 1 - lower));
            return;
        }
        double[] m1, m2;
        String l1, l2, r1, r2;
        double[] combined;
        if (by != null) {
            List<String> vars = cmd.getVarList();
            if (vars.isEmpty()) throw new CmdError("varlist required\nr(100);");
            String var = vars.get(0);
            Series s = numeric(df, var);
            Groups g = twoGroups(df, by, var);
            double[] a = values(s, g.rows.get(0)), b = values(s, g.rows.get(1));
            m1 = moments(a);
            m2 = moments(b);
            combined = new double[a.length + b.length];
            System.arraycopy(a, 0, combined, 0, a.length);
            System.arraycopy(b, 0, combined, a.length, b.length);
            l1 = g.labels.get(0);
            l2 = g.labels.get(1);
            r1 = l1;
            r2 = l2;
            head = head.replace("Variable", "   Group");
        } else if (eq != null) {
            Series a = numeric(df, eq[0]), b = numeric(df, eq[1]);
            double[] va = values(a, allRows(df)), vb = values(b, allRows(df));
            m1 = moments(va);
            m2 = moments(vb);
            combined = new double[va.length + vb.length];
            System.arraycopy(va, 0, combined, 0, va.length);
            System.arraycopy(vb, 0, combined, va.length, vb.length);
            l1 = eq[0];
            l2 = eq[1];
            r1 = l1;
            r2 = l2;
        } else {
            throw new CmdError("syntax: sdtest varname == # | sdtest var1 == var2 | sdtest varname, by(groupvar)\nr(198);");
        }
        if (m1[0] < 2 || m2[0] < 2) throw new CmdError("insufficient observations\nr(2001);");
        double f = m1[2] * m1[2] / (m2[2] * m2[2]);
        double d1 = m1[0] - 1, d2 = m2[0] - 1;
        double lower = Distributions.f(d1, d2, f);
        sb.append("\nVariance ratio test\n\n").append(sep).append(head).append(mid);
        sb.append(sdRow(l1, m1, lvl)).append(sdRow(l2, m2, lvl)).append(mid);
        sb.append(sdRow("Combined", moments(combined), lvl)).append(sep);
        sb.append(String.format(Locale.US, "    ratio = sd(%s) / sd(%s)%28s f = %9.4f\n", r1, r2, "", f));
        sb.append(String.format(Locale.US, "H0: ratio = 1%40s Degrees of freedom = %d, %d\n\n", "", (int) d1, (int) d2));
        sb.append("    Ha: ratio < 1               Ha: ratio != 1                 Ha: ratio > 1\n");
        sb.append(String.format(Locale.US, "  Pr(F < f) = %.4f         2*Pr(F < f) = %.4f           Pr(F > f) = %.4f\n",
                lower, 2 * Math.min(lower, 1 - lower), 1 - lower));
        ctx.log(sb.toString());
        ReturnContext ret = returns(ctx);
        ret.setR("N_1", m1[0]);
        ret.setR("N_2", m2[0]);
        ret.setR("sd_1", m1[2]);
        ret.setR("sd_2", m2[2]);
        ret.setR("F", f);
        ret.setR("df_1", d1);
        ret.setR("df_2", d2);
        ret.setR("p_l", lower);
        ret.setR("p_u", 1 - lower);
        ret.setR("p", 2 * Math.min(lower, 1 - lower));
    }

    // =====================================================================
    // tabulate twoway statistics
    // =====================================================================

    private static final String[] TAB_OPTS = {"chi2", "exact", "lrchi2", "v", "expected", "exp"};

    /**
     * Handles a twoway {@code tabulate} that asks for chi2/exact/lrchi2/V/expected.
     *
     * @return false when none of those options is present, so the caller renders the
     * plain table as before
     */
    public static boolean tabulateStats(ParsedCommand cmd, ExecutionContext ctx) {
        boolean any = false;
        for (String o : TAB_OPTS) any |= cmd.hasOption(o);
        for (String o : cmd.getOptions()) if (o.toLowerCase(Locale.ROOT).startsWith("exact(")) any = true;
        List<String> vars = cmd.getVarList();
        if (!any || vars.size() != 2) return false;
        try {
            renderTable(cmd, ctx, vars.get(0), vars.get(1));
        } catch (CmdError e) {
            ctx.error(e.getMessage());
        } catch (Nonparametric.TooLargeException e) {
            ctx.error("Fisher's exact test: table too large to enumerate; omit option exact\nr(910);");
        }
        return true;
    }

    /** Counts of the observations by the values of two variables. */
    static final class Table {
        List<String> rows;
        List<String> cols;
        long[][] counts;
        int n;
    }

    /** Whether {@code tabulate} was given {@code missing}, which may be shortened down to {@code m}. */
    static boolean countsMissing(ParsedCommand cmd) {
        if (cmd.getOptions() == null) return false;
        for (String o : cmd.getOptions()) {
            if (!o.isEmpty() && "missing".startsWith(o.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    static Table crosstab(DataFrame df, String rv, String cv, boolean missing) {
        Groups rowsG = groups(df, rv, null, missing);
        Groups colsG = groups(df, cv, null, missing);
        int[] rowOf = new int[df.getRowCount()];
        int[] colOf = new int[df.getRowCount()];
        Arrays.fill(rowOf, -1);
        Arrays.fill(colOf, -1);
        for (int i = 0; i < rowsG.rows.size(); i++) for (int row : rowsG.rows.get(i)) rowOf[row] = i;
        for (int j = 0; j < colsG.rows.size(); j++) for (int row : colsG.rows.get(j)) colOf[row] = j;
        Table t = new Table();
        t.rows = rowsG.labels;
        t.cols = colsG.labels;
        t.counts = new long[rowsG.labels.size()][colsG.labels.size()];
        for (int k = 0; k < df.getRowCount(); k++) {
            if (rowOf[k] >= 0 && colOf[k] >= 0) {
                t.counts[rowOf[k]][colOf[k]]++;
                t.n++;
            }
        }
        if (t.n == 0) throw new CmdError("no observations\nr(2000);");
        dropEmpty(t);
        return t;
    }

    /** Removes values that only occur where the other variable is missing. */
    private static void dropEmpty(Table t) {
        List<String> rows = new ArrayList<>();
        List<long[]> kept = new ArrayList<>();
        long[] columnSum = new long[t.cols.size()];
        for (int i = 0; i < t.counts.length; i++) {
            long sum = 0;
            for (int j = 0; j < columnSum.length; j++) {
                sum += t.counts[i][j];
                columnSum[j] += t.counts[i][j];
            }
            if (sum == 0) continue;
            rows.add(t.rows.get(i));
            kept.add(t.counts[i]);
        }
        List<String> cols = new ArrayList<>();
        for (int j = 0; j < columnSum.length; j++) if (columnSum[j] > 0) cols.add(t.cols.get(j));
        long[][] counts = new long[kept.size()][cols.size()];
        for (int i = 0; i < counts.length; i++) {
            int to = 0;
            for (int j = 0; j < columnSum.length; j++) if (columnSum[j] > 0) counts[i][to++] = kept.get(i)[j];
        }
        t.rows = rows;
        t.cols = cols;
        t.counts = counts;
    }

    /** Keeps a two-way table for {@code explain}; {@code p} is NaN when no test was asked for. */
    static void rememberTable(ParsedCommand cmd, ExecutionContext ctx, Table table, double p, boolean exact) {
        long[][] t = table.counts;
        int r = table.rows.size();
        int c = table.cols.size();
        if (r < 2 || c < 2) return;
        double smallest = Double.MAX_VALUE;
        for (double[] line : Nonparametric.expected(t)) for (double v : line) smallest = Math.min(smallest, v);
        Finding f = new Finding(Finding.Kind.TABLE, cmd.getRawCommand()).with("row", cmd.getVarList().get(0))
                .with("col", cmd.getVarList().get(1)).with("n", table.n).with("rows", r).with("cols", c)
                .with("v", Math.abs(Nonparametric.cramersV(t))).with("p", p)
                .with("smallest", smallest).with("exact", exact ? 1 : 0);
        if (r == 2 && c == 2) {
            f.with("risk1", (double) t[0][1] / (t[0][0] + t[0][1])).with("risk2", (double) t[1][1] / (t[1][0] + t[1][1]))
                    .with("row1", table.rows.get(0)).with("row2", table.rows.get(1)).with("event", table.cols.get(1));
        }
        Explain.remember(ctx, f);
    }

    private static void renderTable(ParsedCommand cmd, ExecutionContext ctx, String rv, String cv) {
        DataFrame df = data(ctx);
        Table table = crosstab(df, rv, cv, countsMissing(cmd));
        int r = table.rows.size(), c = table.cols.size();
        long[][] t = table.counts;
        long n = table.n;
        boolean showExp = cmd.hasOption("expected") || cmd.hasOption("exp");
        double[][] e = Nonparametric.expected(t);
        long[] rs = new long[r], cs = new long[c];
        for (int i = 0; i < r; i++) for (int j = 0; j < c; j++) {
            rs[i] += t[i][j];
            cs[j] += t[i][j];
        }

        StringBuilder sb = new StringBuilder("\n");
        if (showExp) sb.append("+--------------------+\n| Key                |\n|--------------------|\n|     frequency      |\n| expected frequency |\n+--------------------+\n\n");
        sb.append(String.format(Locale.US, "%s |%s\n", label("", 12), centre(cv, 11 * c)));
        sb.append(label(rv, 12)).append(" |");
        for (String l : table.cols) sb.append(label(l, 10)).append(' ');
        sb.append("|     Total\n");
        sb.append("-------------+").append(repeat('-', 11 * c)).append("+----------\n");
        for (int i = 0; i < r; i++) {
            sb.append(label(table.rows.get(i), 12)).append(" |");
            for (int j = 0; j < c; j++) sb.append(String.format(Locale.US, "%10d ", t[i][j]));
            sb.append(String.format(Locale.US, "|%10d\n", rs[i]));
            if (showExp) {
                sb.append("             |");
                for (int j = 0; j < c; j++) sb.append(String.format(Locale.US, "%10.1f ", e[i][j]));
                sb.append(String.format(Locale.US, "|%10.1f\n", (double) rs[i]));
                if (i < r - 1) sb.append("             |").append(repeat(' ', 11 * c)).append("|\n");
            }
        }
        sb.append("-------------+").append(repeat('-', 11 * c)).append("+----------\n");
        sb.append(label("Total", 12)).append(" |");
        for (int j = 0; j < c; j++) sb.append(String.format(Locale.US, "%10d ", cs[j]));
        sb.append(String.format(Locale.US, "|%10d\n", n));
        if (showExp) {
            sb.append("             |");
            for (int j = 0; j < c; j++) sb.append(String.format(Locale.US, "%10.1f ", (double) cs[j]));
            sb.append(String.format(Locale.US, "|%10.1f\n", (double) n));
        }
        sb.append('\n');

        ReturnContext ret = returns(ctx);
        ret.setR("N", n);
        ret.setR("r", r);
        ret.setR("c", c);
        int dfree = (r - 1) * (c - 1);
        boolean degenerate = r < 2 || c < 2;
        double pTest = Double.NaN;
        if (cmd.hasOption("chi2")) {
            if (degenerate) sb.append("          Pearson chi2 not computed (table has one row or column)\n");
            else {
                double chi = Nonparametric.pearsonChi2(t);
                double p = Distributions.chi2tail(dfree, chi);
                sb.append(String.format(Locale.US, "          Pearson chi2(%d) = %9.4f   Pr = %5.3f\n", dfree, chi, p));
                ret.setR("chi2", chi);
                ret.setR("p", p);
                pTest = p;
            }
        }
        if (cmd.hasOption("lrchi2") && !degenerate) {
            double lr = Nonparametric.lrChi2(t);
            double p = Distributions.chi2tail(dfree, lr);
            sb.append(String.format(Locale.US, " likelihood-ratio chi2(%d) = %9.4f   Pr = %5.3f\n", dfree, lr, p));
            ret.setR("chi2_lr", lr);
            ret.setR("p_lr", p);
            if (Double.isNaN(pTest)) pTest = p;
        }
        if (cmd.hasOption("v") && !degenerate) {
            double v = Nonparametric.cramersV(t);
            sb.append(String.format(Locale.US, "               Cram\u00e9r's V = %9.4f\n", v));
            ret.setR("CramersV", v);
        }
        boolean exact = cmd.hasOption("exact");
        for (String o : cmd.getOptions()) if (o.toLowerCase(Locale.ROOT).startsWith("exact(")) exact = true;
        if (exact && !degenerate) {
            double[] fp = Nonparametric.fisherExact(t, 50_000_000L);
            if (r == 2 && c == 2) {
                sb.append(String.format(Locale.US, "\n           Fisher's exact =                 %5.3f\n", fp[0]));
                sb.append(String.format(Locale.US, "   1-sided Fisher's exact =                 %5.3f\n", fp[1]));
                ret.setR("p1_exact", fp[1]);
            } else {
                sb.append(String.format(Locale.US, "\n           Fisher's exact =                 %5.3f\n", fp[0]));
            }
            ret.setR("p_exact", fp[0]);
            pTest = fp[0];
        }
        ctx.log(sb.toString());
        rememberTable(cmd, ctx, table, pTest, exact);
    }

    private static String repeat(char ch, int n) {
        char[] a = new char[Math.max(0, n)];
        Arrays.fill(a, ch);
        return new String(a);
    }

    private static String centre(String s, int w) {
        if (s.length() >= w) return s;
        int left = (w - s.length()) / 2;
        return repeat(' ', left) + s + repeat(' ', w - s.length() - left);
    }
}
