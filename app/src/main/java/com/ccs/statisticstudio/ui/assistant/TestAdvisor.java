package com.ccs.statisticstudio.ui.assistant;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.engine.Nonparametric;
import com.ccs.statisticstudio.engine.Roc;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.ui.gallery.GraphGallery;
import com.ccs.statisticstudio.ui.gallery.GraphGallery.Kind;
import com.ccs.statisticstudio.ui.gallery.GraphGallery.Slot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Leads from a question about the data to a command that answers it.
 *
 * <p>The advice rests on what the data look like: how many observations there are, how they
 * are spread, whether a few far values could decide the result. Every reason is returned as
 * a line to show, so that the person sees why a test was proposed and can choose the other.
 */
public final class TestAdvisor {

    /** Skewness from which a small sample is better compared by ranks. */
    private static final double SKEWED = 1;
    /** Skewness that averages of a large sample do not smooth out either. */
    private static final double VERY_SKEWED = 3;
    /** Observations from which a group counts as large for comparing means. */
    private static final int LARGE = 30;

    private TestAdvisor() {
    }

    // ------------------------------------------------------------------ questions

    /** A number the person types, such as the value to compare a mean with. */
    public static final class Number {
        public final int label;
        public final String initial;

        Number(int label, String initial) {
            this.label = label;
            this.initial = initial;
        }
    }

    private static Slot number(int label) {
        return new Slot(label, Kind.NUMBER, 1, 1);
    }

    private static Slot pair() {
        return new Slot(R.string.advisor_slot_pair, Kind.PAIR, 1, 1);
    }

    private static Slot group(int label) {
        return new Slot(label, Kind.GROUP, 1, 1);
    }

    private static Slot event() {
        return new Slot(R.string.advisor_slot_event, Kind.EVENT, 1, 1);
    }

    private static Slot predictors() {
        return new Slot(R.string.advisor_slot_predictors, Kind.NUMBER, 1, 20);
    }

    /** What a person may want to know, in the order the assistant lists it. */
    public enum Question {
        TWO_GROUPS(R.string.advisor_two_groups, R.string.advisor_two_groups_desc,
                number(R.string.advisor_slot_compare), pair()),
        MANY_GROUPS(R.string.advisor_many_groups, R.string.advisor_many_groups_desc,
                number(R.string.advisor_slot_compare), group(R.string.advisor_slot_groups)),
        BEFORE_AFTER(R.string.advisor_before_after, R.string.advisor_before_after_desc,
                number(R.string.advisor_slot_before), number(R.string.advisor_slot_after)),
        TWO_NUMBERS(R.string.advisor_two_numbers, R.string.advisor_two_numbers_desc,
                number(R.string.advisor_slot_first), number(R.string.advisor_slot_second)),
        TWO_CATEGORIES(R.string.advisor_two_categories, R.string.advisor_two_categories_desc,
                group(R.string.advisor_slot_first), group(R.string.advisor_slot_second)),
        ONE_VALUE(R.string.advisor_one_value, R.string.advisor_one_value_desc,
                new Number[]{new Number(R.string.advisor_number_target, "0")},
                number(R.string.advisor_slot_variable)),
        PREDICT_NUMBER(R.string.advisor_predict_number, R.string.advisor_predict_number_desc,
                number(R.string.advisor_slot_outcome), predictors()),
        PREDICT_EVENT(R.string.advisor_predict_event, R.string.advisor_predict_event_desc,
                event(), predictors()),
        TIME_TO_EVENT(R.string.advisor_time, R.string.advisor_time_desc,
                new Slot(R.string.advisor_slot_time, Kind.TIME, 1, 1), event(), group(R.string.advisor_slot_groups)),
        RECOGNISE(R.string.advisor_recognise, R.string.advisor_recognise_desc,
                event(), number(R.string.advisor_slot_score)),
        MISSING(R.string.advisor_missing, R.string.advisor_missing_desc),
        SAMPLE_SIZE(R.string.advisor_sample_size, R.string.advisor_sample_size_desc,
                new Number[]{new Number(R.string.advisor_number_difference, "5"),
                        new Number(R.string.advisor_number_spread, "10")}),
        SURVEY(R.string.advisor_survey, R.string.advisor_survey_desc,
                new Number[]{new Number(R.string.advisor_number_margin, "5")});

        public final int title;
        public final int description;
        public final List<Slot> slots;
        public final List<Number> numbers;

        Question(int title, int description, Slot... slots) {
            this(title, description, new Number[0], slots);
        }

        Question(int title, int description, Number[] numbers, Slot... slots) {
            this.title = title;
            this.description = description;
            this.slots = Collections.unmodifiableList(Arrays.asList(slots));
            this.numbers = Collections.unmodifiableList(Arrays.asList(numbers));
        }

        /** Planning a study is the only thing that can be done before there are data. */
        public boolean needsData() {
            return this != SAMPLE_SIZE && this != SURVEY;
        }
    }

    // ------------------------------------------------------------------ advice

    /** One thing looked at before proposing a test. */
    public static final class Check {
        public enum Level {
            /** Speaks for the proposal. */
            GOOD,
            /** Worth knowing; often the reason for the proposal. */
            NOTE,
            /** The application cannot tell, only the person can. */
            ASK,
            /** Nothing can be computed. */
            BAD
        }

        public final Level level;
        public final int text;
        public final Object[] args;

        Check(Level level, int text, Object... args) {
            this.level = level;
            this.text = text;
            this.args = args;
        }
    }

    /** One way to answer the question. */
    public static final class Option {
        public final int title;
        public final int reason;
        public final String command;
        /** Draws the same comparison, or null. */
        final String graph;
        /** The command that both computes and draws, or null when {@link #graph} does. */
        final String drawing;

        private Option(int title, int reason, String command, String graph, String drawing) {
            this.title = title;
            this.reason = reason;
            this.command = command;
            this.graph = graph;
            this.drawing = drawing;
        }

        public boolean canDraw() {
            return graph != null || drawing != null;
        }

        /** The lines to run, one command each. */
        public String script(boolean explain, boolean draw) {
            StringBuilder sb = new StringBuilder(draw && drawing != null ? drawing : command);
            if (explain) sb.append("\nexplain");
            if (draw && graph != null) sb.append('\n').append(graph);
            return sb.toString();
        }
    }

    public static final class Advice {
        public final List<Check> checks = new ArrayList<>();
        /** The proposed option first; empty when something is missing. */
        public final List<Option> options = new ArrayList<>();

        private Advice check(Check.Level level, int text, Object... args) {
            checks.add(new Check(level, text, args));
            return this;
        }

        private Advice impossible(int text, Object... args) {
            options.clear();
            return check(Check.Level.BAD, text, args);
        }

        private void option(int title, int reason, String command, String graph) {
            options.add(new Option(title, reason, command, graph, null));
        }

        private void drawing(int title, int reason, String command) {
            options.add(new Option(title, reason, command, null, command + (command.contains(",") ? " graph" : ", graph")));
        }

        private void preferSecond(boolean yes) {
            if (yes) Collections.swap(options, 0, 1);
        }
    }

    /** Variables for a first try, with before and after recognised by their names. */
    public static List<List<String>> suggest(Question question, DataFrame df) {
        GraphGallery.Variables variables = GraphGallery.Variables.of(df);
        List<List<String>> out = variables.suggest(question.slots);
        if (question == Question.BEFORE_AFTER) {
            List<String> before = variables.named("before", "pre", "baseline", "start", "до");
            List<String> after = variables.named("after", "post", "followup", "end", "після");
            if (!before.isEmpty() && !after.isEmpty() && !before.get(0).equals(after.get(0))) {
                out.set(0, new ArrayList<>(before.subList(0, 1)));
                out.set(1, new ArrayList<>(after.subList(0, 1)));
            }
        }
        return out;
    }

    /**
     * What to run, or null while a gap is still empty.
     *
     * @param chosen  variables for {@link Question#slots}
     * @param numbers texts typed for {@link Question#numbers}
     */
    public static Advice advise(Question q, DataFrame df, List<List<String>> chosen, List<String> numbers) {
        for (int i = 0; i < q.slots.size(); i++) {
            if (chosen.get(i).size() < q.slots.get(i).min) return null;
            for (String name : chosen.get(i)) if (df == null || !df.hasColumn(name)) return null;
        }
        Advice a = new Advice();
        double[] typed = new double[q.numbers.size()];
        for (int i = 0; i < typed.length; i++) {
            typed[i] = parse(numbers.get(i));
            if (Double.isNaN(typed[i])) return a.impossible(R.string.advisor_check_number);
        }
        switch (q) {
            case TWO_GROUPS: return twoGroups(a, df, name(chosen, 0), name(chosen, 1));
            case MANY_GROUPS: return manyGroups(a, df, name(chosen, 0), name(chosen, 1));
            case BEFORE_AFTER: return beforeAfter(a, df, name(chosen, 0), name(chosen, 1));
            case TWO_NUMBERS: return twoNumbers(a, df, name(chosen, 0), name(chosen, 1));
            case TWO_CATEGORIES: return twoCategories(a, df, name(chosen, 0), name(chosen, 1));
            case ONE_VALUE: return oneValue(a, df, name(chosen, 0), typed[0]);
            case PREDICT_NUMBER: return predictNumber(a, df, name(chosen, 0), chosen.get(1));
            case PREDICT_EVENT: return predictEvent(a, df, name(chosen, 0), chosen.get(1));
            case TIME_TO_EVENT: return time(a, df, name(chosen, 0), name(chosen, 1), name(chosen, 2));
            case RECOGNISE: return recognise(a, df, name(chosen, 0), name(chosen, 1));
            case MISSING: return missing(a, df);
            case SAMPLE_SIZE: return sampleSize(a, typed[0], typed[1]);
            default: return survey(a, typed[0]);
        }
    }

    private static String name(List<List<String>> chosen, int slot) {
        return chosen.get(slot).get(0);
    }

    /** A decimal comma is as good as a point. */
    private static double parse(String text) {
        try {
            double v = Double.parseDouble(text.trim().replace(',', '.'));
            return Double.isInfinite(v) ? Double.NaN : v;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    // ------------------------------------------------------------------ comparing groups

    private static Advice twoGroups(Advice a, DataFrame df, String value, String by) {
        Map<String, double[]> groups = groups(df, value, by);
        if (groups.size() != 2) return a.impossible(R.string.advisor_check_two_groups, by);
        List<String> names = new ArrayList<>(groups.keySet());
        double[] x = groups.get(names.get(0));
        double[] y = groups.get(names.get(1));
        int smallest = Math.min(x.length, y.length);
        if (smallest < 2) return a.impossible(R.string.advisor_check_too_few);
        boolean large = smallest >= LARGE;
        a.check(large ? Check.Level.GOOD : Check.Level.NOTE,
                large ? R.string.advisor_check_groups_large : R.string.advisor_check_groups_small,
                names.get(0), x.length, names.get(1), y.length);

        if (isEvent(x) && isEvent(y)) {
            a.check(Check.Level.NOTE, R.string.advisor_check_shares, value);
            double share = (sum(x) + sum(y)) / (x.length + y.length);
            double expected = smallest * Math.min(share, 1 - share);
            String graph = "graph bar, over(" + value + ") over(" + by + ") stack percent";
            a.option(R.string.advisor_prtest, R.string.advisor_prtest_why, "prtest " + value + ", by(" + by + ")", graph);
            a.option(R.string.advisor_exact, R.string.advisor_exact_why,
                    "tabulate " + by + " " + value + ", exact", graph);
            expectedCheck(a, expected);
            a.preferSecond(expected < 5);
        } else {
            boolean ranks = shape(a, large, x, y);
            spread(a, sd(x), sd(y), R.string.advisor_check_spread_welch);
            String graph = "graph box " + value + ", over(" + by + ")";
            a.option(R.string.advisor_welch, R.string.advisor_welch_why,
                    "ttest " + value + ", by(" + by + ") unequal", graph);
            a.option(R.string.advisor_ranksum, R.string.advisor_ranksum_why,
                    "ranksum " + value + ", by(" + by + ")", graph);
            a.preferSecond(ranks);
        }
        return a.check(Check.Level.ASK, R.string.advisor_check_independent);
    }

    private static Advice manyGroups(Advice a, DataFrame df, String value, String by) {
        Map<String, double[]> groups = groups(df, value, by);
        if (groups.size() < 2) return a.impossible(R.string.advisor_check_two_groups, by);
        int smallest = Integer.MAX_VALUE;
        double low = Double.MAX_VALUE;
        double high = 0;
        for (double[] v : groups.values()) {
            smallest = Math.min(smallest, v.length);
            if (v.length < 2) continue;
            low = Math.min(low, sd(v));
            high = Math.max(high, sd(v));
        }
        boolean large = smallest >= LARGE;
        a.check(large ? Check.Level.GOOD : Check.Level.NOTE,
                large ? R.string.advisor_check_many_large : R.string.advisor_check_many_small,
                groups.size(), smallest);
        boolean ranks = shape(a, large, groups.values().toArray(new double[0][]));
        boolean uneven = spread(a, low, high, R.string.advisor_check_spread_ranks);
        String graph = "graph box " + value + ", over(" + by + ")";
        a.option(R.string.advisor_oneway, R.string.advisor_oneway_why, "oneway " + value + " " + by + ", tabulate", graph);
        a.option(R.string.advisor_kwallis, R.string.advisor_kwallis_why, "kwallis " + value + ", by(" + by + ")", graph);
        a.preferSecond(ranks || uneven);
        // The tests above say that some groups differ; this one says which.
        if (groups.size() > 2) {
            a.option(R.string.advisor_pairs, R.string.advisor_pairs_why, ranks || uneven
                    ? "dunntest " + value + ", by(" + by + ")" : "pwmean " + value + ", over(" + by + ")", graph);
        }
        return a.check(Check.Level.ASK, R.string.advisor_check_independent);
    }

    private static Advice beforeAfter(Advice a, DataFrame df, String before, String after) {
        double[][] xy = complete(df, before, after);
        int n = xy[0].length;
        if (n < 2) return a.impossible(R.string.advisor_check_too_few);
        double[] change = new double[n];
        for (int i = 0; i < n; i++) change[i] = xy[1][i] - xy[0][i];
        if (!(sd(change) > 0)) return a.impossible(R.string.advisor_check_no_change);
        boolean large = n >= LARGE;
        a.check(large ? Check.Level.GOOD : Check.Level.NOTE,
                large ? R.string.advisor_check_pairs_large : R.string.advisor_check_pairs_small, n);
        boolean ranks = shape(a, large, change);
        String graph = "graph box " + before + " " + after;
        a.option(R.string.advisor_paired, R.string.advisor_paired_why, "ttest " + after + " == " + before, graph);
        a.option(R.string.advisor_signrank, R.string.advisor_signrank_why, "signrank " + after + " = " + before, graph);
        a.preferSecond(ranks);
        return a.check(Check.Level.ASK, R.string.advisor_check_same_units);
    }

    private static Advice oneValue(Advice a, DataFrame df, String var, double target) {
        double[] v = complete(df, var)[0];
        if (v.length < 2) return a.impossible(R.string.advisor_check_too_few);
        boolean large = v.length >= LARGE;
        a.check(large ? Check.Level.GOOD : Check.Level.NOTE,
                large ? R.string.advisor_check_n_large : R.string.advisor_check_n_small, v.length);
        String value = plain(target);
        if (isEvent(v)) {
            a.check(Check.Level.NOTE, R.string.advisor_check_shares, var);
            if (target <= 0 || target >= 1) return a.impossible(R.string.advisor_check_share_target);
            a.option(R.string.advisor_prtest_one, R.string.advisor_prtest_one_why, "prtest " + var + " == " + value,
                    "graph pie, over(" + var + ")");
        } else {
            if (!(sd(v) > 0)) return a.impossible(R.string.advisor_check_no_change);
            boolean ranks = shape(a, large, v);
            a.option(R.string.advisor_onesample, R.string.advisor_onesample_why, "ttest " + var + " == " + value,
                    "histogram " + var);
            a.option(R.string.advisor_signrank, R.string.advisor_signrank_one_why, "signrank " + var + " = " + value,
                    "histogram " + var);
            a.preferSecond(ranks);
        }
        return a.check(Check.Level.ASK, R.string.advisor_check_independent);
    }

    // ------------------------------------------------------------------ relations

    private static Advice twoNumbers(Advice a, DataFrame df, String first, String second) {
        double[][] xy = complete(df, first, second);
        int n = xy[0].length;
        if (n < 4) return a.impossible(R.string.advisor_check_too_few);
        if (!(sd(xy[0]) > 0) || !(sd(xy[1]) > 0)) return a.impossible(R.string.advisor_check_no_change);
        boolean large = n >= LARGE;
        a.check(large ? Check.Level.GOOD : Check.Level.NOTE,
                large ? R.string.advisor_check_n_large : R.string.advisor_check_n_small, n);
        double line = Nonparametric.pearson(xy[0], xy[1]);
        double ranks = Nonparametric.pearson(Nonparametric.ranks(xy[0]), Nonparametric.ranks(xy[1]));
        boolean far = farValues(xy[0]) || farValues(xy[1]);
        boolean curved = Math.abs(ranks) > Math.abs(line) + 0.1;
        if (far) a.check(Check.Level.NOTE, R.string.advisor_check_outliers);
        if (curved) a.check(Check.Level.NOTE, R.string.advisor_check_curved);
        if (!far && !curved) a.check(Check.Level.GOOD, R.string.advisor_check_line);
        String graph = "scatter " + second + " " + first;
        a.option(R.string.advisor_pearson, R.string.advisor_pearson_why, "pwcorr " + first + " " + second + ", sig obs", graph);
        a.option(R.string.advisor_spearman, R.string.advisor_spearman_why, "spearman " + first + " " + second, graph);
        a.preferSecond(far || curved);
        return a.check(Check.Level.ASK, R.string.advisor_check_independent);
    }

    private static Advice twoCategories(Advice a, DataFrame df, String first, String second) {
        List<String> rows = new ArrayList<>();
        List<String> cols = new ArrayList<>();
        Series x = df.getColumn(first);
        Series y = df.getColumn(second);
        Map<String, Integer> cells = new TreeMap<>();
        int n = 0;
        for (int i = 0; i < df.getRowCount(); i++) {
            if (blank(x, i) || blank(y, i)) continue;
            String r = x.getString(i);
            String c = y.getString(i);
            if (!rows.contains(r)) rows.add(r);
            if (!cols.contains(c)) cols.add(c);
            cells.merge(rows.indexOf(r) + " " + cols.indexOf(c), 1, Integer::sum);
            n++;
        }
        if (rows.size() < 2 || cols.size() < 2) return a.impossible(R.string.advisor_check_too_few);
        long[] rowSum = new long[rows.size()];
        long[] colSum = new long[cols.size()];
        for (Map.Entry<String, Integer> e : cells.entrySet()) {
            String[] at = e.getKey().split(" ");
            rowSum[Integer.parseInt(at[0])] += e.getValue();
            colSum[Integer.parseInt(at[1])] += e.getValue();
        }
        a.check(Check.Level.GOOD, R.string.advisor_check_table, n, rows.size(), cols.size());
        double expected = (double) Arrays.stream(rowSum).min().orElse(0) * Arrays.stream(colSum).min().orElse(0) / n;
        expectedCheck(a, expected);
        String table = "tabulate " + first + " " + second;
        String graph = "graph bar, over(" + second + ") over(" + first + ") stack percent";
        a.option(R.string.advisor_chi2, R.string.advisor_chi2_why, table + ", chi2 V", graph);
        // Enumerating a large table exactly would take longer than anyone waits.
        if (rows.size() * cols.size() <= 4 || rows.size() * cols.size() <= 9 && n <= 300) {
            a.option(R.string.advisor_exact, R.string.advisor_exact_why, table + ", exact V", graph);
            a.preferSecond(expected < 5);
        } else if (expected < 5) {
            a.check(Check.Level.NOTE, R.string.advisor_check_merge);
        }
        return a.check(Check.Level.ASK, R.string.advisor_check_independent);
    }

    private static Advice recognise(Advice a, DataFrame df, String event, String score) {
        double[][] xy = complete(df, event, score);
        boolean[] positive = new boolean[xy[0].length];
        int yes = 0;
        for (int i = 0; i < positive.length; i++) {
            positive[i] = xy[0][i] != 0;
            if (positive[i]) yes++;
        }
        int no = positive.length - yes;
        if (yes < 2 || no < 2) return a.impossible(R.string.advisor_check_too_few);
        boolean enough = Math.min(yes, no) >= 10;
        a.check(enough ? Check.Level.GOOD : Check.Level.NOTE,
                enough ? R.string.advisor_check_cases : R.string.advisor_check_cases_few, yes, no);
        if (Roc.of(positive, xy[1]).area < 0.5) a.check(Check.Level.NOTE, R.string.advisor_check_reversed, score);
        a.drawing(R.string.advisor_roc, R.string.advisor_roc_why, "roctab " + event + " " + score);
        return a.check(Check.Level.ASK, R.string.advisor_check_truth);
    }

    // ------------------------------------------------------------------ models

    private static Advice predictNumber(Advice a, DataFrame df, String outcome, List<String> predictors) {
        if (distinct(df.getColumn(outcome)) < 3) return a.impossible(R.string.advisor_check_outcome_two, outcome);
        String terms = terms(a, df, predictors);
        int used = sample(a, df, outcome, predictors);
        int parameters = parameters(df, predictors);
        if (used < parameters + 2) return a.impossible(R.string.advisor_check_too_few);
        boolean enough = used >= 10 * parameters;
        a.check(enough ? Check.Level.GOOD : Check.Level.NOTE,
                enough ? R.string.advisor_check_per_predictor : R.string.advisor_check_per_predictor_few, used, parameters);
        a.option(R.string.advisor_regress_robust, R.string.advisor_regress_robust_why,
                "regress " + outcome + " " + terms + ", robust", "rvfplot");
        a.option(R.string.advisor_regress, R.string.advisor_regress_why, "regress " + outcome + " " + terms, "rvfplot");
        return a.check(Check.Level.ASK, R.string.advisor_check_confounders);
    }

    private static Advice predictEvent(Advice a, DataFrame df, String event, List<String> predictors) {
        String terms = terms(a, df, predictors);
        sample(a, df, event, predictors);
        List<String> all = new ArrayList<>(predictors);
        all.add(0, event);
        double[] y = complete(df, all.toArray(new String[0]))[0];
        int parameters = parameters(df, predictors);
        int rarer = (int) Math.min(sum(y), y.length - sum(y));
        if (rarer < 2) return a.impossible(R.string.advisor_check_too_few);
        boolean enough = rarer >= 10 * parameters;
        a.check(enough ? Check.Level.GOOD : Check.Level.NOTE,
                enough ? R.string.advisor_check_events : R.string.advisor_check_events_few, rarer, parameters);
        a.option(R.string.advisor_logit, R.string.advisor_logit_why, "logit " + event + " " + terms, "lroc");
        return a.check(Check.Level.ASK, R.string.advisor_check_confounders);
    }

    /** Codes with a few whole values enter as groups, not as amounts. */
    private static String terms(Advice a, DataFrame df, List<String> predictors) {
        StringBuilder sb = new StringBuilder();
        for (String name : predictors) {
            if (sb.length() > 0) sb.append(' ');
            if (isCode(df.getColumn(name))) {
                a.check(Check.Level.NOTE, R.string.advisor_check_factor, name);
                sb.append("i.");
            }
            sb.append(name);
        }
        return sb.toString();
    }

    private static int parameters(DataFrame df, List<String> predictors) {
        int k = 0;
        for (String name : predictors) k += isCode(df.getColumn(name)) ? distinct(df.getColumn(name)) - 1 : 1;
        return k;
    }

    private static boolean isCode(Series s) {
        int values = distinct(s);
        if (values < 3 || values > 6) return false;
        for (int i = 0; i < s.size(); i++) {
            double v = s.getDouble(i);
            if (!Double.isNaN(v) && (v < 0 || v != Math.rint(v))) return false;
        }
        return true;
    }

    /** Observations with every variable present; says so when many are lost. */
    private static int sample(Advice a, DataFrame df, String outcome, List<String> predictors) {
        List<String> all = new ArrayList<>(predictors);
        all.add(outcome);
        int used = complete(df, all.toArray(new String[0]))[0].length;
        int lost = df.getRowCount() - used;
        if (lost > 0) a.check(Check.Level.NOTE, R.string.advisor_check_dropped, lost, df.getRowCount());
        return used;
    }

    // ------------------------------------------------------------------ time, gaps, planning

    private static Advice time(Advice a, DataFrame df, String time, String event, String by) {
        Series t = df.getColumn(time);
        Series d = df.getColumn(event);
        Series g = df.getColumn(by);
        int n = 0;
        int events = 0;
        int ignored = 0;
        Map<String, Integer> each = new TreeMap<>();
        for (int i = 0; i < df.getRowCount(); i++) {
            if (blank(t, i) || blank(d, i) || blank(g, i)) continue;
            if (t.getDouble(i) <= 0) {
                ignored++;
                continue;
            }
            n++;
            int hit = d.getDouble(i) != 0 ? 1 : 0;
            events += hit;
            each.merge(g.getString(i), hit, Integer::sum);
        }
        if (each.size() < 2 || events < 2) return a.impossible(R.string.advisor_check_too_few);
        int fewest = Collections.min(each.values());
        boolean enough = fewest >= 5;
        a.check(enough ? Check.Level.GOOD : Check.Level.NOTE,
                enough ? R.string.advisor_check_time : R.string.advisor_check_time_few, events, n, fewest);
        if (ignored > 0) a.check(Check.Level.NOTE, R.string.advisor_check_time_zero, ignored);
        String of = " " + time + " " + by + ", failure(" + event + ")";
        String graph = "sts graph " + time + ", failure(" + event + ") by(" + by + ") risktable";
        a.option(R.string.advisor_logrank, R.string.advisor_logrank_why, "sts test" + of, graph);
        a.option(R.string.advisor_wilcoxon, R.string.advisor_wilcoxon_why, "sts test" + of + " wilcoxon", graph);
        return a.check(Check.Level.ASK, R.string.advisor_check_censoring);
    }

    private static Advice missing(Advice a, DataFrame df) {
        if (df == null || df.getRowCount() == 0) return null;
        int variables = 0;
        for (Series s : df.getColumns()) {
            for (int i = 0; i < s.size(); i++) {
                if (blank(s, i)) {
                    variables++;
                    break;
                }
            }
        }
        if (variables == 0) a.check(Check.Level.GOOD, R.string.advisor_check_complete);
        else a.check(Check.Level.NOTE, R.string.advisor_check_gaps, variables, df.getColumnCount());
        a.option(R.string.advisor_misstable, R.string.advisor_misstable_why, "misstable summarize",
                variables == 0 ? null : "misstable graph");
        return a.check(Check.Level.ASK, R.string.advisor_check_codes);
    }

    private static Advice sampleSize(Advice a, double difference, double spread) {
        if (difference == 0 || spread <= 0) return a.impossible(R.string.advisor_check_plan_numbers);
        a.check(Check.Level.GOOD, R.string.advisor_check_effect,
                String.format(Locale.US, "%.2f", Math.abs(difference) / spread));
        a.drawing(R.string.advisor_power_two, R.string.advisor_power_two_why,
                "power twomeans 0 " + plain(difference) + ", sd(" + plain(spread) + ")");
        a.drawing(R.string.advisor_power_paired, R.string.advisor_power_paired_why,
                "power pairedmeans 0 " + plain(difference) + ", sddiff(" + plain(spread) + ")");
        return a.check(Check.Level.ASK, R.string.advisor_check_guess);
    }

    private static Advice survey(Advice a, double margin) {
        if (margin <= 0 || margin >= 50) return a.impossible(R.string.advisor_check_margin);
        a.check(Check.Level.GOOD, R.string.advisor_check_half);
        a.drawing(R.string.advisor_ciwidth, R.string.advisor_ciwidth_why,
                "ciwidth oneproportion 0.5, width(" + plain(2 * margin / 100) + ")");
        return a.check(Check.Level.ASK, R.string.advisor_check_random);
    }

    // ------------------------------------------------------------------ what the data look like

    /** Adds a line on the shape and tells whether ranks are the safer comparison. */
    private static boolean shape(Advice a, boolean large, double[]... samples) {
        double skew = 0;
        boolean far = false;
        for (double[] v : samples) {
            skew = Math.max(skew, Math.abs(skewness(v)));
            far |= farValues(v);
        }
        if (skew <= SKEWED && !far) {
            a.check(Check.Level.GOOD, R.string.advisor_check_shape_good);
            return false;
        }
        boolean ranks = !large || skew > VERY_SKEWED;
        a.check(ranks ? Check.Level.NOTE : Check.Level.GOOD,
                !ranks ? R.string.advisor_check_shape_large
                        : large ? R.string.advisor_check_shape_extreme : R.string.advisor_check_shape_small);
        return ranks;
    }

    /** Adds a line on the spread and tells whether it differs more than twofold. */
    private static boolean spread(Advice a, double sd1, double sd2, int uneven) {
        double low = Math.min(sd1, sd2);
        double high = Math.max(sd1, sd2);
        boolean differs = high > 2 * low;
        a.check(differs ? Check.Level.NOTE : Check.Level.GOOD,
                differs ? uneven : R.string.advisor_check_spread_even, brief(low), brief(high));
        return differs;
    }

    private static void expectedCheck(Advice a, double expected) {
        boolean enough = expected >= 5;
        a.check(enough ? Check.Level.GOOD : Check.Level.NOTE,
                enough ? R.string.advisor_check_expected : R.string.advisor_check_expected_few,
                String.format(Locale.US, "%.1f", expected));
    }

    private static boolean blank(Series s, int row) {
        if (s.isNumeric()) return Double.isNaN(s.getDouble(row));
        String text = s.getString(row);
        return text == null || text.isEmpty();
    }

    /** Values of a variable by group, the groups in the order of their values. */
    private static Map<String, double[]> groups(DataFrame df, String value, String by) {
        Series v = df.getColumn(value);
        Series g = df.getColumn(by);
        TreeMap<Object, List<Double>> found = new TreeMap<>();
        Map<Object, String> labels = new TreeMap<>();
        for (int i = 0; i < df.getRowCount(); i++) {
            if (blank(v, i) || blank(g, i)) continue;
            Object key = g.isNumeric() ? (Object) g.getDouble(i) : g.getString(i);
            found.computeIfAbsent(key, k -> new ArrayList<>()).add(v.getDouble(i));
            if (!labels.containsKey(key)) {
                String text = g.getString(i);
                boolean code = g.isNumeric() && g.getMeta().getLabelForValue(g.getDouble(i)) == null;
                labels.put(key, code ? by + " = " + text : text);
            }
        }
        Map<String, double[]> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<Object, List<Double>> e : found.entrySet()) {
            out.put(labels.get(e.getKey()), e.getValue().stream().mapToDouble(Double::doubleValue).toArray());
        }
        return out;
    }

    /** The variables' values in the observations where none of them is missing. */
    private static double[][] complete(DataFrame df, String... names) {
        Series[] s = new Series[names.length];
        for (int k = 0; k < s.length; k++) s[k] = df.getColumn(names[k]);
        double[][] out = new double[s.length][df.getRowCount()];
        int n = 0;
        rows:
        for (int i = 0; i < df.getRowCount(); i++) {
            for (Series column : s) if (blank(column, i)) continue rows;
            for (int k = 0; k < s.length; k++) out[k][n] = s[k].getDouble(i);
            n++;
        }
        for (int k = 0; k < out.length; k++) out[k] = Arrays.copyOf(out[k], n);
        return out;
    }

    private static int distinct(Series s) {
        java.util.Set<Double> seen = new java.util.HashSet<>();
        for (int i = 0; i < s.size() && seen.size() < 20; i++) if (!blank(s, i)) seen.add(s.getDouble(i));
        return seen.size();
    }

    private static boolean isEvent(double[] v) {
        for (double x : v) if (x != 0 && x != 1) return false;
        return true;
    }

    private static double sum(double[] v) {
        double s = 0;
        for (double x : v) s += x;
        return s;
    }

    private static double sd(double[] v) {
        double mean = sum(v) / v.length;
        double ss = 0;
        for (double x : v) ss += (x - mean) * (x - mean);
        return Math.sqrt(ss / (v.length - 1));
    }

    private static double skewness(double[] v) {
        double mean = sum(v) / v.length;
        double m2 = 0;
        double m3 = 0;
        for (double x : v) {
            m2 += Math.pow(x - mean, 2) / v.length;
            m3 += Math.pow(x - mean, 3) / v.length;
        }
        return m2 > 0 ? m3 / Math.pow(m2, 1.5) : 0;
    }

    /** Whether a value lies more than three interquartile ranges outside the middle half. */
    private static boolean farValues(double[] values) {
        if (values.length < 5) return false;
        double[] v = values.clone();
        Arrays.sort(v);
        double q1 = v[v.length / 4];
        double q3 = v[v.length - 1 - v.length / 4];
        double reach = 3 * (q3 - q1);
        return reach > 0 && (v[0] < q1 - reach || v[v.length - 1] > q3 + reach);
    }

    /** A number as it is typed in a command. */
    private static String plain(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        return new java.math.BigDecimal(String.format(Locale.US, "%.6g", v)).stripTrailingZeros().toPlainString();
    }

    private static String brief(double v) {
        return plain(Double.parseDouble(String.format(Locale.US, "%.3g", v)));
    }
}
