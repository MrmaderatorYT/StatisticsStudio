package com.ccs.statisticstudio.ui.autocomplete;

import java.util.Collections;
import java.util.List;

/**
 * One variant of a command, like one overload of a method: {@code cd "folder"} and the
 * bare {@code cd} are two signatures of the same command.
 */
public final class Signature {
    public final String command;
    public final List<Param> params;
    /** The options this variant accepts after the comma. */
    public final List<OptionSpec> options;

    public Signature(String command, List<Param> params, List<OptionSpec> options) {
        this.command = command;
        this.params = Collections.unmodifiableList(params);
        this.options = options == null ? Collections.emptyList() : Collections.unmodifiableList(options);
    }

    /** The slots after the command name: {@code depvar [indepvars] [if] [in] [, options]}. */
    public String tail() {
        return join(0);
    }

    /** The slots from {@code from} on, separated by spaces. */
    public String join(int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, from); i < params.size(); i++) {
            String d = params.get(i).display();
            if (sb.length() > 0 && !d.startsWith(",")) sb.append(' ');
            sb.append(d);
        }
        return sb.toString();
    }

    /** The whole variant: {@code regress depvar [indepvars] ...}. */
    public String full() {
        String t = tail();
        return t.isEmpty() ? command : command + " " + t;
    }

    /** Where slot {@code index} sits inside {@link #full()}, as {start, end}; null when out of range. */
    public int[] segmentInFull(int index) {
        if (index < 0 || index >= params.size()) return null;
        int end = command.length() + 1 + join(0).length();
        int start = end - join(index).length();
        return new int[]{start, start + params.get(index).display().length()};
    }

    /** The index of the options slot, or -1. */
    public int optionsIndex() {
        for (int i = 0; i < params.size(); i++) {
            if (params.get(i).kind == ParamKind.OPTIONS) return i;
        }
        return -1;
    }

    /** The number of slots before the trailing qualifiers. */
    public int positionalCount() {
        int n = 0;
        for (Param p : params) {
            if (p.kind.isQualifier()) break;
            n++;
        }
        return n;
    }

    public OptionSpec findOption(String name) {
        if (name == null) return null;
        for (OptionSpec o : options) {
            if (o.name.equalsIgnoreCase(name)) return o;
        }
        // Stata accepts any unambiguous abbreviation of at least three letters.
        if (name.length() >= 3) {
            for (OptionSpec o : options) {
                if (o.name.toLowerCase(java.util.Locale.ROOT).startsWith(name.toLowerCase(java.util.Locale.ROOT))) {
                    return o;
                }
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return full();
    }
}
