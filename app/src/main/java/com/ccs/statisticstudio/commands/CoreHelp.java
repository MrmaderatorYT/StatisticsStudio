package com.ccs.statisticstudio.commands;

import java.util.Map;

/**
 * Reference pages for the original core commands.
 *
 * <p>{@link AdvancedHelp} began with the commands added later, so the most used commands
 * of all — {@code summarize}, {@code regress}, {@code generate} — printed nothing for
 * {@code help regress}. The interactive help browser needs a page for every command it
 * lists, and these fill that gap in the same shape: title, syntax, description, options
 * and examples that run on the bundled sample datasets.
 */
final class CoreHelp {

    private CoreHelp() {
    }

    private static void put(Map<String, AdvancedHelp.Page> pages, String name, String title,
                            String syntax, String description, String[] options, String[] examples) {
        // A page written alongside a newer implementation wins over this one.
        if (!pages.containsKey(name)) {
            pages.put(name, new AdvancedHelp.Page(title, syntax, description, options, examples));
        }
    }

    static void register(Map<String, AdvancedHelp.Page> pages) {
        // ---- Files and sample data ----
        put(pages, "sysuse", "Load a bundled example dataset",
                "sysuse name",
                "Loads one of the datasets shipped with the app, replacing the data in memory. "
                        + "auto is the 1978 automobile data used throughout the examples, census "
                        + "holds 1980 census figures by state, nlsw_panel is a synthetic wage panel of "
                        + "400 women over five waves, tsmacro holds synthetic quarterly "
                        + "macro series from 1995q1 to 2024q4, and clinic is a made-up trial of 240 "
                        + "patients with missing values and the time to a relapse.",
                new String[]{
                        "auto - 75 car models: price, mpg, weight, foreign and more.",
                        "census - 50 US states: population, median age, marriages, divorces.",
                        "nlsw_panel - 400 women x 5 waves: ln_wage, age, grade, tenure, union, south.",
                        "tsmacro - 120 quarters: gdp, growth, inflation, interest.",
                        "clinic - 240 patients: drug, bp_before, bp_after, marker, weeks, relapse."},
                new String[]{
                        "sysuse auto",
                        "sysuse census",
                        "sysuse nlsw_panel",
                        "sysuse tsmacro",
                        "sysuse clinic"});

        put(pages, "use", "Open a dataset from the project",
                "use filename [, clear]",
                "Opens a .dta or .csv file from the active project folder. When both forms "
                        + "exist under the same name the binary .dta file is preferred.",
                new String[]{
                        "clear - Replace the data in memory even if it has unsaved changes."},
                new String[]{
                        "use auto.csv, clear",
                        "use survey.dta"});

        put(pages, "save", "Save the dataset to the project",
                "save filename [, replace]",
                "Writes the dataset in memory to the active project folder. A name ending in "
                        + ".dta writes a binary Stata file; anything else is written as CSV.",
                new String[]{
                        "replace - Overwrite a file that already exists."},
                new String[]{
                        "save cleaned.csv, replace",
                        "save cleaned.dta, replace"});

        put(pages, "cd", "Change the project or working directory",
                "cd [\"folder\"]\npwd\ndir",
                "cd switches to another project or a folder inside the current one; with no "
                        + "argument it prints the working directory, like pwd. dir lists the files "
                        + "in the current folder.",
                new String[0],
                new String[]{
                        "pwd",
                        "dir"});

        put(pages, "do", "Run a do-file script",
                "do filename.do",
                "Runs every command in a script file from the project folder, including loops, "
                        + "programs and conditional blocks. The do-file editor opens with Ctrl+D.",
                new String[0],
                new String[]{
                        "do analysis.do"});

        // ---- Describing data ----
        put(pages, "describe", "Describe the variables in memory",
                "describe [varlist]",
                "Lists every variable with its storage type, display format and label, "
                        + "together with the number of observations. With a list, shows only the "
                        + "variables named.",
                new String[0],
                new String[]{
                        "describe",
                        "describe price mpg"});

        put(pages, "summarize", "Summary statistics",
                "summarize [varlist] [if] [in] [, detail]",
                "Reports the number of non-missing observations, mean, standard deviation, "
                        + "minimum and maximum of each variable. With detail it adds percentiles, "
                        + "variance, skewness and kurtosis. Results are stored in r().",
                new String[]{
                        "detail - Percentiles, variance, skewness and kurtosis as well."},
                new String[]{
                        "summarize",
                        "summarize price mpg weight",
                        "summarize price, detail",
                        "summarize price if foreign == 1"});

        put(pages, "list", "List observations",
                "list [varlist] [if] [in] [, nolabel]",
                "Prints the values of the listed variables, numbered as in the dataset. "
                        + "Without if or in the first ten observations are shown. A range "
                        + "counts from 1; f is the first observation, l the last and a "
                        + "negative number counts back from the end, so in -5/l is the last five.",
                new String[]{
                        "nolabel - Show the codes instead of their value labels."},
                new String[]{
                        "list make price mpg in 1/5",
                        "list make price in -5/l",
                        "list make price mpg if foreign",
                        "list"});

        put(pages, "correlate", "Correlation matrix",
                "correlate [varlist]",
                "Pearson correlation coefficients between every pair of the listed variables, "
                        + "computed on the observations where all of them are present.",
                new String[0],
                new String[]{
                        "correlate price mpg weight",
                        "correlate"});

        // ---- Creating and changing variables ----
        put(pages, "generate", "Create a new variable",
                "generate newvar = exp [if] [in]",
                "Creates a variable from an expression. Expressions can use arithmetic, "
                        + "comparisons, functions such as ln(), sqrt() and runiform(), observation "
                        + "subscripts like price[_n-1], and time-series operators after tsset.",
                new String[0],
                new String[]{
                        "generate lnprice = ln(price)",
                        "generate heavy = weight > 3000",
                        "generate ratio = price / weight if foreign == 1"});

        put(pages, "replace", "Change the values of an existing variable",
                "replace var = exp [if] [in]",
                "Overwrites values of a variable that already exists, optionally only where "
                        + "a condition holds, and reports how many values changed.",
                new String[0],
                new String[]{
                        "generate priceK = price / 1000",
                        "replace priceK = . if price > 10000"});

        put(pages, "drop", "Remove variables or observations",
                "drop varlist\ndrop if exp\ndrop in range\ndrop _all",
                "Removes variables from the dataset, or observations that satisfy a condition "
                        + "or fall in a range. keep does the opposite.",
                new String[0],
                new String[]{
                        "drop if rep78 == .",
                        "drop headroom trunk"});

        put(pages, "keep", "Keep only some variables or observations",
                "keep varlist\nkeep if exp\nkeep in range",
                "Keeps the listed variables, or the observations that satisfy a condition, and "
                        + "discards everything else.",
                new String[0],
                new String[]{
                        "keep make price mpg weight foreign",
                        "keep if foreign == 0"});

        put(pages, "sort", "Sort the observations",
                "sort varlist",
                "Arranges the observations in ascending order of the listed variables. For a "
                        + "descending order use gsort.",
                new String[0],
                new String[]{
                        "sort price",
                        "sort foreign mpg"});

        put(pages, "clear", "Discard the data in memory",
                "clear",
                "Removes the dataset, its labels and the stored estimates from memory.",
                new String[0],
                new String[]{
                        "clear"});

        put(pages, "encode", "Turn a text variable into labelled numbers",
                "encode strvar, generate(newvar)",
                "Creates a numeric variable with one code per distinct text value and attaches "
                        + "a value label, so the variable can be used in tables and as a factor.",
                new String[]{
                        "generate(newvar) - Name of the numeric variable to create (required)."},
                new String[]{
                        "encode make, generate(makeId)"});

        put(pages, "label", "Label variables and their values",
                "label variable varname \"text\"\n"
                        + "label define name # \"text\" [# \"text\" ...] [, add modify replace]\n"
                        + "label values varlist name\n"
                        + "label list [names]\n"
                        + "label drop names",
                "label variable attaches a description that describe and the output tables show "
                        + "next to the variable name. label define names the codes of a "
                        + "categorical variable, and label values attaches those names to one or "
                        + "more variables: tables, list and graphs then show Yes and No instead of "
                        + "1 and 0, while the data stay numeric. A period in place of the name "
                        + "detaches the labels. label list prints the definitions; label drop "
                        + "removes them, all of them with _all. Value labels are saved in .dta "
                        + "files; a .csv file keeps only the codes.",
                new String[]{
                        "add - Add codes to a label that already exists.",
                        "modify - Change or add codes; an empty text removes one.",
                        "replace - Define the label anew, discarding the old definition."},
                new String[]{
                        "label variable price \"Price in 1978 dollars\"",
                        "label define repair 1 \"Poor\" 2 \"Fair\" 3 \"Average\" 4 \"Good\" 5 \"Excellent\", replace",
                        "label values rep78 repair",
                        "label list"});

        put(pages, "browse", "Open the data browser",
                "browse",
                "Opens the full-screen spreadsheet view of the data, where cells can be read, "
                        + "edited and copied. Ctrl+B opens it from the console.",
                new String[0],
                new String[]{
                        "browse"});

        // ---- Statistical tests ----
        put(pages, "ttest", "Student's t tests",
                "ttest varname == #\nttest varname, by(groupvar) [unequal welch]\n"
                        + "ttest varname1 == varname2 [, unpaired unequal welch]",
                "Tests whether a mean equals a number, compares the means of two groups, or compares "
                        + "two measurements of the same subjects, for example before and after "
                        + "treatment. With by() the groups come from one variable; two variables joined "
                        + "by == are compared pair by pair, row by row, unless unpaired is given. unequal "
                        + "does not assume the same spread in both groups, the safer choice when they "
                        + "differ.",
                new String[]{
                        "by(groupvar) - Variable that splits the sample into two groups.",
                        "unequal - Do not assume equal variances (Satterthwaite's degrees of freedom).",
                        "welch - The same with Welch's formula for the degrees of freedom.",
                        "unpaired - The two variables belong to different groups, not to the same subjects.",
                        "level(#) - Confidence level (default 95)."},
                new String[]{
                        "ttest mpg == 20",
                        "ttest price, by(foreign)",
                        "ttest price, by(foreign) unequal",
                        "ttest bp_before == bp_after"});

        put(pages, "test", "Wald test of linear hypotheses",
                "test exp = exp\ntest varlist",
                "After an estimation command, tests linear restrictions on the coefficients, "
                        + "such as one coefficient being zero or two being equal.",
                new String[0],
                new String[]{
                        "regress price mpg weight",
                        "test mpg = 0",
                        "test mpg = weight"});

        // ---- Graphs ----
        put(pages, "scatter", "Scatter plot",
                "scatter yvar [yvar2 ...] xvar [if] [in] [, over(varname) by(varname) lfit nofit]",
                "Plots one variable against another, with the least-squares line drawn "
                        + "through the points. over() colours the points by group on the same axes; "
                        + "by() draws a separate panel for each group. Tap the plot to open it full "
                        + "size and export it.",
                new String[]{
                        "over(varname) - A colour for each group.",
                        "by(varname) - A panel for each group, all on equal axes.",
                        "lfit - With over(), a fitted line for each group.",
                        "nofit - Leave out the fitted line.",
                        "title(\"...\") subtitle() xtitle() ytitle() note() nolegend"},
                new String[]{
                        "scatter price weight",
                        "scatter price weight, over(foreign) lfit",
                        "scatter price weight, by(rep78)"});

        put(pages, "histogram", "Histogram",
                "histogram varname [if] [in] [, bins(#) percent density over(varname) by(varname)]",
                "Shows the distribution of a variable as a histogram of frequencies. With over() the "
                        + "groups lie on top of each other; percent makes groups of different sizes "
                        + "comparable.",
                new String[]{
                        "bins(#) - Number of columns (default 10).",
                        "percent - Percentages instead of counts.",
                        "density - Scale the columns to a total area of one.",
                        "over(varname) - Overlaid histograms, a colour for each group.",
                        "by(varname) - A panel for each group, all on equal axes.",
                        "title(\"...\") subtitle() xtitle() ytitle() note() nolegend"},
                new String[]{
                        "histogram price",
                        "histogram mpg, bins(15)",
                        "histogram mpg, over(foreign) percent"});

        put(pages, "line", "Line plot",
                "line yvar [yvar2 ...] xvar [if] [in] [, over(varname) by(varname)]",
                "Joins the points of yvar against xvar with a line, in order of xvar; the "
                        + "natural graph for a variable observed over time. Several y variables, or "
                        + "the groups of over(), get a line each.",
                new String[]{
                        "over(varname) - A line for each group.",
                        "by(varname) - A panel for each group, all on equal axes.",
                        "title(\"...\") subtitle() xtitle() ytitle() note() nolegend"},
                new String[]{
                        "line gdp year if country == 1"});

        put(pages, "box", "Box plot",
                "box varlist [if] [in] [, over(varname) by(varname) horizontal]",
                "Draws the median, quartiles and whiskers of a variable, with outlying "
                        + "observations marked individually. The whiskers reach the last value within "
                        + "1.5 interquartile ranges of the box.",
                new String[]{
                        "over(varname) - A box for each group.",
                        "by(varname) - A panel for each group, all on equal axes.",
                        "horizontal - Boxes lying on their side.",
                        "title(\"...\") subtitle() xtitle() ytitle() note() nolegend"},
                new String[]{
                        "box price",
                        "box price, over(rep78)",
                        "box mpg, over(foreign) horizontal"});

        // ---- Time series ----
        put(pages, "tsset", "Declare data to be a time series",
                "tsset timevar",
                "Names the variable that orders the observations in time. Once declared, the "
                        + "time-series operators L. (lag), F. (lead), D. (difference) and S. "
                        + "(seasonal difference) can be used in any expression, and gaps in the "
                        + "time variable are respected rather than ignored.",
                new String[0],
                new String[]{
                        "tsset t",
                        "generate dgdp = D.gdp",
                        "generate laginf = L.inflation"});

        put(pages, "tsoperators", "Time-series operators",
                "L.var  L2.var  F.var  D.var  D2.var  S4.var",
                "Operators that refer to other periods of the same series: L. is the previous "
                        + "period, F. the next, D. the change from the previous period and S#. "
                        + "the change from # periods before. A number after the letter repeats or "
                        + "extends the operator. They need tsset, or xtset with a time variable, "
                        + "in which case they never cross from one panel to the next.",
                new String[]{
                        "L#. - Lag: the value # periods earlier.",
                        "F#. - Lead: the value # periods later.",
                        "D#. - Difference, applied # times.",
                        "S#. - Seasonal difference: x minus its value # periods earlier."},
                new String[]{
                        "xtset idcode year",
                        "generate dwage = D.ln_wage",
                        "generate lagten = L.tenure"});

        // ---- Programming and session ----
        put(pages, "quietly", "Suppress output, or survive a failure",
                "quietly command\ncapture [noisily] command\nquietly { ... }\ncapture { ... }",
                "quietly runs a command without printing its output; its stored results are "
                        + "still available. capture also hides the error and carries on, leaving "
                        + "the return code in _rc: 0 when the command worked, the number in r() "
                        + "of its message when it did not. A block in braces stops at the first "
                        + "error. capture noisily keeps the output and the message.",
                new String[0],
                new String[]{
                        "quietly regress price mpg",
                        "display e(r2)",
                        "capture drop yhat",
                        "display _rc",
                        "if _rc display \"there was no yhat\""});

        put(pages, "while", "Loop while a condition holds; branch with if",
                "while exp {\n    commands\n}\nif exp {\n    commands\n}\nelse {\n    commands\n}\nif exp command\nelse command",
                "while repeats a block as long as the condition is true. if runs a block only "
                        + "when its condition is true, with an optional else block.",
                new String[0],
                new String[]{
                        "local i = 1",
                        "while `i' <= 3 {",
                        "    display `i'",
                        "    local i = `i' + 1",
                        "}"});

        put(pages, "help", "Open the help pages",
                "help [command]\nhelp shortcuts",
                "With a command name, prints that command's page; tap an example in the page "
                        + "to put it in the command line or run it. Without one, prints the index "
                        + "of commands by category. help shortcuts lists keyboard shortcuts.",
                new String[0],
                new String[]{
                        "help regress",
                        "help",
                        "help shortcuts"});

        put(pages, "project", "Manage project workspaces",
                "project list\nproject create name\nproject switch name",
                "Projects are folders that keep datasets, scripts and logs together. The "
                        + "active project is the working directory for use, save and do.",
                new String[0],
                new String[]{
                        "project list"});

        put(pages, "theme", "Change the colour theme",
                "theme [dark | light | amoled | classic | system]",
                "Switches the interface theme; without an argument it lists the themes.",
                new String[0],
                new String[]{
                        "theme",
                        "theme dark"});
    }
}
