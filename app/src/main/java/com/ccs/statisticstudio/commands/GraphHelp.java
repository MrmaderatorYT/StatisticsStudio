package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for the graphics commands implemented in {@link GraphCommands}. */
final class GraphHelp {

    private GraphHelp() {
    }

    private static final String COMMON = "title(\"...\") subtitle() xtitle() ytitle() note() nolegend";

    static void register(Map<String, AdvancedHelp.Page> pages) {
        pages.put("graph", new AdvancedHelp.Page(
                "Bar, pie and matrix graphs; graph export",
                "graph bar|hbar [(stat)] varlist [, over(var) options]\n"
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
                        "over(varname) - Groups for bars or pie slices.",
                        "half - Lower triangle only (graph matrix).",
                        "width(#), height(#) - Export size in pixels, 100 to 8000; one alone keeps 8:5.",
                        "scale(#) - Text and line scale of the export; by default it grows with the size.",
                        "dpi(#) - Print resolution stored in a PNG and used for the PDF page size.",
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
                        "graph pie, over(rep78)",
                        "graph matrix price mpg weight, half",
                        "graph export fig.png, width(1920) background(none) replace",
                        "graph export fig.svg, scheme(okabeito) replace",
                        "graph export fig.pdf, dpi(300) replace"}));

        pages.put("kdensity", new AdvancedHelp.Page(
                "Univariate kernel density estimation",
                "kdensity varname [if] [in] [, kernel(name) bwidth(#) n(#) normal]",
                "Draws a kernel density estimate evaluated at n equally spaced points over the "
                        + "range of the variable. The default bandwidth is Stata's optimal width "
                        + "0.9 m n^(-1/5), m = min(sd, IQR/1.349). Stores r(bwidth), r(n), r(kernel).",
                new String[]{
                        "kernel() - epanechnikov (default), epan2, gaussian, biweight, triangle, rectangle, cosine.",
                        "bwidth(#) - Half-width of the kernel.",
                        "n(#) - Number of evaluation points (default min(N, 50)).",
                        "normal - Overlay a normal density with the sample mean and sd.",
                        COMMON},
                new String[]{"kdensity price", "kdensity mpg, kernel(gaussian) bwidth(2) normal"}));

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
