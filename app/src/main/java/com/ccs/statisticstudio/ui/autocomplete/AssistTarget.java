package com.ccs.statisticstudio.ui.autocomplete;

import android.view.KeyEvent;

/**
 * A text field that can show the inline parameter hint and lets an
 * {@link AutocompleteController} see keys, caret moves and taps on the hint before the
 * field acts on them. Implemented by the console input and the do-file editor.
 */
public interface AssistTarget {

    interface AssistListener {
        /** Offered every key event first; return true to consume it. */
        boolean onAssistKey(KeyEvent event);

        void onAssistSelectionChanged();

        void onGhostTapped();
    }

    /** Shows {@code hint} after the caret, or clears it when null. Never changes the text. */
    void setGhostHint(GhostHint hint);

    GhostHint getGhostHint();

    void setAssistListener(AssistListener listener);
}
