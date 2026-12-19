package com.ccs.statisticstudio.graph;

import java.util.Locale;

/**
 * A {@link GraphSurface} that emits SVG markup instead of painting pixels.
 *
 * <p>Running the identical {@link GraphRenderer} over this surface produces a vector
 * figure with the same geometry as the on-screen chart, ready to drop into LaTeX, Word or
 * Illustrator without the resolution loss of a screenshot.
 */
public class SvgSurface implements GraphSurface {

    private final StringBuilder body = new StringBuilder();
    private final float width;
    private final float height;
    private final float outputWidth;
    private final float outputHeight;
    /** Packed ARGB of the canvas fill; alpha 0 means no background element at all. */
    private int backgroundColor = 0xFFFFFFFF;

    public SvgSurface(float width, float height) {
        this(width, height, width, height);
    }

    /**
     * A surface drawn in {@code width x height} user units but declared as
     * {@code outputWidth x outputHeight}, so the figure scales up as a vector instead of
     * rendering its text and lines smaller.
     */
    public SvgSurface(float width, float height, float outputWidth, float outputHeight) {
        this.width = width;
        this.height = height;
        this.outputWidth = outputWidth;
        this.outputHeight = outputHeight;
    }

    @Override
    public void background(int color) {
        backgroundColor = color;
    }

    @Override
    public void line(float x1, float y1, float x2, float y2, int color, float w, boolean dashed) {
        body.append(String.format(Locale.US,
                "  <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"%s\" stroke-width=\"%.2f\"%s/>%n",
                x1, y1, x2, y2, hex(color), w, dashed ? " stroke-dasharray=\"6,6\"" : ""));
    }

    @Override
    public void polyline(float[] xs, float[] ys, int color, float w) {
        if (xs.length == 0) return;
        body.append("  <polyline points=\"").append(points(xs, ys))
                .append("\" fill=\"none\" stroke=\"").append(hex(color))
                .append(String.format(Locale.US, "\" stroke-width=\"%.2f\" stroke-linejoin=\"round\" stroke-linecap=\"round\"/>%n", w));
    }

    @Override
    public void polygon(float[] xs, float[] ys, int color, float alpha) {
        if (xs.length == 0) return;
        body.append("  <polygon points=\"").append(points(xs, ys))
                .append("\" fill=\"").append(hex(color))
                .append(String.format(Locale.US, "\" fill-opacity=\"%.2f\" stroke=\"none\"/>%n", alpha));
    }

    @Override
    public void circle(float cx, float cy, float radius, int color, boolean filled) {
        body.append(String.format(Locale.US,
                "  <circle cx=\"%.2f\" cy=\"%.2f\" r=\"%.2f\" fill=\"%s\" stroke=\"%s\" stroke-width=\"%s\"/>%n",
                cx, cy, radius,
                filled ? hex(color) : "none",
                filled ? "none" : hex(color),
                filled ? "0" : "1.5"));
    }

    @Override
    public void rect(float left, float top, float right, float bottom,
                     int fillColor, int strokeColor, float strokeWidth) {
        body.append(String.format(Locale.US,
                "  <rect x=\"%.2f\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" fill=\"%s\" stroke=\"%s\" stroke-width=\"%.2f\"/>%n",
                left, top, Math.max(0, right - left), Math.max(0, bottom - top),
                (fillColor == 0) ? "none" : hex(fillColor),
                (strokeColor == 0) ? "none" : hex(strokeColor),
                strokeWidth));
    }

    @Override
    public void text(String value, float x, float y, int color, float size,
                     Align align, boolean bold, float rotationDegrees) {
        if (value == null || value.isEmpty()) return;
        String anchor;
        switch (align) {
            case CENTER: anchor = "middle"; break;
            case RIGHT: anchor = "end"; break;
            default: anchor = "start";
        }
        String transform = (rotationDegrees != 0f)
                ? String.format(Locale.US, " transform=\"rotate(%.1f %.2f %.2f)\"", rotationDegrees, x, y)
                : "";
        body.append(String.format(Locale.US,
                "  <text x=\"%.2f\" y=\"%.2f\" fill=\"%s\" font-size=\"%.1f\" font-family=\"Helvetica, Arial, sans-serif\""
                        + " text-anchor=\"%s\"%s%s>%s</text>%n",
                x, y, hex(color), size, anchor,
                bold ? " font-weight=\"bold\"" : "", transform, escape(value)));
    }

    @Override
    public float measureText(String value, float size) {
        // Helvetica averages close to 0.54 em across mixed-case text; the legend only
        // needs this to space entries, so an average-width estimate is sufficient.
        return (value == null) ? 0f : value.length() * size * 0.54f;
    }

    /** The finished, standalone SVG document. */
    public String toSvg() {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%.0f\" height=\"%.0f\" viewBox=\"0 0 %s %s\">%n",
                outputWidth, outputHeight, number(width), number(height)));
        int alpha = (backgroundColor >>> 24) & 0xFF;
        if (alpha > 0) {
            sb.append(String.format(Locale.US,
                    "  <rect id=\"background\" x=\"0\" y=\"0\" width=\"%s\" height=\"%s\" fill=\"%s\"%s/>%n",
                    number(width), number(height), hex(backgroundColor),
                    alpha < 255 ? String.format(Locale.US, " fill-opacity=\"%.3f\"", alpha / 255f) : ""));
        }
        sb.append(body);
        sb.append("</svg>\n");
        return sb.toString();
    }

    /** True when the document will carry a background rectangle. */
    public boolean hasBackground() {
        return ((backgroundColor >>> 24) & 0xFF) > 0;
    }

    private static String number(float v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.format(Locale.US, "%.2f", v);
    }

    private static String points(float[] xs, float[] ys) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(xs.length, ys.length);
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.US, "%.2f,%.2f", xs[i], ys[i]));
        }
        return sb.toString();
    }

    private static String hex(int argb) {
        return String.format("#%06X", argb & 0xFFFFFF);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
