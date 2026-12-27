package com.ccs.statisticstudio.help;

import com.ccs.statisticstudio.commands.AdvancedHelp;
import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.parser.CommandParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every help page, filed by category and searchable — the model behind the help browser,
 * the categorised {@code help} index in the console, and the console's tappable links.
 *
 * <p>Android-free on purpose: the category mapping, the search ranking and the "see also"
 * links are the parts worth testing, and they need no views to be tested.
 */
public final class HelpCatalog {

    /** Where each page is filed. Every page must appear here; the catalogue test checks. */
    private static final Map<String, HelpCategory> CATEGORY = new HashMap<>();
    /** Names a user may type that are spelled differently from the page name. */
    private static final Map<String, String> ALIASES = new HashMap<>();

    private static void file(HelpCategory c, String... names) {
        for (String n : names) CATEGORY.put(n, c);
    }

    static {
        file(HelpCategory.DATA, "generate", "replace", "egen", "by", "drop", "keep", "sort",
                "gsort", "rename", "order", "recode", "destring", "tostring", "encode", "label",
                "format", "notes", "duplicates", "assert", "preserve", "merge", "append",
                "reshape", "collapse", "clear", "list", "browse");
        file(HelpCategory.DESCRIPTIVE, "describe", "summarize", "codebook", "inspect", "count",
                "tabulate", "correlate", "tabstat", "table", "pwcorr", "misstable", "mi");
        file(HelpCategory.TESTS, "ttest", "test", "oneway", "anova", "ranksum", "signrank",
                "kwallis", "spearman", "ktau", "ksmirnov", "swilk", "prtest", "sdtest",
                "bootstrap", "jackknife", "esize", "pwmean", "dunntest", "explain");
        file(HelpCategory.REGRESSION, "regress", "logit", "probit", "poisson", "nbreg", "tobit",
                "ologit", "oprobit", "mlogit", "ivregress", "areg", "qreg", "heckman", "cloglog",
                "zip", "zinb");
        file(HelpCategory.PANEL, "xtset", "xtreg", "xtdescribe", "hausman", "xtlogit",
                "xtprobit", "xtpoisson", "mixed");
        file(HelpCategory.TIME_SERIES, "tsset", "tsoperators", "dfuller", "pperron", "corrgram",
                "ac", "pac", "arima", "var", "irf", "tsappend", "fcast");
        file(HelpCategory.GRAPHS, "scatter", "histogram", "line", "box", "twoway", "graph",
                "kdensity", "qnorm", "pnorm", "coefplot", "marginsplot", "rvfplot");
        file(HelpCategory.PATTERNS, "dtree", "svm", "regionplot", "cluster", "pca", "screeplot",
                "scoreplot", "biplot");
        file(HelpCategory.STUDIES, "power", "ciwidth", "demo", "roctab", "roccomp", "lroc", "lsens",
                "stset", "sts", "stsum", "stcox");
        file(HelpCategory.POSTESTIMATION, "predict", "margins", "lincom", "nlcom", "estat",
                "estimates", "esttab", "vce");
        file(HelpCategory.PROGRAMMING, "local", "global", "foreach", "forvalues", "while",
                "quietly", "confirm", "program", "matrix", "tempfile", "set", "return", "display", "log",
                "do", "help", "project", "theme");
        file(HelpCategory.IMPORT_EXPORT, "sysuse", "use", "save", "import", "export", "cd",
                "putdocx");

        String[][] aliases = {
                {"bysort", "by"}, {"restore", "preserve"}, {"tempvar", "tempfile"},
                {"cmdlog", "log"}, {"ereturn", "return"}, {"outreg2", "esttab"},
                {"capture", "quietly"}, {"noisily", "quietly"},
                {"pwd", "cd"}, {"dir", "cd"}, {"ls", "cd"}, {"run", "do"}, {"lfit", "twoway"},
                {"qfit", "twoway"}, {"lfitci", "twoway"}, {"qfitci", "twoway"},
                {"tsvarlist", "tsoperators"}, {"l.", "tsoperators"}, {"d.", "tsoperators"},
                {"edit", "browse"}, {"shortcuts", "help"}, {"mfx", "margins"},
                {"xtdes", "xtdescribe"}, {"est", "estimates"}, {"forval", "forvalues"},
                {"qui", "quietly"}, {"cap", "quietly"}};
        for (String[] a : aliases) ALIASES.put(a[0], a[1]);
    }

    /**
     * Words that are page names but far more often plain English in a description, so
     * they do not count as a reference to that page when building "see also".
     */
    private static final Set<String> COMMON_WORDS = new HashSet<>(Arrays.asList(
            "by", "set", "count", "format", "log", "line", "box", "list", "label", "display",
            "return", "test", "use", "save", "drop", "keep", "sort", "clear", "do", "graph",
            "local", "global", "order", "replace", "help", "project", "theme", "notes", "matrix",
            "while", "merge", "append", "describe", "generate", "estimates", "assert", "import",
            "export", "rename", "browse", "summarize", "inspect", "cd", "power", "explain", "demo"));

    /** The everyday commands, nudged ahead of specialised ones that match a query as well. */
    private static final Set<String> ESSENTIAL = new HashSet<>(Arrays.asList(
            "regress", "summarize", "generate", "tabulate", "scatter", "ttest", "describe",
            "histogram", "correlate", "logit", "xtreg", "margins", "predict", "sysuse", "use",
            "import", "twoway", "list", "replace", "save"));

    private static final Pattern WORD = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private static final Map<String, HelpCatalog> CACHE = new HashMap<>();

    private final String language;
    private final Map<String, HelpTopic> topics = new LinkedHashMap<>();

    private HelpCatalog(String language) {
        this.language = language;
        boolean uk = "uk".equals(language);
        for (String name : AdvancedHelp.topics()) {
            AdvancedHelp.Page page = AdvancedHelp.get(name);
            if (page == null) continue;
            String title = page.getTitle();
            String description = page.getDescription();
            String[] options = page.getOptions();
            if (uk) {
                String[] o = AdvancedHelpUk.options(name, options);
                if (o != null) options = o;
                String t = AdvancedHelpUk.title(name);
                String d = AdvancedHelpUk.description(name);
                if (t != null) title = t;
                if (d != null) description = d;
            }
            HelpCategory category = CATEGORY.get(name);
            if (category == null) category = HelpCategory.PROGRAMMING;
            topics.put(name, new HelpTopic(name, category, title, page.getTitle(),
                    page.getSyntax(), description, page.getDescription(),
                    options, page.getExamples()));
        }
    }

    /**
     * The catalogue for a language code such as {@code "uk"} or {@code "en"}. Anything but
     * Ukrainian gets the English text.
     */
    public static synchronized HelpCatalog get(String language) {
        String key = "uk".equalsIgnoreCase(language) ? "uk" : "en";
        HelpCatalog c = CACHE.get(key);
        if (c == null) {
            c = new HelpCatalog(key);
            CACHE.put(key, c);
        }
        return c;
    }

    public String getLanguage() {
        return language;
    }

    /** The category a page is explicitly filed under, or {@code null} for an unfiled page. */
    public static HelpCategory categoryOf(String name) {
        return CATEGORY.get(name);
    }

    /** Every page name the category map knows about. */
    static Set<String> filedNames() {
        return Collections.unmodifiableSet(CATEGORY.keySet());
    }

    /** True when the Ukrainian layer has text for {@code name}. */
    static boolean hasUkrainian(String name) {
        return AdvancedHelpUk.hasTranslation(name);
    }

    /**
     * The page name for what a user typed: the name itself, an alias such as
     * {@code bysort}, or an abbreviation such as {@code reg}. {@code null} when there is no
     * page.
     */
    public static String resolveName(String typed) {
        if (typed == null) return null;
        String t = typed.trim().toLowerCase(Locale.US);
        if (t.isEmpty()) return null;
        if (AdvancedHelp.get(t) != null) return t;
        String alias = ALIASES.get(t);
        if (alias != null && AdvancedHelp.get(alias) != null) return alias;
        String canonical = CommandParser.canonicalizeCommand(t);
        if (canonical != null) {
            canonical = canonical.toLowerCase(Locale.US);
            if (AdvancedHelp.get(canonical) != null) return canonical;
            alias = ALIASES.get(canonical);
            if (alias != null && AdvancedHelp.get(alias) != null) return alias;
        }
        return null;
    }

    /**
     * Words that run the command after them: {@code quietly regress ...}, {@code help xtreg}.
     * The word after one of these is in command position too.
     */
    private static final Set<String> PREFIX_COMMANDS = new HashSet<>(Arrays.asList(
            "quietly", "qui", "quiet", "quietl", "capture", "cap", "capt", "captu", "captur",
            "noisily", "noi", "nois", "noisi", "noisil", "help", "xi"));

    /**
     * Where commands start in one line, as {start, end} offsets of the command words: the
     * first word, the word after a prefix such as {@code quietly} or {@code help}, and the
     * first word after a {@code :} outside quotes and parentheses ({@code bysort g: cmd},
     * {@code bootstrap ...: cmd}). Every other word is an argument — a variable, an option,
     * a keyword such as {@code if} — whatever its spelling.
     */
    static List<int[]> commandSpans(String line) {
        List<int[]> spans = new ArrayList<>();
        addCommandChain(line, 0, spans);
        boolean inQuote = false;
        int depth = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') inQuote = !inQuote;
            else if (inQuote) continue;
            else if (c == '(') depth++;
            else if (c == ')') depth = Math.max(0, depth - 1);
            else if (c == ':' && depth == 0) addCommandChain(line, i + 1, spans);
        }
        return spans;
    }

    /** The command word starting at {@code from}, and those after any prefixes it carries. */
    private static void addCommandChain(String line, int from, List<int[]> spans) {
        int i = from;
        while (true) {
            while (i < line.length() && Character.isWhitespace(line.charAt(i))) i++;
            int start = i;
            while (i < line.length() && isWordChar(line.charAt(i))) i++;
            if (i == start) return;
            spans.add(new int[]{start, i});
            if (!PREFIX_COMMANDS.contains(line.substring(start, i).toLowerCase(Locale.US))) return;
        }
    }

    /** The line of {@code text} holding {@code offset}, as {start, end}. */
    private static int[] lineAround(String text, int offset) {
        int at = Math.max(0, Math.min(offset, text.length()));
        int lineStart = at == 0 ? 0 : text.lastIndexOf('\n', at - 1) + 1;
        int lineEnd = text.indexOf('\n', at);
        return new int[]{lineStart, lineEnd < 0 ? text.length() : lineEnd};
    }

    /**
     * The page for the word at {@code offset} when that word is a command in command
     * position, otherwise {@code null}. What a long press in the command line opens: a
     * variable or a qualifier ({@code if}, a variable called {@code d}) is left for the
     * ordinary long press, which selects it.
     */
    public static String commandAt(String text, int offset) {
        if (text == null || text.isEmpty()) return null;
        int[] line = lineAround(text, offset);
        String l = text.substring(line[0], line[1]);
        int rel = Math.max(0, Math.min(offset, text.length())) - line[0];
        for (int[] span : commandSpans(l)) {
            if (rel >= span[0] && rel <= span[1]) {
                return resolveName(l.substring(span[0], span[1]));
            }
        }
        return null;
    }

    /**
     * The page for the command at {@code offset} of {@code text}; on an argument, the page
     * of the command it belongs to; {@code null} when the line has no command with a page.
     * What Ctrl+Q in a command line or script opens.
     */
    public static String topicAt(String text, int offset) {
        if (text == null || text.isEmpty()) return null;
        String own = commandAt(text, offset);
        if (own != null) return own;
        int[] line = lineAround(text, offset);
        String l = text.substring(line[0], line[1]);
        int rel = Math.max(0, Math.min(offset, text.length())) - line[0];
        String governing = null;
        String first = null;
        for (int[] span : commandSpans(l)) {
            String name = resolveName(l.substring(span[0], span[1]));
            if (name == null) continue;
            if (first == null) first = name;
            if (span[0] <= rel) governing = name;
        }
        return governing != null ? governing : first;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    public List<HelpTopic> all() {
        return new ArrayList<>(topics.values());
    }

    public int size() {
        return topics.size();
    }

    /** The page for a name, alias or abbreviation, or {@code null}. */
    public HelpTopic find(String typed) {
        String name = resolveName(typed);
        return name != null ? topics.get(name) : null;
    }

    /** Pages of one category, alphabetically. */
    public List<HelpTopic> inCategory(HelpCategory category) {
        List<HelpTopic> out = new ArrayList<>();
        for (HelpTopic t : topics.values()) {
            if (t.getCategory() == category) out.add(t);
        }
        out.sort((a, b) -> a.getName().compareTo(b.getName()));
        return out;
    }

    /** The whole index: every non-empty category with its pages, in category order. */
    public Map<HelpCategory, List<HelpTopic>> index() {
        Map<HelpCategory, List<HelpTopic>> out = new EnumMap<>(HelpCategory.class);
        for (HelpCategory c : HelpCategory.values()) {
            List<HelpTopic> list = inCategory(c);
            if (!list.isEmpty()) out.put(c, list);
        }
        return out;
    }

    // =====================================================================
    // Search
    // =====================================================================

    /**
     * Pages matching every word of {@code query}, best first.
     *
     * <p>A match on the command name outranks one in the title, which outranks one in the
     * syntax, which outranks one buried in the description or an example. Both the
     * localised and the English text are searched, so a Ukrainian user can type either.
     */
    public List<HelpTopic> search(String query) {
        if (query == null || query.trim().isEmpty()) return all();
        String[] terms = query.trim().toLowerCase(Locale.ROOT).split("\\s+");
        String resolved = terms.length == 1 ? resolveName(terms[0]) : null;

        List<Object[]> scored = new ArrayList<>();
        for (HelpTopic t : topics.values()) {
            int total = 0;
            boolean all = true;
            for (String term : terms) {
                int s = score(t, term);
                if (s <= 0) {
                    all = false;
                    break;
                }
                total += s;
            }
            if (t.getName().equals(resolved)) {
                total += 2000;
                all = true;
            }
            // Among equally good matches, the commands people reach for first lead.
            if (all && ESSENTIAL.contains(t.getName())) total += 30;
            if (all) scored.add(new Object[]{t, total});
        }
        scored.sort((a, b) -> {
            int c = Integer.compare((Integer) b[1], (Integer) a[1]);
            if (c != 0) return c;
            // A short title is a closer match than a long one containing the same word.
            HelpTopic ta = (HelpTopic) a[0];
            HelpTopic tb = (HelpTopic) b[0];
            c = Integer.compare(ta.getTitle().length(), tb.getTitle().length());
            if (c != 0) return c;
            return ta.getName().compareTo(tb.getName());
        });
        List<HelpTopic> out = new ArrayList<>();
        for (Object[] o : scored) out.add((HelpTopic) o[0]);
        return out;
    }

    /** Relevance of one search term to one page; zero when the page does not match. */
    static int score(HelpTopic t, String term) {
        String name = t.getName();
        if (name.equals(term)) return 1000;
        int s = 0;
        if (name.startsWith(term)) s = Math.max(s, 800 - (name.length() - term.length()));
        else if (name.contains(term)) s = Math.max(s, 400);

        String title = t.getTitle().toLowerCase(Locale.ROOT);
        String titleEn = t.getEnglishTitle().toLowerCase(Locale.ROOT);
        if (startsWord(title, term) || startsWord(titleEn, term)) s = Math.max(s, 500);
        else if (title.contains(term) || titleEn.contains(term)) s = Math.max(s, 300);

        if (s == 0 && t.getSyntax().toLowerCase(Locale.ROOT).contains(term)) s = 150;

        String desc = t.getDescription().toLowerCase(Locale.ROOT);
        String descEn = t.getEnglishDescription().toLowerCase(Locale.ROOT);
        if (s == 0 && (desc.contains(term) || descEn.contains(term))) {
            s = (startsWord(desc, term) || startsWord(descEn, term)) ? 120 : 100;
        }
        if (s == 0) {
            for (HelpTopic.Option o : t.getOptions()) {
                if (o.term.toLowerCase(Locale.ROOT).contains(term)
                        || o.text.toLowerCase(Locale.ROOT).contains(term)) {
                    s = 60;
                    break;
                }
            }
        }
        if (s == 0) {
            for (String ex : t.getExampleLines()) {
                if (ex.toLowerCase(Locale.ROOT).contains(term)) {
                    s = 40;
                    break;
                }
            }
        }
        return s;
    }

    /** True when {@code term} starts a word of {@code text}. */
    private static boolean startsWord(String text, String term) {
        int from = 0;
        while (true) {
            int i = text.indexOf(term, from);
            if (i < 0) return false;
            if (i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1))) return true;
            from = i + 1;
        }
    }

    // =====================================================================
    // See also
    // =====================================================================

    /**
     * Pages worth reading next: those the page names — the commands its examples run and
     * the command names its description mentions — then others from the same category.
     */
    public List<HelpTopic> related(HelpTopic topic, int max) {
        Set<String> names = new LinkedHashSet<>();
        for (String line : topic.getExampleLines()) {
            String first = firstWord(line);
            String resolved = resolveName(first);
            if (resolved != null) names.add(resolved);
        }
        Matcher m = WORD.matcher(topic.getEnglishDescription() + " " + topic.getSyntax());
        while (m.find()) {
            String w = m.group();
            if (COMMON_WORDS.contains(w) || !w.equals(w.toLowerCase(Locale.US))) continue;
            if (topics.containsKey(w)) names.add(w);
        }
        names.remove(topic.getName());

        List<HelpTopic> out = new ArrayList<>();
        for (String n : names) {
            if (out.size() >= max) break;
            HelpTopic t = topics.get(n);
            if (t != null) out.add(t);
        }
        for (HelpTopic t : inCategory(topic.getCategory())) {
            if (out.size() >= max) break;
            if (!t.getName().equals(topic.getName()) && !out.contains(t)) out.add(t);
        }
        return out;
    }

    private static String firstWord(String line) {
        String t = line.trim();
        int end = 0;
        while (end < t.length() && !Character.isWhitespace(t.charAt(end))
                && t.charAt(end) != ',' && t.charAt(end) != ':') {
            end++;
        }
        return t.substring(0, end);
    }

    // =====================================================================
    // Console rendering
    // =====================================================================

    /**
     * The categorised index the console prints for a bare {@code help}: one line per
     * category, every word after the colon a page name the console makes tappable.
     */
    public String renderConsoleIndex() {
        StringBuilder sb = new StringBuilder();
        sb.append("\nHelp topics by category (tap a name to open its page)\n");
        sb.append("-------------------------------------------------------------\n");
        for (Map.Entry<HelpCategory, List<HelpTopic>> e : index().entrySet()) {
            sb.append(String.format(Locale.US, "  %-26s:", e.getKey().englishLabel));
            int width = 29;
            for (HelpTopic t : e.getValue()) {
                if (width + t.getName().length() + 1 > 78) {
                    sb.append('\n').append(String.format(Locale.US, "  %-26s:", ""));
                    width = 29;
                }
                sb.append(' ').append(t.getName());
                width += t.getName().length() + 1;
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** The "See also" line appended to a page printed in the console. */
    public String renderConsoleSeeAlso(HelpTopic topic) {
        List<HelpTopic> rel = related(topic, 8);
        if (rel.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\nSee also:");
        for (HelpTopic t : rel) sb.append(' ').append(t.getName());
        sb.append('\n');
        return sb.toString();
    }
}
