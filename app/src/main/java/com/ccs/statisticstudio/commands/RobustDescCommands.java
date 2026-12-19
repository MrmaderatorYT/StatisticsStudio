package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.OlsCore;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.Resampling;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.CommandParser;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.AdvancedOutputFormatter;
import com.ccs.statisticstudio.ui.RobustDescFormatter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Robust inference: the {@code bootstrap} and {@code jackknife} prefixes, the
 * {@code vce(bootstrap)} / {@code vce(jackknife)} options of {@code regress}, and
 * Cameron-Gelbach-Miller two-way clustered standard errors {@code vce(cluster v1 v2)}.
 *
 * <p>The descriptive tables of the same group live in {@link DescriptiveTables}.
 */
public final class RobustDescCommands {

    private RobustDescCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        switch (cmd.getCommandName()) {
            case "bootstrap":
            case "bs":
                handlePrefix(cmd, context, false);
                return true;
            case "jackknife":
            case "jknife":
            case "jk":
                handlePrefix(cmd, context, true);
                return true;
            case "tabstat":
                DescriptiveTables.tabstat(cmd, context);
                return true;
            case "table":
                DescriptiveTables.table(cmd, context);
                return true;
            case "pwcorr":
                DescriptiveTables.pwcorr(cmd, context);
                return true;
            default:
                return false;
        }
    }

    // =====================================================================
    // regress, vce(bootstrap | jackknife | cluster v1 v2)
    // =====================================================================

    /**
     * Handles the {@code regress} variants this group adds. Called from the dispatcher
     * before the built-in {@code regress}.
     *
     * @return {@code true} when the command was handled here
     */
    public static boolean interceptRegress(ParsedCommand cmd, ExecutionContext context) {
        String vce = cmd.getOptionValue("vce");
        if (vce == null) return false;
        String v = vce.trim();
        String lower = v.toLowerCase(Locale.ROOT);
        if (lower.startsWith("cluster") || lower.startsWith("cl ") || lower.startsWith("cl(")) {
            String rest = v.replaceFirst("(?i)^cl(uster)?", "").trim();
            String[] parts = rest.isEmpty() ? new String[0] : rest.split("[\\s,]+");
            if (parts.length < 2) return false;
            if (parts.length > 2) {
                context.error("at most two clustering variables are supported in vce(cluster)\nr(198);");
                return true;
            }
            twoWayCluster(cmd, context, parts[0], parts[1]);
            return true;
        }
        boolean boot = lower.startsWith("boot") || lower.startsWith("bs");
        boolean jack = lower.startsWith("jack") || lower.startsWith("jk");
        if (!boot && !jack) return false;
        if (cmd.getWeightClause() != null) {
            context.error("weights not allowed with vce(" + (boot ? "bootstrap" : "jackknife") + ")\nr(101);");
            return true;
        }

        // Inner options of vce(bootstrap, reps(50) seed(1)).
        Map<String, String> opts = new LinkedHashMap<>();
        int comma = v.indexOf(',');
        if (comma >= 0) parseOptions(v.substring(comma + 1), opts);

        StringBuilder inner = new StringBuilder("regress");
        for (String t : cmd.getVarList()) inner.append(' ').append(t);
        StringBuilder rest = new StringBuilder();
        for (String o : cmd.getOptions()) {
            if (o.toLowerCase(Locale.ROOT).startsWith("vce(")) continue;
            rest.append(' ').append(o);
        }
        if (rest.length() > 0) inner.append(',').append(rest);

        Spec spec = new Spec();
        spec.jackknife = jack;
        spec.innerCommand = inner.toString();
        spec.useB = true;
        applyOptions(spec, opts, context);
        runReplication(spec, context);
        return true;
    }

    private static void twoWayCluster(ParsedCommand cmd, ExecutionContext context, String c1, String c2) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax error: regress depvar [indepvars]\nr(102);");
            return;
        }
        for (String c : new String[]{c1, c2}) {
            if (!df.hasColumn(c)) {
                context.error("variable " + c + " not found\nr(111);");
                return;
            }
        }
        if (cmd.getWeightClause() != null) {
            context.error("weights are not supported with two-way clustering\nr(101);");
            return;
        }
        String depVar = vars.get(0);
        if (!df.hasColumn(depVar)) {
            context.error("variable " + depVar + " not found\nr(111);");
            return;
        }
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));
        for (String iv : indep) {
            if (!DesignMatrix.isFactorNotation(iv) && !df.hasColumn(iv)) {
                context.error("variable " + iv + " not found\nr(111);");
                return;
            }
        }
        boolean cons = !(cmd.hasOption("noconstant") || cmd.hasOption("nocons") || cmd.hasOption("noc"));

        List<String> extra = new ArrayList<>();
        extra.add(c1);
        if (!c2.equalsIgnoreCase(c1)) extra.add(c2);
        DesignMatrix dm = DesignMatrix.build(df, indep, depVar, extra, null);
        int[] rows = dm.getRowIndices();
        int[] id1 = clusterIds(df.getColumn(c1), null, rows);
        int[] id2 = clusterIds(df.getColumn(c2), null, rows);
        int[] id12 = clusterIds(df.getColumn(c1), df.getColumn(c2), rows);
        int g1 = distinct(id1), g2 = distinct(id2), g12 = distinct(id12);
        if (g1 < 2 || g2 < 2) {
            context.error("each clustering variable must take at least two values\nr(498);");
            return;
        }

        double[][] cols = dm.getColumns().toArray(new double[0][]);
        double[] y = dm.extractY(df, depVar);
        RegressionResult r1 = OlsCore.fit(depVar, dm.getColumnNames(), cols, y,
                new OlsCore.Options().addConstant(cons).cluster(id1));
        RegressionResult r2 = OlsCore.fit(depVar, dm.getColumnNames(), cols, y,
                new OlsCore.Options().addConstant(cons).cluster(id2));
        double[][] v12;
        if (g12 >= 2 && g12 < rows.length) {
            v12 = OlsCore.fit(depVar, dm.getColumnNames(), cols, y,
                    new OlsCore.Options().addConstant(cons).cluster(id12)).getCovMatrix();
        } else {
            // Every observation is its own intersection cell: the intersection term is
            // the heteroskedasticity-robust covariance with the cluster-style correction.
            int[] own = new int[rows.length];
            for (int i = 0; i < own.length; i++) own[i] = i;
            v12 = OlsCore.fit(depVar, dm.getColumnNames(), cols, y,
                    new OlsCore.Options().addConstant(cons).cluster(own)).getCovMatrix();
        }
        double[][] v = Resampling.twoWayCombine(r1.getCovMatrix(), r2.getCovMatrix(), v12);

        int gMin = Math.min(g1, g2);
        RegressionResult r = rebuild(r1, v, false, gMin - 1);
        r.setModelTitle("Linear regression");
        if (dm.hasFactorNotation()) r.setLayout(dm.getLayout());
        r.putExtraLabel("clustvar", c1 + " " + c2);
        r.putExtraLabel("clustvar1", c1);
        r.putExtraLabel("clustvar2", c2);
        r.putExtraLabel("vce", "cluster");
        r.putExtraStat("N_clust", gMin);
        r.putExtraStat("N_clust1", g1);
        r.putExtraStat("N_clust2", g2);
        PostEstimationCommands.record(context, "ols", depVar, indep, r);
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(r, context);
        context.log(AdvancedOutputFormatter.formatEstimation(r));
        context.log(String.format(Locale.US,
                "Std. err. adjusted for two-way clustering: %d clusters in %s, %d clusters in %s",
                g1, c1, g2, c2));
    }

    private static int[] clusterIds(Series a, Series b, int[] rows) {
        Map<String, Integer> seen = new LinkedHashMap<>();
        int[] ids = new int[rows.length];
        for (int i = 0; i < rows.length; i++) {
            int row = rows[i];
            String key = key(a, row) + (b != null ? "\u0001" + key(b, row) : "");
            Integer id = seen.get(key);
            if (id == null) {
                id = seen.size();
                seen.put(key, id);
            }
            ids[i] = id;
        }
        return ids;
    }

    private static String key(Series s, int row) {
        return s.isNumeric() ? String.valueOf(s.getDouble(row)) : s.getString(row);
    }

    private static int distinct(int[] ids) {
        int max = -1;
        for (int id : ids) max = Math.max(max, id);
        return max + 1;
    }

    /**
     * Copies a linear-regression result with a replacement covariance matrix, recomputing
     * standard errors, test statistics, intervals and the overall Wald/F test.
     *
     * @param normal z-based inference; otherwise t with {@code dfT} degrees of freedom
     */
    static RegressionResult rebuild(RegressionResult base, double[][] v, boolean normal, double dfT) {
        double[] b = base.getCoefficients();
        int p = b.length;
        double[] se = new double[p], t = new double[p], pv = new double[p];
        double[] lo = new double[p], hi = new double[p];
        double crit = normal ? Distributions.invnormal(0.975) : Distributions.invttail(dfT, 0.025);
        for (int j = 0; j < p; j++) {
            se[j] = v[j][j] > 0 ? Math.sqrt(v[j][j]) : 0.0;
            t[j] = se[j] > 0 ? b[j] / se[j] : 0.0;
            pv[j] = normal ? 2 * (1 - Distributions.normal(Math.abs(t[j])))
                    : 2 * Distributions.ttail(dfT, Math.abs(t[j]));
            lo[j] = b[j] - crit * se[j];
            hi[j] = b[j] + crit * se[j];
        }
        int k = base.getIndepVarNames().size();
        double w = Resampling.wald(b, v, k);
        double f = Double.isNaN(w) ? Double.NaN : w / k;
        double pf = Double.isNaN(f) ? Double.NaN
                : normal ? Distributions.chi2tail(k, w) : Distributions.ftail(k, dfT, f);
        RegressionResult r = new RegressionResult(base.getDepVarName(),
                new ArrayList<>(base.getIndepVarNames()), base.getNObs(), base.getKVars(),
                b.clone(), se, t, pv, lo, hi, v,
                base.getSsModel(), base.getSsResidual(), base.getSsTotal(),
                base.getDfModel(), normal ? base.getDfResidual() : (int) dfT, base.getDfTotal(),
                base.getMsModel(), base.getMsResidual(),
                f, pf, base.getR2(), base.getAdjR2(), base.getRootMse(), true);
        r.setHasConstant(base.hasConstant());
        r.setUseNormalInference(normal);
        r.setEstimatorKind(base.getEstimatorKind());
        r.setModelTitle(base.getModelTitle());
        if (base.getLayout() != null) r.setLayout(base.getLayout());
        for (Map.Entry<String, Double> e : base.getExtraStats().entrySet()) {
            r.putExtraStat(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, String> e : base.getExtraLabels().entrySet()) {
            r.putExtraLabel(e.getKey(), e.getValue());
        }
        if (normal) {
            r.putExtraStat("chi2", w);
            r.putExtraStat("chi2_df", k);
            r.putExtraStat("chi2_p", pf);
        }
        return r;
    }

    // =====================================================================
    // bootstrap / jackknife prefix
    // =====================================================================

    /** Everything one replication run needs. */
    static final class Spec {
        boolean jackknife;
        String innerCommand;
        boolean useB;
        boolean useSe;
        final List<String> names = new ArrayList<>();
        final List<String> exprs = new ArrayList<>();
        int reps = 50;
        Long seed;
        String cluster;
        boolean dots = true;
        double level = 95;
    }

    private static void handlePrefix(ParsedCommand cmd, ExecutionContext context, boolean jack) {
        String raw = cmd.getRawCommand().trim();
        if (cmd.getWeightClause() != null) {
            // The dispatcher strips the first weight clause from the line; it belongs to
            // the inner command.
            raw = raw + " [" + cmd.getWeightClause() + "]";
        }
        int colon = topLevelColon(raw);
        String name = jack ? "jackknife" : "bootstrap";
        if (colon < 0) {
            context.error(name + " requires a command after a colon, e.g. \""
                    + name + " _b: regress price mpg\"\nr(198);");
            return;
        }
        String head = raw.substring(0, colon).trim().replaceFirst("^[A-Za-z_]+", "").trim();
        String inner = raw.substring(colon + 1).trim();
        if (inner.isEmpty()) {
            context.error("no command specified after the colon\nr(198);");
            return;
        }

        String expPart = head;
        Map<String, String> opts = new LinkedHashMap<>();
        int comma = topLevelComma(head);
        if (comma >= 0) {
            expPart = head.substring(0, comma).trim();
            parseOptions(head.substring(comma + 1), opts);
        }

        Spec spec = new Spec();
        spec.jackknife = jack;
        spec.innerCommand = inner;
        for (String tok : splitTopLevel(expPart)) {
            if (tok.isEmpty()) continue;
            String lt = tok.toLowerCase(Locale.ROOT);
            if (lt.equals("_b")) {
                spec.useB = true;
                continue;
            }
            if (lt.equals("_se")) {
                spec.useSe = true;
                continue;
            }
            String nm = null;
            String ex = tok;
            int eq = tok.indexOf('=');
            if (eq > 0 && tok.substring(0, eq).trim().matches("[A-Za-z_][A-Za-z0-9_]*")
                    && (eq + 1 >= tok.length() || tok.charAt(eq + 1) != '=')) {
                nm = tok.substring(0, eq).trim();
                ex = tok.substring(eq + 1).trim();
            }
            if (ex.startsWith("(") && ex.endsWith(")")) ex = ex.substring(1, ex.length() - 1).trim();
            spec.names.add(nm);
            spec.exprs.add(ex);
        }
        if (!applyOptions(spec, opts, context)) return;
        if (!spec.useB && !spec.useSe && spec.exprs.isEmpty()) {
            // Stata's default: _b for estimation commands. Decided after the full run.
            spec.useB = true;
        }
        runReplication(spec, context);
    }

    private static boolean applyOptions(Spec spec, Map<String, String> opts, ExecutionContext context) {
        for (Map.Entry<String, String> e : opts.entrySet()) {
            String k = e.getKey();
            String val = e.getValue();
            try {
                if (k.startsWith("rep")) {
                    spec.reps = Integer.parseInt(val.trim());
                    if (spec.reps < 2) {
                        context.error("reps() must be an integer greater than 1\nr(198);");
                        return false;
                    }
                } else if (k.equals("seed")) {
                    spec.seed = Long.parseLong(val.trim());
                } else if (k.startsWith("cl")) {
                    spec.cluster = val.trim();
                } else if (k.equals("nodots") || k.equals("nodot")) {
                    spec.dots = false;
                } else if (k.equals("level")) {
                    spec.level = Double.parseDouble(val.trim());
                } else if (k.equals("dots") || k.equals("notable") || k.equals("noheader")) {
                    // accepted, no effect
                } else {
                    context.error("option " + k + " not allowed\nr(198);");
                    return false;
                }
            } catch (NumberFormatException nfe) {
                context.error("invalid number in option " + k + "(" + val + ")\nr(198);");
                return false;
            }
        }
        return true;
    }

    private static void runReplication(Spec spec, ExecutionContext context) {
        DataFrame original = context.getActiveDataFrame();
        if (original == null || original.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }
        String method = spec.jackknife ? "Jackknife" : "Bootstrap";
        Series clusterSeries = null;
        if (spec.cluster != null) {
            clusterSeries = original.getColumn(spec.cluster);
            if (clusterSeries == null) {
                context.error("variable " + spec.cluster + " not found\nr(111);");
                return;
            }
        }

        // The estimation sample: the inner command's own if/in, plus listwise deletion on
        // the variables it names, so that resampling draws only observations it would use.
        ParsedCommand innerParsed = CommandParser.parse(stripWeights(spec.innerCommand));
        if (innerParsed == null) {
            context.error("invalid command after the colon\nr(198);");
            return;
        }
        boolean[] mask = CommandSupport.sampleMask(innerParsed, original, context);
        for (String tok : innerParsed.getVarList()) {
            for (String part : tok.split("[.#()=]")) {
                Series s = original.getColumn(part.trim());
                if (part.trim().isEmpty() || s == null) continue;
                for (int i = 0; i < mask.length; i++) {
                    if (s.isNumeric() ? Double.isNaN(s.getDouble(i)) : s.getString(i).isEmpty()) {
                        mask[i] = false;
                    }
                }
            }
        }
        if (clusterSeries != null) {
            for (int i = 0; i < mask.length; i++) {
                if (key(clusterSeries, i).equals("NaN") || key(clusterSeries, i).isEmpty()) mask[i] = false;
            }
        }
        if (CommandSupport.countTrue(mask) == 0) {
            context.error("no observations\nr(2000);");
            return;
        }
        DataFrame base = original.copy();
        base.keepRows(mask);
        String innerNoQual = stripQualifiers(spec.innerCommand);

        com.ccs.statisticstudio.commands.ReturnContext ret = context.getReturns();
        List<String> names = new ArrayList<>(spec.names);
        List<String> exprs = new ArrayList<>(spec.exprs);
        RegressionResult model = null;
        double[] observed;
        context.log("(running " + firstWord(innerNoQual) + " on estimation sample)");

        try {
            // ---- full-sample run ----
            context.pushQuiet();
            context.setActiveDataFrameQuiet(base);
            ret.clearE();
            ret.clearR();
            context.setLastModelFit(null);
            CommandDispatcher.execute(innerNoQual, context);
            context.popQuiet();

            ModelFit fit = context.getLastModelFit();
            if (spec.useB || spec.useSe) {
                if (fit == null || fit.result == null) {
                    context.error("_b and _se require an estimation command after the colon; "
                            + "give an expression such as r(mean)\nr(301);");
                    return;
                }
                model = fit.result;
                List<String> coefNames = new ArrayList<>(model.getIndepVarNames());
                if (model.hasConstant()) coefNames.add("_cons");
                List<String> bNames = new ArrayList<>();
                List<String> bExprs = new ArrayList<>();
                if (spec.useB) {
                    for (String c : coefNames) {
                        bNames.add(c);
                        bExprs.add("_b[" + c + "]");
                    }
                }
                if (spec.useSe) {
                    for (String c : coefNames) {
                        bNames.add(spec.useB ? "se_" + c : c);
                        bExprs.add("_se[" + c + "]");
                    }
                }
                bNames.addAll(names);
                bExprs.addAll(exprs);
                names = bNames;
                exprs = bExprs;
                if (!spec.useB || spec.useSe || !spec.exprs.isEmpty()) model = null;
            }
            String prefix = spec.jackknife ? "_jk_" : "_bs_";
            for (int i = 0; i < names.size(); i++) {
                if (names.get(i) == null) names.set(i, prefix + (i + 1));
            }
            observed = evalAll(exprs, base, ret);
            for (int i = 0; i < observed.length; i++) {
                if (Double.isNaN(observed[i])) {
                    context.error("statistic " + exprs.get(i)
                            + " evaluated to missing in full sample\nr(322);");
                    return;
                }
            }

            // ---- replications ----
            int n = base.getRowCount();
            List<int[]> clusters = clusterSeries == null ? null : clusterRows(base, spec.cluster);
            int nUnits = clusters == null ? n : clusters.size();
            int reps = spec.jackknife ? nUnits : spec.reps;
            Random rng = spec.seed != null ? new Random(spec.seed) : new Random();
            double[][] repValues = new double[reps][];
            StringBuilder dots = new StringBuilder();
            if (spec.dots) {
                context.log(String.format(Locale.US, "\n%s replications (%d)", method, reps));
                context.log("----+--- 1 ---+--- 2 ---+--- 3 ---+--- 4 ---+--- 5");
            }
            for (int r = 0; r < reps; r++) {
                int[] rows = spec.jackknife
                        ? leaveOut(n, clusters, r)
                        : resample(n, clusters, rng);
                DataFrame sample = subsetRows(base, rows);
                context.pushQuiet();
                try {
                    context.setActiveDataFrameQuiet(sample);
                    ret.clearE();
                    ret.clearR();
                    CommandDispatcher.execute(innerNoQual, context);
                } finally {
                    context.popQuiet();
                }
                repValues[r] = evalAll(exprs, sample, ret);
                boolean ok = true;
                for (double d : repValues[r]) if (Double.isNaN(d)) ok = false;
                if (spec.dots) {
                    dots.append(ok ? '.' : 'x');
                    if (dots.length() == 50 || r == reps - 1) {
                        context.log(String.format(Locale.US, "%-50s %5d", dots, r + 1));
                        dots.setLength(0);
                    }
                }
            }

            // ---- restore the full-sample estimation for postestimation ----
            context.pushQuiet();
            try {
                context.setActiveDataFrameQuiet(base);
                ret.clearE();
                ret.clearR();
                CommandDispatcher.execute(innerNoQual, context);
            } finally {
                context.popQuiet();
            }

            int good = Resampling.completeCount(repValues);
            double[][] v = spec.jackknife ? Resampling.jackknifeCov(repValues)
                    : Resampling.bootstrapCov(repValues);
            double[] se = new double[v.length];
            for (int i = 0; i < se.length; i++) se[i] = Math.sqrt(v[i][i]);
            if (good < reps) {
                context.log(String.format(Locale.US,
                        "Note: %d of %d replications could not be computed and were dropped.",
                        reps - good, reps));
            }
            if (good < 2) {
                context.error("insufficient replications to compute standard errors\nr(2000);");
                return;
            }
            double dfT = (spec.jackknife ? good : n) - 1.0;
            if (clusters != null && spec.jackknife) dfT = good - 1.0;

            String vceName = spec.jackknife ? "jackknife" : "bootstrap";
            StringBuilder out = new StringBuilder("\n");
            if (model != null) {
                RegressionResult rr = rebuild(model, v, !spec.jackknife, dfT);
                rr.putExtraLabel("vce", vceName);
                rr.putExtraLabel("prefix", vceName);
                rr.putExtraStat("N_reps", good);
                if (spec.cluster != null) {
                    rr.putExtraLabel("clustvar", spec.cluster);
                    rr.putExtraStat("N_clust", nUnits);
                }
                ModelFit f2 = context.getLastModelFit();
                if (f2 != null) {
                    f2.result = rr;
                    context.setLastRegressionResult(rr);
                }
                AdvancedCommands.storeEstimationResults(rr, context);
                out.append(RobustDescFormatter.headerLine(rr.getModelTitle() == null ? method + " results"
                        : rr.getModelTitle(), "Number of obs", String.valueOf(rr.getNObs())));
                out.append(RobustDescFormatter.headerLine("", "Replications", String.valueOf(good)));
                int k = rr.getIndepVarNames().size();
                if (spec.jackknife) {
                    out.append(RobustDescFormatter.headerLine("",
                            String.format(Locale.US, "F(%d, %.0f)", k, dfT), fmt2(rr.getFStat())));
                    out.append(RobustDescFormatter.headerLine("", "Prob > F", fmt4(rr.getProbF())));
                } else {
                    out.append(RobustDescFormatter.headerLine("",
                            String.format(Locale.US, "Wald chi2(%d)", k), fmt2(rr.getFStat() * k)));
                    out.append(RobustDescFormatter.headerLine("", "Prob > chi2", fmt4(rr.getProbF())));
                }
                if ("ols".equals(rr.getEstimatorKind()) || "regress".equals(rr.getEstimatorKind())) {
                    out.append(RobustDescFormatter.headerLine("", "R-squared", fmt4(rr.getR2())));
                    out.append(RobustDescFormatter.headerLine("", "Adj R-squared", fmt4(rr.getAdjR2())));
                    out.append(RobustDescFormatter.headerLine("", "Root MSE", fmt4(rr.getRootMse())));
                }
                if (spec.cluster != null) {
                    out.append(String.format(Locale.US, "%n%50s(Replications based on %d clusters in %s)%n",
                            "", nUnits, spec.cluster));
                }
                out.append('\n');
                out.append(RobustDescFormatter.coefTable(rr.getDepVarName(), method, !spec.jackknife,
                        dfT, names, rr.getCoefficients(), rr.getStdErrors(), spec.level));
            } else {
                out.append(RobustDescFormatter.headerLine(method + " results", "Number of obs",
                        String.valueOf(n)));
                out.append(RobustDescFormatter.headerLine("", "Replications", String.valueOf(good)));
                out.append('\n');
                out.append(String.format(Locale.US, "%13s  %s%n", "Command:", spec.innerCommand));
                for (int i = 0; i < names.size(); i++) {
                    out.append(String.format(Locale.US, "%13s  %s%n", names.get(i) + ":", exprs.get(i)));
                }
                out.append('\n');
                out.append(RobustDescFormatter.coefTable("", method, !spec.jackknife, dfT,
                        names, observed, se, spec.level));
                postGeneric(context, names, observed, v, n, good, vceName, spec, dfT);
            }
            context.log(out.toString());
        } finally {
            context.setActiveDataFrameQuiet(original);
        }
    }

    private static void postGeneric(ExecutionContext context, List<String> names, double[] b,
                                    double[][] v, int n, int good, String vceName, Spec spec, double dfT) {
        ReturnContext ret = context.getReturns();
        ret.clearE();
        ret.setE("N", n);
        ret.setE("N_reps", good);
        if (spec.jackknife) ret.setE("df_r", dfT);
        ret.setEMacro("cmd", vceName);
        ret.setEMacro("prefix", vceName);
        ret.setEMacro("vce", vceName);
        ret.setEMacro("command", spec.innerCommand);
        for (int i = 0; i < names.size(); i++) {
            String key = names.get(i).toLowerCase(Locale.US);
            ret.setE("b_" + key, b[i]);
            ret.setE("se_" + key, Math.sqrt(v[i][i]));
        }
        ret.setEMatrix("b", new double[][]{b.clone()});
        ret.setEMatrix("V", v);
        context.setLastModelFit(null);
    }

    private static String fmt2(double d) {
        return Double.isNaN(d) ? "." : String.format(Locale.US, "%.2f", d);
    }

    private static String fmt4(double d) {
        return Double.isNaN(d) ? "." : String.format(Locale.US, "%.4f", d);
    }

    private static double[] evalAll(List<String> exprs, DataFrame df, ReturnContext ret) {
        double[] out = new double[exprs.size()];
        for (int i = 0; i < out.length; i++) {
            try {
                out[i] = ExpressionEvaluator.evaluateScalar(exprs.get(i), df, ret);
            } catch (RuntimeException e) {
                out[i] = Double.NaN;
            }
        }
        return out;
    }

    private static List<int[]> clusterRows(DataFrame df, String var) {
        Series s = df.getColumn(var);
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 0; i < df.getRowCount(); i++) {
            groups.computeIfAbsent(key(s, i), k -> new ArrayList<>()).add(i);
        }
        List<int[]> out = new ArrayList<>();
        for (List<Integer> g : groups.values()) {
            int[] a = new int[g.size()];
            for (int i = 0; i < a.length; i++) a[i] = g.get(i);
            out.add(a);
        }
        return out;
    }

    private static int[] resample(int n, List<int[]> clusters, Random rng) {
        if (clusters == null) {
            int[] rows = new int[n];
            for (int i = 0; i < n; i++) rows[i] = rng.nextInt(n);
            return rows;
        }
        List<Integer> rows = new ArrayList<>();
        int g = clusters.size();
        for (int i = 0; i < g; i++) {
            for (int r : clusters.get(rng.nextInt(g))) rows.add(r);
        }
        int[] a = new int[rows.size()];
        for (int i = 0; i < a.length; i++) a[i] = rows.get(i);
        return a;
    }

    private static int[] leaveOut(int n, List<int[]> clusters, int unit) {
        boolean[] drop = new boolean[n];
        if (clusters == null) drop[unit] = true;
        else for (int r : clusters.get(unit)) drop[r] = true;
        List<Integer> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) if (!drop[i]) rows.add(i);
        int[] a = new int[rows.size()];
        for (int i = 0; i < a.length; i++) a[i] = rows.get(i);
        return a;
    }

    /** A new frame holding {@code rows} of {@code df}, in that order, duplicates allowed. */
    static DataFrame subsetRows(DataFrame df, int[] rows) {
        DataFrame out = new DataFrame("resample");
        for (Series s : df.getColumns()) {
            Series c;
            if (s.isNumeric()) {
                double[] d = new double[rows.length];
                for (int i = 0; i < rows.length; i++) d[i] = s.getDouble(rows[i]);
                c = new Series(s.getMeta(), d);
            } else {
                List<String> d = new ArrayList<>(rows.length);
                for (int row : rows) d.add(s.getString(row));
                c = new Series(s.getMeta(), d);
            }
            out.addColumn(c);
        }
        return out;
    }

    // =====================================================================
    // Parsing helpers
    // =====================================================================

    private static String firstWord(String s) {
        String t = s.trim();
        int sp = t.indexOf(' ');
        return sp < 0 ? t : t.substring(0, sp);
    }

    private static String stripWeights(String s) {
        return s.replaceAll("\\[[^\\]]*weight[^\\]]*\\]", " ").replaceAll("\\[\\s*[afip]w\\s*=[^\\]]*\\]", " ");
    }

    /** Removes the {@code if} and {@code in} qualifiers (the sample is already restricted). */
    static String stripQualifiers(String cmd) {
        int comma = topLevelComma(cmd);
        String main = comma >= 0 ? cmd.substring(0, comma) : cmd;
        String opts = comma >= 0 ? cmd.substring(comma) : "";
        main = main.replaceFirst("(?i)\\s+in\\s+-?\\d+(/-?\\d+|/l|/f)?\\b", " ");
        main = main.replaceFirst("(?i)\\s+if\\s+.*$", "");
        return (main.trim() + (opts.isEmpty() ? "" : " " + opts)).trim();
    }

    static int topLevelColon(String s) {
        int depth = 0;
        boolean quote = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') quote = !quote;
            if (quote) continue;
            if (c == '(' || c == '[') depth++;
            else if (c == ')' || c == ']') depth--;
            else if (c == ':' && depth == 0) return i;
        }
        return -1;
    }

    static int topLevelComma(String s) {
        int depth = 0;
        boolean quote = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') quote = !quote;
            if (quote) continue;
            if (c == '(' || c == '[') depth++;
            else if (c == ')' || c == ']') depth--;
            else if (c == ',' && depth == 0) return i;
        }
        return -1;
    }

    /** Splits on whitespace outside brackets; "a = b" is rejoined into one token. */
    static List<String> splitTopLevel(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        String norm = s.replaceAll("\\s*=\\s*", "=");
        for (int i = 0; i < norm.length(); i++) {
            char c = norm.charAt(i);
            if (c == '(' || c == '[') depth++;
            else if (c == ')' || c == ']') depth--;
            if (Character.isWhitespace(c) && depth == 0) {
                if (cur.length() > 0) out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** Parses "reps(50) seed(1) nodots" into lower-cased keys and raw values. */
    static void parseOptions(String s, Map<String, String> out) {
        for (String tok : splitTopLevel(s.replace(',', ' '))) {
            int p = tok.indexOf('(');
            if (p > 0 && tok.endsWith(")")) {
                out.put(tok.substring(0, p).toLowerCase(Locale.ROOT), tok.substring(p + 1, tok.length() - 1));
            } else {
                out.put(tok.toLowerCase(Locale.ROOT), "");
            }
        }
    }
}
