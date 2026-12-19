package com.ccs.statisticstudio.ui.autocomplete;

/** An edit of one line: replace {@code [start, end)} with {@code text}, then put the caret at {@code caret}. */
public final class Replacement {
    public final int start;
    public final int end;
    public final String text;
    public final int caret;

    public Replacement(int start, int end, String text, int caret) {
        this.start = start;
        this.end = end;
        this.text = text;
        this.caret = caret;
    }

    /** The line after the edit; used by tests and by callers that work on plain strings. */
    public String applyTo(String line) {
        return line.substring(0, start) + text + line.substring(Math.min(end, line.length()));
    }

    /** {@code applyTo} with a {@code |} marking the caret, handy in assertions. */
    public String preview(String line) {
        String out = applyTo(line);
        return out.substring(0, caret) + "|" + out.substring(caret);
    }

    @Override
    public String toString() {
        return "[" + start + "," + end + ") -> \"" + text + "\" caret " + caret;
    }
}
