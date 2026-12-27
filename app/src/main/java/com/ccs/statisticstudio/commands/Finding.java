package com.ccs.statisticstudio.commands;

import java.util.HashMap;
import java.util.Map;

/**
 * What an analysis command found, kept so that {@code explain} can put it into plain words
 * without parsing the printed output.
 */
final class Finding {

    enum Kind {
        MEAN_ONE, MEANS_TWO, MEANS_PAIRED, RANKS_TWO, RANKS_PAIRED, MEANS_MANY, RANKS_MANY,
        TABLE, CORRELATION, PROPORTIONS, NORMALITY, MODEL, SURVIVAL, ROC, SAMPLE_SIZE, MISSING, PAIRS
    }

    final Kind kind;
    /** The command as it was typed. */
    final String line;
    private final Map<String, Double> numbers = new HashMap<>();
    private final Map<String, String> words = new HashMap<>();

    Finding(Kind kind, String line) {
        this.kind = kind;
        this.line = line.trim();
    }

    Finding with(String name, double value) {
        numbers.put(name, value);
        return this;
    }

    Finding with(String name, String text) {
        words.put(name, text);
        return this;
    }

    boolean has(String name) {
        return numbers.containsKey(name) || words.containsKey(name);
    }

    /** The number called {@code name}, NaN when it was not recorded. */
    double num(String name) {
        Double v = numbers.get(name);
        return v == null ? Double.NaN : v;
    }

    /** The text called {@code name}, empty when it was not recorded. */
    String word(String name) {
        return words.getOrDefault(name, "");
    }
}
