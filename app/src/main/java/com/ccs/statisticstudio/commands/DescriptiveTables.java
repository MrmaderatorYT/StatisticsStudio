package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.Resampling;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.RobustDescFormatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static com.ccs.statisticstudio.ui.RobustDescFormatter.repeat;
import static com.ccs.statisticstudio.ui.RobustDescFormatter.truncate;

/**
 * {@code tabstat}, Stata 17-style {@code table}, and {@code pwcorr}. The {@code if}/{@code in}
 * qualifiers are applied by the dispatcher before these run.
 */
final class DescriptiveTables {

    private DescriptiveTables() {
    }

    // =====================================================================
    // Shared helpers
    // =====================================================================

    private static DataFrame requireData(ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            throw new IllegalStateException("no observations\nr(2000);");
        }
        return df;
    }

    private static List<String> numericVars(List<String> tokens, DataFrame df, boolean allIfEmpty) {
        List<String> vars;
        if (tokens.isEmpty() && allIfEmpty) {
            vars = new ArrayList<>();
            for (Series s : df.getColumns()) if (s.isNumeric()) vars.add(s.getName());
            return vars;
        }
        vars = CommandSupport.expandVarList(tokens, df);
        for (String v : vars) {
            Series s = df.getColumn(v);
            if (s == null) throw new IllegalArgumentException("variable " + v + " not found\nr(111);");
            if (!s.isNumeric()) throw new IllegalArgumentException("string variables not allowed in varlist;\n"
                    + v + " is a string variable\nr(109);");
        }
        return vars;
    }

    private static boolean missing(Series s, int row) {
        return s.isNumeric() ? Double.isNaN(s.getDouble(row)) : s.getString(row).isEmpty();
    }

    /** Distinct non-missing values of a grouping variable, sorted, keyed by a stable string. */
    static final class Groups {
        final List<String> keys = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        final List<Double> values = new ArrayList<>();
        int[] id;
    }

    static Groups groups(Series s, int n) {
        Groups g = new Groups();
        g.id = new int[n];
        if (s.isNumeric()) {
            TreeMap<Double, Integer> order = new TreeMap<>();
            for (int i = 0; i < n; i++) if (!Double.isNaN(s.getDouble(i))) order.put(s.getDouble(i), 0);
            int k = 0;
            for (Map.Entry<Double, Integer> e : order.entrySet()) {
                e.setValue(k++);
                g.values.add(e.getKey());
                String lab = s.getMeta() != null ? s.getMeta().getLabelForValue(e.getKey()) : null;
                g.labels.add(lab != null ? lab : RobustDescFormatter.g(e.getKey(), 12));
                g.keys.add(String.valueOf(e.getKey()));
            }
            for (int i = 0; i < n; i++) {
                double v = s.getDouble(i);
                g.id[i] = Double.isNaN(v) ? -1 : order.get(v);
            }
        } else {
            TreeMap<String, Integer> order = new TreeMap<>();
            for (int i = 0; i < n; i++) if (!s.getString(i).isEmpty()) order.put(s.getString(i), 0);
            int k = 0;
            for (Map.Entry<String, Integer> e : order.entrySet()) {
                e.setValue(k++);
                g.labels.add(e.getKey());
                g.keys.add(e.getKey());
                g.values.add(Double.NaN);
            }
            for (int i = 0; i < n; i++) {
                String v = s.getString(i);
                g.id[i] = v.isEmpty() ? -1 : order.get(v);
            }
        }
        return g;
    }

    private static double[] sortedValues(Series s, int[] ids, int group, boolean[] keep) {
        int n = s.size();
        double[] buf = new double[n];
        int m = 0;
        for (int i = 0; i < n; i++) {
            if (keep != null && !keep[i]) continue;
            if (ids != null && group >= 0 && ids[i] != group) continue;
            double v = s.getDouble(i);
            if (!Double.isNaN(v)) buf[m++] = v;
        }
        double[] out = Arrays.copyOf(buf, m);
        Arrays.sort(out);
        return out;
    }

    private static String varLabel(Series s) {
        String l = s.getMeta() != null ? s.getMeta().getLabel() : null;
        return (l == null || l.trim().isEmpty()) ? s.getName() : l;
    }

    // =====================================================================
    // tabstat
    // =====================================================================

    static void tabstat(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = numericVars(cmd.getVarList(), df, false);
        if (vars.isEmpty()) {
            context.error("varlist required\nr(100);");
            return;
        }
        String statOpt = firstOption(cmd, "statistics", "stats", "stat", "s");
        List<String> stats = new ArrayList<>();
        if (statOpt == null || statOpt.trim().isEmpty()) {
            stats.add("mean");
        } else {
            for (String t : statOpt.trim().split("[\\s,]+")) {
                if (t.equalsIgnoreCase("q")) {
                    stats.addAll(Arrays.asList("p25", "p50", "p75"));
                    continue;
                }
                String c = Resampling.canonicalStat(t);
                if (c == null) {
                    context.error("statistic " + t + " not allowed\nr(198);");
                    return;
                }
                stats.add(c);
            }
        }
        String colOpt = firstOption(cmd, "columns", "column", "col", "c");
        boolean colsAreStats = colOpt != null && colOpt.trim().toLowerCase(Locale.ROOT).startsWith("s");
        if (colOpt != null && !colsAreStats && !colOpt.trim().toLowerCase(Locale.ROOT).startsWith("v")) {
            context.error("columns() must be variables or statistics\nr(198);");
            return;
        }
        String byVar = cmd.getOptionValue("by");
        boolean noTotal = cmd.hasOption("nototal") || cmd.hasOption("not");
        String userFormat = cmd.getOptionValue("format");

        int n = df.getRowCount();
        Groups groups = null;
        Series bySeries = null;
        if (byVar != null) {
            bySeries = df.getColumn(byVar.trim());
            if (bySeries == null) {
                context.error("variable " + byVar.trim() + " not found\nr(111);");
                return;
            }
            groups = groups(bySeries, n);
        }

        // values[group][stat][var]; the last group slot is the total.
        int nGroups = groups == null ? 0 : groups.keys.size();
        double[][][] values = new double[nGroups + 1][stats.size()][vars.size()];
        for (int gi = 0; gi <= nGroups; gi++) {
            for (int vi = 0; vi < vars.size(); vi++) {
                Series s = df.getColumn(vars.get(vi));
                double[] sorted = (gi == nGroups)
                        ? sortedValues(s, groups == null ? null : groups.id, -1, totalMask(groups, n))
                        : sortedValues(s, groups.id, gi, null);
                for (int si = 0; si < stats.size(); si++) {
                    values[gi][si][vi] = Resampling.statistic(stats.get(si), sorted);
                }
            }
        }

        StringBuilder sb = new StringBuilder("\n");
        List<String> statLabels = new ArrayList<>();
        for (String s : stats) statLabels.add(Resampling.statLabel(s));

        if (groups != null) {
            sb.append("Summary statistics: ").append(String.join(", ", statLabels)).append('\n');
            sb.append("Group variable: ").append(bySeries.getName());
            String l = bySeries.getMeta() != null ? bySeries.getMeta().getLabel() : null;
            if (l != null && !l.trim().isEmpty()) sb.append(" (").append(l).append(')');
            sb.append("\n\n");
        }

        List<String> colHeads = colsAreStats ? statLabels : vars;
        int nCols = colHeads.size();
        if (!colsAreStats) {
            // Rows are statistics (within each group when by() is given).
            int stub = 8;
            if (groups != null) {
                stub = Math.max(stub, bySeries.getName().length());
                for (String g : groups.labels) stub = Math.max(stub, Math.min(16, g.length()));
            }
            String first = groups != null ? bySeries.getName() : "Stats";
            appendHeader(sb, stub, truncate(first, stub), colHeads);
            if (groups == null) {
                for (int si = 0; si < stats.size(); si++) {
                    appendRow(sb, stub, statLabels.get(si), values[0][si], userFormat);
                }
            } else {
                for (int gi = 0; gi <= nGroups; gi++) {
                    if (gi == nGroups && noTotal) break;
                    String gl = gi == nGroups ? "Total" : groups.labels.get(gi);
                    if (gi > 0 && (stats.size() > 1 || gi == nGroups)) {
                        sb.append(repeat('-', stub + 1)).append('+').append(repeat('-', 10 * nCols)).append('\n');
                    }
                    for (int si = 0; si < stats.size(); si++) {
                        appendRow(sb, stub, si == 0 ? truncate(gl, stub) : "", values[gi][si], userFormat);
                    }
                }
            }
        } else {
            int stub = 12;
            String first = groups != null ? bySeries.getName() : "Variable";
            appendHeader(sb, stub, truncate(first, stub), colHeads);
            int groupsToShow = groups == null ? 0 : nGroups + (noTotal ? 0 : 1);
            if (groups == null) {
                for (int vi = 0; vi < vars.size(); vi++) {
                    appendRow(sb, stub, truncate(vars.get(vi), stub), column(values[0], vi), userFormat);
                }
            } else {
                for (int gi = 0; gi < groupsToShow; gi++) {
                    String gl = gi == nGroups ? "Total" : groups.labels.get(gi);
                    if (gi == nGroups || (gi > 0 && vars.size() > 1)) {
                        sb.append(repeat('-', stub + 1)).append('+').append(repeat('-', 10 * nCols)).append('\n');
                    }
                    if (vars.size() == 1) {
                        appendRow(sb, stub, truncate(gl, stub), column(values[gi], 0), userFormat);
                    } else {
                        sb.append(String.format(Locale.US, "%-" + stub + "s |%n", truncate(gl, stub)));
                        for (int vi = 0; vi < vars.size(); vi++) {
                            appendRow(sb, stub, truncate("  " + vars.get(vi), stub),
                                    column(values[gi], vi), userFormat);
                        }
                    }
                }
            }
        }
        int width = (colsAreStats ? 12 : stubWidth(sb)) + 2 + 10 * nCols;
        sb.append(repeat('-', Math.max(width, 20))).append('\n');
        context.log(sb.toString());

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setRMatrix("StatTotal", values[nGroups]);
        if (groups != null) {
            for (int gi = 0; gi < nGroups; gi++) {
                ret.setRMatrix("Stat" + (gi + 1), values[gi]);
                ret.setRMacro("name" + (gi + 1), groups.labels.get(gi));
            }
        }
    }

    private static int stubWidth(StringBuilder sb) {
        String s = sb.toString();
        int bar = s.indexOf(" |");
        if (bar < 0) return 8;
        int lineStart = s.lastIndexOf('\n', bar) + 1;
        return bar - lineStart;
    }

    private static boolean[] totalMask(Groups g, int n) {
        if (g == null) return null;
        boolean[] keep = new boolean[n];
        for (int i = 0; i < n; i++) keep[i] = g.id[i] >= 0;
        return keep;
    }

    private static double[] column(double[][] m, int col) {
        double[] out = new double[m.length];
        for (int i = 0; i < m.length; i++) out[i] = m[i][col];
        return out;
    }

    private static void appendHeader(StringBuilder sb, int stub, String first, List<String> heads) {
        sb.append(String.format(Locale.US, "%" + stub + "s |", first));
        for (String h : heads) sb.append(String.format(Locale.US, "%10s", truncate(h, 9)));
        sb.append('\n');
        sb.append(repeat('-', stub + 1)).append('+').append(repeat('-', 10 * heads.size())).append('\n');
    }

    private static void appendRow(StringBuilder sb, int stub, String label, double[] vals, String fmt) {
        sb.append(String.format(Locale.US, "%" + stub + "s |", label));
        for (double v : vals) sb.append(String.format(Locale.US, "%10s", RobustDescFormatter.fmt(v, fmt, 9)));
        sb.append('\n');
    }

    private static String firstOption(ParsedCommand cmd, String... names) {
        for (String n : names) {
            String v = cmd.getOptionValue(n);
            if (v != null) return v;
        }
        return null;
    }

    // =====================================================================
    // table (Stata 17 style, simple)
    // =====================================================================

    /** One cell statistic: a statistic name and the variable it is computed on (null for frequency). */
    private static final class Combo {
        final String stat;
        final String var;

        Combo(String stat, String var) {
            this.stat = stat;
            this.var = var;
        }

        String label() {
            String base;
            switch (stat) {
                case "frequency": base = "Frequency"; break;
                case "percent": base = "Percent"; break;
                case "sd": base = "Standard deviation"; break;
                case "count": base = "Number of nonmissing"; break;
                default: base = Resampling.statLabel(stat);
            }
            return var == null ? base : base + " " + var;
        }
    }

    static void table(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> dims = new ArrayList<>();
        for (String t : cmd.getVarList()) {
            String s = t.replace("(", " ").replace(")", " ").trim();
            for (String p : s.split("\\s+")) if (!p.isEmpty()) dims.add(p);
        }
        if (dims.size() > 2) {
            context.error("table supports at most a row and a column variable\nr(198);");
            return;
        }
        for (String d : dims) {
            if (!df.hasColumn(d)) {
                context.error("variable " + d + " not found\nr(111);");
                return;
            }
        }
        List<Combo> combos = new ArrayList<>();
        for (String opt : cmd.getOptions()) {
            String lo = opt.toLowerCase(Locale.ROOT);
            int p = lo.indexOf('(');
            if (p < 0 || !opt.endsWith(")")) continue;
            String key = lo.substring(0, p);
            if (!(key.equals("statistic") || key.equals("stat") || key.equals("statistics"))) continue;
            String[] parts = opt.substring(p + 1, opt.length() - 1).trim().split("\\s+");
            if (parts.length == 0 || parts[0].isEmpty()) continue;
            String st = parts[0].toLowerCase(Locale.ROOT);
            if (st.startsWith("freq")) {
                combos.add(new Combo("frequency", null));
                continue;
            }
            if (st.equals("percent")) {
                combos.add(new Combo("percent", null));
                continue;
            }
            String c = Resampling.canonicalStat(st);
            if (c == null) {
                context.error("statistic " + parts[0] + " not allowed\nr(198);");
                return;
            }
            if (parts.length < 2) {
                context.error("statistic(" + parts[0] + ") requires a variable list\nr(100);");
                return;
            }
            List<String> vs = numericVars(Arrays.asList(Arrays.copyOfRange(parts, 1, parts.length)), df, false);
            for (String v : vs) combos.add(new Combo(c, v));
        }
        if (combos.isEmpty()) combos.add(new Combo("frequency", null));
        boolean totals = !(cmd.hasOption("nototals") || cmd.hasOption("nototal"));
        String userFormat = cmd.getOptionValue("nformat");
        if (userFormat != null) {
            String[] f = userFormat.trim().split("\\s+");
            userFormat = f[0];
        }

        int n = df.getRowCount();
        Groups rowG = dims.size() >= 1 ? groups(df.getColumn(dims.get(0)), n) : null;
        Groups colG = dims.size() == 2 ? groups(df.getColumn(dims.get(1)), n) : null;
        // Observations missing on a dimension are excluded, as Stata does without missing.
        boolean[] keep = new boolean[n];
        int nKeep = 0;
        for (int i = 0; i < n; i++) {
            keep[i] = (rowG == null || rowG.id[i] >= 0) && (colG == null || colG.id[i] >= 0);
            if (keep[i]) nKeep++;
        }

        int nr = rowG == null ? 0 : rowG.keys.size();
        int nc = colG == null ? 0 : colG.keys.size();
        // cells[r][c][combo]; index nr / nc is the total.
        double[][][] cells = new double[nr + 1][nc + 1][combos.size()];
        for (int r = 0; r <= nr; r++) {
            for (int c = 0; c <= nc; c++) {
                boolean[] m = new boolean[n];
                int cnt = 0;
                for (int i = 0; i < n; i++) {
                    m[i] = keep[i] && (r == nr || rowG.id[i] == r) && (c == nc || colG.id[i] == c);
                    if (m[i]) cnt++;
                }
                for (int k = 0; k < combos.size(); k++) {
                    Combo cb = combos.get(k);
                    double val;
                    if (cb.stat.equals("frequency")) {
                        val = cnt;
                    } else if (cb.stat.equals("percent")) {
                        val = nKeep == 0 ? Double.NaN : 100.0 * cnt / nKeep;
                    } else {
                        double[] sorted = sortedValues(df.getColumn(cb.var), null, -1, m);
                        val = Resampling.statistic(cb.stat, sorted);
                    }
                    cells[r][c][k] = val;
                }
            }
        }

        StringBuilder sb = new StringBuilder("\n");
        boolean multi = combos.size() > 1;
        // Column headings.
        List<String> heads = new ArrayList<>();
        if (colG != null) {
            heads.addAll(colG.labels);
            if (totals) heads.add("Total");
        } else if (rowG != null) {
            for (Combo cb : combos) heads.add(cb.label());
        } else {
            heads.add("Value");
        }
        int cw = 10;
        for (String h : heads) cw = Math.max(cw, Math.min(h.length(), 26) + 2);
        int stub = 8;
        if (rowG != null) {
            stub = Math.max(stub, dims.get(0).length() + 2);
            for (String l : rowG.labels) stub = Math.max(stub, Math.min(l.length(), 24) + 2);
        }
        if (multi && colG != null || rowG == null) {
            for (Combo cb : combos) stub = Math.max(stub, Math.min(cb.label().length(), 30) + 4);
        }
        int width = stub + 1 + cw * heads.size();
        sb.append(repeat('-', width + 1)).append('\n');
        if (colG != null) {
            String title = dims.get(1);
            int span = cw * heads.size();
            int pad = Math.max(0, (span - title.length()) / 2);
            sb.append(repeat(' ', stub)).append(" |").append(repeat(' ', pad)).append(title).append('\n');
        }
        sb.append(repeat(' ', stub)).append(" |");
        for (String h : heads) sb.append(String.format(Locale.US, "%" + cw + "s", truncate(h, cw - 1)));
        sb.append('\n');
        sb.append(repeat('-', stub + 1)).append('+').append(repeat('-', cw * heads.size())).append('\n');

        if (rowG == null) {
            for (int k = 0; k < combos.size(); k++) {
                sb.append(String.format(Locale.US, "%-" + stub + "s |%" + cw + "s%n",
                        truncate(combos.get(k).label(), stub), cellText(cells[0][0][k], combos.get(k), userFormat)));
            }
        } else {
            sb.append(String.format(Locale.US, "%-" + stub + "s |%n", truncate(dims.get(0), stub)));
            int rowsToShow = nr + (totals ? 1 : 0);
            for (int r = 0; r < rowsToShow; r++) {
                String rl = r == nr ? "Total" : rowG.labels.get(r);
                if (colG == null) {
                    sb.append(String.format(Locale.US, "%-" + stub + "s |", truncate("  " + rl, stub)));
                    for (int k = 0; k < combos.size(); k++) {
                        sb.append(String.format(Locale.US, "%" + cw + "s",
                                cellText(cells[r][0][k], combos.get(k), userFormat)));
                    }
                    sb.append('\n');
                } else if (!multi) {
                    sb.append(String.format(Locale.US, "%-" + stub + "s |", truncate("  " + rl, stub)));
                    appendCols(sb, cells[r], 0, nc, totals, cw, combos.get(0), userFormat);
                } else {
                    sb.append(String.format(Locale.US, "%-" + stub + "s |%n", truncate("  " + rl, stub)));
                    for (int k = 0; k < combos.size(); k++) {
                        sb.append(String.format(Locale.US, "%-" + stub + "s |",
                                truncate("    " + combos.get(k).label(), stub)));
                        appendCols(sb, cells[r], k, nc, totals, cw, combos.get(k), userFormat);
                    }
                }
            }
        }
        sb.append(repeat('-', width + 1)).append('\n');
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", nKeep);
    }

    private static void appendCols(StringBuilder sb, double[][] row, int k, int nc, boolean totals,
                                   int cw, Combo cb, String fmt) {
        int cols = nc + (totals ? 1 : 0);
        for (int c = 0; c < cols; c++) {
            sb.append(String.format(Locale.US, "%" + cw + "s", cellText(row[c][k], cb, fmt)));
        }
        sb.append('\n');
    }

    private static String cellText(double v, Combo cb, String fmt) {
        if (cb.stat.equals("frequency")) return v == 0 ? "" : String.format(Locale.US, "%.0f", v);
        if (Double.isNaN(v)) return "";
        if (cb.stat.equals("percent") && fmt == null) return String.format(Locale.US, "%.2f", v);
        return RobustDescFormatter.fmt(v, fmt, 9);
    }

    // =====================================================================
    // pwcorr
    // =====================================================================

    static void pwcorr(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = numericVars(cmd.getVarList(), df, true);
        if (vars.isEmpty()) {
            context.error("no variables\nr(102);");
            return;
        }
        boolean sig = cmd.hasOption("sig") || cmd.hasOption("si");
        boolean obs = cmd.hasOption("obs") || cmd.hasOption("o");
        boolean listwise = cmd.hasOption("listwise") || cmd.hasOption("casewise");
        boolean bonf = cmd.hasOption("bonferroni") || cmd.hasOption("b");
        boolean sidak = cmd.hasOption("sidak");
        double star = parseLevel(cmd.getOptionValue("star"), cmd.getOptionValue("st"));
        double print = parseLevel(cmd.getOptionValue("print"), cmd.getOptionValue("pr"));
        if (Double.isNaN(star) && (cmd.hasOption("star") || cmd.hasOption("st"))) star = 0.05;

        int k = vars.size();
        int n = df.getRowCount();
        Series[] cols = new Series[k];
        for (int j = 0; j < k; j++) cols[j] = df.getColumn(vars.get(j));
        boolean[] lw = new boolean[n];
        for (int i = 0; i < n; i++) {
            lw[i] = true;
            if (listwise) for (Series s : cols) if (Double.isNaN(s.getDouble(i))) lw[i] = false;
        }

        double[][] rho = new double[k][k];
        double[][] p = new double[k][k];
        double[][] nobs = new double[k][k];
        int comparisons = k * (k - 1) / 2;
        for (int a = 0; a < k; a++) {
            for (int b = 0; b <= a; b++) {
                List<double[]> pairs = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    if (!lw[i]) continue;
                    double x = cols[a].getDouble(i), y = cols[b].getDouble(i);
                    if (Double.isNaN(x) || Double.isNaN(y)) continue;
                    pairs.add(new double[]{x, y});
                }
                double[] xs = new double[pairs.size()], ys = new double[pairs.size()];
                for (int i = 0; i < xs.length; i++) {
                    xs[i] = pairs.get(i)[0];
                    ys[i] = pairs.get(i)[1];
                }
                double r = xs.length < 2 ? Double.NaN : (a == b ? 1.0 : Resampling.pearson(xs, ys));
                double pv = a == b ? Double.NaN : Resampling.correlationPValue(r, xs.length);
                if (!Double.isNaN(pv) && comparisons > 1) {
                    if (bonf) pv = Math.min(1.0, pv * comparisons);
                    else if (sidak) pv = Math.min(1.0, 1.0 - Math.pow(1.0 - pv, comparisons));
                }
                rho[a][b] = rho[b][a] = r;
                p[a][b] = p[b][a] = pv;
                nobs[a][b] = nobs[b][a] = xs.length;
            }
        }

        StringBuilder sb = new StringBuilder("\n");
        sb.append("             |");
        for (String v : vars) sb.append(String.format(Locale.US, "%9s ", truncate(v, 8)));
        sb.append('\n');
        sb.append("-------------+").append(repeat('-', 10 * k)).append('\n');
        boolean extra = sig || obs;
        for (int a = 0; a < k; a++) {
            sb.append(String.format(Locale.US, "%12s |", truncate(vars.get(a), 12)));
            for (int b = 0; b <= a; b++) {
                double r = rho[a][b];
                boolean show = a == b || Double.isNaN(print) || (!Double.isNaN(p[a][b]) && p[a][b] <= print);
                if (!show || Double.isNaN(r)) {
                    sb.append(repeat(' ', 10));
                } else {
                    boolean st = a != b && !Double.isNaN(star) && !Double.isNaN(p[a][b]) && p[a][b] <= star;
                    sb.append(String.format(Locale.US, "%9.4f", r)).append(st ? '*' : ' ');
                }
            }
            sb.append('\n');
            if (sig) {
                sb.append("             |");
                for (int b = 0; b <= a; b++) {
                    boolean show = a != b && (Double.isNaN(print) || (!Double.isNaN(p[a][b]) && p[a][b] <= print));
                    sb.append(show && !Double.isNaN(p[a][b])
                            ? String.format(Locale.US, "%9.4f ", p[a][b]) : repeat(' ', 10));
                }
                sb.append('\n');
            }
            if (obs) {
                sb.append("             |");
                for (int b = 0; b <= a; b++) {
                    boolean show = a == b || Double.isNaN(print) || (!Double.isNaN(p[a][b]) && p[a][b] <= print);
                    sb.append(show ? String.format(Locale.US, "%9.0f ", nobs[a][b]) : repeat(' ', 10));
                }
                sb.append('\n');
            }
            if (extra) sb.append("             |\n");
        }
        context.log(sb.toString());

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setRMatrix("C", rho);
        ret.setRMatrix("sig", p);
        ret.setRMatrix("Nobs", nobs);
        NonparamCommands.rememberCorrelation(context, cmd, vars, rho, p, false);
        if (k == 2) {
            ret.setR("rho", rho[1][0]);
            ret.setR("N", nobs[1][0]);
            ret.setR("p", p[1][0]);
        } else if (listwise) {
            ret.setR("N", nobs[0][0]);
        }
    }

    private static double parseLevel(String a, String b) {
        String v = a != null ? a : b;
        if (v == null || v.trim().isEmpty()) return Double.NaN;
        try {
            double d = Double.parseDouble(v.trim());
            return d >= 1 ? d / 100.0 : d;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid significance level " + v + "\nr(198);");
        }
    }
}
