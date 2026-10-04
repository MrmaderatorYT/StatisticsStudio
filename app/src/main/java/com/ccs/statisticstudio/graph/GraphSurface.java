package com.ccs.statisticstudio.graph;

/**
 * The drawing primitives {@link GraphRenderer} needs.
 *
 * <p>Two implementations exist: one backed by an Android {@code Canvas} for the on-screen
 * chart, and one that emits SVG markup for export. Because both go through the same
 * renderer, an exported figure is laid out identically to the one the user just looked
 * at — there is no second, drifting copy of the plotting logic.
 *
 * <p>Colours are packed ARGB integers, matching {@code android.graphics.Color}.
 */
public interface GraphSurface {

    /** Horizontal placement of text relative to the anchor point. */
    enum Align {
        LEFT, CENTER, RIGHT
    }

    /** Fills the whole drawing area. */
    void background(int color);

    void line(float x1, float y1, float x2, float y2, int color, float width, boolean dashed);

    /** Draws an open path through the given points. */
    void polyline(float[] xs, float[] ys, int color, float width);

    /** Fills a closed path; {@code alpha} is 0..1. */
    void polygon(float[] xs, float[] ys, int color, float alpha);

    void circle(float cx, float cy, float radius, int color, boolean filled);

    void rect(float left, float top, float right, float bottom, int fillColor, int strokeColor, float strokeWidth);

    /**
     * Draws a single line of text.
     *
     * @param rotationDegrees rotation about the anchor point, used for the y-axis title
     */
    void text(String value, float x, float y, int color, float size, Align align, boolean bold, float rotationDegrees);

    /** Advance width of {@code value} at {@code size}, used to lay out the legend. */
    float measureText(String value, float size);
}
