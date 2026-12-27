package com.ccs.statisticstudio.ui.autocomplete;

import com.ccs.statisticstudio.commands.AdvancedHelp;
import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.parser.CommandParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The signature of every command the console understands, like the method signatures an
 * IDE completes from: one or more variants per command, each a list of typed slots, plus
 * the options with the signature of their arguments and a one-line description.
 *
 * <p>Where a command has a help page, its syntax lines and the options it documents are
 * read from that page, so the hints follow the documentation; the table below supplies
 * the commands without a page, the descriptions in both languages and corrections where
 * a page's notation is too loose to complete from.
 *
 * <p>Android-free so that the whole table can be checked by unit tests.
 */
public final class CommandSignatures {

    public enum Category {
        DATA, FILES, STATISTICS, MODELS, POSTESTIMATION, GRAPHICS, PROGRAMMING, SESSION
    }

    /** One command with all of its variants. */
    public static final class Command {
        public final String name;
        public final Category category;
        private final String descEn;
        private final String descUk;
        private final List<String> aliases;
        private final List<Signature> variants;
        private final List<OptionSpec> options;
        private final List<String> extensions;
        private final Map<String, List<String>> variantExtensions;

        Command(String name, Category category, String descEn, String descUk, List<String> aliases,
                List<Signature> variants, List<OptionSpec> options, List<String> extensions,
                Map<String, List<String>> variantExtensions) {
            this.name = name;
            this.category = category;
            this.descEn = descEn;
            this.descUk = descUk;
            this.aliases = Collections.unmodifiableList(aliases);
            this.variants = Collections.unmodifiableList(variants);
            this.options = Collections.unmodifiableList(options);
            this.extensions = Collections.unmodifiableList(extensions);
            this.variantExtensions = variantExtensions;
        }

        public String description(boolean ukrainian) {
            return ukrainian && descUk != null ? descUk : descEn;
        }

        public List<String> aliases() {
            return aliases;
        }

        public List<Signature> variants() {
            return variants;
        }

        public List<OptionSpec> options() {
            return options;
        }

        /** Extensions offered when the command asks for a file, lower case, without the dot. */
        public List<String> fileExtensions() {
            return extensions;
        }

        /**
         * The extensions for the file slot of one variant: {@code import excel} reads
         * spreadsheets, {@code import delimited} text. A variant is told apart by its
         * leading subcommand; variants without their own list use {@link #fileExtensions()}.
         */
        public List<String> fileExtensions(Signature variant) {
            if (variant != null && !variant.params.isEmpty() && !variantExtensions.isEmpty()) {
                Param first = variant.params.get(0);
                if (first.kind == ParamKind.KEYWORD || first.kind == ParamKind.CHOICE) {
                    List<String> words = first.kind == ParamKind.KEYWORD
                            ? Collections.singletonList(first.literal()) : first.choices;
                    for (String w : words) {
                        List<String> l = variantExtensions.get(w.toLowerCase(Locale.ROOT));
                        if (l != null) return l;
                    }
                }
            }
            return extensions;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static volatile CommandSignatures instance;

    private final Map<String, Command> commands = new LinkedHashMap<>();
    private final Map<String, String> aliases = new HashMap<>();
    /** Help pages that are not commands of their own ({@code help vce}). */
    private final List<String> helpTopics = new ArrayList<>();

    public static CommandSignatures get() {
        CommandSignatures local = instance;
        if (local == null) {
            synchronized (CommandSignatures.class) {
                local = instance;
                if (local == null) {
                    local = new CommandSignatures();
                    instance = local;
                }
            }
        }
        return local;
    }

    /** All commands, in the order the table lists them (the commonest first). */
    public Collection<Command> all() {
        return Collections.unmodifiableCollection(commands.values());
    }

    /** Help pages about something other than a command, offered after {@code help}. */
    public List<String> helpTopics() {
        return Collections.unmodifiableList(helpTopics);
    }

    /** The command a name or abbreviation stands for, or null. */
    public Command find(String word) {
        String canonical = resolve(word);
        return canonical == null ? null : commands.get(canonical);
    }

    /** The canonical name of {@code word}, or null when no command answers to it. */
    public String resolve(String word) {
        if (word == null || word.isEmpty()) return null;
        String w = word.toLowerCase(Locale.ROOT);
        if (commands.containsKey(w)) return w;
        String a = aliases.get(w);
        if (a != null) return a;
        String c = CommandParser.canonicalizeCommand(w);
        if (c != null && commands.containsKey(c)) return c;
        return null;
    }

    // ---- table ----------------------------------------------------------------------

    private final class Def {
        final String name;
        final Category category;
        final String en;
        final String uk;
        final List<String> aliasList = new ArrayList<>();
        final List<String> syntaxes = new ArrayList<>();
        final List<String> optionSpecs = new ArrayList<>();
        final List<String> exts = new ArrayList<>();
        final Map<String, List<String>> variantExts = new HashMap<>();

        Def(String name, Category category, String en, String uk) {
            this.name = name;
            this.category = category;
            this.en = en;
            this.uk = uk;
        }

        Def alias(String... names) {
            aliasList.addAll(Arrays.asList(names));
            return this;
        }

        Def syntax(String... lines) {
            syntaxes.addAll(Arrays.asList(lines));
            return this;
        }

        Def options(String... specs) {
            optionSpecs.addAll(Arrays.asList(specs));
            return this;
        }

        Def files(String... extensions) {
            exts.addAll(Arrays.asList(extensions));
            return this;
        }

        /** Extensions for the variant that starts with {@code subcommand}. */
        Def filesFor(String subcommand, String... extensions) {
            variantExts.put(subcommand, Collections.unmodifiableList(Arrays.asList(extensions)));
            return this;
        }
    }

    private final List<Def> defs = new ArrayList<>();

    private Def def(String name, Category category, String en, String uk) {
        Def d = new Def(name, category, en, uk);
        defs.add(d);
        return d;
    }

    private static final String VCE = "vce(robust|cluster clustvar)";
    private static final String MODEL = "depvar [indepvars] [if] [in] [weight] [, options]";

    private CommandSignatures() {
        Category data = Category.DATA, files = Category.FILES, stats = Category.STATISTICS,
                models = Category.MODELS, post = Category.POSTESTIMATION, graph = Category.GRAPHICS,
                prog = Category.PROGRAMMING, session = Category.SESSION;

        // ---- the everyday core, listed first so it ranks first ----
        def("summarize", stats, "Summary statistics", "Описова статистика")
                .alias("su", "sum", "summ").syntax("[varlist] [if] [in] [weight] [, detail]");
        def("regress", models, "Linear regression (OLS)", "Лінійна регресія (МНК)")
                .alias("reg").syntax(MODEL).options("robust", VCE, "cluster(varname)");
        def("describe", data, "Describe the dataset in memory", "Опис набору даних у пам’яті")
                .alias("d", "des", "desc").syntax("[varlist]");
        def("tabulate", stats, "One- and two-way tables of frequencies", "Одно- та двовимірні таблиці частот")
                .alias("tab", "ta").syntax("varname [varname2] [if] [in]");
        def("generate", data, "Create a new variable", "Створити нову змінну")
                .alias("g", "gen").syntax("newvar = exp [if] [in]");
        def("replace", data, "Change the contents of a variable", "Змінити значення змінної")
                .syntax("varname = exp [if] [in]");
        def("list", data, "List observations", "Показати спостереження")
                .alias("l", "li").syntax("[varlist] [if] [in] [, nolabel]");
        def("correlate", stats, "Correlation matrix", "Кореляційна матриця")
                .alias("corr", "cor").syntax("[varlist] [if] [in]");
        def("sysuse", files, "Load a bundled example dataset", "Завантажити вбудований приклад даних")
                .syntax("dataset [, clear]");
        def("use", files, "Open a dataset file (.dta or .csv)", "Відкрити файл даних (.dta або .csv)")
                .syntax("\"filename\" [, clear]").files("dta", "csv");
        def("save", files, "Save the dataset in memory", "Зберегти набір даних із пам’яті")
                .alias("sa").syntax("\"filename\" [, replace]", "[, replace]").files("dta", "csv");
        def("cd", files, "Change the project or working folder; with no argument, show it",
                "Змінити проєкт або робочу теку; без аргументу — показати її")
                .syntax("\"folder\"", "");
        def("pwd", files, "Show the working folder", "Показати робочу теку");
        def("dir", files, "List the files in the working folder", "Показати файли робочої теки")
                .alias("ls");
        def("mkdir", files, "Create a folder in the working folder", "Створити теку в робочій теці")
                .syntax("\"dirname\"");
        def("import", files, "Read a text file, a spreadsheet, an SPSS or a JSON file",
                "Імпортувати текстовий файл, таблицю, файл SPSS або JSON")
                .syntax("delimited \"filename\" [, delimiter(char) varnames(nonames) clear]",
                        "excel \"filename\" [, sheet(\"name\") cellrange(cells) firstrow case(preserve|lower|upper) allstring describe clear]",
                        "spss \"filename\" [, clear]",
                        "json \"filename\" [, clear]")
                .files("csv", "txt", "tsv", "xlsx", "xls", "sav", "json")
                .filesFor("delimited", "csv", "txt", "tsv")
                .filesFor("excel", "xlsx", "xls")
                .filesFor("spss", "sav")
                .filesFor("json", "json");
        def("export", files, "Write the data to a text file, a spreadsheet or JSON",
                "Експортувати дані в текстовий файл, таблицю або JSON")
                .syntax("delimited \"filename\" [, delimiter(char) nolabel novarnames replace]",
                        "excel [varlist] using \"filename\" [if] [in] [, sheet(\"name\") firstrow(variables|varlabels) nolabel replace]",
                        "json [varlist] using \"filename\" [if] [in] [, replace]")
                .files("csv", "txt", "tsv", "xlsx", "json")
                .filesFor("delimited", "csv", "txt", "tsv")
                .filesFor("excel", "xlsx")
                .filesFor("json", "json");
        def("help", session, "Show the help page of a command", "Показати довідку команди")
                .alias("h").syntax("[command]");

        // ---- data management ----
        def("drop", data, "Drop variables or observations", "Видалити змінні або спостереження")
                .syntax("varlist", "if", "in");
        def("keep", data, "Keep variables or observations", "Залишити змінні або спостереження")
                .syntax("varlist", "if", "in");
        def("sort", data, "Sort observations in ascending order", "Упорядкувати спостереження за зростанням")
                .syntax("varlist");
        def("gsort", data, "Sort ascending, or descending with a - prefix",
                "Упорядкувати за зростанням або, з префіксом -, за спаданням")
                .syntax("varlist");
        def("encode", data, "Turn a string variable into a labelled numeric one",
                "Перетворити текстову змінну на числову з мітками")
                .syntax("varname [if] [in], generate(newvar)");
        def("label", data, "Label variables and their values", "Мітки змінних та їхніх значень")
                .alias("la").syntax("variable varname \"label\"",
                        "define name # \"text\" [# \"text\" ...] [, add modify replace]",
                        "values varlist name",
                        "list [names]",
                        "drop names");
        def("clear", data, "Remove the dataset from memory", "Очистити дані з пам’яті");
        def("browse", data, "Open the data browser", "Відкрити переглядач даних")
                .alias("br").syntax("[varlist] [if] [in]");
        def("edit", data, "Open the data editor", "Відкрити редактор даних")
                .syntax("[varlist] [if] [in]");
        def("egen", data, "Extensions to generate: group statistics", "Розширене створення змінних: статистики груп")
                .syntax("newvar = fcn(arguments) [if] [in] [, by(varlist)]");
        def("rename", data, "Rename variables", "Перейменувати змінні")
                .alias("ren").syntax("oldname newname", "(oldnames) (newnames)");
        def("order", data, "Reorder the variables", "Змінити порядок змінних");
        def("count", data, "Count observations", "Підрахувати спостереження");
        def("recode", data, "Rewrite the values of variables by rule", "Перекодувати значення змінних за правилами");
        def("destring", data, "Convert text that holds numbers to numeric", "Перетворити текст із числами на числові змінні");
        def("tostring", data, "Convert numeric variables to string", "Перетворити числові змінні на текстові");
        def("duplicates", data, "Report, list, tag or drop duplicate observations",
                "Звіт, перелік, позначення або видалення дублікатів")
                .alias("dups");
        def("format", data, "Set how values are displayed", "Задати формат відображення значень")
                .alias("fo", "form").syntax("varlist %fmt");
        def("codebook", data, "Describe the contents of variables in detail", "Детальний опис вмісту змінних")
                .alias("cb");
        def("inspect", data, "Break down the values of variables", "Огляд значень змінних");
        def("notes", data, "Attach notes to the dataset", "Додати нотатки до набору даних")
                .alias("note").syntax(": text", "drop _all", "");
        def("assert", data, "Stop when an expression is false", "Зупинитися, якщо вираз хибний");
        def("preserve", data, "Snapshot the data in memory", "Зберегти знімок даних у пам’яті");
        def("restore", data, "Bring back the preserved snapshot", "Повернути збережений знімок")
                .syntax("[, preserve]");
        def("merge", data, "Join datasets on key variables", "Об’єднати набори даних за ключовими змінними")
                .syntax("{1:1|1:m|m:1|m:m} varlist using \"filename\" [, nogenerate keepusing(varlist) keep(match master using)]")
                .files("dta", "csv");
        def("append", data, "Stack another dataset under the one in memory", "Додати спостереження з іншого набору")
                .syntax("using \"filename\"").files("dta", "csv");
        def("reshape", data, "Convert between wide and long form", "Перетворення між широким і довгим форматами")
                .syntax("long stubnames, i(varlist) j(newvar)", "wide stubnames, i(varlist) j(varname)");
        def("collapse", data, "Reduce the data to summary statistics", "Згорнути дані до підсумкових статистик")
                .syntax("(stat) varlist [(stat) varlist ...] [, by(varlist)]");

        // ---- statistics and graphs ----
        def("ttest", stats, "Mean-comparison t test", "t-тест порівняння середніх")
                .alias("tt").syntax("varname == exp [if] [in]", "varname [if] [in], by(groupvar) [unequal welch level(#)]",
                        "varname1 == varname2 [if] [in] [, unpaired unequal welch level(#)]");
        def("oneway", stats, "One-way analysis of variance", "Однофакторний дисперсійний аналіз")
                .options("tukey", "bonferroni", "holm", "sidak", "scheffe", "unequal");
        def("anova", stats, "Analysis of variance", "Дисперсійний аналіз").alias("an");
        def("scatter", graph, "Scatter plot", "Діаграма розсіювання")
                .alias("scat").syntax("yvar xvar [if] [in] [, over(varname) by(varname) lfit nofit title(\"text\")]");
        def("histogram", graph, "Histogram of a variable", "Гістограма змінної")
                .alias("hist")
                .syntax("varname [if] [in] [, over(varname) by(varname) bins(#) percent density title(\"text\")]");
        def("line", graph, "Line plot", "Лінійний графік")
                .syntax("yvar xvar [if] [in] [, over(varname) by(varname) title(\"text\")]");
        def("box", graph, "Box plot", "Діаграма розмаху")
                .syntax("varlist [if] [in] [, over(varname) by(varname) horizontal title(\"text\")]");
        def("twoway", graph, "Overlaid plots on shared axes", "Накладені графіки на спільних осях")
                .alias("tw")
                .syntax("(plottype yvar xvar) [(plottype yvar xvar) ...] [, options]",
                        "plottype yvar xvar [if] [in] [, options]");
        def("lfit", graph, "Linear fit line", "Лінія лінійної апроксимації").syntax("yvar xvar [if] [in]");
        def("qfit", graph, "Quadratic fit line", "Лінія квадратичної апроксимації").syntax("yvar xvar [if] [in]");
        def("lfitci", graph, "Linear fit with a confidence band", "Лінійна апроксимація з довірчою смугою")
                .syntax("yvar xvar [if] [in]");
        def("qfitci", graph, "Quadratic fit with a confidence band", "Квадратична апроксимація з довірчою смугою")
                .syntax("yvar xvar [if] [in]");
        def("graph", graph, "Bars, boxes, violins, pyramids, heat maps; export the current graph",
                "Стовпчики, ящики, скрипки, піраміди, теплові карти; експорт поточного графіка")
                .alias("gr")
                .syntax("bar [(stat)] varlist [if] [in] [, over(varname) by(varname) stack percent title(\"text\")]",
                        "hbar [(stat)] varlist [if] [in] [, over(varname) by(varname) stack percent title(\"text\")]",
                        "box varlist [if] [in] [, over(varname) by(varname) title(\"text\")]",
                        "hbox varlist [if] [in] [, over(varname) by(varname) title(\"text\")]",
                        "violin varlist [if] [in] [, over(varname) by(varname) title(\"text\")]",
                        "pyramid varname [if] [in] , over(varname) [bins(#) percent title(\"text\")]",
                        "heatmap [varlist] [if] [in] [, half listwise title(\"text\")]",
                        "pie [varlist] [if] [in] [, over(varname) title(\"text\")]",
                        "matrix varlist [if] [in] [, half title(\"text\")]",
                        "twoway (plottype yvar xvar) [(plottype yvar xvar) ...] [, options]",
                        "export \"filename\" [, replace width(#) height(#) dpi(#)]")
                .files("svg", "png", "pdf")
                .filesFor("export", "svg", "png", "pdf");

        // ---- estimation ----
        def("logit", models, "Logistic regression", "Логістична регресія")
                .alias("logistic").syntax(MODEL).options("robust", VCE, "cluster(varname)");
        def("probit", models, "Probit regression", "Пробіт-регресія")
                .syntax(MODEL).options("robust", VCE, "cluster(varname)");
        def("xtset", models, "Declare the data to be a panel", "Оголосити дані панельними")
                .syntax("panelvar [timevar] [, delta(#)]", "");
        def("tsset", models, "Declare the data to be a time series", "Оголосити дані часовим рядом")
                .syntax("timevar [, delta(#)]");
        def("xtdescribe", models, "Describe the panel structure", "Опис структури панелі").alias("xtdes");
        def("xtreg", models, "Fixed-, random- or between-effects panel regression",
                "Панельна регресія з фіксованими, випадковими або міжгруповими ефектами")
                .syntax(MODEL).options("fe", "re", "be", "robust", VCE, "cluster(varname)");
        def("hausman", models, "Hausman specification test (fe versus re)", "Тест специфікації Хаусмана (fe проти re)")
                .syntax("estname estname");
        def("poisson", models, "Poisson regression for counts", "Пуассонівська регресія для лічильних даних")
                .alias("pois").syntax(MODEL).options("robust", VCE, "exposure(varname)", "offset(varname)");
        def("nbreg", models, "Negative binomial regression", "Від’ємна біноміальна регресія")
                .syntax(MODEL).options("robust", VCE, "exposure(varname)");
        def("tobit", models, "Censored (Tobit) regression", "Цензурована регресія (Тобіт)")
                .syntax(MODEL).options("ll[(#)]", "ul[(#)]", "robust");
        def("ologit", models, "Ordered logistic regression", "Порядкова логістична регресія")
                .syntax(MODEL).options("robust", VCE);
        def("oprobit", models, "Ordered probit regression", "Порядкова пробіт-регресія")
                .syntax(MODEL).options("robust", VCE);
        def("mlogit", models, "Multinomial logistic regression", "Мультиноміальна логістична регресія")
                .alias("mlog").syntax(MODEL).options("baseoutcome(#)", "robust", VCE);
        def("ivregress", models, "Instrumental-variables regression", "Регресія з інструментальними змінними")
                .alias("ivreg", "ivreg2")
                .syntax("2sls depvar [exogvars] (endogvars = instruments) [if] [in] [, robust]");
        def("areg", models, "Regression absorbing one categorical factor", "Регресія з поглинанням категоріального фактора")
                .syntax("depvar [indepvars] [if] [in], absorb(varname) [robust]");

        // ---- postestimation ----
        def("predict", post, "Predictions and diagnostics after estimation", "Прогнози та діагностика після оцінювання")
                .syntax("newvar [if] [in] [, options]").options("outcome(#)", "reffects", "fitted");
        def("margins", post, "Marginal effects and predictive margins", "Граничні ефекти та прогнозні маржі")
                .alias("mfx").syntax("[varlist] [if] [in] [, options]")
                .options("dydx(varlist)", "atmeans", "at(varname = #)", "over(varname)", "outcome(#)", "predict(pr)");
        def("test", post, "Wald test of linear hypotheses", "Тест Вальда для лінійних гіпотез")
                .syntax("varlist", "exp = exp");
        def("lincom", post, "Linear combination of coefficients", "Лінійна комбінація коефіцієнтів");
        def("nlcom", post, "Nonlinear combination of coefficients", "Нелінійна комбінація коефіцієнтів")
                .syntax("exp");
        def("estat", post, "Statistics after estimation", "Статистики після оцінювання")
                .syntax("{ic|vce|summarize|hettest|ovtest|vif|imtest|dwatson|durbinalt|bgodfrey|archlm} [, lags(numlist)]",
                        "classification [, cutoff(#)]", "phtest [, rank log]", "concordance", "icc");
        def("estimates", post, "Store and manage estimation results", "Зберігати й керувати результатами оцінювання")
                .alias("est", "ests")
                .syntax("store name", "restore estname", "drop estname", "dir", "clear");
        def("esttab", post, "Table comparing stored models", "Порівняльна таблиця збережених моделей")
                .alias("estout")
                .syntax("[estname ...] [using \"filename\"] [, se t p nostar b(#) title(\"text\") mtitles(\"text\") replace]")
                .files("tex", "csv", "rtf", "txt", "html", "htm");
        def("outreg2", post, "Export a table of stored models", "Експортувати таблицю збережених моделей")
                .alias("outreg")
                .syntax("[estname ...] using \"filename\" [, se t p nostar b(#) title(\"text\") replace]")
                .files("tex", "csv", "rtf", "txt", "html");

        // ---- programming ----
        def("display", prog, "Display text and evaluated expressions", "Вивести текст і значення виразів")
                .alias("di", "dis", "disp").syntax("[\"text\"] [exp]");
        def("local", prog, "Define a local macro, used as `name'", "Визначити локальний макрос `name'")
                .syntax("name = exp", "name text");
        def("global", prog, "Define a global macro, used as $name", "Визначити глобальний макрос $name")
                .syntax("name = exp", "name text");
        def("macro", prog, "List or drop macros", "Показати або видалити макроси")
                .syntax("{list|dir}", "drop name");
        def("foreach", prog, "Loop over a list", "Цикл за списком")
                .syntax("lname of @varlist varlist {", "lname @in items {", "lname of @numlist numlist {",
                        "lname of @local name {", "lname of @global name {");
        def("forvalues", prog, "Loop over a numeric range", "Цикл за числовим діапазоном")
                .alias("forval", "forv").syntax("lname = range {");
        def("while", prog, "Loop while a condition holds", "Цикл, доки умова істинна").syntax("exp {");
        def("if", prog, "Run a block when a condition holds", "Виконати блок, якщо умова істинна").syntax("exp {");
        def("else", prog, "Run a block when the if condition failed", "Виконати блок, якщо умова if хибна")
                .syntax("{");
        def("quietly", prog, "Run a command without showing its output", "Виконати команду без виводу")
                .alias("qui", "quie", "quiet").syntax("command");
        def("capture", prog, "Run a command and carry on if it fails", "Виконати команду й продовжити в разі помилки")
                .alias("cap", "capt").syntax("command");
        def("confirm", prog, "Check that a variable, file or number is there", "Перевірити, чи є змінна, файл або число")
                .alias("conf").syntax("[numeric|string|new] variable varlist [, exact]",
                        "[new] file \"filename\"",
                        "[integer] number text",
                        "names names",
                        "matrix name",
                        "existence [text]");
        def("noisily", prog, "Show output inside a quietly block", "Показувати вивід усередині quietly")
                .alias("noi").syntax("command");
        def("by", prog, "Repeat a command for each group (data sorted)", "Повторити команду для кожної групи (дані впорядковані)")
                .syntax("varlist : command");
        def("bysort", prog, "Sort, then repeat a command for each group", "Упорядкувати й повторити команду для кожної групи")
                .alias("bys").syntax("varlist [(varlist)] : command");
        def("program", prog, "Define and manage programs", "Визначати та керувати програмами")
                .alias("prog").syntax("define name", "{list|dir}", "drop name");
        def("end", prog, "End a program definition", "Завершити визначення програми");
        def("args", prog, "Name the arguments of a program", "Назвати аргументи програми").syntax("names");
        def("matrix", prog, "Store and show matrices", "Зберігати й показувати матриці")
                .alias("mat").syntax("[define] name = exp", "{list|drop} name");
        def("tempfile", prog, "Names for temporary files", "Імена тимчасових файлів").syntax("names");
        def("tempvar", prog, "Names for temporary variables", "Імена тимчасових змінних").syntax("names");
        def("return", prog, "List the stored r() results", "Показати збережені результати r()").syntax("list");
        def("ereturn", prog, "List the stored e() results", "Показати збережені результати e()").syntax("list");

        // ---- time series ----
        def("dfuller", stats, "Augmented Dickey-Fuller unit-root test", "Розширений тест Дікі-Фуллера на одиничний корінь");
        def("pperron", stats, "Phillips-Perron unit-root test", "Тест Філліпса-Перрона на одиничний корінь");
        def("corrgram", stats, "Table of autocorrelations", "Таблиця автокореляцій");
        def("ac", graph, "Graph of autocorrelations", "Графік автокореляцій");
        def("pac", graph, "Graph of partial autocorrelations", "Графік часткових автокореляцій");
        def("arima", models, "ARIMA, ARMAX and regression with ARMA errors",
                "ARIMA, ARMAX і регресія з похибками ARMA")
                .syntax("depvar [indepvars] [if] [in], arima(#p,#d,#q)",
                        "depvar [indepvars] [if] [in], ar(numlist) ma(numlist)")
                .options("noconstant", "vce(oim|opg)");
        def("var", models, "Vector autoregression", "Векторна авторегресія")
                .syntax("depvarlist [if] [in] [, lags(numlist) noconstant]");
        def("irf", post, "Impulse-response functions after var", "Функції імпульсного відгуку після var")
                .syntax("create irfname [, step(#) replace]",
                        "table [{oirf|irf|cirf|coirf|fevd}] [, irf(irfname) impulse(varlist) response(varlist)]",
                        "graph [{oirf|irf|cirf|coirf|fevd}] [, irf(irfname) impulse(varlist) response(varlist)]",
                        "describe", "drop irfname");
        def("tsappend", data, "Add periods to a time-series dataset", "Додати періоди до часового ряду")
                .syntax(", add(#)", ", last(time)");
        def("fcast", post, "Dynamic forecasts after var", "Динамічні прогнози після var")
                .syntax("compute prefix [, step(#) dynamic(time) replace]", "graph varlist [, observed]");

        // ---- nonparametric tests ----
        def("ranksum", stats, "Wilcoxon rank-sum (Mann-Whitney) test", "Тест суми рангів Вілкоксона (Манна-Вітні)");
        def("signrank", stats, "Wilcoxon matched-pairs signed-rank test", "Тест знакових рангів Вілкоксона");
        def("kwallis", stats, "Kruskal-Wallis rank test", "Ранговий тест Краскела-Уолліса");
        def("spearman", stats, "Spearman rank correlation", "Рангова кореляція Спірмена");
        def("ktau", stats, "Kendall rank correlation", "Рангова кореляція Кендалла (тау)");
        def("ksmirnov", stats, "Kolmogorov-Smirnov equality-of-distributions test", "Тест Колмогорова-Смирнова");
        def("swilk", stats, "Shapiro-Wilk normality test", "Тест Шапіро-Уілка на нормальність");
        def("prtest", stats, "Tests of proportions", "Тести для часток");
        def("sdtest", stats, "Variance-comparison tests", "Тести рівності дисперсій");

        // ---- more estimators ----
        def("qreg", models, "Quantile regression", "Квантильна регресія");
        def("heckman", models, "Heckman selection model", "Модель відбору Гекмана")
                .syntax("depvar indepvars [if] [in], select(varlist) [twostep]");
        def("cloglog", models, "Complementary log-log regression", "Комплементарна лог-лог регресія")
                .syntax("depvar indepvars [if] [in]");
        def("zip", models, "Zero-inflated Poisson regression", "Пуассонівська регресія з надлишком нулів")
                .syntax("depvar indepvars [if] [in], inflate(varlist)");
        def("zinb", models, "Zero-inflated negative binomial regression",
                "Від’ємна біноміальна регресія з надлишком нулів")
                .syntax("depvar indepvars [if] [in], inflate(varlist)");
        def("xtlogit", models, "Random- and fixed-effects logit", "Панельна логіт-модель з випадковими або фіксованими ефектами");
        def("xtprobit", models, "Random-effects probit", "Панельна пробіт-модель з випадковими ефектами");
        def("xtpoisson", models, "Random- and fixed-effects Poisson", "Панельна модель Пуассона з випадковими або фіксованими ефектами");

        // ---- resampling and tables ----
        def("bootstrap", prog, "Bootstrap a statistic or an estimation command", "Бутстреп статистики або оцінювання")
                .alias("bs")
                .syntax("[exp_list] [, reps(#) seed(#) cluster(varname) nodots level(#)] : command");
        def("jackknife", prog, "Jackknife a statistic or an estimation command", "Метод складаного ножа для статистики або оцінювання")
                .alias("jk", "jknife")
                .syntax("[exp_list] [, cluster(varname) nodots level(#)] : command");
        def("tabstat", stats, "Compact table of summary statistics", "Компактна таблиця описових статистик")
                .syntax("varlist [if] [in] [, options]")
                .options("by(varname)", "columns(variables|statistics)", "nototal", "format(%fmt)",
                        "statistics(mean|count|sum|min|max|range|sd|variance|cv|semean|skewness|kurtosis|median|p25|p50|p75|iqr|q)");
        def("table", stats, "Table of frequencies and summary statistics", "Таблиця частот і описових статистик")
                .syntax("[rowvar [colvar]] [if] [in] [, options]")
                .options("nototals", "nformat(%fmt)",
                        "statistic(frequency|percent|mean varlist|sd varlist|median varlist|min varlist|max varlist|sum varlist|count varlist)");
        def("pwcorr", stats, "Pairwise correlation coefficients", "Попарні коефіцієнти кореляції");

        // ---- more graphs ----
        def("kdensity", graph, "Kernel density estimate", "Ядрова оцінка щільності")
                .alias("kdens")
                .syntax("varname [if] [in] [, options]")
                .options("over(varname)", "by(varname)", "bwidth(#)", "n(#)", "normal", "title(\"text\")",
                        "kernel(epanechnikov|epan2|gaussian|biweight|triangle|rectangle|cosine)");
        def("qnorm", graph, "Quantile-normal plot", "Квантильний графік нормального розподілу");
        def("pnorm", graph, "Standardized normal probability plot", "Стандартизований графік нормальних імовірностей");
        def("coefplot", graph, "Plot the estimated coefficients", "Графік оцінених коефіцієнтів");
        def("marginsplot", graph, "Graph the results of margins", "Графік результатів margins");
        def("dtree", graph, "Decision tree", "Дерево рішень")
                .syntax("depvar indepvars [if] [in] [, options]")
                .options("maxdepth(#)", "minsplit(#)", "minleaf(#)", "cp(#)", "class", "regression", "cv(#)",
                        "seed(#)", "generate(newvar)", "nograph", "title(\"text\")");
        def("svm", graph, "Support vector machine", "Метод опорних векторів")
                .syntax("depvar indepvars [if] [in] [, options]")
                .options("kernel(rbf|linear|poly)", "c(#)", "gamma(#)", "degree(#)", "cv(#)", "seed(#)",
                        "generate(newvar)", "bw", "nograph", "title(\"text\")");
        def("regionplot", graph, "Prediction regions of the last model", "Ділянки передбачення останньої моделі")
                .syntax("[xvar yvar] [, bw title(\"text\")]");
        def("cluster", graph, "Cluster analysis", "Кластерний аналіз")
                .syntax("kmeans varlist [if] [in] , k(#) [standardize generate(newvar) seed(#) nograph]",
                        "wardslinkage varlist [if] [in] [, standardize groups(#) generate(newvar) nograph]",
                        "averagelinkage varlist [if] [in] [, standardize groups(#) generate(newvar) nograph]",
                        "completelinkage varlist [if] [in] [, standardize groups(#) generate(newvar) nograph]",
                        "singlelinkage varlist [if] [in] [, standardize groups(#) generate(newvar) nograph]",
                        "dendrogram [, groups(#) labels(varname) cutnumber(#) title(\"text\")]",
                        "generate newvar = exp");
        def("pca", graph, "Principal component analysis", "Метод головних компонент")
                .syntax("varlist [if] [in] [, components(#) covariance generate(stub)]");
        def("screeplot", graph, "Eigenvalues after pca", "Власні значення після pca");
        def("scoreplot", graph, "Observations on the first two components",
                "Спостереження на перших двох компонентах").syntax("[, over(varname) title(\"text\")]");
        def("biplot", graph, "Observations and variables on two components",
                "Спостереження та змінні на двох компонентах")
                .syntax("[varlist] [if] [in] [, over(varname) covariance title(\"text\")]");
        def("rvfplot", graph, "Residual-versus-fitted plot", "Графік залишків проти прогнозованих значень");

        // ---- effect size, planning, missing values, diagnosis, survival ----
        def("explain", stats, "The last result in plain words", "Останній результат простими словами").syntax("");
        def("esize", stats, "Effect size", "Розмір ефекту")
                .syntax("twosample varname [if] [in], by(groupvar) [all glassdelta pbcorr level(#)]",
                        "unpaired varname1 == varname2 [if] [in] [, all glassdelta pbcorr level(#)]",
                        "paired varname1 == varname2 [if] [in] [, level(#)]",
                        "anova varname [if] [in], by(groupvar) [level(#)]",
                        "table rowvar colvar [if] [in] [, level(#)]");
        def("pwmean", stats, "Pairwise comparisons of means", "Попарні порівняння середніх")
                .syntax("varname [if] [in], over(groupvar) [mcompare(method) unequal graph level(#)]");
        def("dunntest", stats, "Pairs of groups by ranks", "Пари груп за рангами")
                .syntax("varname [if] [in], by(groupvar) [ma(method)]");
        def("mixed", models, "Mixed-effects linear regression", "Регресія зі змішаними ефектами")
                .syntax("depvar [indepvars] [if] [in] [, reml covariance(type) noconstant level(#)]");
        def("mi", stats, "Multiple imputation", "Множинне заповнення пропусків")
                .syntax("impute chained varlist [, add(#) rseed(#) burnin(#) knn(#) replace]",
                        "impute pmm varname [varlist] [, add(#) rseed(#) knn(#) replace]",
                        "impute regress varname [varlist] [, add(#) rseed(#) replace]",
                        "impute logit varname [varlist] [, add(#) rseed(#) replace]",
                        "estimate", "describe", "extract # [, clear]", "unset");
        def("power", stats, "Sample size and power", "Обсяг вибірки й потужність")
                .syntax("twomeans # # [, options]", "onemean # # [, options]", "pairedmeans # # [, options]",
                        "twoproportions # # [, options]", "oneproportion # # [, options]",
                        "onecorrelation # # [, options]", "oneway [numlist] [, options]", "logrank # # [, options]")
                .options("n(numlist)", "power(numlist)", "sd(#)", "alpha(numlist)", "graph", "onesided", "n1(#)",
                        "n2(#)", "nratio(#)", "sd1(#)", "sd2(#)", "sddiff(#)", "corr(#)", "varerror(#)",
                        "ngroups(#)", "f(#)", "title(\"text\")");
        def("ciwidth", stats, "Sample for a wanted precision", "Вибірка для бажаної точності")
                .syntax("oneproportion [#] , width(numlist) [n(numlist) population(#) level(#) graph]",
                        "onemean , width(numlist) [n(numlist) sd(#) level(#) graph]");
        def("misstable", stats, "Missing values", "Пропущені значення")
                .syntax("summarize [varlist] [if] [in] [, all]", "patterns [varlist] [if] [in] [, frequency]",
                        "graph [varlist] [if] [in] [, title(\"text\")]");
        def("roctab", stats, "ROC curve of a marker", "ROC-крива показника")
                .syntax("outcome score [if] [in] [, graph detail level(#) title(\"text\")]");
        def("roccomp", stats, "Compare ROC curves", "Порівняння ROC-кривих")
                .syntax("outcome varlist [if] [in] [, graph level(#) title(\"text\")]");
        def("lroc", graph, "ROC curve of the last model", "ROC-крива останньої моделі")
                .syntax("[, nograph detail level(#) title(\"text\")]");
        def("lsens", graph, "Sensitivity and specificity by cutoff", "Чутливість і специфічність за порогом")
                .syntax("[, title(\"text\")]");
        def("stset", stats, "Declare survival data", "Оголосити дані про виживаність")
                .syntax("timevar [if] [in], failure(eventvar) [id(varname)]", "[, clear]");
        def("sts", stats, "Survival curves", "Криві виживаності")
                .syntax("graph [if] [in] [, by(groupvar) ci risktable failure level(#) title(\"text\")]",
                        "list [if] [in] [, by(groupvar) at(numlist) level(#)]",
                        "test groupvar [if] [in] [, wilcoxon]");
        def("stsum", stats, "Survival times in brief", "Час до події стисло")
                .syntax("[if] [in] [, by(groupvar)]");
        def("stcox", models, "Cox proportional hazards model", "Модель пропорційних ризиків Кокса")
                .syntax("indepvars [if] [in] [, nohr efron level(#)]");
        def("demo", graph, "Statistics in pictures", "Статистика в картинках")
                .syntax("ci [varname] [, n(#) reps(#) level(#) seed(#)]",
                        "size [varname] [, n(numlist) level(#) seed(#)]",
                        "clt [varname] [, n(numlist) reps(#) seed(#)]",
                        "lln [, p(#) n(#) seed(#)]",
                        "pvalue [, effect(#) n(#) reps(#) seed(#)]");

        // ---- reports ----
        def("putdocx", files, "Write a Word (.docx) report", "Створити звіт Word (.docx)")
                .syntax("begin",
                        "paragraph [, style(Title|Heading1|Heading2|Heading3)]",
                        "@text (\"text\") [, bold italic underline]",
                        "table tablename = etable",
                        "table tablename = data(varlist)",
                        "save \"filename\" [, replace]",
                        "describe", "clear")
                .files("docx");

        // ---- session ----
        def("set", session, "Change a session setting", "Змінити налаштування сеансу")
                .syntax("seed #", "obs #", "graphlang {en|uk|auto}", "{more|varabbrev|rmsg} {on|off}", "linesize #", "type {float|double}");
        def("log", session, "Record the session in a log file", "Записувати сеанс у журнал")
                .syntax("using \"filename\" [, replace append smcl]", "{close|on|off}")
                .files("log", "smcl", "txt");
        def("cmdlog", session, "Record the typed commands in a file", "Записувати введені команди у файл")
                .syntax("using \"filename\" [, replace append]", "{close|on|off}")
                .files("log", "do", "txt");
        def("do", prog, "Run a do-file", "Виконати do-файл").syntax("\"filename\"").files("do");
        def("run", prog, "Run a do-file", "Запустити do-файл").syntax("\"filename\"").files("do");
        def("project", session, "Manage projects", "Керувати проєктами")
                .alias("proj").syntax("list", "create name", "switch project", "open project", "delete project");
        def("theme", session, "Switch the interface theme", "Змінити тему інтерфейсу")
                .alias("themes", "scheme").syntax("{dark|light|amoled|classic|system|list}");
        def("cls", session, "Clear the results console", "Очистити консоль результатів").alias("reset");
        def("shortcuts", session, "Keyboard and mouse shortcuts", "Гарячі клавіші та миша");
        def("welcome", session, "Open the welcome screen", "Відкрити стартовий екран").alias("home", "start");

        for (Def d : defs) build(d);
        defs.clear();

        // A help page added later still gets hints, read from the page alone; a page that
        // documents something other than a command (help vce) is offered as a topic.
        for (String topic : AdvancedHelp.topics()) {
            if (resolve(topic) != null) continue;
            HelpInfo help = HelpInfo.read(topic);
            if (help != null && !help.syntaxFor(topic).isEmpty()) {
                build(new Def(topic, Category.STATISTICS, null, null));
            } else {
                helpTopics.add(topic);
            }
        }
    }

    private void build(Def d) {
        HelpInfo help = HelpInfo.read(d.name);

        List<OptionSpec> options = new ArrayList<>();
        for (String spec : d.optionSpecs) {
            OptionSpec o = OptionSpec.parse(spec);
            if (o != null) options.add(o);
        }

        List<String> syntaxes = new ArrayList<>(d.syntaxes);
        if (syntaxes.isEmpty() && help != null) syntaxes.addAll(help.syntaxFor(d.name));
        if (syntaxes.isEmpty()) syntaxes.add("");

        // Options a help page documents but the table leaves out still deserve completion.
        if (help != null) {
            for (String line : help.syntaxFor(d.name)) {
                for (OptionSpec o : SignatureParser.parseOptions(line)) {
                    if (!SignatureParser.containsOption(options, o.name)) options.add(o);
                }
            }
        }
        for (int i = 0; i < options.size(); i++) options.set(i, document(d.name, options.get(i), help));

        List<Signature> variants = new ArrayList<>();
        for (String s : syntaxes) variants.add(withDocs(d.name, SignatureParser.parse(d.name, s, options), help));

        String en = d.en != null ? d.en : (help != null && help.title != null ? help.title : d.name);
        String uk = d.uk != null ? d.uk : AdvancedHelpUk.title(d.name);
        Command c = new Command(d.name, d.category, en, uk, d.aliasList, variants, options, d.exts,
                d.variantExts.isEmpty() ? Collections.<String, List<String>>emptyMap() : d.variantExts);
        commands.put(d.name, c);
        for (String a : d.aliasList) aliases.put(a.toLowerCase(Locale.ROOT), d.name);
    }

    /** Adds the help page's explanation of an option and its Ukrainian translation. */
    private static OptionSpec document(String command, OptionSpec o, HelpInfo help) {
        if (help != null && o.description == null) {
            String doc = help.optionDocs.get(o.name);
            if (doc != null) o = o.withDescription(doc);
        }
        if (o.descriptionUk == null) {
            String uk = OptionDocsUk.lookup(command, o.name);
            if (uk != null) o = o.withDescriptionUk(uk);
        }
        return o;
    }

    private static Signature withDocs(String command, Signature sig, HelpInfo help) {
        boolean changed = false;
        List<OptionSpec> opts = new ArrayList<>(sig.options);
        for (int i = 0; i < opts.size(); i++) {
            OptionSpec o = document(command, opts.get(i), help);
            if (o != opts.get(i)) {
                opts.set(i, o);
                changed = true;
            }
        }
        return changed ? new Signature(sig.command, sig.params, opts) : sig;
    }

    /** What a rendered help page says about syntax and options. */
    static final class HelpInfo {
        String title;
        /** Syntax lines keyed by the command they start with. */
        final Map<String, List<String>> syntax = new LinkedHashMap<>();
        final Map<String, String> optionDocs = new HashMap<>();

        List<String> syntaxFor(String command) {
            List<String> l = syntax.get(command);
            return l == null ? Collections.emptyList() : l;
        }

        static HelpInfo read(String command) {
            String page;
            try {
                page = AdvancedHelp.page(command);
            } catch (RuntimeException e) {
                return null;
            }
            if (page == null) return null;
            return parse(command, page);
        }

        static HelpInfo parse(String command, String page) {
            HelpInfo info = new HelpInfo();
            String section = "";
            for (String raw : page.split("\n")) {
                String line = raw.trim();
                if (line.isEmpty()) continue;
                if (!raw.startsWith(" ")) {
                    section = line;
                    continue;
                }
                switch (section) {
                    case "Title": {
                        int dash = line.indexOf(" - ");
                        info.title = dash >= 0 ? line.substring(dash + 3).trim() : line;
                        break;
                    }
                    case "Syntax": {
                        int sp = line.indexOf(' ');
                        String head = sp < 0 ? line : line.substring(0, sp);
                        if (head.endsWith(":")) head = head.substring(0, head.length() - 1);
                        if (!head.matches("[a-z][a-z0-9_]*")) break;
                        String tail = sp < 0 ? "" : line.substring(sp + 1).trim();
                        List<String> l = info.syntax.get(head);
                        if (l == null) {
                            l = new ArrayList<>();
                            info.syntax.put(head, l);
                        }
                        l.add(tail);
                        break;
                    }
                    case "Options": {
                        int end = 0;
                        int depth = 0;
                        while (end < line.length()) {
                            char ch = line.charAt(end);
                            if (ch == '(' || ch == '[') depth++;
                            else if (ch == ')' || ch == ']') depth--;
                            else if (Character.isWhitespace(ch) && depth == 0) break;
                            end++;
                        }
                        OptionSpec o = OptionSpec.parse(line.substring(0, end));
                        if (o != null && end < line.length()) {
                            info.optionDocs.put(o.name, line.substring(end).trim());
                        }
                        break;
                    }
                    default:
                        break;
                }
            }
            return info;
        }
    }
}
