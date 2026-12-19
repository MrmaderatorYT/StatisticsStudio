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

    public GhostHint(String text, int highlightStart, int highlightEnd, Replacement accept, boolean openPopup) {
        this.text = text;
        this.highlightStart = highlightStart;
        this.highlightEnd = highlightEnd;
        this.accept = accept;
        this.openPopup = openPopup;
    }

    public boolean hasHighlight() {
        return highlightStart >= 0 && highlightEnd > highlightStart && highlightEnd <= text.length();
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
