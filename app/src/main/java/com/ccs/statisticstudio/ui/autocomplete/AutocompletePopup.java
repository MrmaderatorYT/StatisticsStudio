package com.ccs.statisticstudio.ui.autocomplete;

import android.content.Context;
import android.text.Editable;
import android.text.Layout;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListPopupWindow;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Attaches a tap-to-insert suggestion popup to an {@link EditText}. The popup follows the
 * cursor line and offers command names in command position and variable names elsewhere.
 */
public final class AutocompletePopup {

    /** Supplies the active dataset's variable names on demand. */
    public interface VariableSource {
        Collection<String> variables();
    }

    private static final int LIMIT = 8;

    private final EditText editor;
    private final VariableSource source;
    private final ListPopupWindow popup;
    private final ArrayAdapter<String> adapter;
    private AutocompleteEngine.Result current;
    private boolean applying;
    private boolean enabled = true;

    private AutocompletePopup(EditText editor, VariableSource source) {
        this.editor = editor;
        this.source = source;
        Context ctx = editor.getContext();
        adapter = new ArrayAdapter<>(ctx, android.R.layout.simple_list_item_1);
        popup = new ListPopupWindow(ctx);
        popup.setAdapter(adapter);
        popup.setAnchorView(editor);
        popup.setModal(false);
        popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NEEDED);
        popup.setWidth((int) (220 * ctx.getResources().getDisplayMetrics().density));
        popup.setOnItemClickListener((parent, view, position, id) -> {
            String choice = adapter.getItem(position);
            if (choice != null) insert(choice);
        });
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!applying) refresh();
            }
        });
        editor.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) dismiss();
        });
    }

    public static AutocompletePopup attach(EditText editor, VariableSource source) {
        return new AutocompletePopup(editor, source);
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) dismiss();
    }

    public boolean isShowing() {
        return popup.isShowing();
    }

    public void dismiss() {
        if (popup.isShowing()) popup.dismiss();
    }

    /** Inserts the first suggestion, if any; returns true when something was inserted. */
    public boolean acceptFirst() {
        refreshResult(1);
        if (current != null && !current.suggestions.isEmpty()) {
            insert(current.suggestions.get(0));
            return true;
        }
        return false;
    }

    private void refreshResult(int minPrefix) {
        Collection<String> vars;
        try {
            vars = source != null ? source.variables() : null;
        } catch (RuntimeException e) {
            vars = null;
        }
        if (vars == null) vars = Collections.emptyList();
        current = AutocompleteEngine.complete(editor.getText().toString(),
                editor.getSelectionStart(), vars, minPrefix, LIMIT);
    }

    private void refresh() {
        if (!enabled || !editor.hasFocus() || editor.getWindowToken() == null) {
            dismiss();
            return;
        }
        refreshResult(1);
        List<String> list = current.suggestions;
        if (list.isEmpty()) {
            dismiss();
            return;
        }
        adapter.clear();
        adapter.addAll(list);
        adapter.notifyDataSetChanged();
        positionAtCursor();
        if (!popup.isShowing()) popup.show();
    }

    private void positionAtCursor() {
        Layout layout = editor.getLayout();
        if (layout == null) return;
        int pos = Math.max(0, editor.getSelectionStart());
        int line = layout.getLineForOffset(pos);
        int x = (int) layout.getPrimaryHorizontal(pos) + editor.getCompoundPaddingLeft()
                - editor.getScrollX();
        int baseline = layout.getLineBottom(line) + editor.getCompoundPaddingTop() - editor.getScrollY();
        popup.setHorizontalOffset(Math.max(0, x));
        // ListPopupWindow is anchored below the view; move it up to the cursor line for
        // multi-line editors. Single-line inputs keep the default (below the field).
        if (editor.getLineCount() > 1) {
            popup.setVerticalOffset(baseline - editor.getHeight());
        } else {
            popup.setVerticalOffset(0);
        }
    }

    private void insert(String choice) {
        if (current == null) return;
        String text = editor.getText().toString();
        if (current.end > text.length()) return;
        String next = current.apply(text, choice);
        int cursor = current.cursorAfter(text, choice);
        applying = true;
        try {
            int tail = text.length() - current.end;
            editor.getText().replace(current.start, current.end,
                    next.substring(current.start, next.length() - tail));
            editor.setSelection(Math.min(cursor, editor.getText().length()));
        } finally {
            applying = false;
        }
        dismiss();
    }
}
