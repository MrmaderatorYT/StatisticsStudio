package com.ccs.statisticstudio.ui.autocomplete;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Layout;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

import java.util.Collections;
import java.util.List;

/**
 * Wires the completion engine to a text field: keeps the gray parameter hint after the
 * caret up to date, opens the completion list while a word is typed (or on Ctrl+Space and
 * Tab), shows parameter info on Ctrl+P, and applies what the user accepts.
 *
 * <p>Keys reach the controller before the field: with the list open, Up/Down move through
 * it, Enter/Tab accept and Esc closes it; otherwise Tab or Right at the end of the line
 * accepts the hint in the console (in the editor only Tab, and only for a hint that
 * finishes a word), and the field's own handling (history, indentation) is left alone.
 *
 * <p>For the do-file editor only the line holding the caret is analysed.
 */
public final class AutocompleteController implements AssistTarget.AssistListener, TextWatcher {

    private static final int PAGE = 5;

    private final EditText edit;
    private final AssistTarget target;
    private final boolean multiLine;
    private final AutocompleteEngine engine;
    private final AutocompletePopup popup;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable updateTask = this::runUpdate;

    private boolean enabled;
    private boolean applying;
    private boolean typed;
    private char lastTyped;
    private boolean pendingTyping;
    private boolean explicitRequest;
    private boolean infoMode;
    private int consumedKeyCode = -1;
    private List<CompletionItem> shownItems = Collections.emptyList();
    private ParameterInfo shownInfo;

    private final ViewTreeObserver.OnGlobalFocusChangeListener focusListener = (oldFocus, newFocus) -> {
        if (oldFocus == AutocompleteController.this.edit() && newFocus != oldFocus) hideAll();
    };
    private final ViewTreeObserver.OnGlobalLayoutListener layoutListener = this::reposition;
    /** A menu, dialog or another app taking window focus closes the list. */
    private final ViewTreeObserver.OnWindowFocusChangeListener windowFocusListener = hasFocus -> {
        if (!hasFocus) dismiss();
    };
    private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::reposition;

    private AutocompleteController(EditText edit, boolean multiLine) {
        this.edit = edit;
        this.target = (AssistTarget) edit;
        this.multiLine = multiLine;
        Context ctx = edit.getContext();
        this.engine = new AutocompleteEngine(CommandSignatures.get(), new AndroidDataSource(ctx),
                AutocompleteSettings.usage(ctx));
        this.popup = new AutocompletePopup(ctx, new AutocompletePopup.Listener() {
            @Override
            public void onItemChosen(CompletionItem item) {
                accept(item);
            }

            @Override
            public boolean onItemHelp(CompletionItem item) {
                return openHelpFor(item);
            }
        });
        this.enabled = AutocompleteSettings.isEnabled(ctx);
        engine.setUkrainian(isUkrainian());
    }

    /**
     * Attaches completion to {@code edit}, which has to be an {@link AssistTarget}
     * ({@link CommandInputView} or the do-file editor).
     */
    public static AutocompleteController attach(EditText edit, boolean multiLine) {
        if (!(edit instanceof AssistTarget)) {
            throw new IllegalArgumentException("the field cannot draw hints: " + edit.getClass().getName());
        }
        AutocompleteController c = new AutocompleteController(edit, multiLine);
        edit.addTextChangedListener(c);
        c.target.setAssistListener(c);
        edit.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                c.addTreeListeners();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                c.removeTreeListeners(v.getViewTreeObserver());
                c.hideAll();
            }
        });
        if (edit.isAttachedToWindow()) c.addTreeListeners();
        return c;
    }

    private EditText edit() {
        return edit;
    }

    private void addTreeListeners() {
        ViewTreeObserver vto = edit.getViewTreeObserver();
        vto.addOnGlobalFocusChangeListener(focusListener);
        vto.addOnGlobalLayoutListener(layoutListener);
        vto.addOnScrollChangedListener(scrollListener);
        vto.addOnWindowFocusChangeListener(windowFocusListener);
    }

    private void removeTreeListeners(ViewTreeObserver vto) {
        if (!vto.isAlive()) return;
        vto.removeOnGlobalFocusChangeListener(focusListener);
        vto.removeOnGlobalLayoutListener(layoutListener);
        vto.removeOnScrollChangedListener(scrollListener);
        vto.removeOnWindowFocusChangeListener(windowFocusListener);
    }

    private boolean isUkrainian() {
        return "uk".equals(edit.getResources().getConfiguration().getLocales().get(0).getLanguage());
    }

    // ---- public controls ------------------------------------------------------------

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean value) {
        enabled = value;
        if (!value) hideAll();
        else schedule(false);
    }

    /** Re-reads the on/off setting, e.g. after it was changed on another screen. */
    public void refreshSettings() {
        engine.setUkrainian(isUkrainian());
        setEnabled(AutocompleteSettings.isEnabled(edit.getContext()));
    }

    /** Closes the list and the parameter info; the inline hint stays. */
    public void dismiss() {
        handler.removeCallbacks(updateTask);
        infoMode = false;
        popup.dismiss();
    }

    /** Remembers the command that was run so it ranks higher next time. */
    public void onCommandSubmitted(String line) {
        engine.recordCommandLine(line);
        AutocompleteSettings.saveUsage(edit.getContext());
        hideAll();
    }

    /**
     * Keys an activity sees before the focused view. Ctrl+P is a global shortcut in the
     * console, so the activity asks here first: inside a command it means parameter info.
     */
    public boolean handlePriorityKey(KeyEvent event) {
        if (!enabled || !edit.hasFocus()) return false;
        int code = event.getKeyCode();
        if ((code == KeyEvent.KEYCODE_PAGE_UP || code == KeyEvent.KEYCODE_PAGE_DOWN)
                && (code == consumedKeyCode || (popup.isShowing() && popup.hasItems()))) {
            // The console scrolls its output with these; with the list open they page it.
            return onAssistKey(event);
        }
        if (event.getAction() == KeyEvent.ACTION_UP && code == consumedKeyCode && code == KeyEvent.KEYCODE_P) {
            consumedKeyCode = -1;
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_P
                && (event.isCtrlPressed() || event.isMetaPressed())
                && !currentLine().text.trim().isEmpty()) {
            consumedKeyCode = code;
            toggleInfo();
            return true;
        }
        return false;
    }

    // ---- text and caret -------------------------------------------------------------

    @Override
    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
    }

    @Override
    public void onTextChanged(CharSequence s, int start, int before, int count) {
        if (applying) return;
        typed = count > before;
        if (count > 0 && start + count <= s.length()) lastTyped = s.charAt(start + count - 1);
    }

    @Override
    public void afterTextChanged(Editable s) {
        if (!applying) schedule(true);
    }

    @Override
    public void onAssistSelectionChanged() {
        if (!applying) schedule(false);
    }

    private void schedule(boolean fromTyping) {
        pendingTyping |= fromTyping;
        handler.removeCallbacks(updateTask);
        handler.post(updateTask);
    }

    private void runNow() {
        handler.removeCallbacks(updateTask);
        runUpdate();
    }

    private void runUpdate() {
        boolean typing = pendingTyping && typed;
        pendingTyping = false;
        typed = false;
        if (!enabled || !edit.hasFocus() || !edit.isAttachedToWindow()) {
            hideAll();
            return;
        }
        int s = edit.getSelectionStart();
        int e = edit.getSelectionEnd();
        if (s < 0 || s != e) {
            hideAll();
            return;
        }
        Line line = currentLine();
        target.setGhostHint(engine.ghost(line.text, line.caret));

        boolean boundary = typing && (Character.isWhitespace(lastTyped) || lastTyped == ',' || lastTyped == '('
                || lastTyped == '"' || lastTyped == '[');
        boolean auto = typing && engine.shouldAutoPopup(line.text, line.caret);
        boolean keepOpen = popup.isShowing() && popup.hasItems() && !boundary;
        boolean wasExplicit = explicitRequest;
        boolean want = wasExplicit || auto || keepOpen;
        explicitRequest = false;

        List<CompletionItem> items = want ? engine.complete(line.text, line.caret)
                : Collections.<CompletionItem>emptyList();
        if (!wasExplicit && items.size() == 1 && changesNothing(items.get(0), line.text)) {
            // The only suggestion is what is already there: nothing to offer.
            items = Collections.emptyList();
        }
        ParameterInfo info = (want || infoMode) ? engine.parameterInfo(line.text, line.caret) : null;
        if (infoMode && info == null) infoMode = false;

        if (!items.isEmpty() || infoMode) {
            showPopup(items, info);
        } else {
            popup.dismiss();
        }
    }

    private static boolean wouldChange(List<CompletionItem> items, String line) {
        for (CompletionItem item : items) {
            if (!changesNothing(item, line)) return true;
        }
        return false;
    }

    private static boolean changesNothing(CompletionItem item, String line) {
        int start = Math.max(0, Math.min(item.replaceStart, line.length()));
        int end = Math.max(start, Math.min(item.replaceEnd, line.length()));
        String existing = line.substring(start, end);
        return existing.equals(item.insertText) || existing.equals(item.insertText.trim());
    }

    private void showPopup(List<CompletionItem> items, ParameterInfo info) {
        shownItems = items;
        shownInfo = info;
        Layout layout = edit.getLayout();
        int caret = Math.max(0, edit.getSelectionEnd());
        int x = 0;
        int top = 0;
        int bottom = edit.getHeight();
        if (layout != null && multiLine) {
            int ln = layout.getLineForOffset(caret);
            x = (int) (layout.getPrimaryHorizontal(caret) + edit.getCompoundPaddingLeft() - edit.getScrollX());
            top = layout.getLineTop(ln) + edit.getExtendedPaddingTop() - edit.getScrollY();
            bottom = layout.getLineBottom(ln) + edit.getExtendedPaddingTop() - edit.getScrollY();
        }
        popup.show(edit, x, top, bottom, items, info, !multiLine);
    }

    private void reposition() {
        if (popup.isShowing() && edit.isAttachedToWindow()) showPopup(shownItems, shownInfo);
    }

    private void hideAll() {
        handler.removeCallbacks(updateTask);
        infoMode = false;
        target.setGhostHint(null);
        popup.dismiss();
    }

    // ---- keys -----------------------------------------------------------------------

    @Override
    public boolean onAssistKey(KeyEvent event) {
        if (!enabled) return false;
        int code = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (code == consumedKeyCode) {
                consumedKeyCode = -1;
                return true;
            }
            return false;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        boolean handled = handleKeyDown(event);
        if (handled) consumedKeyCode = code;
        return handled;
    }

    private boolean handleKeyDown(KeyEvent event) {
        int code = event.getKeyCode();
        boolean ctrl = event.isCtrlPressed() || event.isMetaPressed();
        if (ctrl && code == KeyEvent.KEYCODE_SPACE) {
            explicitRequest = true;
            runNow();
            return true;
        }
        if (ctrl && code == KeyEvent.KEYCODE_P) {
            toggleInfo();
            return true;
        }
        if (ctrl || event.isAltPressed()) return false;

        boolean listOpen = popup.isShowing() && popup.hasItems();
        if (listOpen) {
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    popup.moveSelection(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    popup.moveSelection(1);
                    return true;
                case KeyEvent.KEYCODE_PAGE_UP:
                    popup.moveSelection(-PAGE);
                    return true;
                case KeyEvent.KEYCODE_PAGE_DOWN:
                    popup.moveSelection(PAGE);
                    return true;
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                case KeyEvent.KEYCODE_TAB:
                    if (event.isShiftPressed()) break;
                    accept(popup.selectedItem());
                    return true;
                default:
                    break;
            }
        }
        if (code == KeyEvent.KEYCODE_ESCAPE && popup.isShowing()) {
            dismiss();
            return true;
        }

        GhostHint g = target.getGhostHint();
        if (g != null && !event.isShiftPressed() && acceptsGhost(g, code)) {
            acceptGhost();
            return true;
        }
        if (code == KeyEvent.KEYCODE_TAB && !event.isShiftPressed()) {
            Line line = currentLine();
            if (!multiLine) {
                // The console has nothing else to do with Tab: always complete.
                explicitRequest = true;
                runNow();
                return true;
            }
            // In the editor Tab indents, unless there is a word to complete: one that is
            // already whole ("summarize" at the end of a line) leaves Tab to indent.
            LineContext ctx = engine.analyze(line.text, line.caret);
            if (!ctx.partial().isEmpty() && wouldChange(engine.complete(line.text, line.caret), line.text)) {
                explicitRequest = true;
                runNow();
                return true;
            }
        }
        return false;
    }

    /** Whether {@code code} accepts the inline hint; see {@link GhostHint#acceptedBy}. */
    private boolean acceptsGhost(GhostHint g, int code) {
        if (code == KeyEvent.KEYCODE_TAB) return g.acceptedBy(GhostHint.Key.TAB, multiLine, caretAtLineEnd());
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) return g.acceptedBy(GhostHint.Key.RIGHT, multiLine, caretAtLineEnd());
        return false;
    }

    private void toggleInfo() {
        if (infoMode && popup.isShowing()) {
            dismiss();
            return;
        }
        infoMode = true;
        runNow();
    }

    private boolean caretAtLineEnd() {
        Line l = currentLine();
        return l.caret == l.text.length();
    }

    // ---- accepting ------------------------------------------------------------------

    /** Opens a help page for a topic; the do-file editor routes it so examples come back into the script. */
    public interface HelpHandler {
        void openHelp(String topic);
    }

    private HelpHandler helpHandler;

    /**
     * Where a long press on a completion row sends its help page. By default the help
     * browser is started directly; null restores that.
     */
    public void setHelpHandler(HelpHandler handler) {
        this.helpHandler = handler;
    }

    /**
     * The help page behind a completion row: the command's own page for a command row,
     * otherwise the page of the command the row belongs to (an option, a variable, a file).
     */
    static String helpTopicFor(CompletionItem item, String lineText, int caret) {
        if (item == null) return null;
        if (item.kind == CompletionItem.Kind.COMMAND) {
            String own = com.ccs.statisticstudio.help.HelpCatalog.resolveName(item.label);
            if (own != null) return own;
        }
        return com.ccs.statisticstudio.help.HelpCatalog.topicAt(lineText, caret);
    }

    private boolean openHelpFor(CompletionItem item) {
        Line line = currentLine();
        String topic = helpTopicFor(item, line.text, line.caret);
        if (topic == null) return false;
        dismiss();
        if (helpHandler != null) {
            helpHandler.openHelp(topic);
        } else {
            com.ccs.statisticstudio.ui.help.HelpLauncher.openHelp(edit.getContext(), topic);
        }
        return true;
    }

    private void accept(CompletionItem item) {
        if (item == null) return;
        Line line = currentLine();
        apply(line.start, line.text.length(), item.replacement());
        engine.recordUse(item);
        AutocompleteSettings.saveUsage(edit.getContext());
        popup.dismiss();
        // Let the next slot open its own list (cd -> folders, a folder -> its files).
        String inserted = item.insertText;
        lastTyped = inserted.isEmpty() ? ' ' : inserted.charAt(inserted.length() - 1);
        typed = true;
        pendingTyping = true;
        runNow();
    }

    private void acceptGhost() {
        GhostHint g = target.getGhostHint();
        if (g == null) return;
        Line line = currentLine();
        if (g.accept != null) apply(line.start, line.text.length(), g.accept);
        explicitRequest = g.openPopup;
        typed = false;
        runNow();
    }

    @Override
    public void onGhostTapped() {
        if (!edit.hasFocus()) edit.requestFocus();
        InputMethodManager imm = (InputMethodManager) edit.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(edit, 0);
        acceptGhost();
    }

    /** Replaces part of the current line without disturbing anything outside it. */
    private void apply(int lineStart, int lineLength, Replacement r) {
        Editable text = edit.getText();
        if (text == null) return;
        int start = lineStart + Math.max(0, Math.min(r.start, lineLength));
        int end = lineStart + Math.max(0, Math.min(r.end, lineLength));
        applying = true;
        try {
            // A half-composed word would otherwise be committed again by the IME.
            BaseInputConnection.removeComposingSpans(text);
            text.replace(start, Math.max(start, end), r.text);
            int caret = lineStart + r.caret;
            edit.setSelection(Math.max(0, Math.min(caret, text.length())));
        } finally {
            applying = false;
        }
    }

    // ---- the line under the caret ---------------------------------------------------

    private static final class Line {
        final String text;
        final int start;
        final int caret;

        Line(String text, int start, int caret) {
            this.text = text;
            this.start = start;
            this.caret = caret;
        }
    }

    private Line currentLine() {
        CharSequence all = edit.getText() == null ? "" : edit.getText();
        int caret = Math.max(0, Math.min(edit.getSelectionEnd(), all.length()));
        if (!multiLine) return new Line(all.toString(), 0, caret);
        int start = caret;
        while (start > 0 && all.charAt(start - 1) != '\n') start--;
        int end = caret;
        while (end < all.length() && all.charAt(end) != '\n') end++;
        return new Line(all.subSequence(start, end).toString(), start, caret - start);
    }
}
