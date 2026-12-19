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
                        + "graph export filename.{svg|png|pdf} [, replace width(#) height(#) dpi(#)]",
                "graph bar draws vertical bars (hbar: horizontal) of a summary statistic of each "
                        + "variable within the groups of over(). The statistic is mean by default; "
                        + "(sum), (count), (median), (min), (max), (sd) and (p#) are also allowed. "
                        + "Without variables, bars show the percentage of observations in each group. "
                        + "graph pie draws slices proportional to the sum of each variable, or to the "
                        + "sum (or count, with no variable) within over() groups. graph matrix draws a "
                        + "scatter-plot matrix. graph export writes the most recent graph as SVG, PNG "
                        + "or PDF on a white background.",
                new String[]{
                        "over(varname) - Groups for bars or pie slices.",
                        "half - Lower triangle only (graph matrix).",
                        "replace - Overwrite an existing export file.",
                        "width(#) - Pixels for SVG/PNG (default 900/1800), points for PDF (default 648).",
                        "height(#) - SVG height; PNG/PDF keep the graph's aspect ratio.",
                        "dpi(#) - PNG resolution for a 9-inch-wide figure when width() is not given.",
                        COMMON},
                new String[]{
                        "graph bar price, over(foreign)",
                        "graph bar (sum) weight (mean) price, over(rep78)",
                        "graph hbar (count) mpg, over(rep78)",
                        "graph pie, over(rep78)",
                        "graph matrix price mpg weight, half",
                        "graph export fig.png, width(2000) replace",
                        "graph export fig.pdf, replace"}));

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
