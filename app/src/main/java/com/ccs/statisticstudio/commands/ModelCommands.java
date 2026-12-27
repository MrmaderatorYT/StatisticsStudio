package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.ChoiceModels;
import com.ccs.statisticstudio.engine.CountModels;
import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.LinearModels;
import com.ccs.statisticstudio.engine.MultipleComparisons;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.AdvancedOutputFormatter;
import com.ccs.statisticstudio.ui.ModelOutputFormatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The estimation commands beyond OLS, panel and binary choice: counts
 * ({@code poisson}, {@code nbreg}), censored data ({@code tobit}), ordered and
 * multinomial outcomes ({@code ologit}, {@code oprobit}, {@code mlogit}), instrumental
 * variables ({@code ivregress}), absorbed effects ({@code areg}) and analysis of
 * variance ({@code oneway}, {@code anova}).
 *
 * <p>This layer only parses syntax and hands results to the formatter; the numerics live
 * in the engine package, where they are testable without a command line.
 */
public final class ModelCommands {

    private ModelCommands() {
    }

    /**
     * Runs {@code cmd} if it names one of the commands implemented here.
     *
     * @return {@code true} when the command was recognised and handled
     */
    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        switch (cmd.getCommandName()) {
            case "poisson": handleCount(cmd, context, false); return true;
            case "nbreg": handleCount(cmd, context, true); return true;
            case "tobit": handleTobit(cmd, context); return true;
            case "ologit": handleOrdered(cmd, context, ChoiceModels.OrderedLink.LOGIT); return true;
            case "oprobit": handleOrdered(cmd, context, ChoiceModels.OrderedLink.PROBIT); return true;
            case "mlogit": handleMultinomial(cmd, context); return true;
            case "ivregress": handleIvregress(cmd, context); return true;
            case "areg": handleAreg(cmd, context); return true;
            case "oneway": handleOneway(cmd, context); return true;
            case "anova": handleAnova(cmd, context); return true;
            default: return false;
        }
    }

    // =====================================================================
    // Count models
    // =====================================================================

    private static void handleCount(ParsedCommand cmd, ExecutionContext context, boolean negBin) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax error: " + (negBin ? "nbreg" : "poisson")
                    + " depvar indepvars [, robust exposure(var)]\nr(102);");
            return;
        }
        String depVar = vars.get(0);
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));
        validate(df, depVar, indep);

        boolean robust = wantsRobust(cmd);
        double[] exposure = resolveExposure(cmd, df, context);

        CountModels.Fit fit = negBin
                ? CountModels.negativeBinomial(df, depVar, indep, robust, exposure)
                : CountModels.poisson(df, depVar, indep, robust, exposure);

        ModelFit record = PostEstimationCommands.record(context,
                negBin ? "nbreg" : "poisson", depVar, indep, fit.result);
        if (negBin) record.alpha = fit.result.getExtraStat("alpha", Double.NaN);
        record.offset = fullSampleOffset(exposure, df);
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(fit.result, context);
        context.log(ModelOutputFormatter.formatCountModel(fit.result));
    }

    /**
     * Resolves {@code exposure(var)} or {@code offset(var)}.
     *
     * <p>{@code exposure()} takes a variable measured in the natural units of the
     * denominator and logs it; {@code offset()} takes a value that is already on the log
     * scale. Confusing the two silently changes the model, so both are supported
     * explicitly rather than treated as synonyms.
     */
    private static double[] resolveExposure(ParsedCommand cmd, DataFrame df, ExecutionContext context) {
        String exposureVar = cmd.getOptionValue("exposure");
        String offsetVar = cmd.getOptionValue("offset");
        if (exposureVar == null && offsetVar == null) return null;

        String name = (exposureVar != null) ? exposureVar : offsetVar;
        Series s = CommandSupport.requireNumeric(df, name.trim());
        int n = df.getRowCount();
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double v = s.getDouble(i);
            // The engine takes exposure on the natural scale and logs it, so an offset
            // has to be exponentiated first to survive the round trip unchanged.
            out[i] = (exposureVar != null) ? v : Math.exp(v);
        }
        return out;
    }

    private static void handleTobit(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax error: tobit depvar indepvars, ll(#) | ul(#)\nr(102);");
            return;
        }
        String depVar = vars.get(0);
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));
        validate(df, depVar, indep);

        double lower = Double.NaN;
        double upper = Double.NaN;
        Series dep = df.getColumn(depVar);

        if (hasBareOption(cmd, "ll")) {
            lower = observedMinimum(dep, df.getRowCount());
        } else {
            String ll = cmd.getOptionValue("ll");
            if (ll != null) lower = parseLimit(ll, "ll");
        }
        if (hasBareOption(cmd, "ul")) {
            upper = observedMaximum(dep, df.getRowCount());
        } else {
            String ul = cmd.getOptionValue("ul");
            if (ul != null) upper = parseLimit(ul, "ul");
        }

        if (Double.isNaN(lower) && Double.isNaN(upper)) {
            context.error("at least one of ll() or ul() is required\nr(198);");
            return;
        }

        CountModels.Fit fit = CountModels.tobit(df, depVar, indep, lower, upper, wantsRobust(cmd));
        ModelFit record = PostEstimationCommands.record(context, "tobit", depVar, indep, fit.result);
        record.sigma = fit.result.getExtraStat("sigma", Double.NaN);
        record.lower = lower;
        record.upper = upper;
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(fit.result, context);
        context.log(ModelOutputFormatter.formatTobit(fit.result));
    }

    /** True when an option was given bare, as in {@code tobit y x, ll}. */
    private static boolean hasBareOption(ParsedCommand cmd, String name) {
        for (String opt : cmd.getOptions()) {
            if (opt.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private static double parseLimit(String text, String option) {
        try {
            return Double.parseDouble(text.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid " + option + "() value \"" + text + "\"\nr(198);");
        }
    }

    private static double observedMinimum(Series s, int n) {
        double min = Double.POSITIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            double v = s.getDouble(i);
            if (!Double.isNaN(v)) min = Math.min(min, v);
        }
        return Double.isInfinite(min) ? Double.NaN : min;
    }

    private static double observedMaximum(Series s, int n) {
        double max = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            double v = s.getDouble(i);
            if (!Double.isNaN(v)) max = Math.max(max, v);
        }
        return Double.isInfinite(max) ? Double.NaN : max;
    }

    // =====================================================================
    // Ordered and multinomial choice
    // =====================================================================

    private static void handleOrdered(ParsedCommand cmd, ExecutionContext context,
                                      ChoiceModels.OrderedLink link) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax error: " + (link == ChoiceModels.OrderedLink.LOGIT ? "ologit" : "oprobit")
                    + " depvar indepvars [, robust]\nr(102);");
            return;
        }
        String depVar = vars.get(0);
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));
        validate(df, depVar, indep);

        ChoiceModels.Fit fit = ChoiceModels.ordered(df, depVar, indep, link, wantsRobust(cmd));
        ModelFit record = PostEstimationCommands.record(context,
                link == ChoiceModels.OrderedLink.LOGIT ? "ologit" : "oprobit", depVar, indep, fit.result);
        record.cutpoints = fit.cutpoints;
        record.outcomes = fit.outcomes;
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(fit.result, context);
        context.log(AdvancedOutputFormatter.formatEstimation(fit.result));
    }

    private static void handleMultinomial(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax error: mlogit depvar indepvars [, baseoutcome(#) robust]\nr(102);");
            return;
        }
        String depVar = vars.get(0);
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));
        validate(df, depVar, indep);

        double base = Double.NaN;
        String baseOpt = cmd.getOptionValue("baseoutcome");
        if (baseOpt == null) baseOpt = cmd.getOptionValue("base");
        if (baseOpt != null) {
            try {
                base = Double.parseDouble(baseOpt.trim());
            } catch (NumberFormatException e) {
                context.error("invalid baseoutcome() value \"" + baseOpt + "\"\nr(198);");
                return;
            }
        }

        ChoiceModels.Fit fit = ChoiceModels.multinomial(df, depVar, indep, base, wantsRobust(cmd));
        ModelFit record = PostEstimationCommands.record(context, "mlogit", depVar, indep, fit.result);
        record.outcomes = fit.outcomes;
        record.baseOutcomeIndex = fit.baseOutcomeIndex;
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(fit.result, context);
        context.log(ModelOutputFormatter.formatMultinomial(fit.result));
    }

    // =====================================================================
    // Instrumental variables
    // =====================================================================

    /**
     * {@code ivregress 2sls depvar [exogvars] (endog = instruments) [, robust]}.
     *
     * <p>The parenthesised group is what distinguishes this command's syntax from every
     * other estimation command, and it has to be read off the raw line: the general
     * parser treats parentheses as belonging to options.
     */
    private static void handleIvregress(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        String raw = DataCommands.stripCommandWord(cmd.getRawCommand());

        int open = raw.indexOf('(');
        int close = raw.lastIndexOf(')');
        if (open < 0 || close < open) {
            context.error("syntax error: ivregress 2sls depvar [varlist] "
                    + "(endogvars = instruments)\nr(102);");
            return;
        }

        String head = raw.substring(0, open).trim();
        String inside = raw.substring(open + 1, close).trim();
        String tail = raw.substring(close + 1).trim();

        List<String> headTokens = splitNames(head);
        if (!headTokens.isEmpty() && headTokens.get(0).equalsIgnoreCase("2sls")) {
            headTokens.remove(0);
        } else if (!headTokens.isEmpty()
                && (headTokens.get(0).equalsIgnoreCase("liml") || headTokens.get(0).equalsIgnoreCase("gmm"))) {
            context.error("estimator " + headTokens.get(0)
                    + " is not supported; only 2sls is available\nr(198);");
            return;
        }
        if (headTokens.isEmpty()) {
            context.error("no dependent variable specified\nr(102);");
            return;
        }

        String depVar = headTokens.remove(0);
        List<String> exogenous = new ArrayList<>(headTokens);
        exogenous.addAll(splitNames(tail));

        int eq = inside.indexOf('=');
        if (eq < 0) {
            context.error("syntax error: (endogvars = instruments)\nr(102);");
            return;
        }
        List<String> endogenous = splitNames(inside.substring(0, eq));
        List<String> instruments = splitNames(inside.substring(eq + 1));

        if (endogenous.isEmpty() || instruments.isEmpty()) {
            context.error("both endogenous variables and instruments are required\nr(102);");
            return;
        }

        List<String> everything = new ArrayList<>();
        everything.add(depVar);
        everything.addAll(exogenous);
        everything.addAll(endogenous);
        everything.addAll(instruments);
        CommandSupport.requireVars(df, everything);

        RegressionResult r = LinearModels.twoStageLeastSquares(df, depVar, exogenous,
                endogenous, instruments, wantsRobust(cmd));
        // The regressor list of the fitted equation is the endogenous variables first,
        // then the included exogenous ones, matching the coefficient ordering.
        List<String> regressors = new ArrayList<>(endogenous);
        regressors.addAll(exogenous);
        ModelFit record = PostEstimationCommands.record(context, "ivregress", depVar, regressors, r);
        record.endogenous = new ArrayList<>(endogenous);
        record.instruments = new ArrayList<>(instruments);
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(r, context);
        context.log(ModelOutputFormatter.formatIv(r));
    }

    private static List<String> splitNames(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String t : s.trim().split("[\\s,]+")) {
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    // =====================================================================
    // Absorbed regression
    // =====================================================================

    private static void handleAreg(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax error: areg depvar indepvars, absorb(varname)\nr(102);");
            return;
        }
        String absorb = cmd.getOptionValue("absorb");
        if (absorb == null) {
            context.error("option absorb() is required\nr(198);");
            return;
        }

        String depVar = vars.get(0);
        List<String> indep = new ArrayList<>(vars.subList(1, vars.size()));
        CommandSupport.requireNumeric(df, depVar);
        for (String v : indep) CommandSupport.requireNumeric(df, v);

        RegressionResult r = LinearModels.absorbedRegression(df, depVar, indep,
                absorb.trim(), wantsRobust(cmd));
        ModelFit record = PostEstimationCommands.record(context, "areg", depVar, indep, r);
        record.absorbVar = absorb.trim();
        context.setLastMleFit(null);
        AdvancedCommands.storeEstimationResults(r, context);
        context.log(ModelOutputFormatter.formatAreg(r));
    }

    // =====================================================================
    // Analysis of variance
    // =====================================================================

    private static void handleOneway(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax error: oneway response groupvar [, tabulate]\nr(102);");
            return;
        }
        LinearModels.OnewayResult r = LinearModels.oneway(df, vars.get(0), vars.get(1));

        boolean tabulate = cmd.hasOption("tabulate") || cmd.hasOption("tab");
        context.log(ModelOutputFormatter.formatOneway(r, tabulate));

        context.getReturns().clearR();
        context.getReturns().setR("N", r.nObs);
        context.getReturns().setR("F", r.f);
        context.getReturns().setR("df_1", r.dfBetween);
        context.getReturns().setR("df_2", r.dfWithin);
        context.getReturns().setR("mss", r.ssBetween);
        context.getReturns().setR("rss", r.ssWithin);
        context.getReturns().setR("chi2bart", r.bartlett);
        context.getReturns().setR("p_bart", r.bartlettP);
        double[] means = new double[r.groupStats.size()];
        for (int i = 0; i < means.length; i++) means[i] = r.groupStats.get(i)[0];
        Explain.remember(context, NonparamCommands.manyGroups(Finding.Kind.MEANS_MANY, cmd, vars.get(0), vars.get(1),
                r.groupLabels, means).with("share", r.r2).with("bartlett", r.bartlettP).with("p", r.p));
        for (MultipleComparisons.Method m : MultipleComparisons.Method.values()) {
            if (cmd.hasOption(m.option)) PairwiseCommands.means(cmd, context, r, m, false);
        }
    }

    private static void handleAnova(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList();
        if (vars.size() < 2) {
            context.error("syntax error: anova depvar term [term ...]\nr(102);");
            return;
        }
        String depVar = vars.get(0);
        CommandSupport.requireNumeric(df, depVar);
        List<String> terms = new ArrayList<>(vars.subList(1, vars.size()));

        LinearModels.AnovaResult r = LinearModels.anova(df, depVar, terms);
        context.log(ModelOutputFormatter.formatAnova(r));

        context.getReturns().clearE();
        context.getReturns().setE("N", r.nObs);
        context.getReturns().setE("mss", r.ssModel);
        context.getReturns().setE("rss", r.ssResidual);
        context.getReturns().setE("df_m", r.dfModel);
        context.getReturns().setE("df_r", r.dfResidual);
        context.getReturns().setE("F", r.f);
        context.getReturns().setE("r2", r.r2);
        context.getReturns().setEMacro("cmd", "anova");
        context.getReturns().setEMacro("depvar", depVar);
    }

    // =====================================================================
    // Shared helpers
    // =====================================================================

    /**
     * Turns an exposure variable into the log-scale offset {@code predict} needs, indexed
     * by dataset row so it survives the design matrix being rebuilt later.
     */
    private static double[] fullSampleOffset(double[] exposure, DataFrame df) {
        if (exposure == null) return null;
        double[] out = new double[df.getRowCount()];
        for (int i = 0; i < out.length && i < exposure.length; i++) {
            double e = exposure[i];
            out[i] = (Double.isNaN(e) || e <= 0) ? Double.NaN : Math.log(e);
        }
        return out;
    }

    private static DataFrame requireData(ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            throw new IllegalStateException("no dataset loaded\nr(111);");
        }
        return df;
    }

    /** {@code robust}, {@code vce(robust)} and a {@code pweight} all ask for the sandwich. */
    private static boolean wantsRobust(ParsedCommand cmd) {
        if (cmd.hasOption("robust") || cmd.hasOption("r")) return true;
        String vce = cmd.getOptionValue("vce");
        if (vce != null) {
            String v = vce.trim().toLowerCase(Locale.US);
            if (v.equals("robust") || v.startsWith("cluster")) return true;
        }
        String weight = cmd.getWeightClause();
        return weight != null && weight.toLowerCase(Locale.US).trim().startsWith("pw");
    }

    private static void validate(DataFrame df, String depVar, List<String> indep) {
        CommandSupport.requireNumeric(df, depVar);
        for (String iv : indep) {
            if (DesignMatrix.isFactorNotation(iv)) continue;
            CommandSupport.requireNumeric(df, iv);
        }
    }
}
