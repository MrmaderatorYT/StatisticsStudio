package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for bootstrap, jackknife, two-way clustering, tabstat, table and pwcorr. */
final class RobustDescHelp {

    private RobustDescHelp() {
    }

    static void register(Map<String, AdvancedHelp.Page> pages) {
        pages.put("bootstrap", new AdvancedHelp.Page(
                "Bootstrap sampling and estimation",
                "bootstrap exp_list [, reps(#) seed(#) cluster(varname) nodots level(#)] : command\n"
                        + "regress depvar indepvars, vce(bootstrap [, reps(#) seed(#)])",
                "Runs command once on the estimation sample, then reps() more times on samples "
                        + "drawn with replacement, and reports the standard deviation of each "
                        + "statistic across replications as its standard error, with normal-based "
                        + "z tests and confidence intervals. exp_list is _b (all coefficients, the "
                        + "default after an estimation command), _se, or expressions such as r(mean) "
                        + "or name=(_b[mpg]/_b[weight]). Results are posted to e(b) and e(V); after an "
                        + "estimation command the model keeps working with predict, margins and esttab.",
                new String[]{"reps(#) - number of replications, default 50",
                        "seed(#) - random-number seed for reproducible samples",
                        "cluster(var) - resample whole clusters",
                        "nodots - suppress the replication dots",
                        "level(#) - confidence level, default 95"},
                new String[]{"bootstrap _b, reps(200) seed(1): regress price mpg weight",
                        "bootstrap r(mean), reps(100): summarize price",
                        "regress price mpg, vce(bootstrap, reps(100) seed(42))"}));
        pages.put("jackknife", new AdvancedHelp.Page(
                "Jackknife estimation",
                "jackknife exp_list [, cluster(varname) nodots level(#)] : command\n"
                        + "regress depvar indepvars, vce(jackknife)",
                "Re-runs command leaving out one observation (or one cluster) at a time and "
                        + "computes the jackknife variance (n-1)/n * sum (theta_i - theta_bar)^2. "
                        + "Inference uses t with n-1 degrees of freedom. For a mean, the jackknife "
                        + "standard error equals the classical sd/sqrt(n).",
                new String[]{"cluster(var) - leave out one cluster at a time",
                        "nodots - suppress the replication dots"},
                new String[]{"jackknife _b: regress price mpg",
                        "jackknife r(mean): summarize price",
                        "regress price mpg weight, vce(jackknife)"}));
        pages.put("vce", new AdvancedHelp.Page(
                "Variance estimators for regress",
                "regress ..., vce(robust | cluster v1 [v2] | bootstrap [, reps(#) seed(#)] | jackknife)",
                "vce(cluster v1 v2) computes Cameron-Gelbach-Miller two-way cluster-robust "
                        + "standard errors V = V1 + V2 - V12, where V12 clusters on the intersection "
                        + "of v1 and v2 and each term carries the usual G/(G-1)*(N-1)/(N-K) "
                        + "correction. Inference uses t with min(G1,G2)-1 degrees of freedom.",
                new String[0],
                new String[]{"regress price mpg weight, vce(cluster foreign rep78)"}));
        pages.put("tabstat", new AdvancedHelp.Page(
                "Compact table of summary statistics",
                "tabstat varlist [if] [in] [, statistics(statname ...) by(var) columns(variables|statistics) nototal format(%fmt)]",
                "Displays summary statistics for a list of variables, optionally by the "
                        + "categories of another variable, with a Total row. Statistics: mean, "
                        + "count (n), sum, max, min, range, sd, variance, cv, semean, skewness, "
                        + "kurtosis, p1 p5 p10 p25 median/p50 p75 p90 p95 p99, iqr, q. "
                        + "Results are stored in r(StatTotal) and r(Stat#).",
                new String[]{"statistics() - statistics to show, default mean",
                        "by(var) - one block per category",
                        "columns() - variables (default) or statistics as columns",
                        "nototal - omit the Total row with by()"},
                new String[]{"tabstat price mpg weight, statistics(mean sd p50 n)",
                        "tabstat price, by(foreign) stat(mean sd) columns(statistics)"}));
        pages.put("table", new AdvancedHelp.Page(
                "Table of frequencies and summary statistics",
                "table [rowvar [colvar]] [if] [in] [, statistic(stat [varlist]) ... nototals nformat(%fmt)]",
                "Stata 17-style table. Without statistic() each cell is a frequency. "
                        + "statistic(mean price) and the other tabstat statistics, frequency and "
                        + "percent may be repeated; several statistics are stacked within each row. "
                        + "Totals are shown unless nototals is given.",
                new String[]{"statistic() - frequency, percent, mean, sd, median, min, max, sum, count, ...",
                        "nototals - suppress row and column totals"},
                new String[]{"table rep78 foreign",
                        "table foreign, statistic(mean price) statistic(sd price)",
                        "table rep78 foreign, statistic(mean mpg)"}));
        pages.put("pwcorr", new AdvancedHelp.Page(
                "Pairwise correlation coefficients",
                "pwcorr [varlist] [if] [in] [, sig star(#) obs listwise print(#) bonferroni sidak]",
                "Correlations computed for each pair of variables over all observations "
                        + "where both are non-missing (or listwise over all variables). "
                        + "Results in r(C), r(sig), r(Nobs); r(rho) and r(N) for two variables.",
                new String[]{"sig - show significance levels",
                        "star(#) - star coefficients significant at level #",
                        "obs - show number of observations",
                        "print(#) - show only coefficients significant at level #",
                        "listwise - drop observations missing on any variable",
                        "bonferroni | sidak - adjust significance levels"},
                new String[]{"pwcorr price mpg weight rep78, sig star(.05) obs"}));
    }
}
