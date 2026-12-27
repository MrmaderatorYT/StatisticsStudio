package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.bounded;
import static com.ccs.statisticstudio.commands.CommandTools.checkName;
import static com.ccs.statisticstudio.commands.CommandTools.clip;
import static com.ccs.statisticstudio.commands.CommandTools.general;
import static com.ccs.statisticstudio.commands.CommandTools.header;
import static com.ccs.statisticstudio.commands.CommandTools.mask;
import static com.ccs.statisticstudio.commands.CommandTools.newVariable;
import static com.ccs.statisticstudio.commands.CommandTools.number;
import static com.ccs.statisticstudio.commands.CommandTools.seed;
import static com.ccs.statisticstudio.commands.CommandTools.table;

import com.ccs.statisticstudio.engine.Classifier;
import com.ccs.statisticstudio.engine.Clustering;
import com.ccs.statisticstudio.engine.DecisionTree;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.Pca;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.Svm;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.graph.ModelPainters;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.WeakHashMap;

/**
 * Commands that find structure instead of testing a hypothesis: decision trees, support
 * vector machines, clustering and principal components, each with the picture that makes
 * its result readable.
 *
 * <p>They apply {@code if}, {@code in} and {@code by:} themselves rather than through the
 * dispatcher's filtered copy, because {@code generate()} has to write to the real data.
 */
public final class LearnCommands {

    /** Titles inside graphs are Stata's, in English, whatever the interface language. */
    private static final String KMEANS_TITLE = "K-means: %d groups";
    private static final String KMEANS_ONE_TITLE = "K-means: %d group";
    private static final String DENDROGRAM_TITLE = "Dendrogram, %s";
    private static final String SCREE_TITLE = "Scree plot of eigenvalues";
    private static final String SCORES_TITLE = "Component scores";
    private static final String BIPLOT_TITLE = "Biplot";

    private static final int MAX_CLASSES = PlotCommands.MAX_COLOUR_GROUPS;
    /** A text variable with more values than this names observations rather than groups. */
    private static final int MAX_LEVELS = 32;
    private static final int KMEANS_STARTS = 20;

    /** What the graph commands of this class draw from, per session. */
    private static final Map<ExecutionContext, State> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    private static final class State {
        Fitted classifier;
        Components pca;
        Tree clusters;
    }

    /** The last tree or support vector machine that sorts observations into groups. */
    private static final class Fitted {
        Classifier model;
        String title;
        String depVar;
        String[] classes;
        Predictors x;
        int[] y;
        /** Predictors to draw when none are named. */
        int[] axes;
        /** The estimates current at the time, to tell whether a logit came later. */
        ModelFit marker;
    }

    /** Variables of an analysis at the rows used, kept to notice when the data change. */
    private static class Sample {
        String[] names;
        int[] rows;
        double[][] x;

        void requireUnchanged(DataFrame df, String command) {
            boolean same = df != null;
            for (int j = 0; same && j < names.length; j++) {
                Series s = df.getColumn(names[j]);
                same = s != null && s.isNumeric();
                for (int i = 0; same && i < rows.length; i++) {
                    same = rows[i] < df.getRowCount() && s.getDouble(rows[i]) == x[i][j];
                }
            }
            if (!same) {
                throw new IllegalArgumentException("the data have changed since " + command
                        + "; run it again\nr(459);");
            }
        }
    }

    private static final class Components extends Sample {
        Pca pca;
        int kept;
    }

    private static final class Tree extends Sample {
        Clustering.Hierarchy hierarchy;
    }

    /** Predictor matrix with the coding that turns a row of data into numbers. */
    private static final class Predictors {
        List<String> names = new ArrayList<>();
        DecisionTree.Feature[] features;
        /** Codes of each categorical predictor by its printed value; null for numeric ones. */
        List<Map<String, Integer>> codes = new ArrayList<>();
        int[] rows;
        double[][] x;

        /** The values at {@code row}, or null when one of them is missing. */
        double[] at(DataFrame df, int row) {
            double[] out = new double[names.size()];
            for (int j = 0; j < out.length; j++) {
                Series s = df.getColumn(names.get(j));
                if (isMissing(s, row)) return null;
                Map<String, Integer> code = codes.get(j);
                if (code == null) out[j] = s.getDouble(row);
                else out[j] = code.getOrDefault(s.getString(row), -1);
            }
            return out;
        }
    }

    private LearnCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        switch (cmd.getCommandName()) {
            case "dtree":
                handleTree(cmd, context);
                return true;
            case "svm":
                handleSvm(cmd, context);
                return true;
            case "regionplot":
                handleRegionplot(cmd, context);
                return true;
            case "cluster":
                handleCluster(cmd, context);
                return true;
            case "pca":
                handlePca(cmd, context);
                return true;
            case "screeplot":
                handleScreeplot(cmd, context);
                return true;
            case "scoreplot":
                handleScoreplot(cmd, context);
                return true;
            case "biplot":
                handleBiplot(cmd, context);
                return true;
            default:
                return false;
        }
    }

    private static State state(ExecutionContext context) {
        return STATES.computeIfAbsent(context, k -> new State());
    }

    // =====================================================================
    // dtree
    // =====================================================================

    private static void handleTree(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> tokens = CommandSupport.expandVarList(cmd.getVarList(), df);
        if (tokens.size() < 2) {
            throw new IllegalArgumentException("syntax: dtree depvar indepvars [if] [in] [, options]\nr(102);");
        }
        String newVar = newVariable(cmd, df);
        DecisionTree.Settings settings = new DecisionTree.Settings();
        settings.maxDepth = bounded(cmd, "maxdepth", settings.maxDepth, 1, 12);
        settings.minSplit = bounded(cmd, "minsplit", settings.minSplit, 2, Integer.MAX_VALUE);
        settings.minLeaf = bounded(cmd, "minleaf", settings.minLeaf, 1, Integer.MAX_VALUE);
        settings.cp = number(cmd, "cp", settings.cp);
        if (settings.cp < 0 || settings.cp >= 1) {
            throw new IllegalArgumentException("cp() must be at least 0 and less than 1\nr(198);");
        }
        settings.check = context.getInterrupt()::check;

        Series dep = df.getColumn(tokens.get(0));
        if (dep == null) throw new IllegalArgumentException("variable " + tokens.get(0) + " not found\nr(111);");
        boolean[] mask = mask(cmd, df, context);
        Predictors p = predictors(df, dep, tokens.subList(1, tokens.size()), mask, true, context);
        boolean classify = !cmd.hasOption("regression") && (cmd.hasOption("class") || looksCategorical(dep, p.rows));
        if (!classify) CommandSupport.requireNumeric(df, dep.getName());

        int n = p.rows.length;
        Outcome outcome = classify ? new Outcome(dep, p.rows) : null;
        double[] y = new double[n];
        for (int i = 0; i < n; i++) y[i] = classify ? outcome.code[i] : dep.getDouble(p.rows[i]);
        String[] classes = classify ? outcome.labels : null;
        DecisionTree tree = DecisionTree.fit(p.x, y, p.features, classes, settings);

        double cv = Double.NaN;
        Integer folds = folds(cmd, n);
        if (folds != null) {
            double[] predicted = new double[n];
            crossValidate(n, folds, seed(cmd), (train, test) -> {
                DecisionTree part = DecisionTree.fit(rows(p.x, train), pick(y, train), p.features, classes, settings);
                for (int i : test) predicted[i] = classify ? part.classify(p.x[i]) : part.predict(p.x[i]);
            });
            cv = classify ? agreement(y, predicted) : rSquared(y, predicted);
        }

        report(context, tree, dep.getName(), n, p, y, cv, folds);
        if (newVar != null) generatePrediction(context, df, dep, newVar, p, tree, outcome);
        if (classify) {
            Fitted f = new Fitted();
            f.model = tree;
            f.title = "Decision tree";
            f.depVar = dep.getName();
            f.classes = classes;
            f.x = p;
            f.y = outcome.code;
            f.axes = treeAxes(tree);
            f.marker = context.getLastModelFit();
            state(context).classifier = f;
        }
        if (cmd.hasOption("nograph")) return;
        GraphSpec spec = treeSpec(tree, dep.getName());
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    public static GraphSpec treeSpec(DecisionTree tree, String depVar) {
        GraphSpec spec = new GraphSpec().setTitle(depVar);
        spec.setPainter(new ModelPainters.Tree(tree));
        if (tree.isRegression()) spec.setSubtitle(GraphText.format("Leaves show the mean of %s", depVar));
        else if (tree.getClasses().length == 2) spec.setSubtitle(GraphText.format("Leaves show the share of %s", tree.getClasses()[1]));
        else spec.setSubtitle(GraphText.of("Leaves show the most frequent group and its share"));
        return spec;
    }

    /** The two numeric predictors that matter most, for a region plot; null when there are none. */
    private static int[] treeAxes(DecisionTree tree) {
        double[] imp = tree.importance();
        List<Integer> numeric = new ArrayList<>();
        for (int j = 0; j < imp.length; j++) if (!tree.getFeatures()[j].isCategorical()) numeric.add(j);
        if (numeric.size() < 2) return null;
        numeric.sort((a, b) -> Double.compare(imp[b], imp[a]));
        return new int[]{numeric.get(0), numeric.get(1)};
    }

    private static void report(ExecutionContext context, DecisionTree tree, String dep, int n, Predictors p,
                               double[] y, double cv, Integer folds) {
        DecisionTree.Node root = tree.getRoot();
        int leaves = tree.leaves().size();
        StringBuilder sb = new StringBuilder();
        sb.append(header(tree.isRegression() ? "Regression tree" : "Classification tree", "Number of obs",
                String.valueOf(n)));
        sb.append(header("Outcome: " + dep, "Leaves", String.valueOf(leaves)));
        sb.append(header("", "Depth", String.valueOf(tree.depth())));
        sb.append('\n');

        String[] classes = tree.getClasses();
        boolean columns = classes != null && classes.length <= 4;
        List<String[]> table = new ArrayList<>();
        List<String> head = new ArrayList<>(Arrays.asList("Rule", "Obs"));
        if (classes == null) {
            head.add("Mean");
        } else if (columns) {
            for (String c : classes) head.add(clip(c, 14));
        } else {
            head.add("Most frequent");
            head.add("Share");
        }
        describe(tree, root, "All observations", columns, table);
        sb.append(table(head, table, true));
        sb.append("  * leaf\n");

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setRMacro("cmd", "dtree");
        ret.setRMacro("depvar", dep);
        ret.setR("N", n);
        ret.setR("N_leaves", leaves);
        ret.setR("depth", tree.depth());
        if (leaves == 1) {
            sb.append("\nNo question separates the outcome well enough to be worth asking.\n")
                    .append("Smaller minleaf(), minsplit() or cp() allow weaker splits.\n");
        } else {
            sb.append("\nPart of the improvement due to each variable\n");
            double[] imp = tree.importance();
            Integer[] order = new Integer[imp.length];
            for (int j = 0; j < order.length; j++) order[j] = j;
            Arrays.sort(order, (a, b) -> Double.compare(imp[b], imp[a]));
            for (int j : order) {
                if (imp[j] <= 0) continue;
                sb.append(String.format(Locale.US, "  %-20s %5.1f%%%n", clip(p.names.get(j), 20), 100 * imp[j]));
            }
        }
        sb.append('\n');
        double[] fitted = new double[n];
        for (int i = 0; i < n; i++) fitted[i] = tree.isRegression() ? tree.predict(p.x[i]) : tree.classify(p.x[i]);
        if (tree.isRegression()) {
            double r2 = rSquared(y, fitted);
            sb.append(String.format(Locale.US, "R-squared, this sample                      %7.4f%n", r2));
            ret.setR("r2", r2);
            if (folds != null) {
                sb.append(String.format(Locale.US, "%-43s %7.4f%n",
                        "R-squared, " + folds + "-fold cross-validation", cv));
                ret.setR("cv_r2", cv);
            }
        } else {
            accuracy(sb, ret, y, fitted, classes, cv, folds);
        }
        context.log(sb.toString());
    }

    private static void describe(DecisionTree tree, DecisionTree.Node t, String rule, boolean columns,
                                 List<String[]> out) {
        String indent = String.join("", Collections.nCopies(t.depth, "  "));
        List<String> row = new ArrayList<>();
        row.add(indent + clip(rule, 44 - 2 * Math.min(8, t.depth)) + (t.isLeaf() ? " *" : ""));
        row.add(String.valueOf(t.n));
        if (tree.isRegression()) {
            row.add(general(t.mean));
        } else if (columns) {
            for (int k = 0; k < t.counts.length; k++) row.add(String.format(Locale.US, "%.1f%%", 100 * t.share(k)));
        } else {
            row.add(clip(tree.getClasses()[t.majority()], 20));
            row.add(String.format(Locale.US, "%.1f%%", 100 * t.share(t.majority())));
        }
        out.add(row.toArray(new String[0]));
        if (t.isLeaf()) return;
        describe(tree, t.yes, tree.question(t), columns, out);
        describe(tree, t.no, tree.negation(t), columns, out);
    }

    // =====================================================================
    // svm
    // =====================================================================

    private static void handleSvm(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> tokens = CommandSupport.expandVarList(cmd.getVarList(), df);
        if (tokens.size() < 2) {
            throw new IllegalArgumentException("syntax: svm depvar indepvars [if] [in] [, options]\nr(102);");
        }
        String newVar = newVariable(cmd, df);
        Svm.Settings settings = new Svm.Settings();
        settings.kernel = Svm.Kernel.parse(cmd.getOptionValue("kernel"));
        if (settings.kernel == null) {
            throw new IllegalArgumentException("kernel() must be rbf, linear or poly\nr(198);");
        }
        settings.c = number(cmd, "c", settings.c);
        settings.gamma = number(cmd, "gamma", settings.gamma);
        settings.degree = bounded(cmd, "degree", settings.degree, 1, 10);
        settings.check = context.getInterrupt()::check;

        Series dep = df.getColumn(tokens.get(0));
        if (dep == null) throw new IllegalArgumentException("variable " + tokens.get(0) + " not found\nr(111);");
        boolean[] mask = mask(cmd, df, context);
        Predictors p = predictors(df, dep, tokens.subList(1, tokens.size()), mask, false, context);
        Outcome outcome = new Outcome(dep, p.rows);
        int n = p.rows.length;
        int nc = outcome.labels.length;
        Svm svm = Svm.fit(p.x, outcome.code, nc, settings);

        double[] y = toDouble(outcome.code);
        double cv = Double.NaN;
        Integer folds = folds(cmd, n);
        if (folds != null) {
            double[] predicted = new double[n];
            crossValidate(n, folds, seed(cmd), (train, test) -> {
                Svm part = Svm.fit(rows(p.x, train), pick(outcome.code, train), nc, settings);
                for (int i : test) predicted[i] = part.classify(p.x[i]);
            });
            cv = agreement(y, predicted);
        }

        StringBuilder sb = new StringBuilder();
        sb.append(header("Support vector machine", "Number of obs", String.valueOf(n)));
        sb.append(header("Outcome: " + dep.getName(), "Support vectors", String.valueOf(svm.getSupportVectors())));
        String kernel = "Kernel: " + settings.kernel.token;
        if (settings.kernel != Svm.Kernel.LINEAR) kernel += ", gamma = " + general(svm.getGamma());
        if (settings.kernel == Svm.Kernel.POLY) kernel += ", degree = " + settings.degree;
        sb.append(header(kernel + ", C = " + general(settings.c), "Predictors", String.valueOf(p.names.size())));
        sb.append("Predictors are standardized before fitting.\n\n");
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setRMacro("cmd", "svm");
        ret.setRMacro("depvar", dep.getName());
        ret.setRMacro("kernel", settings.kernel.token);
        ret.setR("N", n);
        ret.setR("N_sv", svm.getSupportVectors());
        ret.setR("gamma", svm.getGamma());
        ret.setR("C", settings.c);
        double[] fitted = new double[n];
        for (int i = 0; i < n; i++) {
            context.getInterrupt().checkEvery(i);
            fitted[i] = svm.classify(p.x[i]);
        }
        accuracy(sb, ret, y, fitted, outcome.labels, cv, folds);
        if (!svm.isConverged()) sb.append("note: the optimization stopped before full convergence\n");
        context.log(sb.toString());
        if (newVar != null) generatePrediction(context, df, dep, newVar, p, svm, outcome);

        Fitted f = new Fitted();
        f.model = svm;
        f.title = "Support vector machine";
        f.depVar = dep.getName();
        f.classes = outcome.labels;
        f.x = p;
        f.y = outcome.code;
        f.axes = p.names.size() < 2 ? null : new int[]{0, 1};
        f.marker = context.getLastModelFit();
        state(context).classifier = f;
        if (cmd.hasOption("nograph")) return;
        if (p.names.size() != 2) {
            if (p.names.size() > 2) {
                context.log("(regionplot x1 x2 draws the regions for two of the predictors)");
            }
            return;
        }
        GraphSpec spec = regions(f, 0, 1, cmd.hasOption("bw"), context);
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    // =====================================================================
    // regionplot
    // =====================================================================

    /**
     * Scores of the last tree or vector machine that sorts into two groups, higher for the
     * second one; null without such a model or when {@code later} was fitted after it.
     */
    static RocCommands.Scored lastScores(ExecutionContext context, ModelFit later) {
        Fitted f = state(context).classifier;
        if (f == null || f.classes.length != 2 || later != null && f.marker != later) return null;
        RocCommands.Scored s = new RocCommands.Scored();
        s.title = f.title;
        s.outcome = f.depVar;
        s.negativeLabel = f.classes[0];
        s.positiveLabel = f.classes[1];
        s.probability = f.model instanceof DecisionTree;
        s.cutoff = s.probability ? 0.5 : 0;
        int n = f.y.length;
        s.positive = new boolean[n];
        s.score = new double[n];
        for (int i = 0; i < n; i++) {
            context.getInterrupt().checkEvery(i);
            s.positive[i] = f.y[i] == 1;
            // decision() is positive for the first group.
            s.score[i] = s.probability ? ((DecisionTree) f.model).leafOf(f.x.x[i]).share(1)
                    : -((Svm) f.model).decision(f.x.x[i]);
        }
        return s;
    }

    private static void handleRegionplot(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        Fitted f = state(context).classifier;
        ModelFit fit = context.getLastModelFit();
        boolean binary = fit != null && fit.result != null && ("logit".equals(fit.kind) || "probit".equals(fit.kind));
        if (binary && (f == null || f.marker != fit)) {
            f = fromBinaryModel(fit, GraphCommands.requireData(context), cmd, context);
        }
        if (f == null) {
            throw new IllegalArgumentException("regionplot draws the last svm, dtree, logit or probit; "
                    + "run one of them first\nr(301);");
        }
        List<String> vars = df == null ? cmd.getVarList() : CommandSupport.expandVarList(cmd.getVarList(), df);
        int[] axes = f.axes;
        if (!vars.isEmpty()) {
            if (vars.size() != 2) throw new IllegalArgumentException("syntax: regionplot [xvar yvar] [, bw]\nr(102);");
            axes = new int[2];
            for (int k = 0; k < 2; k++) {
                axes[k] = indexOf(f.x.names, vars.get(k));
                if (axes[k] < 0) {
                    throw new IllegalArgumentException(vars.get(k) + " is not a predictor in the last model\nr(111);");
                }
                if (f.x.features[axes[k]].isCategorical()) {
                    throw new IllegalArgumentException(vars.get(k) + " is categorical; regionplot needs two "
                            + "numeric predictors\nr(109);");
                }
            }
        }
        if (axes == null) {
            throw new IllegalArgumentException("regionplot needs a model with two numeric predictors\nr(102);");
        }
        GraphSpec spec = regions(f, axes[0], axes[1], cmd.hasOption("bw"), context);
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    /** Treats a logit or probit as a rule: the outcome is predicted when its probability is over 1/2. */
    private static Fitted fromBinaryModel(ModelFit fit, DataFrame df, ParsedCommand cmd, ExecutionContext context) {
        RegressionResult r = fit.result;
        List<String> names = r.getIndepVarNames();
        double[] b = r.getCoefficients();
        List<String> vars = new ArrayList<>();
        List<Double> slopes = new ArrayList<>();
        double constant = 0;
        for (int j = 0; j < b.length; j++) {
            String name = j < names.size() ? names.get(j) : "_cons";
            if (name.equals("_cons")) {
                constant = b[j];
                continue;
            }
            Series s = df.getColumn(name);
            if (s == null || !s.isNumeric()) {
                throw new IllegalArgumentException("regionplot after " + fit.kind + " needs plain numeric predictors; "
                        + name + " is not one\nr(198);");
            }
            vars.add(s.getName());
            slopes.add(b[j]);
        }
        Series dep = df.getColumn(fit.depVar);
        if (dep == null) throw new IllegalArgumentException("variable " + fit.depVar + " not found\nr(111);");
        Predictors p = predictors(df, dep, vars, mask(cmd, df, context), false, context);
        // predictors() leaves out constants, which a fitted model cannot contain; the order is kept.
        double[] beta = new double[p.names.size()];
        for (int j = 0; j < beta.length; j++) beta[j] = slopes.get(vars.indexOf(p.names.get(j)));
        final double cons = constant;
        Fitted f = new Fitted();
        f.model = x -> {
            double eta = cons;
            for (int j = 0; j < beta.length; j++) eta += beta[j] * x[j];
            return eta > 0 ? 1 : 0;
        };
        f.title = fit.kind.equals("logit") ? "Logistic regression" : "Probit regression";
        f.depVar = fit.depVar;
        f.x = p;
        f.y = new int[p.rows.length];
        f.classes = new String[]{fit.depVar + " = 0", fit.depVar + " = 1"};
        for (int i = 0; i < f.y.length; i++) {
            // As in estimation, anything but zero is a positive outcome.
            f.y[i] = dep.getDouble(p.rows[i]) != 0 ? 1 : 0;
            f.classes[f.y[i]] = PlotCommands.valueLabel(dep, p.rows[i]);
        }
        f.axes = p.names.size() < 2 ? null : new int[]{0, 1};
        return f;
    }

    private static GraphSpec regions(Fitted f, int ax, int ay, boolean mono, ExecutionContext context) {
        if (ax == ay) throw new IllegalArgumentException("the two predictors must differ\nr(198);");
        if (mono && f.classes.length != 2) {
            throw new IllegalArgumentException("bw needs an outcome with exactly two groups\nr(198);");
        }
        int n = f.x.x.length;
        double[] px = new double[n];
        double[] py = new double[n];
        double[] e = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < n; i++) {
            px[i] = f.x.x[i][ax];
            py[i] = f.x.x[i][ay];
            e[0] = Math.min(e[0], px[i]);
            e[1] = Math.max(e[1], px[i]);
            e[2] = Math.min(e[2], py[i]);
            e[3] = Math.max(e[3], py[i]);
        }
        double mx = (e[1] - e[0]) * 0.05;
        double my = (e[3] - e[2]) * 0.05;
        e[0] -= mx;
        e[1] += mx;
        e[2] -= my;
        e[3] += my;

        double[] at = held(f.x);
        // A grid as fine as about twenty million kernel evaluations allow.
        double cost = f.model instanceof Svm
                ? (double) Math.max(1, ((Svm) f.model).getSupportVectors()) * (f.classes.length - 1) : 1;
        int cols = (int) Math.max(75, Math.min(330, Math.sqrt(1.5 * 2e7 / cost)));
        int rows = cols * 2 / 3;
        int[][] cells = new int[rows][cols];
        for (int r = 0; r < rows; r++) {
            context.getInterrupt().check();
            at[ay] = e[2] + (e[3] - e[2]) * (r + 0.5) / rows;
            for (int c = 0; c < cols; c++) {
                at[ax] = e[0] + (e[1] - e[0]) * (c + 0.5) / cols;
                cells[r][c] = f.model.classify(at);
            }
        }
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(f.title) + ": " + f.depVar)
                .setXTitle(f.x.names.get(ax)).setYTitle(f.x.names.get(ay));
        List<String> notes = new ArrayList<>();
        if (mono) notes.add(GraphText.format("dark region: predicted %s; light region: predicted %s", f.classes[0], f.classes[1]));
        if (f.x.names.size() > 2) notes.add(GraphText.of("other predictors held at their average"));
        spec.setNote(String.join("; ", notes));
        spec.setPainter(new ModelPainters.Regions(f.classes, cells, e, px, py, f.y, mono));
        return spec;
    }

    /** Means of the numeric predictors and the commonest level of the others. */
    private static double[] held(Predictors p) {
        double[] out = new double[p.names.size()];
        for (int j = 0; j < out.length; j++) {
            if (p.features[j].isCategorical()) {
                int[] count = new int[p.features[j].levels.length];
                for (double[] row : p.x) count[(int) row[j]]++;
                int best = 0;
                for (int k = 1; k < count.length; k++) if (count[k] > count[best]) best = k;
                out[j] = best;
            } else {
                for (double[] row : p.x) out[j] += row[j] / p.x.length;
            }
        }
        return out;
    }

    // =====================================================================
    // cluster
    // =====================================================================

    private static final String CLUSTER_SYNTAX = "syntax: cluster kmeans varlist, k(#)\n"
            + "        cluster wardslinkage|averagelinkage|completelinkage|singlelinkage varlist\n"
            + "        cluster dendrogram [, groups(#)]\n"
            + "        cluster generate newvar = groups(#)\nr(198);";

    private static void handleCluster(ParsedCommand cmd, ExecutionContext context) {
        String body = GraphCommands.commandBody(cmd.getRawCommand());
        int sp = body.indexOf(' ');
        String sub = (sp < 0 ? body : body.substring(0, sp)).toLowerCase(Locale.ROOT);
        String rest = sp < 0 ? "" : body.substring(sp + 1).trim();
        if (sub.isEmpty()) throw new IllegalArgumentException(CLUSTER_SYNTAX);
        DataFrame df = GraphCommands.requireData(context);
        if (sub.equals("kmeans") || sub.equals("k")) {
            handleKmeans(cmd, rest, df, context);
            return;
        }
        if (sub.length() >= 4 && "dendrogram".startsWith(sub) || sub.equals("tree")) {
            drawDendrogram(cmd, df, context);
            return;
        }
        if (sub.length() >= 3 && "generate".startsWith(sub)) {
            handleClusterGenerate(rest, df, context);
            return;
        }
        Clustering.Linkage linkage = Clustering.Linkage.parse(sub);
        if (linkage == null) throw new IllegalArgumentException(CLUSTER_SYNTAX);
        handleLinkage(cmd, linkage, rest, df, context);
    }

    private static void handleKmeans(ParsedCommand cmd, String rest, DataFrame df, ExecutionContext context) {
        Integer k = GraphCommands.intOption(cmd, "k");
        if (k == null) throw new IllegalArgumentException("option k() required\nr(198);");
        if (k > MAX_CLASSES) {
            throw new IllegalArgumentException("k() must be at most " + MAX_CLASSES + "\nr(198);");
        }
        Sample s = sample(cmd, rest, df, context, "cluster kmeans varlist, k(#)", 1);
        String newVar = newVariable(cmd, df);
        boolean std = cmd.hasOption("standardize") || cmd.hasOption("std");
        int n = s.rows.length;
        int p = s.names.length;
        double[][] z = std ? Clustering.standardize(s.x) : s.x;
        Clustering.KMeans r = Clustering.kmeans(z, k, KMEANS_STARTS, new Random(seed(cmd)),
                context.getInterrupt()::check);

        StringBuilder sb = new StringBuilder();
        sb.append(header("K-means clustering", "Number of obs", String.valueOf(n)));
        sb.append(header("Variables " + (std ? "standardized" : "in their own units"), "Groups", String.valueOf(k)));
        double explained = r.total > 0 ? 1 - r.within / r.total : Double.NaN;
        sb.append(header("Best of " + KMEANS_STARTS + " random starts", "Between / total SS",
                String.format(Locale.US, "%.1f%%", 100 * explained)));
        if (n > Clustering.START_SAMPLE) {
            sb.append("(starts compared on ").append(Clustering.START_SAMPLE).append(" observations drawn at random)\n");
        }
        sb.append('\n');
        double[][] means = new double[k][p];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < p; j++) means[r.group[i]][j] += s.x[i][j] / r.sizes[r.group[i]];
        }
        sb.append("Group means\n");
        // Wide variable lists continue in further blocks instead of running off the screen.
        for (int from = 0; from < p; from += 5) {
            int to = Math.min(p, from + 5);
            List<String> head = new ArrayList<>(Arrays.asList("Group", "Obs"));
            for (int j = from; j < to; j++) head.add(clip(s.names[j], 12));
            List<String[]> rows = new ArrayList<>();
            for (int g = 0; g < k; g++) {
                List<String> row = new ArrayList<>(Arrays.asList(String.valueOf(g + 1), String.valueOf(r.sizes[g])));
                for (int j = from; j < to; j++) row.add(general(means[g][j]));
                rows.add(row.toArray(new String[0]));
            }
            sb.append(table(head, rows, false));
        }
        if (!std) scaleNote(sb, s);
        context.log(sb.toString());

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setRMacro("cmd", "cluster kmeans");
        ret.setR("N", n);
        ret.setR("k", k);
        ret.setR("within", r.within);
        ret.setR("between_share", explained);
        ret.setRMatrix("means", means);

        if (newVar != null) addGroups(context, df, newVar, s.rows, r.group);
        if (cmd.hasOption("nograph")) return;
        if (p == 1) {
            context.log("(a graph needs at least two variables)");
            return;
        }
        GraphSpec spec = kmeansSpec(s, r, std);
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    /** Groups over the two variables, or over the first two components when there are more. */
    private static GraphSpec kmeansSpec(Sample s, Clustering.KMeans r, boolean std) {
        int n = s.rows.length;
        int k = r.sizes.length;
        double[] px = new double[n];
        double[] py = new double[n];
        GraphSpec spec = new GraphSpec();
        spec.setTitle(GraphText.format(k == 1 ? KMEANS_ONE_TITLE : KMEANS_TITLE, k));
        if (s.names.length == 2) {
            for (int i = 0; i < n; i++) {
                px[i] = s.x[i][0];
                py[i] = s.x[i][1];
            }
            spec.setXTitle(s.names[0]).setYTitle(s.names[1]);
        } else {
            Pca pca = Pca.fit(s.x, s.names, !std);
            for (int i = 0; i < n; i++) {
                px[i] = pca.score(s.x[i], 0);
                py[i] = pca.score(s.x[i], 1);
            }
            spec.setXTitle(componentName(pca, 0)).setYTitle(componentName(pca, 1));
        }
        String[] labels = new String[k];
        for (int g = 0; g < k; g++) labels[g] = GraphText.format("Group %d", g + 1);
        addPoints(spec, px, py, r.group, labels);
        double[] cx = new double[k];
        double[] cy = new double[k];
        for (int i = 0; i < n; i++) {
            cx[r.group[i]] += px[i] / r.sizes[r.group[i]];
            cy[r.group[i]] += py[i] / r.sizes[r.group[i]];
        }
        for (int g = 0; g < k; g++) {
            GraphLayer centre = new GraphLayer(GraphLayer.Kind.SCATTER, labels[g], "");
            centre.setData(new double[]{cx[g]}, new double[]{cy[g]});
            centre.setMarkerSize(13f);
            spec.addLayer(centre);
            centre.setColorIndex(g);
            centre.setGrouped(true);
            centre.setLegendLabel(labels[g]);
        }
        spec.setNote(GraphText.of("Large points mark the group means"));
        return spec;
    }

    private static void handleLinkage(ParsedCommand cmd, Clustering.Linkage linkage, String rest, DataFrame df,
                                      ExecutionContext context) {
        Sample s = sample(cmd, rest, df, context, "cluster " + linkage.token + " varlist", 1);
        String newVar = newVariable(cmd, df);
        Integer groups = GraphCommands.intOption(cmd, "groups");
        if (newVar != null && groups == null) {
            throw new IllegalArgumentException("generate() requires groups(#)\nr(198);");
        }
        boolean std = cmd.hasOption("standardize") || cmd.hasOption("std");
        Tree t = new Tree();
        t.names = s.names;
        t.rows = s.rows;
        t.x = s.x;
        t.hierarchy = Clustering.hierarchical(std ? Clustering.standardize(s.x) : s.x, linkage,
                context.getInterrupt()::check);
        int[] cut = groups == null ? null : t.hierarchy.cut(groups);
        state(context).clusters = t;

        int n = s.rows.length;
        StringBuilder sb = new StringBuilder();
        sb.append(header("Clustering, " + linkage.title, "Number of obs", String.valueOf(n)));
        sb.append(header("Variables " + (std ? "standardized" : "in their own units"), "Variables",
                String.valueOf(s.names.length)));
        sb.append("\nLast merges\n");
        List<String[]> rows = new ArrayList<>();
        for (int g = Math.min(8, n - 1); g >= 1; g--) {
            // Going from g + 1 groups to g costs this much; a jump suggests where to stop.
            rows.add(new String[]{(g + 1) + " -> " + g, general(t.hierarchy.heights[n - 1 - g])});
        }
        sb.append(table(Arrays.asList("Groups", linkage == Clustering.Linkage.WARDS ? GraphText.of("Squared distance") : GraphText.of("Distance")),
                rows, true));
        if (!std) scaleNote(sb, s);
        sb.append("(cluster generate newvar = groups(#) stores the groups)\n");
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setRMacro("cmd", "cluster " + linkage.token);
        ret.setR("N", n);
        if (newVar != null) addGroups(context, df, newVar, t.rows, cut);
        if (!cmd.hasOption("nograph")) drawDendrogram(cmd, df, context);
    }

    private static void drawDendrogram(ParsedCommand cmd, DataFrame df, ExecutionContext context) {
        Tree t = state(context).clusters;
        if (t == null) {
            throw new IllegalArgumentException("no hierarchical clustering found; run cluster wardslinkage "
                    + "or another linkage first\nr(301);");
        }
        int show = bounded(cmd, "cutnumber", 30, 2, 200);
        Integer groups = GraphCommands.intOption(cmd, "groups");
        if (groups != null && (groups < 1 || groups > Math.min(MAX_CLASSES, t.rows.length))) {
            throw new IllegalArgumentException("groups() must be between 1 and "
                    + Math.min(MAX_CLASSES, t.rows.length) + "\nr(198);");
        }
        String labelVar = cmd.getOptionValue("labels");
        String[] names = new String[t.rows.length];
        Series label = null;
        if (labelVar != null) {
            t.requireUnchanged(df, "cluster");
            label = df.getColumn(labelVar);
            if (label == null) throw new IllegalArgumentException("variable " + labelVar + " not found\nr(111);");
        }
        for (int i = 0; i < names.length; i++) {
            names[i] = label == null ? String.valueOf(t.rows[i] + 1) : label.getString(t.rows[i]);
        }
        GraphSpec spec = dendrogram(t.hierarchy, names, show, groups);
        spec.setXTitle(label != null || t.rows.length > show ? "" : GraphText.of("Observation"));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    /** The upper part of the tree with at most {@code show} branches at the bottom. */
    static GraphSpec dendrogram(Clustering.Hierarchy h, String[] names, int show, Integer groups) {
        int n = h.n;
        int k = Math.min(n, groups == null ? show : Math.max(show, groups));
        int[] branch = h.cut(k);
        int[] size = new int[k];
        int[] first = new int[k];
        for (int i = n - 1; i >= 0; i--) {
            size[branch[i]]++;
            first[branch[i]] = i;
        }
        String[] leaves = new String[k];
        for (int b = 0; b < k; b++) leaves[b] = size[b] == 1 ? names[first[b]] : "n = " + size[b];
        // Any observation below a node tells which branch it belongs to.
        int[] member = new int[2 * n - 1];
        for (int i = 0; i < n; i++) member[i] = i;
        for (int m = 0; m < n - 1; m++) member[n + m] = member[h.merges[m][0]];
        int hidden = n - k;
        int[][] merges = new int[k - 1][2];
        double[] heights = new double[k - 1];
        for (int m = hidden; m < n - 1; m++) {
            for (int c = 0; c < 2; c++) {
                int id = h.merges[m][c];
                boolean shown = id >= n + hidden;
                merges[m - hidden][c] = shown ? k + (id - n - hidden) : branch[member[id]];
            }
            heights[m - hidden] = h.heights[m];
        }
        int[] group = null;
        double cut = Double.NaN;
        if (groups != null) {
            int[] g = h.cut(groups);
            group = new int[k];
            for (int b = 0; b < k; b++) group[b] = g[first[b]];
            cut = h.cutHeight(groups);
        }
        GraphSpec spec = new GraphSpec().setTitle(GraphText.format(DENDROGRAM_TITLE, GraphText.of(h.linkage.title)))
                .setYTitle(h.linkage == Clustering.Linkage.WARDS ? GraphText.of("Squared distance") : GraphText.of("Distance"));
        spec.setPainter(new ModelPainters.Dendrogram(leaves, merges, heights, group, cut));
        return spec;
    }

    private static void handleClusterGenerate(String rest, DataFrame df, ExecutionContext context) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)([\\p{L}_][\\p{L}\\p{N}_]*)\\s*=\\s*gr(?:oups?)?\\s*\\(\\s*(\\d+)\\s*\\)").matcher(rest);
        if (!m.matches()) {
            throw new IllegalArgumentException("syntax: cluster generate newvar = groups(#)\nr(198);");
        }
        Tree t = state(context).clusters;
        if (t == null) {
            throw new IllegalArgumentException("no hierarchical clustering found; run cluster wardslinkage "
                    + "or another linkage first\nr(301);");
        }
        t.requireUnchanged(df, "cluster");
        if (df.hasColumn(m.group(1))) {
            throw new IllegalArgumentException("variable " + m.group(1) + " already defined\nr(110);");
        }
        int k;
        try {
            k = Integer.parseInt(m.group(2));
        } catch (NumberFormatException tooLong) {
            k = Integer.MAX_VALUE;
        }
        addGroups(context, df, m.group(1), t.rows, t.hierarchy.cut(k));
    }

    private static void addGroups(ExecutionContext context, DataFrame df, String name, int[] rows, int[] group) {
        double[] v = new double[df.getRowCount()];
        Arrays.fill(v, StatMissingValue.SYSTEM);
        for (int i = 0; i < rows.length; i++) v[rows[i]] = group[i] + 1;
        df.addColumn(new Series(new VariableMeta(name, ColumnType.INTEGER), v));
        context.setActiveDataFrame(df);
        logMissing(context, name, v.length - rows.length);
    }

    private static void scaleNote(StringBuilder sb, Sample s) {
        double[] sd = Clustering.sd(s.x);
        int big = 0;
        int small = 0;
        for (int j = 1; j < sd.length; j++) {
            if (sd[j] > sd[big]) big = j;
            if (sd[j] < sd[small]) small = j;
        }
        if (sd[small] > 0 && sd[big] / sd[small] > 10) {
            sb.append(String.format(Locale.US, "note: %s varies %.0f times as much as %s and dominates the distances;%n"
                    + "      the standardize option gives all variables equal weight%n", s.names[big],
                    sd[big] / sd[small], s.names[small]));
        }
    }

    // =====================================================================
    // pca and its graphs
    // =====================================================================

    private static void handlePca(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        Components c = components(cmd, String.join(" ", cmd.getVarList()), df, context, "pca varlist");
        int p = c.names.length;
        String stub = cmd.getOptionValue("generate");
        List<String> newVars = new ArrayList<>();
        if (stub != null) {
            for (int k = 0; k < c.kept; k++) {
                String name = checkName(stub.trim() + (k + 1));
                if (df.hasColumn(name)) {
                    throw new IllegalArgumentException("variable " + name + " already defined\nr(110);");
                }
                newVars.add(name);
            }
        }
        state(context).pca = c;
        Pca pca = c.pca;
        double total = pca.totalVariance();

        StringBuilder sb = new StringBuilder();
        sb.append(header("Principal components/" + (pca.covariance ? "covariance" : "correlation"), "Number of obs",
                String.valueOf(pca.n)));
        sb.append(header("", "Number of comp.", String.valueOf(c.kept)));
        sb.append(header("", "Trace", general(total)));
        sb.append('\n');
        List<String[]> rows = new ArrayList<>();
        double cum = 0;
        for (int k = 0; k < p; k++) {
            double e = pca.eigenvalues[k];
            cum += e / total;
            rows.add(new String[]{"Comp" + (k + 1), String.format(Locale.US, "%.6g", e),
                    k + 1 < p ? String.format(Locale.US, "%.6g", e - pca.eigenvalues[k + 1]) : ".",
                    String.format(Locale.US, "%.4f", e / total), String.format(Locale.US, "%.4f", Math.min(1, cum))});
        }
        sb.append(table(Arrays.asList("Component", "Eigenvalue", "Difference", "Proportion", "Cumulative"), rows, true));
        sb.append("\nPrincipal components (eigenvectors)\n");
        for (int from = 0; from < c.kept; from += 6) {
            int to = Math.min(c.kept, from + 6);
            List<String> head = new ArrayList<>(Collections.singletonList("Variable"));
            for (int k = from; k < to; k++) head.add("Comp" + (k + 1));
            boolean last = to == c.kept;
            if (last) head.add("Unexplained");
            rows = new ArrayList<>();
            for (int j = 0; j < p; j++) {
                List<String> row = new ArrayList<>(Collections.singletonList(clip(c.names[j], 16)));
                for (int k = from; k < to; k++) row.add(String.format(Locale.US, "%.4f", pca.vectors[j][k]));
                if (last) {
                    double left = 0;
                    for (int k = c.kept; k < p; k++) left += pca.eigenvalues[k] * pca.vectors[j][k] * pca.vectors[j][k];
                    row.add(left < 1e-9 * total ? "0" : String.format(Locale.US, "%.4g", left));
                }
                rows.add(row.toArray(new String[0]));
            }
            sb.append(table(head, rows, true));
        }
        sb.append("(screeplot, scoreplot and biplot draw these results)\n");
        context.log(sb.toString());

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setRMacro("cmd", "pca");
        ret.setR("N", pca.n);
        ret.setR("f", c.kept);
        ret.setR("trace", total);
        double rho = 0;
        for (int k = 0; k < c.kept; k++) rho += pca.eigenvalues[k] / total;
        ret.setR("rho", Math.min(1, rho));
        ret.setRMatrix("Ev", new double[][]{pca.eigenvalues.clone()});
        ret.setRMatrix("L", pca.vectors);

        for (int k = 0; k < newVars.size(); k++) {
            double[] v = new double[df.getRowCount()];
            Arrays.fill(v, StatMissingValue.SYSTEM);
            for (int i = 0; i < c.rows.length; i++) v[c.rows[i]] = pca.score(c.x[i], k);
            df.addColumn(new Series(new VariableMeta(newVars.get(k), "Scores for component " + (k + 1),
                    ColumnType.NUMERIC), v));
        }
        if (!newVars.isEmpty()) {
            context.setActiveDataFrame(df);
            context.log("(scores stored in " + String.join(", ", newVars) + ")");
        }
    }

    private static Components components(ParsedCommand cmd, String list, DataFrame df, ExecutionContext context,
                                        String syntax) {
        Sample s = sample(cmd, list, df, context, syntax, 2);
        if (s.names.length > 60) {
            throw new IllegalArgumentException("at most 60 variables allowed; " + s.names.length
                    + " specified\nr(103);");
        }
        Components c = new Components();
        c.names = s.names;
        c.rows = s.rows;
        c.x = s.x;
        c.pca = Pca.fit(s.x, s.names, cmd.hasOption("covariance"));
        c.kept = bounded(cmd, "components", s.names.length, 1, s.names.length);
        return c;
    }

    private static Components lastComponents(ExecutionContext context) {
        Components c = state(context).pca;
        if (c == null) throw new IllegalArgumentException("no principal components found; run pca first\nr(301);");
        return c;
    }

    private static String componentName(Pca pca, int k) {
        return GraphText.format("Component %d (%.1f%%)", k + 1, 100 * pca.eigenvalues[k] / pca.totalVariance());
    }

    private static void handleScreeplot(ParsedCommand cmd, ExecutionContext context) {
        Components c = lastComponents(context);
        int p = c.pca.eigenvalues.length;
        double[] x = new double[p];
        for (int k = 0; k < p; k++) x[k] = k + 1;
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(SCREE_TITLE)).setXTitle(GraphText.of("Component"))
                .setYTitle(GraphText.of("Eigenvalue"));
        GraphLayer line = new GraphLayer(GraphLayer.Kind.CONNECTED, "Eigenvalues", "");
        line.setData(x, c.pca.eigenvalues.clone());
        spec.addLayer(line);
        line.setLegendLabel(GraphText.of("Eigenvalues"));
        // A component below the average explains less than a single variable does.
        double mean = c.pca.totalVariance() / p;
        GraphLayer average = new GraphLayer(GraphLayer.Kind.LINE, "Average", "");
        average.setData(new double[]{1, p}, new double[]{mean, mean});
        spec.addLayer(average);
        average.setLegendLabel(GraphText.of("Average"));
        spec.setRanges(0.7, p + 0.3, 0, c.pca.eigenvalues[0] * 1.08);
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    private static void handleScoreplot(ParsedCommand cmd, ExecutionContext context) {
        Components c = lastComponents(context);
        GraphSpec spec = scores(c, cmd, context).setTitle(GraphText.of(SCORES_TITLE));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    private static void handleBiplot(ParsedCommand cmd, ExecutionContext context) {
        Components c = cmd.getVarList().isEmpty() ? lastComponents(context)
                : components(cmd, String.join(" ", cmd.getVarList()), GraphCommands.requireData(context), context,
                "biplot [varlist]");
        GraphSpec inner = scores(c, cmd, context);
        int p = c.names.length;
        double[][] tips = new double[p][2];
        double longest = 0;
        for (int j = 0; j < p; j++) {
            for (int k = 0; k < 2; k++) {
                tips[j][k] = c.pca.vectors[j][k] * Math.sqrt(c.pca.eigenvalues[k]);
            }
            longest = Math.max(longest, Math.hypot(tips[j][0], tips[j][1]));
        }
        double[] e = {0, 0, 0, 0};
        for (double[] row : c.x) {
            double a = c.pca.score(row, 0);
            double b = c.pca.score(row, 1);
            e[0] = Math.min(e[0], a);
            e[1] = Math.max(e[1], a);
            e[2] = Math.min(e[2], b);
            e[3] = Math.max(e[3], b);
        }
        // One factor for all arrows keeps their lengths and angles comparable.
        double reach = 0.85 * Math.max(Math.max(-e[0], e[1]), Math.max(-e[2], e[3]));
        double scale = longest > 0 ? reach / longest : 1;
        for (double[] t : tips) {
            t[0] *= scale;
            t[1] *= scale;
            e[0] = Math.min(e[0], t[0]);
            e[1] = Math.max(e[1], t[0]);
            e[2] = Math.min(e[2], t[1]);
            e[3] = Math.max(e[3], t[1]);
        }
        double mx = (e[1] - e[0]) * 0.09;
        double my = (e[3] - e[2]) * 0.07;
        inner.setRanges(e[0] - mx, e[1] + mx, e[2] - my, e[3] + my);
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(BIPLOT_TITLE)).setXTitle(inner.getXTitle()).setYTitle(inner.getYTitle());
        spec.setPainter(new ModelPainters.Biplot(inner, c.names, tips));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    /** Scores on the first two components, coloured by {@code over()} when it is given. */
    private static GraphSpec scores(Components c, ParsedCommand cmd, ExecutionContext context) {
        int n = c.rows.length;
        double[] px = new double[n];
        double[] py = new double[n];
        for (int i = 0; i < n; i++) {
            px[i] = c.pca.score(c.x[i], 0);
            py[i] = c.pca.score(c.x[i], 1);
        }
        GraphSpec spec = new GraphSpec().setXTitle(componentName(c.pca, 0)).setYTitle(componentName(c.pca, 1));
        if (cmd.getOptionValue("over") == null) {
            GraphLayer all = new GraphLayer(GraphLayer.Kind.SCATTER, "Scores", "");
            all.setData(px, py);
            spec.addLayer(all);
            all.setLegendLabel(GraphText.of("Scores"));
            spec.setShowLegend(false);
            return spec;
        }
        DataFrame df = GraphCommands.requireData(context);
        String over = PlotCommands.single(cmd, "over", df);
        c.requireUnchanged(df, "pca");
        int[] group = new int[df.getRowCount()];
        Arrays.fill(group, -1);
        boolean[] used = new boolean[group.length];
        for (int row : c.rows) used[row] = true;
        List<String> labels = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> g
                : PlotCommands.groups(df, over, MAX_CLASSES, "over()").entrySet()) {
            for (int row : g.getValue()) if (used[row]) group[row] = labels.size();
            labels.add(g.getKey());
        }
        int[] at = new int[n];
        for (int i = 0; i < n; i++) at[i] = group[c.rows[i]];
        addPoints(spec, px, py, at, labels.toArray(new String[0]));
        return spec;
    }

    /** One scatter layer per group; negative group numbers are left out. */
    private static void addPoints(GraphSpec spec, double[] x, double[] y, int[] group, String[] labels) {
        for (int g = 0; g < labels.length; g++) {
            List<Double> gx = new ArrayList<>();
            List<Double> gy = new ArrayList<>();
            for (int i = 0; i < x.length; i++) {
                if (group[i] != g) continue;
                gx.add(x[i]);
                gy.add(y[i]);
            }
            if (gx.isEmpty()) continue;
            GraphLayer layer = new GraphLayer(GraphLayer.Kind.SCATTER, labels[g], "");
            layer.setData(PlotCommands.toArray(gx), PlotCommands.toArray(gy));
            spec.addLayer(layer);
            layer.setColorIndex(g);
            layer.setGrouped(true);
            layer.setLegendLabel(labels[g]);
        }
        if (spec.isEmpty()) throw new IllegalArgumentException("no observations\nr(2000);");
    }

    // =====================================================================
    // Samples and variables
    // =====================================================================

    /** Complete cases of the numeric variables in {@code list}. */
    private static Sample sample(ParsedCommand cmd, String list, DataFrame df, ExecutionContext context,
                                 String syntax, int atLeast) {
        List<String> tokens = new ArrayList<>();
        for (String t : list.split("\\s+")) if (!t.isEmpty()) tokens.add(t);
        List<String> vars = CommandSupport.expandVarList(tokens, df);
        if (vars.size() < atLeast) throw new IllegalArgumentException("syntax: " + syntax + "\nr(102);");
        double[][] cols = new double[vars.size()][];
        for (int j = 0; j < cols.length; j++) {
            CommandSupport.requireNumeric(df, vars.get(j));
            cols[j] = GraphCommands.column(df, vars.get(j));
        }
        boolean[] mask = mask(cmd, df, context);
        for (int i = 0; i < mask.length; i++) for (double[] c : cols) mask[i] &= !Double.isNaN(c[i]);
        Sample s = new Sample();
        s.names = vars.toArray(new String[0]);
        s.rows = CommandSupport.selectedRows(mask);
        if (s.rows.length == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        s.x = new double[s.rows.length][cols.length];
        for (int i = 0; i < s.rows.length; i++) {
            for (int j = 0; j < cols.length; j++) s.x[i][j] = cols[j][s.rows[i]];
        }
        return s;
    }

    private static boolean isMissing(Series s, int row) {
        if (s.isNumeric()) return StatMissingValue.isMissing(s.getDouble(row));
        String v = s.getString(row);
        return v == null || v.isEmpty();
    }

    /**
     * Complete cases of the outcome and the predictors. Strings, labelled variables,
     * {@code i.} terms and variables with two values become categorical when the model
     * takes them ({@code categories}).
     */
    private static Predictors predictors(DataFrame df, Series dep, List<String> tokens, boolean[] mask,
                                         boolean categories, ExecutionContext context) {
        Predictors p = new Predictors();
        List<Boolean> forced = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        for (String t : tokens) {
            boolean factor = t.regionMatches(true, 0, "i.", 0, 2);
            String name = factor ? t.substring(2) : t;
            Series s = df.getColumn(name);
            if (s == null) throw new IllegalArgumentException("variable " + name + " not found\nr(111);");
            if (s.getName().equals(dep.getName())) {
                throw new IllegalArgumentException(name + " is the outcome and cannot predict itself\nr(198);");
            }
            if (!categories && (factor || !s.isNumeric())) {
                throw new IllegalArgumentException(name + " must be a plain numeric variable here; "
                        + "tabulate, generate() makes indicators\nr(109);");
            }
            p.names.add(s.getName());
            forced.add(factor);
        }
        // Text that is different almost everywhere (names, codes) would claim every split.
        for (int j = p.names.size() - 1; j >= 0; j--) {
            Series s = df.getColumn(p.names.get(j));
            if (s.isNumeric() && !forced.get(j)) continue;
            TreeSet<String> values = new TreeSet<>();
            for (int i = 0; i < mask.length; i++) if (mask[i] && !isMissing(s, i)) values.add(s.getString(i));
            if (values.size() <= MAX_LEVELS) continue;
            notes.add("note: " + s.getName() + " omitted because it has " + values.size() + " categories; at most "
                    + MAX_LEVELS + " allowed");
            p.names.remove(j);
            forced.remove(j);
        }
        boolean[] use = mask.clone();
        for (int i = 0; i < use.length; i++) {
            use[i] &= !isMissing(dep, i);
            for (String name : p.names) use[i] &= !isMissing(df.getColumn(name), i);
        }
        p.rows = CommandSupport.selectedRows(use);
        if (p.rows.length == 0) throw new IllegalArgumentException("no observations\nr(2000);");

        List<DecisionTree.Feature> features = new ArrayList<>();
        for (int j = 0; j < p.names.size(); j++) {
            Series s = df.getColumn(p.names.get(j));
            // Distinct values in their natural order, by the text they print as.
            Map<Double, String> numeric = new TreeMap<>();
            TreeSet<String> text = new TreeSet<>();
            boolean labelled = false;
            for (int row : p.rows) {
                if (s.isNumeric()) {
                    double v = s.getDouble(row);
                    if (numeric.size() <= MAX_LEVELS) numeric.put(v, s.getString(row));
                    labelled |= s.getMeta().getLabelForValue(v) != null;
                } else {
                    text.add(s.getString(row));
                }
            }
            int distinct = s.isNumeric() ? numeric.size() : text.size();
            if (distinct < 2) {
                notes.add("note: " + s.getName() + " omitted because it does not vary in the sample");
                p.names.remove(j);
                forced.remove(j);
                j--;
                continue;
            }
            boolean categorical = categories && (!s.isNumeric() || forced.get(j) || distinct == 2
                    || (labelled && distinct <= MAX_LEVELS));
            if (!categorical) {
                features.add(new DecisionTree.Feature(s.getName(), null));
                p.codes.add(null);
                continue;
            }
            Map<String, Integer> code = new LinkedHashMap<>();
            for (String v : s.isNumeric() ? numeric.values() : text) code.putIfAbsent(v, code.size());
            features.add(new DecisionTree.Feature(s.getName(), code.keySet().toArray(new String[0])));
            p.codes.add(code);
        }
        for (String note : notes) context.log(note);
        if (p.names.isEmpty()) throw new IllegalArgumentException("no usable predictors\nr(102);");
        p.features = features.toArray(new DecisionTree.Feature[0]);
        p.x = new double[p.rows.length][];
        for (int i = 0; i < p.rows.length; i++) p.x[i] = p.at(df, p.rows[i]);
        return p;
    }

    /** Text, labelled values, or a handful of whole numbers: groups rather than amounts. */
    private static boolean looksCategorical(Series s, int[] rows) {
        if (!s.isNumeric()) return true;
        TreeSet<Double> values = new TreeSet<>();
        for (int row : rows) {
            double v = s.getDouble(row);
            if (s.getMeta().getLabelForValue(v) != null) return true;
            values.add(v);
            if (values.size() > 5) return false;
        }
        for (double v : values) if (v != Math.rint(v)) return values.size() == 2;
        return true;
    }

    /** The groups of an outcome variable, numbered in the order of its values. */
    private static final class Outcome {
        final int[] code;
        final String[] labels;
        /** An observation of each group, to copy its value into a prediction. */
        final int[] example;

        Outcome(Series s, int[] rows) {
            Map<Object, Integer> order = new TreeMap<>();
            for (int row : rows) {
                order.putIfAbsent(s.isNumeric() ? (Object) s.getDouble(row) : s.getString(row), row);
                if (order.size() > MAX_CLASSES) {
                    throw new IllegalArgumentException(s.getName() + " has more than " + MAX_CLASSES
                            + " distinct values; the outcome must be a small number of groups\nr(149);");
                }
            }
            if (order.size() < 2) {
                throw new IllegalArgumentException("outcome does not vary; " + s.getName()
                        + " has one value in the sample\nr(2000);");
            }
            labels = new String[order.size()];
            example = new int[order.size()];
            Map<Object, Integer> index = new TreeMap<>();
            for (Map.Entry<Object, Integer> e : order.entrySet()) {
                int k = index.size();
                example[k] = e.getValue();
                labels[k] = PlotCommands.valueLabel(s, e.getValue());
                index.put(e.getKey(), k);
            }
            code = new int[rows.length];
            for (int i = 0; i < rows.length; i++) {
                code[i] = index.get(s.isNumeric() ? (Object) s.getDouble(rows[i]) : s.getString(rows[i]));
            }
        }
    }

    /** Predictions for every observation with complete predictors, in the outcome's own coding. */
    private static void generatePrediction(ExecutionContext context, DataFrame df, Series dep, String name,
                                           Predictors p, Classifier model, Outcome outcome) {
        int n = df.getRowCount();
        int missing = 0;
        boolean text = outcome != null && !dep.isNumeric();
        List<String> words = new ArrayList<>();
        double[] v = new double[n];
        Arrays.fill(v, StatMissingValue.SYSTEM);
        for (int i = 0; i < n; i++) {
            context.getInterrupt().checkEvery(i);
            double[] x = p.at(df, i);
            if (x == null) {
                missing++;
                words.add("");
                continue;
            }
            if (outcome == null) {
                v[i] = ((DecisionTree) model).predict(x);
                continue;
            }
            int row = outcome.example[model.classify(x)];
            if (text) words.add(dep.getString(row));
            else v[i] = dep.getDouble(row);
        }
        VariableMeta meta = new VariableMeta(name, "Predicted " + dep.getName(),
                text ? ColumnType.STRING : outcome == null ? ColumnType.NUMERIC : dep.getType());
        if (outcome != null && !text) {
            for (Map.Entry<Long, String> e : dep.getMeta().getValueLabels().entrySet()) {
                meta.addValueLabel(e.getKey(), e.getValue());
            }
            meta.setValueLabelName(dep.getMeta().getValueLabelName());
        }
        df.addColumn(text ? new Series(meta, words) : new Series(meta, v));
        context.setActiveDataFrame(df);
        logMissing(context, name, missing);
    }

    private static void logMissing(ExecutionContext context, String name, int missing) {
        context.log("(variable " + name + " created" + (missing == 0 ? ")" : String.format(Locale.US,
                "; %d missing value%s generated)", missing, missing == 1 ? "" : "s")));
    }

    // =====================================================================
    // Cross-validation and accuracy
    // =====================================================================

    private interface Fold {
        void run(int[] train, int[] test);
    }

    private static Integer folds(ParsedCommand cmd, int n) {
        Integer k = GraphCommands.intOption(cmd, "cv");
        if (k == null) return null;
        if (k < 2 || k > n) {
            throw new IllegalArgumentException("cv() must be between 2 and the number of observations, " + n
                    + "\nr(198);");
        }
        return k;
    }

    /** Each observation is predicted once, by a model that has not seen it. */
    private static void crossValidate(int n, int k, long seed, Fold fold) {
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        List<Integer> shuffled = Arrays.asList(order);
        Collections.shuffle(shuffled, new Random(seed));
        for (int f = 0; f < k; f++) {
            int from = (int) ((long) n * f / k);
            int to = (int) ((long) n * (f + 1) / k);
            int[] test = new int[to - from];
            int[] train = new int[n - test.length];
            int a = 0;
            int b = 0;
            for (int i = 0; i < n; i++) {
                if (i >= from && i < to) test[a++] = shuffled.get(i);
                else train[b++] = shuffled.get(i);
            }
            fold.run(train, test);
        }
    }

    private static double agreement(double[] y, double[] predicted) {
        int hit = 0;
        for (int i = 0; i < y.length; i++) if (y[i] == predicted[i]) hit++;
        return (double) hit / y.length;
    }

    private static double rSquared(double[] y, double[] predicted) {
        double mean = 0;
        for (double v : y) mean += v / y.length;
        double sse = 0;
        double sst = 0;
        for (int i = 0; i < y.length; i++) {
            sse += (y[i] - predicted[i]) * (y[i] - predicted[i]);
            sst += (y[i] - mean) * (y[i] - mean);
        }
        return sst > 0 ? 1 - sse / sst : Double.NaN;
    }

    /** Actual against predicted groups, with the accuracy of always naming the commonest one. */
    private static void accuracy(StringBuilder sb, ReturnContext ret, double[] y, double[] fitted, String[] classes,
                                 double cv, Integer folds) {
        int nc = classes.length;
        double[][] m = new double[nc][nc];
        for (int i = 0; i < y.length; i++) m[(int) y[i]][(int) fitted[i]]++;
        double commonest = 0;
        for (double[] row : m) {
            double sum = 0;
            for (double v : row) sum += v;
            commonest = Math.max(commonest, sum / y.length);
        }
        if (nc <= 6) {
            sb.append("Actual groups in rows, predicted in columns\n");
            List<String> head = new ArrayList<>(Collections.singletonList("Actual"));
            for (String c : classes) head.add(clip(c, 12));
            head.add("Total");
            List<String[]> rows = new ArrayList<>();
            for (int a = 0; a < nc; a++) {
                List<String> row = new ArrayList<>(Collections.singletonList(clip(classes[a], 20)));
                double sum = 0;
                for (double v : m[a]) {
                    row.add(String.valueOf((long) v));
                    sum += v;
                }
                row.add(String.valueOf((long) sum));
                rows.add(row.toArray(new String[0]));
            }
            sb.append(table(head, rows, true)).append('\n');
        }
        double accuracy = agreement(y, fitted);
        sb.append(String.format(Locale.US, "%-50s %5.1f%%%n", "Correctly classified, this sample", 100 * accuracy));
        if (folds != null) {
            sb.append(String.format(Locale.US, "%-50s %5.1f%%%n",
                    "Correctly classified, " + folds + "-fold cross-validation", 100 * cv));
            ret.setR("cv_accuracy", cv);
        }
        sb.append(String.format(Locale.US, "%-50s %5.1f%%%n", "Always naming the most frequent group",
                100 * commonest));
        if (nc == 2) {
            double sens = m[1][1] / (m[1][0] + m[1][1]);
            double spec = m[0][0] / (m[0][0] + m[0][1]);
            sb.append(String.format(Locale.US, "%-50s %5.1f%%%n",
                    "Sensitivity, " + clip(classes[1], 16) + " recognised", 100 * sens));
            sb.append(String.format(Locale.US, "%-50s %5.1f%%%n",
                    "Specificity, " + clip(classes[0], 16) + " recognised", 100 * spec));
            ret.setR("sens", sens);
            ret.setR("spec", spec);
        }
        ret.setR("accuracy", accuracy);
        ret.setR("baseline", commonest);
        ret.setRMatrix("confusion", m);
    }

    // =====================================================================
    // Options, text and arrays
    // =====================================================================

    private static int indexOf(List<String> names, String name) {
        for (int i = 0; i < names.size(); i++) if (names.get(i).equalsIgnoreCase(name)) return i;
        return -1;
    }

    private static double[][] rows(double[][] x, int[] idx) {
        double[][] out = new double[idx.length][];
        for (int i = 0; i < idx.length; i++) out[i] = x[idx[i]];
        return out;
    }

    private static double[] pick(double[] v, int[] idx) {
        double[] out = new double[idx.length];
        for (int i = 0; i < idx.length; i++) out[i] = v[idx[i]];
        return out;
    }

    private static int[] pick(int[] v, int[] idx) {
        int[] out = new int[idx.length];
        for (int i = 0; i < idx.length; i++) out[i] = v[idx[i]];
        return out;
    }

    private static double[] toDouble(int[] v) {
        double[] out = new double[v.length];
        for (int i = 0; i < v.length; i++) out[i] = v[i];
        return out;
    }
}
