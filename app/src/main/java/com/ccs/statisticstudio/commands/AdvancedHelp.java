package com.ccs.statisticstudio.commands;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in reference pages for the commands added on top of the original set.
 *
 * <p>{@code help} with no argument lists them; {@code help xtreg} prints the page for one
 * command, in the shape Stata uses: title, syntax, description, options and a worked
 * example. Keeping the text next to the implementations makes it easy to see when a
 * command has gained an option the documentation does not mention.
 */
public final class AdvancedHelp {

    /** One reference page. */
    public static class Page {
        final String title;
        final String syntax;
        final String description;
        final String[] options;
        final String[] examples;

        Page(String title, String syntax, String description, String[] options, String[] examples) {
            this.title = title;
            this.syntax = syntax;
            this.description = description;
            this.options = options;
            this.examples = examples;
        }

        public String getTitle() {
            return title;
        }

        public String getSyntax() {
            return syntax;
        }

        public String getDescription() {
            return description;
        }

        /** Each option as written: {@code "term - explanation"}, or a bare sentence. */
        public String[] getOptions() {
            return options.clone();
        }

        /** Example lines, in order; a block such as a loop spans several lines. */
        public String[] getExamples() {
            return examples.clone();
        }

        /** Renders the page in the fixed-width layout the results terminal expects. */
        public String render(String commandName) {
            StringBuilder sb = new StringBuilder();
            sb.append('\n');
            sb.append("Title\n");
            sb.append("    ").append(commandName).append(" - ").append(title).append("\n\n");
            sb.append("Syntax\n");
            for (String line : syntax.split("\n")) {
                sb.append("    ").append(line).append('\n');
            }
            sb.append('\n');
            sb.append("Description\n");
            for (String line : wrap(description, 70)) {
                sb.append("    ").append(line).append('\n');
            }
            if (options.length > 0) {
                sb.append("\nOptions\n");
                for (String opt : options) {
                    int dash = opt.indexOf(" - ");
                    if (dash > 0) {
                        sb.append(String.format(Locale.US, "    %-22s %s%n",
                                opt.substring(0, dash), opt.substring(dash + 3)));
                    } else {
                        sb.append("    ").append(opt).append('\n');
                    }
                }
            }
            if (examples.length > 0) {
                sb.append("\nExamples\n");
                for (String ex : examples) {
                    sb.append("    . ").append(ex).append('\n');
                }
            }
            return sb.toString();
        }
    }

    private static final Map<String, Page> PAGES = new LinkedHashMap<>();
    static { RobustDescHelp.register(PAGES); }

    static {
        // ---- Extended generation and the by: prefix ----
        PAGES.put("egen", new Page(
                "Extensions to generate",
                "egen newvar = fcn(arguments) [if] [in] [, by(varlist)]",
                "Creates a variable from a statistic that needs more than one observation "
                        + "in view. Row functions summarise several variables within one "
                        + "observation; column functions summarise one expression across "
                        + "observations, and with by() they do so separately within each group, "
                        + "writing the group's value onto every one of its rows.",
                new String[]{
                        "by(varlist) - Compute the statistic separately within each group.",
                        "p(#) - Percentile for pctile(); defaults to 50.",
                        "Row functions - rowtotal, rowmean, rowmax, rowmin, rowsd, rowmiss, "
                                + "rownonmiss, rowfirst, rowlast.",
                        "Column functions - mean, sum, total, max, min, sd, count, median, iqr, "
                                + "pctile, mad, std, rank, group, tag, seq."},
                new String[]{
                        "egen avgprice = mean(price), by(rep78)",
                        "egen id = group(make foreign)",
                        "egen firstInGroup = tag(rep78)",
                        "egen z = std(price)"}));

        PAGES.put("by", new Page(
                "Repeat a command on subsets of the data",
                "by varlist: command\nbysort varlist [(sortvars)]: command",
                "Runs the command once for each group defined by varlist. Commands that "
                        + "report results run repeatedly, printing a header per group; generate, "
                        + "replace and egen instead run once with _n and _N redefined to count "
                        + "within the group, which is what makes \"by id: gen t = _n\" number the "
                        + "observations of each panel. Subscripts follow the same rule, so "
                        + "price[_n-1] is the previous observation of the same group. Plain by "
                        + "requires the data to be sorted already; bysort sorts them first.",
                new String[]{
                        "(sortvars) - Order observations within the group without grouping on them."},
                new String[]{
                        "bysort foreign: summarize price",
                        "bysort id (year): gen growth = sales - sales[_n-1]",
                        "bysort rep78: egen groupMean = mean(price)"}));

        // ---- Data management ----
        PAGES.put("import", new Page(
                "Read a delimited text file",
                "import delimited [\"filename\"] [, delimiter(char) varnames(nonames) clear]",
                "Reads a CSV or other delimited text file into memory. Unless clear is "
                        + "specified the command refuses to discard a dataset already in memory.",
                new String[]{
                        "delimiter(char) - Field separator: a single character, or tab, semicolon, whitespace.",
                        "varnames(nonames) - Treat the first line as data; name the variables v1, v2, ...",
                        "clear - Discard the dataset currently in memory."},
                new String[]{
                        "import delimited \"survey.csv\", clear",
                        "import delimited \"data.txt\", delimiter(tab) clear"}));

        PAGES.put("export", new Page(
                "Write a delimited text file",
                "export delimited [\"filename\"] [, delimiter(char) nolabel novarnames replace]",
                "Writes the dataset in memory as delimited text. Numeric variables are "
                        + "written as their underlying values, so a round trip through the file "
                        + "does not turn codes into labels; nolabel is therefore the default for "
                        + "numbers and only affects variables that carry value labels.",
                new String[]{
                        "delimiter(char) - Field separator; defaults to a comma.",
                        "nolabel - Write underlying values rather than value labels.",
                        "novarnames - Omit the header row of variable names.",
                        "replace - Overwrite an existing file."},
                new String[]{
                        "export delimited \"clean.csv\", replace"}));

        PAGES.put("rename", new Page(
                "Rename a variable",
                "rename oldname newname\nrename (oldnames) (newnames)",
                "Changes a variable's name while keeping its position in the dataset. The "
                        + "grouped form renames several variables at once and requires the two "
                        + "lists to be the same length.",
                new String[]{},
                new String[]{
                        "rename mpg mileage",
                        "rename (price weight) (cost mass)"}));

        PAGES.put("order", new Page(
                "Reorder variables",
                "order varlist [, first | last | after(varname) | before(varname)]",
                "Moves variables within the variable list. Without an option the named "
                        + "variables move to the front, in the order given.",
                new String[]{
                        "first - Move to the front (the default).",
                        "last - Move to the end.",
                        "after(varname) - Place the variables immediately after varname.",
                        "before(varname) - Place the variables immediately before varname."},
                new String[]{
                        "order make price",
                        "order weight, after(mpg)"}));

        PAGES.put("count", new Page(
                "Count observations",
                "count [if] [in]",
                "Reports the number of observations satisfying the qualifiers, and stores it "
                        + "in r(N).",
                new String[]{},
                new String[]{
                        "count",
                        "count if foreign == 1 & price > 5000"}));

        PAGES.put("recode", new Page(
                "Recode categorical values",
                "recode varlist (rule) [(rule) ...] [if] [in] [, generate(stub)]",
                "Rewrites values according to rules applied in order; the first matching "
                        + "rule wins. A rule is written from=to, where from may be a value, a list "
                        + "of values, a range low/high, or one of missing, nonmissing and else.",
                new String[]{
                        "generate(stub) - Write the result to new variables instead of overwriting."},
                new String[]{
                        "recode rep78 (1 2 = 1) (3 = 2) (4 5 = 3)",
                        "recode price (min/5000 = 1) (5000/max = 2), generate(band)",
                        "recode rep78 (missing = 9)"}));

        PAGES.put("destring", new Page(
                "Convert string variables to numeric",
                "destring [varlist], {replace | generate(stub)} [ignore(\"chars\") force]",
                "Converts text that represents numbers into numeric variables. Without "
                        + "force, a variable containing any value that is not a number is left "
                        + "alone and reported, rather than silently becoming missing.",
                new String[]{
                        "replace - Convert in place, keeping the variable's position.",
                        "generate(stub) - Create new variables instead.",
                        "ignore(\"chars\") - Remove these characters before converting, e.g. currency signs.",
                        "force - Convert anyway, setting unconvertible values to missing."},
                new String[]{
                        "destring price, replace",
                        "destring amount, replace ignore(\"$,\")"}));

        PAGES.put("tostring", new Page(
                "Convert numeric variables to string",
                "tostring varlist, {replace | generate(stub)} [format(%fmt)]",
                "Converts numeric variables to their text representation.",
                new String[]{
                        "replace - Convert in place.",
                        "generate(stub) - Create new variables instead.",
                        "format(%fmt) - Render using this display format rather than the default."},
                new String[]{
                        "tostring year, replace",
                        "tostring price, generate(priceText) format(%9.2f)"}));

        PAGES.put("duplicates", new Page(
                "Report and drop duplicate observations",
                "duplicates {report | list | drop | tag} [varlist] [, generate(newvar)]",
                "Examines observations that share the same values on varlist, or on every "
                        + "variable when none is given. Observations whose key contains a missing "
                        + "value cannot be compared and are never dropped.",
                new String[]{
                        "report - Tabulate how many observations have how many copies.",
                        "list - List the duplicated observations.",
                        "drop - Keep the first observation of each group.",
                        "tag - Create a variable holding the number of other copies.",
                        "generate(newvar) - Name of the variable created by tag."},
                new String[]{
                        "duplicates report",
                        "duplicates drop id year, force",
                        "duplicates tag id, generate(dup)"}));

        PAGES.put("gsort", new Page(
                "Sort, ascending or descending",
                "gsort [+|-]varname [[+|-]varname ...]",
                "Sorts the data, allowing a descending direction per key. A leading minus "
                        + "reverses that key; sort itself is always ascending.",
                new String[]{},
                new String[]{
                        "gsort -price",
                        "gsort foreign -price"}));

        PAGES.put("format", new Page(
                "Set the display format of variables",
                "format varlist %fmt",
                "Sets how values are displayed, without changing what is stored. Numeric "
                        + "formats end in f, g or e; string formats end in s. A trailing c inserts "
                        + "thousands separators.",
                new String[]{},
                new String[]{
                        "format price %9.2f",
                        "format population %12.0gc",
                        "format make %-20s"}));

        PAGES.put("codebook", new Page(
                "Describe the contents of variables",
                "codebook [varlist]",
                "Reports the type, range, number of unique values and missing count of each "
                        + "variable. Variables with few distinct values are tabulated; the rest get "
                        + "their mean, standard deviation and percentiles.",
                new String[]{},
                new String[]{"codebook", "codebook price rep78"}));

        PAGES.put("inspect", new Page(
                "Quick summary of a variable's values",
                "inspect [varlist]",
                "Breaks the observations of each numeric variable down into negative, zero "
                        + "and positive, separating integers from non-integers, and reports the "
                        + "number of missing values and unique values.",
                new String[]{},
                new String[]{"inspect rep78"}));

        PAGES.put("notes", new Page(
                "Attach notes to the dataset",
                "notes\nnotes: text\nnotes drop _all",
                "Records free-text notes with the dataset and lists them. Notes travel with "
                        + "the data, which makes them the right place for provenance.",
                new String[]{},
                new String[]{
                        "notes: cleaned from the 2026 extract",
                        "notes",
                        "notes drop _all"}));

        PAGES.put("assert", new Page(
                "Verify that a condition holds",
                "assert exp [if] [in]",
                "Does nothing when the expression is true for every observation in the "
                        + "sample, and fails with r(9) otherwise. Placed after a merge or a recode, "
                        + "it turns a silent data error into a stopped do-file.",
                new String[]{},
                new String[]{
                        "assert price > 0",
                        "assert price < . if foreign == 1"}));

        PAGES.put("confirm", new Page(
                "Check that something is what a script expects",
                "confirm [numeric | string] variable varlist [, exact]\n"
                        + "confirm new variable names\n"
                        + "confirm [new] file \"filename\"\n"
                        + "confirm [integer] number text\n"
                        + "confirm names names\n"
                        + "confirm matrix name\n"
                        + "confirm existence [text]",
                "Prints nothing when the check holds and fails with a return code when it does "
                        + "not. After capture the code is in _rc, so a script can choose what to do: "
                        + "111 variable or matrix not found, 110 variable already defined, 601 file "
                        + "not found, 602 file already exists, 7 the wrong kind, 6 nothing given.",
                new String[]{
                        "exact - Tell upper-case letters in variable names from lower-case ones."},
                new String[]{
                        "confirm variable price mpg",
                        "confirm numeric variable price",
                        "capture confirm variable yhat",
                        "if _rc display \"there is no yhat yet\"",
                        "capture confirm file \"results.dta\""}));

        PAGES.put("preserve", new Page(
                "Save and restore the data in memory",
                "preserve\nrestore [, preserve]",
                "preserve takes a snapshot of the dataset; restore puts it back. Used around "
                        + "a destructive step such as collapse, so the original data survive it.",
                new String[]{
                        "preserve - On restore, keep the snapshot for a later restore as well."},
                new String[]{
                        "preserve",
                        "collapse (mean) price, by(rep78)",
                        "restore"}));

        // ---- Session infrastructure ----
        PAGES.put("log", new Page(
                "Record the session to a file",
                "log using filename [, replace append smcl]\nlog {close | on | off}",
                "Mirrors everything the console shows into a file. Output is flushed as it "
                        + "is produced, so a log survives the app being killed.",
                new String[]{
                        "replace - Overwrite an existing log file.",
                        "append - Add to an existing log file.",
                        "smcl - Write SMCL markup rather than plain text.",
                        "close - Close the log; on and off suspend and resume recording."},
                new String[]{
                        "log using analysis.log, replace",
                        "log close"}));

        PAGES.put("program", new Page(
                "Define a command",
                "program define name\n    ...\nend\nprogram {list | drop name}",
                "Defines a command usable like any built-in. Arguments arrive as the local "
                        + "macros `1', `2', ... and as `0', the whole argument string; args names "
                        + "them. Local macros are scoped to the program, so it cannot disturb its "
                        + "caller's.",
                new String[]{},
                new String[]{
                        "program define quickreg",
                        "    args y x",
                        "    regress `y' `x', robust",
                        "end",
                        "quickreg price mpg"}));

        PAGES.put("matrix", new Page(
                "Create and display matrices",
                "matrix [define] A = expression\nmatrix {list [A] | drop A}",
                "Stores matrices between commands. Expressions accept named matrices, the "
                        + "stored results e(b) and e(V), transpose with a trailing apostrophe, "
                        + "inv() for the inverse, and the operators + - *.",
                new String[]{},
                new String[]{
                        "regress price mpg",
                        "matrix V = e(V)",
                        "matrix list V"}));

        PAGES.put("tempfile", new Page(
                "Create names that cannot collide",
                "tempfile names\ntempvar names",
                "Puts a unique name into each local macro, for a scratch file or variable "
                        + "that must not clash with anything the user has.",
                new String[]{},
                new String[]{
                        "tempfile scratch",
                        "save `scratch', replace"}));

        PAGES.put("set", new Page(
                "Change a session setting",
                "set setting value",
                "Changes how the session behaves. Settings that only control desktop console "
                        + "output are accepted and ignored, so a portable do-file still runs.",
                new String[]{
                        "seed # - Seed the generator behind runiform() and rnormal(), for reproducibility.",
                        "obs # - Grow the dataset to # observations, filling new ones with missing.",
                        "graphlang en|uk|auto - Language of the words inside graphs; auto follows the interface."},
                new String[]{
                        "set seed 12345",
                        "set obs 1000"}));

        // ---- Additional estimators ----
        PAGES.put("poisson", new Page(
                "Poisson regression for count data",
                "poisson depvar [indepvars] [if] [in] [, robust exposure(varname) offset(varname)]",
                "Fits a count model with a log link by maximum likelihood. Coefficients are "
                        + "on the log scale, so exp(b) is the multiplicative effect on the expected "
                        + "count. Poisson assumes the variance equals the mean; when it does not, "
                        + "nbreg is the model to reach for.",
                new String[]{
                        "robust - Huber/White standard errors.",
                        "exposure(varname) - Denominator on the natural scale; its log is added to the index.",
                        "offset(varname) - A term already on the log scale, added with coefficient one."},
                new String[]{
                        "poisson accidents traffic, exposure(vehicleMiles)",
                        "poisson visits age income, robust"}));

        PAGES.put("nbreg", new Page(
                "Negative binomial regression",
                "nbreg depvar [indepvars] [if] [in] [, robust exposure(varname)]",
                "Fits an overdispersed count model, where the variance is mu + alpha*mu^2. "
                        + "The estimate of alpha is reported with a likelihood-ratio test against "
                        + "alpha = 0; when that test does not reject, Poisson is the better model "
                        + "because it estimates one parameter fewer.",
                new String[]{
                        "robust - Huber/White standard errors.",
                        "exposure(varname) - Denominator on the natural scale."},
                new String[]{"nbreg visits age income"}));

        PAGES.put("tobit", new Page(
                "Censored regression",
                "tobit depvar [indepvars] [if] [in] , ll[(#)] ul[(#)]",
                "Fits a linear model to data censored at one or both limits. Censored "
                        + "observations contribute the probability of being beyond the limit rather "
                        + "than a density, which is what makes tobit differ from running OLS on the "
                        + "same data. Given bare, ll and ul take the observed minimum and maximum.",
                new String[]{
                        "ll[(#)] - Left-censoring limit; bare, the observed minimum.",
                        "ul[(#)] - Right-censoring limit; bare, the observed maximum.",
                        "robust - Huber/White standard errors."},
                new String[]{
                        "tobit hours age education, ll(0)",
                        "tobit score study, ll(0) ul(100)"}));

        PAGES.put("ologit", new Page(
                "Ordered logistic regression",
                "ologit depvar [indepvars] [if] [in] [, robust]",
                "Fits an ordered outcome model. There is no intercept: the cutpoints absorb "
                        + "it, and a model with both would be unidentified. A positive coefficient "
                        + "means a higher probability of the higher outcomes.",
                new String[]{"robust - Huber/White standard errors."},
                new String[]{"ologit satisfaction age income"}));

        PAGES.put("oprobit", new Page(
                "Ordered probit regression",
                "oprobit depvar [indepvars] [if] [in] [, robust]",
                "As ologit, with the normal rather than the logistic link.",
                new String[]{"robust - Huber/White standard errors."},
                new String[]{"oprobit rating price quality"}));

        PAGES.put("mlogit", new Page(
                "Multinomial logistic regression",
                "mlogit depvar [indepvars] [if] [in] [, baseoutcome(#) robust]",
                "Fits one coefficient vector per outcome relative to a base outcome, whose "
                        + "coefficients are fixed at zero for identification. Without "
                        + "baseoutcome() the most frequent outcome is used.",
                new String[]{
                        "baseoutcome(#) - Value of depvar to use as the base.",
                        "robust - Huber/White standard errors."},
                new String[]{"mlogit occupation education age, baseoutcome(1)"}));

        PAGES.put("regress", new Page(
                "Linear regression",
                "regress depvar [indepvars] [if] [in] [weight] [, robust vce(vcetype)]",
                "Fits a linear model by ordinary least squares and reports the ANOVA table, R-squared, "
                        + "coefficients, standard errors, t statistics and confidence intervals. "
                        + "Results are kept in e() for predict, test, estat and esttab.",
                new String[]{
                        "robust - Huber/White heteroskedasticity-robust standard errors.",
                        "vce(cluster v | bootstrap | jackknife) - Alternative variance estimators."},
                new String[]{
                        "regress price mpg weight",
                        "regress price mpg foreign, robust",
                        "regress price mpg, vce(bootstrap, reps(100) seed(1))"}));

        PAGES.put("ivregress", new Page(
                "Instrumental-variables regression",
                "ivregress 2sls depvar [exogvars] (endogvars = instruments) [if] [in] [, robust]",
                "Two-stage least squares. Standard errors account for the first stage being "
                        + "estimated, which is why this differs from running two regressions by "
                        + "hand. The first-stage F on the excluded instruments is reported: below "
                        + "about 10 the instruments are weak and the estimates unreliable.",
                new String[]{"robust - Huber/White standard errors."},
                new String[]{
                        "ivregress 2sls wage experience (education = fatherEducation)",
                        "ivregress 2sls price weight (mpg = headroom trunk), robust"}));

        PAGES.put("areg", new Page(
                "Regression with one absorbed set of indicators",
                "areg depvar indepvars [if] [in] , absorb(varname) [robust]",
                "Fits a linear model sweeping out the indicators of absorb(), which gives "
                        + "the same coefficients as including them but without printing hundreds of "
                        + "rows. The absorbed categories still cost degrees of freedom, and the "
                        + "reported standard errors account for that.",
                new String[]{
                        "absorb(varname) - The categorical variable whose indicators are swept out.",
                        "robust - Huber/White standard errors."},
                new String[]{"areg wage experience education, absorb(firmId)"}));

        PAGES.put("oneway", new Page(
                "One-way analysis of variance",
                "oneway response groupvar [if] [in] [, tabulate tukey bonferroni holm sidak scheffe]",
                "Tests whether the group means are equal. Bartlett's test of equal variances "
                        + "is reported alongside, because the F test assumes them and a user needs "
                        + "to know when that is the assumption that failed.",
                new String[]{
                        "tabulate - Also print each group's mean, standard deviation and count.",
                        "tukey - Also compare every pair of groups; bonferroni, holm, sidak and scheffe do the same with another correction. See pwmean."},
                new String[]{"oneway price rep78, tabulate", "oneway mpg rep78, tukey"}));

        PAGES.put("anova", new Page(
                "Analysis of variance",
                "anova depvar term [term ...] [if] [in]",
                "Fits an analysis-of-variance model and reports partial sums of squares: "
                        + "each term is tested against the model containing all the others. Bare "
                        + "terms are categorical, the opposite of regress; prefix a term with c. to "
                        + "keep it continuous, and use # for an interaction.",
                new String[]{},
                new String[]{
                        "anova price rep78",
                        "anova mpg foreign c.weight foreign#c.weight",
                        "anova price foreign c.weight"}));

        PAGES.put("xtset", new Page(
                "Declare data to be panel data",
                "xtset panelvar [timevar] [, delta(#)]",
                "Declares which variable identifies the panels and, optionally, which one "
                        + "identifies the time period. Every panel command needs this declaration. "
                        + "The pair (panelvar, timevar) must identify observations uniquely, and "
                        + "the report states whether the panel is strongly balanced, weakly "
                        + "balanced or unbalanced.",
                new String[]{"delta(#) - Spacing between consecutive time periods; the default is 1."},
                new String[]{"xtset idcode year", "xtset firm quarter, delta(1)"}));

        PAGES.put("xtreg", new Page(
                "Fixed-, between- and random-effects linear models for panel data",
                "xtreg depvar indepvars [, fe | re | be] [robust] [cluster(panelvar)]",
                "Fits a linear model that accounts for unobserved, time-invariant differences "
                        + "between panels. The fixed-effects (within) estimator removes those "
                        + "differences by subtracting each panel's mean, so it is consistent even "
                        + "when they correlate with the regressors, at the cost of dropping every "
                        + "time-invariant variable. The random-effects estimator is more efficient "
                        + "but assumes no such correlation; compare the two with hausman.",
                new String[]{
                        "fe - Within (fixed-effects) estimator.",
                        "re - Swamy-Arora random-effects GLS estimator.",
                        "be - Between estimator: OLS on the panel means.",
                        "robust - Huber/White heteroskedasticity-consistent standard errors.",
                        "cluster(panelvar) - Standard errors clustered on the panel identifier."},
                new String[]{
                        "xtset idcode year",
                        "xtreg ln_wage grade age tenure union, fe",
                        "xtreg ln_wage grade age tenure union, re robust"}));

        PAGES.put("hausman", new Page(
                "Hausman specification test",
                "hausman name_consistent name_efficient",
                "Compares two stored estimation results on their shared coefficients. A large "
                        + "statistic rejects the hypothesis that the difference is not systematic, "
                        + "which is the case for preferring fixed effects over random effects. Store "
                        + "both models with estimates store before running the test.",
                new String[0],
                new String[]{
                        "xtreg ln_wage age tenure union, fe",
                        "estimates store fe",
                        "xtreg ln_wage age tenure union, re",
                        "estimates store re",
                        "hausman fe re"}));

        PAGES.put("xtdescribe", new Page(
                "Describe the pattern of panel data",
                "xtdescribe",
                "Reports how many panels the declared data contain, how many observations each "
                        + "one contributes, and whether the panel is balanced.",
                new String[0],
                new String[]{"xtset idcode year", "xtdescribe"}));

        PAGES.put("logit", new Page(
                "Logistic regression for a binary outcome",
                "logit depvar indepvars [, robust]",
                "Fits a binary-choice model by maximum likelihood using the logistic link. The "
                        + "outcome is treated as 1 whenever it is non-zero and 0 otherwise. "
                        + "Coefficients are changes in the log odds, not probabilities: use margins "
                        + "afterwards to obtain marginal effects on the probability scale.",
                new String[]{"robust - Huber/White heteroskedasticity-consistent standard errors."},
                new String[]{"logit foreign mpg weight", "logit foreign i.rep78 mpg", "margins, dydx(*)"}));

        PAGES.put("probit", new Page(
                "Probit regression for a binary outcome",
                "probit depvar indepvars [, robust]",
                "Fits a binary-choice model by maximum likelihood using the standard normal link. "
                        + "It usually agrees with logit on signs and significance while placing the "
                        + "linear index on a tighter scale. Use margins for effects on the "
                        + "probability scale.",
                new String[]{"robust - Huber/White heteroskedasticity-consistent standard errors."},
                new String[]{"probit foreign mpg weight", "margins, dydx(*)"}));

        PAGES.put("margins", new Page(
                "Marginal effects after any estimation command",
                "margins, dydx(*) [atmeans] [at(var = #)] [over(varname)] [outcome(#)]",
                "Reports how much the predicted outcome changes per unit of each regressor. "
                        + "For a continuous regressor this is the derivative; for a factor level it "
                        + "is the discrete change from the base level, which is what a coefficient "
                        + "on a dummy actually means. By default the effect is averaged over the "
                        + "estimation sample; atmeans and at() instead evaluate it at one point, "
                        + "which in a non-linear model gives a different — and differently "
                        + "interpretable — number. Standard errors come from the delta method. "
                        + "After an ordered or multinomial model the effects are on the "
                        + "probability of one outcome, chosen with outcome().",
                new String[]{
                        "dydx(*) - Report the effect of every regressor in the model.",
                        "atmeans - Evaluate at the sample means rather than averaging over the sample.",
                        "at(var = #) - Hold named regressors at given values; others stay at their means.",
                        "over(varname) - Report a separate table for each level of varname.",
                        "outcome(#) - Which outcome's probability, after ologit, oprobit or mlogit."},
                new String[]{
                        "logit foreign mpg weight",
                        "margins, dydx(*)",
                        "margins, dydx(*) atmeans",
                        "margins, dydx(*) at(mpg = 20)",
                        "margins, dydx(*) over(foreign)",
                        "ologit rep78 mpg",
                        "margins, dydx(*) outcome(5)"}));

        PAGES.put("predict", new Page(
                "Predictions and diagnostics after estimation",
                "predict newvar [, xb | pr | n | residuals | stdp | leverage | cooksd | "
                        + "rstandard | rstudent] [outcome(#)]",
                "Creates a variable from the last estimation. The default depends on the "
                        + "model: the linear prediction after a linear one, a probability after "
                        + "logit or probit, an expected count after poisson or nbreg. The "
                        + "regressors are re-read from the data currently in memory, so a "
                        + "prediction is produced wherever they are complete — including "
                        + "observations the model was not fitted on. The regression diagnostics "
                        + "are defined through the hat matrix of least squares and are therefore "
                        + "available only after a linear fit. After arima and var, predict uses "
                        + "the time-series predictor: see help arima (xb, y, residuals, "
                        + "yresiduals, mse, dynamic(), t0(), structural) and help var "
                        + "(equation(), xb, residuals, stdp).",
                new String[]{
                        "xb - Linear prediction.",
                        "pr - Predicted probability; with outcome(#) after an ordered or multinomial model.",
                        "n - Expected count, after poisson or nbreg.",
                        "residuals - Observed minus fitted, on the scale of the dependent variable.",
                        "stdp - Standard error of the linear prediction.",
                        "leverage - Diagonal of the hat matrix; the leverages sum to the number of parameters.",
                        "cooksd - Cook's distance, measuring each observation's influence on the fit.",
                        "rstandard - Residual divided by its estimated standard deviation.",
                        "rstudent - As rstandard, with the observation itself excluded from that estimate.",
                        "outcome(#) - Which outcome's probability to predict.",
                        "reffects - After mixed: the random effects of each group; give a name for each or stub*.",
                        "fitted - After mixed: the prediction for the observation's own group."},
                new String[]{
                        "regress price mpg weight",
                        "predict yhat, xb",
                        "predict e, residuals",
                        "predict d, cooksd",
                        "logit foreign mpg",
                        "predict phat"}));

        PAGES.put("lincom", new Page(
                "Linear combination of coefficients",
                "lincom exp",
                "Estimates a linear combination of the coefficients of the last model, with "
                        + "its standard error from the estimated covariance matrix. A bare "
                        + "variable name means that variable's coefficient; _cons means the "
                        + "intercept. Inference follows the model — z after maximum likelihood, "
                        + "t after least squares.",
                new String[]{},
                new String[]{
                        "regress price mpg weight",
                        "lincom mpg - weight",
                        "lincom 2*mpg + _cons"}));

        PAGES.put("nlcom", new Page(
                "Non-linear combination of coefficients",
                "nlcom exp1 / exp2",
                "Estimates a ratio of two linear combinations of the coefficients, with a "
                        + "delta-method standard error. This covers the cases that occur in "
                        + "practice — an elasticity, or the turning point of a quadratic, "
                        + "-_b[x] / (2*_b[x2]).",
                new String[]{},
                new String[]{
                        "regress price mpg weight",
                        "nlcom _b[mpg] / _b[weight]"}));

        PAGES.put("estat", new Page(
                "Reports about the last estimation",
                "estat {ic | vce | summarize}\nestat classification [, cutoff(#)]\n"
                        + "estat phtest [, rank log]\nestat concordance\nestat icc",
                "Describes the model that was just fitted rather than fitting a new one.",
                new String[]{
                        "ic - Akaike and Schwarz information criteria, for comparing non-nested models.",
                        "vce - The estimated covariance matrix of the coefficients.",
                        "summarize - Summary statistics over the estimation sample, not the whole dataset.",
                        "classification - After logit, probit, dtree or svm: hits, misses, sensitivity and specificity.",
                        "cutoff(#) - Probability from which classification announces the event (default 0.5).",
                        "phtest - After stcox: whether hazard ratios stay the same over time.",
                        "rank - Order of the events instead of time, for phtest.",
                        "log - Logarithm of time, for phtest.",
                        "concordance - After stcox: how often the model orders two people rightly.",
                        "icc - After mixed: the share of variation that lies between groups."},
                new String[]{
                        "regress price mpg weight",
                        "estat ic",
                        "estat summarize",
                        "logit foreign mpg weight",
                        "estat classification"}));

        PAGES.put("merge", new Page(
                "Merge datasets on one or more key variables",
                "merge 1:1 | 1:m | m:1 keyvars using filename [, nogenerate keepusing(varlist) keep(match master using)]",
                "Joins the dataset in memory (master) with a dataset on disk (using). The match "
                        + "type states how many observations each side may contribute per key and is "
                        + "checked, so a duplicate key is reported instead of silently multiplying "
                        + "observations. A _merge variable records the provenance of every result: "
                        + "1 master only, 2 using only, 3 matched.",
                new String[]{
                        "nogenerate - Do not create the _merge variable.",
                        "generate(newvar) - Name the provenance variable something other than _merge.",
                        "keepusing(varlist) - Bring across only these variables from the using data.",
                        "keep(...) - Keep only the listed outcomes: match, master, using."},
                new String[]{
                        "merge 1:1 id using wave2.dta",
                        "merge m:1 country using country_gdp.csv, keepusing(gdp population)"}));

        PAGES.put("append", new Page(
                "Append one dataset to another",
                "append using filename",
                "Stacks the observations of a dataset on disk underneath the one in memory. The "
                        + "result carries the union of both variable lists; variables absent on one "
                        + "side are missing for that side's observations.",
                new String[0],
                new String[]{"append using wave2.dta"}));

        PAGES.put("reshape", new Page(
                "Convert data between wide and long form",
                "reshape long stubnames, i(idvars) j(newvar)\nreshape wide varlist, i(idvars) j(existingvar)",
                "Converts between one row per unit with a column per period (wide) and one row "
                        + "per unit-period (long). Panel commands need long form, so this is usually "
                        + "the step between a downloaded spreadsheet and xtset.",
                new String[]{
                        "i(idvars) - Variables identifying the unit of observation.",
                        "j(newvar) - Variable holding the period; created by long, consumed by wide."},
                new String[]{
                        "reshape long inc, i(id) j(year)",
                        "reshape wide inc, i(id) j(year)"}));

        PAGES.put("collapse", new Page(
                "Reduce data to summary statistics by group",
                "collapse (stat) varlist [(stat) varlist ...] [, by(groupvars)]",
                "Replaces the dataset with one observation per group, holding the requested "
                        + "statistics. Without by() the result is a single observation covering the "
                        + "whole sample. Supported statistics: mean, sum, sd, min, max, count, "
                        + "median, p25, p75, first, last.",
                new String[]{"by(groupvars) - Compute the statistics separately within each group."},
                new String[]{
                        "collapse (mean) price mpg, by(foreign)",
                        "collapse (mean) wage (sd) sd_wage=wage (count) n=wage, by(industry year)"}));

        PAGES.put("estimates", new Page(
                "Save and manage estimation results",
                "estimates store name\nestimates dir\nestimates drop name\nestimates restore name\nestimates clear",
                "Keeps a snapshot of a fitted model so several specifications can be compared "
                        + "side by side with esttab, or handed to hausman.",
                new String[]{
                        "store name - Save the most recent estimation under this name.",
                        "dir - List everything currently stored.",
                        "drop name - Discard one stored result.",
                        "restore name - Make a stored result the active one again.",
                        "clear - Discard every stored result."},
                new String[]{
                        "regress price mpg",
                        "estimates store m1",
                        "regress price mpg weight",
                        "estimates store m2",
                        "esttab m1 m2"}));

        PAGES.put("esttab", new Page(
                "Publication-ready table of stored estimates",
                "esttab [names] [using filename] [, se t p nostar b(#) title(\"...\") mtitles(\"...\") replace]",
                "Lines stored models up as the columns of one table: coefficients with "
                        + "significance stars, the standard error underneath in parentheses, and a "
                        + "footer of fit statistics. Writing to a .tex file produces LaTeX, to a "
                        + ".csv file a spreadsheet; without using, the table goes to the terminal.",
                new String[]{
                        "t - Print t statistics in parentheses instead of standard errors.",
                        "p - Print p-values in parentheses instead of standard errors.",
                        "nostar - Omit the significance stars.",
                        "b(#) - Number of decimal places for coefficients.",
                        "title(\"...\") - Table caption.",
                        "mtitles(\"...\") - Custom column headings.",
                        "replace - Overwrite an existing output file."},
                new String[]{
                        "regress price mpg",
                        "estimates store m1",
                        "regress price mpg weight",
                        "estimates store m2",
                        "esttab m1 m2",
                        "esttab m1 m2 using table1.tex, replace title(\"Determinants of price\")",
                        "esttab m1 m2 using table1.csv, replace"}));

        PAGES.put("twoway", new Page(
                "Overlaid two-way graphs",
                "twoway (plottype y x) [(plottype y x) ...] [, title(\"...\") xtitle(\"...\") ytitle(\"...\") nolegend]",
                "Draws several plots on one pair of axes, computed over the union of all layers "
                        + "so no layer is clipped by another. Plot types: scatter, line, connected, "
                        + "area, bar, lfit, lfitci, qfit, qfitci. The ci variants shade the 95% "
                        + "confidence band of the mean prediction beneath the fitted curve.",
                new String[]{
                        "title(\"...\") - Graph title.",
                        "subtitle(\"...\") - Second line beneath the title.",
                        "xtitle(\"...\") - Horizontal axis title.",
                        "ytitle(\"...\") - Vertical axis title.",
                        "note(\"...\") - Note printed under the plot.",
                        "nolegend - Suppress the legend."},
                new String[]{
                        "twoway (scatter price weight) (lfit price weight)",
                        "twoway (scatter price weight) (lfitci price weight), title(\"Price and weight\")",
                        "graph export figure.svg, replace"}));

        // "graph" (including graph export) is registered by GraphHelp.

        PAGES.put("local", new Page(
                "Define a local macro",
                "local name text\nlocal name = expression",
                "Stores text under a name that lives only in the current do-file or program. "
                        + "Reference it as `name'. The = form evaluates an expression first, "
                        + "so `local n = _N' stores the observation count rather than the literal "
                        + "text. A local set inside a loop is still there after it, so it can count.",
                new String[0],
                new String[]{
                        "local controls mpg weight length",
                        "regress price `controls'",
                        "local half = _N / 2",
                        "local n = 0",
                        "foreach v of varlist price mpg weight {",
                        "    local n = `n' + 1",
                        "}",
                        "display `n'"}));

        PAGES.put("global", new Page(
                "Define a global macro",
                "global name text\nglobal name = expression",
                "Like local, but the macro lives for the whole session. Reference it as $name or "
                        + "${name}.",
                new String[0],
                new String[]{"global depvar price", "regress $depvar mpg"}));

        PAGES.put("foreach", new Page(
                "Loop over a list",
                "foreach lname of varlist varlist { ... }\n"
                        + "foreach lname of local macroname { ... }\n"
                        + "foreach lname of numlist numbers { ... }\n"
                        + "foreach lname in list { ... }",
                "Runs the body once per element of the list, with the element available as the "
                        + "local macro `lname', which goes away when the loop ends. The braces must open at the end of the foreach line "
                        + "and close on a line of their own.",
                new String[0],
                new String[]{
                        "foreach v of varlist price mpg weight {",
                        "    summarize `v'",
                        "}"}));

        PAGES.put("forvalues", new Page(
                "Loop over a numeric range",
                "forvalues lname = first/last { ... }\nforvalues lname = first(step)last { ... }",
                "Runs the body once per value of the range, with the value available as the local "
                        + "macro `lname'.",
                new String[0],
                new String[]{
                        "forvalues i = 1/10 {",
                        "    generate lag`i' = price[_n-`i']",
                        "}",
                        "forvalues y = 1990(5)2020 {",
                        "    summarize inc if year == `y'",
                        "}"}));

        PAGES.put("return", new Page(
                "Display stored results",
                "return list\nereturn list",
                "Lists what the last command left behind. Ordinary commands fill r(): summarize "
                        + "stores r(mean), r(sd), r(N). Estimation commands fill e(): regress stores "
                        + "e(N), e(r2), e(F). Both can be used directly in expressions.",
                new String[0],
                new String[]{
                        "summarize price",
                        "return list",
                        "generate z_price = (price - r(mean)) / r(sd)",
                        "regress price mpg",
                        "ereturn list"}));

        PAGES.put("display", new Page(
                "Display strings and expression results",
                "display [\"text\"] [[%fmt] expression] ...",
                "Prints text and evaluated expressions, which makes it the usual way to inspect a "
                        + "macro or a stored result while a do-file runs. A format before an "
                        + "expression sets how its number looks.",
                new String[0],
                new String[]{
                        "summarize price",
                        "display \"mean price is \" r(mean)",
                        "display 2 + 2",
                        "display \"rounded: \" %9.2f r(mean)"}));
        NonparamHelp.register(PAGES);
    }

    static {
        TimeSeriesHelp.register(PAGES);
        RegressionsHelp.register(PAGES);
        DataIoHelp.addPages(PAGES);
    }

    private AdvancedHelp() {
    }

    /** Breaks a paragraph onto lines of at most {@code width} characters, on word boundaries. */
    private static java.util.List<String> wrap(String text, int width) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split("\\s+")) {
            if (current.length() > 0 && current.length() + 1 + word.length() > width) {
                lines.add(current.toString());
                current.setLength(0);
            }
            if (current.length() > 0) current.append(' ');
            current.append(word);
        }
        if (current.length() > 0) lines.add(current.toString());
        return lines;
    }

    /** Every command that has a reference page, in registration order. */
    public static java.util.List<String> topics() {
        return new java.util.ArrayList<>(PAGES.keySet());
    }

    /** True when a reference page exists for {@code command}. */
    public static boolean has(String command) {
        return command != null && PAGES.containsKey(command.trim().toLowerCase(Locale.US));
    }

    /** The rendered page, or {@code null} when there is none. */
    public static String page(String command) {
        if (command == null) return null;
        String key = command.trim().toLowerCase(Locale.US);
        Page p = AdvancedHelpUk.localize(key, PAGES.get(key));
        return (p != null) ? p.render(key) : null;
    }

    /** The raw page for {@code command}, or {@code null}; used by the interactive help browser. */
    public static Page get(String command) {
        if (command == null) return null;
        return PAGES.get(command.trim().toLowerCase(Locale.US));
    }

    /** The one-line summary block appended to the overall {@code help} listing. */
    public static String summary() {
        return "\n"
                + "  --- Panel data ------------------------------------------------------------\n"
                + "  xtset panelvar [timevar]        - Declare data to be panel data\n"
                + "  xtdescribe                      - Report the panel structure and balance\n"
                + "  xtreg y x, fe | re | be         - Fixed-, random- or between-effects model\n"
                + "  hausman consistent efficient    - Hausman specification test (fe versus re)\n"
                + "\n"
                + "  --- Binary choice ---------------------------------------------------------\n"
                + "  logit y x [, robust]            - Logistic regression by maximum likelihood\n"
                + "  probit y x [, robust]           - Probit regression by maximum likelihood\n"
                + "  margins, dydx(*)                - Average marginal effects (delta method)\n"
                + "\n"
                + "  --- Factor variables ------------------------------------------------------\n"
                + "  regress y i.group x             - Indicators for every level, lowest as base\n"
                + "  regress y c.age#c.income        - Product of two continuous regressors\n"
                + "  regress y i.group##c.age        - Main effects plus their interaction\n"
                + "\n"
                + "  --- Dataset transformation ------------------------------------------------\n"
                + "  merge 1:1 id using file         - Join two datasets, flagging matches\n"
                + "  append using file               - Stack one dataset under another\n"
                + "  reshape long|wide ...           - Convert between wide and long form\n"
                + "  collapse (mean) x, by(g)        - Reduce to summary statistics by group\n"
                + "\n"
                + "  --- Macros, loops and stored results --------------------------------------\n"
                + "  local name text                 - Define a local macro, used as `name'\n"
                + "  global name text                - Define a global macro, used as $name\n"
                + "  foreach v of varlist a b { }    - Loop over a list of variables\n"
                + "  forvalues i = 1/10 { }          - Loop over a numeric range\n"
                + "  while condition { }             - Loop while a condition holds\n"
                + "  if condition { } else { }       - Branch on a condition\n"
                + "  quietly cmd | capture cmd       - Suppress output | continue past a failure\n"
                + "  confirm variable x              - Check that a variable or file is there\n"
                + "  return list | ereturn list      - Inspect r() and e() stored results\n"
                + "  display \"text\" expression       - Print text and evaluated expressions\n"
                + "\n"
                + "  --- Estimates and publication tables --------------------------------------\n"
                + "  estimates store name            - Save the last model for later comparison\n"
                + "  estimates dir | drop | clear    - Manage stored models\n"
                + "  esttab m1 m2 [using file]       - Comparison table (terminal, LaTeX or CSV)\n"
                + "\n"
                + "  --- Multi-layer graphics --------------------------------------------------\n"
                + "  twoway (scatter y x) (lfit y x) - Overlaid plots sharing one pair of axes\n"
                + "  twoway (lfitci y x)             - Fitted line with a 95% confidence band\n"
                + "  graph bar|box|violin x, over(g) - Compare groups; also pyramid, heatmap, pie\n"
                + "  graph export figure.png|svg|pdf - Export the current graph (see help graph)\n"
                + "\n"
                + "  --- Trees, clusters and components ----------------------------------------\n"
                + "  dtree y x1 x2 [, cv(10)]        - Decision tree with percentages in the leaves\n"
                + "  svm y x1 x2 [, bw]              - Support vector machine and its regions\n"
                + "  regionplot [x1 x2]              - Regions predicted by svm, dtree or logit\n"
                + "  cluster kmeans x1 x2, k(3)      - Groups of similar observations\n"
                + "  cluster wardslinkage x1 x2      - Joining step by step, with a dendrogram\n"
                + "  pca x1 x2 x3                    - Principal components; screeplot, biplot\n"
                + "\n"
                + "  --- Planning, survival, diagnosis ------------------------------------------\n"
                + "  explain                         - The last result in plain words\n"
                + "  esize twosample x, by(g)        - How large a difference is\n"
                + "  power twomeans m1 m2, sd(s)     - How many observations a study needs\n"
                + "  ciwidth oneproportion, width(w) - How many answers a survey needs\n"
                + "  misstable summarize             - Where values are missing; also a graph\n"
                + "  roctab outcome score, graph     - ROC curve, sensitivity and specificity\n"
                + "  stset time, failure(event)      - Declare survival data; then sts, stcox\n"
                + "  demo ci | size | clt | pvalue   - Ideas of statistics in pictures\n"
                + "\n"
                + "  --- Extended generation and groups ----------------------------------------\n"
                + "  egen new = mean(x), by(g)       - Statistics that need the whole group in view\n"
                + "  bysort g: gen t = _n            - Repeat a command, or renumber, within groups\n"
                + "  bysort id (t): gen d = x-x[_n-1]- Within-group lags through observation subscripts\n"
                + "\n"
                + "  --- Data management -------------------------------------------------------\n"
                + "  import delimited \"f.csv\", clear - Read a delimited text file\n"
                + "  export delimited \"f.csv\"        - Write a delimited text file\n"
                + "  rename old new | order varlist  - Rename a variable | reorder the variable list\n"
                + "  recode x (1 2 = 1) (3 = 2)      - Rewrite values by rule\n"
                + "  destring x, replace             - Convert text that holds numbers to numeric\n"
                + "  tostring x, replace             - Convert numbers to text\n"
                + "  duplicates report | drop | tag  - Find, remove or mark duplicate observations\n"
                + "  gsort -price                    - Sort with a descending key\n"
                + "  format price %9.2f              - Set how values are displayed\n"
                + "  codebook | inspect | notes      - Describe contents | value breakdown | provenance\n"
                + "  count if exp | assert exp       - Count the sample | stop when data are wrong\n"
                + "  preserve ... restore            - Snapshot the data around a destructive step\n"
                + "\n"
                + "  --- More estimators -------------------------------------------------------\n"
                + "  poisson y x [, exposure(v)]     - Count model with a log link\n"
                + "  nbreg y x                       - Overdispersed count model, with alpha\n"
                + "  tobit y x, ll(0)                - Censored regression\n"
                + "  ologit | oprobit y x            - Ordered outcomes, with cutpoints\n"
                + "  mlogit y x, baseoutcome(1)      - One equation per outcome against a base\n"
                + "  ivregress 2sls y (x = z)        - Instrumental variables, with a weak-IV check\n"
                + "  areg y x, absorb(id)            - OLS with one set of indicators swept out\n"
                + "  oneway y group | anova y a b    - Analysis of variance, one-way or n-way\n"
                + "  pwmean y, over(g)               - Which groups differ, corrected for many pairs\n"
                + "  mixed y x || g:                 - Observations in groups, random effects\n"
                + "  mi estimate: regress y x        - Model on multiply imputed data\n"
                + "  regress y x, vce(cluster id)    - Cluster-robust standard errors\n"
                + "  regress y x [fweight = w]       - Frequency, analytic, importance or sampling weights\n"
                + "\n"
                + "  --- Postestimation --------------------------------------------------------\n"
                + "  predict yhat, xb | pr | n      - Predictions from the last model\n"
                + "  predict d, cooksd | leverage   - Regression diagnostics after a linear fit\n"
                + "  margins, dydx(*) [atmeans]     - Marginal effects after any estimation command\n"
                + "  margins, dydx(*) over(g)       - A separate table of effects per group\n"
                + "  lincom mpg - weight            - A linear combination of coefficients\n"
                + "  nlcom _b[mpg] / _b[weight]     - A ratio of coefficients, delta-method SE\n"
                + "  estat ic | vce | summarize     - AIC and BIC | covariance | estimation sample\n"
                + "\n"
                + "  --- Session ---------------------------------------------------------------\n"
                + "  log using file.log, replace     - Record the session; log close ends it\n"
                + "  program define name ... end     - Define a command; args names its arguments\n"
                + "  matrix A = e(V) | matrix list A - Store and show matrices between commands\n"
                + "  tempfile f | tempvar v          - Names that cannot collide with the user's\n"
                + "  set seed 12345 | set obs 1000   - Reproducible randomness | grow the dataset\n"
                + "\n"
                + "  --- Binary .dta files -----------------------------------------------------\n"
                + "  use file.dta                    - Open a binary .dta dataset (releases 117-119)\n"
                + "  save file.dta, replace          - Write a release 118 dataset\n"
                + "\n"
                + "  Type \"help <command>\" for the full page on any command above.\n";
    }

    static {
        GraphHelp.register(PAGES);
        LearnHelp.register(PAGES);
        StudyHelp.register(PAGES);
        // Pages for the original core commands, so every command has a page to open. Runs
        // last: a page written alongside a newer implementation wins over these.
        CoreHelp.register(PAGES);
    }
}
