package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the newer command classes share: reading options and laying out plain-text tables. */
final class CommandTools {

    /** Random draws repeat unless seed() says otherwise. */
    private static final int DEFAULT_SEED = 12345;

    private CommandTools() {
    }

    static boolean[] mask(ParsedCommand cmd, DataFrame df, ExecutionContext context) {
        boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
        boolean[] restriction = context.getByRestriction();
        if (restriction != null) {
            for (int i = 0; i < mask.length && i < restriction.length; i++) mask[i] &= restriction[i];
        }
        return mask;
    }

    /** The name in {@code generate()}, checked before any work is done; null without the option. */
    static String newVariable(ParsedCommand cmd, DataFrame df) {
        String name = cmd.getOptionValue("generate");
        if (name == null) name = cmd.getOptionValue("gen");
        if (name == null) return null;
        name = checkName(name.trim());
        if (df.hasColumn(name)) throw new IllegalArgumentException("variable " + name + " already defined\nr(110);");
        return name;
    }

    static String checkName(String name) {
        if (!name.matches("[\\p{L}_][\\p{L}\\p{N}_]*")) {
            throw new IllegalArgumentException(name + " invalid name\nr(198);");
        }
        return name;
    }

    static long seed(ParsedCommand cmd) {
        Integer s = GraphCommands.intOption(cmd, "seed");
        return s == null ? DEFAULT_SEED : s;
    }

    static int bounded(ParsedCommand cmd, String name, int fallback, int min, int max) {
        Integer v = GraphCommands.intOption(cmd, name);
        if (v == null) return fallback;
        if (v < min || v > max) {
            throw new IllegalArgumentException(name + "() must be " + (max == Integer.MAX_VALUE ? "at least " + min
                    : "between " + min + " and " + max) + "\nr(198);");
        }
        return v;
    }

    static double number(ParsedCommand cmd, String name, double fallback) {
        String v = cmd.getOptionValue(name);
        if (v == null) return fallback;
        try {
            double d = Double.parseDouble(v.trim());
            if (!Double.isNaN(d) && !Double.isInfinite(d)) return d;
        } catch (NumberFormatException notANumber) {
            // Reported below together with the other unusable values.
        }
        throw new IllegalArgumentException("option " + name + "() requires a number\nr(198);");
    }

    /** A sentence or several, broken between words to fit the console. */
    static String paragraph(ExecutionContext context, String text) {
        return paragraph(context, "", "", text);
    }

    /**
     * Running text broken between words to fit the console.
     *
     * @param first starts the first line
     * @param next  starts every further line
     */
    static String paragraph(ExecutionContext context, String first, String next, String text) {
        StringBuilder out = new StringBuilder();
        StringBuilder row = new StringBuilder(first);
        boolean empty = true;
        // "drug = 1" stays on one line.
        for (String word : text.replace(" = ", "\u00a0=\u00a0").split(" ")) {
            if (!empty && row.length() + 1 + word.length() > context.getTextColumns()) {
                out.append(row).append('\n');
                row.setLength(0);
                row.append(next);
                empty = true;
            }
            if (!empty) row.append(' ');
            row.append(word.replace('\u00a0', ' '));
            empty = false;
        }
        return out.append(row).append('\n').toString();
    }

    static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "~";
    }

    /** About five significant digits without an exponent for everyday sizes. */
    static String general(double v) {
        if (Double.isNaN(v)) return ".";
        double a = Math.abs(v);
        if (v == Math.rint(v) && a < 1e9) return String.valueOf((long) v);
        if (a >= 1e9 || a < 1e-4) return String.format(Locale.US, "%.4g", v);
        int digits = Math.max(0, 4 - (int) Math.floor(Math.log10(a)));
        String s = String.format(Locale.US, "%." + Math.min(digits, 7) + "f", v);
        return s.indexOf('.') < 0 ? s : s.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    /** A title on the left and one statistic on the right, as above Stata's tables. */
    static String header(String left, String name, String value) {
        return String.format(Locale.US, "%-42s %-18s = %10s%n", clip(left, 42), name, value);
    }

    /** A table whose first column is text on the left ({@code leftFirst}) and the rest numbers. */
    static String table(List<String> head, List<String[]> rows, boolean leftFirst) {
        int cols = head.size();
        int[] width = new int[cols];
        for (int c = 0; c < cols; c++) {
            width[c] = head.get(c).length();
            for (String[] r : rows) width[c] = Math.max(width[c], r[c].length());
        }
        StringBuilder sb = new StringBuilder();
        StringBuilder rule = new StringBuilder();
        for (int c = 0; c < cols; c++) {
            for (int i = 0; i < width[c] + 2; i++) rule.append('-');
            if (c == 0) rule.append('+');
        }
        sb.append(line(head.toArray(new String[0]), width, leftFirst)).append(rule).append('\n');
        for (String[] r : rows) sb.append(line(r, width, leftFirst));
        return sb.toString();
    }

    private static String line(String[] cells, int[] width, boolean leftFirst) {
        StringBuilder sb = new StringBuilder();
        for (int c = 0; c < cells.length; c++) {
            boolean left = c == 0 && leftFirst;
            sb.append(' ').append(String.format(Locale.US, "%" + (left ? "-" : "") + width[c] + "s", cells[c]))
                    .append(' ');
            if (c == 0) sb.append('|');
        }
        return sb.append('\n').toString();
    }

    /** The values of a numlist such as {@code 0.8 0.9}, {@code 1/5} or {@code 20(20)200}. */
    static double[] numlist(String text, String option) {
        List<Double> out = new ArrayList<>();
        for (String token : text.replace(',', ' ').trim().split("\\s+(?![^()]*\\))")) {
            if (token.isEmpty()) continue;
            Matcher step = STEP.matcher(token);
            Matcher range = RANGE.matcher(token);
            if (step.matches()) {
                addRange(out, parse(step.group(1), option), parse(step.group(2), option), parse(step.group(3), option),
                        option);
            } else if (range.matches()) {
                double from = parse(range.group(1), option);
                double to = parse(range.group(2), option);
                addRange(out, from, to < from ? -1 : 1, to, option);
            } else {
                out.add(parse(token, option));
            }
        }
        if (out.isEmpty()) throw badNumlist(option);
        double[] v = new double[out.size()];
        for (int i = 0; i < v.length; i++) v[i] = out.get(i);
        return v;
    }

    private static final Pattern STEP = Pattern.compile("([^()/]+)[(\\[]([^()]+)[)\\]]([^()/]+)");
    private static final Pattern RANGE = Pattern.compile("([^()/]+)/([^()/]+)");
    private static final int MAX_NUMLIST = 1000;

    private static void addRange(List<Double> out, double from, double step, double to, String option) {
        double count = (to - from) / step;
        if (step == 0 || count < 0 || count > MAX_NUMLIST) throw badNumlist(option);
        for (int i = 0; i <= count + 1e-9; i++) out.add(from + i * step);
    }

    private static double parse(String s, String option) {
        try {
            double v = Double.parseDouble(s.trim());
            if (!Double.isNaN(v) && !Double.isInfinite(v)) return v;
        } catch (NumberFormatException notANumber) {
            // Reported below.
        }
        throw badNumlist(option);
    }

    private static IllegalArgumentException badNumlist(String option) {
        return new IllegalArgumentException(option + "() invalid -- invalid numlist\nr(121);");
    }
}
