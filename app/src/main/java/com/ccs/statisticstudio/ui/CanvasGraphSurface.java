package com.ccs.statisticstudio.ui;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

import com.ccs.statisticstudio.graph.GraphSurface;

/**
 * Adapts an Android {@link Canvas} to the renderer's {@link GraphSurface} contract, so
 * the on-screen chart and the SVG export are produced by the very same layout code.
 */
public class CanvasGraphSurface implements GraphSurface {

    private final Canvas canvas;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dash = new DashPathEffect(new float[]{8f, 8f}, 0f);

    public CanvasGraphSurface(Canvas canvas) {
        this(canvas, true);
    }

    /** @param antialias false draws hard pixel edges, as the rendering settings allow */
    public CanvasGraphSurface(Canvas canvas, boolean antialias) {
        this.canvas = canvas;
        stroke.setStyle(Paint.Style.STROKE);
        fill.setStyle(Paint.Style.FILL);
        stroke.setAntiAlias(antialias);
        fill.setAntiAlias(antialias);
        textPaint.setAntiAlias(antialias);
    }

    @Override
    public void background(int color) {
        // A transparent background must paint nothing: drawing it would either be a no-op
        // or, with another blend mode, wipe what the view's parent drew. A bitmap created
        // for export starts fully transparent, so skipping keeps its alpha channel intact.
        if (((color >>> 24) & 0xFF) == 0) return;
        canvas.drawColor(color);
    }

    @Override
    public void line(float x1, float y1, float x2, float y2, int color, float width, boolean dashed) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        stroke.setPathEffect(dashed ? dash : null);
        canvas.drawLine(x1, y1, x2, y2, stroke);
        stroke.setPathEffect(null);
    }

    @Override
    public void polyline(float[] xs, float[] ys, int color, float width) {
        int n = Math.min(xs.length, ys.length);
        if (n < 2) return;
        Path path = new Path();
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) {
            path.lineTo(xs[i], ys[i]);
        }
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawPath(path, stroke);
    }

    @Override
    public void polygon(float[] xs, float[] ys, int color, float alpha) {
        int n = Math.min(xs.length, ys.length);
        if (n < 3) return;
        Path path = new Path();
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) {
            path.lineTo(xs[i], ys[i]);
        }
        path.close();
        fill.setColor(color);
        fill.setAlpha(Math.max(0, Math.min(255, Math.round(alpha * 255f))));
        canvas.drawPath(path, fill);
        fill.setAlpha(255);
    }

    @Override
    public void circle(float cx, float cy, float radius, int color, boolean filled) {
        if (filled) {
            fill.setColor(color);
            canvas.drawCircle(cx, cy, radius, fill);
        } else {
            stroke.setColor(color);
            stroke.setStrokeWidth(1.5f);
            canvas.drawCircle(cx, cy, radius, stroke);
        }
    }

    @Override
    public void rect(float left, float top, float right, float bottom,
                     int fillColor, int strokeColor, float strokeWidth) {
        if (fillColor != 0) {
            fill.setColor(fillColor);
            canvas.drawRect(left, top, right, bottom, fill);
        }
        if (strokeColor != 0) {
            stroke.setColor(strokeColor);
            stroke.setStrokeWidth(strokeWidth);
            stroke.setPathEffect(null);
            canvas.drawRect(left, top, right, bottom, stroke);
        }
    }

    @Override
    public void text(String value, float x, float y, int color, float size,
                     Align align, boolean bold, float rotationDegrees) {
        if (value == null || value.isEmpty()) return;
        textPaint.setColor(color);
        textPaint.setTextSize(size);
        textPaint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        textPaint.setTextAlign(toPaintAlign(align));

        if (rotationDegrees != 0f) {
            canvas.save();
            canvas.rotate(rotationDegrees, x, y);
            canvas.drawText(value, x, y, textPaint);
            canvas.restore();
        } else {
            canvas.drawText(value, x, y, textPaint);
        }
    }

    @Override
    public float measureText(String value, float size) {
        if (value == null) return 0f;
        textPaint.setTextSize(size);
        textPaint.setTypeface(Typeface.DEFAULT);
        return textPaint.measureText(value);
    }

    private static Paint.Align toPaintAlign(Align align) {
        switch (align) {
            case CENTER: return Paint.Align.CENTER;
            case RIGHT: return Paint.Align.RIGHT;
            default: return Paint.Align.LEFT;
        }
    }
}
