package com.ccs.statisticstudio.commands;

import android.content.Context;

import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.data.DtaReader;
import com.ccs.statisticstudio.data.DtaWriter;
import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.OlsCore;
import com.ccs.statisticstudio.ui.AdvancedOutputFormatter;
import com.ccs.statisticstudio.engine.CorrelationResult;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.StatEngine;
import com.ccs.statisticstudio.engine.SummaryResult;
import com.ccs.statisticstudio.engine.TabulateResult;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.parser.CommandParser;
import com.ccs.statisticstudio.ui.StatOutputFormatter;

import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.project.ProjectMessages;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.ccs.statisticstudio.engine.TimeSeriesIndex;

public class CommandDispatcher {

    /**
     * Command names that open a control-flow block, define a macro, or prefix another
     * command. They are handled by {@link ScriptRunner}, which understands multi-line
     * bodies; the dispatcher only ever runs one command at a time.
     */
    private static final java.util.Set<String> SCRIPT_KEYWORDS = new java.util.HashSet<>(
            java.util.Arrays.asList("local", "global", "macro", "foreach", "forvalues", "forval",
                    "forv", "while", "if", "else", "quietly", "qui", "quie", "quiet",
                    "capture", "cap", "capt", "noisily", "noi", "program"));

    /**
     * Commands whose result depends only on the observations in the sample. When such a
     * command carries {@code if}/{@code in}, or runs under a {@code by:} group, it is
     * given a filtered copy of the dataset instead of each handler having to re-derive
     * the sample for itself.
     */
    private static final java.util.Set<String> SAMPLE_RESTRICTED = new java.util.HashSet<>(
            // list applies if/in itself so it can number observations as they are in
            // the dataset rather than within a filtered copy.
            java.util.Arrays.asList("summarize", "regress", "correlate", "tabulate", "ttest",
                    "count", "logit", "probit", "xtreg", "xtdescribe", "hausman",
                    "scatter", "histogram", "line", "box", "twoway", "lfit", "qfit",
                    "lfitci", "qfitci", "oneway", "anova", "poisson", "nbreg", "mlogit",
                    "ologit", "oprobit", "tobit", "ivregress", "areg", "codebook",
                    "inspect", "collapse", "assert"));
    static { SAMPLE_RESTRICTED.addAll(TimeSeriesCommands.SAMPLE_RESTRICTED); }
    static { SAMPLE_RESTRICTED.addAll(NonparamCommands.SAMPLE_RESTRICTED); }
    static { SAMPLE_RESTRICTED.addAll(RegressionsCommands.SAMPLE_RESTRICTED); }
    static { SAMPLE_RESTRICTED.addAll(java.util.Arrays.asList("tabstat", "table", "pwcorr")); }
    static { SAMPLE_RESTRICTED.addAll(java.util.Arrays.asList("graph", "kdensity", "qnorm", "pnorm")); }
    static { SAMPLE_RESTRICTED.addAll(java.util.Arrays.asList("esize", "misstable", "roctab", "roccomp",
            "sts", "stsum", "stcox", "demo", "pwmean", "dunntest", "mixed")); }

    public static void execute(String commandLine, ExecutionContext context) {
        executeInternal(commandLine, context, true);
    }

    /** Runs one command; {@code echo} is false for the per-group runs of a {@code by:} prefix. */
    private static void executeInternal(String commandLine, ExecutionContext context, boolean echo) {
        if (commandLine == null || commandLine.trim().isEmpty()) return;
        // Between commands is the cheapest place to notice a stop request.
        context.getInterrupt().check();

        // L.price has to resolve against the current tsset and the current data, both of
        // which the command about to run may itself change, so the index is installed
        // here rather than once at startup.
        ExpressionEvaluator.setTimeSeriesIndex(TimeSeriesIndex.build(
                context.getActiveDataFrame(), context.getPanelSettings()));

        // Macro references are resolved before parsing, so `varname' and $path behave
        // like the text they stand for rather than like unknown tokens.
        String expanded = context.getMacros().expand(commandLine);

        ByPrefix.Parsed byPrefix = ByPrefix.parse(expanded);
        if (byPrefix != null) {
            if (echo) context.log(". " + expanded.trim());
            try {
                ByPrefix.run(byPrefix, context, (line, ctx) -> executeInternal(line, ctx, false));
            } catch (Interrupt.Cancelled cancelled) {
                throw cancelled;
            } catch (Exception e) {
                context.error(e.getMessage() != null ? e.getMessage() : e.toString());
            }
            return;
        }

        if (isScriptConstruct(expanded)) {
            ScriptRunner.runLine(expanded, context);
            return;
        }

        // A user-defined program shadows nothing, but it does have to be looked up before
        // the built-in table so `myreg' does not report itself as unrecognised.
        // Programs are stored under a lower-cased key, matching how this app resolves
        // variable names, so the lookup has to normalise too.
        String programName = firstToken(expanded).toLowerCase(Locale.ROOT);
        if (context.getPrograms().containsKey(programName)) {
            if (echo) context.log(". " + expanded.trim());
            SessionCommands.runProgram(programName, expanded, context);
            return;
        }

        // The weight clause is bracketed and can sit anywhere before the comma, which the
        // parser's comma/if/in splitting does not model; strip it first.
        String[] weight = new String[1];
        expanded = CommandSupport.stripWeightClause(expanded, weight);

        ParsedCommand cmd = CommandParser.parse(expanded);
        if (cmd == null) return;
        cmd.setWeightClause(weight[0]);

        if (echo) context.log(". " + cmd.getRawCommand());

        context.setCurrentCommand(cmd.getRawCommand());
        boolean explaining = cmd.getCommandName().equals("explain");
        boolean failedBefore = context.hasCommandFailed();
        if (!explaining) context.setCommandFailed(false);
        try {
            dispatchWithSample(cmd, context);
        } catch (Interrupt.Cancelled cancelled) {
            // A stop is not a command failure: it has to unwind the whole script rather
            // than be reported and stepped over like an error.
            throw cancelled;
        } catch (Exception e) {
            context.error(e.getMessage() != null ? e.getMessage() : e.toString());
        }
        if (explaining) context.setCommandFailed(failedBefore);
    }

    private static String firstToken(String line) {
        String t = line.trim();
        if (t.startsWith(".")) t = t.substring(1).trim();
        int space = t.indexOf(' ');
        return (space < 0) ? t : t.substring(0, space);
    }

    /**
     * Runs one graph command for a picture in the interface. Unlike {@link #execute} it
     * leaves the session-wide state of the expression evaluator alone, so it is safe while
     * the user's own command is running on another thread.
     */
    public static void drawExample(String commandLine, ExecutionContext context) {
        try {
            dispatch(CommandParser.parse(commandLine), context);
        } catch (Exception e) {
            throw new IllegalStateException(commandLine + ": " + e.getMessage(), e);
        }
    }

    /**
     * Applies the {@code if}/{@code in} sample restriction, then dispatches.
     *
     * <p>The restriction is realised as a filtered copy of the dataset. A command that
     * deliberately replaces the dataset — {@code collapse} — is detected by the frame
     * having changed identity, and its result is kept rather than rolled back.
     */
    private static void dispatchWithSample(ParsedCommand cmd, ExecutionContext context) throws Exception {
        String name = cmd.getCommandName();
        DataFrame df = context.getActiveDataFrame();
        boolean[] restriction = context.getByRestriction();
        boolean hasQualifier = cmd.getIfCondition() != null || cmd.getInRange() != null;

        if (!SAMPLE_RESTRICTED.contains(name) || df == null || df.getRowCount() == 0
                || (!hasQualifier && restriction == null)) {
            dispatch(cmd, context);
            return;
        }

        boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
        if (restriction != null) {
            for (int i = 0; i < mask.length && i < restriction.length; i++) {
                mask[i] &= restriction[i];
            }
        }
        // Zero is an answer to count, not a failure.
        if (CommandSupport.countTrue(mask) == 0 && !name.equals("count")) {
            context.error("no observations\nr(2000);");
            return;
        }

        DataFrame subset = df.copy();
        subset.keepRows(mask);
        context.setActiveDataFrameQuiet(subset);
        try {
            // The qualifiers are already baked into the subset, so the handler must not
            // apply them a second time.
            dispatch(cmd.withoutSampleQualifiers(), context);
        } finally {
            if (context.getActiveDataFrame() == subset) {
                context.setActiveDataFrameQuiet(df);
            }
        }
    }

    private static void dispatch(ParsedCommand cmd, ExecutionContext context) throws Exception {
        {
            String name = cmd.getCommandName();
            switch (name) {
                case "sysuse":
                    handleSysuse(cmd, context);
                    break;
                case "use":
                    handleUse(cmd, context);
                    break;
                case "save":
                    handleSave(cmd, context);
                    break;
                case "pwd":
                    handlePwd(cmd, context);
                    break;
                case "cd":
                    handleCd(cmd, context);
                    break;
                case "dir":
                    handleDir(cmd, context);
                    break;
                case "project":
                    handleProject(cmd, context);
                    break;
                case "mkdir":
                    handleMkdir(cmd, context);
                    break;
                case "theme":
                    handleTheme(cmd, context);
                    break;
                case "welcome":
                    handleWelcome(cmd, context);
                    break;
                case "summarize":
                    handleSummarize(cmd, context);
                    break;
                case "regress":
                    if (RobustDescCommands.interceptRegress(cmd, context)) break;
                    handleRegress(cmd, context);
                    break;
                case "predict":
                    PostEstimationCommands.execute(cmd, context);
                    break;
                case "test":
                    handleTest(cmd, context);
                    break;
                case "ttest":
                    TTestCommand.execute(cmd, context);
                    break;
                case "correlate":
                    handleCorrelate(cmd, context);
                    break;
                case "tabulate":
                    handleTabulate(cmd, context);
                    break;
                case "describe":
                    handleDescribe(cmd, context);
                    break;
                case "list":
                    handleList(cmd, context);
                    break;
                case "generate":
                    handleGenerate(cmd, context);
                    break;
                case "replace":
                    handleReplace(cmd, context);
                    break;
                case "encode":
                    handleEncode(cmd, context);
                    break;
                case "label":
                    LabelCommands.run(cmd, context);
                    break;
                case "drop":
                    handleDrop(cmd, context);
                    break;
                case "keep":
                    handleKeep(cmd, context);
                    break;
                case "sort":
                    handleSort(cmd, context);
                    break;
                case "clear":
                    handleClear(cmd, context);
                    break;
                case "browse":
                case "edit":
                    handleBrowse(cmd, context);
                    break;
                case "scatter":
                    if (!PlotCommands.intercept(cmd, context)) handleScatter(cmd, context);
                    break;
                case "histogram":
                    if (!PlotCommands.intercept(cmd, context)) handleHistogram(cmd, context);
                    break;
                case "line":
                    if (!PlotCommands.intercept(cmd, context)) handleLinePlot(cmd, context);
                    break;
                case "box":
                    if (!PlotCommands.intercept(cmd, context)) handleBoxPlot(cmd, context);
                    break;
                case "cls":
                    if (context.getOutputListener() != null) {
                        context.getOutputListener().onClearConsole();
                    }
                    break;
                case "do":
                case "run":
                    handleDoScript(cmd, context);
                    break;
                case "shortcuts":
                    handleShortcuts(context);
                    break;
                case "help":
                    handleHelp(cmd, context);
                    break;
                case "egen":
                    EgenCommands.execute(cmd, context);
                    break;
                default:
                    if (DataIoCommands.execute(cmd, context)) break;
                    if (PostEstimationCommands.execute(cmd, context)) break;
                    if (DataCommands.execute(cmd, context)) break;
                    if (SessionCommands.execute(cmd, context)) break;
                    if (ModelCommands.execute(cmd, context)) break;
                    if (TimeSeriesCommands.execute(cmd, context)) break;
                    if (NonparamCommands.execute(cmd, context)) break;
                    if (RegressionsCommands.execute(cmd, context)) break;
                    if (RobustDescCommands.execute(cmd, context)) break;
                    if (GraphCommands.execute(cmd, context)) break;
                    if (LearnCommands.execute(cmd, context)) break;
                    if (EffectCommands.execute(cmd, context)) break;
                    if (PowerCommands.execute(cmd, context)) break;
                    if (MissingCommands.execute(cmd, context)) break;
                    if (PairwiseCommands.execute(cmd, context)) break;
                    if (MixedCommands.execute(cmd, context)) break;
                    if (MiCommands.execute(cmd, context)) break;
                    if (RocCommands.execute(cmd, context)) break;
                    if (SurvivalCommands.execute(cmd, context)) break;
                    if (DemoCommands.execute(cmd, context)) break;
                    if (Explain.execute(cmd, context)) break;
                    if (!AdvancedCommands.execute(cmd, context)) {
                        context.error("command " + name + " is unrecognized\nr(199);");
                    }
                    break;
            }
        }
    }

    /** True when the first word of {@code line} names a construct only ScriptRunner can run. */
    static boolean isScriptConstruct(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith(".")) trimmed = trimmed.substring(1).trim();
        if (trimmed.isEmpty()) return false;
        // A block-opening brace always belongs to the script runner.
        if (trimmed.equals("}") || trimmed.equals("{")) return true;
        int space = trimmed.indexOf(' ');
        int colon = trimmed.indexOf(':');
        int end = trimmed.length();
        if (space >= 0) end = Math.min(end, space);
        if (colon >= 0) end = Math.min(end, colon);
        String head = trimmed.substring(0, end).toLowerCase(Locale.ROOT);
        if (head.equals("program")) {
            // Only the define form opens a body. "program list" and "program drop" are
            // ordinary commands, and routing them to the script runner would loop.
            String rest = trimmed.substring(end).trim().toLowerCase(Locale.ROOT);
            if (rest.startsWith(":")) rest = rest.substring(1).trim();
            return !rest.isEmpty() && !rest.startsWith("list") && !rest.startsWith("dir")
                    && !rest.startsWith("drop");
        }
        return SCRIPT_KEYWORDS.contains(head);
    }

    private static void handleSysuse(ParsedCommand cmd, ExecutionContext context) throws Exception {
        List<String> vars = cmd.getVarList();
        String datasetName = (vars.isEmpty()) ? "auto" : vars.get(0).toLowerCase(Locale.ROOT);
        if (datasetName.endsWith(".dta")) datasetName = datasetName.substring(0, datasetName.length() - 4);
        if (datasetName.endsWith(".csv")) datasetName = datasetName.substring(0, datasetName.length() - 4);

        String assetFile = datasetName + ".csv";
        Context ctx = context.getAndroidContext();
        if (ctx == null) {
            context.error("Android context unavailable for loading assets");
            return;
        }

        DataFrame df = CsvManager.loadFromAssets(ctx, assetFile);
        if (datasetName.equals("auto")) {
            df.getProperties().setLabel("1978 Automobile Data");
        } else if (datasetName.equals("census")) {
            df.getProperties().setLabel("1980 Census Data by State");
        } else if (datasetName.equals("nlsw_panel")) {
            df.getProperties().setLabel("Synthetic NLSW-like wage panel, 1970-88");
        } else if (datasetName.equals("tsmacro")) {
            df.getProperties().setLabel("Synthetic quarterly macro data, 1995q1-2024q4");
        } else if (datasetName.equals("clinic")) {
            df.getProperties().setLabel("Synthetic clinical trial, 240 patients");
        }
        context.loadDataFrame(df);
        declareSampleStructure(datasetName, context);
        context.log(String.format(Locale.US, "(%s)", df.getProperties().getLabel()));
    }

    /**
     * Declares the time or panel structure of a bundled dataset, as Stata's own example
     * data arrive already tsset or xtset, so that is not a required first step.
     */
    public static void declareSampleStructure(String datasetName, ExecutionContext context) {
        com.ccs.statisticstudio.help.SampleDatasets sample =
                com.ccs.statisticstudio.help.SampleDatasets.fromName(datasetName);
        if (sample == null || sample.settingsCommand == null) return;
        String[] w = sample.settingsCommand.trim().split("\\s+");
        boolean panel = w[0].equals("xtset") || w.length > 2;
        String panelVar = panel ? w[1] : null;
        String timeVar = panel ? (w.length > 2 ? w[2] : null) : w[1];
        context.setPanelSettings(new com.ccs.statisticstudio.engine.PanelSettings(panelVar, timeVar, 1.0));
    }

    private static void handleSummarize(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> targets = cmd.getVarList();
        if (targets.isEmpty()) {
            targets = df.getColumnNames();
        }

        boolean detail = cmd.hasOption("detail") || cmd.hasOption("d");
        StatEngine engine = context.getStatEngine();

        if (detail && targets.size() == 1) {
            Series s = df.getColumn(targets.get(0));
            if (s == null) {
                context.error("variable " + targets.get(0) + " not found\nr(111);");
                return;
            }
            SummaryResult r = engine.summarize(s, true);
            publishSummaryResults(r, context, true);
            context.log(StatOutputFormatter.formatSummarizeDetail(r));
        } else {
            List<SummaryResult> results = new ArrayList<>();
            for (String v : targets) {
                Series s = df.getColumn(v);
                if (s == null) {
                    context.error("variable " + v + " not found\nr(111);");
                    return;
                }
                if (s.isNumeric()) {
                    results.add(engine.summarize(s, false));
                }
            }
            if (!results.isEmpty()) {
                // Stata leaves r() holding the last variable summarised.
                publishSummaryResults(results.get(results.size() - 1), context, false);
            }
            context.log(StatOutputFormatter.formatSummarize(results));
        }
    }

    /** Fills r() after {@code summarize}, so r(mean) and r(sd) are usable in expressions. */
    private static void publishSummaryResults(SummaryResult r, ExecutionContext context, boolean detail) {
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", r.getObs());
        ret.setR("sum", r.getSum());
        ret.setR("mean", r.getMean());
        ret.setR("sd", r.getStdDev());
        ret.setR("Var", r.getVariance());
        ret.setR("min", r.getMin());
        ret.setR("max", r.getMax());
        ret.setRMacro("varname", r.getVariableName());
        if (detail) {
            ret.setR("skewness", r.getSkewness());
            ret.setR("kurtosis", r.getKurtosis());
            ret.setR("p1", r.getP1());
            ret.setR("p5", r.getP5());
            ret.setR("p10", r.getP10());
            ret.setR("p25", r.getP25());
            ret.setR("p50", r.getP50());
            ret.setR("p75", r.getP75());
            ret.setR("p90", r.getP90());
            ret.setR("p95", r.getP95());
            ret.setR("p99", r.getP99());
        }
    }

    private static void handleRegress(ParsedCommand cmd, ExecutionContext context) {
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

        String depVar = vars.get(0);
        List<String> indepVars = new ArrayList<>(vars.subList(1, vars.size()));

        Series depSeries = df.getColumn(depVar);
        if (depSeries == null) {
            context.error("variable " + depVar + " not found\nr(111);");
            return;
        }
        if (!depSeries.isNumeric()) {
            context.error(depVar + " is a string variable; not allowed in regression\nr(109);");
            return;
        }

        for (String iv : indepVars) {
            // i.rep78 and c.age#i.educ are resolved by DesignMatrix, not by name lookup.
            if (DesignMatrix.isFactorNotation(iv)) continue;
            Series s = df.getColumn(iv);
            if (s == null) {
                context.error("variable " + iv + " not found\nr(111);");
                return;
            }
            if (!s.isNumeric()) {
                context.error(iv + " is a string variable; not allowed in regression\nr(109);");
                return;
            }
        }

        boolean robust = cmd.hasOption("robust") || cmd.hasOption("r");
        String clusterVar = resolveClusterVar(cmd);
        CommandSupport.Weights weights =
                CommandSupport.parseWeights(cmd.getWeightClause(), df, context);
        // A sampling weight makes the model heteroskedastic by construction, so Stata
        // switches to the sandwich estimator whether or not `robust' was typed.
        if (weights != null && weights.impliesRobust()) robust = true;

        RegressionResult r;

        // Clustering, weighting and factor notation all need the design matrix built here
        // rather than inside the engine, which only knows the plain unweighted case.
        boolean needsCore = clusterVar != null || weights != null
                || DesignMatrix.anyFactorNotation(indepVars);

        if (needsCore) {
            // The clustering variable takes part in listwise deletion: an observation
            // whose cluster is unknown cannot be assigned to one, and leaving it in
            // would invent a spurious "missing" cluster.
            List<String> extraVars = new ArrayList<>();
            if (clusterVar != null) extraVars.add(clusterVar);

            DesignMatrix dm = DesignMatrix.build(df, indepVars, depVar, extraVars, null);
            OlsCore.Options opts = new OlsCore.Options().addConstant(true).robust(robust);

            int[] sampleRows = dm.getRowIndices();
            if (clusterVar != null) {
                opts.cluster(buildClusterIds(df, clusterVar, sampleRows));
            }
            if (weights != null) {
                opts.weights(alignWeights(weights, sampleRows));
                opts.frequencyWeights(weights.countsAsObservations());
            }

            r = OlsCore.fit(depVar, dm.getColumnNames(),
                    dm.getColumns().toArray(new double[0][]), dm.extractY(df, depVar), opts);
            if (dm.hasFactorNotation()) r.setLayout(dm.getLayout());
            r.setModelTitle("Linear regression");
            PostEstimationCommands.record(context, "ols", depVar, indepVars, r);
            if (clusterVar != null) {
                r.putExtraLabel("clustvar", clusterVar);
                r.putExtraStat("N_clust", countDistinct(opts.clusterIds));
            }
            if (weights != null) {
                r.putExtraLabel("wtype", weights.kind.getSpelling());
                r.putExtraLabel("wexp", "= " + weights.expression);
            }
            context.setLastRegressionResult(r);
            context.setLastMleFit(null);
            AdvancedCommands.storeEstimationResults(r, context);
            context.log(AdvancedOutputFormatter.formatEstimation(r));
            if (clusterVar != null) {
                context.log(String.format(Locale.US,
                        "Std. err. adjusted for %.0f clusters in %s",
                        r.getExtraStat("N_clust", 0), clusterVar));
            }
            return;
        }

        StatEngine engine = context.getStatEngine();
        r = engine.regress(df, depVar, indepVars, robust);
        PostEstimationCommands.record(context, "ols", depVar, indepVars, r);
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(r, context);
        context.log(StatOutputFormatter.formatRegression(r));
    }

    /** Reads the clustering variable from {@code cluster(id)} or {@code vce(cluster id)}. */
    private static String resolveClusterVar(ParsedCommand cmd) {
        String direct = cmd.getOptionValue("cluster");
        if (direct != null && !direct.trim().isEmpty()) return direct.trim();

        String vce = cmd.getOptionValue("vce");
        if (vce == null) return null;
        String v = vce.trim();
        String lower = v.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("cluster")) return null;
        String rest = v.substring("cluster".length()).trim();
        return rest.isEmpty() ? null : rest.split("[\\s,]+")[0];
    }

    /**
     * Maps the clustering variable onto consecutive integers for the estimation sample.
     *
     * <p>{@code sampleRows} comes from the design matrix, so observations dropped by
     * listwise deletion do not shift the cluster identifiers of the ones that remain.
     */
    private static int[] buildClusterIds(DataFrame df, String clusterVar, int[] sampleRows) {
        Series s = df.getColumn(clusterVar);
        if (s == null) {
            throw new IllegalArgumentException("variable " + clusterVar + " not found\nr(111);");
        }
        Map<String, Integer> seen = new LinkedHashMap<>();
        int[] ids = new int[sampleRows.length];
        for (int i = 0; i < sampleRows.length; i++) {
            int row = sampleRows[i];
            String key = s.isNumeric() ? String.valueOf(s.getDouble(row)) : s.getString(row);
            ids[i] = seen.computeIfAbsent(key, k -> seen.size());
        }
        if (seen.size() < 2) {
            throw new IllegalArgumentException("cluster variable " + clusterVar
                    + " takes only one value; clustered standard errors are undefined\nr(498);");
        }
        return ids;
    }

    /**
     * Restricts the weights to the estimation sample and normalises them.
     *
     * <p>Analytic weights are rescaled to average one, which is the convention that makes
     * a weighted regression's residual variance comparable with an unweighted one's;
     * frequency weights are left as counts.
     */
    private static double[] alignWeights(CommandSupport.Weights weights, int[] sampleRows) {
        double[] out = new double[sampleRows.length];
        double sum = 0.0;
        for (int i = 0; i < sampleRows.length; i++) {
            double w = weights.values[sampleRows[i]];
            if (Double.isNaN(w) || w <= 0) {
                throw new IllegalArgumentException(
                        "weight is missing or non-positive inside the estimation sample\nr(402);");
            }
            out[i] = w;
            sum += w;
        }
        if (!weights.countsAsObservations() && sum > 0) {
            double scale = sampleRows.length / sum;
            for (int i = 0; i < out.length; i++) out[i] *= scale;
        }
        return out;
    }

    private static int countDistinct(int[] ids) {
        java.util.HashSet<Integer> set = new java.util.HashSet<>();
        for (int id : ids) set.add(id);
        return set.size();
    }

    private static void handleTest(ParsedCommand cmd, ExecutionContext context) {
        RegressionResult lastReg = context.getLastRegressionResult();
        if (lastReg == null) {
            context.error("last estimates not found\nr(301);");
            return;
        }

        // Test syntax: test var1 = var2 OR test var = 0 OR test var1 + var2 = 0
        String raw = cmd.getRawCommand();
        int testIdx = raw.toLowerCase(Locale.ROOT).indexOf("test");
        String restriction = raw.substring(testIdx + 4).trim();
        if (restriction.isEmpty()) {
            context.error("syntax: test exp\nr(198);");
            return;
        }

        List<String> indeps = lastReg.getIndepVarNames();
        // Cox regression has no constant, and ancillary parameters may follow the slopes.
        double[] R = new double[Math.max(indeps.size(), lastReg.getCoefficients().length)];
        double r0 = 0.0;

        int eqIdx = restriction.indexOf('=');
        if (eqIdx >= 0) {
            String lhs = restriction.substring(0, eqIdx).trim();
            String rhs = restriction.substring(eqIdx + 1).trim();

            try {
                r0 = Double.parseDouble(rhs);
            } catch (NumberFormatException e) {
                // rhs might be another variable
                int rhsIdx = indeps.indexOf(rhs);
                if (rhsIdx >= 0) {
                    R[rhsIdx] = -1.0;
                }
            }

            int lhsIdx = indeps.indexOf(lhs);
            if (lhsIdx >= 0) {
                R[lhsIdx] = 1.0;
            } else {
                context.error("variable " + lhs + " not found in model\nr(111);");
                return;
            }
        } else {
            // test var (tests var == 0)
            int idx = indeps.indexOf(restriction);
            if (idx >= 0) {
                R[idx] = 1.0;
            } else {
                context.error("variable " + restriction + " not found in model\nr(111);");
                return;
            }
        }

        double[] res = context.getStatEngine().testHypothesis(lastReg, R, r0);
        boolean normal = lastReg.isUseNormalInference();
        double p = normal ? com.ccs.statisticstudio.engine.JavaStatEngine.chiSquarePVal(res[0], res[1]) : res[3];
        context.log(StatOutputFormatter.formatWaldTest(restriction, res[0], res[1], normal ? Double.NaN : res[2], p));
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR(normal ? "chi2" : "F", res[0]);
        ret.setR("df", res[1]);
        if (!normal) ret.setR("df_r", res[2]);
        ret.setR("p", p);
    }

    private static void handleEncode(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList();
        String genVar = cmd.getOptionValue("generate");
        if (genVar == null) genVar = cmd.getOptionValue("gen");

        if (vars.isEmpty() || genVar == null) {
            context.error("syntax: encode varname, generate(newvar)\nr(198);");
            return;
        }

        String strVar = vars.get(0);
        Series s = df.getColumn(strVar);
        if (s == null) {
            context.error("variable " + strVar + " not found\nr(111);");
            return;
        }

        if (df.hasColumn(genVar)) {
            context.error("variable " + genVar + " already defined\nr(110);");
            return;
        }

        int n = df.getRowCount();
        List<String> uniqueVals = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String val = s.getString(i);
            if (!val.equals(".") && !val.isEmpty() && !uniqueVals.contains(val)) {
                uniqueVals.add(val);
            }
        }
        Collections.sort(uniqueVals);

        // A label of this name defined beforehand decides the codes; new texts follow it.
        java.util.TreeMap<Long, String> labels = new java.util.TreeMap<>();
        java.util.Map<Long, String> defined = df.findValueLabelSet(genVar);
        if (defined != null) labels.putAll(defined);
        java.util.Map<String, Long> codes = new java.util.HashMap<>();
        for (java.util.Map.Entry<Long, String> e : labels.entrySet()) codes.putIfAbsent(e.getValue(), e.getKey());
        long next = labels.isEmpty() ? 1 : Math.max(0, labels.lastKey()) + 1;
        for (String text : uniqueVals) {
            if (codes.containsKey(text)) continue;
            codes.put(text, next);
            labels.put(next++, text);
        }
        VariableMeta meta = new VariableMeta(genVar, ColumnType.INTEGER);
        meta.setValueLabelName(genVar);

        Series newSeries = new Series(meta, n);
        for (int i = 0; i < n; i++) {
            String val = s.getString(i);
            Long code = val.equals(".") ? null : codes.get(val);
            newSeries.addDouble(code != null ? code : Double.NaN);
        }

        df.addColumn(newSeries);
        df.defineValueLabelSet(genVar, labels);
        context.setActiveDataFrame(df);
        context.log(String.format(Locale.US, "(%d value labels defined for %s)", uniqueVals.size(), genVar));
    }

    private static void handleCorrelate(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> targets = cmd.getVarList();
        if (targets.isEmpty()) {
            targets = new ArrayList<>();
            for (Series s : df.getColumns()) {
                if (s.isNumeric()) targets.add(s.getName());
            }
        }

        List<String> numericTargets = new ArrayList<>();
        for (String v : targets) {
            Series s = df.getColumn(v);
            if (s == null) {
                context.error("variable " + v + " not found\nr(111);");
                return;
            }
            if (s.isNumeric()) {
                numericTargets.add(v);
            }
        }

        if (numericTargets.size() < 2) {
            context.error("at least 2 numeric variables required for correlate\nr(102);");
            return;
        }

        StatEngine engine = context.getStatEngine();
        CorrelationResult r = engine.correlate(df, numericTargets);
        context.log(StatOutputFormatter.formatCorrelation(r));
        double[][] rho = r.getCorrelationMatrix();
        double[][] p = new double[rho.length][rho.length];
        for (int i = 0; i < rho.length; i++) {
            for (int j = 0; j < i; j++) {
                p[i][j] = com.ccs.statisticstudio.engine.Resampling.correlationPValue(rho[i][j], r.getNObs());
            }
        }
        NonparamCommands.rememberCorrelation(context, cmd, numericTargets, rho, p, false);
    }

    private static void handleTabulate(ParsedCommand cmd, ExecutionContext context) {
        if (NonparamCommands.tabulateStats(cmd, context)) return;
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.error("syntax error: tabulate varname [varname2]\nr(102);");
            return;
        }

        String var1 = vars.get(0);
        String var2 = (vars.size() > 1) ? vars.get(1) : null;

        StatEngine engine = context.getStatEngine();
        boolean missing = NonparamCommands.countsMissing(cmd);
        TabulateResult r = engine.tabulate(df, var1, var2, missing);
        context.log(StatOutputFormatter.formatTabulate(r));
        if (var2 != null) {
            NonparamCommands.rememberTable(cmd, context, NonparamCommands.crosstab(df, var1, var2, missing), Double.NaN, false);
        }
    }

    private static void handleDescribe(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getColumnCount() == 0) {
            context.log("\n(no data in memory)");
            return;
        }
        if (cmd.getVarList().isEmpty()) {
            context.log(StatOutputFormatter.formatDescribe(df));
            return;
        }
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        CommandSupport.requireVars(df, vars);
        context.log(StatOutputFormatter.formatDescribe(df, vars));
    }

    private static void handleList(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList().isEmpty()
                ? df.getColumnNames()
                : CommandSupport.expandVarList(cmd.getVarList(), df);
        CommandSupport.requireVars(df, vars);

        int n = df.getRowCount();
        int[] rows;
        boolean[] restriction = context.getByRestriction();
        if (cmd.getInRange() == null && cmd.getIfCondition() == null && restriction == null) {
            // Without a qualifier only the first ten observations are shown.
            rows = new int[Math.min(n, 10)];
            for (int i = 0; i < rows.length; i++) rows[i] = i;
        } else if (restriction != null) {
            // Under by, an in range counts within the group: by g: list in 1 is each
            // group's first observation.
            int[] group = CommandSupport.selectedRows(java.util.Arrays.copyOf(restriction, n));
            if (cmd.getInRange() != null) {
                if (group.length == 0) return;
                int[] b = CommandSupport.parseInRange(cmd.getInRange(), group.length);
                group = java.util.Arrays.copyOfRange(group, b[0] - 1, b[1]);
            }
            // _n and _N in the condition count within the group, as by sets them up.
            String cond = cmd.getIfCondition();
            int k = 0;
            int[] kept = new int[group.length];
            for (int r : group) {
                if (cond != null) {
                    double v = com.ccs.statisticstudio.parser.ExpressionEvaluator.evaluateForRow(
                            cond, df, r, context.getReturns(), context.getObsContext());
                    if (Double.isNaN(v) || v == 0.0) continue;
                }
                kept[k++] = r;
            }
            rows = java.util.Arrays.copyOf(kept, k);
        } else {
            rows = CommandSupport.selectedRows(CommandSupport.sampleMask(cmd, df, context));
        }

        // Like Stata, nothing is printed when no observation qualifies.
        if (rows.length == 0) return;
        context.log(StatOutputFormatter.formatList(df, vars, rows,
                !cmd.hasOption("nolabel") && !cmd.hasOption("nol")));
    }

    private static void handleGenerate(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        String newVar = cmd.getAssignmentVar();
        String exp = cmd.getAssignmentExp();

        if (newVar == null || exp == null) {
            context.error("syntax error: generate newvar = exp\nr(198);");
            return;
        }

        if (df.hasColumn(newVar)) {
            context.error("variable " + newVar + " already defined\nr(110);");
            return;
        }

        int n = df.getRowCount();
        boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
        boolean[] restriction = context.getByRestriction();
        if (restriction != null) {
            for (int i = 0; i < n && i < restriction.length; i++) mask[i] &= restriction[i];
        }
        ExpressionEvaluator.ObsContext obs = context.getObsContext();

        // A string-valued right-hand side produces a string variable, so
        // `gen tag = upper(make)' does not silently become all-missing.
        if (producesString(exp, df)) {
            Series series = new Series(new VariableMeta(newVar, ColumnType.STRING), n);
            int filled = 0;
            for (int i = 0; i < n; i++) {
                refreshMatchState(cmd, exp, df, i, context, obs);
                String val = mask[i]
                        ? ExpressionEvaluator.evaluateStringForRow(exp, df, i, context.getReturns(), obs)
                        : null;
                series.addString(val != null ? val : "");
                if (val != null && !val.isEmpty()) filled++;
            }
            df.addColumn(series);
            context.setActiveDataFrame(df);
            context.log(String.format(Locale.US, "(%d missing values generated)", (n - filled)));
            return;
        }

        Series series = new Series(new VariableMeta(newVar, ColumnType.NUMERIC), n);
        int generatedCount = 0;

        for (int i = 0; i < n; i++) {
            context.getInterrupt().checkEvery(i);
            if (mask[i]) {
                refreshMatchState(cmd, exp, df, i, context, obs);
                double val = ExpressionEvaluator.evaluateForRow(exp, df, i, context.getReturns(), obs);
                series.addDouble(val);
                if (!Double.isNaN(val)) generatedCount++;
            } else {
                series.addDouble(Double.NaN);
            }
        }

        df.addColumn(series);
        context.setActiveDataFrame(df);
        context.log(String.format(Locale.US, "(%d missing values generated)", (n - generatedCount)));
    }

    /**
     * Re-runs the {@code if} condition for one observation so that {@code regexs} sees
     * that observation's match.
     *
     * <p>{@code gen brand = regexs(1) if regexm(make, "^([A-Za-z]+)")} is the documented
     * way to pull a capture out, and it only works if the {@code regexm} runs immediately
     * before the {@code regexs}. The sample is otherwise worked out in one pass up front,
     * which would leave every observation reading the last row's captures. Only
     * expressions that mention {@code regexs} pay for this.
     */
    private static void refreshMatchState(ParsedCommand cmd, String exp, DataFrame df,
                                          int row, ExecutionContext context,
                                          ExpressionEvaluator.ObsContext obs) {
        String condition = cmd.getIfCondition();
        if (condition == null || exp == null || !exp.contains("regexs")) return;
        ExpressionEvaluator.evaluateForRow(condition, df, row, context.getReturns(), obs);
    }

    /**
     * True when {@code exp} evaluates to text: a quoted literal, a string variable, or a
     * call to one of the string functions.
     */
    static boolean producesString(String exp, DataFrame df) {
        String t = exp.trim();
        if (t.startsWith("\"")) return true;
        Series s = df.getColumn(t);
        if (s != null) return !s.isNumeric();
        int open = t.indexOf('(');
        if (open > 0 && t.endsWith(")")) {
            String fn = t.substring(0, open).trim().toLowerCase(Locale.ROOT);
            return STRING_FUNCTIONS.contains(fn);
        }
        // A concatenation is textual when either side is.
        int plus = t.lastIndexOf('+');
        if (plus > 0 && plus < t.length() - 1) {
            return producesString(t.substring(0, plus), df) || producesString(t.substring(plus + 1), df);
        }
        return false;
    }

    private static final java.util.Set<String> STRING_FUNCTIONS = new java.util.HashSet<>(
            java.util.Arrays.asList("substr", "upper", "strupper", "lower", "strlower", "trim",
                    "strtrim", "ltrim", "rtrim", "proper", "string", "word", "subinstr",
                    "regexs", "regexr"));

    private static void handleReplace(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        String targetVar = cmd.getAssignmentVar();
        String exp = cmd.getAssignmentExp();

        if (targetVar == null || exp == null) {
            context.error("syntax error: replace var = exp\nr(198);");
            return;
        }

        Series s = df.getColumn(targetVar);
        if (s == null) {
            context.error("variable " + targetVar + " not found\nr(111);");
            return;
        }

        int n = df.getRowCount();
        int changedCount = 0;
        boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
        boolean[] restriction = context.getByRestriction();
        if (restriction != null) {
            for (int i = 0; i < n && i < restriction.length; i++) mask[i] &= restriction[i];
        }
        ExpressionEvaluator.ObsContext obs = context.getObsContext();

        if (!s.isNumeric()) {
            for (int i = 0; i < n; i++) {
                if (!mask[i]) continue;
                String newVal = ExpressionEvaluator.evaluateStringForRow(exp, df, i, context.getReturns(), obs);
                String oldVal = s.getString(i);
                String effective = (newVal != null) ? newVal : "";
                if (!effective.equals(oldVal)) {
                    s.setString(i, effective);
                    changedCount++;
                }
            }
            context.log(String.format(Locale.US, "(%d real changes made)", changedCount));
            return;
        }

        for (int i = 0; i < n; i++) {
            context.getInterrupt().checkEvery(i);
            if (mask[i]) {
                double newVal = ExpressionEvaluator.evaluateForRow(exp, df, i, context.getReturns(), obs);
                double oldVal = s.getDouble(i);
                if (Double.isNaN(oldVal) != Double.isNaN(newVal) || Math.abs(oldVal - newVal) > 1e-9) {
                    s.setDouble(i, newVal);
                    changedCount++;
                }
            }
        }
        context.log(String.format(Locale.US, "(%d real changes made)", changedCount));
    }

    /**
     * {@code drop} removes variables when given names and observations when given an
     * {@code if}/{@code in} qualifier. Stata rejects mixing the two, because
     * {@code drop price if foreign} has no sensible meaning.
     */
    private static void handleDrop(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null) return;
        boolean hasQualifier = cmd.getIfCondition() != null || cmd.getInRange() != null;
        List<String> vars = cmd.getVarList();

        if (hasQualifier) {
            if (!vars.isEmpty()) {
                context.error("may not drop variables and observations in one command\nr(198);");
                return;
            }
            boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
            int removed = df.dropRows(mask);
            context.setActiveDataFrame(df);
            context.log(String.format(Locale.US, "(%d observation%s deleted)",
                    removed, removed == 1 ? "" : "s"));
            return;
        }

        if (vars.isEmpty()) {
            context.error("syntax error: drop varlist | drop if exp\nr(100);");
            return;
        }
        if (vars.size() == 1 && vars.get(0).equalsIgnoreCase("_all")) {
            context.loadDataFrame(new DataFrame("untitled"));
            return;
        }
        List<String> expanded = CommandSupport.expandVarList(vars, df);
        CommandSupport.requireVars(df, expanded);
        for (String v : expanded) {
            df.dropColumn(v);
        }
        context.setActiveDataFrame(df);
    }

    private static void handleKeep(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null) return;
        boolean hasQualifier = cmd.getIfCondition() != null || cmd.getInRange() != null;
        List<String> vars = cmd.getVarList();

        if (hasQualifier) {
            if (!vars.isEmpty()) {
                context.error("may not keep variables and observations in one command\nr(198);");
                return;
            }
            boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
            int removed = df.keepRows(mask);
            context.setActiveDataFrame(df);
            context.log(String.format(Locale.US, "(%d observation%s deleted)",
                    removed, removed == 1 ? "" : "s"));
            return;
        }

        if (vars.isEmpty()) {
            context.error("syntax error: keep varlist | keep if exp\nr(100);");
            return;
        }
        List<String> expanded = CommandSupport.expandVarList(vars, df);
        CommandSupport.requireVars(df, expanded);
        df.keepColumns(expanded);
        context.setActiveDataFrame(df);
    }

    private static void handleSort(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) return;
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.error("syntax error: sort varlist\nr(100);");
            return;
        }
        List<String> keys = CommandSupport.expandVarList(vars, df);
        CommandSupport.requireVars(df, keys);
        // Stata's sort is always ascending and always stable; gsort is the one that
        // accepts a leading minus for descending order.
        df.sortBy(keys, new boolean[keys.size()]);
        context.setActiveDataFrame(df);
    }

    private static void handleClear(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = new DataFrame("untitled");
        context.loadDataFrame(df);
        context.setLastRegressionResult(null);
        // Postestimation rebuilds the design from the data, so estimates that outlive
        // their dataset would silently predict from the wrong variables.
        context.setLastModelFit(null);
        context.setLastMleFit(null);
    }

    private static void handleBrowse(ParsedCommand cmd, ExecutionContext context) {
        if (context.getOutputListener() != null) {
            context.getOutputListener().onBrowseRequested();
        }
    }

    private static void handleScatter(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax: scatter yvar xvar\nr(102);");
            return;
        }

        String yVar = vars.get(0);
        String xVar = vars.get(1);

        double slope = 0.0;
        double intercept = 0.0;
        try {
            List<String> indeps = new ArrayList<>();
            indeps.add(xVar);
            RegressionResult reg = context.getStatEngine().regress(df, yVar, indeps);
            slope = reg.getCoefficients()[0];
            intercept = reg.getCoefficients()[1];
        } catch (Exception ignored) {}

        // Kept so that graph export can write this plot too.
        context.setLastGraphSpec(com.ccs.statisticstudio.graph.LegacyGraphs.build(df, "scatter", yVar, xVar, slope, intercept));
        if (context.getOutputListener() != null) {
            context.getOutputListener().onGraphRequested("scatter", yVar, xVar, slope, intercept);
        }
    }

    private static void handleHistogram(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.error("syntax: histogram varname\nr(102);");
            return;
        }

        String var = vars.get(0);
        // Kept so that graph export can write this plot too.
        context.setLastGraphSpec(com.ccs.statisticstudio.graph.LegacyGraphs.build(df, "histogram", null, var, 0, 0));
        if (context.getOutputListener() != null) {
            context.getOutputListener().onGraphRequested("histogram", null, var, 0, 0);
        }
    }

    private static void handleLinePlot(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax: line yvar xvar\nr(102);");
            return;
        }

        String yVar = vars.get(0);
        String xVar = vars.get(1);

        // Kept so that graph export can write this plot too.
        context.setLastGraphSpec(com.ccs.statisticstudio.graph.LegacyGraphs.build(df, "line", yVar, xVar, 0, 0));
        if (context.getOutputListener() != null) {
            context.getOutputListener().onGraphRequested("line", yVar, xVar, 0, 0);
        }
    }

    private static void handleBoxPlot(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.error("syntax: box varname\nr(102);");
            return;
        }

        String var = vars.get(0);
        // Kept so that graph export can write this plot too.
        context.setLastGraphSpec(com.ccs.statisticstudio.graph.LegacyGraphs.build(df, "box", null, var, 0, 0));
        if (context.getOutputListener() != null) {
            context.getOutputListener().onGraphRequested("box", null, var, 0, 0);
        }
    }

    private static void handlePwd(ParsedCommand cmd, ExecutionContext context) {
        File dir = context.getWorkingDir();
        context.log(dir.getAbsolutePath());
    }

    private static void handleCd(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            handlePwd(cmd, context);
            return;
        }

        String target = vars.get(0);
        Context androidCtx = context.getAndroidContext();
        if (androidCtx != null) {
            List<Project> projects = ProjectManager.getProjects(androidCtx);
            for (Project p : projects) {
                if (p.getName().equalsIgnoreCase(target)) {
                    ProjectManager.setActiveProject(androidCtx, p);
                    context.setProject(p);
                    context.log("switched to project: " + p.getName() + "\n" + p.getProjectDir().getAbsolutePath());
                    return;
                }
            }
        }

        File targetDir = new File(context.getWorkingDir(), target);
        if (targetDir.exists() && targetDir.isDirectory()) {
            context.log(targetDir.getAbsolutePath());
        } else {
            context.error("directory or project '" + target + "' not found\nr(170);");
        }
    }

    private static void handleDir(ParsedCommand cmd, ExecutionContext context) {
        File dir = context.getWorkingDir();
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            context.log("Directory: " + dir.getAbsolutePath() + "\n(empty directory)");
            return;
        }

        SimpleDateFormat sdf = new SimpleDateFormat("dd-MMM-yy HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder();
        sb.append("Directory: ").append(dir.getAbsolutePath()).append("\n");
        sb.append(String.format(Locale.US, "%-8s  %-15s  %s\n", "Size", "Modified", "File Name"));
        sb.append("--------------------------------------------------\n");

        int fileCount = 0;
        int dirCount = 0;
        for (File f : files) {
            if (f.isHidden()) continue;
            String sizeStr;
            if (f.isDirectory()) {
                sizeStr = "<dir>";
                dirCount++;
            } else {
                long bytes = f.length();
                fileCount++;
                if (bytes < 1024) sizeStr = bytes + "B";
                else if (bytes < 1024 * 1024) sizeStr = String.format(Locale.US, "%.1fK", bytes / 1024.0);
                else sizeStr = String.format(Locale.US, "%.1fM", bytes / (1024.0 * 1024.0));
            }
            String dateStr = sdf.format(new Date(f.lastModified()));
            sb.append(String.format(Locale.US, "%-8s  %-15s  %s\n", sizeStr, dateStr, f.getName()));
        }
        sb.append("--------------------------------------------------\n");
        sb.append(String.format(Locale.US, "(%d files, %d dirs)\n", fileCount, dirCount));
        context.log(sb.toString());
    }

    private static void handleMkdir(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.error("syntax: mkdir dirname\nr(100);");
            return;
        }
        File newDir = new File(context.getWorkingDir(), vars.get(0));
        if (newDir.mkdirs()) {
            context.log("directory " + newDir.getName() + " created");
        } else {
            context.error("could not create directory " + vars.get(0) + "\nr(693);");
        }
    }

    private static void handleSave(ParsedCommand cmd, ExecutionContext context) throws Exception {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getColumnCount() == 0) {
            context.error("no dataset in memory\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList();
        String fileName = vars.isEmpty() ? (df.getProperties().getName() + ".csv") : vars.get(0);
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".csv") && !fileName.toLowerCase(Locale.ROOT).endsWith(".dta")) {
            fileName += ".csv";
        }

        File targetFile = (new File(fileName).isAbsolute() ? new File(fileName) : new File(context.getWorkingDir(), fileName));
        boolean replace = cmd.getOptions().contains("replace");
        if (targetFile.exists() && !replace) {
            context.error("file " + targetFile.getName() + " already exists\nr(602);");
            return;
        }

        if (fileName.toLowerCase(Locale.ROOT).endsWith(".dta")) {
            DtaWriter.write(df, targetFile);
        } else {
            CsvManager.exportToFile(df, targetFile);
        }
        String cleanName = fileName.replaceAll("(?i)\\.csv$", "").replaceAll("(?i)\\.dta$", "");
        df.getProperties().setName(cleanName);
        df.getProperties().setFilename(fileName);
        context.log("file " + targetFile.getName() + " saved (" + df.getRowCount() + " obs, " + df.getColumnCount() + " vars)");
    }

    private static void handleUse(ParsedCommand cmd, ExecutionContext context) throws Exception {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.error("syntax: use filename [, clear]\nr(100);");
            return;
        }

        String fileName = vars.get(0);
        if (!fileName.contains(".")) {
            // Prefer the native binary format when both exist, as Stata does.
            File dtaCandidate = new File(context.getWorkingDir(), fileName + ".dta");
            fileName += dtaCandidate.exists() ? ".dta" : ".csv";
        }

        File targetFile = (new File(fileName).isAbsolute() ? new File(fileName) : new File(context.getWorkingDir(), fileName));
        if (!targetFile.exists()) {
            // Check project root or assets
            Context ctx = context.getAndroidContext();
            if (ctx != null) {
                File rootDir = ProjectManager.getRootDirectory(ctx);
                File candidate = new File(rootDir, fileName);
                if (candidate.exists()) {
                    targetFile = candidate;
                }
            }
        }

        if (!targetFile.exists()) {
            context.error("file " + fileName + " not found\nr(601);");
            return;
        }

        DataFrame df = DtaReader.isDtaFile(targetFile)
                ? DtaReader.read(targetFile)
                : CsvManager.loadFromFile(targetFile);
        context.loadDataFrame(df);
        context.log("(" + df.getProperties().getName() + ", " + df.getRowCount() + " obs, " + df.getColumnCount() + " vars)");
    }

    private static void handleProject(ParsedCommand cmd, ExecutionContext context) {
        Context ctx = context.getAndroidContext();
        if (ctx == null) {
            context.error("Android context unavailable for project operations");
            return;
        }

        List<String> vars = cmd.getVarList();
        String sub = vars.isEmpty() ? "list" : vars.get(0).toLowerCase(Locale.ROOT);

        switch (sub) {
            case "list": {
                List<Project> projects = ProjectManager.getProjects(ctx);
                Project active = ProjectManager.getActiveProject(ctx);
                StringBuilder sb = new StringBuilder();
                sb.append("Statistics Studio Projects (").append(ProjectManager.getRootDirectory(ctx).getAbsolutePath()).append("):\n");
                sb.append(String.format(Locale.US, "%-3s %-25s  %-16s  %s\n", "Act", "Project Name", "Modified", "Files"));
                sb.append("----------------------------------------------------------------------\n");
                for (Project p : projects) {
                    boolean isActive = active != null && p.getName().equalsIgnoreCase(active.getName());
                    sb.append(String.format(Locale.US, "%-3s %-25s  %-16s  %d files\n",
                            isActive ? "*" : " ",
                            p.getName(),
                            p.getLastModifiedFormatted(),
                            p.getFileCount()));
                }
                sb.append("----------------------------------------------------------------------\n");
                context.log(sb.toString());
                break;
            }
            case "create": {
                if (vars.size() < 2) {
                    context.error("syntax: project create \"Project Name\"\nr(100);");
                    return;
                }
                String name = vars.get(1);
                try {
                    Project p = ProjectManager.createProject(ctx, name, "", true);
                    context.setProject(p);
                    context.log("project '" + p.getName() + "' created and activated.\nLocation: " + p.getProjectDir().getAbsolutePath());
                } catch (ProjectManager.ProjectOperationException e) {
                    context.error(ProjectMessages.error(ctx, e));
                }
                break;
            }
            case "switch":
            case "open": {
                if (vars.size() < 2) {
                    context.error("syntax: project switch \"Project Name\"\nr(100);");
                    return;
                }
                String name = vars.get(1);
                List<Project> projects = ProjectManager.getProjects(ctx);
                for (Project p : projects) {
                    if (p.getName().equalsIgnoreCase(name)) {
                        ProjectManager.setActiveProject(ctx, p);
                        context.setProject(p);
                        context.log("switched to project: " + p.getName());
                        return;
                    }
                }
                context.error("project '" + name + "' not found\nr(111);");
                break;
            }
            case "delete": {
                if (vars.size() < 2) {
                    context.error("syntax: project delete \"Project Name\"\nr(100);");
                    return;
                }
                String name = vars.get(1);
                List<Project> projects = ProjectManager.getProjects(ctx);
                for (Project p : projects) {
                    if (p.getName().equalsIgnoreCase(name)) {
                        ProjectManager.deleteProject(ctx, p);
                        context.log("project '" + name + "' deleted.");
                        return;
                    }
                }
                context.error("project '" + name + "' not found\nr(111);");
                break;
            }
            default:
                context.error("unknown project subcommand '" + sub + "'. Use: list, create, switch, delete");
                break;
        }
    }

    private static void handleDoScript(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.log("\n(running do-file from editor...)");
            return;
        }

        String doName = vars.get(0);
        if (!doName.toLowerCase(Locale.ROOT).endsWith(".do")) {
            doName += ".do";
        }

        File scriptFile = (new File(doName).isAbsolute() ? new File(doName) : new File(context.getWorkingDir(), doName));
        if (!scriptFile.exists()) {
            context.error("file " + doName + " not found\nr(601);");
            return;
        }

        context.log("\n. do \"" + doName + "\"");
        try (BufferedReader br = new BufferedReader(new FileReader(scriptFile))) {
            StringBuilder script = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                script.append(line).append('\n');
            }
            // ScriptRunner owns comment stripping, line continuation, macros and loops.
            ScriptRunner.run(script.toString(), context);
            context.log("end of do-file");
        } catch (Exception e) {
            context.error("Error executing do-file: " + e.getMessage());
        }
    }

    private static void handleTheme(ParsedCommand cmd, ExecutionContext context) {
        String rest = cmd.getVarList().isEmpty() ? "" : cmd.getVarList().get(0).trim();
        if (rest.isEmpty() || rest.equalsIgnoreCase("list")) {
            com.ccs.statisticstudio.theme.ThemeManager.AppTheme current =
                    com.ccs.statisticstudio.theme.ThemeManager.getTheme(context.getAndroidContext());
            StringBuilder sb = new StringBuilder();
            sb.append("\nStatistics Studio Themes:\n");
            sb.append("-------------------------------------------------------------\n");
            sb.append("Current theme: ").append(current.getTitle()).append(" [").append(current.getCode()).append("]\n\n");
            sb.append("Available themes:\n");
            for (com.ccs.statisticstudio.theme.ThemeManager.AppTheme t : com.ccs.statisticstudio.theme.ThemeManager.AppTheme.values()) {
                String marker = (t == current) ? " * " : "   ";
                sb.append(String.format(Locale.US, "%s%-10s : %s - %s\n", marker, t.getCode(), t.getTitle(), t.getDescription()));
            }
            sb.append("\nSyntax: theme <dark | light | amoled | classic | system>\n");
            context.log(sb.toString());
            return;
        }

        com.ccs.statisticstudio.theme.ThemeManager.AppTheme target =
                com.ccs.statisticstudio.theme.ThemeManager.AppTheme.fromCode(rest);
        com.ccs.statisticstudio.theme.ThemeManager.setTheme(context.getAndroidContext(), target);
        context.log("Theme switched to: " + target.getTitle() + " (" + target.getCode() + ")");

        if (context.getAndroidContext() instanceof android.app.Activity) {
            android.app.Activity act = (android.app.Activity) context.getAndroidContext();
            if (!act.isFinishing()) {
                // Commands run off the main thread, where an activity must not be recreated.
                act.runOnUiThread(act::recreate);
            }
        }
    }

    private static void handleWelcome(ParsedCommand cmd, ExecutionContext context) {
        if (context.getAndroidContext() != null) {
            android.content.Intent intent = new android.content.Intent(context.getAndroidContext(), com.ccs.statisticstudio.ui.WelcomeActivity.class);
            context.getAndroidContext().startActivity(intent);
            context.log("Opening Welcome & Project Workspace screen...");
        }
    }

    private static void handleHelp(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        if (!vars.isEmpty() && vars.get(0).equalsIgnoreCase("shortcuts")) {
            handleShortcuts(context);
            return;
        }

        // "help <command>" prints the full reference page when one exists.
        if (!vars.isEmpty()) {
            String topic = CommandParser.canonicalizeCommand(vars.get(0));
            String page = AdvancedHelp.page(topic);
            if (page == null) {
                page = AdvancedHelp.page(vars.get(0));
            }
            // Aliases such as bysort, restore or pwd share a page with their family.
            String resolved = com.ccs.statisticstudio.help.HelpCatalog.resolveName(vars.get(0));
            if (page == null && resolved != null) {
                page = AdvancedHelp.page(resolved);
            }
            if (page != null) {
                // The related pages close the page, so the console can link onward.
                com.ccs.statisticstudio.help.HelpCatalog catalog =
                        com.ccs.statisticstudio.help.HelpCatalog.get("en");
                com.ccs.statisticstudio.help.HelpTopic t =
                        catalog.find(resolved != null ? resolved : topic);
                if (t != null) page = page + catalog.renderConsoleSeeAlso(t);
                context.log(page);
                return;
            }
        }

        StringBuilder sb = new StringBuilder();
        // The categorised index comes first: it is the part that leads somewhere.
        sb.append(com.ccs.statisticstudio.help.HelpCatalog.get("en").renderConsoleIndex());
        sb.append("\nStatistics Studio Quick Help:\n");
        sb.append("-------------------------------------------------------------\n");
        sb.append("  shortcuts                       - View full keyboard & mouse shortcuts cheat sheet\n");
        sb.append("  welcome                         - Open Welcome & Project Workspace screen\n");
        sb.append("  theme [name]                    - Set or list UI themes (dark, light, amoled, classic, system)\n");
        sb.append("  project list | create | switch  - Project workspace management\n");
        sb.append("  pwd                             - Print working directory (project path)\n");
        sb.append("  dir [or ls]                     - List files in current project folder\n");
        sb.append("  cd [project_or_dir]             - Change project or working directory\n");
        sb.append("  save filename [, replace]       - Save current dataset as CSV\n");
        sb.append("  use filename [, clear]          - Load dataset from project\n");
        sb.append("  do script.do                    - Execute do-file script\n");
        sb.append("  sysuse auto                     - Load 1978 Automobile dataset\n");
        sb.append("  sysuse nlsw_panel | tsmacro     - Synthetic wage panel | quarterly macro series\n");
        sb.append("  sysuse clinic                   - Synthetic trial with missing values and time to relapse\n");
        sb.append("  summarize [vars] [, detail]     - Descriptive summary stats\n");
        sb.append("  regress dep indep [, robust]    - OLS (with Huber-White robust SE)\n");
        sb.append("  predict newvar [, xb|resid]     - Post-estimation predictions\n");
        sb.append("  test var1 = var2                - Wald test of linear hypothesis\n");
        sb.append("  ttest var == #                  - One-sample Student's t-test\n");
        sb.append("  ttest var, by(group) [unequal]  - Two-sample t-test (Welch)\n");
        sb.append("  correlate [vars]                - Pearson correlation matrix\n");
        sb.append("  tabulate var [var2]             - 1-way / 2-way table with Chi2\n");
        sb.append("  encode strvar, gen(newvar)      - Convert string to labeled factor\n");
        sb.append("  label variable var \"text\"       - Assign variable label\n");
        sb.append("  label define name # \"text\"      - Name the codes of a variable\n");
        sb.append("  label values varlist name        - Show those names instead of codes\n");
        sb.append("  generate newvar = exp           - Create variable with log, sqrt, exp\n");
        sb.append("  replace var = exp [if ...]      - Modify variable values\n");
        sb.append("  scatter y x [, over(g) by(g)]   - Scatter plot; colours or panels by group\n");
        sb.append("  histogram x                     - Frequency distribution histogram\n");
        sb.append("  box x [, over(g)]               - Box-and-whisker plot, one box per group\n");
        sb.append("  browse                          - Interactive spreadsheet editor\n");
        sb.append(AdvancedHelp.summary());
        sb.append("-------------------------------------------------------------\n");
        context.log(sb.toString());
    }

    private static void handleShortcuts(ExecutionContext context) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n=============================================================\n");
        sb.append("  STATISTICS STUDIO - KEYBOARD & MOUSE SHORTCUTS GUIDE\n");
        sb.append("=============================================================\n\n");
        sb.append("  [Terminal & Command Line]\n");
        sb.append("    Enter                     Execute current command\n");
        sb.append("    Up / Down Arrows          Browse previous / next command history\n");
        sb.append("    Tab                       Autocomplete command keywords & variables\n");
        sb.append("    Ctrl + Enter              Execute command\n");
        sb.append("    Ctrl + L                  Clear terminal screen (cls)\n");
        sb.append("    Ctrl + H                  Show Command History review sheet\n");
        sb.append("    Ctrl + K / F1             Show Shortcuts dialog\n");
        sb.append("    Ctrl + Q                  Open help for the command at the cursor\n");
        sb.append("    Long-press a command      Open its help page\n");
        sb.append("    Ctrl + Plus / Minus       Zoom In / Out font size (8sp - 30sp)\n");
        sb.append("    Ctrl + 0                  Reset font size to default\n\n");
        sb.append("  [Navigation & Workspaces]\n");
        sb.append("    Ctrl + B                  Open Data Browser spreadsheet\n");
        sb.append("    Ctrl + D                  Open / Run Do-File script editor\n");
        sb.append("    Ctrl + P                  Switch active project\n");
        sb.append("    Ctrl + O                  Import CSV dataset into project\n");
        sb.append("    Ctrl + S                  Save current dataset / script\n");
        sb.append("    Ctrl + T                  Switch theme (Dark / Light / AMOLED / Classic)\n");
        sb.append("    Ctrl + W                  Open Welcome / Project screen\n\n");
        sb.append("  [Mouse & Touchpad Gestures]\n");
        sb.append("    Mouse Wheel Scroll        Smooth vertical scrolling across outputs\n");
        sb.append("    Horizontal Wheel / Shift  Smooth horizontal scrolling for tables & chips\n");
        sb.append("    Ctrl + Mouse Wheel        Dynamically zoom font size in Terminal, Browser, & Do-File\n");
        sb.append("    Right-Click (Secondary)   Context menu (Copy, Clear, Zoom, Edit Cell, Delete Row)\n");
        sb.append("    Hover Cursor              Hand pointer for all buttons, chips, and table cells\n");
        sb.append("=============================================================\n");
        context.log(sb.toString());
    }
}
