package com.ccs.statisticstudio.ui.lessons;

import com.ccs.statisticstudio.R;

/**
 * A short task on bundled data with an answer that can be checked.
 *
 * <p>The expected answers are not trusted to memory: a test runs the command of every
 * lesson and compares.
 */
public enum Lesson {
    AVERAGE("auto", "summarize price", 6072.76, 61, false,
            R.string.lesson_average, R.string.lesson_average_task, R.string.lesson_average_hint, R.string.lesson_average_why),
    MEDIAN("auto", "summarize price, detail", 4890, 25, false,
            R.string.lesson_median, R.string.lesson_median_task, R.string.lesson_median_hint, R.string.lesson_median_why),
    COMPARE("auto", "graph bar (mean) mpg, over(foreign)", 1,
            R.string.lesson_compare, R.string.lesson_compare_task, R.string.lesson_compare_hint, R.string.lesson_compare_why,
            R.string.lesson_compare_a, R.string.lesson_compare_b, R.string.lesson_compare_c),
    CORRELATION("auto", "correlate price weight", 0.5477, 0.0055, false,
            R.string.lesson_correlation, R.string.lesson_correlation_task, R.string.lesson_correlation_hint, R.string.lesson_correlation_why),
    CHANCE("auto", "ttest mpg, by(foreign)", 0,
            R.string.lesson_chance, R.string.lesson_chance_task, R.string.lesson_chance_hint, R.string.lesson_chance_why,
            R.string.lesson_chance_a, R.string.lesson_chance_b, R.string.lesson_chance_c),
    SLOPE("auto", "regress mpg weight", 5.94, 0.15, true,
            R.string.lesson_slope, R.string.lesson_slope_task, R.string.lesson_slope_hint, R.string.lesson_slope_why),
    HIDDEN_CAUSE("auto", "regress price foreign\nregress price foreign weight", 1,
            R.string.lesson_hidden, R.string.lesson_hidden_task, R.string.lesson_hidden_hint, R.string.lesson_hidden_why,
            R.string.lesson_hidden_a, R.string.lesson_hidden_b, R.string.lesson_hidden_c),
    GAPS("clinic", "misstable summarize", 2,
            R.string.lesson_gaps, R.string.lesson_gaps_task, R.string.lesson_gaps_hint, R.string.lesson_gaps_why,
            R.string.lesson_gaps_a, R.string.lesson_gaps_b, R.string.lesson_gaps_c),
    SHARE("clinic", "tabulate drug relapse, chi2", 60, 0.6, false,
            R.string.lesson_share, R.string.lesson_share_task, R.string.lesson_share_hint, R.string.lesson_share_why),
    BEFORE_AFTER("clinic", "ttest bp_before == bp_after", 9.32, 0.1, true,
            R.string.lesson_paired, R.string.lesson_paired_task, R.string.lesson_paired_hint, R.string.lesson_paired_why),
    PAIRS("clinic", "pwmean marker, over(severity)", 2,
            R.string.lesson_pairs, R.string.lesson_pairs_task, R.string.lesson_pairs_hint, R.string.lesson_pairs_why,
            R.string.lesson_pairs_a, R.string.lesson_pairs_b, R.string.lesson_pairs_c),
    LUCKY_FINDS(null, "demo pvalue", 1, 0.001, false,
            R.string.lesson_lucky, R.string.lesson_lucky_task, R.string.lesson_lucky_hint, R.string.lesson_lucky_why);

    /** The bundled dataset of the lesson, null when it needs none. */
    public final String dataset;
    /** Commands that lead to the answer, one per line. */
    public final String command;
    public final int title;
    public final int task;
    /** Where in the output to look. */
    public final int hint;
    /** What the right answer means. */
    public final int why;
    /** The answers to choose from; empty when a number is typed. */
    public final int[] choices;
    final int rightChoice;
    final double answer;
    final double tolerance;
    /** Whether a minus sign makes no difference, as in "by how much". */
    final boolean anySign;

    Lesson(String dataset, String command, double answer, double tolerance, boolean anySign,
           int title, int task, int hint, int why) {
        this(dataset, command, title, task, hint, why, new int[0], -1, answer, tolerance, anySign);
    }

    Lesson(String dataset, String command, int rightChoice, int title, int task, int hint, int why, int... choices) {
        this(dataset, command, title, task, hint, why, choices, rightChoice, Double.NaN, 0, false);
    }

    Lesson(String dataset, String command, int title, int task, int hint, int why, int[] choices, int rightChoice,
           double answer, double tolerance, boolean anySign) {
        this.dataset = dataset;
        this.command = command;
        this.title = title;
        this.task = task;
        this.hint = hint;
        this.why = why;
        this.choices = choices;
        this.rightChoice = rightChoice;
        this.answer = answer;
        this.tolerance = tolerance;
        this.anySign = anySign;
    }

    public boolean isRight(int choice) {
        return choice == rightChoice;
    }

    /** Checks a typed number; a comma, a percent sign and spaces are all right. */
    public boolean isRight(String typed) {
        double v = parse(typed);
        if (anySign) v = Math.abs(v);
        return Math.abs(v - answer) <= tolerance;
    }

    /** The number in {@code typed}, NaN when it is not one. */
    public static double parse(String typed) {
        String t = typed.replaceAll("[\\s\\u00a0%$]", "").replace('−', '-').replace('–', '-');
        // "6,072.76" separates thousands, "6072,76" the fraction.
        t = t.indexOf(',') >= 0 && t.indexOf('.') >= 0 ? t.replace(",", "") : t.replace(',', '.');
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** The lesson after this one, null after the last. */
    public Lesson next() {
        return ordinal() + 1 < values().length ? values()[ordinal() + 1] : null;
    }
}
