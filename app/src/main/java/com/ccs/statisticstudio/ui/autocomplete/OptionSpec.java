package com.ccs.statisticstudio.ui.autocomplete;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One option of a command with the signature of its argument, e.g. {@code robust},
 * {@code lags(numlist)} or {@code vce(robust|cluster clustvar)}.
 */
public final class OptionSpec {

    /** One value of a choice argument, optionally followed by another slot: {@code cluster clustvar}. */
    public static final class Choice {
        public final String value;
        /** The slot after the value ({@code clustvar}), or null. */
        public final String followText;
        public final ParamKind followKind;

        Choice(String value, String followText, ParamKind followKind) {
            this.value = value;
            this.followText = followText;
            this.followKind = followKind;
        }
    }

    public final String name;
    /** The argument as written ({@code numlist}), or null when the option takes none. */
    public final String argText;
    /** True for {@code ll[(#)]}: the argument may be left out. */
    public final boolean argOptional;
    public final ParamKind argKind;
    public final List<Choice> choices;
    /** One-line explanation, when the help page has one. */
    public final String description;
    /** The same in Ukrainian, or null. */
    public final String descriptionUk;

    OptionSpec(String name, String argText, boolean argOptional, ParamKind argKind,
               List<Choice> choices, String description) {
        this(name, argText, argOptional, argKind, choices, description, null);
    }

    private OptionSpec(String name, String argText, boolean argOptional, ParamKind argKind,
                       List<Choice> choices, String description, String descriptionUk) {
        this.name = name;
        this.argText = argText;
        this.argOptional = argOptional;
        this.argKind = argKind;
        this.choices = choices == null ? Collections.emptyList() : Collections.unmodifiableList(choices);
        this.description = description;
        this.descriptionUk = descriptionUk;
    }

    OptionSpec withDescription(String text) {
        return new OptionSpec(name, argText, argOptional, argKind, choices, text, descriptionUk);
    }

    OptionSpec withDescriptionUk(String text) {
        return new OptionSpec(name, argText, argOptional, argKind, choices, description, text);
    }

    /**
     * The explanation in the interface language. Without a Ukrainian text the English one
     * is used, as on the help page; without either, null.
     */
    public String description(boolean ukrainian) {
        return ukrainian && descriptionUk != null ? descriptionUk : description;
    }

    public boolean hasArgument() {
        return argText != null;
    }

    /** {@code vce(robust|cluster clustvar)}, {@code ll[(#)]}, {@code robust}. */
    public String display() {
        if (argText == null) return name;
        return argOptional ? name + "[(" + argText + ")]" : name + "(" + argText + ")";
    }

    /** The part after the name, shown in gray: {@code (numlist)}. */
    public String tail() {
        return display().substring(name.length());
    }

    /** The choice whose value is {@code token}, or null. */
    public Choice findChoice(String token) {
        for (Choice c : choices) {
            if (c.value.equalsIgnoreCase(token)) return c;
        }
        return null;
    }

    /**
     * Parses an option written in signature form. Returns null when {@code spec} does not
     * look like an option ("Row functions", "(sortvars)").
     */
    public static OptionSpec parse(String spec) {
        if (spec == null) return null;
        String s = spec.trim();
        int i = 0;
        while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
        if (i == 0 || !Character.isLetter(s.charAt(0))) return null;
        String name = s.substring(0, i);
        if (!name.equals(name.toLowerCase(Locale.ROOT))) return null;
        String rest = s.substring(i);
        if (rest.isEmpty()) return new OptionSpec(name, null, false, null, null, null);

        boolean optionalArg = false;
        String arg;
        if (rest.startsWith("[(") && rest.endsWith(")]")) {
            optionalArg = true;
            arg = rest.substring(2, rest.length() - 2);
        } else if (rest.startsWith("(") && rest.endsWith(")")) {
            arg = rest.substring(1, rest.length() - 1);
        } else {
            return null;
        }
        arg = arg.trim();

        List<Choice> choices = new ArrayList<>();
        ParamKind kind;
        if (arg.contains("|")) {
            kind = ParamKind.CHOICE;
            for (String part : arg.split("\\|")) {
                String p = part.trim();
                if (p.isEmpty()) continue;
                int sp = p.indexOf(' ');
                if (sp < 0) {
                    choices.add(new Choice(p, null, null));
                } else {
                    String follow = p.substring(sp + 1).trim();
                    ParamKind fk = SignatureParser.kindOf(follow);
                    choices.add(new Choice(p.substring(0, sp), follow, fk == null ? ParamKind.TEXT : fk));
                }
            }
        } else {
            String probe = arg;
            boolean quoted = probe.startsWith("\"");
            if (quoted) {
                kind = ParamKind.TEXT;
            } else {
                String first = probe.split("[\\s=]+")[0];
                ParamKind k = SignatureParser.kindOf(first);
                if (k != null) {
                    kind = k;
                } else {
                    // An argument spelled as plain words is a set of keywords: varnames(nonames).
                    kind = ParamKind.CHOICE;
                    for (String w : probe.split("\\s+")) {
                        if (!w.isEmpty()) choices.add(new Choice(w, null, null));
                    }
                }
            }
        }
        return new OptionSpec(name, arg, optionalArg, kind, choices, null);
    }

    @Override
    public String toString() {
        return display();
    }
}
