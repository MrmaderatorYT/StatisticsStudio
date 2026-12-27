package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.general;
import static com.ccs.statisticstudio.commands.CommandTools.paragraph;
import static com.ccs.statisticstudio.commands.CommandTools.table;

import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.Imputation;
import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.CommandParser;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.ui.AdvancedOutputFormatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code mi}: fills missing values several times, runs a model on every completed copy and
 * combines the results.
 *
 * <p>The data in memory keep their gaps. The imputed values live beside them, tied to rows by
 * the variable {@link #ID}, so sorting or dropping observations does not mix them up.
 */
public final class MiCommands {

    static final String ID = "_mi_id";
    private static final String SYNTAX = "syntax: mi impute chained [(regress|pmm|logit)] varlist [...] [= indepvars], add(#)\n"
            + "        mi impute regress|pmm|logit varname [indepvars], add(#)\n"
            + "        mi estimate: estimation_command\n"
            + "        mi describe | mi extract #, clear | mi unset\nr(198);";
    private static final int MAX_IMPUTATIONS = 200;
    private static final String LOST = "imputations not found: impute again with mi impute\nr(119);";

    private static final Map<ExecutionContext, State> STATES = new WeakHashMap<>();

    private MiCommands() {
    }

    /** The imputations of one dataset. */
    private static final class State {
        /** Value by variable, imputation and row number in {@link #ID}, NaN where nothing was imputed. */
        final Map<String, List<double[]>> values = new LinkedHashMap<>();
        final Map<String, Imputation.Method> methods = new LinkedHashMap<>();
        int count;
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        switch (cmd.getCommandName()) {
            case "mi":
                handleMi(cmd, context);
                return true;
            default:
                return false;
        }
    }

    private static void handleMi(ParsedCommand cmd, ExecutionContext context) {
        String rest = cmd.getRawCommand().replaceFirst("^\\S+\\s*", "").trim();
        Matcher word = Pattern.compile("^([A-Za-z]+)(.*)$", Pattern.DOTALL).matcher(rest);
        if (!word.matches()) throw new IllegalArgumentException(SYNTAX);
        String sub = word.group(1).toLowerCase(Locale.ROOT);
        String tail = word.group(2).trim();
        if (sub.length() >= 3 && "estimate".startsWith(sub)) {
            estimate(cmd, tail, context);
            return;
        }
        DataFrame df = GraphCommands.requireData(context);
        ParsedCommand inner = CommandParser.parse("mi_" + sub + " " + tail);
        switch (sub) {
            case "impute":
            case "imp":
                impute(inner, tail, df, context);
                return;
            case "set":
                // Stata asks for a storage style here. There is only one, so any is accepted.
                number(df);
                STATES.put(context, new State());
                context.setActiveDataFrame(df);
                context.log("(ready for imputation; the variable " + ID + " numbers the observations)");
                return;
            case "register":
            case "reg":
                register(inner, df, context);
                return;
            case "describe":
            case "des":
            case "d":
                describe(df, context);
                return;
            case "extract":
                extract(inner, df, context);
                return;
            case "unset":
                STATES.remove(context);
                if (df.hasColumn(ID)) df.dropColumn(ID);
                context.setActiveDataFrame(df);
                context.log("(imputations dropped; missing values are missing again)");
                return;
            default:
                throw new IllegalArgumentException(SYNTAX);
        }
    }

    private static void number(DataFrame df) {
        if (df.hasColumn(ID)) df.dropColumn(ID);
        double[] id = new double[df.getRowCount()];
        for (int i = 0; i < id.length; i++) id[i] = i;
        df.addColumn(new Series(new VariableMeta(ID, "Observation number for mi", ColumnType.NUMERIC), id));
    }

    private static State require(DataFrame df, ExecutionContext context) {
        State s = STATES.get(context);
        if (s == null || s.count == 0 || !df.hasColumn(ID)) throw new IllegalArgumentException(LOST);
        return s;
    }

    /** Stata's bookkeeping step. {@code mi impute} needs nothing from it, so names are only checked. */
    private static void register(ParsedCommand cmd, DataFrame df, ExecutionContext context) {
        List<String> args = new ArrayList<>(cmd.getVarList());
        String kind = args.isEmpty() ? "" : args.remove(0).toLowerCase(Locale.ROOT);
        if (!kind.matches("imp[a-z]*|reg[a-z]*|pas[a-z]*") || args.isEmpty()) {
            throw new IllegalArgumentException("syntax: mi register imputed varlist\nr(198);");
        }
        List<String> vars = CommandSupport.expandVarList(args, df);
        CommandSupport.requireVars(df, vars);
        if (!kind.startsWith("imp")) return;
        int missing = 0;
        for (String v : vars) {
            CommandSupport.requireNumeric(df, v);
            for (double x : GraphCommands.column(df, v)) if (Double.isNaN(x)) missing++;
        }
        context.log("(" + missing + " missing values in " + vars.size() + " variable" + (vars.size() == 1 ? "" : "s") + ")");
    }

    // ------------------------------------------------------------------ impute

    private static final class Wanted {
        final List<String> vars = new ArrayList<>();
        final List<Imputation.Method> methods = new ArrayList<>();
        List<String> predictors = new ArrayList<>();
    }

    private static Wanted wanted(ParsedCommand cmd, String text, DataFrame df) {
        int comma = GraphCommands.topLevelComma(text);
        String body = (comma < 0 ? text : text.substring(0, comma)).trim();
        String method = body.isEmpty() ? "" : body.split("\\s+")[0].toLowerCase(Locale.ROOT);
        body = body.substring(method.length()).trim();
        Wanted w = new Wanted();
        if (!method.equals("chained") && !method.equals("chain")) {
            Imputation.Method m = method(method);
            List<String> all = CommandSupport.expandVarList(Arrays.asList(body.replace('=', ' ').trim().split("\\s+")), df);
            if (body.isEmpty() || all.isEmpty()) throw new IllegalArgumentException(SYNTAX);
            w.vars.add(all.get(0));
            w.methods.add(m);
            w.predictors = new ArrayList<>(all.subList(1, all.size()));
            return w;
        }
        int equals = body.indexOf('=');
        String left = equals < 0 ? body : body.substring(0, equals).trim();
        String right = equals < 0 ? "" : body.substring(equals + 1).trim();
        if (left.isEmpty()) throw new IllegalArgumentException(SYNTAX);
        if (!right.isEmpty()) w.predictors = CommandSupport.expandVarList(Arrays.asList(right.split("\\s+")), df);
        Imputation.Method current = null;
        Matcher token = Pattern.compile("\\(([^)]*)\\)|([^\\s()]+)").matcher(left);
        while (token.find()) {
            if (token.group(1) != null) {
                current = method(token.group(1).split(",")[0].trim().toLowerCase(Locale.ROOT));
                continue;
            }
            for (String v : CommandSupport.expandVarList(Arrays.asList(token.group(2)), df)) {
                if (w.vars.contains(v)) throw new IllegalArgumentException(v + " is listed twice\nr(198);");
                w.vars.add(v);
                w.methods.add(current);
            }
        }
        return w;
    }

    private static Imputation.Method method(String name) {
        switch (name) {
            case "regress":
            case "reg":
                return Imputation.Method.REGRESS;
            case "pmm":
                return Imputation.Method.PMM;
            case "logit":
            case "logistic":
                return Imputation.Method.LOGIT;
            default:
                throw new IllegalArgumentException((name.isEmpty() ? "imputation method required"
                        : name + ": unknown imputation method") + "; use regress, pmm, logit or chained\nr(198);");
        }
    }

    private static void impute(ParsedCommand cmd, String text, DataFrame df, ExecutionContext context) {
        if (cmd.getIfCondition() != null || cmd.getInRange() != null) {
            throw new IllegalArgumentException("mi impute uses all observations; if and in are not allowed\nr(101);");
        }
        Wanted w = wanted(cmd, text, df);
        CommandSupport.requireVars(df, w.vars);
        State old = STATES.get(context);
        boolean known = old != null && old.count > 0 && df.hasColumn(ID);
        boolean replace = cmd.hasOption("replace");
        int add = CommandTools.bounded(cmd, "add", known && replace ? old.count : 20, 1, MAX_IMPUTATIONS);
        int burnIn = CommandTools.bounded(cmd, "burnin", 10, 1, 500);
        int neighbours = CommandTools.bounded(cmd, "knn", 5, 1, 100);
        String seedOption = cmd.getOptionValue("rseed") != null ? "rseed" : "seed";
        long seed = (long) CommandTools.number(cmd, seedOption, 12345);
        if (known && !replace && !old.values.keySet().equals(new java.util.LinkedHashSet<>(w.vars))) {
            throw new IllegalArgumentException("the data already hold " + old.count + " imputations of other variables ("
                    + String.join(" ", old.values.keySet()) + "); impute all variables together in one mi impute chained, "
                    + "or add the option replace\nr(198);");
        }
        boolean append = known && !replace;
        if (append && old.count + add > MAX_IMPUTATIONS) {
            throw new IllegalArgumentException("at most " + MAX_IMPUTATIONS + " imputations\nr(198);");
        }
        for (String v : w.predictors) {
            if (w.vars.contains(v)) throw new IllegalArgumentException(v + " cannot predict itself\nr(198);");
        }

        // Rows in which a predictor itself is missing have nothing to be predicted from.
        DesignMatrix dm = DesignMatrix.build(df, w.predictors, null);
        int[] rows = dm.getRowIndices();
        if (rows.length == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        List<Imputation.Target> targets = new ArrayList<>();
        int unreachable = 0;
        for (int t = 0; t < w.vars.size(); t++) {
            String name = w.vars.get(t);
            CommandSupport.requireNumeric(df, name);
            double[] all = GraphCommands.column(df, name);
            double[] v = new double[rows.length];
            for (int i = 0; i < v.length; i++) v[i] = all[rows[i]];
            int gone = 0;
            for (double x : all) if (Double.isNaN(x)) gone++;
            Imputation.Target target = new Imputation.Target(name, choose(name, w.methods.get(t), v), v);
            unreachable += gone - target.missingCount();
            targets.add(target);
        }
        Imputation engine = new Imputation(targets, dm.getColumns().toArray(new double[0][]), neighbours,
                append ? seed + 7919L * old.count : seed, () -> context.getInterrupt().check());
        List<double[][]> drawn = new ArrayList<>();
        for (int m = 0; m < add; m++) drawn.add(engine.draw(targets, burnIn));

        State state = append ? old : new State();
        if (!append) number(df);
        Series id = df.getColumn(ID);
        int size = 0;
        for (int i = 0; i < df.getRowCount(); i++) if (!Double.isNaN(id.getDouble(i))) size = Math.max(size, (int) id.getDouble(i) + 1);
        for (int t = 0; t < targets.size(); t++) {
            List<double[]> list = state.values.computeIfAbsent(w.vars.get(t), k -> new ArrayList<>());
            for (double[][] d : drawn) {
                double[] byId = new double[size];
                Arrays.fill(byId, Double.NaN);
                for (int i = 0; i < rows.length; i++) {
                    double at = id.getDouble(rows[i]);
                    if (!Double.isNaN(at)) byId[(int) at] = d[t][i];
                }
                list.add(byId);
            }
            state.methods.put(w.vars.get(t), targets.get(t).method);
        }
        state.count += add;
        STATES.put(context, state);
        context.setActiveDataFrame(df);

        StringBuilder sb = new StringBuilder("\nMultiple imputation").append(w.vars.size() > 1 ? " by chained equations" : "")
                .append("\n\n");
        sb.append(CommandTools.header(append ? "Added: " + add : "", "Imputations", String.valueOf(state.count)));
        sb.append(CommandTools.header(w.vars.size() > 1 ? "Burn-in: " + burnIn : "", "Number of obs",
                String.valueOf(rows.length))).append('\n');
        List<String[]> table = new ArrayList<>();
        for (Imputation.Target t : targets) {
            double[] sd = spread(state.values.get(t.name), id, GraphCommands.column(df, t.name));
            table.add(new String[]{CommandTools.clip(t.name, 16), t.method.name().toLowerCase(Locale.ROOT),
                    String.valueOf(rows.length - t.missingCount()), String.valueOf(t.missingCount()),
                    general(sd[0]), general(sd[1])});
        }
        sb.append(table(Arrays.asList("Variable", "Method", "Observed", "Imputed", "Observed mean", "Imputed mean"), table,
                true)).append('\n');
        if (unreachable > 0) {
            sb.append(paragraph(context, "Note: " + unreachable + " missing values stay missing, because a predictor to the "
                    + "right of = is missing in the same row. List such predictors on the left to impute them too."));
        }
        sb.append(paragraph(context, "The data keep their gaps. Next: mi estimate: and a model, for example mi estimate: "
                + "regress " + w.vars.get(0) + (w.predictors.isEmpty() ? " ..." : " " + w.predictors.get(0)) + "."));
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("M", state.count);
        ret.setR("M_add", add);
        ret.setR("N", rows.length);
    }

    /** Checks the method asked for, or takes the one that suits the values. */
    private static Imputation.Method choose(String name, Imputation.Method asked, double[] v) {
        TreeSet<Double> levels = new TreeSet<>();
        for (double x : v) if (!Double.isNaN(x) && levels.size() < 3) levels.add(x);
        if (levels.size() < 2) {
            throw new IllegalArgumentException(name + " has " + (levels.isEmpty() ? "no" : "only one")
                    + " observed value, so there is nothing to impute from\nr(2000);");
        }
        boolean yesNo = levels.size() == 2 && levels.contains(0.0) && levels.contains(1.0);
        if (asked == Imputation.Method.LOGIT && !yesNo) {
            throw new IllegalArgumentException(name + " must be 0 or 1 for logit; use pmm\nr(450);");
        }
        if (asked != null) return asked;
        return yesNo ? Imputation.Method.LOGIT : Imputation.Method.PMM;
    }

    /** Mean of the observed and of the imputed values. */
    private static double[] spread(List<double[]> imputed, Series id, double[] values) {
        double seen = 0;
        double filled = 0;
        long a = 0;
        long b = 0;
        for (int i = 0; i < values.length; i++) {
            if (!Double.isNaN(values[i])) {
                seen += values[i];
                a++;
                continue;
            }
            for (double[] m : imputed) {
                double x = at(m, id, i);
                if (Double.isNaN(x)) continue;
                filled += x;
                b++;
            }
        }
        return new double[]{seen / a, b == 0 ? Double.NaN : filled / b};
    }

    private static double at(double[] byId, Series id, int row) {
        double at = id.getDouble(row);
        return Double.isNaN(at) || at < 0 || at >= byId.length ? Double.NaN : byId[(int) at];
    }

    /** A copy of the data with the gaps filled from imputation {@code m}. */
    private static DataFrame completed(DataFrame df, State state, int m) {
        DataFrame copy = df.copy();
        Series id = df.getColumn(ID);
        for (Map.Entry<String, List<double[]>> e : state.values.entrySet()) {
            Series s = copy.getColumn(e.getKey());
            if (s == null) continue;
            double[] from = e.getValue().get(m);
            for (int i = 0; i < copy.getRowCount(); i++) {
                if (!Double.isNaN(s.getDouble(i))) continue;
                double v = at(from, id, i);
                if (!Double.isNaN(v)) s.setDouble(i, v);
            }
        }
        return copy;
    }

    // ------------------------------------------------------------------ describe, extract

    private static void describe(DataFrame df, ExecutionContext context) {
        State s = require(df, context);
        StringBuilder sb = new StringBuilder("\n").append(CommandTools.header("Multiple imputation", "Imputations",
                String.valueOf(s.count)));
        sb.append(CommandTools.header("", "Number of obs", String.valueOf(df.getRowCount()))).append('\n');
        List<String[]> rows = new ArrayList<>();
        for (Map.Entry<String, List<double[]>> e : s.values.entrySet()) {
            if (!df.hasColumn(e.getKey())) continue;
            double[] v = GraphCommands.column(df, e.getKey());
            int gone = 0;
            for (double x : v) if (Double.isNaN(x)) gone++;
            double[] means = spread(e.getValue(), df.getColumn(ID), v);
            rows.add(new String[]{CommandTools.clip(e.getKey(), 16), s.methods.get(e.getKey()).name().toLowerCase(Locale.ROOT),
                    String.valueOf(gone), general(means[0]), general(means[1])});
        }
        context.log(sb.append(table(Arrays.asList("Variable", "Method", "Missing", "Observed mean", "Imputed mean"), rows,
                true)).toString());
    }

    private static void extract(ParsedCommand cmd, DataFrame df, ExecutionContext context) {
        State s = require(df, context);
        int m;
        try {
            m = Integer.parseInt(String.join(" ", cmd.getVarList()).trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("syntax: mi extract #, clear\nr(198);");
        }
        if (m < 1 || m > s.count) {
            throw new IllegalArgumentException("there are imputations 1 to " + s.count + "\nr(198);");
        }
        if (!cmd.hasOption("clear")) {
            throw new IllegalArgumentException("the data in memory would be replaced by the completed copy; "
                    + "add the option clear\nr(4);");
        }
        DataFrame copy = completed(df, s, m - 1);
        copy.dropColumn(ID);
        STATES.remove(context);
        context.setActiveDataFrame(copy);
        context.log(paragraph(context, "(data replaced by imputation " + m + "; one completed copy on its own looks more "
                + "certain than it is, so take standard errors from mi estimate)"));
    }

    // ------------------------------------------------------------------ estimate

    /** Swallows what the model prints for each imputation and keeps its error. */
    private static final class Silent implements ExecutionContext.OutputListener {
        String error;

        @Override
        public void onOutput(String text, boolean isError) {
            if (isError && error == null) error = text;
        }

        @Override
        public void onGraphRequested(String type, String yVar, String xVar, double slope, double intercept) {
        }

        @Override
        public void onBrowseRequested() {
        }

        @Override
        public void onDatasetChanged(DataFrame df) {
        }

        @Override
        public void onClearConsole() {
        }

        @Override
        public void onProjectChanged(Project project) {
        }
    }

    private static void estimate(ParsedCommand cmd, String tail, ExecutionContext context) {
        int colon = colon(tail);
        if (colon < 0) {
            throw new IllegalArgumentException("syntax: mi estimate: estimation_command, for example "
                    + "mi estimate: regress y x\nr(198);");
        }
        String line = tail.substring(colon + 1).trim();
        if (cmd.getWeightClause() != null) throw new IllegalArgumentException("weights not allowed with mi estimate\nr(101);");
        DataFrame df = GraphCommands.requireData(context);
        State state = require(df, context);
        if (state.count < 2) throw new IllegalArgumentException("mi estimate needs at least 2 imputations\nr(2001);");
        ParsedCommand inner = CommandParser.parse(line);
        if (inner == null || inner.getCommandName().equals("mi")) throw new IllegalArgumentException(SYNTAX);

        List<double[]> estimates = new ArrayList<>();
        List<double[][]> covariances = new ArrayList<>();
        ModelFit fit = null;
        RegressionResult first = null;
        double dfComplete = Double.POSITIVE_INFINITY;
        int smallest = Integer.MAX_VALUE;
        int largest = 0;
        ExecutionContext.OutputListener listener = context.getOutputListener();
        LogWriter log = context.getLogWriter();
        ModelFit before = context.getLastModelFit();
        RegressionResult beforeResult = context.getLastRegressionResult();
        Silent silent = new Silent();
        String problem = null;
        try {
            context.setOutputListener(silent);
            context.setLogWriter(null);
            for (int m = 0; m < state.count && problem == null; m++) {
                context.getInterrupt().check();
                context.setLastModelFit(null);
                context.setActiveDataFrameQuiet(completed(df, state, m));
                CommandDispatcher.execute(line, context);
                fit = context.getLastModelFit();
                if (silent.error != null) {
                    problem = "in imputation " + (m + 1) + ": " + silent.error;
                } else if (fit == null) {
                    problem = inner.getCommandName() + " does not fit a model, so mi estimate cannot combine it\nr(198);";
                } else {
                    RegressionResult r = fit.result;
                    if (first == null) first = r;
                    if (r.getCoefficients().length != first.getCoefficients().length
                            || !r.getIndepVarNames().equals(first.getIndepVarNames())) {
                        problem = "the model has different terms in different imputations, perhaps because a category is "
                                + "missing in some\nr(459);";
                    }
                    estimates.add(r.getCoefficients());
                    covariances.add(r.getCovMatrix());
                    smallest = Math.min(smallest, r.getNObs());
                    largest = Math.max(largest, r.getNObs());
                    if (!r.isUseNormalInference() && r.getDfResidual() > 0) dfComplete = r.getDfResidual();
                }
            }
        } finally {
            context.setOutputListener(listener);
            context.setLogWriter(log);
            context.setActiveDataFrameQuiet(df);
            context.setCurrentCommand(cmd.getRawCommand());
            if (problem != null || fit == null) {
                context.setLastModelFit(before);
                context.setLastRegressionResult(beforeResult);
            }
        }
        if (problem != null) throw new IllegalArgumentException(problem);
        context.setCommandFailed(false);
        report(context, inner, state, fit, first, Imputation.pool(estimates, covariances, dfComplete),
                NonparamCommands.level(inner), smallest, largest);
    }

    private static int colon(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;
            else if (c == ':' && depth == 0) return i;
        }
        return -1;
    }

    private static void report(ExecutionContext context, ParsedCommand inner, State state, ModelFit fit, RegressionResult first,
                               Imputation.Pooled p, double level, int smallest, int largest) {
        int k = p.estimate.length;
        double[] t = new double[k];
        double[] pv = new double[k];
        double[] low = new double[k];
        double[] high = new double[k];
        double least = Double.POSITIVE_INFINITY;
        double most = 0;
        double lost = 0;
        double increase = 0;
        int counted = 0;
        for (int j = 0; j < k; j++) {
            boolean exact = p.df[j] > 1e7;
            t[j] = p.estimate[j] / p.stdError[j];
            pv[j] = exact ? LinAlg.normalTwoSidedPval(t[j]) : 2 * Distributions.ttail(p.df[j], Math.abs(t[j]));
            double q = exact ? LinAlg.normalInverseCdf(0.5 + level / 200)
                    : Distributions.invttail(p.df[j], 0.5 - level / 200);
            low[j] = p.estimate[j] - q * p.stdError[j];
            high[j] = p.estimate[j] + q * p.stdError[j];
            if (!(p.stdError[j] > 0)) continue;
            least = Math.min(least, p.df[j]);
            most = Math.max(most, p.df[j]);
            lost = Math.max(lost, p.lost[j]);
            increase += p.increase[j];
            counted++;
        }
        increase /= Math.max(1, counted);
        RegressionResult last = fit.result;
        double nan = Double.NaN;
        int dfModel = last.getDfModel();
        int dfResidual = (int) Math.max(1, Math.min(1e6, least));
        RegressionResult r = new RegressionResult(last.getDepVarName(), last.getIndepVarNames(), smallest, last.getKVars(),
                p.estimate, p.stdError, t, pv, low, high, p.covariance, 0, 0, 0, dfModel, dfResidual, smallest - 1, 0, 0,
                nan, nan, nan, nan, nan, last.isRobust());
        r.setModelTitle("Multiple-imputation estimates: " + inner.getCommandName());
        r.setEstimatorKind(last.getEstimatorKind());
        r.setUseNormalInference(false);
        r.setHasConstant(last.hasConstant());
        r.setLayout(last.getLayout());
        for (Map.Entry<String, String> e : last.getExtraLabels().entrySet()) r.putExtraLabel(e.getKey(), e.getValue());
        r.putExtraStat("level", level);
        r.putExtraStat("M_mi", state.count);
        r.putExtraStat("rvi_avg", increase);
        r.putExtraStat("fmi_max", lost);
        fit.result = r;
        context.setLastModelFit(fit);
        context.setLastRegressionResult(r);
        context.setLastMleFit(null);
        context.publishEstimation(r);
        AdvancedCommands.storeEstimationResults(r, context);
        PostEstimationCommands.rememberModel(context, fit);
        Finding f = Explain.last(context);
        f.with("imputations", state.count).with("lost", lost);

        StringBuilder sb = new StringBuilder("\n").append(CommandTools.header(r.getModelTitle(), "Imputations",
                String.valueOf(state.count)));
        sb.append(CommandTools.header("", "Number of obs", smallest == largest ? String.valueOf(smallest)
                : smallest + "-" + largest));
        sb.append(CommandTools.header("", "Average RVI", String.format(Locale.US, "%.4f", increase)));
        sb.append(CommandTools.header("DF: " + degrees(least) + " to " + degrees(most), "Largest FMI",
                String.format(Locale.US, "%.4f", lost))).append('\n');
        sb.append(AdvancedOutputFormatter.coefficientTable(r));
        sb.append(paragraph(context, "RVI: how much the missing values enlarge the variance. FMI: the share of information "
                + "lost with them."));
        // White, Royston and Wood: at least as many imputations as percent of information lost.
        if (state.count < 100 * lost) {
            sb.append(paragraph(context, "Note: with so much information missing, take at least " + (int) Math.ceil(100 * lost)
                    + " imputations: repeat mi impute with a larger add()."));
        }
        if (smallest != largest) {
            sb.append(paragraph(context, "Note: the sample differs between imputations, because a condition depends on "
                    + "imputed values."));
        }
        context.log(sb.toString());
    }

    private static String degrees(double df) {
        return df > 1e6 ? "infinite" : String.format(Locale.US, "%.1f", df);
    }
}
