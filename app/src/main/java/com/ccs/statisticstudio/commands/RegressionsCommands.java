package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.ExtendedRegressions;
import com.ccs.statisticstudio.engine.ExtendedRegressions.MultiFit;
import com.ccs.statisticstudio.engine.ExtendedRegressions.PanelFamily;
import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.PanelSettings;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.RegressionsFormatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Command layer for {@code qreg}, {@code heckman}, {@code cloglog}, {@code zip},
 * {@code zinb}, {@code xtlogit}, {@code xtprobit} and {@code xtpoisson}.
 */
public final class RegressionsCommands {

    /** Names that should receive an if/in/by-filtered dataset. */
    public static final List<String> SAMPLE_RESTRICTED = Arrays.asList(
            "qreg", "heckman", "cloglog", "zip", "zinb", "xtlogit", "xtprobit", "xtpoisson");

    private RegressionsCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        String name = cmd.getCommandName();
        if (!SAMPLE_RESTRICTED.contains(name)) return false;
        try {
            run(name, cmd, context);
        } catch (IllegalArgumentException | IllegalStateException e) {
            context.error(e.getMessage() != null ? e.getMessage() : e.toString());
        }
        return true;
    }

    private static void run(String name, ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            throw new IllegalStateException("no variables defined\nr(111);");
        }
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            throw new IllegalArgumentException("varlist required\nr(100);");
        }
        String dep = vars.get(0);
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));
        requireVars(df, dep, indep);

        MultiFit f;
        switch (name) {
            case "qreg": {
                double q = 0.5;
                String qs = cmd.getOptionValue("quantile");
                if (qs == null) qs = cmd.getOptionValue("q");
                if (qs != null) {
                    try {
                        q = Double.parseDouble(qs.trim());
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("quantile() invalid\nr(198);");
                    }
                    if (q >= 1 && q < 100) q /= 100.0;
                }
                f = ExtendedRegressions.qreg(df, dep, indep, q);
                break;
            }
            case "cloglog":
                f = ExtendedRegressions.cloglog(df, dep, indep);
                break;
            case "heckman": {
                String sel = cmd.getOptionValue("select");
                if (sel == null || sel.trim().isEmpty()) {
                    throw new IllegalArgumentException("select() required\nr(198);");
                }
                String selDep = null;
                String rhs = sel;
                int eq = sel.indexOf('=');
                if (eq >= 0) {
                    selDep = sel.substring(0, eq).trim();
                    rhs = sel.substring(eq + 1);
                }
                List<String> z = split(rhs);
                if (z.isEmpty()) throw new IllegalArgumentException("select(): varlist required\nr(100);");
                List<String> zCheck = new ArrayList<>(z);
                requireVars(df, selDep, zCheck);
                boolean two = cmd.hasOption("twostep") || cmd.hasOption("two");
                f = ExtendedRegressions.heckman(df, dep, indep, selDep, z, two);
                break;
            }
            case "zip":
            case "zinb": {
                String infl = cmd.getOptionValue("inflate");
                if (infl == null) throw new IllegalArgumentException("inflate() required\nr(198);");
                List<String> z = split(infl);
                boolean consOnly = z.size() == 1 && "_cons".equals(z.get(0));
                if (consOnly) z = new ArrayList<>();
                requireVars(df, null, z);
                f = ExtendedRegressions.zeroInflated(df, dep, indep, z, "zinb".equals(name));
                break;
            }
            default: {
                PanelSettings ps = context.getPanelSettings();
                String ivar = cmd.getOptionValue("i");
                String panelVar = ivar != null ? ivar.trim() : (ps != null ? ps.getPanelVar() : null);
                if (panelVar == null) throw new IllegalStateException("panel variable not set; use xtset varname ...\nr(459);");
                if (!df.hasColumn(panelVar)) throw new IllegalArgumentException("variable " + panelVar + " not found\nr(111);");
                PanelFamily fam = "xtlogit".equals(name) ? PanelFamily.LOGIT
                        : "xtprobit".equals(name) ? PanelFamily.PROBIT : PanelFamily.POISSON;
                if (cmd.hasOption("pa")) throw new IllegalArgumentException("option pa not supported\nr(198);");
                if (cmd.hasOption("fe")) {
                    f = ExtendedRegressions.xtFixed(df, dep, indep, panelVar, fam);
                } else {
                    int pts = 12;
                    String ip = cmd.getOptionValue("intpoints");
                    if (ip != null) {
                        try {
                            pts = Integer.parseInt(ip.trim());
                        } catch (NumberFormatException e) {
                            throw new IllegalArgumentException("intpoints() invalid\nr(198);");
                        }
                        if (pts < 2 || pts > 195) throw new IllegalArgumentException("intpoints() must be between 2 and 195\nr(198);");
                    } else {
                        // Non-adaptive quadrature: use more points than Stata's adaptive default.
                        pts = 32;
                    }
                    f = ExtendedRegressions.xtRandom(df, dep, indep, panelVar, fam, pts, cmd.hasOption("normal"));
                }
                break;
            }
        }
        publish(f, indep, cmd, context);
        context.log(RegressionsFormatter.format(f));
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        for (String t : s.trim().split("\\s+")) if (!t.isEmpty()) out.add(t);
        return out;
    }

    private static void requireVars(DataFrame df, String dep, List<String> indep) {
        if (dep != null) CommandSupport.requireNumeric(df, dep);
        for (String v : indep) {
            if (DesignMatrix.isFactorNotation(v)) continue;
            CommandSupport.requireNumeric(df, v);
        }
    }

    /** Builds the main-equation RegressionResult, records it for predict, and fills e(). */
    private static void publish(MultiFit f, List<String> terms, ParsedCommand cmd, ExecutionContext context) {
        int p = f.mainCount;
        double[] b = Arrays.copyOf(f.b, p);
        double[][] v = new double[p][p];
        for (int i = 0; i < p; i++) v[i] = Arrays.copyOf(f.V[i], p);
        double[] se = new double[p], z = new double[p], pv = new double[p], lo = new double[p], hi = new double[p];
        for (int j = 0; j < p; j++) {
            se[j] = f.se(j);
            z[j] = se[j] > 0 ? b[j] / se[j] : 0;
            pv[j] = LinAlg.normalTwoSidedPval(z[j]);
            lo[j] = b[j] - 1.96 * se[j];
            hi[j] = b[j] + 1.96 * se[j];
        }
        int k = f.mainColumns.size();
        double chi2 = f.stats.containsKey("chi2") ? f.stats.get("chi2") : 0;
        double r2p = f.stats.containsKey("r2_p") ? f.stats.get("r2_p") : 0;
        RegressionResult r = new RegressionResult(f.depVar, new ArrayList<>(f.mainColumns), f.n, k,
                b, se, z, pv, lo, hi, v, 0, 0, 0, k, f.n - p, f.n - 1, 0, 0,
                chi2, 0, r2p, r2p, 0, false);
        r.setModelTitle(f.title);
        r.setEstimatorKind(f.kind);
        r.setUseNormalInference(!f.tStats);
        r.setHasConstant(f.mainHasCons);
        if (!Double.isNaN(f.ll)) r.putExtraStat("ll", f.ll);
        for (Map.Entry<String, Double> e : f.stats.entrySet()) {
            if (e.getValue() != null && !e.getValue().isNaN()) r.putExtraStat(e.getKey(), e.getValue());
        }
        r.putExtraStat("k", f.b.length);
        r.putExtraLabel("cmdline", cmd.getRawCommand());
        if ("heckman".equals(f.kind) && (cmd.hasOption("twostep") || cmd.hasOption("two"))) {
            r.putExtraLabel("vce", "conventional");
        }

        ModelFit record = PostEstimationCommands.record(context, f.kind, f.depVar, terms, r);
        if (f.stats.containsKey("alpha")) record.alpha = f.stats.get("alpha");
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(r, context);

        // Full multi-equation vector.
        ReturnContext ret = context.getReturns();
        ret.setEMatrix("b", new double[][]{f.b.clone()});
        ret.setEMatrix("V", f.V);
        StringBuilder names = new StringBuilder();
        for (int j = 0; j < f.b.length; j++) {
            String eq = f.eq.get(j);
            String lab = f.labels.get(j);
            String full = eq.isEmpty() ? lab : eq + ":" + lab;
            if (j > 0) names.append(' ');
            names.append(full);
            if (!eq.isEmpty() && j >= p) {
                ret.setE("b_" + full.toLowerCase(Locale.US), f.b[j]);
                ret.setE("se_" + full.toLowerCase(Locale.US), f.se(j));
            } else if (eq.isEmpty() && lab.startsWith("/")) {
                ret.setE("b_" + lab.substring(1).toLowerCase(Locale.US), f.b[j]);
                ret.setE("se_" + lab.substring(1).toLowerCase(Locale.US), f.se(j));
            }
        }
        ret.setEMacro("coefnames", names.toString());
        ret.setEMacro("cmd", f.kind);
        if ("zip".equals(f.kind) || "zinb".equals(f.kind)) ret.setEMacro("inflate", "logit");
    }
}
