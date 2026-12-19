package com.ccs.statisticstudio.ui.autocomplete;

/**
 * One row of the completion list: a bold name, a gray signature or description after it,
 * a type on the right, and the edit made when it is chosen.
 */
public final class CompletionItem {

    public enum Kind {
        COMMAND, VARIABLE, DATASET, FILE, FOLDER, OPTION, VALUE, KEYWORD, PROJECT, ESTIMATE,
        FUNCTION, PLOT
    }

    public final Kind kind;
    /** The name, drawn in bold. */
    public final String label;
    /** The signature or description drawn in gray after the name; may be empty. */
    public final String tail;
    /** The type on the right ({@code float}, {@code str12}); null to show the kind. */
    public final String typeText;
    /** The command's category, for command rows. */
    public final CommandSignatures.Category category;
    /** A longer explanation for the header of the list, or null. */
    public final String documentation;
    /** The characters of {@link #label} the typed text matched. */
    public final int[] matched;
    public final int replaceStart;
    public final int replaceEnd;
    public final String insertText;
    /** Where the caret goes inside {@link #insertText}. */
    public final int caretOffset;
    /** Key under which choosing this row is remembered. */
    public final String usageKey;

    final int quality;
    final double usage;
    final int order;

    CompletionItem(Kind kind, String label, String tail, String typeText,
                   CommandSignatures.Category category, String documentation, int[] matched,
                   int replaceStart, int replaceEnd, String insertText, int caretOffset,
                   String usageKey, int quality, double usage, int order) {
        this.kind = kind;
        this.label = label;
        this.tail = tail == null ? "" : tail;
        this.typeText = typeText;
        this.category = category;
        this.documentation = documentation;
        this.matched = matched == null ? new int[0] : matched;
        this.replaceStart = replaceStart;
        this.replaceEnd = replaceEnd;
        this.insertText = insertText;
        this.caretOffset = caretOffset;
        this.usageKey = usageKey;
        this.quality = quality;
        this.usage = usage;
        this.order = order;
    }

    /** The edit this row makes to its line. */
    public Replacement replacement() {
        return new Replacement(replaceStart, replaceEnd, insertText, replaceStart + caretOffset);
    }

    @Override
    public String toString() {
        return label + (tail.isEmpty() ? "" : " " + tail);
    }
}
