package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for the graphics commands implemented in {@link GraphCommands}. */
final class GraphHelp {

    private GraphHelp() {
    }

    private static final String COMMON = "title(\"...\") subtitle() xtitle() ytitle() note() nolegend";

    static void register(Map<String, AdvancedHelp.Page> pages) {
        pages.put("graph", new AdvancedHelp.Page(
                "Bars, boxes, violins, pyramids, heat maps; export",
                "graph bar|hbar [(stat)] varlist [, over(var) [over(var2)] stack percent]\n"
                        + "graph box|hbox varlist [, over(var)]\n"
                        + "graph violin varlist [, over(var)]\n"
                        + "graph pyramid var [totalvar], over(var) [bins(#) percent]\n"
                        + "graph heatmap [varlist] [, half listwise]\n"
                        + "graph pie [varlist] [, over(var)]\n"
                        + "graph matrix varlist [, half]\n"
                        + "graph twoway ...\n"
                        + "graph export filename.{png|svg|pdf} [, width(#) height(#) scale(#) dpi(#)\n"
                        + "    background(none|white|theme|#RRGGBB) scheme(name) linewidth(#)\n"
                        + "    fontscale(#) legend(bottom|top|right|off) nogrid replace]",
                "graph bar draws vertical bars (hbar: horizontal) of a summary statistic of each "
                        + "variable within the groups of over(). The statistic is mean by default; "
                        + "(sum), (count), (median), (min), (max), (sd) and (p#) are also allowed. "
                        + "Without variables, bars show the percentage of observations in each group. "
                        + "With two over() options the first gives the colours and the second the "
                        + "places along the axis; stack puts the colours on top of each other.\n\n"
                        + "graph box draws box plots and graph violin the whole shape of each group. "
                        + "graph pyramid sets two groups back to back, one growing left and the other "
                        + "right; over() must have exactly two groups. graph heatmap colours the "
                        + "correlation of every pair of variables. by() repeats a bar, box or violin "
                        + "graph in a panel for each group.\n\n"
                        + "graph pie draws slices proportional to the sum of each variable, or to the "
                        + "sum (or count, with no variable) within over() groups. graph matrix draws a "
                        + "scatter-plot matrix.\n\n"
                        + "graph export writes the most recent graph (any of the above, twoway, "
                        + "kdensity, qnorm, coefplot, marginsplot, rvfplot, scatter, line, histogram "
                        + "or box) to a file, laid out by the same renderer that drew it on screen. "
                        + "The format follows the extension: PNG for images, SVG for vector figures "
                        + "that stay sharp in LaTeX or Word, PDF for print. background(none) gives a "
                        + "PNG with a real alpha channel and an SVG without a background rectangle. "
                        + "Defaults come from the graph rendering settings, on a white background. "
                        + "The Download button on any graph opens the same options with a live preview.",
                new String[]{
                        "over(varname) - Groups for bars, boxes, violins or pie slices.",
                        "by(varname) - A panel for each group, all on equal axes.",
                        "stack - Bars of the groups on top of each other.",
                        "percent - Each bar, or each side of a pyramid, adds up to 100.",
                        "bins(#) - Number of age-like classes in a pyramid (default about 12).",
                        "half - Lower triangle only (graph matrix, graph heatmap).",
                        "listwise - Correlations from observations complete in all variables.",
                        "width(#), height(#) - Export size in pixels, 100 to 8000; one alone keeps 8:5.",
                        "scale(#) - Text and line scale of the export; by default it grows with the size.",
                        "dpi(#) - Print resolution, any value from 36 to 2400. Without width() and height() "
                                + "a PNG gets the pixels a 6.4 x 4 inch figure needs: 300 gives 1920x1200, 500 gives "
                                + "3200x2000, 1024 gives 6554x4096 (up to 1250). With them the pixels stay as "
                                + "given and dpi() is only stored in the file. In a PDF it sets the page size.",
                        "background(none|white|theme|#RRGGBB) - Canvas fill; none is transparent.",
                        "scheme(name) - default, s2color, okabeito (colour-blind safe), grayscale, mono.",
                        "linewidth(#), fontscale(#) - Multipliers for lines and text.",
                        "legend(bottom|top|right|off) - Legend placement.",
                        "nogrid - Leave out the grid lines.",
                        "replace - Overwrite an existing export file.",
                        COMMON},
                new String[]{
                        "graph bar price, over(foreign)",
                        "graph bar (sum) weight (mean) price, over(rep78)",
                        "graph hbar (count) mpg, over(rep78)",
                        "graph bar, over(foreign) over(rep78) stack percent",
                        "graph box price, over(rep78)",
                        "graph violin mpg, over(foreign)",
                        "graph pyramid mpg, over(foreign)",
                        "graph heatmap price mpg weight length",
                        "graph pie, over(rep78)",
                        "graph matrix price mpg weight, half",
                        "graph export fig.png, width(1920) background(none) replace",
                        "graph export fig.png, dpi(500) replace",
                        "graph export fig.svg, scheme(okabeito) replace",
                        "graph export fig.pdf, dpi(300) replace"}));

        pages.put("kdensity", new AdvancedHelp.Page(
                "Univariate kernel density estimation",
                "kdensity varname [if] [in] [, kernel(name) bwidth(#) n(#) normal\n"
                        + "    over(varname) by(varname)]",
                "Draws a kernel density estimate evaluated at n equally spaced points over the "
                        + "range of the variable. The default bandwidth is Stata's optimal width "
                        + "0.9 m n^(-1/5), m = min(sd, IQR/1.349). Stores r(bwidth), r(n), r(kernel).",
                new String[]{
                        "kernel() - epanechnikov (default), epan2, gaussian, biweight, triangle, rectangle, cosine.",
                        "bwidth(#) - Half-width of the kernel.",
                        "n(#) - Number of evaluation points (default min(N, 50)).",
                        "normal - Overlay a normal density with the sample mean and sd.",
                        "over(varname) - A curve for each group.",
                        "by(varname) - A panel for each group, all on equal axes.",
                        COMMON},
                new String[]{"kdensity price", "kdensity mpg, kernel(gaussian) bwidth(2) normal",
                        "kdensity price, over(foreign)"}));

        pages.put("qnorm", new AdvancedHelp.Page(
                "Quantile-normal plot",
                "qnorm varname [if] [in]",
                "Plots the sorted values of varname against the quantiles of a normal distribution "
                        + "with the same mean and standard deviation, at plotting positions i/(N+1), "
                        + "with a 45-degree reference line.",
                new String[]{COMMON},
                new String[]{"qnorm price"}));

        pages.put("pnorm", new AdvancedHelp.Page(
                "Standardized normal probability plot",
                "pnorm varname [if] [in]",
                "Plots Normal F[(x - mean)/sd] against the empirical probability i/(N+1), with a "
                        + "45-degree reference line. Sensitive to non-normality in the middle of the data.",
                new String[]{COMMON},
                new String[]{"pnorm mpg"}));

        pages.put("coefplot", new AdvancedHelp.Page(
                "Plot estimated coefficients",
                "coefplot [, keep(names) drop(names) level(#) vertical]",
                "After any estimation command, plots each coefficient of e(b) with its confidence "
                        + "interval built from e(V): t critical values after regress, z otherwise. "
                        + "A dashed line marks zero.",
                new String[]{
                        "keep(names) / drop(names) - Choose coefficients, e.g. drop(_cons).",
                        "level(#) - Confidence level (default 95).",
                        "vertical - Coefficients along the x axis.",
                        COMMON},
                new String[]{"regress price mpg weight foreign", "coefplot, drop(_cons)"}));

        pages.put("marginsplot", new AdvancedHelp.Page(
                "Graph the results of margins",
                "marginsplot [, horizontal]",
                "Plots the marginal effects of the most recent margins command with their 95% "
                        + "confidence intervals.",
                new String[]{"horizontal - Effects along the x axis.", COMMON},
                new String[]{"logit foreign mpg weight", "margins, dydx(*)", "marginsplot"}));

        pages.put("rvfplot", new AdvancedHelp.Page(
                "Residual-versus-fitted plot",
                "rvfplot",
                "After regress (or another single-equation model), plots residuals against fitted "
                        + "values with a reference line at zero.",
                new String[]{COMMON},
                new String[]{"regress price mpg weight", "rvfplot"}));
    }
}
