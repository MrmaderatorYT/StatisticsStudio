package com.ccs.statisticstudio.ui.autocomplete;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.text.Layout;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.TextView;

/**
 * Draws a {@link GhostHint} in gray right after the caret, on the caret's own line, the
 * way an IDE draws inlay parameter hints. Drawing happens after the text view has drawn
 * itself, so the text, the selection, the IME composition and copy/paste are untouched:
 * the hint exists only in pixels.
 */
public final class GhostTextRenderer {

    private final TextView view;
    private final TextPaint paint = new TextPaint();
    private final RectF bounds = new RectF();
    private GhostHint hint;
    private boolean drawn;
    private boolean pressed;
    private float downX;
    private float downY;

    public GhostTextRenderer(TextView view) {
        this.view = view;
    }

    public void setHint(GhostHint value) {
        boolean same = (hint == null && value == null)
                || (hint != null && value != null && hint.text.equals(value.text)
                && hint.highlightStart == value.highlightStart && hint.highlightEnd == value.highlightEnd);
        hint = value;
        if (!same) view.invalidate();
    }

    public GhostHint hint() {
        return hint;
    }

    public void draw(Canvas canvas) {
        drawn = false;
        GhostHint h = hint;
        Layout layout = view.getLayout();
        if (h == null || h.text.isEmpty() || layout == null || !view.isFocused()) return;
        int caret = view.getSelectionEnd();
        if (caret < 0 || caret != view.getSelectionStart() || caret > view.length()) return;

        int line = layout.getLineForOffset(caret);
        float x = layout.getPrimaryHorizontal(caret) + view.getCompoundPaddingLeft();
        float baseline = layout.getLineBaseline(line) + view.getExtendedPaddingTop() + verticalOffset(layout);

        paint.set(view.getPaint());
        int hintColor = view.getCurrentHintTextColor();
        int textColor = view.getCurrentTextColor();
        // A little space so the hint does not touch the caret.
        float startX = x + paint.measureText(" ") * 0.25f;

        canvas.save();
        int left = view.getScrollX() + view.getCompoundPaddingLeft();
        int right = view.getScrollX() + view.getWidth() - view.getCompoundPaddingRight();
        canvas.clipRect(left, view.getScrollY(), right, view.getScrollY() + view.getHeight());

        String text = h.text;
        float cursor = startX;
        if (h.hasHighlight()) {
            cursor = segment(canvas, text.substring(0, h.highlightStart), cursor, baseline, hintColor, false);
            int strong = Color.argb(0xC8, Color.red(textColor), Color.green(textColor), Color.blue(textColor));
            cursor = segment(canvas, text.substring(h.highlightStart, h.highlightEnd), cursor, baseline, strong, true);
            cursor = segment(canvas, text.substring(h.highlightEnd), cursor, baseline, hintColor, false);
        } else {
            cursor = segment(canvas, text, cursor, baseline, hintColor, false);
        }
        canvas.restore();

        android.graphics.Paint.FontMetrics fm = paint.getFontMetrics();
        bounds.set(startX, baseline + fm.ascent, cursor, baseline + fm.descent);
        drawn = true;
    }

    private float segment(Canvas canvas, String s, float x, float baseline, int color, boolean bold) {
        if (s.isEmpty()) return x;
        paint.setColor(color);
        paint.setFakeBoldText(bold);
        canvas.drawText(s, x, baseline, paint);
        float w = paint.measureText(s);
        paint.setFakeBoldText(false);
        return x + w;
    }

    /** True when ({@code x}, {@code y}) in view coordinates falls on the drawn hint. */
    public boolean hit(float x, float y) {
        if (!drawn || hint == null) return false;
        float cx = x + view.getScrollX();
        float cy = y + view.getScrollY();
        float slop = view.getResources().getDisplayMetrics().density * 8;
        return cx >= bounds.left - slop && cx <= bounds.right + slop
                && cy >= bounds.top - slop && cy <= bounds.bottom + slop;
    }

    /**
     * Watches a touch event the field has already handled and runs {@code onTap} after a
     * short tap that started and ended on the hint. The event is never consumed here, so
     * long-press (the paste and selection menu), the selection handles and caret placement
     * work on the hint's area exactly as they do on the rest of the field.
     */
    public void trackTouch(MotionEvent event, Runnable onTap) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = hit(event.getX(), event.getY());
                downX = event.getX();
                downY = event.getY();
                break;
            case MotionEvent.ACTION_MOVE: {
                if (!pressed) break;
                float slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
                if (Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop) pressed = false;
                break;
            }
            case MotionEvent.ACTION_UP: {
                boolean tap = pressed && hit(event.getX(), event.getY())
                        && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()
                        && !view.hasSelection();
                pressed = false;
                // Posted, so the caret the field just placed is settled and the hint follows it.
                if (tap) view.post(onTap);
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                break;
            default:
                break;
        }
    }

    /** The offset TextView adds to center its text vertically; not exposed by the framework. */
    private float verticalOffset(Layout layout) {
        int gravity = view.getGravity() & Gravity.VERTICAL_GRAVITY_MASK;
        if (gravity == Gravity.TOP) return 0;
        int box = view.getMeasuredHeight() - view.getExtendedPaddingTop() - view.getExtendedPaddingBottom();
        int textHeight = layout.getHeight();
        if (textHeight >= box) return 0;
        return gravity == Gravity.BOTTOM ? box - textHeight : (box - textHeight) / 2f;
    }
}
