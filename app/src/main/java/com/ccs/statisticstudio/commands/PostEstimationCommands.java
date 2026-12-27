package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.MarginsResult;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.Postestimation;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.AdvancedOutputFormatter;
import com.ccs.statisticstudio.ui.PostEstimationFormatter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.ccs.statisticstudio.engine.Diagnostics;

/**
 * Commands that read the last estimation rather than producing one: {@code predict},
 * {@code margins}, {@code lincom}, {@code nlcom} and {@code estat}.
 *
 * <p>All of them work from the {@link ModelFit} the estimation command recorded, so every
 * estimator gets the same postestimation vocabulary without knowing anything about it.
 */
public final class PostEstimationCommands {

    private PostEstimationCommands() {
    }

    /**
     * Runs {@code cmd} if it names one of the commands implemented here.
     *
     * @return {@code true} when the command was recognised and handled
     */
    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "predict": handlePredict(cmd, context); return true;
            case "margins": handleMargins(cmd, context); return true;
            case "lincom": handleLincom(cmd, context); return true;
            case "nlcom": handleNlcom(cmd, context); return true;
            case "estat": handleEstat(cmd, context); return true;
            default: return false;
        }
    }

    /**
     * Records an estimation for postestimation.
     *
     * <p>Called by every estimation command; the returned object is then filled in with
     * whatever extra parameters that estimator carries.
     */
    public static ModelFit record(ExecutionContext context, String kind, String depVar,
                                  List<String> terms, RegressionResult result) {
        ModelFit fit = new ModelFit();
        fit.kind = kind;
        fit.depVar = depVar;
        fit.terms = new ArrayList<>(terms);
        fit.result = result;
        context.setLastModelFit(fit);
        context.setLastRegressionResult(result);
        context.publishEstimation(result);
        rememberModel(context, fit);
        return fit;
    }

    /** Keeps the terms with the smallest p-values for {@code explain}, at most four of them. */
    static void rememberModel(ExecutionContext context, ModelFit fit) {
        RegressionResult r = fit.result;
        boolean linear = fit.kind.equals("ols") || fit.kind.equals("areg") || fit.kind.equals("ivregress")
                || fit.kind.equals("fe") || fit.kind.equals("re") || fit.kind.equals("be") || fit.kind.equals("mixed");
        boolean count = fit.kind.equals("poisson") || fit.kind.equals("nbreg");
        boolean ratio = count || fit.kind.equals("logit") || fit.kind.equals("mlogit") || fit.kind.equals("cox");
        List<String[]> names = new ArrayList<>();
        List<Integer> index = new ArrayList<>();
        if (r.getLayout() != null) {
            String variable = "";
            String base = null;
            for (com.ccs.statisticstudio.engine.DesignMatrix.CoefRow row : r.getLayout()) {
                String label = row.label.trim();
                if (row.isHeader) {
                    variable = label;
                    base = null;
                } else if (row.isBase) {
                    base = label;
                } else if (row.betaIndex >= 0 && row.betaIndex < r.getIndepVarNames().size()) {
                    // A term such as 2.region is one level of a factor, told against its base.
                    String term = r.getIndepVarNames().get(row.betaIndex);
                    boolean level = base != null && term.matches("[^.#:]+\\." + java.util.regex.Pattern.quote(variable));
                    names.add(level ? new String[]{variable + " = " + label, variable + " = " + base}
                            : new String[]{term, null});
                    index.add(row.betaIndex);
                }
            }
        } else {
            for (int i = 0; i < r.getIndepVarNames().size(); i++) {
                names.add(new String[]{r.getIndepVarNames().get(i), null});
                index.add(i);
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < index.size(); i++) {
            // Cut points and dispersion are part of the model but say nothing about a predictor.
            boolean ancillary = names.get(i)[0].matches("(cut\\d+|/.*|lnalpha|alpha|sigma|(.*:)?_cons)");
            if (!ancillary && r.getStdErrors()[index.get(i)] > 0) order.add(i);
        }
        order.sort(java.util.Comparator.comparingDouble(i -> r.getPValues()[index.get(i)]));
        int shown = Math.min(4, order.size());
        Finding f = new Finding(Finding.Kind.MODEL, context.getCurrentCommand())
                .with("outcome", fit.depVar)
                .with("model", linear ? "linear" : count ? "count" : fit.kind)
                .with("terms", shown).with("more", order.size() - shown).with("predictors", fit.terms.size())
                .with("r2", r.getR2());
        for (int k = 0; k < shown; k++) {
            int i = order.get(k);
            int at = index.get(i);
            double b = r.getCoefficients()[at];
            double low = r.getCiLow()[at];
            double high = r.getCiHigh()[at];
            f.with("name" + k, names.get(i)[0]).with("p" + k, r.getPValues()[at])
                    .with("b" + k, ratio ? Math.exp(b) : b)
                    .with("low" + k, ratio ? Math.exp(low) : low).with("high" + k, ratio ? Math.exp(high) : high);
            if (names.get(i)[1] != null) f.with("base" + k, names.get(i)[1]);
        }
        Explain.remember(context, f);
    }

    private static ModelFit requireFit(ExecutionContext context) {
        ModelFit fit = context.getLastModelFit();
        if (fit == null || fit.result == null) {
            throw new IllegalStateException("last estimates not found\nr(301);");
        }
        return fit;
    }

    // =====================================================================
    // predict
    // =====================================================================

    private static void handlePredict(ParsedCommand cmd, ExecutionContext context) {
        // After arima and var, predict is the time-series (Kalman / VAR) prediction.
        if (TimeSeriesCommands.predict(cmd, context)) return;
        if (MixedCommands.predict(cmd, context)) return;
        ModelFit fit = requireFit(context);
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) {
            context.error("syntax: predict newvar [, xb | pr | n | residuals | stdp | "
                    + "leverage | cooksd | rstandard | rstudent]\nr(198);");
            return;
        }
        String newVar = vars.get(0);
        if (df.hasColumn(newVar)) {
            context.error("variable " + newVar + " already defined\nr(110);");
            return;
        }

        Postestimation.Statistic statistic = null;
        for (String option : cmd.getOptions()) {
            String name = option;
            int paren = name.indexOf('(');
            if (paren > 0) name = name.substring(0, paren);
            Postestimation.Statistic parsed = Postestimation.Statistic.parse(name);
            if (parsed != null) {
                statistic = parsed;
                break;
            }
        }
        boolean assumed = (statistic == null);
        if (assumed) statistic = Postestimation.defaultStatistic(fit);

        // pr(outcome) selects which category's probability to predict.
        double outcome = Double.NaN;
        String outcomeOption = cmd.getOptionValue("outcome");
        if (outcomeOption == null) outcomeOption = cmd.getOptionValue("pr");
        if (outcomeOption != null && !outcomeOption.trim().isEmpty()) {
            try {
                outcome = Double.parseDouble(outcomeOption.trim());
            } catch (NumberFormatException e) {
                context.error("invalid outcome() value \"" + outcomeOption + "\"\nr(198);");
                return;
            }
        }

        double[] values;
        try {
            values = Postestimation.predict(fit, df, statistic, outcome);
        } catch (RuntimeException e) {
            context.error(e.getMessage() != null ? e.getMessage() : e.toString());
            return;
        }

        Series series = new Series(new VariableMeta(newVar, ColumnType.NUMERIC), values);
        series.getMeta().setLabel(statisticLabel(fit, statistic, outcome));
        df.addColumn(series);
        context.setActiveDataFrame(df);

        int missing = 0;
        for (double v : values) {
            if (Double.isNaN(v)) missing++;
        }
        StringBuilder sb = new StringBuilder();
        if (assumed) {
            sb.append("(option ").append(statistic.getSpelling()).append(" assumed; ")
              .append(statisticLabel(fit, statistic, outcome)).append(")\n");
        }
        if (missing > 0) {
            sb.append(String.format(Locale.US, "(%d missing value%s generated)",
                    missing, missing == 1 ? "" : "s"));
        }
        if (sb.length() > 0) context.log(sb.toString().trim());
    }

    private static String statisticLabel(ModelFit fit, Postestimation.Statistic statistic, double outcome) {
        switch (statistic) {
            case XB: return "Linear prediction";
            case PR:
                if (fit.isOrdered() || fit.isMultiEquation()) {
                    int index = Postestimation.resolveOutcome(fit, outcome);
                    return "Pr(" + fit.depVar + "==" + trim(fit.outcomes[index]) + ")";
                }
                return "Pr(" + fit.depVar + ")";
            case COUNT: return "Predicted number of " + fit.depVar;
            case HR: return "Predicted hazard ratio";
            case RESIDUALS: return "Residuals";
            case STDP: return "S.E. of linear prediction";
            case LEVERAGE: return "Leverage";
            case COOKSD: return "Cook's D";
            case RSTANDARD: return "Standardized residuals";
            case RSTUDENT: return "Studentized residuals";
            default: return statistic.getSpelling();
        }
    }

    // =====================================================================
    // margins
    // =====================================================================

    private static void handleMargins(ParsedCommand cmd, ExecutionContext context) {
        ModelFit fit = requireFit(context);
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        String dydx = cmd.getOptionValue("dydx");
        if (dydx != null && !dydx.trim().equals("*") && !dydx.trim().equals("_all")) {
            context.error("only dydx(*) is supported; it reports every regressor\nr(198);");
            return;
        }

        Postestimation.MarginsSpec spec = new Postestimation.MarginsSpec();
        spec.atMeans = cmd.hasOption("atmeans");
        spec.over = cmd.getOptionValue("over");

        String outcomeOption = cmd.getOptionValue("outcome");
        if (outcomeOption == null) outcomeOption = cmd.getOptionValue("predict");
        if (outcomeOption != null) {
            String cleaned = outcomeOption.trim();
            // predict(outcome(2)) is how Stata spells it after an ordered model.
            if (cleaned.toLowerCase(Locale.US).startsWith("outcome(") && cleaned.endsWith(")")) {
                cleaned = cleaned.substring("outcome(".length(), cleaned.length() - 1).trim();
            }
            try {
                spec.outcome = Double.parseDouble(cleaned);
            } catch (NumberFormatException e) {
                context.error("invalid outcome() value \"" + outcomeOption + "\"\nr(198);");
                return;
            }
        }

        String at = cmd.getOptionValue("at");
        if (at != null) {
            // Assignments are "name = value", separated by spaces or commas, so the pairs
            // have to be matched as a whole rather than split on whitespace.
            java.util.regex.Matcher assignments = java.util.regex.Pattern
                    .compile("([A-Za-z_][A-Za-z0-9_.]*)\\s*=\\s*(-?[0-9.eE+]+|mean)")
                    .matcher(at);
            boolean any = false;
            while (assignments.find()) {
                any = true;
                String name = assignments.group(1);
                String valueText = assignments.group(2);
                if (valueText.equalsIgnoreCase("mean")) {
                    // at(x = mean) evaluates at the sample mean, which is what atmeans does.
                    spec.atMeans = true;
                    continue;
                }
                try {
                    spec.at.put(name, Double.parseDouble(valueText));
                } catch (NumberFormatException e) {
                    context.error("invalid value in at(" + name + " = " + valueText + ")\nr(198);");
                    return;
                }
            }
            if (!any) {
                context.error("at() takes assignments such as at(mpg = 20)\nr(198);");
                return;
            }
        }

        List<Postestimation.MarginsTable> tables;
        try {
            tables = Postestimation.margins(fit, df, spec);
        } catch (RuntimeException e) {
            context.error(e.getMessage() != null ? e.getMessage() : e.toString());
            return;
        }

        context.log(PostEstimationFormatter.formatMargins(fit, tables, spec));
        GraphCommands.rememberMargins(context, tables);

        // r() holds the last table, matching how Stata leaves the most recent results.
        MarginsResult last = tables.get(tables.size() - 1).result;
        context.getReturns().clearR();
        context.getReturns().setR("N", last.getNObs());
        for (int i = 0; i < last.getVarNames().size(); i++) {
            context.getReturns().setR("dydx_" + last.getVarNames().get(i).toLowerCase(Locale.US),
                    last.getEffects()[i]);
        }
    }

    // =====================================================================
    // lincom / nlcom
    // =====================================================================

    private static void handleLincom(ParsedCommand cmd, ExecutionContext context) {
        ModelFit fit = requireFit(context);
        String expression = DataCommands.stripCommandWord(cmd.getRawCommand());
        if (expression.isEmpty()) {
            context.error("syntax: lincom exp, e.g. lincom mpg - weight\nr(198);");
            return;
        }

        double[] weights;
        try {
            weights = parseLinearCombination(expression, fit);
        } catch (RuntimeException e) {
            context.error(e.getMessage() != null ? e.getMessage() : e.toString());
            return;
        }

        Postestimation.Combination c = Postestimation.linearCombination(fit, weights);
        context.log(PostEstimationFormatter.formatCombination(fit, expression, c));

        context.getReturns().clearR();
        context.getReturns().setR("estimate", c.estimate);
        context.getReturns().setR("se", c.stdError);
        context.getReturns().setR("p", c.pValue);
        context.getReturns().setR("lb", c.ciLow);
        context.getReturns().setR("ub", c.ciHigh);
    }

    /**
     * {@code nlcom} evaluates a non-linear function of the coefficients. Only the ratio
     * form is supported, which is the case that actually appears in applied work — an
     * elasticity, or a turning point {@code -_b[x] / (2*_b[x2])}.
     */
    private static void handleNlcom(ParsedCommand cmd, ExecutionContext context) {
        ModelFit fit = requireFit(context);
        String expression = DataCommands.stripCommandWord(cmd.getRawCommand());
        int slash = topLevelDivide(expression);
        if (slash < 0) {
            context.error("only a ratio of linear combinations is supported, "
                    + "e.g. nlcom _b[mpg] / _b[weight]\nr(198);");
            return;
        }

        double[] numerator;
        double[] denominator;
        try {
            numerator = parseLinearCombination(expression.substring(0, slash), fit);
            denominator = parseLinearCombination(expression.substring(slash + 1), fit);
        } catch (RuntimeException e) {
            context.error(e.getMessage() != null ? e.getMessage() : e.toString());
            return;
        }

        double[] b = fit.result.getCoefficients();
        double num = dot(numerator, b);
        double den = dot(denominator, b);
        if (Math.abs(den) < 1e-12) {
            context.error("the denominator of the ratio is zero\nr(198);");
            return;
        }

        // Delta method on g(b) = (a'b)/(c'b), whose gradient is a/(c'b) - (a'b)c/(c'b)^2.
        double[] gradient = new double[b.length];
        for (int i = 0; i < b.length; i++) {
            gradient[i] = numerator[i] / den - num * denominator[i] / (den * den);
        }

        Postestimation.Combination c = Postestimation.linearCombination(fit, gradient);
        // linearCombination returns the gradient's own value; replace it with the ratio,
        // keeping the standard error the gradient produced.
        c.estimate = num / den;
        c.statistic = (c.stdError > 1e-14) ? c.estimate / c.stdError : 0.0;
        recomputeInference(c);
        context.log(PostEstimationFormatter.formatCombination(fit, expression, c));

        context.getReturns().clearR();
        context.getReturns().setR("estimate", c.estimate);
        context.getReturns().setR("se", c.stdError);
        context.getReturns().setR("p", c.pValue);
        context.getReturns().setR("lb", c.ciLow);
        context.getReturns().setR("ub", c.ciHigh);
    }

    private static void recomputeInference(Postestimation.Combination c) {
        if (c.normalInference) {
            c.pValue = com.ccs.statisticstudio.engine.LinAlg.normalTwoSidedPval(c.statistic);
            double crit = com.ccs.statisticstudio.engine.LinAlg.normalInverseCdf(0.975);
            c.ciLow = c.estimate - crit * c.stdError;
            c.ciHigh = c.estimate + crit * c.stdError;
        } else {
            c.pValue = com.ccs.statisticstudio.engine.JavaStatEngine
                    .studentTPval(c.statistic, c.dfResidual);
            double crit = com.ccs.statisticstudio.engine.JavaStatEngine
                    .studentTCrit(0.05, c.dfResidual);
            c.ciLow = c.estimate - crit * c.stdError;
            c.ciHigh = c.estimate + crit * c.stdError;
        }
    }

    /**
     * Turns {@code mpg - weight} or {@code 2*_b[mpg] + _cons} into a weight per parameter.
     *
     * <p>A bare variable name means that variable's coefficient, which is the shorthand
     * Stata accepts and the form a user actually types.
     */
    private static double[] parseLinearCombination(String expression, ModelFit fit) {
        List<String> names = fit.result.getIndepVarNames();
        int total = fit.result.getCoefficients().length;
        double[] weights = new double[total];

        String normalised = expression.replace("-", "+-").trim();
        for (String rawTerm : normalised.split("\\+")) {
            String term = rawTerm.trim();
            if (term.isEmpty()) continue;

            double sign = 1.0;
            if (term.startsWith("-")) {
                sign = -1.0;
                term = term.substring(1).trim();
            }

            double coefficient = 1.0;
            int star = term.indexOf('*');
            if (star > 0) {
                String factor = term.substring(0, star).trim();
                try {
                    coefficient = Double.parseDouble(factor);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(
                            "cannot read the multiplier \"" + factor + "\"\nr(198);");
                }
                term = term.substring(star + 1).trim();
            }

            // _b[name] and a bare name mean the same thing.
            String lower = term.toLowerCase(Locale.US);
            if (lower.startsWith("_b[") && term.endsWith("]")) {
                term = term.substring(3, term.length() - 1).trim();
            }

            int index;
            if (term.equalsIgnoreCase("_cons")) {
                if (!fit.result.hasConstant()) {
                    throw new IllegalArgumentException("the model has no constant\nr(198);");
                }
                index = names.size();
            } else {
                index = Postestimation.indexOfName(names, term);
                if (index < 0) {
                    throw new IllegalArgumentException(
                            term + " is not a coefficient of the last model\nr(303);");
                }
            }
            weights[index] += sign * coefficient;
        }
        return weights;
    }

    private static int topLevelDivide(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(' || c == '[') depth++;
            else if (c == ')' || c == ']') depth--;
            else if (c == '/' && depth == 0) return i;
        }
        return -1;
    }

    private static double dot(double[] w, double[] b) {
        double acc = 0.0;
        for (int i = 0; i < w.length; i++) acc += w[i] * b[i];
        return acc;
    }

    // =====================================================================
    // estat
    // =====================================================================

    private static void handleEstat(ParsedCommand cmd, ExecutionContext context) {
        List<String> args = cmd.getVarList();
        String sub = args.isEmpty() ? "" : args.get(0).toLowerCase(Locale.US);

        switch (sub) {
            case "ic": {
                ModelFit fit = requireFit(context);
                Postestimation.InformationCriteria ic = Postestimation.informationCriteria(fit);
                context.log(PostEstimationFormatter.formatInformationCriteria(fit, ic));
                context.getReturns().clearR();
                context.getReturns().setR("N", ic.nObs);
                context.getReturns().setR("ll", ic.logLikelihood);
                context.getReturns().setR("df", ic.dfModel);
                context.getReturns().setR("aic", ic.aic);
                context.getReturns().setR("bic", ic.bic);
                return;
            }
            case "vce": {
                ModelFit fit = requireFit(context);
                context.log(PostEstimationFormatter.formatCovarianceMatrix(fit));
                return;
            }
            case "summarize":
            case "sum": {
                ModelFit fit = requireFit(context);
                DataFrame df = context.getActiveDataFrame();
                if (df == null || df.getRowCount() == 0) {
                    context.error("no dataset loaded\nr(111);");
                    return;
                }
                context.log(PostEstimationFormatter.formatEstimationSample(fit, df));
                return;
            }
            case "hettest": {
                ModelFit fit = requireFit(context);
                DataFrame df = requireData(context);
                // estat hettest varlist tests against those variables instead of the
                // fitted values; the subcommand itself is the first token.
                List<String> variables = args.subList(Math.min(1, args.size()), args.size());
                Diagnostics.ChiSquareTest test = Diagnostics.breuschPagan(fit, df,
                        variables.isEmpty() ? null : new ArrayList<>(variables));
                context.log(PostEstimationFormatter.formatChiSquareTest(test));
                storeChiSquare(context, test);
                return;
            }
            case "ovtest": {
                ModelFit fit = requireFit(context);
                DataFrame df = requireData(context);
                Diagnostics.FTest test = Diagnostics.ramseyReset(fit, df);
                context.log(PostEstimationFormatter.formatFTest(test));
                context.getReturns().clearR();
                context.getReturns().setR("F", test.statistic);
                context.getReturns().setR("df", test.df1);
                context.getReturns().setR("df_r", test.df2);
                context.getReturns().setR("p", test.pValue);
                return;
            }
            case "vif": {
                ModelFit fit = requireFit(context);
                DataFrame df = requireData(context);
                List<Diagnostics.Vif> factors = Diagnostics.vif(fit, df);
                context.log(PostEstimationFormatter.formatVif(factors));
                return;
            }
            case "imtest": {
                ModelFit fit = requireFit(context);
                DataFrame df = requireData(context);
                Diagnostics.ChiSquareTest[] parts = Diagnostics.informationMatrixTest(fit, df);
                context.log(PostEstimationFormatter.formatImTest(parts));
                storeChiSquare(context, parts[0]);
                return;
            }
            case "dwatson":
            case "durbinalt": {
                ModelFit fit = requireFit(context);
                DataFrame df = requireData(context);
                double d = Diagnostics.durbinWatson(fit, df);
                context.log(String.format(Locale.US,
                        "%nDurbin-Watson d-statistic(%6d, %6d) = %10.6f%n",
                        fit.result.getCoefficients().length, fit.result.getNObs(), d));
                context.getReturns().clearR();
                context.getReturns().setR("dw", d);
                return;
            }
            case "bgodfrey": {
                ModelFit fit = requireFit(context);
                DataFrame df = requireData(context);
                Diagnostics.ChiSquareTest test =
                        Diagnostics.breuschGodfrey(fit, df, lagsOption(cmd));
                context.log(PostEstimationFormatter.formatChiSquareTest(test));
                storeChiSquare(context, test);
                return;
            }
            case "archlm": {
                ModelFit fit = requireFit(context);
                DataFrame df = requireData(context);
                Diagnostics.ChiSquareTest test = Diagnostics.archLm(fit, df, lagsOption(cmd));
                context.log(PostEstimationFormatter.formatChiSquareTest(test));
                storeChiSquare(context, test);
                return;
            }
            case "classification":
            case "class":
            case "clas":
                RocCommands.classification(cmd, context);
                return;
            case "icc":
                MixedCommands.icc(context);
                return;
            case "phtest":
            case "concordance":
                SurvivalCommands.estat(sub, cmd, context);
                return;
            default:
                context.error("unknown estat subcommand '" + sub
                        + "'. Use: ic, vce, summarize, hettest, ovtest, vif, imtest, "
                        + "dwatson, bgodfrey, archlm, classification, icc, phtest, concordance\nr(198);");
        }
    }

    /** The {@code lags()} option, defaulting to one order as Stata does. */
    private static int lagsOption(ParsedCommand cmd) {
        String value = cmd.getOptionValue("lags");
        if (value == null) return 1;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException invalid) {
            throw new IllegalStateException("invalid lags() value \"" + value + "\"\nr(198);");
        }
    }

    private static DataFrame requireData(ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            throw new IllegalStateException("no dataset loaded\nr(111);");
        }
        return df;
    }

    private static void storeChiSquare(ExecutionContext context, Diagnostics.ChiSquareTest test) {
        context.getReturns().clearR();
        context.getReturns().setR("chi2", test.statistic);
        context.getReturns().setR("df", test.df);
        context.getReturns().setR("p", test.pValue);
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.format(Locale.US, "%g", v);
    }
}
