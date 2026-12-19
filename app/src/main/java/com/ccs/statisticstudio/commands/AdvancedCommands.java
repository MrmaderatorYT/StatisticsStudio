package com.ccs.statisticstudio.commands;

import android.content.Context;

import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.data.DataTransform;
import com.ccs.statisticstudio.data.DtaReader;
import com.ccs.statisticstudio.data.DtaWriter;
import com.ccs.statisticstudio.engine.EstimatesStore;
import com.ccs.statisticstudio.engine.MarginsResult;
import com.ccs.statisticstudio.engine.MleEstimator;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.PanelEstimator;
import com.ccs.statisticstudio.engine.PanelSettings;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.graph.GraphExport;
import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.TwowayBuilder;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.ui.AdvancedOutputFormatter;
import com.ccs.statisticstudio.ui.EsttabFormatter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Handlers for the commands layered on top of the original command set: panel data,
 * binary-choice models, marginal effects, dataset transformation, stored estimates,
 * publication tables and multi-layer graphics.
 *
 * <p>{@link CommandDispatcher} delegates here from its {@code default} branch, so these
 * commands participate in the same parsing, error reporting and {@code r()}/{@code e()}
 * bookkeeping as the built-in ones, without turning the dispatcher's switch into a
 * thousand-line block.
 */
public final class AdvancedCommands {

    private AdvancedCommands() {
    }

    /**
     * Runs {@code cmd} if it names one of the commands implemented here.
     *
     * @return {@code true} when the command was recognised and handled
     */
    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        switch (cmd.getCommandName()) {
            case "xtset": handleXtset(cmd, context); return true;
            case "tsset": handleTsset(cmd, context); return true;
            case "xtdescribe": handleXtdescribe(cmd, context); return true;
            case "xtreg": handleXtreg(cmd, context); return true;
            case "hausman": handleHausman(cmd, context); return true;
            case "logit": handleBinaryChoice(cmd, context, MleEstimator.Link.LOGIT); return true;
            case "probit": handleBinaryChoice(cmd, context, MleEstimator.Link.PROBIT); return true;
            case "merge": handleMerge(cmd, context); return true;
            case "append": handleAppend(cmd, context); return true;
            case "reshape": handleReshape(cmd, context); return true;
            case "collapse": handleCollapse(cmd, context); return true;
            case "estimates": handleEstimates(cmd, context); return true;
            case "esttab":
            case "outreg2": handleEsttab(cmd, context); return true;
            case "twoway": handleTwoway(cmd, context); return true;
            case "lfit":
            case "qfit":
            case "lfitci":
            case "qfitci": handleStandaloneFit(cmd, context); return true;
            case "graph": handleGraph(cmd, context); return true;
            case "display": handleDisplay(cmd, context); return true;
            case "return": handleReturnList(cmd, context, false); return true;
            case "ereturn": handleReturnList(cmd, context, true); return true;
            default: return false;
        }
    }

    // =====================================================================
    // Panel data
    // =====================================================================

    private static void handleXtset(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();

        if (vars.isEmpty()) {
            PanelSettings existing = context.getPanelSettings();
            if (existing == null) {
                context.error("data are not xtset\nr(459);");
                return;
            }
            context.log(AdvancedOutputFormatter.formatXtset(existing, existing.buildStructure(df, null)));
            return;
        }

        String panelVar = vars.get(0);
        String timeVar = (vars.size() > 1) ? vars.get(1) : null;

        if (!df.hasColumn(panelVar)) {
            context.error("variable " + panelVar + " not found\nr(111);");
            return;
        }
        if (timeVar != null && !df.hasColumn(timeVar)) {
            context.error("variable " + timeVar + " not found\nr(111);");
            return;
        }

        double delta = 1.0;
        String deltaOpt = cmd.getOptionValue("delta");
        if (deltaOpt != null) {
            try {
                delta = Double.parseDouble(deltaOpt.trim());
            } catch (NumberFormatException e) {
                context.error("invalid delta() value \"" + deltaOpt + "\"\nr(198);");
                return;
            }
        }

        PanelSettings ps = new PanelSettings(panelVar, timeVar, delta);
        String duplicate = ps.findDuplicateKey(df);
        if (duplicate != null) {
            context.error(duplicate + "\nr(451);");
            return;
        }

        PanelSettings.Structure st = ps.buildStructure(df, null);
        context.setPanelSettings(ps);
        context.log(AdvancedOutputFormatter.formatXtset(ps, st));

        context.getReturns().clearR();
        context.getReturns().setRMacro("panelvar", panelVar);
        context.getReturns().setRMacro("timevar", timeVar != null ? timeVar : "");
        context.getReturns().setR("N_g", st.nGroups);
    }

    /**
     * Declares the data to be a time series: one time variable, no panel.
     *
     * <p>Sharing {@link #handleXtset} would read the single argument as a panel
     * identifier and make every period its own group, so the two stay separate even
     * though they end in the same settings object.
     */
    private static void handleTsset(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();

        if (vars.isEmpty()) {
            PanelSettings existing = context.getPanelSettings();
            if (existing == null || !existing.hasTimeVar()) {
                context.error("data are not tsset\nr(459);");
                return;
            }
            context.log(AdvancedOutputFormatter.formatTsset(existing, df));
            return;
        }

        // tsset panelvar timevar is the panel form and means the same as xtset.
        String timeVar = (vars.size() > 1) ? vars.get(1) : vars.get(0);
        String panelVar = (vars.size() > 1) ? vars.get(0) : null;

        if (panelVar != null && !df.hasColumn(panelVar)) {
            context.error("variable " + panelVar + " not found\nr(111);");
            return;
        }
        if (!df.hasColumn(timeVar)) {
            context.error("variable " + timeVar + " not found\nr(111);");
            return;
        }
        if (!df.getColumn(timeVar).isNumeric()) {
            context.error("time variable " + timeVar + " must be numeric\nr(198);");
            return;
        }

        double delta = 1.0;
        String deltaOpt = cmd.getOptionValue("delta");
        if (deltaOpt != null) {
            try {
                delta = Double.parseDouble(deltaOpt.trim());
            } catch (NumberFormatException e) {
                context.error("invalid delta() value \"" + deltaOpt + "\"\nr(198);");
                return;
            }
        }

        PanelSettings ps = new PanelSettings(panelVar, timeVar, delta);
        String duplicate = ps.findDuplicateKey(df);
        if (duplicate != null) {
            context.error(duplicate + "\nr(451);");
            return;
        }

        context.setPanelSettings(ps);
        context.log(AdvancedOutputFormatter.formatTsset(ps, df));

        context.getReturns().clearR();
        context.getReturns().setRMacro("timevar", timeVar);
        context.getReturns().setRMacro("panelvar", panelVar != null ? panelVar : "");
    }

    private static void handleXtdescribe(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        PanelSettings ps = requirePanel(context);
        PanelSettings.Structure st = ps.buildStructure(df, null);
        context.log(AdvancedOutputFormatter.formatXtdescribe(ps, st));

        context.getReturns().clearR();
        context.getReturns().setR("N", st.nObs);
        context.getReturns().setR("N_g", st.nGroups);
        context.getReturns().setR("min", st.tMin);
        context.getReturns().setR("avg", st.tAvg);
        context.getReturns().setR("max", st.tMax);
    }

    private static void handleXtreg(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        PanelSettings ps = requirePanel(context);

        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax: xtreg depvar indepvars [, fe | re | be]\nr(102);");
            return;
        }

        String depVar = vars.get(0);
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));

        boolean robust = cmd.hasOption("robust") || cmd.hasOption("r");
        boolean clusterPanel = cmd.hasOption("cluster") || cmd.getOptionValue("vce") != null;
        String clusterVar = cmd.getOptionValue("cluster");
        if (clusterVar != null && !clusterVar.equalsIgnoreCase(ps.getPanelVar())) {
            context.error("only clustering on the panel variable (" + ps.getPanelVar() + ") is supported\nr(198);");
            return;
        }
        clusterPanel = clusterPanel || clusterVar != null;

        RegressionResult r;
        if (cmd.hasOption("be") || cmd.hasOption("between")) {
            r = PanelEstimator.between(df, depVar, indep, ps);
        } else if (cmd.hasOption("re") || cmd.hasOption("random")) {
            r = PanelEstimator.randomEffects(df, depVar, indep, ps, robust, clusterPanel);
        } else {
            // Stata's default for xtreg is the random-effects estimator, but fixed
            // effects is what a user typing xtreg on a mobile console almost always
            // wants, so it is required to be explicit either way.
            if (!cmd.hasOption("fe") && !cmd.hasOption("fixed")) {
                context.error("specify an estimator: xtreg depvar indepvars, fe | re | be\nr(198);");
                return;
            }
            r = PanelEstimator.fixedEffects(df, depVar, indep, ps, robust, clusterPanel);
        }

        PostEstimationCommands.record(context, r.getEstimatorKind(), depVar, indep, r);
        context.setLastMleFit(null);
        storeEstimationResults(r, context);
        context.log(AdvancedOutputFormatter.formatEstimation(r));
    }

    private static void handleHausman(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax: hausman name_consistent name_efficient\nr(198);");
            return;
        }

        EstimatesStore store = context.getEstimates();
        EstimatesStore.StoredModel consistent = store.get(vars.get(0));
        EstimatesStore.StoredModel efficient = store.get(vars.get(1));
        if (consistent == null) {
            context.error("estimation result " + vars.get(0)
                    + " not found; run the model then \"estimates store " + vars.get(0) + "\"\nr(111);");
            return;
        }
        if (efficient == null) {
            context.error("estimation result " + vars.get(1)
                    + " not found; run the model then \"estimates store " + vars.get(1) + "\"\nr(111);");
            return;
        }

        PanelEstimator.HausmanResult h = PanelEstimator.hausman(
                consistent.result, efficient.result, consistent.name, efficient.name);
        context.log(AdvancedOutputFormatter.formatHausman(h));

        context.getReturns().clearR();
        context.getReturns().setR("chi2", h.chi2);
        context.getReturns().setR("df", h.df);
        context.getReturns().setR("p", h.pValue);
    }

    // =====================================================================
    // Binary choice models
    // =====================================================================

    private static void handleBinaryChoice(ParsedCommand cmd, ExecutionContext context,
                                           MleEstimator.Link link) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax: " + link.getKind() + " depvar indepvars [, robust]\nr(102);");
            return;
        }

        String depVar = vars.get(0);
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));
        boolean robust = cmd.hasOption("robust") || cmd.hasOption("r");

        MleEstimator.Fit fit = MleEstimator.fit(df, depVar, indep, link, robust);
        ModelFit record = PostEstimationCommands.record(context, link.getKind(), depVar, indep, fit.result);
        // Binary outcomes are recorded so predict, pr(outcome) can name them.
        record.outcomes = new double[]{0.0, 1.0};
        context.setLastMleFit(fit);
        storeEstimationResults(fit.result, context);
        context.log(AdvancedOutputFormatter.formatEstimation(fit.result));
    }

    // =====================================================================
    // Data transformation
    // =====================================================================

    private static void handleMerge(ParsedCommand cmd, ExecutionContext context) throws Exception {
        DataFrame master = requireData(context);
        List<String> tokens = new ArrayList<>(cmd.getVarList());

        int usingIdx = indexOfIgnoreCase(tokens, "using");
        if (usingIdx < 0 || usingIdx == tokens.size() - 1) {
            context.error("syntax: merge 1:1|1:m|m:1 keyvars using filename\nr(198);");
            return;
        }

        String fileName = tokens.get(usingIdx + 1);
        List<String> head = tokens.subList(0, usingIdx);
        if (head.isEmpty()) {
            context.error("syntax: merge 1:1|1:m|m:1 keyvars using filename\nr(198);");
            return;
        }

        DataTransform.MergeType type = DataTransform.MergeType.parse(head.get(0));
        List<String> keyVars;
        if (type != null) {
            keyVars = new ArrayList<>(head.subList(1, head.size()));
        } else {
            // Stata's older syntax omitted the match type; treat it as m:m.
            type = DataTransform.MergeType.MANY_TO_MANY;
            keyVars = new ArrayList<>(head);
        }
        if (keyVars.isEmpty()) {
            context.error("merge requires at least one key variable\nr(198);");
            return;
        }

        DataFrame using = loadDataset(fileName, context);
        if (using == null) return;

        String mergeVar = cmd.hasOption("nogenerate") || cmd.hasOption("nogen") ? null : "_merge";
        String genOpt = cmd.getOptionValue("generate");
        if (genOpt == null) genOpt = cmd.getOptionValue("gen");
        if (genOpt != null) mergeVar = genOpt.trim();

        if (mergeVar != null && master.hasColumn(mergeVar)) {
            context.error("variable " + mergeVar + " already defined; use nogenerate or generate(newvar)\nr(110);");
            return;
        }

        List<String> keepUsing = null;
        String keepUsingOpt = cmd.getOptionValue("keepusing");
        if (keepUsingOpt != null) {
            keepUsing = Arrays.asList(keepUsingOpt.trim().split("\\s+"));
        }

        DataTransform.MergeReport report = new DataTransform.MergeReport();
        DataFrame merged = DataTransform.merge(master, using, keyVars, type, mergeVar, keepUsing, report);

        // keep(match) and friends restrict which provenance codes survive.
        String keepOpt = cmd.getOptionValue("keep");
        if (keepOpt != null && mergeVar != null) {
            merged = filterByMergeCode(merged, mergeVar, keepOpt);
        }

        context.setActiveDataFrame(merged);
        context.log(AdvancedOutputFormatter.formatMergeReport(report));

        context.getReturns().clearR();
        context.getReturns().setR("N", merged.getRowCount());
        context.getReturns().setR("N_matched", report.matched);
        context.getReturns().setR("N_master", report.masterOnly);
        context.getReturns().setR("N_using", report.usingOnly);
    }

    /** Applies {@code keep(match master using)} by dropping the unwanted {@code _merge} codes. */
    private static DataFrame filterByMergeCode(DataFrame df, String mergeVar, String keepSpec) {
        boolean keepMaster = false;
        boolean keepUsing = false;
        boolean keepMatch = false;
        for (String token : keepSpec.trim().split("[\\s,]+")) {
            String t = token.trim().toLowerCase(Locale.US);
            if (t.equals("master") || t.equals("1")) keepMaster = true;
            else if (t.equals("using") || t.equals("2")) keepUsing = true;
            else if (t.equals("match") || t.equals("matched") || t.equals("3")) keepMatch = true;
        }
        if (!keepMaster && !keepUsing && !keepMatch) return df;

        Series codes = df.getColumn(mergeVar);
        if (codes == null) return df;

        boolean[] keep = new boolean[df.getRowCount()];
        for (int i = 0; i < keep.length; i++) {
            int code = (int) Math.round(codes.getDouble(i));
            keep[i] = (code == 1 && keepMaster) || (code == 2 && keepUsing) || (code == 3 && keepMatch);
        }
        return subsetRows(df, keep);
    }

    private static void handleAppend(ParsedCommand cmd, ExecutionContext context) throws Exception {
        DataFrame base = requireData(context);
        List<String> tokens = new ArrayList<>(cmd.getVarList());
        int usingIdx = indexOfIgnoreCase(tokens, "using");
        if (usingIdx < 0 || usingIdx == tokens.size() - 1) {
            context.error("syntax: append using filename\nr(198);");
            return;
        }

        DataFrame addition = loadDataset(tokens.get(usingIdx + 1), context);
        if (addition == null) return;

        int before = base.getRowCount();
        DataFrame combined = DataTransform.append(base, addition);
        context.setActiveDataFrame(combined);
        context.log(String.format(Locale.US, "(%d observations appended; %d total)",
                combined.getRowCount() - before, combined.getRowCount()));

        context.getReturns().clearR();
        context.getReturns().setR("N", combined.getRowCount());
    }

    private static void handleReshape(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.error("syntax: reshape long|wide stubs, i(idvars) j(jvar)\nr(198);");
            return;
        }

        String direction = vars.get(0).toLowerCase(Locale.US);
        List<String> stubs = new ArrayList<>(vars.subList(1, vars.size()));

        String iOpt = cmd.getOptionValue("i");
        String jOpt = cmd.getOptionValue("j");
        if (iOpt == null) {
            context.error("option i() required\nr(198);");
            return;
        }
        List<String> idVars = Arrays.asList(iOpt.trim().split("\\s+"));

        int obsBefore = df.getRowCount();
        int varsBefore = df.getColumnCount();
        DataFrame out;

        if (direction.equals("long")) {
            if (jOpt == null) {
                context.error("option j() required for reshape long\nr(198);");
                return;
            }
            out = DataTransform.reshapeLong(df, stubs, idVars, jOpt.trim().split("\\s+")[0]);
        } else if (direction.equals("wide")) {
            if (jOpt == null) {
                context.error("option j() required for reshape wide\nr(198);");
                return;
            }
            out = DataTransform.reshapeWide(df, stubs, idVars, jOpt.trim().split("\\s+")[0]);
        } else {
            context.error("reshape requires long or wide\nr(198);");
            return;
        }

        context.setActiveDataFrame(out);
        context.log(AdvancedOutputFormatter.formatReshapeReport(direction, obsBefore, varsBefore,
                out.getRowCount(), out.getColumnCount(), jOpt.trim()));
    }

    private static void handleCollapse(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);

        // collapse keeps its statistic names in parentheses ahead of each varlist,
        // which the generic option parser would strip, so the raw text is re-read here.
        String raw = cmd.getRawCommand().trim();
        int comma = findTopLevelComma(raw);
        String body = (comma >= 0) ? raw.substring(0, comma) : raw;
        body = body.replaceFirst("(?i)^\\s*collapse\\b", "").trim();

        List<DataTransform.CollapseSpec> specs = parseCollapseSpecs(body);
        if (specs.isEmpty()) {
            context.error("syntax: collapse (stat) varlist [, by(groupvars)]\nr(198);");
            return;
        }

        String byOpt = cmd.getOptionValue("by");
        List<String> byVars = (byOpt != null)
                ? Arrays.asList(byOpt.trim().split("\\s+"))
                : new ArrayList<>();

        DataFrame out = DataTransform.collapse(df, specs, byVars);
        context.setActiveDataFrame(out);
        context.log(String.format(Locale.US, "(collapsed to %d observations, %d variables)",
                out.getRowCount(), out.getColumnCount()));

        context.getReturns().clearR();
        context.getReturns().setR("N", out.getRowCount());
    }

    /** Parses {@code (mean) price mpg (sd) weight} into one spec per variable. */
    private static List<DataTransform.CollapseSpec> parseCollapseSpecs(String body) {
        List<DataTransform.CollapseSpec> specs = new ArrayList<>();
        DataTransform.Stat current = DataTransform.Stat.MEAN;

        int i = 0;
        while (i < body.length()) {
            char c = body.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '(') {
                int close = body.indexOf(')', i);
                if (close < 0) break;
                DataTransform.Stat parsed = DataTransform.Stat.parse(body.substring(i + 1, close));
                if (parsed != null) current = parsed;
                i = close + 1;
                continue;
            }
            int end = i;
            while (end < body.length() && !Character.isWhitespace(body.charAt(end)) && body.charAt(end) != '(') {
                end++;
            }
            String token = body.substring(i, end).trim();
            i = end;
            if (token.isEmpty()) continue;

            // "newname = oldname" renames the collapsed variable.
            String target = null;
            String source = token;
            int eq = token.indexOf('=');
            if (eq > 0) {
                target = token.substring(0, eq).trim();
                source = token.substring(eq + 1).trim();
            }
            if (!source.isEmpty()) {
                specs.add(new DataTransform.CollapseSpec(current, source, target));
            }
        }
        return specs;
    }

    // =====================================================================
    // Stored estimates and publication tables
    // =====================================================================

    private static void handleEstimates(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        String sub = vars.isEmpty() ? "dir" : vars.get(0).toLowerCase(Locale.US);
        EstimatesStore store = context.getEstimates();

        switch (sub) {
            case "store": {
                if (vars.size() < 2) {
                    context.error("syntax: estimates store name\nr(198);");
                    return;
                }
                RegressionResult last = context.getLastRegressionResult();
                if (last == null) {
                    context.error("last estimates not found\nr(301);");
                    return;
                }
                store.store(vars.get(1), last, cmd.getRawCommand());
                context.log("(results " + vars.get(1) + " are stored)");
                return;
            }
            case "dir":
            case "list": {
                context.log(AdvancedOutputFormatter.formatEstimatesDir(store.list()));
                return;
            }
            case "drop": {
                if (vars.size() < 2) {
                    context.error("syntax: estimates drop name [name ...]\nr(198);");
                    return;
                }
                for (int i = 1; i < vars.size(); i++) {
                    if (!store.drop(vars.get(i))) {
                        context.error("estimation result " + vars.get(i) + " not found\nr(111);");
                        return;
                    }
                }
                context.log("");
                return;
            }
            case "clear": {
                store.clear();
                context.log("");
                return;
            }
            case "restore": {
                if (vars.size() < 2) {
                    context.error("syntax: estimates restore name\nr(198);");
                    return;
                }
                EstimatesStore.StoredModel m = store.get(vars.get(1));
                if (m == null) {
                    context.error("estimation result " + vars.get(1) + " not found\nr(111);");
                    return;
                }
                context.setLastRegressionResult(m.result);
                storeEstimationResults(m.result, context);
                context.log("(results " + m.name + " are active now)");
                return;
            }
            default:
                context.error("unknown estimates subcommand \"" + sub
                        + "\"; use store, dir, drop, clear or restore\nr(198);");
        }
    }

    private static void handleEsttab(ParsedCommand cmd, ExecutionContext context) throws Exception {
        EstimatesStore store = context.getEstimates();
        List<String> tokens = new ArrayList<>(cmd.getVarList());

        int usingIdx = indexOfIgnoreCase(tokens, "using");
        String outFile = null;
        if (usingIdx >= 0) {
            if (usingIdx == tokens.size() - 1) {
                context.error("syntax: esttab [names] using filename [, ...]\nr(198);");
                return;
            }
            outFile = tokens.get(usingIdx + 1);
            tokens = new ArrayList<>(tokens.subList(0, usingIdx));
        }

        List<EstimatesStore.StoredModel> models;
        if (tokens.isEmpty()) {
            models = store.list();
            if (models.isEmpty()) {
                context.error("no stored estimates; use \"estimates store name\" first\nr(301);");
                return;
            }
        } else {
            models = store.resolve(tokens);
        }

        EsttabFormatter.Options opts = new EsttabFormatter.Options();
        if (cmd.hasOption("t") || cmd.hasOption("tstat")) {
            opts.uncertainty = EsttabFormatter.Uncertainty.T_STATISTIC;
        } else if (cmd.hasOption("p") || cmd.hasOption("pvalue")) {
            opts.uncertainty = EsttabFormatter.Uncertainty.P_VALUE;
        }
        opts.stars = !cmd.hasOption("nostar");

        String bOpt = cmd.getOptionValue("b");
        if (bOpt != null) {
            try {
                opts.decimals = Math.max(0, Math.min(8, Integer.parseInt(bOpt.trim())));
            } catch (NumberFormatException ignored) {
                // Keep the default precision when the option is not a number.
            }
        }
        String titleOpt = cmd.getOptionValue("title");
        if (titleOpt != null) opts.title = stripQuotes(titleOpt);
        String mtitles = cmd.getOptionValue("mtitles");
        if (mtitles != null) {
            for (String h : stripQuotes(mtitles).split("\\s+")) {
                if (!h.isEmpty()) opts.customHeaders.add(h);
            }
        }

        if (outFile == null) {
            context.log(EsttabFormatter.formatText(models, opts));
            return;
        }

        String lower = outFile.toLowerCase(Locale.US);
        String content;
        if (lower.endsWith(".tex")) {
            content = EsttabFormatter.formatLatex(models, opts);
        } else if (lower.endsWith(".csv")) {
            content = EsttabFormatter.formatCsv(models, opts);
        } else {
            content = EsttabFormatter.formatText(models, opts);
        }

        File target = new File(context.getWorkingDir(), outFile);
        if (target.exists() && !cmd.hasOption("replace")) {
            context.error("file " + target.getName() + " already exists; specify replace\nr(602);");
            return;
        }
        writeText(target, content);
        context.log("(output written to " + target.getName() + ")");
    }

    // =====================================================================
    // Graphics
    // =====================================================================

    private static void handleTwoway(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);

        // The parenthesised plot list must be read from the raw command: the generic
        // tokeniser would flatten the parentheses that separate one plot from the next.
        String raw = cmd.getRawCommand().trim();
        int comma = findTopLevelComma(raw);
        String body = (comma >= 0) ? raw.substring(0, comma) : raw;
        body = body.replaceFirst("(?i)^\\s*twoway\\b", "").trim();

        List<String> plots = TwowayBuilder.splitPlots(body);
        if (plots.isEmpty()) {
            context.error("syntax: twoway (plottype y x) [(plottype y x) ...]\nr(198);");
            return;
        }

        GraphSpec spec = TwowayBuilder.build(df, plots);
        applyGraphOptions(cmd, spec);
        context.showGraph(spec);
        context.log("(graph with " + spec.getLayers().size() + " layer(s) drawn)");
    }

    /** {@code lfit y x} on its own is shorthand for {@code twoway (lfit y x)}. */
    private static void handleStandaloneFit(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax: " + cmd.getCommandName() + " yvar xvar\nr(102);");
            return;
        }

        List<String> plots = new ArrayList<>();
        plots.add("scatter " + vars.get(0) + " " + vars.get(1));
        plots.add(cmd.getCommandName() + " " + vars.get(0) + " " + vars.get(1));

        GraphSpec spec = TwowayBuilder.build(df, plots);
        applyGraphOptions(cmd, spec);
        context.showGraph(spec);
        context.log("(graph with " + spec.getLayers().size() + " layer(s) drawn)");
    }

    private static void applyGraphOptions(ParsedCommand cmd, GraphSpec spec) {
        String title = cmd.getOptionValue("title");
        if (title != null) spec.setTitle(stripQuotes(title));
        String subtitle = cmd.getOptionValue("subtitle");
        if (subtitle != null) spec.setSubtitle(stripQuotes(subtitle));
        String xtitle = cmd.getOptionValue("xtitle");
        if (xtitle != null) spec.setXTitle(stripQuotes(xtitle));
        String ytitle = cmd.getOptionValue("ytitle");
        if (ytitle != null) spec.setYTitle(stripQuotes(ytitle));
        String note = cmd.getOptionValue("note");
        if (note != null) spec.setNote(stripQuotes(note));
        if (cmd.hasOption("nolegend")) spec.setShowLegend(false);
    }

    private static final String GRAPH_EXPORT_SYNTAX =
            "syntax: graph export filename.{png|svg|pdf} [, width(#) height(#) scale(#) dpi(#)"
                    + " background(none|white|theme|#RRGGBB) scheme(name) linewidth(#) fontscale(#)"
                    + " legend(bottom|top|right|off) nogrid replace]\nr(198);";

    /** {@code graph export figure.png, width(1920) background(none) scheme(okabeito) replace}. */
    private static void handleGraph(ParsedCommand cmd, ExecutionContext context) throws Exception {
        List<String> vars = cmd.getVarList();
        String sub = vars.isEmpty() ? "" : vars.get(0).toLowerCase(Locale.US);

        if (!sub.equals("export") || vars.size() < 2) {
            context.error(GRAPH_EXPORT_SYNTAX);
            return;
        }

        GraphSpec spec = context.getLastGraphSpec();
        if (spec == null) {
            context.error("no graph in memory; draw one with twoway first\nr(301);");
            return;
        }

        String fileName = stripQuotes(vars.get(1));
        GraphExport.Host host = GraphExport.getHost();
        // Defaults follow the user's rendering settings, except that a figure bound for a
        // document starts on white rather than on whatever theme the app is showing.
        GraphStyle base = (host != null) ? host.defaultStyle().copy() : new GraphStyle();
        if (base.background == GraphStyle.Background.THEME) {
            base.background = GraphStyle.Background.WHITE;
        }

        GraphExportOptions options;
        try {
            options = GraphExportOptions.fromCommand(fileName, cmd::getOptionValue, cmd::hasOption, base);
        } catch (IllegalArgumentException e) {
            context.error(e.getMessage() + "\nr(198);");
            return;
        }
        if (options.format != GraphExportOptions.Format.SVG && host == null) {
            context.error(options.format.getExtension().toUpperCase(Locale.US)
                    + " export is not available here; use a .svg filename\nr(198);");
            return;
        }

        File target = new File(fileName);
        if (!target.isAbsolute()) target = new File(context.getWorkingDir(), fileName);
        if (target.exists() && !cmd.hasOption("replace")) {
            context.error("file " + target.getName() + " already exists; specify replace\nr(602);");
            return;
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            context.error("could not create directory " + parent.getName() + "\nr(603);");
            return;
        }

        boolean dark = host != null && host.isDarkTheme();
        try (java.io.OutputStream out = new java.io.BufferedOutputStream(new java.io.FileOutputStream(target))) {
            GraphExport.write(spec, options, dark, out);
        }
        String formatName = options.format.getExtension().toUpperCase(Locale.US);
        context.log("(file " + target.getName() + " written in " + formatName + " format, "
                + options.width + "x" + options.height
                + (options.style.background == GraphStyle.Background.TRANSPARENT ? ", transparent" : "")
                + ")");
    }

    // =====================================================================
    // Stored-result inspection
    // =====================================================================

    private static void handleDisplay(ParsedCommand cmd, ExecutionContext context) {
        String raw = cmd.getRawCommand().trim();
        String body = raw.replaceFirst("(?i)^\\s*(display|dis|di)\\b", "").trim();
        if (body.isEmpty()) {
            context.log("");
            return;
        }

        StringBuilder out = new StringBuilder();
        // display takes a sequence of quoted strings and expressions separated by spaces.
        for (String piece : splitDisplayArguments(body)) {
            String p = piece.trim();
            if (p.isEmpty()) continue;
            if (p.startsWith("\"") && p.endsWith("\"") && p.length() >= 2) {
                out.append(p, 1, p.length() - 1);
            } else {
                double v = ExpressionEvaluator.evaluateScalar(p, context.getActiveDataFrame(),
                        context.getReturns());
                out.append(com.ccs.statisticstudio.parser.MacroManager.formatMacroNumber(v));
            }
        }
        context.log(out.toString());
    }

    private static List<String> splitDisplayArguments(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
                current.append(c);
                if (!inQuotes) {
                    out.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }
            if (inQuotes) {
                current.append(c);
                continue;
            }
            if (c == '(') depth++;
            if (c == ')') depth--;
            if (Character.isWhitespace(c) && depth == 0) {
                if (current.length() > 0) {
                    out.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }
            current.append(c);
        }
        if (current.length() > 0) out.add(current.toString());
        return out;
    }

    private static void handleReturnList(ParsedCommand cmd, ExecutionContext context, boolean eClass) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty() || !vars.get(0).equalsIgnoreCase("list")) {
            context.error("syntax: " + (eClass ? "ereturn" : "return") + " list\nr(198);");
            return;
        }

        ReturnContext returns = context.getReturns();
        Map<String, Double> scalars = eClass ? returns.getEScalars() : returns.getRScalars();
        Map<String, String> macros = eClass ? returns.getEMacros() : returns.getRMacros();
        String prefix = eClass ? "e" : "r";

        StringBuilder sb = new StringBuilder("\n");
        if (scalars.isEmpty() && macros.isEmpty()) {
            sb.append("(no ").append(prefix).append("() results stored)\n");
            context.log(sb.toString());
            return;
        }

        if (!macros.isEmpty()) {
            sb.append("macros:\n");
            for (Map.Entry<String, String> entry : macros.entrySet()) {
                sb.append(String.format(Locale.US, "%22s : \"%s\"%n",
                        prefix + "(" + entry.getKey() + ")", entry.getValue()));
            }
            sb.append('\n');
        }
        if (!scalars.isEmpty()) {
            sb.append("scalars:\n");
            for (Map.Entry<String, Double> entry : scalars.entrySet()) {
                sb.append(String.format(Locale.US, "%22s = %s%n",
                        prefix + "(" + entry.getKey() + ")",
                        com.ccs.statisticstudio.parser.MacroManager.formatMacroNumber(entry.getValue())));
            }
        }
        context.log(sb.toString());
    }

    // =====================================================================
    // Shared helpers
    // =====================================================================

    /**
     * Publishes an estimation result into {@code e()}, so that later commands and
     * expressions can read {@code e(N)}, {@code e(r2)}, {@code _b[mpg]} and friends.
     */
    public static void storeEstimationResults(RegressionResult r, ExecutionContext context) {
        ReturnContext ret = context.getReturns();
        ret.clearE();
        ret.setE("N", r.getNObs());
        ret.setE("df_m", r.getDfModel());
        ret.setE("df_r", r.getDfResidual());
        ret.setE("r2", r.getR2());
        ret.setE("r2_a", r.getAdjR2());
        ret.setE("F", r.getFStat());
        ret.setE("p", r.getProbF());
        ret.setE("rmse", r.getRootMse());
        ret.setE("mss", r.getSsModel());
        ret.setE("rss", r.getSsResidual());
        ret.setE("tss", r.getSsTotal());
        for (Map.Entry<String, Double> extra : r.getExtraStats().entrySet()) {
            ret.setE(extra.getKey(), extra.getValue());
        }

        ret.setEMacro("depvar", r.getDepVarName());
        ret.setEMacro("cmd", r.getEstimatorKind());
        ret.setEMacro("title", r.getModelTitle());
        for (Map.Entry<String, String> extra : r.getExtraLabels().entrySet()) {
            ret.setEMacro(extra.getKey(), extra.getValue());
        }

        // _b[name] and _se[name] are stored flat so the expression evaluator can find them.
        List<String> names = r.getIndepVarNames();
        for (int i = 0; i < names.size(); i++) {
            ret.setE("b_" + names.get(i).toLowerCase(Locale.US), r.getCoefficients()[i]);
            ret.setE("se_" + names.get(i).toLowerCase(Locale.US), r.getStdErrors()[i]);
        }
        if (r.hasConstant()) {
            int c = names.size();
            ret.setE("b__cons", r.getCoefficients()[c]);
            ret.setE("se__cons", r.getStdErrors()[c]);
        }

        double[][] cov = r.getCovMatrix();
        ret.setEMatrix("V", cov);
        ret.setEMatrix("b", new double[][]{r.getCoefficients()});
    }

    private static DataFrame requireData(ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            throw new IllegalStateException("no dataset loaded\nr(111);");
        }
        return df;
    }

    private static PanelSettings requirePanel(ExecutionContext context) {
        PanelSettings ps = context.getPanelSettings();
        if (ps == null) {
            throw new IllegalStateException("data are not xtset; run \"xtset panelvar timevar\" first\nr(459);");
        }
        return ps;
    }

    /** Loads a {@code using} dataset, accepting both {@code .dta} and {@code .csv}. */
    private static DataFrame loadDataset(String fileName, ExecutionContext context) throws Exception {
        File target = resolveFile(fileName, context);
        if (target == null) {
            context.error("file " + fileName + " not found\nr(601);");
            return null;
        }
        if (DtaReader.isDtaFile(target)) {
            return DtaReader.read(target);
        }
        return CsvManager.loadFromFile(target);
    }

    /** Resolves a filename against the project directory, then the workspace root. */
    static File resolveFile(String fileName, ExecutionContext context) {
        String name = stripQuotes(fileName);
        File direct = new File(name);
        if (direct.isAbsolute() && direct.exists()) return direct;

        File inWorkingDir = new File(context.getWorkingDir(), name);
        if (inWorkingDir.exists()) return inWorkingDir;

        // Try the conventional extensions before giving up.
        for (String ext : new String[]{".dta", ".csv"}) {
            File candidate = new File(context.getWorkingDir(), name + ext);
            if (candidate.exists()) return candidate;
        }

        Context androidCtx = context.getAndroidContext();
        if (androidCtx != null) {
            File root = ProjectManager.getRootDirectory(androidCtx);
            File inRoot = new File(root, name);
            if (inRoot.exists()) return inRoot;
            for (String ext : new String[]{".dta", ".csv"}) {
                File candidate = new File(root, name + ext);
                if (candidate.exists()) return candidate;
            }
        }
        return null;
    }

    /** Saves the active dataset as {@code .dta} or {@code .csv} according to the extension. */
    static void saveDataset(DataFrame df, File target) throws Exception {
        if (target.getName().toLowerCase(Locale.US).endsWith(".dta")) {
            DtaWriter.write(df, target);
        } else {
            CsvManager.exportToFile(df, target);
        }
    }

    private static DataFrame subsetRows(DataFrame df, boolean[] keep) {
        DataFrame out = new DataFrame(df.getProperties().getName());
        out.setProperties(df.getProperties());
        int n = 0;
        for (boolean b : keep) {
            if (b) n++;
        }
        for (Series src : df.getColumns()) {
            Series dst = new Series(src.getMeta(), n);
            for (int i = 0; i < keep.length; i++) {
                if (!keep[i]) continue;
                if (dst.isNumeric()) {
                    dst.addDouble(src.getDouble(i));
                } else {
                    dst.addString(src.getString(i));
                }
            }
            out.addColumn(dst);
        }
        out.setRowCount(n);
        return out;
    }

    private static void writeText(File target, String content) throws Exception {
        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(target), StandardCharsets.UTF_8)) {
            writer.write(content);
        }
    }

    private static int indexOfIgnoreCase(List<String> list, String target) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).equalsIgnoreCase(target)) return i;
        }
        return -1;
    }

    static String stripQuotes(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    /** Index of the comma that starts the option list, ignoring commas inside parentheses. */
    static int findTopLevelComma(String s) {
        int depth = 0;
        boolean inQuotes = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (!inQuotes) {
                if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == ',' && depth == 0) return i;
            }
        }
        return -1;
    }
}
