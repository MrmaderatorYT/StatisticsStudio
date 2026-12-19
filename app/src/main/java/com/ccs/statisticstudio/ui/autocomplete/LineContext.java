package com.ccs.statisticstudio.ui.autocomplete;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Where the caret is inside one command line: typing the command name, an argument, a
 * quoted path, an option or an option's argument, and which slot of which variant that is.
 * Produced by {@link LineAnalyzer}; read by the completion, the inline hint and the
 * parameter info.
 */
public final class LineContext {

    public enum State {
        /** Nothing to complete: a comment, an unknown command, a stray symbol. */
        NONE,
        COMMAND_NAME,
        ARGUMENT,
        QUOTED,
        OPTION_NAME,
        OPTION_ARG
    }

    /** How one variant fits the arguments typed so far. */
    public static final class VariantMatch {
        public final Signature signature;
        public final int order;
        int score;
        int mismatches;
        /** The index of the next slot to fill. */
        int next;
        /** The repeating slot that took the last tokens, or -1. */
        int repeating = -1;

        VariantMatch(Signature signature, int order) {
            this.signature = signature;
            this.order = order;
        }

        public boolean fits() {
            return mismatches == 0;
        }

        /** True when the last slot filled is a list that may take more items. */
        public boolean continuing() {
            return repeating >= 0 && repeating == next - 1;
        }

        /** The slot the token being typed belongs to. */
        public int current() {
            return continuing() ? repeating : next;
        }

        public int next() {
            return next;
        }
    }

    public final String line;
    public final int caret;

    State state = State.NONE;
    CommandSignatures.Command command;
    String commandWord;
    int commandStart = -1;
    /** A prefix such as {@code quietly} or {@code by g:} came before the command. */
    boolean afterPrefix;
    CommandSignatures.Command prefixCommand;

    final List<VariantMatch> matches = new ArrayList<>();
    VariantMatch best;
    final List<String> tokens = new ArrayList<>();
    /** The slot the caret is in. */
    Param currentParam;
    /** The kind used for completion; may differ from the slot's ({@code if} gives an expression). */
    ParamKind slotKind;
    /** Every slot the token being typed could fill (the current one and the optional ones after it). */
    final List<Param> slotParams = new ArrayList<>();
    /** True inside an unclosed parenthesis of a positional argument: {@code (scatter y x}. */
    boolean inParen;
    /** True after an {@code if} qualifier. */
    boolean inIf;

    OptionSpec option;
    OptionSpec.Choice optionChoice;
    final Set<String> usedOptions = new HashSet<>();

    String partial = "";
    /** Text kept in front of the partial word: {@code i.} in {@code i.rep}, {@code -} in gsort. */
    String partialPrefix = "";
    int replaceStart;
    int replaceEnd;
    int quoteStart = -1;
    /** In a quoted argument: the index of the closing quote after the caret, or -1. */
    int closingQuote = -1;

    LineContext(String line, int caret) {
        this.line = line;
        this.caret = caret;
        this.replaceStart = caret;
        this.replaceEnd = caret;
    }

    public State state() {
        return state;
    }

    public CommandSignatures.Command command() {
        return command;
    }

    public String commandWord() {
        return commandWord;
    }

    public boolean afterPrefix() {
        return afterPrefix;
    }

    public Signature variant() {
        return best == null ? null : best.signature;
    }

    public List<VariantMatch> matches() {
        return Collections.unmodifiableList(matches);
    }

    public VariantMatch bestMatch() {
        return best;
    }

    /** The index of the current slot in {@link #variant()}, or -1. */
    public int paramIndex() {
        if (best == null) return -1;
        if (state == State.OPTION_NAME || state == State.OPTION_ARG) return best.signature.optionsIndex();
        if (inIf) return indexOfKind(best.signature, ParamKind.IF);
        int c = best.current();
        return c < best.signature.params.size() ? c : -1;
    }

    public Param currentParam() {
        return currentParam;
    }

    public ParamKind slotKind() {
        return slotKind;
    }

    public List<Param> slotParams() {
        return Collections.unmodifiableList(slotParams);
    }

    public OptionSpec option() {
        return option;
    }

    public String partial() {
        return partial;
    }

    public String partialPrefix() {
        return partialPrefix;
    }

    public int replaceStart() {
        return replaceStart;
    }

    public int replaceEnd() {
        return replaceEnd;
    }

    public List<String> tokens() {
        return Collections.unmodifiableList(tokens);
    }

    public boolean inQuote() {
        return quoteStart >= 0;
    }

    static int indexOfKind(Signature s, ParamKind kind) {
        for (int i = 0; i < s.params.size(); i++) {
            if (s.params.get(i).kind == kind) return i;
        }
        return -1;
    }
}
