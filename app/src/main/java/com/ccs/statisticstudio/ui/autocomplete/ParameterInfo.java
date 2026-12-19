package com.ccs.statisticstudio.ui.autocomplete;

import java.util.Collections;
import java.util.List;

/**
 * Every variant of the command at the caret with the current parameter marked, like an
 * IDE's parameter info (Ctrl+P): {@code regress depvar [indepvars] ...} with the slot being
 * typed in bold, and the variants that no longer fit dimmed.
 */
public final class ParameterInfo {

    public static final class Line {
        public final String text;
        public final int highlightStart;
        public final int highlightEnd;
        /** False when what has been typed rules this variant out. */
        public final boolean fits;

        Line(String text, int highlightStart, int highlightEnd, boolean fits) {
            this.text = text;
            this.highlightStart = highlightStart;
            this.highlightEnd = highlightEnd;
            this.fits = fits;
        }

        public boolean hasHighlight() {
            return highlightStart >= 0 && highlightEnd > highlightStart;
        }
    }

    public final List<Line> lines;
    /** The command's one-line description. */
    public final String description;
    /** The option being typed, with its explanation, or null. */
    public final String optionNote;

    ParameterInfo(List<Line> lines, String description, String optionNote) {
        this.lines = Collections.unmodifiableList(lines);
        this.description = description;
        this.optionNote = optionNote;
    }
}
