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
import com.ccs.statisticstudio.ui.graphexport.GraphSettings;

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
 *
 * <p>The renderer's text sizes and margins are pixels chosen for a {@link #REFERENCE_DENSITY}
 * screen. On a coarser screen the graph is laid out on a proportionally larger canvas and
 * scaled down, otherwise the margins alone would fill a card whose height is in dp.
 */
public class MultiLayerChartView extends View {

    /** Screen density (320 dpi) at which the renderer's pixel sizes look right as they are. */
    static final float REFERENCE_DENSITY = 2f;

    private GraphSpec spec;
    private GraphPalette palette;
    /** {@link GraphSettings#getVersion()} the palette was built at. */
    private int paletteVersion = -1;

    private final ScaleGestureDetector scaleDetector;
    private float scaleFactor = 1.0f;
    private float posX = 0f;
    private float posY = 0f;
    private float lastTouchX;
    private float lastTouchY;
    private boolean dragging;
    private boolean interactive = true;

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

    /**
     * The palette for the active app theme and the user's graph rendering settings
     * (scheme, background, grid, line width, font scale, legend, antialiasing).
     */
    public static GraphPalette paletteFor(Context context) {
        return GraphSettings.palette(context);
    }

    public void setSpec(GraphSpec spec) {
        this.spec = spec;
        refreshPalette();
        resetTransform();
        invalidate();
    }

    /** Re-reads the rendering settings, e.g. after the user changed them. */
    public void refreshPalette() {
        this.palette = paletteFor(getContext());
        this.paletteVersion = GraphSettings.getVersion();
    }

    public GraphPalette getPalette() {
        return palette;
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

    /**
     * Whether touches zoom and pan the graph. A preview passes {@code false}: the view then
     * leaves every touch to its parent, which can scroll or open the graph full size.
     */
    public void setInteractive(boolean interactive) {
        this.interactive = interactive;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!interactive) return false;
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

        if (paletteVersion != GraphSettings.getVersion()) refreshPalette();

        canvas.save();
        canvas.translate(posX, posY);
        canvas.scale(scaleFactor, scaleFactor, w / 2f, h / 2f);
        renderScaled(canvas, w, h);
        canvas.restore();
    }

    /**
     * How much the drawing is scaled down on a screen of {@code density}: 1 at
     * {@link #REFERENCE_DENSITY} and above, proportionally less below it.
     */
    static float renderScale(float density) {
        if (!(density > 0f)) return 1f;
        return Math.min(1f, density / REFERENCE_DENSITY);
    }

    /** Draws the graph into {@code w x h} view pixels, compensating for a low-density screen. */
    private void renderScaled(Canvas canvas, int w, int h) {
        float k = renderScale(getResources().getDisplayMetrics().density);
        if (k < 1f) canvas.scale(k, k);
        GraphRenderer.render(spec, new CanvasGraphSurface(canvas, palette.antialias), palette, w / k, h / k);
    }

    /** Renders the graph at its natural scale into a bitmap, for sharing as PNG. */
    public Bitmap captureBitmap() {
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        renderScaled(new Canvas(bitmap), w, h);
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
