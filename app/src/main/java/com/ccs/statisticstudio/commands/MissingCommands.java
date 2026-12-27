package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.general;
import static com.ccs.statisticstudio.commands.CommandTools.paragraph;
import static com.ccs.statisticstudio.commands.CommandTools.table;

import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.graph.StudyPainters;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** {@code misstable}: where values are missing, and whether they are missing together. */
public final class MissingCommands {

    private static final String MAP_TITLE = "Missing values";
    private static final String MAP_SUBTITLE = "rows are patterns, filled cells are missing";
    private static final int MAX_MAP_VARIABLES = 16;
    private static final int MAX_MAP_PATTERNS = 14;
    private static final int MAX_LISTED = 25;

    private MissingCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "misstable":
                handleMisstable(cmd, context);
                return true;
            default:
                return false;
        }
    }

    private static void handleMisstable(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        List<String> tokens = new ArrayList<>(cmd.getVarList());
        String sub = tokens.isEmpty() ? "summarize" : tokens.remove(0).toLowerCase(Locale.ROOT);
        List<String> vars = tokens.isEmpty() ? df.getColumnNames() : CommandSupport.expandVarList(tokens, df);
        CommandSupport.requireVars(df, vars);
        Missing m = new Missing(df, vars);
        if (isShort(sub, "summarize", 3)) summarize(cmd, context, df, m);
        else if (isShort(sub, "patterns", 3)) patterns(cmd, context, m);
        else if (isShort(sub, "graph", 2)) graph(cmd, context, m);
        else {
            throw new IllegalArgumentException("syntax: misstable summarize|patterns|graph [varlist] [if] [in]\nr(198);");
        }
    }

    private static boolean isShort(String word, String full, int least) {
        return word.length() >= least && full.startsWith(word);
    }

    /** Which values are missing, and the variables that have any, fullest first. */
    private static final class Missing {
        final List<String> all;
        final List<String> incomplete = new ArrayList<>();
        final List<boolean[]> flags = new ArrayList<>();
        final List<Integer> counts = new ArrayList<>();
        final int n;
        int complete;

        Missing(DataFrame df, List<String> vars) {
            all = vars;
            n = df.getRowCount();
            boolean[] any = new boolean[n];
            Map<String, boolean[]> found = new LinkedHashMap<>();
            Map<String, Integer> count = new LinkedHashMap<>();
            for (String name : vars) {
                boolean[] missing = flags(df.getColumn(name));
                int c = 0;
                for (int i = 0; i < n; i++) {
                    if (!missing[i]) continue;
                    c++;
                    any[i] = true;
                }
                if (c == 0) continue;
                found.put(name, missing);
                count.put(name, c);
            }
            for (boolean a : any) if (!a) complete++;
            List<String> order = new ArrayList<>(found.keySet());
            order.sort((a, b) -> count.get(a) - count.get(b));
            for (String name : order) {
                incomplete.add(name);
                flags.add(found.get(name));
                counts.add(count.get(name));
            }
        }

        /** Patterns of the first {@code vars} incomplete variables with their counts, commonest first. */
        List<Map.Entry<String, Integer>> patterns(int vars) {
            Map<String, Integer> out = new LinkedHashMap<>();
            char[] key = new char[vars];
            for (int i = 0; i < n; i++) {
                for (int v = 0; v < vars; v++) key[v] = flags.get(v)[i] ? '0' : '1';
                out.merge(new String(key), 1, Integer::sum);
            }
            List<Map.Entry<String, Integer>> list = new ArrayList<>(out.entrySet());
            list.sort((a, b) -> b.getValue() - a.getValue());
            return list;
        }
    }

    private static boolean[] flags(Series s) {
        boolean[] out = new boolean[s.size()];
        for (int i = 0; i < out.length; i++) {
            if (s.isNumeric()) out[i] = StatMissingValue.isMissing(s.getDouble(i));
            else out[i] = s.getString(i) == null || s.getString(i).trim().isEmpty();
        }
        return out;
    }

    private static void summarize(ParsedCommand cmd, ExecutionContext context, DataFrame df, Missing m) {
        List<String> shown = cmd.hasOption("all") ? m.all : m.incomplete;
        StringBuilder sb = new StringBuilder("\n");
        if (shown.isEmpty()) {
            sb.append("(no missing values)\n");
        } else {
            List<String[]> rows = new ArrayList<>();
            // The most incomplete variable first.
            List<String> order = new ArrayList<>(shown);
            if (!cmd.hasOption("all")) java.util.Collections.reverse(order);
            for (String name : order) {
                Series s = df.getColumn(name);
                boolean[] missing = flags(s);
                int c = 0;
                Set<Object> distinct = new HashSet<>();
                double min = Double.POSITIVE_INFINITY;
                double max = Double.NEGATIVE_INFINITY;
                for (int i = 0; i < missing.length; i++) {
                    if (missing[i]) {
                        c++;
                        continue;
                    }
                    if (!s.isNumeric()) {
                        distinct.add(s.getString(i));
                        continue;
                    }
                    double v = s.getDouble(i);
                    distinct.add(v);
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                }
                boolean range = min <= max;
                rows.add(new String[]{CommandTools.clip(name, 16), String.valueOf(c),
                        String.format(Locale.US, "%.1f", 100.0 * c / m.n), String.valueOf(m.n - c),
                        String.valueOf(distinct.size()), range ? general(min) : "", range ? general(max) : ""});
            }
            sb.append(table(Arrays.asList("Variable", "Missing", "Percent", "Obs", "Unique", "Min", "Max"), rows, true));
        }
        sb.append('\n').append(paragraph(context, String.format(Locale.US,
                "Observations: %d, complete in every listed variable: %d (%.1f%%)",
                m.n, m.complete, 100.0 * m.complete / m.n)));
        if (m.complete < m.n) {
            sb.append(paragraph(context, "A model that uses all these variables would drop the other "
                    + (m.n - m.complete) + "."));
        }
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", m.n);
        ret.setR("N_complete", m.complete);
        ret.setR("K_incomplete", m.incomplete.size());
        Finding f = new Finding(Finding.Kind.MISSING, cmd.getRawCommand()).with("n", m.n).with("complete", m.complete)
                .with("variables", m.incomplete.size());
        if (!m.incomplete.isEmpty()) {
            int last = m.incomplete.size() - 1;
            f.with("worst", m.incomplete.get(last)).with("worstShare", (double) m.counts.get(last) / m.n);
        }
        Explain.remember(context, f);
    }

    private static void patterns(ParsedCommand cmd, ExecutionContext context, Missing m) {
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", m.n);
        ret.setR("N_complete", m.complete);
        if (m.incomplete.isEmpty()) {
            context.log("\n(no missing values)\n");
            return;
        }
        int k = m.incomplete.size();
        List<Map.Entry<String, Integer>> patterns = m.patterns(k);
        boolean freq = cmd.hasOption("frequency") || cmd.hasOption("freq");
        StringBuilder sb = new StringBuilder("\nMissing-value patterns\n  (1 means the value is present)\n\n");
        List<String> head = new ArrayList<>();
        head.add(freq ? "Frequency" : "Percent");
        for (int v = 1; v <= k; v++) head.add(String.valueOf(v));
        List<String[]> rows = new ArrayList<>();
        int rest = 0;
        for (Map.Entry<String, Integer> e : patterns) {
            if (rows.size() == MAX_LISTED) {
                rest += e.getValue();
                continue;
            }
            String[] row = new String[k + 1];
            row[0] = freq ? String.valueOf(e.getValue()) : percent(e.getValue(), m.n);
            for (int v = 0; v < k; v++) row[v + 1] = String.valueOf(e.getKey().charAt(v));
            rows.add(row);
        }
        sb.append(table(head, rows, false));
        if (rest > 0) {
            sb.append(String.format(Locale.US, "Other %d patterns: %s%n", patterns.size() - rows.size(),
                    freq ? String.valueOf(rest) : percent(rest, m.n)));
        }
        sb.append("\nVariables are ");
        for (int v = 0; v < k; v++) sb.append(v > 0 ? "  " : "").append('(').append(v + 1).append(") ")
                .append(m.incomplete.get(v));
        context.log(sb.append('\n').toString());
        ret.setR("N_patterns", patterns.size());
    }

    private static String percent(int part, int whole) {
        double v = 100.0 * part / whole;
        return v < 1 ? "<1%" : String.format(Locale.US, "%.0f%%", v);
    }

    private static void graph(ParsedCommand cmd, ExecutionContext context, Missing m) {
        if (m.incomplete.isEmpty()) {
            context.log("(no missing values, so there is nothing to draw)");
            return;
        }
        // The emptiest variables matter most when there is no room for all.
        int k = Math.min(MAX_MAP_VARIABLES, m.incomplete.size());
        int skip = m.incomplete.size() - k;
        for (int i = 0; i < skip; i++) {
            m.incomplete.remove(0);
            m.flags.remove(0);
            m.counts.remove(0);
        }
        List<Map.Entry<String, Integer>> patterns = m.patterns(k);
        int shown = Math.min(MAX_MAP_PATTERNS, patterns.size());
        double[] missing = new double[k];
        for (int v = 0; v < k; v++) missing[v] = (double) m.counts.get(v) / m.n;
        boolean[][] cells = new boolean[shown][k];
        double[] shares = new double[shown];
        int covered = 0;
        for (int r = 0; r < shown; r++) {
            for (int v = 0; v < k; v++) cells[r][v] = patterns.get(r).getKey().charAt(v) == '0';
            shares[r] = (double) patterns.get(r).getValue() / m.n;
            covered += patterns.get(r).getValue();
        }
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(MAP_TITLE)).setSubtitle(GraphText.of(MAP_SUBTITLE));
        if (skip > 0 || covered < m.n) {
            spec.setNote((skip > 0 ? GraphText.format("The %d least complete variables.", k) + " " : "")
                    + (covered < m.n ? GraphText.format("Rarer patterns, %.1f%% of observations, not shown.",
                    100.0 * (m.n - covered) / m.n) : ""));
        }
        spec.setPainter(new StudyPainters.MissingMap(m.incomplete.toArray(new String[0]), missing, cells, shares));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }
}
