package com.ccs.statisticstudio.ui.autocomplete;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** One slot of a command signature, e.g. {@code depvar}, {@code [indepvars]} or {@code "folder"}. */
public final class Param {
    /** The slot as written in the syntax, without brackets: {@code depvar}, {@code "filename"}. */
    public final String text;
    public final ParamKind kind;
    public final boolean optional;
    public final boolean repeating;
    /** True when the value is written in double quotes: {@code cd "folder"}. */
    public final boolean quoted;
    /** The literal for {@link ParamKind#KEYWORD}, the values for {@link ParamKind#CHOICE}. */
    public final List<String> choices;

    public Param(String text, ParamKind kind, boolean optional, boolean repeating,
                 boolean quoted, List<String> choices) {
        this.text = text;
        this.kind = kind;
        this.optional = optional;
        this.repeating = repeating;
        this.quoted = quoted;
        this.choices = choices == null ? Collections.emptyList() : Collections.unmodifiableList(choices);
    }

    Param withOptional(boolean value) {
        return new Param(text, kind, value, repeating, quoted, choices);
    }

    Param withRepeating(boolean value) {
        return new Param(text, kind, optional, value, quoted, choices);
    }

    /** The slot as it is shown in hints: {@code [indepvars]}, {@code "folder"}, {@code [if]}. */
    public String display() {
        String core;
        switch (kind) {
            case IF:
                core = optional ? "if" : "if exp";
                break;
            case IN:
                core = optional ? "in" : "in range";
                break;
            case WEIGHT:
                core = "weight";
                break;
            case OPTIONS:
                return optional ? "[, " + text + "]" : ", " + text;
            case CHOICE:
                core = (!optional && choices.size() > 1 && !text.startsWith("{") && text.contains("|"))
                        ? "{" + text + "}" : text;
                break;
            default:
                core = text;
                break;
        }
        if (repeating) core = core + " ...";
        return optional ? "[" + core + "]" : core;
    }

    /** The name inside the quotes, shown after an opening quote: {@code folder}. */
    public String placeholder() {
        String t = text;
        if (t.startsWith("\"")) t = t.substring(1);
        if (t.endsWith("\"")) t = t.substring(0, t.length() - 1);
        return t;
    }

    /** The literal a keyword slot expects. */
    public String literal() {
        return choices.isEmpty() ? text : choices.get(0);
    }

    /** True when {@code token} fills this keyword or choice slot. Keywords may be abbreviated to 3 letters. */
    public boolean matchesLiteral(String token) {
        if (token == null || token.isEmpty()) return false;
        String t = token.toLowerCase(Locale.ROOT);
        if (kind == ParamKind.KEYWORD) {
            String lit = literal().toLowerCase(Locale.ROOT);
            return t.equals(lit) || (t.length() >= 3 && lit.startsWith(t));
        }
        if (kind == ParamKind.CHOICE) {
            for (String c : choices) {
                if (c.equalsIgnoreCase(t)) return true;
            }
        }
        return false;
    }

    /**
     * The first word of this keyword or choice slot that starts with {@code prefix}
     * (ignoring case), or null when none does or the slot is not a literal one.
     */
    public String literalStartingWith(String prefix) {
        if (prefix == null || (kind != ParamKind.KEYWORD && kind != ParamKind.CHOICE)) return null;
        String p = prefix.toLowerCase(Locale.ROOT);
        List<String> words = kind == ParamKind.KEYWORD ? Collections.singletonList(literal()) : choices;
        for (String w : words) {
            if (w.toLowerCase(Locale.ROOT).startsWith(p)) return w;
        }
        return null;
    }

    @Override
    public String toString() {
        return display() + ":" + kind;
    }
}
