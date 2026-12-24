package com.ccs.statisticstudio.graph;

/**
 * Draws onto part of another surface: every coordinate is shifted by a fixed offset and
 * the background is left alone. This is what lets a whole graph be painted as one panel
 * of a larger one without knowing it.
 */
class OffsetSurface implements GraphSurface {

    private final GraphSurface target;
    private final float dx;
    private final float dy;

    OffsetSurface(GraphSurface target, float dx, float dy) {
        this.target = target;
        this.dx = dx;
        this.dy = dy;
    }

    @Override
    public void background(int color) {
        // The enclosing graph has painted it already.
    }

    @Override
    public void line(float x1, float y1, float x2, float y2, int color, float width, boolean dashed) {
        target.line(x1 + dx, y1 + dy, x2 + dx, y2 + dy, color, width, dashed);
    }

    @Override
    public void polyline(float[] xs, float[] ys, int color, float width) {
        target.polyline(shift(xs, dx), shift(ys, dy), color, width);
    }

    @Override
    public void polygon(float[] xs, float[] ys, int color, float alpha) {
        target.polygon(shift(xs, dx), shift(ys, dy), color, alpha);
    }

    @Override
    public void circle(float cx, float cy, float radius, int color, boolean filled) {
        target.circle(cx + dx, cy + dy, radius, color, filled);
    }

    @Override
    public void rect(float left, float top, float right, float bottom, int fillColor, int strokeColor,
                     float strokeWidth) {
        target.rect(left + dx, top + dy, right + dx, bottom + dy, fillColor, strokeColor, strokeWidth);
    }

    @Override
    public void text(String value, float x, float y, int color, float size, Align align, boolean bold,
                     float rotationDegrees) {
        target.text(value, x + dx, y + dy, color, size, align, bold, rotationDegrees);
    }

    @Override
    public float measureText(String value, float size) {
        return target.measureText(value, size);
    }

    private static float[] shift(float[] v, float by) {
        if (by == 0f) return v;
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) out[i] = v[i] + by;
        return out;
    }
}
