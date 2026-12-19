package com.ccs.statisticstudio.ui.autocomplete;

import com.ccs.statisticstudio.commands.AdvancedHelp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Pure-Java suggestion logic shared by the console input and the do-file editor.
 *
 * <p>The token under the cursor is completed against command names when it is the first
 * word of a line (after an optional {@code by ...:}, {@code quietly}, {@code capture} or
 * similar prefix), and against the current dataset's variable names everywhere else.
 * Kept free of Android types so it can be unit tested.
 */
public final class AutocompleteEngine {

    /** Commands the dispatcher handles (the first word of a command line). */
    private static final List<String> BUILTIN_COMMANDS = Arrays.asList(
            "anova", "append", "areg", "assert", "box", "browse", "by", "bysort", "capture",
            "cd", "clear", "cls", "cmdlog", "codebook", "collapse", "correlate", "count",
            "describe", "destring", "dir", "display", "do", "drop", "duplicates", "egen",
            "encode", "ereturn", "estat", "estimates", "esttab", "export", "foreach",
            "format", "forvalues", "generate", "global", "graph", "gsort", "hausman", "help",
            "histogram", "if", "import", "inspect", "ivregress", "keep", "label", "lincom",
            "line", "list", "local", "log", "logit", "margins", "matrix", "merge", "mkdir",
            "mlogit", "nbreg", "nlcom", "noisily", "notes", "ologit", "oneway", "oprobit",
            "order", "outreg2", "poisson", "predict", "preserve", "probit", "program",
            "project", "pwd", "quietly", "recode", "regress", "rename", "replace", "reshape",
            "restore", "return", "run", "save", "scatter", "set", "shortcuts", "sort",
            "summarize", "sysuse", "tabulate", "tempfile", "tempvar", "test", "theme",
            "tobit", "tostring", "tsappend", "tsset", "ttest", "twoway", "use", "vif", "welcome",
            "while", "xtdescribe", "xtreg", "xtset",
            // Short aliases handled by the roadmap command groups.
            "fcast", "bs", "gr", "jk", "jknife", "kdens", "tw");

    /** Words after which the next word is still a command name. */
    private static final List<String> PREFIX_WORDS = Arrays.asList(
            "quietly", "qui", "capture", "cap", "noisily", "noi");

    private static final TreeSet<String> EXTRA = new TreeSet<>();

    private AutocompleteEngine() {
    }

    /** Lets later feature groups add command names without touching this list. */
    public static synchronized void registerCommands(Collection<String> names) {
        for (String n : names) {
            if (n != null && !n.trim().isEmpty()) EXTRA.add(n.trim().toLowerCase(Locale.ROOT));
        }
    }

    /** Every known command name, sorted and de-duplicated. */
    public static synchronized List<String> allCommands() {
        TreeSet<String> all = new TreeSet<>(BUILTIN_COMMANDS);
        all.addAll(AdvancedHelp.topics());
        all.addAll(EXTRA);
        return new ArrayList<>(all);
    }

    /** The result of a completion query. */
    public static final class Result {
        /** Start (inclusive) and end (exclusive) of the token the suggestions replace. */
        public final int start;
        public final int end;
        public final String prefix;
        public final boolean commandPosition;
        public final List<String> suggestions;

        Result(int start, int end, String prefix, boolean commandPosition, List<String> suggestions) {
            this.start = start;
            this.end = end;
            this.prefix = prefix;
            this.commandPosition = commandPosition;
            this.suggestions = suggestions;
        }

        /** Text with the token replaced by {@code choice} plus a trailing space. */
        public String apply(String text, String choice) {
            String after = text.substring(end);
            String sep = (after.startsWith(" ") || choice.endsWith(".")) ? "" : " ";
            return text.substring(0, start) + choice + sep + after;
        }

        /** Cursor position after {@link #apply}. */
        public int cursorAfter(String text, String choice) {
            String after = text.substring(end);
            int sep = (after.startsWith(" ") || choice.endsWith(".")) ? (after.startsWith(" ") ? 1 : 0) : 1;
            return start + choice.length() + sep;
        }
    }

    private static boolean isTokenChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    /**
     * Suggestions for the token ending at {@code cursor}.
     *
     * @param minPrefix minimum typed characters before suggesting (popup uses 1)
     * @param limit     maximum number of suggestions
     */
    public static Result complete(String text, int cursor, Collection<String> variables,
                                  int minPrefix, int limit) {
        if (text == null) text = "";
        if (cursor < 0 || cursor > text.length()) cursor = text.length();
        int start = cursor;
        while (start > 0 && isTokenChar(text.charAt(start - 1))) start--;
        int end = cursor;
        while (end < text.length() && isTokenChar(text.charAt(end))) end++;
        String prefix = text.substring(start, cursor);

        // Isolate the current line, then strip a by-prefix (anything up to the last ':').
        int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        String before = text.substring(lineStart, start);
        int colon = before.lastIndexOf(':');
        if (colon >= 0) before = before.substring(colon + 1);
        String trimmed = before.trim();
        // Inside a comment or a string literal: nothing to suggest.
        String lineHead = text.substring(lineStart, start).trim();
        boolean inComment = lineHead.startsWith("*") || lineHead.startsWith("//")
                || text.substring(lineStart, start).contains("//");
        int quotes = 0;
        for (int i = lineStart; i < start; i++) if (text.charAt(i) == '"') quotes++;
        boolean commandPosition = trimmed.isEmpty();
        if (!commandPosition) {
            boolean allPrefixes = true;
            for (String w : trimmed.split("\\s+")) {
                if (!PREFIX_WORDS.contains(w.toLowerCase(Locale.ROOT))) {
                    allPrefixes = false;
                    break;
                }
            }
            commandPosition = allPrefixes;
        }
        // A token right after an operator like "L." is a variable, not a command.
        if (start > 0 && text.charAt(start - 1) == '.') commandPosition = false;

        if (inComment || quotes % 2 == 1 || prefix.length() < minPrefix) {
            return new Result(start, end, prefix, commandPosition, Collections.emptyList());
        }

        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        List<String> pool = new ArrayList<>();
        if (commandPosition) {
            pool.addAll(allCommands());
        } else if (variables != null) {
            pool.addAll(variables);
        }
        for (String cand : pool) {
            if (cand.toLowerCase(Locale.ROOT).startsWith(lower) && !cand.equals(prefix)) {
                if (!out.contains(cand)) out.add(cand);
                if (out.size() >= limit) break;
            }
        }
        return new Result(start, end, prefix, commandPosition, out);
    }
}
