package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@code label variable}, {@code label define}, {@code label values}, {@code label list}
 * and {@code label drop}.
 *
 * <p>The line is read again from its raw text: the general parser drops the quotes, and a
 * label such as {@code "yes, if treated"} would lose its end to the {@code if} qualifier.
 */
final class LabelCommands {

    private static final int MAX_NAME = 32;
    /** The codes a .dta value label can hold; the ones above stand for missing values. */
    private static final long MIN_CODE = -2147483647L;
    private static final long MAX_CODE = StatMissingValue.LONG_MISSING_BASE - 1L;

    private LabelCommands() {
    }

    private static final class Token {
        final String text;
        final boolean quoted;

        Token(String text, boolean quoted) {
            this.text = text;
            this.quoted = quoted;
        }
    }

    static void run(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null) throw fail("no dataset loaded", 111);

        List<String> options = new ArrayList<>();
        List<Token> args = tokenize(cmd.getRawCommand(), options);
        args.remove(0); // the word label itself
        if (args.isEmpty()) {
            throw fail("subcommand required: label variable, define, values, list or drop", 198);
        }
        String sub = args.remove(0).text.toLowerCase(Locale.ROOT);
        switch (sub) {
            case "variable": case "variabl": case "variab": case "varia": case "vari": case "var":
                noOptions(options);
                variable(df, args);
                break;
            case "define": case "defin": case "defi": case "def": case "de":
                define(df, args, options);
                break;
            case "values": case "value": case "valu": case "val":
                options.remove("nofix");
                noOptions(options);
                values(df, args, context);
                break;
            case "list": case "lis": case "li": case "l":
                noOptions(options);
                list(df, args, context);
                return;
            case "drop":
                noOptions(options);
                drop(df, args);
                break;
            default:
                throw fail("label " + sub + " is not a valid subcommand; use label variable, "
                        + "define, values, list or drop", 198);
        }
        context.setActiveDataFrame(df);
    }

    private static void variable(DataFrame df, List<Token> args) {
        if (args.isEmpty() || args.size() > 2) {
            throw fail("syntax: label variable varname [\"text\"]", 198);
        }
        Series s = df.getColumn(args.get(0).text);
        if (s == null) throw fail("variable " + args.get(0).text + " not found", 111);
        // Without a text the label is removed.
        s.getMeta().setLabel(args.size() == 2 ? args.get(1).text : "");
    }

    private static void define(DataFrame df, List<Token> args, List<String> options) {
        boolean add = options.remove("add");
        boolean modify = options.remove("modify");
        boolean replace = options.remove("replace");
        options.remove("nofix");
        noOptions(options);
        if (replace && (add || modify)) throw fail("replace may not be combined with add or modify", 198);
        if (args.size() < 3 || args.size() % 2 == 0) {
            throw fail("syntax: label define name # \"text\" [# \"text\" ...] [, add modify replace]", 198);
        }
        String name = checkName(args.get(0));
        Map<Long, String> old = df.findValueLabelSet(name);
        if (old != null && !add && !modify && !replace) {
            throw fail("label " + name + " already defined", 110);
        }

        // Built aside and stored at the end, so a bad pair leaves the old label untouched.
        Map<Long, String> set = new TreeMap<>();
        if (old != null && !replace) set.putAll(old);
        for (int i = 1; i < args.size(); i += 2) {
            long code = code(args.get(i));
            String text = args.get(i + 1).text;
            if (set.containsKey(code) && !modify) {
                throw fail("invalid attempt to modify label: " + code + " is already \""
                        + set.get(code) + "\"", 180);
            }
            if (text.isEmpty()) set.remove(code);
            else set.put(code, text);
        }
        df.defineValueLabelSet(name, set);
    }

    private static void values(DataFrame df, List<Token> args, ExecutionContext context) {
        if (args.isEmpty()) throw fail("syntax: label values varlist name", 198);
        List<String> words = new ArrayList<>();
        for (Token t : args) words.add(t.text);
        String name = "";
        if (words.size() > 1) {
            name = words.remove(words.size() - 1);
            if (name.equals(".")) name = "";
            else name = checkName(args.get(args.size() - 1));
        } else if (!df.hasColumn(words.get(0))) {
            throw fail("variable " + words.get(0) + " not found", 111);
        }

        List<String> vars = CommandSupport.expandVarList(words, df);
        CommandSupport.requireVars(df, vars);
        for (String v : vars) {
            if (!name.isEmpty() && !df.getColumn(v).isNumeric()) {
                throw fail(v + " is a string variable; value labels are for numbers", 181);
            }
        }
        for (String v : vars) df.attachValueLabelSet(v, name);
        if (!name.isEmpty() && df.findValueLabelSet(name) == null) {
            context.log("(note: value label " + name + " is not defined yet)");
        }
    }

    private static void list(DataFrame df, List<Token> args, ExecutionContext context) {
        Map<String, Map<Long, String>> sets = df.valueLabelSets();
        Map<String, Map<Long, String>> shown = new LinkedHashMap<>();
        if (args.isEmpty()) shown.putAll(sets);
        for (Token t : args) {
            if (!sets.containsKey(t.text)) throw fail("value label " + t.text + " not found", 111);
            shown.put(t.text, sets.get(t.text));
        }
        if (shown.isEmpty()) {
            context.log("(no value labels defined)");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Map<Long, String>> set : shown.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(set.getKey()).append(':');
            for (Map.Entry<Long, String> e : set.getValue().entrySet()) {
                sb.append(String.format(Locale.US, "%n%12s %s", codeText(e.getKey()), e.getValue()));
            }
        }
        context.log(sb.toString());
    }

    private static void drop(DataFrame df, List<Token> args) {
        if (args.isEmpty()) throw fail("syntax: label drop name [name ...] | _all", 198);
        Map<String, Map<Long, String>> sets = df.valueLabelSets();
        List<String> names = new ArrayList<>();
        if (args.size() == 1 && args.get(0).text.equals("_all")) {
            names.addAll(sets.keySet());
        } else {
            for (Token t : args) {
                if (!sets.containsKey(t.text)) throw fail("value label " + t.text + " not found", 111);
                names.add(t.text);
            }
        }
        for (String n : names) df.dropValueLabelSet(n);
    }

    // =====================================================================
    // Reading the line
    // =====================================================================

    /** Splits the line into words and quoted texts; the words after the comma go to {@code options}. */
    private static List<Token> tokenize(String raw, List<String> options) {
        List<Token> out = new ArrayList<>();
        boolean inOptions = false;
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == ',') {
                inOptions = true;
                i++;
            } else if (c == '"') {
                int end = raw.indexOf('"', i + 1);
                if (end < 0) throw fail("quotes do not match", 132);
                if (inOptions) throw fail("a label text may not follow the comma", 198);
                out.add(new Token(raw.substring(i + 1, end), true));
                i = end + 1;
            } else {
                int end = i;
                while (end < raw.length() && !Character.isWhitespace(raw.charAt(end))
                        && raw.charAt(end) != ',' && raw.charAt(end) != '"') end++;
                String word = raw.substring(i, end);
                if (inOptions) options.add(word.toLowerCase(Locale.ROOT));
                else out.add(new Token(word, false));
                i = end;
            }
        }
        return out;
    }

    private static String checkName(Token t) {
        if (t.quoted || t.text.length() > MAX_NAME || !t.text.matches("[\\p{L}_][\\p{L}\\p{N}_]*")) {
            throw fail(t.text + " is not a valid value label name", 198);
        }
        return t.text;
    }

    private static long code(Token t) {
        long v;
        try {
            if (t.quoted) throw new NumberFormatException();
            v = Long.parseLong(t.text);
        } catch (NumberFormatException e) {
            throw fail("\"" + t.text + "\" found where an integer was expected; only integers can be labelled", 198);
        }
        if (v < MIN_CODE || v > MAX_CODE) throw fail(t.text + " is out of range for a value label", 198);
        return v;
    }

    /** The code as typed; files made elsewhere may also label .a to .z. */
    private static String codeText(long code) {
        long letter = code - StatMissingValue.LONG_MISSING_BASE - 1;
        return letter >= 0 && letter < 26 ? "." + (char) ('a' + letter) : String.valueOf(code);
    }

    private static void noOptions(List<String> options) {
        if (!options.isEmpty()) throw fail("option " + options.get(0) + " not allowed", 198);
    }

    /** The dispatcher prints the message of an exception as the error of the command. */
    private static IllegalArgumentException fail(String message, int code) {
        return new IllegalArgumentException(message + "\nr(" + code + ");");
    }
}
