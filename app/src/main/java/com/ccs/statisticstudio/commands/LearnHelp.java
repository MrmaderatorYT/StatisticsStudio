package com.ccs.statisticstudio.commands;

import java.util.Map;

/** Help pages for the commands implemented in {@link LearnCommands}. */
final class LearnHelp {

    private LearnHelp() {
    }

    private static final String COMMON = "title(\"...\") subtitle() xtitle() ytitle() note() nolegend";

    static void register(Map<String, AdvancedHelp.Page> pages) {
        pages.put("dtree", new AdvancedHelp.Page(
                "Decision tree",
                "dtree depvar indepvars [if] [in] [, maxdepth(#) minsplit(#) minleaf(#) cp(#)\n"
                        + "    class regression cv(#) seed(#) generate(newvar) nograph]",
                "Finds the yes-or-no questions that split the data into groups with outcomes as "
                        + "alike as possible, and draws them as a tree. \"Yes\" goes left. Each leaf shows "
                        + "a percentage and the number of observations behind it: a leaf of 100% with "
                        + "n = 3 says far less than one of 80% with n = 300.\n\n"
                        + "The outcome is treated as groups when it is text, has value labels or takes at "
                        + "most five whole values, and as an amount otherwise. Text, labelled and "
                        + "two-valued predictors, and those written i.varname, are split by category. "
                        + "Observations with a missing value are left out.\n\n"
                        + "Questions are chosen by the Gini index (variance for an amount), and weak "
                        + "branches are pruned. A tree always fits its own sample well; cv() shows how "
                        + "well it predicts observations it has not seen.",
                new String[]{
                        "maxdepth(#) - Most questions in a row, 1 to 12 (default 3).",
                        "minsplit(#) - Fewest observations a group needs to be split (default 20).",
                        "minleaf(#) - Fewest observations in a leaf (default 7).",
                        "cp(#) - Improvement a split must bring, as a share of the total (default 0.01).",
                        "class - Treat the outcome as groups.",
                        "regression - Treat the outcome as an amount; leaves show means.",
                        "cv(#) - Accuracy by cross-validation with # parts.",
                        "seed(#) - Random division into parts; the same number repeats the result.",
                        "generate(newvar) - Store the prediction.",
                        "nograph - Table only.",
                        COMMON},
                new String[]{
                        "dtree foreign price mpg weight, cv(10)",
                        "dtree price mpg weight foreign, maxdepth(4)",
                        "dtree foreign mpg weight, generate(guess)"}));

        pages.put("svm", new AdvancedHelp.Page(
                "Support vector machine",
                "svm depvar indepvars [if] [in] [, kernel(rbf|linear|poly) c(#) gamma(#) degree(#)\n"
                        + "    cv(#) seed(#) generate(newvar) bw nograph]",
                "Draws the boundary that separates groups with the widest possible margin. With two "
                        + "predictors the graph shows the region predicted for each group and the real "
                        + "observations as points, so a point on a foreign colour is a mistake. With more "
                        + "predictors use regionplot to choose which two to draw.\n\n"
                        + "Predictors are standardized first. The outcome may have two to twelve groups. At "
                        + "most 10,000 observations.",
                new String[]{
                        "kernel(name) - rbf (curved boundary, default), linear or poly.",
                        "c(#) - Price of a mistake (default 1); larger follows the sample more closely.",
                        "gamma(#) - Reach of each observation; default 1 / number of predictors.",
                        "degree(#) - Degree of the poly kernel (default 3).",
                        "cv(#) - Accuracy by cross-validation with # parts.",
                        "seed(#) - Random division into parts; the same number repeats the result.",
                        "generate(newvar) - Store the predicted group.",
                        "bw - Grey regions with white and black points, for print.",
                        "nograph - Table only.",
                        COMMON},
                new String[]{
                        "svm foreign weight mpg",
                        "svm foreign weight mpg, kernel(linear) bw",
                        "svm foreign weight mpg price, cv(10)"}));

        pages.put("regionplot", new AdvancedHelp.Page(
                "Prediction regions of the last model",
                "regionplot [xvar yvar] [, bw]",
                "Colours the plane of two predictors by the group the last model predicts there, with "
                        + "the observations on top. Works after svm, dtree (for groups), logit and "
                        + "probit, which predict the outcome where its probability is above one half. Other "
                        + "predictors are held at their mean, categories at the most frequent one.",
                new String[]{
                        "bw - Grey regions with white and black points; two groups only.",
                        COMMON},
                new String[]{
                        "logit foreign weight mpg",
                        "regionplot",
                        "regionplot weight mpg, bw"}));

        pages.put("cluster", new AdvancedHelp.Page(
                "Cluster analysis",
                "cluster kmeans varlist [if] [in], k(#) [standardize generate(newvar) seed(#) nograph]\n"
                        + "cluster wardslinkage|averagelinkage|completelinkage|singlelinkage varlist\n"
                        + "    [if] [in] [, standardize groups(#) generate(newvar) nograph]\n"
                        + "cluster dendrogram [, groups(#) labels(var) cutnumber(#)]\n"
                        + "cluster generate newvar = groups(#)",
                "Looks for groups of similar observations when nobody has said what the groups are. "
                        + "cluster kmeans divides the data into k groups around their means and colours "
                        + "them; with more than two variables it draws the first two principal "
                        + "components. The linkage commands join the closest observations step by step "
                        + "and draw the steps as a dendrogram: a long vertical gap suggests where to "
                        + "stop. cluster generate then stores the groups.\n\n"
                        + "Variables with larger numbers weigh more; standardize gives them equal weight. "
                        + "Clustering always finds groups, even in data that have none. The linkage "
                        + "commands take at most 4,000 observations.",
                new String[]{
                        "k(#) - Number of groups for kmeans, at most 12.",
                        "standardize - Give every variable mean 0 and standard deviation 1 first.",
                        "groups(#) - Cut the tree into this many groups and colour them.",
                        "generate(newvar) - Store the group numbers.",
                        "labels(var) - Variable that names the observations in the dendrogram.",
                        "cutnumber(#) - Show only the top # branches (default 30).",
                        "seed(#) - Random starting points; the same number repeats the result.",
                        "nograph - Table only.",
                        COMMON},
                new String[]{
                        "cluster kmeans price mpg weight, k(3) standardize",
                        "cluster wardslinkage price mpg weight, standardize",
                        "cluster dendrogram, groups(3)",
                        "cluster generate type = groups(3)"}));

        pages.put("pca", new AdvancedHelp.Page(
                "Principal component analysis",
                "pca varlist [if] [in] [, components(#) covariance generate(stub)]",
                "Replaces several correlated variables with a few new ones, the components, that keep "
                        + "as much of the variation as possible. The first table shows how much each "
                        + "component explains, the second how it is made up. Draw the result with "
                        + "screeplot, scoreplot and biplot. The sign of a component is arbitrary; the "
                        + "largest coefficient is made positive.",
                new String[]{
                        "components(#) - Number of components to keep (default all).",
                        "covariance - Use covariances instead of correlations, so units matter.",
                        "generate(stub) - Store the scores as stub1, stub2, ..."},
                new String[]{
                        "pca price mpg weight length",
                        "screeplot",
                        "pca price mpg weight length, components(2) generate(pc)"}));

        pages.put("screeplot", new AdvancedHelp.Page(
                "Eigenvalues after pca",
                "screeplot",
                "Plots how much variation each principal component carries, with a line at the "
                        + "average. Components before the bend, or above the average, are usually kept.",
                new String[]{COMMON},
                new String[]{"pca price mpg weight length", "screeplot"}));

        pages.put("scoreplot", new AdvancedHelp.Page(
                "Observations on the first two components",
                "scoreplot [, over(varname)]",
                "Plots every observation used by pca on its first two principal components. Points "
                        + "close together are alike in all the variables at once.",
                new String[]{
                        "over(varname) - Colour the points by group.",
                        COMMON},
                new String[]{"pca price mpg weight length", "scoreplot, over(foreign)"}));

        pages.put("biplot", new AdvancedHelp.Page(
                "Observations and variables on two components",
                "biplot [varlist] [if] [in] [, over(varname) covariance]",
                "Adds an arrow for each variable to the plot of the first two principal components. "
                        + "Arrows pointing the same way belong to correlated variables, opposite ones "
                        + "to negatively correlated variables; a right angle means little correlation. "
                        + "Without a varlist it draws the last pca.",
                new String[]{
                        "over(varname) - Colour the points by group.",
                        "covariance - Use covariances instead of correlations.",
                        COMMON},
                new String[]{"biplot price mpg weight length", "biplot price mpg weight, over(foreign)"}));
    }
}
