package com.ccs.statisticstudio.ui.autocomplete;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatEditText;

/**
 * The console's command field: a plain EditText that can also draw the inline parameter
 * hint after the caret and hand keys to the completion controller first.
 */
public class CommandInputView extends AppCompatEditText implements AssistTarget {

    private GhostTextRenderer ghost;
    private AssistListener listener;
    private boolean ghostPressed;

    public CommandInputView(@NonNull Context context) {
        super(context);
        ghost = new GhostTextRenderer(this);
    }

    public CommandInputView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        ghost = new GhostTextRenderer(this);
    }

    public CommandInputView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        ghost = new GhostTextRenderer(this);
    }

    @Override
    public void setGhostHint(GhostHint hint) {
        if (ghost != null) ghost.setHint(hint);
    }

    @Override
    public GhostHint getGhostHint() {
        return ghost == null ? null : ghost.hint();
    }

    @Override
    public void setAssistListener(AssistListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (ghost != null) ghost.draw(canvas);
    }

    @Override
    protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        // Called from the TextView constructor too, before the listener can exist.
        if (listener != null) listener.onAssistSelectionChanged();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (listener != null && listener.onAssistKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (listener != null && ghost != null) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN && ghost.hit(event.getX(), event.getY())) {
                ghostPressed = true;
                return true;
            }
            if (ghostPressed) {
                if (action == MotionEvent.ACTION_UP) {
                    ghostPressed = false;
                    if (ghost.hit(event.getX(), event.getY())) {
                        performClick();
                        listener.onGhostTapped();
                    }
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    ghostPressed = false;
                }
                return true;
            }
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
