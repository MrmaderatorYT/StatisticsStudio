package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.PanelSettings;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.TimeSeriesModels;
import com.ccs.statisticstudio.engine.TimeSeriesModels.Deterministic;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.TimeSeriesFormatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Time-series commands: {@code dfuller}, {@code pperron}, {@code corrgram}, {@code ac},
 * {@code pac}, {@code arima}, {@code var} and {@code irf}.
 *
 * <p>All of them require {@code tsset} data. The estimation sample is taken in time
 * order; a gap in the time variable inside the sample is an error, as in Stata.
 */
public final class TimeSeriesCommands {

    /** Names that the dispatcher should hand an if/in-filtered dataset. */
    public static final List<String> SAMPLE_RESTRICTED = Arrays.asList(
            "dfuller", "pperron", "corrgram", "ac", "pac", "arima", "var");

    /** Per-session state: the last VAR and the impulse-response results created from it. */
    private static final class State {
        TimeSeriesModels.VarResult lastVar;
        final Map<String, TimeSeriesModels.Irf> irfs = new LinkedHashMap<>();
        String active;
        ArimaFit lastArima;
        double varTmax = Double.NaN;
        String fcastPrefix;
    }

    private static final Map<ExecutionContext, State> STATES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static State state(ExecutionContext ctx) {
        synchronized (STATES) {
            State s = STATES.get(ctx);
            if (s == null) {
                s = new State();
                STATES.put(ctx, s);
            }
            return s;
        }
    }

    private TimeSeriesCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        String name = cmd.getCommandName();
        try {
            switch (name) {
                case "dfuller": handleDfuller(cmd, context); return true;
                case "pperron": handlePperron(cmd, context); return true;
                case "corrgram": handleCorrgram(cmd, context); return true;
                case "ac": handleAcGraph(cmd, context, false); return true;
                case "pac": handleAcGraph(cmd, context, true); return true;
                case "arima": handleArima(cmd, context); return true;
                case "var": handleVar(cmd, context); return true;
                case "irf": handleIrf(cmd, context); return true;
                case "tsappend": handleTsappend(cmd, context); return true;
                case "fcast": handleFcast(cmd, context); return true;
                default: return false;
            }
        } catch (IllegalStateException | IllegalArgumentException e) {
            String msg = e.getMessage() == null ? "invalid syntax\nr(198);" : e.getMessage();
            if (!msg.contains("r(")) msg += "\nr(198);";
            context.error(msg);
            return true;
        }
    }

    // =====================================================================
    // Data access
    // =====================================================================

    /** Rows of the dataset in time order, with the time values. */
    private static final class Ordered {
        int[] rows;
        double[] time;
        double delta;
    }

    private static Ordered ordered(ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) throw new IllegalStateException("no observations\nr(2000);");
        PanelSettings ps = context.getPanelSettings();
        if (ps == null || !ps.hasTimeVar()) {
            throw new IllegalStateException("time variable not set, use tsset varname ...\nr(111);");
        }
        if (ps.getPanelVar() != null) {
            throw new IllegalStateException("data are panel data; this command requires a single time series\nr(459);");
        }
        Series tcol = df.getColumn(ps.getTimeVar());
        if (tcol == null) throw new IllegalStateException("time variable " + ps.getTimeVar() + " not found\nr(111);");
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < df.getRowCount(); i++) if (!Double.isNaN(tcol.getDouble(i))) idx.add(i);
        idx.sort((a, b) -> Double.compare(tcol.getDouble(a), tcol.getDouble(b)));
        Ordered o = new Ordered();
        o.rows = new int[idx.size()];
        o.time = new double[idx.size()];
        for (int i = 0; i < o.rows.length; i++) {
            o.rows[i] = idx.get(i);
            o.time[i] = tcol.getDouble(o.rows[i]);
        }
        o.delta = ps.getDelta() == 0 ? 1 : ps.getDelta();
        return o;
    }

    private static final Pattern OP = Pattern.compile("(?i)^([LDF]\\d*)+\\.");

    /**
     * Reads a variable, optionally with time-series operators ({@code D.}, {@code L2.},
     * {@code LD.}), along the ordered rows. Operators look up the period, not the row,
     * so a gap yields a missing value.
     */
    private static double[] column(ExecutionContext context, Ordered o, String spec) {
        DataFrame df = context.getActiveDataFrame();
        String ops = "";
        String var = spec;
        Matcher m = OP.matcher(spec);
        if (m.find()) {
            ops = spec.substring(0, m.end() - 1).toUpperCase(Locale.ROOT);
            var = spec.substring(m.end());
        }
        Series s = df.getColumn(var);
        if (s == null) throw new IllegalStateException("variable " + var + " not found\nr(111);");
        if (!s.isNumeric()) throw new IllegalStateException("string variables not allowed in varlist;\n" + var + " is a string variable\nr(109);");
        int n = o.rows.length;
        // Values keyed by period number so that operators respect gaps.
        Map<Long, Double> byPeriod = new java.util.HashMap<>();
        double t0 = n > 0 ? o.time[0] : 0;
        long[] period = new long[n];
        double[] x = new double[n];
        for (int i = 0; i < n; i++) {
            period[i] = Math.round((o.time[i] - t0) / o.delta);
            x[i] = s.getDouble(o.rows[i]);
            byPeriod.put(period[i], x[i]);
        }
        Matcher tok = Pattern.compile("([LDF])(\\d*)").matcher(ops);
        while (tok.find()) {
            char op = tok.group(1).charAt(0);
            int k = tok.group(2).isEmpty() ? 1 : Integer.parseInt(tok.group(2));
            double[] next = new double[n];
            for (int i = 0; i < n; i++) {
                if (op == 'D') {
                    double[] cur = x;
                    // Apply the difference k times.
                    Map<Long, Double> map = byPeriod;
                    double v = cur[i];
                    // k-th difference = sum (-1)^j C(k,j) x_{t-j}
                    double acc = 0;
                    double c = 1;
                    boolean ok = true;
                    for (int j = 0; j <= k; j++) {
                        Double xj = (j == 0) ? Double.valueOf(v) : map.get(period[i] - j);
                        if (xj == null || Double.isNaN(xj)) {
                            ok = false;
                            break;
                        }
                        acc += ((j % 2 == 0) ? 1 : -1) * c * xj;
                        c = c * (k - j) / (j + 1);
                    }
                    next[i] = ok ? acc : Double.NaN;
                } else {
                    long target = period[i] + (op == 'L' ? -k : k);
                    Double xj = byPeriod.get(target);
                    next[i] = xj == null ? Double.NaN : xj;
                }
            }
            x = next;
            byPeriod = new java.util.HashMap<>();
            for (int i = 0; i < n; i++) byPeriod.put(period[i], x[i]);
        }
        return x;
    }

    /**
     * Keeps the observations where every column is non-missing; they must form one
     * unbroken stretch of periods.
     */
    private static double[][] contiguous(Ordered o, double[][] cols, int[] firstRowOut) {
        int n = o.rows.length;
        boolean[] ok = new boolean[n];
        for (int i = 0; i < n; i++) {
            ok[i] = true;
            for (double[] c : cols) if (Double.isNaN(c[i])) ok[i] = false;
        }
        int first = -1, last = -1;
        for (int i = 0; i < n; i++) if (ok[i]) {
            if (first < 0) first = i;
            last = i;
        }
        if (first < 0) throw new IllegalStateException("no observations\nr(2000);");
        for (int i = first; i <= last; i++) {
            if (!ok[i]) throw new IllegalStateException("sample may not include gaps (missing values inside the sample)\nr(498);");
            if (i > first && Math.abs(o.time[i] - o.time[i - 1] - o.delta) > 1e-9 * Math.max(1, Math.abs(o.delta))) {
                throw new IllegalStateException("sample may not include gaps in the time variable\nr(498);");
            }
        }
        int m = last - first + 1;
        double[][] out = new double[cols.length][m];
        for (int c = 0; c < cols.length; c++) System.arraycopy(cols[c], first, out[c], 0, m);
        if (firstRowOut != null) firstRowOut[0] = first;
        return out;
    }

    private static String fmtTime(double t) {
        if (t == Math.rint(t)) return String.valueOf((long) t);
        return String.format(Locale.US, "%.4g", t);
    }

    private static int intOption(ParsedCommand cmd, String name, int fallback) {
        String v = cmd.getOptionValue(name);
        if (v == null) return fallback;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("option " + name + "() incorrectly specified\nr(198);");
        }
    }

    private static String singleVar(ParsedCommand cmd) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) throw new IllegalArgumentException("varlist required\nr(100);");
        if (vars.size() > 1) throw new IllegalArgumentException("too many variables specified\nr(103);");
        return vars.get(0);
    }

    // =====================================================================
    // Unit-root tests
    // =====================================================================

    private static void handleDfuller(ParsedCommand cmd, ExecutionContext context) {
        String v = singleVar(cmd);
        Deterministic det = deterministic(cmd, true);
        int lags = intOption(cmd, "lags", 0);
        if (lags < 0) throw new IllegalArgumentException("lags() must be nonnegative\nr(198);");
        Ordered o = ordered(context);
        double[] y = contiguous(o, new double[][]{column(context, o, v)}, null)[0];
        TimeSeriesModels.UnitRootResult r = TimeSeriesModels.dfuller(y, lags, det);
        context.log(TimeSeriesFormatter.formatUnitRoot(r, v, cmd.hasOption("regress")));
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", r.nObs);
        ret.setR("lags", lags);
        ret.setR("Zt", r.stat);
        ret.setR("p", r.pValue);
        ret.setR("cv_1", r.cv[0]);
        ret.setR("cv_5", r.cv[1]);
        ret.setR("cv_10", r.cv[2]);
    }

    private static void handlePperron(ParsedCommand cmd, ExecutionContext context) {
        String v = singleVar(cmd);
        Deterministic det = deterministic(cmd, false);
        int lags = intOption(cmd, "lags", -1);
        Ordered o = ordered(context);
        double[] y = contiguous(o, new double[][]{column(context, o, v)}, null)[0];
        TimeSeriesModels.UnitRootResult r = TimeSeriesModels.pperron(y, lags, det);
        context.log(TimeSeriesFormatter.formatUnitRoot(r, v, cmd.hasOption("regress")));
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", r.nObs);
        ret.setR("lags", r.lags);
        ret.setR("Zt", r.stat);
        ret.setR("Zrho", r.zRho);
        ret.setR("pval", r.pValue);
    }

    private static Deterministic deterministic(ParsedCommand cmd, boolean allowDrift) {
        boolean nocons = cmd.hasOption("noconstant") || cmd.hasOption("nocons");
        boolean trend = cmd.hasOption("trend");
        boolean drift = cmd.hasOption("drift");
        if (drift && !allowDrift) throw new IllegalArgumentException("option drift not allowed\nr(198);");
        if ((nocons ? 1 : 0) + (trend ? 1 : 0) + (drift ? 1 : 0) > 1) {
            throw new IllegalArgumentException("noconstant, trend and drift may not be combined\nr(198);");
        }
        if (nocons) return Deterministic.NONE;
        if (trend) return Deterministic.TREND;
        if (drift) return Deterministic.DRIFT;
        return Deterministic.CONSTANT;
    }

    // =====================================================================
    // Autocorrelations
    // =====================================================================

    private static TimeSeriesModels.Corrgram corrgramFor(ParsedCommand cmd, ExecutionContext context, String v) {
        Ordered o = ordered(context);
        double[] x = contiguous(o, new double[][]{column(context, o, v)}, null)[0];
        int n = x.length;
        int lags = intOption(cmd, "lags", Math.max(1, Math.min(n / 2 - 2, 40)));
        if (lags < 1) throw new IllegalArgumentException("lags() must be positive\nr(198);");
        if (lags >= n - 1) throw new IllegalArgumentException("lags() too large; must be less than " + (n - 1) + "\nr(198);");
        return TimeSeriesModels.corrgram(x, lags);
    }

    private static void handleCorrgram(ParsedCommand cmd, ExecutionContext context) {
        String v = singleVar(cmd);
        TimeSeriesModels.Corrgram c = corrgramFor(cmd, context, v);
        context.log(TimeSeriesFormatter.formatCorrgram(c, !cmd.hasOption("noplot")));
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("lags", c.ac.length);
        ret.setR("N", c.n);
        for (int k = 0; k < c.ac.length; k++) {
            ret.setR("ac" + (k + 1), c.ac[k]);
            ret.setR("pac" + (k + 1), c.pac[k]);
            ret.setR("q" + (k + 1), c.q[k]);
        }
        ret.setRMatrix("AC", new double[][]{c.ac});
        ret.setRMatrix("PAC", new double[][]{c.pac});
        ret.setRMatrix("Q", new double[][]{c.q});
    }

    private static void handleAcGraph(ParsedCommand cmd, ExecutionContext context, boolean partial) {
        String v = singleVar(cmd);
        TimeSeriesModels.Corrgram c = corrgramFor(cmd, context, v);
        double[] vals = partial ? c.pac : c.ac;
        int L = vals.length;
        GraphSpec spec = new GraphSpec();
        double z = Distributions.invnormal(0.975);
        for (int k = 0; k < L; k++) {
            GraphLayer spike = new GraphLayer(GraphLayer.Kind.LINE, v, "lag");
            spike.setData(new double[]{k + 1, k + 1}, new double[]{0, vals[k]});
            spike.setColorIndex(0);
            spike.setLineWidth(2f);
            spec.addLayer(spike);
        }
        double[] xs = new double[L], hi = new double[L], lo = new double[L];
        for (int k = 0; k < L; k++) {
            xs[k] = k + 1;
            double se = partial ? c.pacSe : c.acSe[k];
            hi[k] = z * se;
            lo[k] = -z * se;
        }
        GraphLayer markers = new GraphLayer(GraphLayer.Kind.SCATTER, v, "lag");
        markers.setData(xs, vals.clone());
        markers.setColorIndex(0);
        spec.addLayer(markers);
        GraphLayer up = new GraphLayer(GraphLayer.Kind.LINE, "95% CI", "lag");
        up.setData(xs, hi);
        up.setColorIndex(1);
        up.setLineWidth(1.5f);
        spec.addLayer(up);
        GraphLayer down = new GraphLayer(GraphLayer.Kind.LINE, "95% CI", "lag");
        down.setData(xs, lo);
        down.setColorIndex(1);
        down.setLineWidth(1.5f);
        spec.addLayer(down);
        GraphLayer zero = new GraphLayer(GraphLayer.Kind.LINE, "", "lag");
        zero.setData(new double[]{0.5, L + 0.5}, new double[]{0, 0});
        zero.setColorIndex(2);
        zero.setLineWidth(1f);
        spec.addLayer(zero);
        spec.setShowLegend(false);
        String graphTitle = GraphText.format(partial ? "Partial autocorrelations of %s" : "Autocorrelations of %s", v);
        spec.setTitle(graphTitle);
        spec.setXTitle(GraphText.of("Lag"));
        spec.setYTitle(graphTitle);
        spec.setNote(GraphText.of(partial ? "95% Confidence bands [se = 1/sqrt(n)]"
                : "Bartlett's formula for MA(q) 95% confidence bands"));
        context.showGraph(spec);
        context.log("(" + (partial ? "pac" : "ac") + " graph of " + v + " drawn, " + L + " lags)");
    }

    // =====================================================================
    // ARIMA
    // =====================================================================

    private static void handleArima(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) throw new IllegalArgumentException("varlist required\nr(100);");
        TimeSeriesModels.ArimaSpec spec = new TimeSeriesModels.ArimaSpec();
        spec.constant = !(cmd.hasOption("noconstant") || cmd.hasOption("nocons"));
        int d = 0;
        String arimaOpt = optionRaw(cmd, "arima");
        if (arimaOpt != null) {
            String[] parts = arimaOpt.trim().split("[\\s,]+");
            if (parts.length != 3) throw new IllegalArgumentException("arima() must be arima(#p,#d,#q)\nr(198);");
            int p = Integer.parseInt(parts[0]), q = Integer.parseInt(parts[2]);
            d = Integer.parseInt(parts[1]);
            if (p < 0 || q < 0 || d < 0) throw new IllegalArgumentException("arima() orders must be nonnegative\nr(198);");
            spec.arLags = range(p);
            spec.maLags = range(q);
        }
        String ar = cmd.getOptionValue("ar");
        String ma = cmd.getOptionValue("ma");
        if (ar != null) spec.arLags = TimeSeriesModels.parseNumlist(ar);
        if (ma != null) spec.maLags = TimeSeriesModels.parseNumlist(ma);
        if (spec.arLags.length == 0 && spec.maLags.length == 0 && arimaOpt == null) {
            throw new IllegalArgumentException("specify ar(), ma() or arima(#p,#d,#q)\nr(198);");
        }
        String prefix = d == 0 ? "" : (d == 1 ? "D." : "D" + d + ".");
        Ordered o = ordered(context);
        double[][] cols = new double[vars.size()][];
        for (int i = 0; i < vars.size(); i++) cols[i] = column(context, o, prefix + vars.get(i));
        int[] first = new int[1];
        double[][] data = contiguous(o, cols, first);
        int n = data[0].length;
        double[] y = data[0];
        double[][] X = null;
        if (vars.size() > 1) {
            X = new double[n][vars.size() - 1];
            for (int t = 0; t < n; t++) for (int j = 1; j < vars.size(); j++) X[t][j - 1] = data[j][t];
        }
        TimeSeriesModels.ArimaResult r = TimeSeriesModels.arima(y, X, spec, "oim".equalsIgnoreCase(cmd.getOptionValue("vce")));
        String depName = prefix + vars.get(0);
        List<String> xNames = vars.subList(1, vars.size());
        String sample = fmtTime(o.time[first[0]]) + " - " + fmtTime(o.time[first[0] + n - 1]);
        context.log(TimeSeriesFormatter.formatArima(r, depName, xNames, spec, sample, prefix));

        // e() results.
        List<String> names = new ArrayList<>();
        for (String x : xNames) names.add(prefix + x);
        int nb = xNames.size() + (spec.constant ? 1 : 0);
        for (int l : spec.arLags) names.add("ar_L" + l);
        for (int l : spec.maLags) names.add("ma_L" + l);
        names.add("sigma");
        int np = r.b.length;
        // RegressionResult wants the constant last; reorder.
        int[] order = new int[np];
        int c = 0;
        for (int j = 0; j < xNames.size(); j++) order[c++] = j;
        for (int j = nb; j < np; j++) order[c++] = j;
        if (spec.constant) order[c] = xNames.size();
        double[] b = new double[np], se = new double[np], zst = new double[np], pv = new double[np],
                lo = new double[np], hi = new double[np];
        double[][] V = new double[np][np];
        double zc = Distributions.invnormal(0.975);
        for (int i = 0; i < np; i++) {
            b[i] = r.b[order[i]];
            se[i] = r.se[order[i]];
            zst[i] = b[i] / se[i];
            pv[i] = 2 * (1 - Distributions.normal(Math.abs(zst[i])));
            lo[i] = b[i] - zc * se[i];
            hi[i] = b[i] + zc * se[i];
            for (int j = 0; j < np; j++) V[i][j] = r.V == null ? Double.NaN : r.V[order[i]][order[j]];
        }
        double sigma = r.b[np - 1];
        RegressionResult rr = new RegressionResult(depName, names, n, np, b, se, zst, pv, lo, hi, V,
                Double.NaN, Double.NaN, Double.NaN, np - 1, n - np, n - 1, Double.NaN, sigma * sigma,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN, sigma, false);
        rr.setHasConstant(spec.constant);
        rr.setUseNormalInference(true);
        rr.setEstimatorKind("arima");
        rr.setModelTitle("ARIMA regression");
        rr.putExtraStat("ll", r.ll);
        rr.putExtraStat("sigma", sigma);
        rr.putExtraStat("ar_max", spec.arLags.length == 0 ? 0 : spec.arLags[spec.arLags.length - 1]);
        rr.putExtraStat("ma_max", spec.maLags.length == 0 ? 0 : spec.maLags[spec.maLags.length - 1]);
        rr.putExtraStat("ic", r.iterations);
        rr.putExtraStat("converged", r.converged ? 1 : 0);
        rr.putExtraLabel("vce", r.vceType.toLowerCase(Locale.ROOT));
        rr.putExtraLabel("ma", joinInts(spec.maLags));
        rr.putExtraLabel("ar", joinInts(spec.arLags));
        AdvancedCommands.storeEstimationResults(rr, context);
        context.setLastRegressionResult(rr);
        context.publishEstimation(rr);
        ArimaFit fit = new ArimaFit();
        fit.spec = spec;
        fit.theta = r.b.clone();
        fit.d = d;
        fit.depVar = vars.get(0);
        fit.xVars = new ArrayList<>(xNames);
        state(context).lastArima = fit;
    }

    /** Reads an option value that may contain commas, e.g. {@code arima(1,1,1)}, from the raw text. */
    private static String optionRaw(ParsedCommand cmd, String name) {
        String v = cmd.getOptionValue(name);
        if (v != null) return v;
        Matcher m = Pattern.compile("(?i)[,\\s]" + name + "\\s*\\(([^)]*)\\)").matcher(cmd.getRawCommand());
        return m.find() ? m.group(1) : null;
    }

    private static int[] range(int p) {
        int[] r = new int[p];
        for (int i = 0; i < p; i++) r[i] = i + 1;
        return r;
    }

    private static String joinInts(int[] a) {
        StringBuilder sb = new StringBuilder();
        for (int v : a) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(v);
        }
        return sb.toString();
    }

    // =====================================================================
    // VAR
    // =====================================================================

    private static void handleVar(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) throw new IllegalArgumentException("varlist required\nr(100);");
        String lagOpt = cmd.getOptionValue("lags");
        int[] lags = (lagOpt == null) ? new int[]{1, 2} : TimeSeriesModels.parseNumlist(lagOpt);
        if (lags.length == 0) throw new IllegalArgumentException("lags() required\nr(198);");
        boolean cons = !(cmd.hasOption("noconstant") || cmd.hasOption("nocons"));
        Ordered o = ordered(context);
        double[][] cols = new double[vars.size()][];
        for (int i = 0; i < vars.size(); i++) cols[i] = column(context, o, vars.get(i));
        int[] first = new int[1];
        double[][] data = contiguous(o, cols, first);
        int T0 = data[0].length;
        double[][] byTime = new double[T0][vars.size()];
        for (int t = 0; t < T0; t++) for (int k = 0; k < vars.size(); k++) byTime[t][k] = data[k][t];
        TimeSeriesModels.VarResult v = TimeSeriesModels.var(byTime, new ArrayList<>(vars), lags, cons);
        int maxLag = lags[lags.length - 1];
        String sample = fmtTime(o.time[first[0] + maxLag]) + " - " + fmtTime(o.time[first[0] + T0 - 1]);
        context.log(TimeSeriesFormatter.formatVar(v, sample));
        state(context).lastVar = v;
        state(context).varTmax = o.time[first[0] + T0 - 1];

        ReturnContext ret = context.getReturns();
        ret.clearE();
        ret.setEMacro("cmd", "var");
        ret.setEMacro("depvar", String.join(" ", vars));
        ret.setEMacro("endog", String.join(" ", vars));
        ret.setEMacro("lags", joinInts(lags));
        ret.setE("N", v.nObs);
        ret.setE("k_eq", vars.size());
        ret.setE("k_dv", vars.size());
        ret.setE("mlag", maxLag);
        ret.setE("ll", v.ll);
        ret.setE("aic", v.aic);
        ret.setE("sbic", v.sbic);
        ret.setE("hqic", v.hqic);
        ret.setE("fpe", v.fpe);
        ret.setE("detsig_ml", v.detSigmaMl);
        ret.setE("df_eq", v.parmsPerEq);
        int K = vars.size(), kp = v.parmsPerEq;
        double[] b = new double[K * kp];
        double[][] V = new double[K * kp][K * kp];
        for (int i = 0; i < K; i++) {
            ret.setE("r2_" + (i + 1), v.r2[i]);
            ret.setE("rmse_" + (i + 1), v.rmse[i]);
            ret.setE("chi2_" + (i + 1), v.chi2[i]);
            for (int a = 0; a < kp; a++) {
                b[i * kp + a] = v.coef[i][a];
                String nm = v.coefNames.get(a).replace(".", "_").toLowerCase(Locale.ROOT);
                ret.setE("b_" + vars.get(i).toLowerCase(Locale.ROOT) + "_" + nm, v.coef[i][a]);
                for (int j = 0; j < K; j++)
                    for (int c = 0; c < kp; c++)
                        V[i * kp + a][j * kp + c] = v.sigmaMl[i][j] * v.xtxInv[a][c];
            }
        }
        ret.setEMatrix("b", new double[][]{b});
        ret.setEMatrix("V", V);
        ret.setEMatrix("Sigma", v.sigmaMl);
    }

    // =====================================================================
    // IRF
    // =====================================================================

    private static void handleIrf(ParsedCommand cmd, ExecutionContext context) {
        List<String> args = cmd.getVarList();
        if (args.isEmpty()) throw new IllegalArgumentException("irf subcommand required: create, table, graph, describe, drop, set\nr(198);");
        String sub = args.get(0).toLowerCase(Locale.ROOT);
        State st = state(context);
        switch (sub) {
            case "set":
                context.log("(irf results are kept in memory for this session)");
                return;
            case "create": {
                if (args.size() < 2) throw new IllegalArgumentException("irf create requires a name\nr(198);");
                if (st.lastVar == null || !"var".equals(context.getReturns().getEMacro("cmd"))) {
                    throw new IllegalStateException("irf create requires var estimation results\nr(301);");
                }
                int step = intOption(cmd, "step", 8);
                if (step < 1 || step > 500) throw new IllegalArgumentException("step() must be between 1 and 500\nr(198);");
                String nm = args.get(1);
                if (st.irfs.containsKey(nm) && !cmd.hasOption("replace")) {
                    throw new IllegalStateException("irfname " + nm + " already exists; specify replace\nr(110);");
                }
                st.irfs.put(nm, TimeSeriesModels.irf(st.lastVar, step));
                st.active = nm;
                context.log("(irf results " + nm + " created: irf, oirf, cirf, coirf, fevd; step(" + step + "))");
                return;
            }
            case "describe":
            case "dir": {
                if (st.irfs.isEmpty()) {
                    context.log("(no irf results)");
                    return;
                }
                StringBuilder sb = new StringBuilder("\nirfname       model   endogenous variables           step\n");
                sb.append("--------------------------------------------------------------\n");
                for (Map.Entry<String, TimeSeriesModels.Irf> e : st.irfs.entrySet()) {
                    sb.append(String.format(Locale.US, "%-13s %-7s %-30s %4d%n", e.getKey(), "var",
                            String.join(" ", e.getValue().names), e.getValue().steps));
                }
                context.log(sb.toString());
                return;
            }
            case "drop": {
                if (args.size() < 2) throw new IllegalArgumentException("irf drop requires a name\nr(198);");
                for (String nm : args.subList(1, args.size())) {
                    if (st.irfs.remove(nm) == null) throw new IllegalStateException("irfname " + nm + " not found\nr(111);");
                    if (nm.equals(st.active)) st.active = null;
                }
                context.log("(irf results dropped)");
                return;
            }
            case "table":
            case "graph": {
                String stat = args.size() > 1 ? args.get(1).toLowerCase(Locale.ROOT) : "oirf";
                if (!Arrays.asList("irf", "oirf", "cirf", "coirf", "fevd").contains(stat)) {
                    throw new IllegalArgumentException("statistic " + stat + " not allowed; use irf, oirf, cirf, coirf or fevd\nr(198);");
                }
                String which = cmd.getOptionValue("irf");
                if (which == null) which = st.active;
                if (which == null || !st.irfs.containsKey(which)) {
                    throw new IllegalStateException("no irf results found; run irf create first\nr(111);");
                }
                TimeSeriesModels.Irf irf = st.irfs.get(which);
                List<String> impulses = pick(irf.names, cmd.getOptionValue("impulse"));
                List<String> responses = pick(irf.names, cmd.getOptionValue("response"));
                double[][][] m = select(irf, stat);
                if (sub.equals("table")) {
                    context.log(TimeSeriesFormatter.formatIrfTable(irf, m, stat, which, impulses, responses));
                } else {
                    GraphSpec spec = new GraphSpec();
                    int color = 0;
                    for (String imp : impulses) {
                        for (String resp : responses) {
                            int i = irf.names.indexOf(imp), r = irf.names.indexOf(resp);
                            double[] xs = new double[irf.steps + 1], ys = new double[irf.steps + 1];
                            for (int s = 0; s <= irf.steps; s++) {
                                xs[s] = s;
                                ys[s] = m[s][r][i];
                            }
                            GraphLayer layer = new GraphLayer(GraphLayer.Kind.LINE, resp, "step");
                            layer.setData(xs, ys);
                            layer.setColorIndex(color++);
                            layer.setLegendLabel(which + ": " + imp + " -> " + resp);
                            spec.addLayer(layer);
                        }
                    }
                    spec.setTitle(stat + ", " + which);
                    spec.setXTitle(GraphText.of("step"));
                    spec.setYTitle(stat);
                    spec.setNote(GraphText.of("Graphs by irfname, impulse variable, and response variable"));
                    context.showGraph(spec);
                    context.log("(irf graph of " + stat + " drawn: " + spec.getLayers().size() + " response(s))");
                }
                return;
            }
            default:
                throw new IllegalArgumentException("irf " + sub + " is not supported; use create, table, graph, describe, drop\nr(198);");
        }
    }

    private static List<String> pick(List<String> names, String opt) {
        if (opt == null || opt.trim().isEmpty()) return names;
        List<String> out = new ArrayList<>();
        for (String s : opt.trim().split("[\\s,]+")) {
            if (!names.contains(s)) throw new IllegalArgumentException(s + " is not an endogenous variable of the model\nr(198);");
            out.add(s);
        }
        return out;
    }

    private static double[][][] select(TimeSeriesModels.Irf irf, String stat) {
        switch (stat) {
            case "irf": return irf.irf;
            case "cirf": return irf.cirf;
            case "coirf": return irf.coirf;
            case "fevd": return irf.fevd;
            default: return irf.oirf;
        }
    }

    // =====================================================================
    // predict after arima / var, tsappend, fcast
    // =====================================================================

    /** What predict needs from the last arima fit. */
    static final class ArimaFit {
        TimeSeriesModels.ArimaSpec spec;
        double[] theta;   // regressors, constant, ar, ma, sigma
        int d;
        String depVar;
        List<String> xVars;
    }

    /** The full dataset laid out on the tsset period grid (absent periods are -1). */
    private static final class Grid {
        int G;
        int[] rowAt;
        double t0;
        double delta;

        double time(int g) {
            return t0 + g * delta;
        }

        int index(double t) {
            return (int) Math.round((t - t0) / delta);
        }
    }

    private static Grid grid(ExecutionContext context) {
        Ordered o = ordered(context);
        if (o.rows.length == 0) throw new IllegalStateException("no observations\nr(2000);");
        Grid g = new Grid();
        g.t0 = o.time[0];
        g.delta = o.delta;
        g.G = g.index(o.time[o.rows.length - 1]) + 1;
        g.rowAt = new int[g.G];
        Arrays.fill(g.rowAt, -1);
        for (int i = 0; i < o.rows.length; i++) {
            int k = g.index(o.time[i]);
            if (g.rowAt[k] >= 0) throw new IllegalStateException("repeated time values in sample\nr(451);");
            g.rowAt[k] = o.rows[i];
        }
        return g;
    }

    private static double[] onGrid(ExecutionContext context, Grid g, String spec) {
        String ops = "";
        String var = spec;
        Matcher om = OP.matcher(spec);
        if (om.find()) {
            ops = spec.substring(0, om.end() - 1).toUpperCase(Locale.ROOT);
            var = spec.substring(om.end());
        }
        double[] x = rawOnGrid(context, g, var);
        Matcher tok = Pattern.compile("([LDF])(\\d*)").matcher(ops);
        while (tok.find()) {
            int k = tok.group(2).isEmpty() ? 1 : Integer.parseInt(tok.group(2));
            char op = tok.group(1).charAt(0);
            if (op == 'D') {
                x = difference(x, k);
            } else {
                double[] nx = new double[x.length];
                for (int t = 0; t < x.length; t++) {
                    int u = op == 'L' ? t - k : t + k;
                    nx[t] = (u < 0 || u >= x.length) ? Double.NaN : x[u];
                }
                x = nx;
            }
        }
        return x;
    }

    private static double[] rawOnGrid(ExecutionContext context, Grid g, String var) {
        Series s = context.getActiveDataFrame().getColumn(var);
        if (s == null) throw new IllegalStateException("variable " + var + " not found\nr(111);");
        if (!s.isNumeric()) throw new IllegalStateException(var + " is a string variable\nr(109);");
        double[] x = new double[g.G];
        for (int k = 0; k < g.G; k++) x[k] = g.rowAt[k] < 0 ? Double.NaN : s.getDouble(g.rowAt[k]);
        return x;
    }

    private static double[] difference(double[] x, int d) {
        double[] cur = x;
        for (int r = 0; r < d; r++) {
            double[] next = new double[cur.length];
            for (int t = 0; t < cur.length; t++) next[t] = t == 0 ? Double.NaN : cur[t] - cur[t - 1];
            cur = next;
        }
        return cur;
    }

    private static String optVal(ParsedCommand cmd, String... names) {
        for (String n : names) {
            String v = optionRaw(cmd, n);
            if (v != null) return v.trim();
        }
        return null;
    }

    private static boolean hasAny(ParsedCommand cmd, String... names) {
        for (String n : names) if (cmd.hasOption(n)) return true;
        return false;
    }

    /** A time constant: a number or an expression such as tq(2001q1). */
    private static double timeConstant(ExecutionContext context, String v, String opt) {
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException e) {
            double r = com.ccs.statisticstudio.parser.ExpressionEvaluator.evaluateForRow(
                    v, context.getActiveDataFrame(), 0, context.getReturns());
            if (Double.isNaN(r)) throw new IllegalArgumentException("option " + opt + "() incorrectly specified\nr(198);");
            return r;
        }
    }

    private static void checkNewVar(DataFrame df, String name) {
        if (df.hasColumn(name)) throw new IllegalStateException("variable " + name + " already defined\nr(110);");
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]{0,31}")) throw new IllegalArgumentException(name + " invalid name\nr(198);");
    }

    /** Writes grid values into a new variable, only where the sample mask is true. */
    private static int storeGrid(ExecutionContext context, Grid g, double[] vals, boolean[] mask,
                                 String name, String label) {
        DataFrame df = context.getActiveDataFrame();
        double[] col = new double[df.getRowCount()];
        Arrays.fill(col, Double.NaN);
        int missing = df.getRowCount();
        for (int k = 0; k < g.G; k++) {
            int row = g.rowAt[k];
            if (row < 0 || (mask != null && !mask[row]) || Double.isNaN(vals[k])) continue;
            col[row] = vals[k];
            missing--;
        }
        Series s = new Series(new com.ccs.statisticstudio.model.VariableMeta(name,
                com.ccs.statisticstudio.model.ColumnType.NUMERIC), col);
        s.getMeta().setLabel(label);
        df.addColumn(s);
        return missing;
    }

    /**
     * predict after arima or var. Returns false when the last estimation is neither, so
     * the generic predict handles it.
     */
    public static boolean predict(ParsedCommand cmd, ExecutionContext context) {
        String ecmd = context.getReturns().getEMacro("cmd");
        State st = state(context);
        boolean isArima = "arima".equals(ecmd) && st.lastArima != null;
        boolean isVar = "var".equals(ecmd) && st.lastVar != null;
        if (!isArima && !isVar) return false;
        try {
            DataFrame df = context.getActiveDataFrame();
            if (df == null || df.getRowCount() == 0) throw new IllegalStateException("no observations\nr(2000);");
            List<String> vars = cmd.getVarList();
            if (vars.size() != 1) throw new IllegalArgumentException("syntax: predict newvar [if] [in] [, options]\nr(198);");
            String newVar = vars.get(0);
            checkNewVar(df, newVar);
            boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
            Grid g = grid(context);
            if (isArima) predictArima(cmd, context, st.lastArima, g, mask, newVar);
            else predictVar(cmd, context, st, g, mask, newVar);
            context.setActiveDataFrame(df);
        } catch (IllegalStateException | IllegalArgumentException e) {
            String msg = e.getMessage() == null ? "invalid syntax\nr(198);" : e.getMessage();
            if (!msg.contains("r(")) msg += "\nr(198);";
            context.error(msg);
        }
        return true;
    }

    private static void predictArima(ParsedCommand cmd, ExecutionContext context, ArimaFit f,
                                     Grid g, boolean[] mask, String newVar) {
        String stat = "xb";
        int count = 0;
        for (String s : new String[]{"xb", "y", "residuals", "yresiduals", "mse"}) {
            if (cmd.hasOption(s) || (s.equals("residuals") && hasAny(cmd, "resid", "res", "r"))
                    || (s.equals("yresiduals") && cmd.hasOption("yresid"))) {
                stat = s;
                count++;
            }
        }
        if (count > 1) throw new IllegalArgumentException("only one statistic may be specified\nr(198);");
        if (hasAny(cmd, "stdp")) throw new IllegalArgumentException("option stdp not allowed after arima\nr(198);");
        boolean structural = cmd.hasOption("structural");
        // Difference operators written on the dependent variable (arima D.y) also count
        // toward integration: y and yresiduals are always in levels of the base variable.
        int depD = 0;
        String base = f.depVar;
        java.util.regex.Matcher dm = java.util.regex.Pattern.compile("(?i)^((?:D\\d*)+)\\.(.+)$").matcher(base);
        if (dm.matches()) {
            java.util.regex.Matcher op = java.util.regex.Pattern.compile("(?i)D(\\d*)").matcher(dm.group(1));
            while (op.find()) depD += op.group(1).isEmpty() ? 1 : Integer.parseInt(op.group(1));
            base = dm.group(2);
        }
        int d = f.d + depD;
        int G = g.G;
        double[] ylev = onGrid(context, g, base);
        double[] ydiff = difference(ylev, d);
        int nx = f.xVars.size();
        double[] mean = new double[G];
        double[][] xs = new double[nx][];
        for (int j = 0; j < nx; j++) xs[j] = difference(onGrid(context, g, f.xVars.get(j)), f.d);
        for (int t = 0; t < G; t++) {
            double m = f.spec.constant ? f.theta[nx] : 0;
            for (int j = 0; j < nx; j++) m += f.theta[j] * xs[j][t];
            mean[t] = m;
        }
        String dynV = optVal(cmd, "dynamic", "dyn");
        String t0V = optVal(cmd, "t0");
        int dyn = Integer.MAX_VALUE;
        if (dynV != null) {
            dyn = g.index(timeConstant(context, dynV, "dynamic"));
            if (dyn < 0 || dyn >= G) throw new IllegalArgumentException("dynamic() is outside the range of the data\nr(198);");
        }
        int start = 0;
        if (t0V != null) start = Math.max(0, g.index(timeConstant(context, t0V, "t0")));
        // The filter starts at the first period with a usable observation.
        while (start < G && (Double.isNaN(ydiff[start]) || Double.isNaN(mean[start]))) start++;
        double[] xb = new double[G], mse = new double[G];
        Arrays.fill(xb, Double.NaN);
        Arrays.fill(mse, Double.NaN);
        if (start < G) {
            int m = G - start;
            double[] z = new double[m];
            for (int i = 0; i < m; i++) {
                int t = start + i;
                z[i] = (t >= dyn) ? Double.NaN : ydiff[t] - mean[t];
            }
            int nArma = f.spec.arLags.length + f.spec.maLags.length;
            double[] arma = new double[nArma];
            int nb = nx + (f.spec.constant ? 1 : 0);
            System.arraycopy(f.theta, nb, arma, 0, nArma);
            double sigma = f.theta[f.theta.length - 1];
            double[][] pr = TimeSeriesModels.armaPredict(z, f.spec, arma, sigma);
            for (int i = 0; i < m; i++) {
                int t = start + i;
                xb[t] = structural ? mean[t] : mean[t] + pr[0][i];
                mse[t] = pr[1][i];
            }
        }
        // Levels: y_t = D^d y_t + sum_j c_j y_{t-j}, with predicted levels in the dynamic part.
        double[] yhat = new double[G];
        Arrays.fill(yhat, Double.NaN);
        double[] c = new double[d + 1];
        double binom = 1;
        for (int j = 1; j <= d; j++) {
            binom = binom * (d - j + 1) / j;
            c[j] = -((j % 2 == 0) ? 1 : -1) * binom;
        }
        for (int t = 0; t < G; t++) {
            if (Double.isNaN(xb[t])) continue;
            double v = xb[t];
            for (int j = 1; j <= d && !Double.isNaN(v); j++) {
                int k = t - j;
                double lv = k < 0 ? Double.NaN : (k >= dyn && !Double.isNaN(yhat[k]) ? yhat[k] : ylev[k]);
                v += c[j] * lv;
            }
            yhat[t] = v;
        }
        double[] out = new double[G];
        String label;
        String dep = (f.d == 0 ? "" : (f.d == 1 ? "D." : "D" + f.d + ".")) + f.depVar;
        switch (stat) {
            case "y":
                out = yhat;
                label = "y prediction, one-step";
                break;
            case "residuals":
                for (int t = 0; t < G; t++) out[t] = ydiff[t] - xb[t];
                label = "residual, one-step";
                break;
            case "yresiduals":
                for (int t = 0; t < G; t++) out[t] = ylev[t] - yhat[t];
                label = "y residual, one-step";
                break;
            case "mse":
                out = mse;
                label = "MSE of xb, one-step";
                break;
            default:
                out = xb;
                label = "xb prediction, one-step";
        }
        if (structural) label = label.replace("one-step", "structural");
        else if (dynV != null) label = label.replace("one-step", "dynamic(" + dynV + ")");
        int missing = storeGrid(context, g, out, mask, newVar, label);
        if (cmd.getOptions().isEmpty() || (count == 0 && !structural && dynV == null && t0V == null)) {
            context.log("(option xb assumed; predicted values of " + dep + ")");
        }
        if (missing > 0) context.log("(" + missing + " missing value" + (missing == 1 ? "" : "s") + " generated)");
    }

    private static void predictVar(ParsedCommand cmd, ExecutionContext context, State st, Grid g,
                                   boolean[] mask, String newVar) {
        TimeSeriesModels.VarResult v = st.lastVar;
        int K = v.endog.size();
        String eq = optVal(cmd, "equation", "eq");
        int k = 0;
        if (eq != null) {
            String e = eq.startsWith("#") ? eq.substring(1) : eq;
            if (e.matches("\\d+")) {
                k = Integer.parseInt(e) - 1;
                if (k < 0 || k >= K) throw new IllegalArgumentException("equation " + eq + " not found\nr(303);");
            } else {
                k = v.endog.indexOf(e);
                if (k < 0) throw new IllegalArgumentException("equation " + eq + " not found\nr(303);");
            }
        }
        String stat = "xb";
        int count = 0;
        if (cmd.hasOption("xb")) { stat = "xb"; count++; }
        if (hasAny(cmd, "residuals", "resid", "res", "r")) { stat = "residuals"; count++; }
        if (cmd.hasOption("stdp")) { stat = "stdp"; count++; }
        if (count > 1) throw new IllegalArgumentException("only one statistic may be specified\nr(198);");
        double[][] y = new double[K][];
        for (int i = 0; i < K; i++) y[i] = onGrid(context, g, v.endog.get(i));
        int kp = v.parmsPerEq;
        double[] out = new double[g.G];
        Arrays.fill(out, Double.NaN);
        for (int t = 0; t < g.G; t++) {
            double[] x = new double[kp];
            boolean ok = true;
            int c = 0;
            for (int i = 0; i < K && ok; i++)
                for (int l : v.lags) {
                    double val = t - l < 0 ? Double.NaN : y[i][t - l];
                    if (Double.isNaN(val)) ok = false;
                    x[c++] = val;
                }
            if (!ok) continue;
            if (v.constant) x[kp - 1] = 1;
            double xb = 0;
            for (int a = 0; a < kp; a++) xb += v.coef[k][a] * x[a];
            if (stat.equals("xb")) out[t] = xb;
            else if (stat.equals("residuals")) out[t] = y[k][t] - xb;
            else {
                double q = 0;
                for (int a = 0; a < kp; a++) for (int b = 0; b < kp; b++) q += x[a] * v.xtxInv[a][b] * x[b];
                out[t] = Math.sqrt(v.sigmaMl[k][k] * q);
            }
        }
        String eqName = v.endog.get(k);
        String label = stat.equals("xb") ? "Linear prediction, " + eqName
                : stat.equals("residuals") ? "Residuals, " + eqName : "S.E. of the prediction, " + eqName;
        int missing = storeGrid(context, g, out, mask, newVar, label);
        if (eq == null) context.log("(equation " + eqName + " assumed)");
        if (count == 0) context.log("(option xb assumed; fitted values)");
        if (missing > 0) context.log("(" + missing + " missing value" + (missing == 1 ? "" : "s") + " generated)");
    }

    // ---------------------------------------------------------------- tsappend

    private static void handleTsappend(ParsedCommand cmd, ExecutionContext context) {
        String add = optVal(cmd, "add");
        String last = optVal(cmd, "last");
        if (add == null && last == null) throw new IllegalArgumentException("tsappend requires add(#) or last(#)\nr(198);");
        Grid g = grid(context);
        int n;
        if (add != null) {
            n = intOption(cmd, "add", 0);
        } else {
            double lt = timeConstant(context, last, "last");
            n = g.index(lt) - (g.G - 1);
        }
        if (n < 1) throw new IllegalArgumentException("number of observations to add must be positive\nr(198);");
        appendPeriods(context, n);
        context.log("(" + n + " observation" + (n == 1 ? "" : "s") + " added)");
    }

    /** Adds n periods after the last tsset time; other variables are missing. */
    private static void appendPeriods(ExecutionContext context, int n) {
        Grid g = grid(context);
        DataFrame df = context.getActiveDataFrame();
        String tv = context.getPanelSettings().getTimeVar();
        int before = df.getRowCount();
        df.appendMissingRows(n);
        Series tcol = df.getColumn(tv);
        for (int i = 0; i < n; i++) tcol.setDouble(before + i, g.time(g.G - 1 + i + 1));
        context.setActiveDataFrame(df);
    }

    // ---------------------------------------------------------------- fcast

    private static void handleFcast(ParsedCommand cmd, ExecutionContext context) {
        List<String> args = cmd.getVarList();
        if (args.isEmpty()) throw new IllegalArgumentException("fcast subcommand required: compute, graph\nr(198);");
        String sub = args.get(0).toLowerCase(Locale.ROOT);
        State st = state(context);
        if (sub.equals("compute")) {
            if (st.lastVar == null || !"var".equals(context.getReturns().getEMacro("cmd"))) {
                throw new IllegalStateException("fcast compute requires var estimation results\nr(301);");
            }
            if (args.size() != 2) throw new IllegalArgumentException("syntax: fcast compute prefix [, step(#) dynamic(time)]\nr(198);");
            fcastCompute(cmd, context, st, args.get(1));
        } else if (sub.equals("graph")) {
            if (args.size() < 2) throw new IllegalArgumentException("syntax: fcast graph varlist [, observed]\nr(198);");
            fcastGraph(cmd, context, st, args.subList(1, args.size()));
        } else {
            throw new IllegalArgumentException("fcast " + sub + " is not supported; use compute or graph\nr(198);");
        }
    }

    private static void fcastCompute(ParsedCommand cmd, ExecutionContext context, State st, String prefix) {
        TimeSeriesModels.VarResult v = st.lastVar;
        int K = v.endog.size();
        int h = intOption(cmd, "step", 1);
        if (h < 1 || h > 10000) throw new IllegalArgumentException("step() must be positive\nr(198);");
        String dynV = optVal(cmd, "dynamic", "dyn");
        boolean replace = cmd.hasOption("replace");
        DataFrame df = context.getActiveDataFrame();
        List<String> names = new ArrayList<>();
        for (String e : v.endog) for (String suf : new String[]{"", "_LB", "_UB", "_SE"}) names.add(prefix + e + suf);
        for (String nm : names) {
            if (df.hasColumn(nm) && !replace) throw new IllegalStateException("variable " + nm + " already defined; specify replace\nr(110);");
            if (!nm.matches("[A-Za-z_][A-Za-z0-9_]{0,31}")) throw new IllegalArgumentException(nm + " invalid name\nr(198);");
        }
        Grid g = grid(context);
        double startT = dynV == null ? st.varTmax + g.delta : timeConstant(context, dynV, "dynamic");
        int g0 = g.index(startT);
        int maxLag = v.lags[v.lags.length - 1];
        if (g0 < maxLag) throw new IllegalArgumentException("dynamic() leaves too few presample observations\nr(198);");
        if (g0 > g.G) throw new IllegalArgumentException("dynamic() is after the end of the data\nr(198);");
        int end = g0 + h - 1;
        if (end >= g.G) {
            appendPeriods(context, end - g.G + 1);
            g = grid(context);
            df = context.getActiveDataFrame();
        }
        for (String nm : names) if (df.hasColumn(nm)) df.dropColumn(nm);
        double[][] y = new double[K][];
        for (int i = 0; i < K; i++) y[i] = onGrid(context, g, v.endog.get(i));
        double[][] f = new double[K][g.G];
        for (double[] r : f) Arrays.fill(r, Double.NaN);
        for (int t = g0; t <= end; t++) {
            for (int k = 0; k < K; k++) {
                double s = v.constant ? v.coef[k][v.parmsPerEq - 1] : 0;
                int c = 0;
                for (int i = 0; i < K; i++)
                    for (int l : v.lags) {
                        int u = t - l;
                        double val = u >= g0 ? f[i][u] : y[i][u];
                        s += v.coef[k][c++] * val;
                    }
                f[k][t] = s;
            }
        }
        double[][][] phi = TimeSeriesModels.varMa(v, h);
        double z = Distributions.invnormal(0.975);
        // Build columns.
        for (int k = 0; k < K; k++) {
            double[] pt = new double[g.G], lb = new double[g.G], ub = new double[g.G], se = new double[g.G];
            Arrays.fill(pt, Double.NaN);
            Arrays.fill(lb, Double.NaN);
            Arrays.fill(ub, Double.NaN);
            Arrays.fill(se, Double.NaN);
            double m = 0;
            double[][] acc = new double[K][K];
            for (int s = 0; s < h; s++) {
                double[][] ps = LinAlgBridge.sandwich(phi[s], v.sigmaMl);
                m += ps[k][k];
                int t = g0 + s;
                pt[t] = f[k][t];
                se[t] = Math.sqrt(m);
                lb[t] = pt[t] - z * se[t];
                ub[t] = pt[t] + z * se[t];
            }
            String base = prefix + v.endog.get(k);
            String e = v.endog.get(k);
            storeGrid(context, g, pt, null, base, "Forecast for " + e);
            storeGrid(context, g, lb, null, base + "_LB", "95% lower bound for forecast of " + e);
            storeGrid(context, g, ub, null, base + "_UB", "95% upper bound for forecast of " + e);
            storeGrid(context, g, se, null, base + "_SE", "S.E. of forecast of " + e);
        }
        st.fcastPrefix = prefix;
        context.setActiveDataFrame(df);
        context.log("(forecasts of " + String.join(" ", v.endog) + " for " + h + " step" + (h == 1 ? "" : "s")
                + " from t = " + fmtTime(g.time(g0)) + " stored with prefix " + prefix
                + "; intervals ignore parameter uncertainty)");
    }

    private static void fcastGraph(ParsedCommand cmd, ExecutionContext context, State st, List<String> names) {
        DataFrame df = context.getActiveDataFrame();
        Grid g = grid(context);
        GraphSpec spec = new GraphSpec();
        int color = 0;
        boolean observed = cmd.hasOption("observed");
        for (String nm : names) {
            for (String suf : new String[]{"", "_LB", "_UB"}) {
                if (!df.hasColumn(nm + suf)) throw new IllegalStateException("variable " + nm + suf + " not found; run fcast compute first\nr(111);");
            }
            double[] pt = onGrid(context, g, nm), lb = onGrid(context, g, nm + "_LB"), ub = onGrid(context, g, nm + "_UB");
            List<Double> xs = new ArrayList<>();
            List<double[]> ys = new ArrayList<>();
            int lo = Integer.MAX_VALUE, hi = -1;
            for (int t = 0; t < g.G; t++) {
                if (Double.isNaN(pt[t])) continue;
                xs.add(g.time(t));
                ys.add(new double[]{pt[t], lb[t], ub[t]});
                lo = Math.min(lo, t);
                hi = Math.max(hi, t);
            }
            if (xs.isEmpty()) throw new IllegalStateException("no forecasts in " + nm + "\nr(2000);");
            double[] x = new double[xs.size()];
            double[][] cols = new double[3][xs.size()];
            for (int i = 0; i < x.length; i++) {
                x[i] = xs.get(i);
                for (int j = 0; j < 3; j++) cols[j][i] = ys.get(i)[j];
            }
            String[] lab = {GraphText.format("Forecast %s", nm), GraphText.of("95% CI"), GraphText.of("95% CI")};
            int base = color;
            for (int j = 0; j < 3; j++) {
                GraphLayer layer = new GraphLayer(GraphLayer.Kind.LINE, nm, "time");
                layer.setData(x, cols[j]);
                layer.setLineWidth(j == 0 ? 2f : 1f);
                layer.setLegendLabel(lab[j]);
                spec.addLayer(layer);
                // addLayer assigns a colour by position; both bounds share one colour.
                layer.setColorIndex(j == 0 ? base : base + 1);
            }
            color += 2;
            if (observed && st.fcastPrefix != null && nm.startsWith(st.fcastPrefix)) {
                String orig = nm.substring(st.fcastPrefix.length());
                if (df.hasColumn(orig)) {
                    double[] ob = onGrid(context, g, orig);
                    List<double[]> pts = new ArrayList<>();
                    // Show recent history before the horizon too, so the forecast has context.
                    int from = Math.max(0, lo - Math.max(12, 2 * (hi - lo + 1)));
                    for (int t = from; t <= hi; t++) if (!Double.isNaN(ob[t])) pts.add(new double[]{g.time(t), ob[t]});
                    if (!pts.isEmpty()) {
                        double[] ox = new double[pts.size()], oy = new double[pts.size()];
                        for (int i = 0; i < ox.length; i++) {
                            ox[i] = pts.get(i)[0];
                            oy[i] = pts.get(i)[1];
                        }
                        GraphLayer layer = new GraphLayer(GraphLayer.Kind.LINE, orig, "time");
                        layer.setData(ox, oy);
                        layer.setLegendLabel(GraphText.format("Observed %s", orig));
                        spec.addLayer(layer);
                        layer.setColorIndex(color++);
                    }
                }
            }
        }
        String graphTitle = GraphText.format(names.size() > 1 ? "Forecasts for %s" : "Forecast for %s", String.join(", ", names));
        spec.setTitle(graphTitle);
        spec.setXTitle(context.getPanelSettings().getTimeVar());
        spec.setYTitle(GraphText.of("forecast"));
        spec.setNote(GraphText.of("95% CI; intervals ignore parameter uncertainty"));
        context.showGraph(spec);
        context.log("(fcast graph drawn for " + String.join(" ", names) + ")");
    }

    /** Small matrix helper: A S A'. */
    private static final class LinAlgBridge {
        static double[][] sandwich(double[][] A, double[][] S) {
            int K = A.length;
            double[][] out = new double[K][K];
            for (int a = 0; a < K; a++)
                for (int b = 0; b < K; b++) {
                    double s = 0;
                    for (int i = 0; i < K; i++) for (int j = 0; j < K; j++) s += A[a][i] * S[i][j] * A[b][j];
                    out[a][b] = s;
                }
            return out;
        }
    }
}
