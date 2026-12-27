package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.MarginsResult;
import com.ccs.statisticstudio.engine.Postestimation;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.graph.ChartPainters;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphExport;
import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.graph.GraphStats;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.TwowayBuilder;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.parser.StatFormat;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;

/**
 * Statistical graphics: {@code graph bar|hbar|pie|matrix|export}, {@code kdensity},
 * {@code qnorm}, {@code pnorm}, {@code coefplot}, {@code marginsplot}, {@code rvfplot}.
 *
 * <p>Every command builds a {@link GraphSpec} and hands it to
 * {@link ExecutionContext#showGraph}, so the graph appears in the console, opens in the
 * full-screen viewer and is remembered for {@code graph export}.
 */
public final class GraphCommands {

    /** Margins tables of the last {@code margins} call, per session, for marginsplot. */
    private static final Map<ExecutionContext, List<Postestimation.MarginsTable>> LAST_MARGINS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Stata-style graph title (graph text, like console output, is not localised). */
    private static final String KDE_TITLE = "Kernel density estimate";

    private GraphCommands() {
    }

    /** Called by {@code margins} so that {@code marginsplot} can draw its results. */
    public static void rememberMargins(ExecutionContext context, List<Postestimation.MarginsTable> tables) {
        if (context != null && tables != null) LAST_MARGINS.put(context, new ArrayList<>(tables));
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        switch (cmd.getCommandName()) {
            case "graph":
            case "gr":
                return handleGraph(cmd, context);
            case "kdensity":
            case "kdens":
                handleKdensity(cmd, context);
                return true;
            case "qnorm":
                handleQnorm(cmd, context, false);
                return true;
            case "pnorm":
                handleQnorm(cmd, context, true);
                return true;
            case "coefplot":
                handleCoefplot(cmd, context);
                return true;
            case "marginsplot":
                handleMarginsplot(cmd, context);
                return true;
            case "rvfplot":
                handleRvfplot(cmd, context);
                return true;
            default:
                return false;
        }
    }

    // =====================================================================
    // graph <sub>
    // =====================================================================

    private static boolean handleGraph(ParsedCommand cmd, ExecutionContext context) throws Exception {
        String body = commandBody(cmd.getRawCommand());
        String[] words = body.split("\\s+", 2);
        String sub = words[0].toLowerCase(Locale.US);
        String rest = words.length > 1 ? words[1].trim() : "";
        switch (sub) {
            case "bar":
                handleBar(cmd, context, rest, false);
                return true;
            case "hbar":
                handleBar(cmd, context, rest, true);
                return true;
            case "box":
            case "hbox":
            case "violin":
            case "pyramid":
            case "heatmap":
                return PlotCommands.graph(sub, rest, cmd, context);
            case "pie":
                handlePie(cmd, context, rest);
                return true;
            case "matrix":
                handleMatrix(cmd, context, rest);
                return true;
            case "export":
                handleExport(cmd, context, rest);
                return true;
            case "twoway":
            case "tw": {
                String raw = cmd.getRawCommand().trim().replaceFirst("(?i)^\\s*gr(aph)?\\s+tw(oway)?\\b", "twoway");
                // graph already ran on the if/in subset; applying the qualifiers again to
                // that subset would count in ranges from the wrong place.
                CommandDispatcher.execute(
                        com.ccs.statisticstudio.parser.CommandParser.stripSampleQualifiers(raw), context);
                return true;
            }
            case "":
                context.error("syntax: graph bar|hbar|box|hbox|violin|pyramid|heatmap|pie|matrix|twoway|export ...\nr(198);");
                return true;
            default:
                context.error("graph " + sub + " is not supported; use graph bar, hbar, box, hbox, violin, "
                        + "pyramid, heatmap, pie, matrix, twoway or export\nr(198);");
                return true;
        }
    }

    // ------------------------------------------------------------------ bar / hbar

    /** One requested bar series: a statistic applied to a variable. */
    static final class BarSeries {
        final String stat;
        final String var;

        BarSeries(String stat, String var) {
            this.stat = stat;
            this.var = var;
        }

        String label() {
            return GraphText.format("%s of %s", GraphText.of(stat), var);
        }
    }

    /** Parses {@code (stat) v1 v2 (stat) v3}; the default statistic is the mean. */
    static List<BarSeries> parseBarList(String list) {
        List<BarSeries> out = new ArrayList<>();
        String stat = "mean";
        for (String tok : list.replace("(", " (").replace(")", ") ").trim().split("\\s+")) {
            if (tok.isEmpty()) continue;
            if (tok.startsWith("(") && tok.endsWith(")")) {
                stat = tok.substring(1, tok.length() - 1).trim().toLowerCase(Locale.US);
                if (stat.equals("asis")) stat = "mean";
                GraphStats.statistic(stat, new double[0]); // validates the name
                continue;
            }
            out.add(new BarSeries(stat, tok));
        }
        return out;
    }

    /**
     * Computes the bar heights: {@code [series][category]}. With no variables, the single
     * series is the percentage of observations in each {@code over()} group, as Stata does.
     */
    public static GraphSpec buildBarSpec(DataFrame df, String list, String overVar, boolean horizontal) {
        List<BarSeries> series = parseBarList(list);
        for (BarSeries s : series) requireNumeric(df, s.var);

        Map<String, List<Integer>> groups = groupRows(df, overVar);
        String[] cats = groups.keySet().toArray(new String[0]);
        String[] names;
        double[][] values;
        String valueTitle;

        if (series.isEmpty()) {
            if (overVar == null) {
                throw new IllegalArgumentException("varlist required, or specify over()\nr(100);");
            }
            int total = 0;
            for (List<Integer> rows : groups.values()) total += rows.size();
            names = new String[]{GraphText.of("percent")};
            values = new double[1][cats.length];
            for (int c = 0; c < cats.length; c++) {
                values[0][c] = 100.0 * groups.get(cats[c]).size() / Math.max(1, total);
            }
            valueTitle = GraphText.of("percent");
        } else {
            names = new String[series.size()];
            values = new double[series.size()][cats.length];
            for (int k = 0; k < series.size(); k++) {
                BarSeries s = series.get(k);
                names[k] = s.label();
                double[] col = column(df, s.var);
                for (int c = 0; c < cats.length; c++) {
                    List<Integer> rows = groups.get(cats[c]);
                    double[] sub = new double[rows.size()];
                    for (int i = 0; i < sub.length; i++) sub[i] = col[rows.get(i)];
                    values[k][c] = GraphStats.statistic(s.stat, sub);
                }
            }
            valueTitle = series.size() == 1 ? names[0] : "";
        }

        if (overVar == null) {
            // No over(): each variable becomes a bar of its own, coloured separately.
            cats = new String[]{""};
            double[][] v = new double[names.length][1];
            for (int k = 0; k < names.length; k++) v[k][0] = values[k][0];
            values = v;
        }

        GraphSpec spec = new GraphSpec();
        spec.setPainter(new ChartPainters.Bar(cats, names, values, horizontal, valueTitle));
        return spec;
    }

    private static void handleBar(ParsedCommand cmd, ExecutionContext context, String list, boolean horizontal) {
        DataFrame df = requireData(context);
        List<String> overs = PlotCommands.all(cmd, "over", df);
        boolean stacked = cmd.hasOption("stack");
        boolean percent = cmd.hasOption("percent") || cmd.hasOption("percentages");
        if (overs.size() > 1 || stacked || percent || cmd.getOptionValue("by") != null) {
            GraphSpec spec = PlotCommands.build(cmd, df, (part, full) ->
                    PlotCommands.bars(part, full, list, overs, horizontal, stacked, percent), context);
            show(context, spec);
            return;
        }
        String over = overVar(cmd, df);
        GraphSpec spec = buildBarSpec(df, list, over, horizontal);
        applyOptions(cmd, spec);
        show(context, spec);
    }

    // ------------------------------------------------------------------ pie

    public static GraphSpec buildPieSpec(DataFrame df, String list, String overVar) {
        List<String> vars = new ArrayList<>();
        for (String t : list.trim().split("\\s+")) {
            if (!t.isEmpty() && !t.startsWith("(")) vars.add(t);
        }
        for (String v : vars) requireNumeric(df, v);
        String[] labels;
        double[] values;
        if (overVar != null) {
            if (vars.size() > 1) {
                throw new IllegalArgumentException("only one variable allowed with over()\nr(103);");
            }
            Map<String, List<Integer>> groups = groupRows(df, overVar);
            labels = groups.keySet().toArray(new String[0]);
            values = new double[labels.length];
            double[] col = vars.isEmpty() ? null : column(df, vars.get(0));
            for (int c = 0; c < labels.length; c++) {
                List<Integer> rows = groups.get(labels[c]);
                if (col == null) {
                    values[c] = rows.size();
                } else {
                    double[] sub = new double[rows.size()];
                    for (int i = 0; i < sub.length; i++) sub[i] = col[rows.get(i)];
                    values[c] = GraphStats.statistic("sum", sub);
                }
            }
        } else {
            if (vars.isEmpty()) throw new IllegalArgumentException("varlist required, or specify over()\nr(100);");
            labels = vars.toArray(new String[0]);
            values = new double[vars.size()];
            for (int k = 0; k < vars.size(); k++) values[k] = GraphStats.statistic("sum", column(df, vars.get(k)));
        }
        for (double v : values) {
            if (v < 0) throw new IllegalArgumentException("pie slices must be non-negative\nr(411);");
        }
        GraphSpec spec = new GraphSpec();
        spec.setPainter(new ChartPainters.Pie(labels, values));
        return spec;
    }

    private static void handlePie(ParsedCommand cmd, ExecutionContext context, String list) {
        DataFrame df = requireData(context);
        GraphSpec spec = buildPieSpec(df, list, overVar(cmd, df));
        applyOptions(cmd, spec);
        show(context, spec);
    }

    // ------------------------------------------------------------------ matrix

    private static void handleMatrix(ParsedCommand cmd, ExecutionContext context, String list) {
        DataFrame df = requireData(context);
        List<String> vars = new ArrayList<>();
        for (String t : list.trim().split("\\s+")) if (!t.isEmpty()) vars.add(t);
        if (vars.size() < 2) {
            context.error("graph matrix needs at least two variables\nr(102);");
            return;
        }
        double[][] cols = new double[vars.size()][];
        for (int k = 0; k < vars.size(); k++) {
            requireNumeric(df, vars.get(k));
            cols[k] = column(df, vars.get(k));
        }
        GraphSpec spec = new GraphSpec();
        spec.setPainter(new ChartPainters.Matrix(vars.toArray(new String[0]), cols, cmd.hasOption("half")));
        applyOptions(cmd, spec);
        show(context, spec);
    }

    // ------------------------------------------------------------------ export

    static final String GRAPH_EXPORT_SYNTAX =
            "syntax: graph export filename.{png|svg|pdf} [, width(#) height(#) scale(#) dpi(#)"
                    + " background(none|white|theme|#RRGGBB) scheme(name) linewidth(#) fontscale(#)"
                    + " legend(bottom|top|right|off) nogrid replace]\nr(198);";

    /**
     * {@code graph export figure.png, width(1920) background(none) scheme(okabeito) replace}.
     *
     * <p>Shares {@link GraphExportOptions} and {@link GraphExport} with the export dialog,
     * so the console and the Download button produce the same file from the same choices.
     */
    private static void handleExport(ParsedCommand cmd, ExecutionContext context, String rest) throws Exception {
        String fileName = stripQuotes(rest.trim());
        if (fileName.isEmpty()) {
            context.error(GRAPH_EXPORT_SYNTAX);
            return;
        }
        GraphSpec spec = context.getLastGraphSpec();
        if (spec == null) {
            context.error("no graph in memory; draw a graph first\nr(301);");
            return;
        }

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
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
            GraphExport.write(spec, options, dark, out);
        } catch (IOException | RuntimeException | LinkageError e) {
            context.error("could not write " + target.getName() + ": "
                    + (e.getMessage() != null ? e.getMessage() : e.toString()) + "\nr(603);");
            return;
        }
        String formatName = options.format.getExtension().toUpperCase(Locale.US);
        context.log("(file " + target.getName() + " written in " + formatName + " format, "
                + options.width + "x" + options.height
                + (options.effectiveStyle().background == GraphStyle.Background.TRANSPARENT ? ", transparent" : "")
                + ")");
        context.getReturns().setRMacro("fn", target.getAbsolutePath());
    }

    // =====================================================================
    // kdensity
    // =====================================================================

    /** Builds the density graph; also returns bandwidth and N through {@code info}. */
    public static GraphSpec buildKdensity(double[] raw, String var, GraphStats.Kernel kernel, Double bw,
                                          int points, boolean normal, double[] info) {
        double[] x = GraphStats.sortedFinite(raw);
        if (x.length < 2) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        double h = (bw != null) ? bw : GraphStats.defaultBandwidth(x);
        if (!(h > 0)) throw new IllegalArgumentException("bwidth() must be positive\nr(198);");
        int n = points > 0 ? points : Math.min(x.length, 50);
        double[] at = GraphStats.grid(x[0], x[x.length - 1], n);
        double[] f = GraphStats.kde(x, at, kernel, h);

        GraphSpec spec = new GraphSpec();
        GraphLayer dens = new GraphLayer(GraphLayer.Kind.LINE, "Kernel density estimate", var);
        dens.setData(at, f);
        dens.setLegendLabel(GraphText.of("Kernel density estimate"));
        spec.addLayer(dens);
        if (normal) {
            double m = GraphStats.mean(x);
            double s = GraphStats.sd(x);
            double[] nd = new double[at.length];
            for (int i = 0; i < at.length; i++) nd[i] = Distributions.normalDen(at[i], m, s);
            GraphLayer nl = new GraphLayer(GraphLayer.Kind.LINE, "Normal density", var);
            nl.setData(at.clone(), nd);
            nl.setLegendLabel(GraphText.of("Normal density"));
            spec.addLayer(nl);
        }
        spec.setTitle(GraphText.of(KDE_TITLE));
        spec.setXTitle(var);
        spec.setYTitle(GraphText.of("Density"));
        spec.setNote(GraphText.format("kernel = %s, bandwidth = %.4g", kernel.token, h));
        if (info != null && info.length >= 2) {
            info[0] = h;
            info[1] = x.length;
        }
        return spec;
    }

    private static void handleKdensity(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        String var = firstVar(cmd, "kdensity varname [, kernel() bwidth(#) n(#) normal]");
        if (var == null) return;
        requireNumeric(df, var);
        GraphStats.Kernel k = GraphStats.Kernel.parse(cmd.getOptionValue("kernel"));
        if (k == null) {
            context.error("kernel(" + cmd.getOptionValue("kernel") + ") invalid\nr(198);");
            return;
        }
        String bwText = cmd.getOptionValue("bwidth");
        if (bwText == null) bwText = cmd.getOptionValue("bw");
        if (bwText == null) bwText = cmd.getOptionValue("width");
        Double bw = bwText != null ? Double.valueOf(bwText) : null;
        Integer n = intOption(cmd, "n");
        String over = PlotCommands.single(cmd, "over", df);
        if (over != null || cmd.getOptionValue("by") != null) {
            int points = n != null ? n : 0;
            show(context, PlotCommands.build(cmd, df, (part, full) -> over != null
                    ? PlotCommands.kdensity(part, full, var, over, k, bw, points)
                    : buildKdensity(column(part, var), var, k, bw, points, cmd.hasOption("normal"), null), context));
            return;
        }
        double[] info = new double[2];
        GraphSpec spec = buildKdensity(column(df, var), var, k, bw, n != null ? n : 0,
                cmd.hasOption("normal"), info);
        applyOptions(cmd, spec);
        show(context, spec);
        context.getReturns().clearR();
        context.getReturns().setR("bwidth", info[0]);
        context.getReturns().setR("n", n != null ? n : Math.min((int) info[1], 50));
        context.getReturns().setRMacro("kernel", k.token);
    }

    // =====================================================================
    // qnorm / pnorm
    // =====================================================================

    public static GraphSpec buildQnorm(double[] raw, String var, boolean pnorm) {
        double[] x = GraphStats.sortedFinite(raw);
        if (x.length < 3) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        double[][] pts = pnorm ? GraphStats.pnormPoints(x) : GraphStats.qnormPoints(x);
        GraphSpec spec = new GraphSpec();
        GraphLayer sc = new GraphLayer(GraphLayer.Kind.SCATTER, var, "");
        sc.setData(pts[0], pts[1]);
        spec.addLayer(sc);
        double lo = Math.min(pts[0][0], pts[1][0]);
        double hi = Math.max(pts[0][pts[0].length - 1], pts[1][pts[1].length - 1]);
        if (pnorm) {
            lo = 0;
            hi = 1;
        }
        GraphLayer ref = new GraphLayer(GraphLayer.Kind.LINE, "reference", "");
        ref.setData(new double[]{lo, hi}, new double[]{lo, hi});
        ref.setLineWidth(1.5f);
        spec.addLayer(ref);
        spec.setShowLegend(false);
        if (pnorm) {
            spec.setXTitle(GraphText.of("Empirical P[i] = i/(N+1)"));
            spec.setYTitle(GraphText.format("Normal F[(%s-m)/s]", var));
        } else {
            spec.setXTitle(GraphText.of("Inverse Normal"));
            spec.setYTitle(var);
        }
        return spec;
    }

    private static void handleQnorm(ParsedCommand cmd, ExecutionContext context, boolean pnorm) {
        DataFrame df = requireData(context);
        String var = firstVar(cmd, (pnorm ? "pnorm" : "qnorm") + " varname");
        if (var == null) return;
        requireNumeric(df, var);
        GraphSpec spec = buildQnorm(column(df, var), var, pnorm);
        applyOptions(cmd, spec);
        show(context, spec);
    }

    // =====================================================================
    // coefplot / marginsplot / rvfplot
    // =====================================================================

    /** Coefficient chart from the last estimation's e(b) and e(V). */
    public static GraphSpec buildCoefplot(RegressionResult r, String kind, List<String> keep, List<String> drop,
                                          double level, boolean vertical) {
        List<String> names = new ArrayList<>(r.getIndepVarNames());
        if (r.hasConstant()) names.add("_cons");
        double[] b = r.getCoefficients();
        double[] se = r.getStdErrors();
        boolean useT = r.getDfResidual() > 0 && ("ols".equals(kind) || "regress".equals(kind)
                || "areg".equals(kind) || "iv".equals(kind) || "2sls".equals(kind));
        double alpha = (100 - level) / 200.0;
        double crit = useT ? Distributions.invttail(r.getDfResidual(), alpha) : Distributions.invnormal(1 - alpha);
        List<String> labels = new ArrayList<>();
        List<double[]> rows = new ArrayList<>();
        for (int i = 0; i < names.size() && i < b.length; i++) {
            String n = names.get(i);
            if (!keep.isEmpty() && !containsIgnoreCase(keep, n)) continue;
            if (containsIgnoreCase(drop, n)) continue;
            double s = i < se.length ? se[i] : Double.NaN;
            labels.add(n);
            rows.add(new double[]{b[i], b[i] - crit * s, b[i] + crit * s});
        }
        if (labels.isEmpty()) throw new IllegalArgumentException("no coefficients to plot\nr(111);");
        double[] est = new double[rows.size()];
        double[] lo = new double[rows.size()];
        double[] hi = new double[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            est[i] = rows.get(i)[0];
            lo[i] = rows.get(i)[1];
            hi[i] = rows.get(i)[2];
        }
        GraphSpec spec = new GraphSpec();
        spec.setPainter(new ChartPainters.Interval(labels.toArray(new String[0]), est, lo, hi, !vertical, false, 0.0,
                GraphText.format("Coefficient with %s%% CI", fmtLevel(level))));
        spec.setTitle(r.getDepVarName() != null ? r.getDepVarName() : "");
        return spec;
    }

    private static void handleCoefplot(ParsedCommand cmd, ExecutionContext context) {
        ModelFit fit = context.getLastModelFit();
        if (fit == null || fit.result == null) {
            context.error("last estimates not found\nr(301);");
            return;
        }
        GraphSpec spec = buildCoefplot(fit.result, fit.kind, listOption(cmd, "keep"), listOption(cmd, "drop"),
                levelOption(cmd), cmd.hasOption("vertical"));
        applyOptions(cmd, spec);
        show(context, spec);
    }

    public static GraphSpec buildMarginsplot(List<Postestimation.MarginsTable> tables, boolean horizontal) {
        List<String> labels = new ArrayList<>();
        List<Double> est = new ArrayList<>();
        List<Double> lo = new ArrayList<>();
        List<Double> hi = new ArrayList<>();
        for (Postestimation.MarginsTable t : tables) {
            MarginsResult m = t.result;
            for (int i = 0; i < m.getVarNames().size(); i++) {
                String l = m.getVarNames().get(i);
                if (tables.size() > 1 && t.groupLabel != null && !t.groupLabel.isEmpty()) l = t.groupLabel + ": " + l;
                labels.add(l);
                est.add(m.getEffects()[i]);
                lo.add(m.getCiLow()[i]);
                hi.add(m.getCiHigh()[i]);
            }
        }
        double[] e = new double[est.size()];
        double[] a = new double[est.size()];
        double[] b = new double[est.size()];
        for (int i = 0; i < e.length; i++) {
            e[i] = est.get(i);
            a[i] = lo.get(i);
            b[i] = hi.get(i);
        }
        GraphSpec spec = new GraphSpec();
        spec.setPainter(new ChartPainters.Interval(labels.toArray(new String[0]), e, a, b, horizontal, false, 0.0,
                GraphText.format("Effects on %s", tables.get(0).result.getDepVarName())));
        spec.setTitle(GraphText.of("Average Marginal Effects with 95% CIs"));
        return spec;
    }

    private static void handleMarginsplot(ParsedCommand cmd, ExecutionContext context) {
        List<Postestimation.MarginsTable> tables = LAST_MARGINS.get(context);
        if (tables == null || tables.isEmpty()) {
            context.error("previous command was not margins\nr(301);");
            return;
        }
        GraphSpec spec = buildMarginsplot(tables, cmd.hasOption("horizontal"));
        applyOptions(cmd, spec);
        show(context, spec);
    }

    private static void handleRvfplot(ParsedCommand cmd, ExecutionContext context) {
        ModelFit fit = context.getLastModelFit();
        if (fit == null || fit.result == null) {
            context.error("last estimates not found\nr(301);");
            return;
        }
        if (fit.isMultiEquation() || fit.isOrdered()) {
            context.error("rvfplot not available after " + fit.commandName() + "\nr(301);");
            return;
        }
        DataFrame df = requireData(context);
        double[] xb = Postestimation.predict(fit, df, Postestimation.Statistic.XB, Double.NaN);
        double[] res = Postestimation.predict(fit, df, Postestimation.Statistic.RESIDUALS, Double.NaN);
        GraphSpec spec = buildResidualSpec(xb, res);
        applyOptions(cmd, spec);
        show(context, spec);
    }

    public static GraphSpec buildResidualSpec(double[] fitted, double[] residuals) {
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i < fitted.length; i++) {
            if (StatMissingValue.isMissing(fitted[i]) || StatMissingValue.isMissing(residuals[i])
                    || Double.isNaN(fitted[i]) || Double.isNaN(residuals[i])) continue;
            pts.add(new double[]{fitted[i], residuals[i]});
        }
        if (pts.isEmpty()) throw new IllegalArgumentException("no observations\nr(2000);");
        double[] x = new double[pts.size()];
        double[] y = new double[pts.size()];
        double lo = Double.MAX_VALUE;
        double hi = -Double.MAX_VALUE;
        for (int i = 0; i < x.length; i++) {
            x[i] = pts.get(i)[0];
            y[i] = pts.get(i)[1];
            lo = Math.min(lo, x[i]);
            hi = Math.max(hi, x[i]);
        }
        GraphSpec spec = new GraphSpec();
        GraphLayer sc = new GraphLayer(GraphLayer.Kind.SCATTER, "Residuals", "Fitted values");
        sc.setData(x, y);
        spec.addLayer(sc);
        GraphLayer zero = new GraphLayer(GraphLayer.Kind.LINE, "", "");
        zero.setData(new double[]{lo, hi}, new double[]{0, 0});
        zero.setLineWidth(1.5f);
        spec.addLayer(zero);
        spec.setShowLegend(false);
        spec.setXTitle(GraphText.of("Fitted values"));
        spec.setYTitle(GraphText.of("Residuals"));
        return spec;
    }

    // =====================================================================
    // helpers
    // =====================================================================

    static void show(ExecutionContext context, GraphSpec spec) {
        context.showGraph(spec);
        context.log("(graph drawn)");
    }

    static void applyOptions(ParsedCommand cmd, GraphSpec spec) {
        String v;
        if ((v = cmd.getOptionValue("title")) != null) spec.setTitle(stripQuotes(v));
        if ((v = cmd.getOptionValue("subtitle")) != null) spec.setSubtitle(stripQuotes(v));
        if ((v = cmd.getOptionValue("xtitle")) != null) spec.setXTitle(stripQuotes(v));
        if ((v = cmd.getOptionValue("ytitle")) != null) spec.setYTitle(stripQuotes(v));
        if ((v = cmd.getOptionValue("note")) != null) spec.setNote(stripQuotes(v));
        if (cmd.hasOption("nolegend") || "off".equalsIgnoreCase(cmd.getOptionValue("legend"))) {
            spec.setShowLegend(false);
        }
    }

    /** Text after the command word and before options / if / in. */
    static String commandBody(String raw) {
        String s = raw == null ? "" : raw.trim();
        int comma = topLevelComma(s);
        if (comma >= 0) s = s.substring(0, comma);
        s = s.replaceFirst("(?i)\\s+(if|in)\\s+.*$", "");
        int sp = s.indexOf(' ');
        return sp < 0 ? "" : s.substring(sp + 1).trim();
    }

    static int topLevelComma(String s) {
        int depth = 0;
        boolean quote = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') quote = !quote;
            else if (!quote && c == '(') depth++;
            else if (!quote && c == ')') depth--;
            else if (!quote && depth == 0 && c == ',') return i;
        }
        return -1;
    }

    private static String overVar(ParsedCommand cmd, DataFrame df) {
        String over = cmd.getOptionValue("over");
        if (over == null) return null;
        int c = over.indexOf(',');
        if (c >= 0) over = over.substring(0, c);
        over = over.trim();
        if (!df.hasColumn(over)) throw new IllegalArgumentException("variable " + over + " not found\nr(111);");
        return over;
    }

    /** Rows of each over() group, ordered by value (numeric) or alphabetically (string). */
    static Map<String, List<Integer>> groupRows(DataFrame df, String overVar) {
        Map<String, List<Integer>> out = new LinkedHashMap<>();
        int n = df.getRowCount();
        if (overVar == null) {
            List<Integer> all = new ArrayList<>();
            for (int i = 0; i < n; i++) all.add(i);
            out.put("", all);
            return out;
        }
        Series s = df.getColumn(overVar);
        if (s.isNumeric()) {
            TreeMap<Double, List<Integer>> byVal = new TreeMap<>();
            for (int i = 0; i < n; i++) {
                double v = s.getDouble(i);
                if (StatMissingValue.isMissing(v) || Double.isNaN(v)) continue;
                byVal.computeIfAbsent(v, k -> new ArrayList<>()).add(i);
            }
            for (Map.Entry<Double, List<Integer>> e : byVal.entrySet()) {
                String name = s.getString(e.getValue().get(0));
                // Two codes with the same label are still two groups.
                if (out.containsKey(name)) name += " (" + StatFormat.trimNumber(e.getKey()) + ")";
                out.put(name, e.getValue());
            }
        } else {
            TreeMap<String, List<Integer>> byStr = new TreeMap<>();
            for (int i = 0; i < n; i++) {
                String v = s.getString(i);
                if (v == null || v.isEmpty()) continue;
                byStr.computeIfAbsent(v, k -> new ArrayList<>()).add(i);
            }
            out.putAll(byStr);
        }
        return out;
    }

    /** Column with missing values as NaN. */
    static double[] column(DataFrame df, String var) {
        Series s = df.getColumn(var);
        double[] out = new double[df.getRowCount()];
        for (int i = 0; i < out.length; i++) {
            double v = s.getDouble(i);
            out[i] = StatMissingValue.isMissing(v) ? Double.NaN : v;
        }
        return out;
    }

    static void requireNumeric(DataFrame df, String var) {
        Series s = df.getColumn(var);
        if (s == null) throw new IllegalArgumentException("variable " + var + " not found\nr(111);");
        if (!s.isNumeric()) throw new IllegalArgumentException("string variables not allowed in varlist;\n"
                + var + " is a string variable\nr(109);");
    }

    static DataFrame requireData(ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) throw new IllegalStateException("no observations\nr(2000);");
        return df;
    }

    private static String firstVar(ParsedCommand cmd, String syntax) {
        List<String> vars = cmd.getVarList();
        if (vars.isEmpty()) throw new IllegalArgumentException("syntax: " + syntax + "\nr(100);");
        return vars.get(0);
    }

    static Integer intOption(ParsedCommand cmd, String name) {
        String v = cmd.getOptionValue(name);
        if (v == null) return null;
        try {
            return (int) Math.round(Double.parseDouble(v.trim()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("option " + name + "() requires a number\nr(198);");
        }
    }

    static List<String> listOption(ParsedCommand cmd, String name) {
        List<String> out = new ArrayList<>();
        String v = cmd.getOptionValue(name);
        if (v != null) for (String t : v.trim().split("\\s+")) if (!t.isEmpty()) out.add(t);
        return out;
    }

    static double levelOption(ParsedCommand cmd) {
        String v = cmd.getOptionValue("level");
        if (v == null) return 95;
        double l = Double.parseDouble(v.trim());
        if (l < 10 || l > 99.99) throw new IllegalArgumentException("level() must be between 10 and 99.99\nr(198);");
        return l;
    }

    private static String fmtLevel(double l) {
        return l == Math.rint(l) ? String.valueOf((int) l) : String.valueOf(l);
    }

    private static boolean containsIgnoreCase(List<String> list, String s) {
        for (String t : list) if (t.equalsIgnoreCase(s)) return true;
        return false;
    }

    static String stripQuotes(String s) {
        String t = s.trim();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) return t.substring(1, t.length() - 1);
        return t;
    }
}
