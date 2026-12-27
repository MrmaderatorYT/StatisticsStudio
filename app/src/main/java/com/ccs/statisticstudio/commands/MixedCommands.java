package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.paragraph;

import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.engine.MixedModel;
import com.ccs.statisticstudio.engine.MixedModel.Covariance;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.CommandParser;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.AdvancedOutputFormatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * {@code mixed}: a linear model for observations that come in groups, such as pupils in
 * classes or repeated measurements of a person.
 */
public final class MixedCommands {

    private static final String SYNTAX = "syntax: mixed depvar [indepvars] [if] [in] || groupvar: [varlist] "
            + "[, covariance(independent|unstructured|identity)] [|| groupvar: ...] [, reml mle]\nr(198);";
    private static final int MAX_EFFECTS = 5;
    private static final String CONSTANT = "_cons";
    private static final String SEPARATOR = "\u0001";
    private static final String LINE =
            "------------------------------------------------------------------------------\n";

    private static final Map<ExecutionContext, Last> LAST = new WeakHashMap<>();

    private MixedCommands() {
    }

    /** One {@code || group: varlist} part of the command. */
    private static final class Part {
        String group;
        final List<String> names = new ArrayList<>();
        Covariance covariance = Covariance.INDEPENDENT;
        final Map<String, Integer> ids = new HashMap<>();
    }

    /** The last fit, kept for {@code predict} and {@code estat icc}. */
    private static final class Last {
        ModelFit record;
        MixedModel model;
        List<Part> parts;
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "mixed":
                handleMixed(cmd, context);
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ syntax

    private static List<Part> parts(ParsedCommand cmd, DataFrame df) {
        List<Part> parts = new ArrayList<>();
        String text = cmd.getOptionValue(CommandParser.RANDOM_PART);
        if (text == null) {
            throw new IllegalArgumentException("mixed needs a grouping variable after ||, for example "
                    + "mixed score hours || class:\nWithout groups use regress.\nr(198);");
        }
        for (String part : text.split("\\|\\|")) {
            int colon = part.indexOf(':');
            if (colon < 0) throw new IllegalArgumentException(SYNTAX);
            Part p = new Part();
            String group = part.substring(0, colon).trim();
            if (group.equals("_all")) {
                throw new IllegalArgumentException("crossed effects (_all: R.varname) are not supported\nr(198);");
            }
            List<String> found = CommandSupport.expandVarList(Arrays.asList(group), df);
            CommandSupport.requireVars(df, found);
            if (found.size() != 1) throw new IllegalArgumentException(SYNTAX);
            p.group = found.get(0);
            String rest = part.substring(colon + 1);
            int comma = GraphCommands.topLevelComma(rest);
            String options = comma < 0 ? "" : rest.substring(comma + 1).trim().toLowerCase(Locale.ROOT);
            String vars = (comma < 0 ? rest : rest.substring(0, comma)).trim();
            if (!vars.isEmpty()) {
                List<String> names = CommandSupport.expandVarList(Arrays.asList(vars.split("\\s+")), df);
                for (String v : names) {
                    if (DesignMatrix.isFactorNotation(v)) {
                        throw new IllegalArgumentException("factor variables are not allowed among random effects\nr(198);");
                    }
                    CommandSupport.requireNumeric(df, v);
                    if (!p.names.contains(v)) p.names.add(v);
                }
            }
            boolean constant = true;
            for (String o : options.isEmpty() ? new String[0] : options.split("[\\s,]+")) {
                if (o.length() >= 6 && "noconstant".startsWith(o)) {
                    constant = false;
                } else if (o.matches("cov[a-z]*\\([a-z]+\\)") && "covariance".startsWith(o.substring(0, o.indexOf('(')))) {
                    p.covariance = covariance(o.substring(o.indexOf('(') + 1, o.length() - 1));
                } else {
                    throw new IllegalArgumentException("option " + o + " not allowed\nr(198);");
                }
            }
            if (constant) p.names.add(CONSTANT);
            if (p.names.isEmpty()) throw new IllegalArgumentException(p.group + ": has no random effects\nr(198);");
            if (p.names.size() > MAX_EFFECTS) {
                throw new IllegalArgumentException("too many random effects for " + p.group + ", at most " + MAX_EFFECTS
                        + "\nr(103);");
            }
            parts.add(p);
        }
        return parts;
    }

    private static Covariance covariance(String name) {
        for (Covariance c : Covariance.values()) {
            if (name.length() >= 2 && c.name().toLowerCase(Locale.ROOT).startsWith(name)) return c;
        }
        throw new IllegalArgumentException("covariance(" + name
                + ") invalid; use independent, unstructured or identity\nr(198);");
    }

    // ------------------------------------------------------------------ fit

    private static void handleMixed(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        if (cmd.getVarList().isEmpty()) throw new IllegalArgumentException(SYNTAX);
        if (cmd.getWeightClause() != null) throw new IllegalArgumentException("weights not allowed\nr(101);");
        List<Part> parts = parts(cmd, df);
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        String depVar = vars.get(0);
        CommandSupport.requireNumeric(df, depVar);
        List<String> terms = new ArrayList<>(vars.subList(1, vars.size()));
        boolean reml = cmd.hasOption("reml");
        List<String> extra = new ArrayList<>();
        for (Part part : parts) {
            extra.add(part.group);
            for (String v : part.names) if (!v.equals(CONSTANT)) extra.add(v);
        }
        DesignMatrix dm = DesignMatrix.build(df, terms, depVar, extra, CommandTools.mask(cmd, df, context));
        int[] rows = dm.getRowIndices();
        int n = rows.length;
        if (n == 0) throw new IllegalArgumentException("no observations\nr(2000);");

        List<MixedModel.Level> levels = new ArrayList<>();
        List<int[]> sizes = new ArrayList<>();
        for (int l = 0; l < parts.size(); l++) {
            Part part = parts.get(l);
            int[] id = new int[n];
            for (int i = 0; i < n; i++) {
                String key = key(df, parts, l, rows[i]);
                Integer known = part.ids.get(key);
                if (known == null) part.ids.put(key, known = part.ids.size());
                id[i] = known;
            }
            int groups = part.ids.size();
            if (groups < 2) {
                throw new IllegalArgumentException(part.group + " has one group in the sample; at least 2 are needed\nr(2000);");
            }
            int[] size = new int[groups];
            for (int g : id) size[g]++;
            boolean single = true;
            for (int s : size) single &= s == 1;
            if (single) {
                throw new IllegalArgumentException("every group of " + part.group + " has one observation, so its effect "
                        + "cannot be told from the residual\nr(459);");
            }
            sizes.add(size);
            double[][] z = new double[part.names.size()][n];
            for (int j = 0; j < z.length; j++) {
                if (part.names.get(j).equals(CONSTANT)) {
                    Arrays.fill(z[j], 1);
                } else {
                    Series s = df.getColumn(part.names.get(j));
                    for (int i = 0; i < n; i++) z[j][i] = s.getDouble(rows[i]);
                }
            }
            levels.add(new MixedModel.Level(id, groups, z, part.covariance));
        }
        int p = dm.getColumns().size();
        double[][] x = new double[p + 1][];
        for (int j = 0; j < p; j++) x[j] = dm.getColumns().get(j);
        x[p] = new double[n];
        Arrays.fill(x[p], 1);
        double[] y = new double[n];
        for (int i = 0; i < n; i++) y[i] = df.getColumn(depVar).getDouble(rows[i]);
        MixedModel m = MixedModel.fit(y, x, levels, reml, () -> context.getInterrupt().check());

        RegressionResult r = result(cmd, dm, depVar, m, n, p, reml);
        r.putExtraStat("n_groups", parts.get(0).ids.size());
        ModelFit record = PostEstimationCommands.record(context, "mixed", depVar, terms, r);
        Last last = new Last();
        last.record = record;
        last.model = m;
        last.parts = parts;
        LAST.put(context, last);
        AdvancedCommands.storeEstimationResults(r, context);
        context.log(print(context, last, r, sizes, reml, NonparamCommands.level(cmd)));
        remember(context, last);
    }

    /** Names a group together with the groups that contain it, so class 1 of two schools stays two. */
    private static String key(DataFrame df, List<Part> parts, int level, int row) {
        StringBuilder sb = new StringBuilder();
        for (int l = 0; l <= level; l++) {
            Series s = df.getColumn(parts.get(l).group);
            if (s == null) return null;
            sb.append(s.isNumeric() ? String.valueOf(s.getDouble(row)) : s.getString(row)).append(SEPARATOR);
        }
        return sb.toString();
    }

    private static RegressionResult result(ParsedCommand cmd, DesignMatrix dm, String depVar, MixedModel m, int n, int p,
                                           boolean reml) {
        double level = NonparamCommands.level(cmd);
        double z = LinAlg.normalInverseCdf(0.5 + level / 200);
        int k = p + 1;
        double[] se = new double[k];
        double[] stat = new double[k];
        double[] pv = new double[k];
        double[] low = new double[k];
        double[] high = new double[k];
        for (int j = 0; j < k; j++) {
            se[j] = Math.sqrt(m.betaCovariance[j][j]);
            stat[j] = m.beta[j] / se[j];
            pv[j] = LinAlg.normalTwoSidedPval(stat[j]);
            low[j] = m.beta[j] - z * se[j];
            high[j] = m.beta[j] + z * se[j];
        }
        int df = 0;
        for (int j = 0; j < p; j++) if (!m.omitted[j]) df++;
        double chi2 = Double.NaN;
        if (df > 0) {
            double[][] v = new double[df][df];
            double[] b = new double[df];
            int a = 0;
            for (int i = 0; i < p; i++) {
                if (m.omitted[i]) continue;
                b[a] = m.beta[i];
                int c = 0;
                for (int j = 0; j < p; j++) if (!m.omitted[j]) v[a][c++] = m.betaCovariance[i][j];
                a++;
            }
            chi2 = LinAlg.quadraticForm(b, LinAlg.invert(v));
        }
        double nan = Double.NaN;
        RegressionResult r = new RegressionResult(depVar, dm.getColumnNames(), n, k, m.beta, se, stat, pv, low, high,
                m.betaCovariance, 0, 0, 0, df, n - df - 1, n - 1, 0, m.sigma2, nan, nan, nan, nan,
                Math.sqrt(m.sigma2), false);
        r.setModelTitle(reml ? "Mixed-effects REML regression" : "Mixed-effects ML regression");
        r.setEstimatorKind("mixed");
        r.setUseNormalInference(true);
        r.setHasConstant(true);
        r.setLayout(dm.getLayout());
        r.putExtraStat("level", level);
        r.putExtraStat("ll", m.logLik);
        r.putExtraStat("ll_c", m.logLikLinear);
        if (df > 0) {
            r.putExtraStat("chi2", chi2);
            r.putExtraStat("chi2_p", Distributions.chi2tail(df, chi2));
        }
        r.putExtraStat("chi2_df", df);
        r.putExtraStat("var_e", m.sigma2);
        return r;
    }

    // ------------------------------------------------------------------ output

    private static String print(ExecutionContext context, Last last, RegressionResult r, List<int[]> sizes, boolean reml,
                                double level) {
        MixedModel m = last.model;
        StringBuilder sb = new StringBuilder();
        for (int j = 0; j < m.omitted.length - 1; j++) {
            if (m.omitted[j]) {
                sb.append("note: ").append(r.getIndepVarNames().get(j)).append(" omitted because of collinearity\n");
            }
        }
        sb.append('\n').append(header(r.getModelTitle(), "Number of obs", String.valueOf(r.getNObs())));
        for (int l = 0; l < sizes.size(); l++) {
            int[] size = sizes.get(l);
            int min = Integer.MAX_VALUE;
            int max = 0;
            for (int s : size) {
                min = Math.min(min, s);
                max = Math.max(max, s);
            }
            sb.append(header("Group variable: " + last.parts.get(l).group, "Number of groups", String.valueOf(size.length)));
            sb.append(header("", "Obs per group", String.format(Locale.US, "%d / %.1f / %d", min,
                    (double) r.getNObs() / size.length, max)));
        }
        double chi2 = r.getExtraStat("chi2", Double.NaN);
        int df = (int) r.getExtraStat("chi2_df", 0);
        sb.append(header(String.format(Locale.US, reml ? "Log restricted-likelihood = %.4f" : "Log likelihood = %.4f",
                m.logLik), "Wald chi2(" + df + ")", df == 0 ? "." : String.format(Locale.US, "%.2f", chi2)));
        sb.append(header("", "Prob > chi2",
                df == 0 ? "." : String.format(Locale.US, "%.4f", r.getExtraStat("chi2_p", 1)))).append('\n');
        sb.append(AdvancedOutputFormatter.coefficientTable(r)).append('\n');

        double z = LinAlg.normalInverseCdf(0.5 + level / 200);
        sb.append(String.format(Locale.US, "  %-26s | %11s  %10s   [%s%% conf. interval]%n", "Random-effects parameters",
                "Estimate", "Std. err.", CommandTools.general(level)));
        sb.append(LINE);
        int parameters = 0;
        for (int l = 0; l < last.parts.size(); l++) {
            Part part = last.parts.get(l);
            int q = part.names.size();
            Covariance shape = q == 1 ? Covariance.IDENTITY : part.covariance;
            sb.append(CommandTools.clip(part.group, 20)).append(": ")
                    .append(shape.name().charAt(0)).append(shape.name().substring(1).toLowerCase(Locale.ROOT)).append('\n');
            if (shape == Covariance.IDENTITY) {
                parameters++;
                sb.append(variance("var(" + String.join(" ", part.names) + ")", m.g[l][0][0], m.gStdError[l][0][0], z));
            } else {
                for (int i = 0; i < q; i++) {
                    parameters++;
                    sb.append(variance("var(" + part.names.get(i) + ")", m.g[l][i][i], m.gStdError[l][i][i], z));
                }
                if (shape == Covariance.UNSTRUCTURED) {
                    for (int i = 0; i < q; i++) {
                        for (int j = i + 1; j < q; j++) {
                            parameters++;
                            double c = m.g[l][i][j];
                            double se = m.gStdError[l][i][j];
                            sb.append(row("cov(" + part.names.get(i) + "," + part.names.get(j) + ")", c, se, c - z * se,
                                    c + z * se));
                        }
                    }
                }
            }
        }
        sb.append(variance("var(Residual)", m.sigma2, m.sigma2StdError, z)).append(LINE);
        double lr = Math.max(0, 2 * (m.logLik - m.logLikLinear));
        // A single variance sits on its boundary under the null, which halves the p-value.
        double plr = parameters == 1 ? (lr < 1e-9 ? 1 : Distributions.chi2tail(1, lr) / 2)
                : Distributions.chi2tail(parameters, lr);
        sb.append(String.format(Locale.US, "LR test vs. linear model: %s(%s) = %.2f   Prob > chi2 = %.4f%n",
                parameters == 1 ? "chibar2" : "chi2", parameters == 1 ? "01" : String.valueOf(parameters), lr, plr));
        if (parameters > 1) sb.append("Note: this LR test is conservative.\n");
        boolean zero = false;
        for (double[][] errors : m.gStdError) for (int i = 0; i < errors.length; i++) zero |= Double.isNaN(errors[i][i]);
        if (zero) {
            sb.append(paragraph(context, "Note: a variance is estimated at or next to zero, or two effects are perfectly "
                    + "correlated. The data do not support that many random effects."));
        }
        if (!m.converged) sb.append("convergence not achieved\n");
        ReturnContext ret = context.getReturns();
        ret.setE("chi2_c", lr);
        ret.setE("p_c", plr);
        ret.setE("k_r", parameters + 1);
        ret.setEMacro("ivars", groupNames(last.parts));
        r.putExtraStat("k_extra", parameters + 1);
        return sb.toString();
    }

    private static String groupNames(List<Part> parts) {
        StringBuilder sb = new StringBuilder();
        for (Part p : parts) sb.append(sb.length() > 0 ? " " : "").append(p.group);
        return sb.toString();
    }

    private static String header(String left, String name, String value) {
        return String.format(Locale.US, "%-44s%-17s = %14s%n", left, name, value);
    }

    private static String variance(String name, double v, double se, double z) {
        // On the log scale, so that the interval stays above zero.
        double half = z * se / v;
        return row(name, v, se, v * Math.exp(-half), v * Math.exp(half));
    }

    private static String row(String name, double v, double se, double low, double high) {
        return String.format(Locale.US, "  %26s | %11s  %10s  %11s %11s%n", CommandTools.clip(name, 26), number(v),
                number(se), number(low), number(high));
    }

    private static String number(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return ".";
        double a = Math.abs(v);
        return a != 0 && (a < 1e-4 || a >= 1e7) ? String.format(Locale.US, "%.3e", v) : String.format(Locale.US, "%.5f", v);
    }

    /** Adds to the finding what only a mixed model can tell. */
    private static void remember(ExecutionContext context, Last last) {
        Finding f = Explain.last(context);
        if (f == null || f.kind != Finding.Kind.MODEL) return;
        f.with("group", last.parts.get(0).group).with("groupCount", last.parts.get(0).ids.size());
        double[] icc = shares(last);
        if (icc != null) f.with("icc", icc[icc.length - 1]).with("groupNames", groupNames(last.parts));
        else f.with("slopes", 1);
    }

    /** Intraclass correlations from the outermost level in; null when slopes vary, for then there is no single one. */
    private static double[] shares(Last last) {
        double total = last.model.sigma2;
        for (int l = 0; l < last.parts.size(); l++) {
            List<String> names = last.parts.get(l).names;
            if (names.size() != 1 || !names.get(0).equals(CONSTANT)) return null;
            total += last.model.g[l][0][0];
        }
        double[] out = new double[last.parts.size()];
        double sum = 0;
        for (int l = 0; l < out.length; l++) {
            sum += last.model.g[l][0][0];
            out[l] = sum / total;
        }
        return out;
    }

    // ------------------------------------------------------------------ after the fit

    private static Last current(ExecutionContext context) {
        Last last = LAST.get(context);
        return last == null || last.record != context.getLastModelFit() ? null : last;
    }

    /** {@code estat icc}. */
    static void icc(ExecutionContext context) {
        Last last = current(context);
        if (last == null) throw new IllegalArgumentException("estat icc needs the results of mixed\nr(301);");
        double[] share = shares(last);
        if (share == null) {
            throw new IllegalArgumentException("with random slopes the intraclass correlation depends on their variables, "
                    + "so there is no single number\nr(498);");
        }
        StringBuilder sb = new StringBuilder("\nIntraclass correlation\n\n");
        List<String[]> rows = new ArrayList<>();
        ReturnContext ret = context.getReturns();
        ret.clearR();
        for (int l = 0; l < share.length; l++) {
            StringBuilder name = new StringBuilder(last.parts.get(l).group);
            for (int o = l - 1; o >= 0; o--) name.append(" in ").append(last.parts.get(o).group);
            rows.add(new String[]{CommandTools.clip(name.toString(), 30), String.format(Locale.US, "%.4f", share[l])});
            ret.setR("icc" + (l + 1), share[l]);
        }
        sb.append(CommandTools.table(Arrays.asList("Level", "ICC"), rows, true)).append('\n');
        sb.append(paragraph(context, "How alike two observations of the same group are once the predictors are allowed "
                + "for: 0 means no more than any two, 1 means the same."));
        context.log(sb.toString());
    }

    /** {@code predict} with an option only mixed models have; false leaves it to the common code. */
    static boolean predict(ParsedCommand cmd, ExecutionContext context) {
        Last last = current(context);
        if (last == null) return false;
        boolean effects = cmd.hasOption("reffects");
        boolean fitted = cmd.hasOption("fitted");
        boolean residuals = cmd.hasOption("residuals") || cmd.hasOption("resid") || cmd.hasOption("r");
        if (!effects && !fitted && !residuals) return false;
        DataFrame df = GraphCommands.requireData(context);
        int n = df.getRowCount();
        boolean[] mask = CommandTools.mask(cmd, df, context);
        List<String> names = new ArrayList<>(cmd.getVarList());
        if (names.isEmpty()) throw new IllegalArgumentException("syntax: predict newvar [, xb fitted residuals reffects]\nr(198);");

        double[][][] value = new double[last.parts.size()][][];
        for (int l = 0; l < value.length; l++) {
            Part part = last.parts.get(l);
            value[l] = new double[part.names.size()][n];
            for (int i = 0; i < n; i++) {
                String key = mask[i] ? key(df, last.parts, l, i) : null;
                Integer g = key == null ? null : part.ids.get(key);
                for (int j = 0; j < value[l].length; j++) {
                    value[l][j][i] = g == null ? StatMissingValue.SYSTEM : last.model.effects[l][g][j];
                }
            }
        }
        if (effects) {
            List<double[]> columns = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (int l = 0; l < value.length; l++) {
                for (int j = 0; j < value[l].length; j++) {
                    columns.add(value[l][j]);
                    labels.add("Random effect of " + last.parts.get(l).group + ": " + last.parts.get(l).names.get(j));
                }
            }
            if (names.size() == 1 && names.get(0).endsWith("*")) {
                String stub = names.remove(0).replace("*", "");
                for (int k = 1; k <= columns.size(); k++) names.add(stub + k);
            }
            if (names.size() != columns.size()) {
                throw new IllegalArgumentException("the model has " + columns.size() + " random effects: give that many "
                        + "names, or a stub such as u*\nr(198);");
            }
            for (String name : names) check(df, name);
            for (int k = 0; k < names.size(); k++) add(df, names.get(k), labels.get(k), columns.get(k));
        } else {
            if (names.size() != 1) throw new IllegalArgumentException("one new variable expected\nr(198);");
            check(df, names.get(0));
            double[] out = com.ccs.statisticstudio.engine.Postestimation.predict(last.record, df,
                    com.ccs.statisticstudio.engine.Postestimation.Statistic.XB, Double.NaN);
            Series y = df.getColumn(last.record.depVar);
            for (int i = 0; i < n; i++) {
                for (int l = 0; l < value.length; l++) {
                    for (int j = 0; j < value[l].length; j++) {
                        String name = last.parts.get(l).names.get(j);
                        double z = name.equals(CONSTANT) ? 1 : df.getColumn(name) == null ? Double.NaN
                                : df.getColumn(name).getDouble(i);
                        out[i] += value[l][j][i] * z;
                    }
                }
                if (residuals) out[i] = y == null ? Double.NaN : y.getDouble(i) - out[i];
                if (Double.isNaN(out[i])) out[i] = StatMissingValue.SYSTEM;
            }
            add(df, names.get(0), residuals ? "Residuals" : "Fitted values: xb + random effects", out);
        }
        context.setActiveDataFrame(df);
        int missing = 0;
        for (double v : df.getColumn(names.get(0)).getRawDoubleArray()) if (Double.isNaN(v)) missing++;
        if (missing > 0) {
            context.log("(" + missing + " missing value" + (missing == 1 ? "" : "s") + " generated)\n");
        }
        return true;
    }

    private static void check(DataFrame df, String name) {
        CommandTools.checkName(name);
        if (df.hasColumn(name)) throw new IllegalArgumentException("variable " + name + " already defined\nr(110);");
    }

    private static void add(DataFrame df, String name, String label, double[] values) {
        df.addColumn(new Series(new VariableMeta(name, label, ColumnType.NUMERIC), values));
    }
}
