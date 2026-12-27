package com.ccs.statisticstudio.ui.assistant;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Looks through freshly imported data for what usually has to be put right before an
 * analysis, and writes the commands that do it. Nothing is changed here: the person sees
 * each finding with its command and decides.
 */
public final class DataCheck {

    /** One finding with the command that answers it. */
    public static final class Issue {
        /** A sentence with places for {@link #args}. */
        public final int text;
        public final Object[] args;
        /** Commands, one per line. */
        public final String script;
        /** False when the commands only show something, true when they change the data. */
        public final boolean changes;
        /** Whether the fix is safe enough to be proposed switched on. */
        public final boolean sure;
        private final int order;

        private Issue(int order, int text, String script, boolean changes, boolean sure, Object... args) {
            this.order = order;
            this.text = text;
            this.script = script;
            this.changes = changes;
            this.sure = sure;
            this.args = args;
        }
    }

    /** Ways to write "no value" that are never a value themselves. */
    private static final Set<String> NOTHING = new HashSet<>(Arrays.asList("na", "n/a", "n.a.", "nan", "null",
            "#n/a", "-", "--", "?", "н/д", "нд", "немає даних"));
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern THOUSANDS = Pattern.compile("[-+]?\\d{1,3}(,\\d{3})+(\\.\\d+)?");
    private static final Pattern DAY_FIRST = Pattern.compile("(\\d{1,2})[./-](\\d{1,2})[./-]\\d{4}");
    private static final Pattern YEAR_FIRST = Pattern.compile("\\d{4}[./-]\\d{1,2}[./-]\\d{1,2}");
    private static final double[] CODES = {9, 99, 999, 9999, 99999};
    private static final int MOST_VARIABLES = 300;

    private final DataFrame df;
    private final int n;
    private final List<Issue> issues = new ArrayList<>();
    private final List<String> gaps = new ArrayList<>();
    private int worstGap;
    private String worst;

    private DataCheck(DataFrame df) {
        this.df = df;
        this.n = df.getRowCount();
    }

    /** Everything worth attention, in the order the fixes should run. */
    public static List<Issue> find(DataFrame df) {
        if (df == null || df.getRowCount() == 0) return new ArrayList<>();
        DataCheck c = new DataCheck(df);
        c.emptyRows();
        int seen = 0;
        for (Series s : df.getColumns()) {
            if (!NAME.matcher(s.getName()).matches() || ++seen > MOST_VARIABLES) continue;
            if (s.isNumeric()) c.numbers(s);
            else c.text(s);
        }
        c.duplicates();
        if (!c.gaps.isEmpty()) {
            c.add(90, R.string.check_missing, "misstable summarize", false, false, c.gaps.size(), c.worst, c.worstGap,
                    percent(c.worstGap, c.n));
        }
        c.issues.sort(Comparator.comparingInt(i -> i.order));
        return c.issues;
    }

    /** The commands of the chosen findings, ready to run in this order. */
    public static String script(List<Issue> chosen) {
        List<Issue> sorted = new ArrayList<>(chosen);
        sorted.sort(Comparator.comparingInt(i -> i.order));
        StringBuilder sb = new StringBuilder();
        for (Issue i : sorted) sb.append(sb.length() > 0 ? "\n" : "").append(i.script);
        return sb.toString();
    }

    private void add(int order, int text, String script, boolean changes, boolean sure, Object... args) {
        issues.add(new Issue(order, text, script, changes, sure, args));
    }

    private static String percent(int part, int whole) {
        double share = 100.0 * part / whole;
        return String.format(Locale.US, share < 10 ? "%.1f%%" : "%.0f%%", share);
    }

    private static String number(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v)
                : java.math.BigDecimal.valueOf(v).round(new java.math.MathContext(6)).stripTrailingZeros().toPlainString();
    }

    private static boolean blank(Series s, int i) {
        return s.isNumeric() ? Double.isNaN(s.getDouble(i)) : s.getString(i).trim().isEmpty();
    }

    // ------------------------------------------------------------------ whole rows

    private void emptyRows() {
        List<Series> columns = df.getColumns();
        if (columns.size() > 40) return;
        int empty = 0;
        for (int i = 0; i < n; i++) {
            boolean all = true;
            for (int c = 0; c < columns.size() && all; c++) all = blank(columns.get(c), i);
            if (all) empty++;
        }
        if (empty == 0 || empty == n) return;
        List<String> tests = new ArrayList<>();
        for (Series s : columns) {
            if (!NAME.matcher(s.getName()).matches()) return;
            tests.add("missing(" + s.getName() + ")");
        }
        add(0, R.string.check_empty_rows, "drop if " + String.join(" & ", tests), true, true, empty);
    }

    /** Counts what {@code duplicates drop} would remove: it leaves rows with gaps alone. */
    private void duplicates() {
        Set<List<Object>> seen = new HashSet<>();
        int repeated = 0;
        List<Series> columns = df.getColumns();
        for (int i = 0; i < n; i++) {
            List<Object> row = new ArrayList<>(columns.size());
            for (Series s : columns) {
                if (blank(s, i)) break;
                if (s.isNumeric()) row.add(s.getDouble(i));
                else row.add(s.getString(i));
            }
            if (row.size() == columns.size() && !seen.add(row)) repeated++;
        }
        if (repeated == 0) return;
        // With a few short columns equal rows are what one expects, not a mistake.
        add(80, R.string.check_duplicates, "duplicates drop", true, columns.size() >= 4 && repeated <= n / 5, repeated,
                percent(repeated, n));
    }

    private boolean gapsOf(Series s) {
        int missing = 0;
        for (int i = 0; i < n; i++) if (blank(s, i)) missing++;
        if (missing == n) {
            add(70, R.string.check_empty_variable, "drop " + s.getName(), true, df.getColumnCount() > 1, s.getName());
            return true;
        }
        if (missing > 0) {
            gaps.add(s.getName());
            if (missing > worstGap) {
                worstGap = missing;
                worst = s.getName();
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ numbers

    private void numbers(Series s) {
        if (gapsOf(s)) return;
        double[] v = new double[n];
        int m = 0;
        for (int i = 0; i < n; i++) if (!Double.isNaN(s.getDouble(i))) v[m++] = s.getDouble(i);
        v = Arrays.copyOf(v, m);
        Arrays.sort(v);
        String name = s.getName();
        if (v[0] == v[m - 1]) {
            if (m > 1) add(75, R.string.check_constant, "drop " + name, true, false, name, s.getString(firstFilled(s)));
            return;
        }
        double[] rest = codes(s, name, v);
        far(name, rest);
    }

    private int firstFilled(Series s) {
        for (int i = 0; i < n; i++) if (!blank(s, i)) return i;
        return 0;
    }

    /** Values such as 999 or -9 that stand far from the rest and usually mean "no answer". */
    private double[] codes(Series s, String name, double[] sorted) {
        double[] v = sorted;
        for (boolean top : new boolean[]{true, false}) {
            double end = top ? v[v.length - 1] : v[0];
            boolean code = false;
            for (double c : CODES) code |= Math.abs(end) == c && (c > 9 || end < 0);
            if (!code || s.getMeta().getLabelForValue(end) != null) continue;
            int same = 0;
            for (double x : v) if (x == end) same++;
            if (v.length - same < 5) continue;
            double[] others = top ? Arrays.copyOf(v, v.length - same) : Arrays.copyOfRange(v, same, v.length);
            double low = others[0];
            double high = others[others.length - 1];
            double gap = top ? end - high : low - end;
            // A negative code gives itself away when nothing else is below zero.
            boolean odd = top ? gap > 0.25 * (high - low) : low >= 0;
            if (!odd || gap <= 1) continue;
            boolean sure = top ? gap > high - low : true;
            add(40, R.string.check_code, "replace " + name + " = . if " + name + " == " + number(end), true, sure,
                    name, number(end), same, number(low), number(high));
            v = others;
        }
        return v;
    }

    /** Values more than three interquartile ranges beyond the quartiles. */
    private void far(String name, double[] v) {
        int m = v.length;
        if (m < 20) return;
        double q1 = v[(int) (0.25 * (m - 1))];
        double q3 = v[(int) Math.ceil(0.75 * (m - 1))];
        double range = q3 - q1;
        if (!(range > 0)) return;
        double low = q1 - 3 * range;
        double high = q3 + 3 * range;
        int count = 0;
        double most = Double.NaN;
        for (double x : v) {
            if (x >= low && x <= high) continue;
            count++;
            if (Double.isNaN(most) || Math.abs(x - q1) > Math.abs(most - q1)) most = x;
        }
        // Many far values are the shape of the variable rather than slips of the pen.
        if (count == 0 || count > Math.max(3, m / 50)) return;
        add(95, R.string.check_far, "list " + name + " if (" + name + " < " + number(low) + " | " + name + " > "
                + number(high) + ") & !missing(" + name + ")", false, false, name, count, number(most));
    }

    // ------------------------------------------------------------------ text

    private void text(Series s) {
        if (gapsOf(s)) return;
        String name = s.getName();
        int filled = 0;
        int plain = 0;
        int comma = 0;
        int thousands = 0;
        int dates = 0;
        int yearFirst = 0;
        int firstBig = 0;
        int secondBig = 0;
        int spaces = 0;
        Map<String, Integer> nothing = new TreeMap<>();
        Set<String> strange = new HashSet<>();
        for (int i = 0; i < n; i++) {
            String raw = s.getString(i);
            String t = raw.trim();
            if (t.isEmpty()) continue;
            filled++;
            if (!t.equals(raw)) spaces++;
            if (NOTHING.contains(t.toLowerCase(Locale.ROOT))) {
                nothing.merge(raw, 1, Integer::sum);
                continue;
            }
            java.util.regex.Matcher day = DAY_FIRST.matcher(t);
            if (day.matches()) {
                dates++;
                if (Integer.parseInt(day.group(1)) > 12) firstBig++;
                if (Integer.parseInt(day.group(2)) > 12) secondBig++;
            } else if (YEAR_FIRST.matcher(t).matches()) {
                dates++;
                yearFirst++;
            } else {
                // Currency and percent signs do not make a number a text.
                String core = t.replaceAll("[\\s\\u00a0$€₴£%]", "");
                if (core.isEmpty()) strange.add(t);
                else if (isNumber(core)) plain++;
                else if (THOUSANDS.matcher(core).matches()) thousands++;
                else if (core.indexOf(',') >= 0 && isNumber(core.replace(',', '.'))) comma++;
                else strange.add(t);
            }
        }
        int said = filled;
        for (int c : nothing.values()) said -= c;
        int numeric = plain + comma + thousands;
        if (said == 0) return;
        if (numeric >= 0.9 * said && numeric >= 3) {
            asNumbers(name, comma, thousands, strange, nothing);
            return;
        }
        if (dates >= 0.9 * said && dates >= 3 && !df.hasColumn(name + "_date")) {
            boolean clear = yearFirst == dates || yearFirst == 0 && (firstBig > 0) != (secondBig > 0);
            String mask = yearFirst > 0 ? "YMD" : secondBig > 0 && firstBig == 0 ? "MDY" : "DMY";
            add(60, R.string.check_date, "generate " + name + "_date = date(" + name + ", \"" + mask + "\")\nformat "
                    + name + "_date %td", true, clear, name, name + "_date", mask);
            return;
        }
        if (!nothing.isEmpty()) {
            List<String> tests = new ArrayList<>();
            int count = 0;
            for (Map.Entry<String, Integer> e : nothing.entrySet()) {
                tests.add(name + " == " + quoted(e.getKey()));
                count += e.getValue();
            }
            add(10, R.string.check_nothing, "replace " + name + " = \"\" if " + String.join(" | ", tests), true, true,
                    name, count, String.join(", ", nothing.keySet()));
        }
        if (spaces > 0) {
            add(12, R.string.check_spaces, "replace " + name + " = strtrim(" + name + ")", true, true, name, spaces);
        }
        spellings(s, name);
    }

    private void asNumbers(String name, int comma, int thousands, Set<String> strange, Map<String, Integer> nothing) {
        StringBuilder script = new StringBuilder();
        // The dollar goes last: before a letter or a digit it would begin a macro.
        String ignore = " €₴£%\u00a0" + (comma == 0 && thousands > 0 ? "," : "") + "$";
        if (comma > 0) {
            script.append("replace ").append(name).append(" = subinstr(").append(name).append(", \",\", \".\", .)\n");
        }
        script.append("destring ").append(name).append(", replace ignore(\"").append(ignore).append("\")");
        boolean force = !strange.isEmpty() || !nothing.isEmpty();
        if (force) script.append(" force");
        // "1,234" next to "3,5" could be either number.
        boolean sure = strange.isEmpty() && !(comma > 0 && thousands > 0);
        if (strange.isEmpty()) {
            add(30, R.string.check_text_numbers, script.toString(), true, sure, name);
        } else {
            List<String> some = new ArrayList<>(strange);
            some.sort(null);
            add(30, R.string.check_text_numbers_lost, script.toString(), true, sure, name,
                    String.join(", ", some.subList(0, Math.min(3, some.size()))));
        }
    }

    private static boolean isNumber(String t) {
        char last = t.charAt(t.length() - 1);
        if (!Character.isDigit(last) && last != '.') return false;
        try {
            Double.parseDouble(t);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** Categories that differ only in capital letters, joined under the commonest spelling. */
    private void spellings(Series s, String name) {
        Map<String, Map<String, Integer>> byLower = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            String t = s.getString(i).trim();
            if (t.isEmpty() || t.indexOf('"') >= 0) continue;
            byLower.computeIfAbsent(t.toLowerCase(Locale.ROOT), k -> new HashMap<>()).merge(t, 1, Integer::sum);
            if (byLower.size() > 200) return;
        }
        List<String> lines = new ArrayList<>();
        List<String> examples = new ArrayList<>();
        for (Map.Entry<String, Map<String, Integer>> e : byLower.entrySet()) {
            Map<String, Integer> forms = e.getValue();
            if (forms.size() < 2) continue;
            List<String> names = new ArrayList<>(forms.keySet());
            // Other languages may lower a letter differently from the command that will run.
            if (!e.getKey().equals(names.get(0).toLowerCase(Locale.US))) continue;
            names.sort(Comparator.<String>comparingInt(k -> -forms.get(k)).thenComparing(k -> k));
            lines.add("replace " + name + " = " + quoted(names.get(0)) + " if lower(strtrim(" + name + ")) == "
                    + quoted(e.getKey()));
            if (examples.size() < 2) examples.add(String.join(" / ", names));
        }
        if (lines.isEmpty() || lines.size() > 20) return;
        add(14, R.string.check_spelling, String.join("\n", lines), true, true, name, String.join("; ", examples));
    }

    private static String quoted(String text) {
        return "\"" + text + "\"";
    }
}
