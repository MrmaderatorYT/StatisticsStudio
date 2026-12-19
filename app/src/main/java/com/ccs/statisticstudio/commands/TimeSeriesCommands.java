package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.PanelSettings;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.TimeSeriesModels;
import com.ccs.statisticstudio.engine.TimeSeriesModels.Deterministic;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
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
        String graphTitle = (partial ? "Partial autocorrelations of " : "Autocorrelations of ") + v;
        spec.setTitle(graphTitle);
        spec.setXTitle("Lag");
        spec.setYTitle(graphTitle);
        spec.setNote(partial ? "95% Confidence bands [se = 1/sqrt(n)]"
                : "Bartlett's formula for MA(q) 95% confidence bands");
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
                    spec.setXTitle("step");
                    spec.setYTitle(stat);
                    spec.setNote("Graphs by irfname, impulse variable, and response variable");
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
}
