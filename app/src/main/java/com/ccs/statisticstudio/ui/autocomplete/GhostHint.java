package com.ccs.statisticstudio.ui.autocomplete;

/**
 * The gray parameter hint drawn after the caret, e.g. {@code depvar [indepvars] [if]}
 * after {@code regress }. It is never part of the text; accepting it applies
 * {@link #accept} and/or opens the list of values for the slot.
 */
public final class GhostHint {
    public final String text;
    /** The part of {@link #text} naming the current parameter, or -1. */
    public final int highlightStart;
    public final int highlightEnd;
    /** The edit made when the hint is accepted, or null. */
    public final Replacement accept;
    /** True when accepting should (also) open the completion list. */
    public final boolean openPopup;
    /**
     * True when accepting finishes something the user started: the rest of a word being
     * typed ({@code summ} to {@code summarize}) or the quotes a slot needs ({@code cd ""}).
     * Only such hints take Tab in the do-file editor, where Tab otherwise indents and the
     * arrow keys have to keep moving between lines.
     */
    public final boolean completesWord;

    public GhostHint(String text, int highlightStart, int highlightEnd, Replacement accept, boolean openPopup) {
        this(text, highlightStart, highlightEnd, accept, openPopup, false);
    }

    public GhostHint(String text, int highlightStart, int highlightEnd, Replacement accept, boolean openPopup,
                     boolean completesWord) {
        this.text = text;
        this.highlightStart = highlightStart;
        this.highlightEnd = highlightEnd;
        this.accept = accept;
        this.openPopup = openPopup;
        this.completesWord = completesWord && accept != null;
    }

    public boolean hasHighlight() {
        return highlightStart >= 0 && highlightEnd > highlightStart && highlightEnd <= text.length();
    }

    /** The keys that can accept a hint. */
    public enum Key {
        TAB,
        RIGHT
    }

    /**
     * Whether pressing {@code key} accepts this hint. In the one-line console Tab, and
     * Right at the end of the line, accept any hint that does something. In the do-file
     * editor Right keeps moving to the next line and Tab keeps indenting: there only Tab
     * accepts, and only a hint that finishes what is being typed ({@link #completesWord}).
     */
    public boolean acceptedBy(Key key, boolean multiLine, boolean caretAtLineEnd) {
        if (!isActionable()) return false;
        if (multiLine) return key == Key.TAB && completesWord;
        return key == Key.TAB || caretAtLineEnd;
    }

    /** True when accepting does something. */
    public boolean isActionable() {
        return accept != null || openPopup;
    }

    @Override
    public String toString() {
        return text;
    }
}
