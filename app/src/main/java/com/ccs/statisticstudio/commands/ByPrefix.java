package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.CommandParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The {@code by} and {@code bysort} prefixes.
 *
 * <p>Stata splits byable commands into two kinds, and the difference is not cosmetic:
 *
 * <ul>
 *   <li><b>Repeated</b> commands — {@code summarize}, {@code regress}, {@code tabulate} —
 *       run once per group and print a header before each run.</li>
 *   <li><b>Single-call</b> commands — {@code generate}, {@code replace}, {@code egen} —
 *       run once over the whole dataset with {@code _n} and {@code _N} redefined to be
 *       group-relative. That is what makes {@code by id: gen t = _n} number the
 *       observations inside each panel instead of numbering the dataset.</li>
 * </ul>
 *
 * <p>Treating the second kind like the first would silently produce wrong data, so the
 * distinction is encoded here rather than left to each handler.
 */
public final class ByPrefix {

    /** Commands that see the whole dataset once, with group-relative {@code _n}/{@code _N}. */
    private static final Set<String> SINGLE_CALL = new HashSet<>(Arrays.asList(
            "generate", "replace", "egen", "sort", "gsort"));

    private ByPrefix() {
    }

    /** A {@code by ... :} prefix split from the command it applies to. */
    public static class Parsed {
        public final List<String> byVars;
        /** Extra keys used only for ordering inside a group, from {@code bysort a (b):}. */
        public final List<String> sortVars;
        public final boolean sortFirst;
        public final String body;

        Parsed(List<String> byVars, List<String> sortVars, boolean sortFirst, String body) {
            this.byVars = byVars;
            this.sortVars = sortVars;
            this.sortFirst = sortFirst;
            this.body = body;
        }
    }

    /**
     * Splits a {@code by}/{@code bysort} prefix off {@code line}.
     *
     * @return the parsed prefix, or {@code null} when {@code line} carries none
     */
    public static Parsed parse(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.startsWith(".")) trimmed = trimmed.substring(1).trim();

        int space = trimmed.indexOf(' ');
        if (space < 0) return null;
        String head = trimmed.substring(0, space).toLowerCase(Locale.US);
        boolean sortFirst;
        if (head.equals("by")) {
            sortFirst = false;
        } else if (head.equals("bysort") || head.equals("bys")) {
            sortFirst = true;
        } else {
            return null;
        }

        int colon = findColon(trimmed);
        if (colon < 0) return null;

        String spec = trimmed.substring(space + 1, colon).trim();
        String body = trimmed.substring(colon + 1).trim();
        if (spec.isEmpty() || body.isEmpty()) return null;

        // "bysort id (year):" orders within the group by year without grouping on it.
        List<String> byVars = new ArrayList<>();
        List<String> sortVars = new ArrayList<>();
        int paren = spec.indexOf('(');
        if (paren >= 0 && spec.endsWith(")")) {
            byVars.addAll(splitNames(spec.substring(0, paren)));
            sortVars.addAll(splitNames(spec.substring(paren + 1, spec.length() - 1)));
        } else {
            byVars.addAll(splitNames(spec));
        }
        if (byVars.isEmpty()) return null;
        return new Parsed(byVars, sortVars, sortFirst, body);
    }

    /** Finds the {@code :} that ends the prefix, ignoring any inside parentheses or quotes. */
    private static int findColon(String s) {
        int depth = 0;
        boolean inQuotes = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (!inQuotes) {
                if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == ':' && depth == 0) return i;
            }
        }
        return -1;
    }

    private static List<String> splitNames(String s) {
        List<String> out = new ArrayList<>();
        for (String t : s.trim().split("\\s+")) {
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /**
     * Runs {@code parsed.body} under the prefix.
     *
     * <p>{@code runner} is the dispatcher entry point, injected rather than called
     * directly so that this class stays independent of the command table.
     */
    public static void run(Parsed parsed, ExecutionContext context, Runner runner) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            context.error("no dataset loaded\nr(111);");
            return;
        }

        List<String> allKeys = new ArrayList<>(parsed.byVars);
        allKeys.addAll(parsed.sortVars);
        CommandSupport.requireVars(df, allKeys);

        if (parsed.sortFirst) {
            df.sortBy(allKeys, new boolean[allKeys.size()]);
            context.setActiveDataFrame(df);
        } else if (!isSortedBy(df, parsed.byVars)) {
            context.error("not sorted\nr(5);");
            return;
        }

        int[] groups = CommandSupport.groupIds(df, parsed.byVars, null);
        int nGroups = CommandSupport.groupCount(groups);
        if (nGroups == 0) {
            context.error("no observations\nr(2000);");
            return;
        }

        String bodyCommand = firstWord(parsed.body);
        boolean singleCall = SINGLE_CALL.contains(CommandParser.canonicalizeCommand(bodyCommand));

        boolean[] savedRestriction = context.getByRestriction();
        ExpressionEvaluator.ObsContext savedObs = context.getObsContext();
        try {
            if (singleCall) {
                context.setObsContext(buildObsContext(groups, nGroups));
                runner.run(parsed.body, context);
            } else {
                runRepeated(parsed, context, runner, df, groups, nGroups);
            }
        } finally {
            context.setByRestriction(savedRestriction);
            context.setObsContext(savedObs);
        }
    }

    private static void runRepeated(Parsed parsed, ExecutionContext context, Runner runner,
                                    DataFrame df, int[] groups, int nGroups) {
        int n = df.getRowCount();
        for (int g = 0; g < nGroups; g++) {
            context.getInterrupt().check();
            boolean[] mask = new boolean[n];
            int first = -1;
            for (int i = 0; i < n; i++) {
                if (groups[i] == g) {
                    mask[i] = true;
                    if (first < 0) first = i;
                }
            }
            if (first < 0) continue;

            context.setByRestriction(mask);
            // Group-relative _n/_N still apply, so `by foreign: list in 1' works.
            context.setObsContext(buildGroupObsContext(groups, g, mask));
            context.log("");
            context.log(groupHeader(df, parsed.byVars, first));
            context.log("");
            runner.run(parsed.body, context);
        }
    }

    /** Renders {@code -> foreign = Domestic}, the separator Stata prints between groups. */
    private static String groupHeader(DataFrame df, List<String> byVars, int row) {
        StringBuilder sb = new StringBuilder("-> ");
        for (int i = 0; i < byVars.size(); i++) {
            if (i > 0) sb.append(", ");
            Series s = df.getColumn(byVars.get(i));
            sb.append(byVars.get(i)).append(" = ")
              .append(s != null ? s.getString(row) : ".");
        }
        return sb.toString();
    }

    /** Numbers every observation inside its own group, for the single-call commands. */
    private static ExpressionEvaluator.ObsContext buildObsContext(int[] groups, int nGroups) {
        int n = groups.length;
        int[] within = new int[n];
        int[] sizes = new int[Math.max(nGroups, 1)];
        int[] seen = new int[Math.max(nGroups, 1)];
        for (int g : groups) {
            if (g >= 0) sizes[g]++;
        }
        for (int i = 0; i < n; i++) {
            int g = groups[i];
            within[i] = (g >= 0) ? ++seen[g] : 0;
        }
        // Rows of each group in dataset order, so a subscript can be resolved back to an
        // absolute observation.
        int[][] rowsByGroup = new int[Math.max(nGroups, 1)][];
        for (int g = 0; g < nGroups; g++) rowsByGroup[g] = new int[sizes[g]];
        int[] cursor = new int[Math.max(nGroups, 1)];
        for (int i = 0; i < n; i++) {
            int g = groups[i];
            if (g >= 0) rowsByGroup[g][cursor[g]++] = i;
        }

        final int[] total = sizes;
        final int[] pos = within;
        final int[] gid = groups;
        final int[][] members = rowsByGroup;
        return new ExpressionEvaluator.ObsContext() {
            @Override
            public int obsNumber(int row) {
                return (row >= 0 && row < pos.length) ? pos[row] : 0;
            }

            @Override
            public int obsTotal(int row) {
                if (row < 0 || row >= gid.length) return 0;
                int g = gid[row];
                return (g >= 0) ? total[g] : 0;
            }

            @Override
            public int resolveSubscript(int row, int position) {
                if (row < 0 || row >= gid.length) return -1;
                int g = gid[row];
                if (g < 0 || position < 1 || position > members[g].length) return -1;
                return members[g][position - 1];
            }
        };
    }

    /** The same numbering, but reported for one group only. */
    private static ExpressionEvaluator.ObsContext buildGroupObsContext(int[] groups, int group, boolean[] mask) {
        int n = groups.length;
        int[] pos = new int[n];
        int count = 0;
        for (int i = 0; i < n; i++) {
            if (mask[i]) pos[i] = ++count;
        }
        int[] members = new int[count];
        int cursor = 0;
        for (int i = 0; i < n; i++) {
            if (mask[i]) members[cursor++] = i;
        }

        final int size = count;
        final int[] position = pos;
        final int[] rows = members;
        return new ExpressionEvaluator.ObsContext() {
            @Override
            public int obsNumber(int row) {
                return (row >= 0 && row < position.length) ? position[row] : 0;
            }

            @Override
            public int obsTotal(int row) {
                return size;
            }

            @Override
            public int resolveSubscript(int row, int position) {
                if (position < 1 || position > rows.length) return -1;
                return rows[position - 1];
            }
        };
    }

    /** True when the dataset is already in ascending order of {@code keys}. */
    public static boolean isSortedBy(DataFrame df, List<String> keys) {
        List<Series> cols = new ArrayList<>();
        for (String k : keys) {
            Series s = df.getColumn(k);
            if (s == null) return false;
            cols.add(s);
        }
        for (int i = 1; i < df.getRowCount(); i++) {
            for (Series s : cols) {
                int cmp = compare(s, i - 1, i);
                if (cmp > 0) return false;
                if (cmp < 0) break;
            }
        }
        return true;
    }

    private static int compare(Series s, int i1, int i2) {
        if (s.isNumeric()) {
            double a = s.getDouble(i1);
            double b = s.getDouble(i2);
            boolean ma = Double.isNaN(a);
            boolean mb = Double.isNaN(b);
            if (ma && mb) return 0;
            if (ma) return 1;
            if (mb) return -1;
            return Double.compare(a, b);
        }
        return s.getString(i1).compareTo(s.getString(i2));
    }

    private static String firstWord(String s) {
        String t = s.trim();
        int space = t.indexOf(' ');
        return (space < 0) ? t.toLowerCase(Locale.US) : t.substring(0, space).toLowerCase(Locale.US);
    }

    /** How {@link #run} re-enters the dispatcher for the prefixed command. */
    public interface Runner {
        void run(String line, ExecutionContext context);
    }

    /** Convenience for callers that only have one variable to group on. */
    public static List<String> single(String var) {
        return Collections.singletonList(var);
    }
}
