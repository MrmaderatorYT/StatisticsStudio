package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for effect sizes, planning, missing values, ROC curves, survival, demos and explain. */
final class StudyHelp {

    private StudyHelp() {
    }

    private static final String COMMON = "title(\"...\") subtitle() xtitle() ytitle() note() nolegend";

    static void register(Map<String, AdvancedHelp.Page> pages) {
        pages.put("esize", new AdvancedHelp.Page(
                "Effect size",
                "esize twosample varname, by(groupvar) [all]\n"
                        + "esize unpaired varname1 == varname2 [, all]\n"
                        + "esize paired varname1 == varname2\n"
                        + "esize anova varname, by(groupvar)\n"
                        + "esize table rowvar colvar",
                "Tells how large a difference is, which a p-value does not: with enough observations "
                        + "even a trifle becomes statistically significant. For two means it reports "
                        + "Cohen's d and Hedges's g, the difference counted in standard deviations, with "
                        + "confidence intervals, and the chance that a random value of one group exceeds "
                        + "one of the other. For several groups it reports eta-squared and "
                        + "omega-squared, the share of the variation the groups account for; for a table, "
                        + "Cramer's V, and for a two-by-two table also the odds ratio and the risk ratio.\n\n"
                        + "The words small, medium and large follow Cohen's rough scale. What matters in "
                        + "practice is a question for the subject, not for the scale.",
                new String[]{
                        "by(groupvar) - Variable that forms the groups.",
                        "all - Also Glass's delta and the point-biserial correlation.",
                        "glassdelta - Also Glass's delta, which counts in the spread of one group.",
                        "pbcorr - Also the point-biserial correlation.",
                        "level(#) - Confidence level (default 95)."},
                new String[]{
                        "esize twosample price, by(foreign)",
                        "esize paired bp_before == bp_after",
                        "esize anova mpg, by(rep78)",
                        "esize table drug relapse"}));

        pages.put("power", new AdvancedHelp.Page(
                "Sample size and power",
                "power onemean m0 ma, sd(#)\n"
                        + "power twomeans m1 m2, sd(#)\n"
                        + "power pairedmeans before after, sddiff(#)\n"
                        + "power oneproportion p0 pa\n"
                        + "power twoproportions p1 p2\n"
                        + "power onecorrelation r0 ra\n"
                        + "power oneway [m1 m2 m3 ...] [, varerror(#)]\n"
                        + "power logrank s1 s2",
                "Counts, before a study starts, how many observations it needs. Give the values you "
                        + "expect and it finds the sample; add n() and it finds the power of that sample; "
                        + "give both n() and power() without the last value and it finds the smallest "
                        + "difference such a study can notice.\n\n"
                        + "Power is the chance of finding an effect that really exists. With a power of "
                        + "80% one real effect in five is still missed. Take the expected difference from "
                        + "earlier studies or from what would matter in practice, not from the data the "
                        + "test will use.\n\n"
                        + "Several numbers in alpha(), power() or n() give a table, and graph draws the "
                        + "power curve. logrank compares the shares surviving to the end of the study in "
                        + "two groups.",
                new String[]{
                        "n(numlist) - Total sample; for pairs, the number of pairs.",
                        "n1(#) - Size of the first group.",
                        "n2(#) - Size of the second group.",
                        "nratio(#) - Size of the second group relative to the first (default 1).",
                        "power(numlist) - Wanted power (default 0.8).",
                        "alpha(numlist) - Significance level (default 0.05).",
                        "onesided - One-sided test.",
                        "sd(#) - Standard deviation (default 1).",
                        "sd1(#) - Standard deviation of the first group.",
                        "sd2(#) - Standard deviation of the second group.",
                        "sddiff(#) - Standard deviation of the changes, for pairedmeans.",
                        "corr(#) - Correlation of the two measurements, instead of sddiff().",
                        "varerror(#) - Variance within groups, for oneway (default 1).",
                        "ngroups(#) - Number of groups, for oneway with f().",
                        "f(#) - Cohen's f, for oneway without group means.",
                        "graph - Draw the power curve.",
                        COMMON},
                new String[]{
                        "power twomeans 120 128, sd(15)",
                        "power twomeans 120 128, sd(15) power(0.7 0.8 0.9) graph",
                        "power twoproportions 0.3 0.45, n(200)",
                        "power twomeans 0, sd(10) n(60) power(0.8)",
                        "power oneway, ngroups(4) f(0.25)",
                        "power logrank 0.5 0.7"}));

        pages.put("ciwidth", new AdvancedHelp.Page(
                "Sample for a wanted precision",
                "ciwidth oneproportion [p] , width(numlist) [population(#)]\n"
                        + "ciwidth onemean , width(numlist) sd(#)",
                "Counts how many answers a survey needs for its confidence interval to be as narrow as "
                        + "you want. width() is the whole interval: a margin of plus or minus 3 percentage "
                        + "points is width(0.06). With n() instead of width() it finds the margin of a given "
                        + "sample.\n\n"
                        + "Without p the share is taken as one half, the hardest case. The margin counts "
                        + "only the chance of who got into a random sample, not badly worded questions or "
                        + "people who refused to answer.",
                new String[]{
                        "width(numlist) - Wanted width of the interval.",
                        "n(numlist) - Sample sizes to find the margin for.",
                        "population(#) - Size of a small population, for oneproportion.",
                        "sd(#) - Standard deviation, for onemean (default 1).",
                        "level(#) - Confidence level (default 95).",
                        "graph - Draw the margin against the sample size.",
                        COMMON},
                new String[]{
                        "ciwidth oneproportion, width(0.06)",
                        "ciwidth oneproportion, width(0.1) population(400)",
                        "ciwidth oneproportion, n(100 500 1000) graph",
                        "ciwidth onemean, width(4) sd(15)"}));

        pages.put("misstable", new AdvancedHelp.Page(
                "Missing values",
                "misstable summarize [varlist] [if] [in] [, all]\n"
                        + "misstable patterns [varlist] [if] [in] [, frequency]\n"
                        + "misstable graph [varlist] [if] [in]",
                "Shows where values are missing. summarize counts them for each variable; patterns "
                        + "shows which are missing together, one row per combination, 1 for a value that is "
                        + "there and 0 for a missing one; graph draws both.\n\n"
                        + "Most commands drop an observation with any missing value among their variables, "
                        + "so a few holes in many variables can cost half the sample. If the holes are not "
                        + "random, for example when the sickest did not come back, results from the rest "
                        + "are biased.",
                new String[]{
                        "all - List also the variables without missing values.",
                        "frequency - Counts instead of percentages.",
                        COMMON},
                new String[]{
                        "misstable summarize",
                        "misstable patterns, frequency",
                        "misstable graph"}));

        pages.put("roctab", new AdvancedHelp.Page(
                "ROC curve of a marker",
                "roctab outcome score [if] [in] [, graph detail level(#)]",
                "Shows how well a number tells those who have the outcome from those who do not. For "
                        + "every possible cutoff it finds the sensitivity, the share of the ill who are "
                        + "recognised, and the specificity, the share of the healthy who are cleared. The "
                        + "area under the curve is the chance that a random ill person has a higher value "
                        + "than a random healthy one: 0.5 is a coin toss, 1 is no mistakes.\n\n"
                        + "The outcome has two values; the larger one is the event. The best cutoff "
                        + "reported has the largest sum of sensitivity and specificity, which is right only "
                        + "when both mistakes cost the same.",
                new String[]{
                        "graph - Draw the curve.",
                        "detail - Sensitivity and specificity at every cutoff.",
                        "level(#) - Confidence level (default 95).",
                        COMMON},
                new String[]{
                        "roctab relapse severity, graph",
                        "roctab relapse severity, detail"}));

        pages.put("roccomp", new AdvancedHelp.Page(
                "Compare ROC curves",
                "roccomp outcome score1 score2 [score3 ...] [if] [in] [, graph level(#)]",
                "Tests whether several markers measured on the same people recognise the outcome "
                        + "equally well (the test of DeLong and others). Only observations with every marker "
                        + "are used.",
                new String[]{
                        "graph - Draw the curves on one graph.",
                        "level(#) - Confidence level (default 95).",
                        COMMON},
                new String[]{
                        "roccomp relapse severity age, graph"}));

        pages.put("lroc", new AdvancedHelp.Page(
                "ROC curve of the last model",
                "lroc [, nograph detail level(#)]",
                "Draws the ROC curve for the probabilities of the last logit or probit, or for the "
                        + "predictions of dtree or svm with two groups. A model is judged here on the data "
                        + "it was fitted to, so on new observations expect somewhat worse. See roctab for "
                        + "how to read the area.",
                new String[]{
                        "nograph - Table only.",
                        "detail - Sensitivity and specificity at every cutoff.",
                        "level(#) - Confidence level (default 95).",
                        COMMON},
                new String[]{
                        "logit relapse drug age severity",
                        "lroc"}));

        pages.put("lsens", new AdvancedHelp.Page(
                "Sensitivity and specificity by cutoff",
                "lsens [, title(\"...\")]",
                "Draws how the sensitivity and specificity of the last logit, probit, dtree or svm "
                        + "change with the probability from which the event is announced. A low cutoff misses "
                        + "few events but raises many false alarms. estat classification shows the table for "
                        + "one cutoff.",
                new String[]{COMMON},
                new String[]{
                        "logit relapse drug age severity",
                        "lsens",
                        "estat classification, cutoff(0.4)"}));

        pages.put("stset", new AdvancedHelp.Page(
                "Declare survival data",
                "stset timevar [if] , failure(eventvar [== #])\n"
                        + "stset\n"
                        + "stset, clear",
                "Tells which variable holds the time and which says how it ended: with the event, or "
                        + "because the observation stopped before it. Those who did not live to the event "
                        + "are not thrown away and not counted as if nothing would ever happen to them: they "
                        + "count for as long as they were seen. sts, stsum and stcox use the declaration. "
                        + "Without arguments it shows the current one.\n\n"
                        + "One row per person. Delayed entry and several rows per person are not supported.",
                new String[]{
                        "failure(eventvar) - Event when the variable is neither 0 nor missing; failure(x == 2) picks one value.",
                        "id(varname) - Checked: each person must have one row.",
                        "clear - Forget the declaration."},
                new String[]{
                        "stset weeks, failure(relapse)",
                        "stset"}));

        pages.put("sts", new AdvancedHelp.Page(
                "Survival curves",
                "sts graph [, by(groupvar) ci risktable failure]\n"
                        + "sts list [, by(groupvar) at(numlist)]\n"
                        + "sts test groupvar [, wilcoxon]\n"
                        + "sts graph timevar, failure(eventvar) [by(groupvar)]",
                "The Kaplan-Meier curve: the share of people still without the event at each moment. "
                        + "It steps down at every event; ticks mark those whose observation ended earlier. "
                        + "sts test compares groups over the whole time with the log-rank test. Works after "
                        + "stset, or with the time and failure() written out.\n\n"
                        + "The right end of a curve rests on the few who were seen that long, so look at the "
                        + "numbers at risk before believing it.",
                new String[]{
                        "by(groupvar) - A curve for each group.",
                        "ci - Confidence bands.",
                        "risktable - Numbers still observed, under the graph.",
                        "failure - Share with the event instead of without it.",
                        "at(numlist) - Rows of sts list only at these times.",
                        "wilcoxon - Weigh early events more in sts test.",
                        "level(#) - Confidence level (default 95).",
                        COMMON},
                new String[]{
                        "stset weeks, failure(relapse)",
                        "sts graph, by(drug) risktable",
                        "sts test drug",
                        "sts list, by(drug) at(4 12 26)"}));

        pages.put("stsum", new AdvancedHelp.Page(
                "Survival times in brief",
                "stsum [if] [in] [, by(groupvar)]",
                "Total time observed, events per unit of time and the times by which a quarter, half "
                        + "and three quarters had the event. A dot means that the curve never fell that "
                        + "far. Use the median here rather than the mean of the time variable, which takes "
                        + "the end of observation for the event.",
                new String[]{"by(groupvar) - Separately for each group."},
                new String[]{
                        "stset weeks, failure(relapse)",
                        "stsum, by(drug)"}));

        pages.put("stcox", new AdvancedHelp.Page(
                "Cox proportional hazards model",
                "stcox indepvars [if] [in] [, nohr efron level(#)]",
                "Finds how each variable changes the hazard, the rate at which the event happens to "
                        + "those still waiting for it. A hazard ratio of 1 means no difference, 0.5 half the "
                        + "rate, 2 twice the rate. Write i.varname for a variable whose numbers are codes.\n\n"
                        + "The model assumes that the ratio stays the same over time; estat phtest checks "
                        + "it. A hazard ratio of 0.5 does not mean living twice as long.",
                new String[]{
                        "nohr - Show coefficients instead of hazard ratios.",
                        "efron - Efron's method for events at the same time (default: Breslow's).",
                        "level(#) - Confidence level (default 95)."},
                new String[]{
                        "stset weeks, failure(relapse)",
                        "stcox drug age severity",
                        "estat phtest",
                        "estat concordance"}));

        pages.put("demo", new AdvancedHelp.Page(
                "Statistics in pictures",
                "demo ci [varname] [, n(#) reps(#) level(#)]\n"
                        + "demo size [varname] [, n(numlist) level(#)]\n"
                        + "demo clt [varname] [, n(numlist) reps(#)]\n"
                        + "demo lln [, p(#) n(#)]\n"
                        + "demo pvalue [, effect(#) n(#) reps(#)]",
                "Draws many samples to show what statistics promises. ci: how many confidence "
                        + "intervals contain the truth. size: how intervals narrow as the sample grows. clt: "
                        + "why averages follow the normal curve even when single values do not. lln: how the "
                        + "share of heads settles down. pvalue: which p-values studies get when there is no "
                        + "effect, and when there is one of effect() standard deviations.\n\n"
                        + "With a variable, samples are drawn from its values taken as the whole "
                        + "population. The data in memory do not change.",
                new String[]{
                        "n(numlist) - Size of a sample, or sizes to compare.",
                        "reps(#) - Number of samples.",
                        "level(#) - Confidence level (default 95).",
                        "p(#) - Chance of a success (default 0.5).",
                        "effect(#) - True difference in standard deviations (default 0).",
                        "seed(#) - The same number repeats the picture.",
                        COMMON},
                new String[]{
                        "demo ci",
                        "demo ci price, n(10)",
                        "demo size",
                        "demo clt price",
                        "demo lln, p(0.3)",
                        "demo pvalue, effect(0.5) n(30)"}));

        pages.put("pwmean", new AdvancedHelp.Page(
                "Pairwise comparisons of means",
                "pwmean varname [if] [in], over(groupvar) [mcompare(method) unequal graph level(#)]",
                "Compares the mean of a variable between every pair of groups. An analysis of "
                        + "variance only says that some groups differ; this command says which. The more "
                        + "pairs are compared, the easier it is to meet a \"significant\" difference by "
                        + "pure chance, so the p-values are corrected.\n\nThe usual choice is tukey, made "
                        + "for exactly this: all pairs of means. holm suits any set of tests and is never "
                        + "worse than bonferroni, but gives no intervals. scheffe is the most cautious. "
                        + "Add unequal when the groups are spread differently: each pair then uses its "
                        + "own spreads (Games-Howell).",
                new String[]{
                        "over(groupvar) - Variable that forms the groups.",
                        "mcompare(method) - Correction: tukey (default), bonferroni, holm, sidak, scheffe or noadjust.",
                        "unequal - Do not assume that the groups are spread equally.",
                        "graph - Draw the interval of every difference.",
                        "level(#) - Confidence level (default 95)."},
                new String[]{
                        "pwmean mpg, over(rep78)",
                        "pwmean mpg, over(rep78) unequal graph",
                        "pwmean marker, over(severity) mcompare(holm)"}));

        pages.put("dunntest", new AdvancedHelp.Page(
                "Dunn's test: pairs of groups by ranks",
                "dunntest varname [if] [in], by(groupvar) [ma(method)]",
                "Says which groups differ after kwallis found that some do. Like that test it "
                        + "compares ranks, so far values and skewed data do not spoil it. The p-values "
                        + "are corrected for the number of pairs.",
                new String[]{
                        "by(groupvar) - Variable that forms the groups.",
                        "ma(method) - Correction: holm (default), bonferroni, sidak or noadjust."},
                new String[]{
                        "kwallis mpg, by(rep78)",
                        "dunntest mpg, by(rep78)"}));

        pages.put("mixed", new AdvancedHelp.Page(
                "Mixed-effects linear regression",
                "mixed depvar [indepvars] [if] [in] || group: [varlist] [, covariance(type) noconstant] [|| inner: ...] [, reml level(#)]",
                "Fits a regression to observations that come in groups: visits of the same "
                        + "patient, pupils of the same class, years of the same person. Ordinary "
                        + "regression takes such observations for independent and promises too much "
                        + "precision. Here every group may have its own level, and with variables after "
                        + "the colon its own slope too; the output shows how much groups differ (the "
                        + "variance of the random effects) and how much is left inside them.\n\nList larger "
                        + "groups first when groups lie inside each other: || school: || class:. The "
                        + "likelihood-ratio test at the foot compares the model with ordinary regression. "
                        + "Use reml with few groups; it does not underestimate the variances.\n\nAfterwards "
                        + "estat icc gives the share of variation that lies between groups, predict with "
                        + "reffects the effect of each group, and predict with fitted the prediction for "
                        + "its own group.",
                new String[]{
                        "covariance(type) - Random effects of one group: independent (default), unstructured or identity.",
                        "noconstant - Leave out the random level, keep the slopes.",
                        "reml - Restricted maximum likelihood instead of maximum likelihood.",
                        "level(#) - Confidence level (default 95)."},
                new String[]{
                        "mixed ln_wage tenure || idcode:",
                        "estat icc",
                        "predict effect, reffects",
                        "mixed ln_wage tenure union || idcode: tenure, covariance(unstructured) reml"}));

        pages.put("mi", new AdvancedHelp.Page(
                "Multiple imputation of missing values",
                "mi impute chained [(method)] varlist [= predictors] [, add(#) rseed(#) burnin(#) knn(#) replace]\n"
                        + "mi impute {regress | pmm | logit} varname [predictors] [, add(#) rseed(#) replace]\n"
                        + "mi estimate: command\n"
                        + "mi describe\n"
                        + "mi extract #, clear\n"
                        + "mi unset",
                "Fills missing values so that nothing is lost and nothing is pretended. Each "
                        + "gap is filled several times with plausible values that differ from copy to "
                        + "copy, the model is fitted to every copy, and the results are combined; the "
                        + "spread between copies tells how uncertain the filling was. Filling once, for "
                        + "example with the mean, would make the results look more certain than they "
                        + "are.\n\nmi impute makes the copies, twenty unless add() says otherwise. The open "
                        + "data keep their gaps, and mi estimate: before a model uses the copies. The "
                        + "method follows from the variable: logit for 0 and 1, pmm for the rest, which "
                        + "borrows values seen in similar observations; regress draws from the normal "
                        + "curve. Put in the outcome and every variable of the later model.\n\nThe method "
                        + "rests on the gaps depending only on what is in the data. If the sickest "
                        + "patients stayed away for that very reason, no imputation can restore them.",
                new String[]{
                        "add(#) - Number of filled copies (default 20).",
                        "rseed(#) - The same number repeats the same filling.",
                        "replace - Make the copies anew instead of adding to them.",
                        "burnin(#) - Rounds before the first copy (default 10).",
                        "knn(#) - For pmm: from how many similar observations to borrow (default 5).",
                        "clear - For extract: replace the open data with that copy."},
                new String[]{
                        "mi impute chained bp_after smoker marker = age drug bp_before relapse, add(10) rseed(1)",
                        "mi describe",
                        "mi estimate: regress bp_after drug age smoker",
                        "mi estimate: logit relapse drug marker"}));

        pages.put("explain", new AdvancedHelp.Page(
                "The last result in plain words",
                "explain",
                "Retells the last test, model or calculation without jargon: what came out, how large "
                        + "it is, and what does not follow from it. Knows ttest, ranksum, signrank, kwallis, "
                        + "oneway, prtest, correlate, spearman, ktau, pwcorr, tabulate of two variables, "
                        + "swilk, regression models, sts test, stcox, roctab, roccomp, lroc, misstable, "
                        + "power, ciwidth, pwmean, dunntest, mixed and mi estimate.\n\n"
                        + "\"Which test?\" in the menu goes the other way: from your question to a test.",
                new String[0],
                new String[]{
                        "ttest price, by(foreign)",
                        "explain"}));
    }
}
