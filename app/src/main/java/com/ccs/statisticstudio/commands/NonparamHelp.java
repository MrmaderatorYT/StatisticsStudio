package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for the nonparametric and contingency-table tests. */
final class NonparamHelp {

    private NonparamHelp() {
    }

    private static AdvancedHelp.Page p(String t, String s, String d, String[] o, String[] e) {
        return new AdvancedHelp.Page(t, s, d, o, e);
    }

    static void register(Map<String, AdvancedHelp.Page> pages) {
        pages.put("ranksum", p("Wilcoxon rank-sum (Mann-Whitney) test",
                "ranksum varname [if] [in], by(groupvar) [porder]",
                "Tests whether two independent samples come from populations with the same "
                        + "distribution. Uses midranks for ties and the tie-adjusted normal "
                        + "approximation.",
                new String[]{"by(groupvar) - Grouping variable with exactly two values (required).",
                        "porder - Also report P(var in group 1 > var in group 2)."},
                new String[]{"ranksum mpg, by(foreign)"}));
        pages.put("signrank", p("Wilcoxon matched-pairs signed-rank test",
                "signrank varname = exp [if] [in]",
                "Tests that the distribution of varname - exp is symmetric about zero. exp is "
                        + "either a second variable (paired test) or a number. Zero differences "
                        + "are kept and the variance is adjusted for zeros and ties, as in Stata.",
                new String[0],
                new String[]{"signrank mpg = 20", "signrank price = weight"}));
        pages.put("kwallis", p("Kruskal-Wallis equality-of-populations rank test",
                "kwallis varname [if] [in], by(groupvar)",
                "Tests whether k independent samples come from the same population. Reports "
                        + "the H statistic with and without the correction for ties, both "
                        + "distributed chi2(k-1) under H0.",
                new String[]{"by(groupvar) - Grouping variable (required)."},
                new String[]{"kwallis mpg, by(rep78)"}));
        pages.put("spearman", p("Spearman's rank correlation",
                "spearman varlist [if] [in] [, stats(rho p obs) pw]",
                "Computes Spearman's rho with a t-based test of independence. With more than "
                        + "two variables a correlation matrix is displayed using listwise "
                        + "deletion unless pw is given.",
                new String[]{"stats(list) - Show rho, p and/or obs in the matrix.",
                        "pw - Pairwise deletion of missing values."},
                new String[]{"spearman mpg price", "spearman mpg price weight, stats(rho p)"}));
        pages.put("ktau", p("Kendall's rank correlation",
                "ktau varlist [if] [in]",
                "Computes Kendall's tau-a and tau-b, the score S, its tie-corrected standard "
                        + "error and a continuity-corrected test of independence for each pair.",
                new String[0],
                new String[]{"ktau mpg price"}));
        pages.put("ksmirnov", p("Kolmogorov-Smirnov equality-of-distributions test",
                "ksmirnov varname [if] [in], by(groupvar)\nksmirnov varname = exp [if] [in]",
                "Two-sample form compares the empirical distributions of two groups and "
                        + "reports one-sided and combined D with asymptotic p-values plus an "
                        + "exact permutation p-value (ties handled). One-sample form compares "
                        + "with a theoretical cumulative distribution given by exp.",
                new String[]{"by(groupvar) - Grouping variable with exactly two values."},
                new String[]{"ksmirnov mpg, by(foreign)",
                        "summarize mpg",
                        "ksmirnov mpg = normal((mpg - r(mean))/r(sd))"}));
        pages.put("swilk", p("Shapiro-Wilk normality test",
                "swilk varlist [if] [in]",
                "Shapiro-Wilk W test for normality using Royston's (1992, 1995) "
                        + "approximation (AS R94); V is (1-W) relative to its median under "
                        + "normality, z the normalising transformation. Requires 4 <= n.",
                new String[0],
                new String[]{"swilk mpg trunk"}));
        pages.put("prtest", p("Tests of proportions",
                "prtest varname == #p [if] [in] [, level(#)]\n"
                        + "prtest varname1 == varname2 [if] [in] [, level(#)]\n"
                        + "prtest varname [if] [in], by(groupvar) [level(#)]",
                "Large-sample z tests on proportions of 0/1 variables. Two-sample tests use "
                        + "the pooled proportion under H0 and the unpooled standard error for "
                        + "the confidence interval.",
                new String[]{"by(groupvar) - Compare two groups.", "level(#) - Confidence level."},
                new String[]{"prtest foreign == .4", "gen hi = mpg > 20", "prtest hi, by(foreign)"}));
        pages.put("sdtest", p("Variance-comparison tests",
                "sdtest varname == # [if] [in] [, level(#)]\n"
                        + "sdtest varname1 == varname2 [if] [in] [, level(#)]\n"
                        + "sdtest varname [if] [in], by(groupvar) [level(#)]",
                "One-sample chi2 test that the standard deviation equals #, or the F test "
                        + "that two standard deviations are equal (ratio of variances).",
                new String[]{"by(groupvar) - Compare two groups.", "level(#) - Confidence level."},
                new String[]{"sdtest mpg == 5", "sdtest mpg, by(foreign)"}));
        pages.put("tabulate", p("Tables of frequencies, with tests for two variables",
                "tabulate varname [if] [in] [, missing]\n"
                        + "tabulate var1 var2 [if] [in] [, chi2 exact lrchi2 V expected missing]",
                "Counts the values of one variable, or cross-tabulates two with, on request, tests of "
                        + "independence. Fisher's exact test is computed by full enumeration of "
                        + "tables with the observed margins (2x2 tables also report the "
                        + "one-sided p-value).",
                new String[]{"chi2 - Pearson chi2 test.", "exact - Fisher's exact test.",
                        "lrchi2 - Likelihood-ratio chi2.", "V - Cramer's V.",
                        "expected - Show expected frequencies in each cell.",
                        "missing - Count missing values too; without it they are left out."},
                new String[]{"tabulate rep78, missing", "tabulate rep78 foreign, chi2 lrchi2 V", "tab foreign rep78, exact expected"}));
    }
}
