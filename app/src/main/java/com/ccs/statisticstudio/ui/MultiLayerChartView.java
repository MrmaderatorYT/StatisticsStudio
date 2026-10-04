package com.ccs.statisticstudio.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.annotation.Nullable;

import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.TwowayBuilder;
import com.ccs.statisticstudio.theme.ThemeManager;

/**
 * Canvas view for a multi-layer {@code twoway} graph.
 *
 * <p>Unlike the single-plot {@link StatChartView}, this view holds a whole
 * {@link GraphSpec}: any number of stacked layers sharing one pair of axes. Drawing is
 * delegated to {@link GraphRenderer}, which is also what produces the SVG export, so the
 * two never drift apart.
 *
 * <p>Pinch-to-zoom and drag-to-pan are applied as a canvas transform rather than by
 * recomputing the axis ranges, which keeps interaction smooth on large scatter clouds.
 */
public class MultiLayerChartView extends View {

    private GraphSpec spec;
    private GraphPalette palette;

    private final ScaleGestureDetector scaleDetector;
    private float scaleFactor = 1.0f;
    private float posX = 0f;
    private float posY = 0f;
    private float lastTouchX;
    private float lastTouchY;
    private boolean dragging;

    public MultiLayerChartView(Context context) {
        this(context, null);
    }

    public MultiLayerChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        palette = paletteFor(context);
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        scaleFactor *= detector.getScaleFactor();
                        scaleFactor = Math.max(0.6f, Math.min(scaleFactor, 6.0f));
                        invalidate();
                        return true;
                    }
                });
    }

    /** Picks the palette matching the currently active app theme. */
    public static GraphPalette paletteFor(Context context) {
        return ThemeManager.isDarkMode(context) ? GraphPalette.dark() : GraphPalette.light();
    }

    public void setSpec(GraphSpec spec) {
        this.spec = spec;
        this.palette = paletteFor(getContext());
        resetTransform();
        invalidate();
    }

    public GraphSpec getSpec() {
        return spec;
    }

    public void resetTransform() {
        scaleFactor = 1.0f;
        posX = 0f;
        posY = 0f;
        invalidate();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                dragging = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragging && !scaleDetector.isInProgress()) {
                    posX += event.getX() - lastTouchX;
                    posY += event.getY() - lastTouchY;
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                    invalidate();
                }
                break;
            case MotionEvent.ACTION_UP:
                dragging = false;
                performClick();
                break;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
            default:
                break;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.save();
        canvas.translate(posX, posY);
        canvas.scale(scaleFactor, scaleFactor, w / 2f, h / 2f);
        GraphRenderer.render(spec, new CanvasGraphSurface(canvas), palette, w, h);
        canvas.restore();
    }

    /** Renders the graph at its natural scale into a bitmap, for sharing as PNG. */
    public Bitmap captureBitmap() {
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        GraphRenderer.render(spec, new CanvasGraphSurface(canvas), palette, w, h);
        return bitmap;
    }

    /**
     * Renders the graph as SVG markup at publication size, independent of the current
     * zoom and of the device's screen dimensions.
     */
    public String exportSvg() {
        return TwowayBuilder.toSvg(spec, palette, 900f, 620f);
    }
}
