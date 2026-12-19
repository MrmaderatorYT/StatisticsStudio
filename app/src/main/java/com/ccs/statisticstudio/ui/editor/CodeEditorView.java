package com.ccs.statisticstudio.ui.editor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatEditText;

import com.ccs.statisticstudio.theme.ThemeManager;
import com.ccs.statisticstudio.ui.autocomplete.AssistTarget;
import com.ccs.statisticstudio.ui.autocomplete.GhostHint;
import com.ccs.statisticstudio.ui.autocomplete.GhostTextRenderer;

/**
 * Monospace code editor with an integrated line-number gutter,
 * tab key indentation, and real-time syntax highlighting for .do files.
 */
public class CodeEditorView extends AppCompatEditText implements AssistTarget {

    private final Paint lineNumPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gutterLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gutterBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect lineBoundsRect = new Rect();

    private int gutterWidth = 0;
    private int prevLineCount = -1;
    private float density = 1.0f;
    private DoFileHighlighter highlighter;
    /** Draws the gray parameter hint after the caret; set up lazily, see {@link #ghost()}. */
    private GhostTextRenderer ghostHints;
    private AssistListener assistListener;
    private boolean ghostPressed;

    public CodeEditorView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public CodeEditorView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CodeEditorView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        setTypeface(Typeface.MONOSPACE);

        // Configure gutter paints
        updateGutterColors();

        lineNumPaint.setTextAlign(Paint.Align.RIGHT);
        gutterLinePaint.setStyle(Paint.Style.STROKE);
        gutterLinePaint.setStrokeWidth(1.0f * density);

        // Calculate initial padding
        updateGutterWidth(1);

        // Attach syntax highlighter
        highlighter = new DoFileHighlighter(DoFileHighlighter.SyntaxColors.fromContext(context));
        highlighter.attach(this);
    }

    public void updateGutterColors() {
        boolean dark = ThemeManager.isDarkMode(getContext());
        ThemeManager.AppTheme theme = ThemeManager.getTheme(getContext());

        if (theme == ThemeManager.AppTheme.CLASSIC) {
            lineNumPaint.setColor(Color.parseColor("#64748B"));
            gutterLinePaint.setColor(Color.parseColor("#CBD5E1"));
            gutterBgPaint.setColor(Color.parseColor("#F8FAFC"));
        } else if (!dark) {
            lineNumPaint.setColor(Color.parseColor("#74777F"));
            gutterLinePaint.setColor(Color.parseColor("#E0E2EC"));
            gutterBgPaint.setColor(Color.parseColor("#F1F3F9"));
        } else if (theme == ThemeManager.AppTheme.AMOLED) {
            lineNumPaint.setColor(Color.parseColor("#6E7179"));
            gutterLinePaint.setColor(Color.parseColor("#1F1F1F"));
            gutterBgPaint.setColor(Color.parseColor("#050505"));
        } else {
            // Dark M3
            lineNumPaint.setColor(Color.parseColor("#8E9199"));
            gutterLinePaint.setColor(Color.parseColor("#33363D"));
            gutterBgPaint.setColor(Color.parseColor("#15181E"));
        }
        lineNumPaint.setTypeface(Typeface.MONOSPACE);
        lineNumPaint.setTextSize(getTextSize() * 0.85f);
    }

    public void refreshSyntaxHighlighting() {
        updateGutterColors();
        highlighter = new DoFileHighlighter(DoFileHighlighter.SyntaxColors.fromContext(getContext()));
        Editable text = getText();
        if (text != null) {
            highlighter.highlight(text);
        }
        invalidate();
    }

    private void updateGutterWidth(int lineCount) {
        if (lineCount == prevLineCount) return;
        prevLineCount = lineCount;

        int digits = Math.max(2, String.valueOf(lineCount).length());
        float charWidth = lineNumPaint.measureText("0");
        gutterWidth = (int) (charWidth * digits + 20 * density);

        int padLeft = gutterWidth + (int) (10 * density);
        if (getPaddingLeft() != padLeft) {
            setPadding(padLeft, getPaddingTop(), getPaddingRight(), getPaddingBottom());
        }
    }

    @Override
    public void setTextSize(float size) {
        super.setTextSize(size);
        lineNumPaint.setTextSize(getTextSize() * 0.85f);
        prevLineCount = -1; // force recalculation
        updateGutterWidth(Math.max(1, getLineCount()));
        invalidate();
    }

    @Override
    public void setTextSize(int unit, float size) {
        super.setTextSize(unit, size);
        lineNumPaint.setTextSize(getTextSize() * 0.85f);
        prevLineCount = -1;
        updateGutterWidth(Math.max(1, getLineCount()));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Layout layout = getLayout();
        if (layout != null) {
            int lineCount = layout.getLineCount();
            updateGutterWidth(lineCount);

            // Draw gutter background
            float scrollY = getScrollY();
            float height = getHeight();
            canvas.drawRect(0, scrollY, gutterWidth, scrollY + height, gutterBgPaint);

            // Draw gutter separator line
            float lineX = gutterWidth - 1;
            canvas.drawLine(lineX, scrollY, lineX, scrollY + height, gutterLinePaint);

            CharSequence text = getText();
            int currentLogicalLine = 1;

            int firstLine = layout.getLineForVertical(getScrollY());
            int lastLine = layout.getLineForVertical(getScrollY() + getHeight());

            // Count logical lines up to firstLine
            if (text != null) {
                int startOffset = layout.getLineStart(firstLine);
                for (int i = 0; i < startOffset && i < text.length(); i++) {
                    if (text.charAt(i) == '\n') {
                        currentLogicalLine++;
                    }
                }
            }

            // Draw line numbers
            for (int i = firstLine; i <= lastLine && i < lineCount; i++) {
                int lineStart = layout.getLineStart(i);
                boolean isLogicalStart = (i == 0) || (text != null && lineStart > 0 && text.charAt(lineStart - 1) == '\n');

                if (isLogicalStart) {
                    int baseline = layout.getLineBaseline(i);
                    float drawX = gutterWidth - (8 * density);
                    canvas.drawText(String.valueOf(currentLogicalLine), drawX, baseline, lineNumPaint);
                    currentLogicalLine++;
                }
            }
        }

        super.onDraw(canvas);
        if (ghostHints != null) ghostHints.draw(canvas);
    }

    private GhostTextRenderer ghost() {
        if (ghostHints == null) ghostHints = new GhostTextRenderer(this);
        return ghostHints;
    }

    @Override
    public void setGhostHint(GhostHint hint) {
        ghost().setHint(hint);
    }

    @Override
    public GhostHint getGhostHint() {
        return ghostHints == null ? null : ghostHints.hint();
    }

    @Override
    public void setAssistListener(AssistListener listener) {
        assistListener = listener;
    }

    @Override
    protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        if (assistListener != null) assistListener.onAssistSelectionChanged();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (assistListener != null && assistListener.onAssistKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (assistListener != null && ghostHints != null) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN && ghostHints.hit(event.getX(), event.getY())) {
                ghostPressed = true;
                return true;
            }
            if (ghostPressed) {
                if (action == MotionEvent.ACTION_UP) {
                    ghostPressed = false;
                    if (ghostHints.hit(event.getX(), event.getY())) {
                        performClick();
                        assistListener.onGhostTapped();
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

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Tab key inserts 4 spaces for clean indentation
        if (keyCode == KeyEvent.KEYCODE_TAB) {
            int start = getSelectionStart();
            int end = getSelectionEnd();
            if (start >= 0 && end >= start) {
                getText().replace(start, end, "    ");
                setSelection(start + 4);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }
}
