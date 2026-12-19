package com.ccs.statisticstudio.ui.autocomplete;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns a syntax line in the notation of the help pages into typed slots.
 *
 * <p>The notation is Stata's: {@code [...]} is optional, {@code {a|b}} and {@code a | b}
 * are alternatives, {@code "..."} is quoted, {@code ...} repeats the slot before it and
 * everything after a comma is an option. Slot names are recognised from a dictionary
 * ({@code depvar}, {@code filename}, {@code #}); any other word is a literal keyword. A
 * leading {@code @} forces a literal where the word would otherwise read as a slot name
 * ({@code foreach v of @varlist varlist}).
 */
public final class SignatureParser {

    /** Aggregates {@code collapse} understands; kept in step with DataTransform.Stat. */
    static final List<String> COLLAPSE_STATS = Arrays.asList(
            "(mean)", "(sum)", "(sd)", "(min)", "(max)", "(count)", "(median)",
            "(first)", "(last)", "(p25)", "(p75)");

    private static final Map<String, ParamKind> KINDS = new HashMap<>();

    static {
        for (String w : new String[]{"depvar", "varname", "response", "groupvar", "panelvar",
                "timevar", "oldname", "clustvar", "yvar", "xvar", "var", "existingvar", "keyvar",
                "byvar", "rowvar", "colvar", "depvar_s"}) {
            KINDS.put(w, ParamKind.VARNAME);
        }
        for (String w : new String[]{"varlist", "indepvars", "exogvars", "vars", "sortvars",
                "stubnames", "term", "idvars", "groupvars", "oldnames", "keyvars", "endogvars",
                "instruments", "*", "depvarlist", "depvars", "varlist_s"}) {
            KINDS.put(w, ParamKind.VARLIST);
        }
        for (String w : new String[]{"newvar", "newname", "newnames", "stub", "newvarname"}) {
            KINDS.put(w, ParamKind.NEWVAR);
        }
        for (String w : new String[]{"exp", "expression", "condition", "rule"}) {
            KINDS.put(w, ParamKind.EXPRESSION);
        }
        for (String w : new String[]{"filename", "file", "path"}) {
            KINDS.put(w, ParamKind.FILE_PATH);
        }
        for (String w : new String[]{"folder", "directory"}) {
            KINDS.put(w, ParamKind.FOLDER);
        }
        for (String w : new String[]{"name", "names", "lname", "dirname", "setting", "a", "macroname",
                "irfname", "tablename", "prefix"}) {
            KINDS.put(w, ParamKind.NAME);
        }
        KINDS.put("exp_list", ParamKind.EXPRESSION);
        KINDS.put("dataset", ParamKind.DATASET);
        KINDS.put("command", ParamKind.COMMAND);
        KINDS.put("cmd", ParamKind.COMMAND);
        for (String w : new String[]{"#", "n", "value", "number"}) {
            KINDS.put(w, ParamKind.NUMBER);
        }
        for (String w : new String[]{"numlist", "range"}) {
            KINDS.put(w, ParamKind.NUMLIST);
        }
        for (String w : new String[]{"text", "label", "%fmt", "chars", "char", "statistic", "items",
                "arguments", "...", "time", "stat", "statname", "cells"}) {
            KINDS.put(w, ParamKind.TEXT);
        }
        KINDS.put("project", ParamKind.PROJECT);
        for (String w : new String[]{"estname", "estnames", "name_consistent", "name_efficient", "model"}) {
            KINDS.put(w, ParamKind.ESTIMATE);
        }
        KINDS.put("plottype", ParamKind.PLOT);
    }

    private SignatureParser() {
    }

    /**
     * The kind of a slot name, or null when the word is not a slot name and so is a
     * literal. Trailing digits are ignored: {@code varname2}, {@code exp1}.
     */
    public static ParamKind kindOf(String word) {
        if (word == null) return null;
        String w = word.trim().toLowerCase(Locale.ROOT);
        if (w.startsWith("\"") && w.endsWith("\"") && w.length() >= 2) w = w.substring(1, w.length() - 1);
        if (w.endsWith(":")) w = w.substring(0, w.length() - 1);
        ParamKind k = KINDS.get(w);
        if (k != null) return k;
        String stripped = w.replaceAll("[0-9]+$", "");
        if (!stripped.isEmpty()) {
            k = KINDS.get(stripped);
            if (k != null) return k;
        }
        if (w.startsWith("filename.")) return ParamKind.FILE_PATH;
        if (w.startsWith("%")) return ParamKind.TEXT;
        // #p, #p,#d,#q: numbers named after what they mean.
        if (w.startsWith("#")) return w.indexOf(',') >= 0 ? ParamKind.NUMLIST : ParamKind.NUMBER;
        return null;
    }

    // ---- tokenizer ------------------------------------------------------------------

    private interface Node {
    }

    private static final class Word implements Node {
        final String text;

        Word(String text) {
            this.text = text;
        }
    }

    private static final class Group implements Node {
        final List<Node> children;

        Group(List<Node> children) {
            this.children = children;
        }
    }

    private static final class Alt implements Node {
        final List<String> choices;

        Alt(List<String> choices) {
            this.choices = choices;
        }
    }

    private static final Node COMMA = new Node() {
    };
    private static final Node BAR = new Node() {
    };
    private static final Node ELLIPSIS = new Node() {
    };

    private static List<Node> tokenize(String s, int[] pos, char terminator) {
        List<Node> out = new ArrayList<>();
        while (pos[0] < s.length()) {
            char c = s.charAt(pos[0]);
            if (c == terminator) {
                pos[0]++;
                return out;
            }
            if (Character.isWhitespace(c)) {
                pos[0]++;
            } else if (c == '[') {
                pos[0]++;
                out.add(new Group(tokenize(s, pos, ']')));
            } else if (c == '{') {
                int close = s.indexOf('}', pos[0] + 1);
                String content = close < 0 ? "" : s.substring(pos[0] + 1, close).trim();
                if (close < 0 || content.isEmpty() || content.equals("...")) {
                    out.add(new Word("{"));
                    pos[0] = close < 0 ? pos[0] + 1 : close + 1;
                } else {
                    List<String> choices = new ArrayList<>();
                    for (String part : splitTopLevel(content, '|')) {
                        if (!part.trim().isEmpty()) choices.add(part.trim());
                    }
                    out.add(new Alt(choices));
                    pos[0] = close + 1;
                }
            } else if (c == ',') {
                out.add(COMMA);
                pos[0]++;
            } else if (c == '|') {
                out.add(BAR);
                pos[0]++;
            } else if (c == '"') {
                int close = s.indexOf('"', pos[0] + 1);
                if (close < 0) close = s.length() - 1;
                out.add(new Word(s.substring(pos[0], close + 1)));
                pos[0] = close + 1;
            } else {
                int start = pos[0];
                int i = start;
                while (i < s.length()) {
                    char ch = s.charAt(i);
                    if (ch == '(') {
                        i = skipBalanced(s, i, '(', ')');
                        continue;
                    }
                    if (ch == '[' && i > start && i + 1 < s.length() && s.charAt(i + 1) == '(') {
                        i = skipBalanced(s, i, '[', ']');
                        continue;
                    }
                    if (Character.isWhitespace(ch) || ch == '[' || ch == ']' || ch == '{'
                            || ch == '}' || ch == ',' || ch == '|') {
                        break;
                    }
                    i++;
                }
                if (i == start) {
                    // A stray closing bracket: step over it rather than loop.
                    pos[0]++;
                    continue;
                }
                String w = s.substring(start, i);
                out.add(w.equals("...") ? ELLIPSIS : new Word(w));
                pos[0] = i;
            }
        }
        return out;
    }

    /** Index just past the bracket that closes the one at {@code open}; quotes are skipped. */
    private static int skipBalanced(String s, int open, char o, char c) {
        int depth = 0;
        boolean quote = false;
        for (int i = open; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"') quote = !quote;
            if (quote) continue;
            if (ch == o) depth++;
            else if (ch == c) {
                depth--;
                if (depth == 0) return i + 1;
            }
        }
        return s.length();
    }

    private static List<String> splitTopLevel(String s, char sep) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int last = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '(' || ch == '[') depth++;
            else if (ch == ')' || ch == ']') depth--;
            else if (ch == sep && depth == 0) {
                parts.add(s.substring(last, i));
                last = i + 1;
            }
        }
        parts.add(s.substring(last));
        return parts;
    }

    // ---- conversion -----------------------------------------------------------------

    /** Parses one variant. {@code syntax} is everything after the command name. */
    public static Signature parse(String command, String syntax, List<OptionSpec> commandOptions) {
        List<Param> params = new ArrayList<>();
        List<OptionSpec> inline = new ArrayList<>();
        int[] pos = {0};
        convert(tokenize(syntax == null ? "" : syntax, pos, '\0'), false, params, inline);
        List<OptionSpec> options = new ArrayList<>(inline);
        if (commandOptions != null) {
            for (OptionSpec o : commandOptions) {
                if (!containsOption(options, o.name)) options.add(o);
            }
        }
        if (!options.isEmpty() && optionsIndex(params) < 0) {
            params.add(new Param("options", ParamKind.OPTIONS, true, false, false, null));
        }
        return new Signature(command, params, options);
    }

    /** Options named in a syntax line, e.g. the ones after the comma of a help page's syntax. */
    public static List<OptionSpec> parseOptions(String syntax) {
        List<Param> params = new ArrayList<>();
        List<OptionSpec> inline = new ArrayList<>();
        int[] pos = {0};
        convert(tokenize(syntax, pos, '\0'), false, params, inline);
        return inline;
    }

    static boolean containsOption(List<OptionSpec> list, String name) {
        for (OptionSpec o : list) {
            if (o.name.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private static int optionsIndex(List<Param> params) {
        for (int i = 0; i < params.size(); i++) {
            if (params.get(i).kind == ParamKind.OPTIONS) return i;
        }
        return -1;
    }

    private static void convert(List<Node> nodes, boolean optional, List<Param> out, List<OptionSpec> options) {
        for (int i = 0; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            if (n == COMMA) {
                List<Node> rest = nodes.subList(i + 1, nodes.size());
                boolean allOptional = true;
                for (Node r : rest) {
                    if (!(r instanceof Group)) {
                        allOptional = false;
                        break;
                    }
                }
                boolean generic = rest.isEmpty()
                        || (rest.size() == 1 && rest.get(0) instanceof Word
                        && ((Word) rest.get(0)).text.equals("options"));
                String label = "options";
                if (!generic) {
                    int before = options.size();
                    collectOptions(rest, options);
                    // A short list reads better spelled out: sysuse dataset [, clear].
                    List<String> names = new ArrayList<>();
                    for (int k = before; k < options.size(); k++) names.add(options.get(k).display());
                    String joined = String.join(" ", names);
                    if (!names.isEmpty() && names.size() <= 2 && joined.length() <= 24) label = joined;
                }
                if (optionsIndex(out) < 0) {
                    out.add(new Param(label, ParamKind.OPTIONS, optional || allOptional,
                            false, false, null));
                }
                return;
            }
            if (n instanceof Group) {
                List<Node> children = ((Group) n).children;
                if (children.size() == 1 && children.get(0) instanceof Word) {
                    String w = ((Word) children.get(0)).text;
                    if (w.equals("if")) {
                        out.add(new Param("if", ParamKind.IF, true, false, false, null));
                        continue;
                    } else if (w.equals("in")) {
                        out.add(new Param("in", ParamKind.IN, true, false, false, null));
                        continue;
                    } else if (w.equals("weight")) {
                        out.add(new Param("weight", ParamKind.WEIGHT, true, false, false, null));
                        continue;
                    }
                }
                convert(children, true, out, options);
                continue;
            }
            if (n instanceof Alt) {
                List<String> choices = ((Alt) n).choices;
                out.add(new Param(String.join("|", choices), ParamKind.CHOICE, optional, false, false, choices));
                continue;
            }
            if (n == ELLIPSIS) {
                if (!out.isEmpty()) {
                    int last = out.size() - 1;
                    out.set(last, out.get(last).withRepeating(true));
                }
                continue;
            }
            if (n == BAR) continue;
            Word w = (Word) n;
            if (i + 1 < nodes.size() && nodes.get(i + 1) == BAR) {
                List<String> choices = new ArrayList<>();
                choices.add(w.text);
                int j = i + 1;
                while (j + 1 < nodes.size() && nodes.get(j) == BAR && nodes.get(j + 1) instanceof Word) {
                    choices.add(((Word) nodes.get(j + 1)).text);
                    j += 2;
                }
                i = j - 1;
                out.add(new Param(String.join("|", choices), ParamKind.CHOICE, optional, false, false, choices));
                continue;
            }
            addWord(w.text, optional, out);
        }
    }

    private static void addWord(String w, boolean optional, List<Param> out) {
        if (w.startsWith("@") && w.length() > 1) {
            String lit = w.substring(1);
            out.add(new Param(lit, ParamKind.KEYWORD, optional, false, false, list(lit)));
            return;
        }
        switch (w) {
            case "if":
                out.add(new Param("if", ParamKind.IF, optional, false, false, null));
                return;
            case "in":
                out.add(new Param("in", ParamKind.IN, optional, false, false, null));
                return;
            case "=":
                out.add(new Param("=", ParamKind.ASSIGN, optional, false, false, list("=")));
                return;
            default:
                break;
        }
        if (w.startsWith("=") && w.length() > 1 && !w.startsWith("==")) {
            out.add(new Param("=", ParamKind.ASSIGN, optional, false, false, list("=")));
            addWord(w.substring(1), optional, out);
            return;
        }
        if (w.startsWith("\"")) {
            ParamKind k = kindOf(w);
            if (k == null) k = ParamKind.TEXT;
            out.add(new Param(w, k, optional, false, true, null));
            return;
        }
        if (w.startsWith("(") && w.endsWith(")")) {
            String inner = w.substring(1, w.length() - 1).trim();
            if (inner.startsWith("\"")) {
                // ("text"): a quoted string in parentheses (putdocx text).
                out.add(new Param(w, ParamKind.TEXT, optional, false, false, null));
            } else if (inner.equals("stat")) {
                out.add(new Param(w, ParamKind.CHOICE, optional, false, false, COLLAPSE_STATS));
            } else if (inner.startsWith("plottype")) {
                out.add(new Param(w, ParamKind.PLOT, optional, false, false, null));
            } else {
                out.add(new Param(w, ParamKind.VARLIST, optional, false, false, null));
            }
            return;
        }
        if (w.contains("(") && w.endsWith(")")) {
            // fcn(arguments) is a function slot (egen); data(varlist) and the like are
            // written as shown, with nothing to complete from.
            String head = w.substring(0, w.indexOf('('));
            ParamKind k = head.equals("fcn") || head.equals("function") ? ParamKind.FUNCTION : ParamKind.TEXT;
            out.add(new Param(w, k, optional, false, false, null));
            return;
        }
        ParamKind k = kindOf(w);
        if (k == null) {
            out.add(new Param(w, ParamKind.KEYWORD, optional, false, false, list(w)));
        } else {
            out.add(new Param(w, k, optional, false, false, null));
        }
    }

    private static void collectOptions(List<Node> nodes, List<OptionSpec> options) {
        for (Node n : nodes) {
            if (n instanceof Word) {
                OptionSpec o = OptionSpec.parse(((Word) n).text);
                if (o != null && !containsOption(options, o.name)) options.add(o);
            } else if (n instanceof Group) {
                collectOptions(((Group) n).children, options);
            } else if (n instanceof Alt) {
                for (String c : ((Alt) n).choices) {
                    OptionSpec o = OptionSpec.parse(c);
                    if (o != null && !containsOption(options, o.name)) options.add(o);
                }
            }
        }
    }

    private static List<String> list(String s) {
        List<String> l = new ArrayList<>();
        l.add(s);
        return l;
    }
}
