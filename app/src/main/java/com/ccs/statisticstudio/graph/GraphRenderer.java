package com.ccs.statisticstudio.graph;

import java.util.List;
import java.util.Locale;

/**
 * Lays out and draws a {@link GraphSpec} onto any {@link GraphSurface}.
 *
 * <p>This is the single source of truth for the geometry of a graph — margins, axis
 * ticks, data-to-pixel mapping, layer draw order and legend placement. The on-screen
 * chart and the SVG export both call it, so an exported figure is pixel-for-pixel the
 * layout the user saw.
 *
 * <p>Layers are drawn in the order they were declared, with one exception: a confidence
 * band is painted before its own fit line so the line stays legible on top of the shading.
 */
public final class GraphRenderer {

    private static final float MARGIN_LEFT = 88f;
    private static final float MARGIN_RIGHT = 32f;
    private static final float MARGIN_TOP = 64f;
    private static final float MARGIN_BOTTOM = 96f;
    private static final int TICK_COUNT = 5;
    /** Extra height reserved for a legend above or below the plot. */
    private static final float LEGEND_BAND = 40f;
    /** Extra height reserved for a note under the plot. */
    private static final float NOTE_BAND = 28f;
    private static final float LEGEND_TEXT = 21f;
    private static final float LEGEND_SWATCH = 22f;

    private GraphRenderer() {
    }

    /** Pixel geometry of the plotting area, reused for hit-testing on screen. */
    public static class Frame {
        public float left;
        public float top;
        public float width;
        public float height;
        /** Widest y tick label, measured during layout; 0 when no surface was given. */
        public float yLabelWidth;
        public double minX;
        public double maxX;
        public double minY;
        public double maxY;

        public float toPixelX(double v) {
            return (float) (left + (v - minX) / (maxX - minX) * width);
        }

        public float toPixelY(double v) {
            return (float) (top + height - (v - minY) / (maxY - minY) * height);
        }
    }

    /** Computes the plotting frame for a canvas of the given size, with default styling. */
    public static Frame layout(GraphSpec spec, float canvasWidth, float canvasHeight) {
        return layout(spec, null, null, canvasWidth, canvasHeight);
    }

    /**
     * Computes the plotting frame, leaving room for text at the palette's font scale and
     * for the legend wherever the palette puts it.
     *
     * @param surface used to measure legend labels for a right-hand legend; may be null
     */
    public static Frame layout(GraphSpec spec, GraphPalette palette, GraphSurface surface,
                               float canvasWidth, float canvasHeight) {
        float fs = fontScale(palette);
        float left = MARGIN_LEFT * fs;
        float right = MARGIN_RIGHT;
        float top = MARGIN_TOP * fs;
        float bottom = MARGIN_BOTTOM * fs;

        LegendPosition legend = legendPosition(spec, palette);
        if (legend == LegendPosition.BOTTOM) {
            bottom += LEGEND_BAND * fs;
        } else if (legend == LegendPosition.TOP) {
            top += LEGEND_BAND * fs;
        } else if (legend == LegendPosition.RIGHT) {
            right += rightLegendWidth(spec.getLayers(), surface, fs);
        }
        if (spec != null && !spec.getNote().isEmpty()) {
            bottom += NOTE_BAND * fs;
        }

        // Widen the left margin when y tick labels are long, so the rotated y title
        // never sits on top of them.
        float yLabelWidth = 0f;
        if (spec != null && surface != null) {
            for (double v : niceTicks(spec.getMinY(), spec.getMaxY(), TICK_COUNT)) {
                yLabelWidth = Math.max(yLabelWidth, surface.measureText(formatTick(v), 22f * fs));
            }
            left = Math.max(left, (12f + 14f + 26f + 8f) * fs + yLabelWidth);
        }

        Frame f = new Frame();
        f.yLabelWidth = yLabelWidth;
        f.left = left;
        f.top = top;
        f.width = Math.max(1f, canvasWidth - left - right);
        f.height = Math.max(1f, canvasHeight - top - bottom);
        if (spec != null) {
            f.minX = spec.getMinX();
            f.maxX = spec.getMaxX();
            f.minY = spec.getMinY();
            f.maxY = spec.getMaxY();
        }
        return f;
    }

    /** Draws the whole graph. */
    public static void render(GraphSpec spec, GraphSurface surface, GraphPalette palette,
                              float canvasWidth, float canvasHeight) {
        float fs = fontScale(palette);
        // A transparent background paints nothing; each surface leaves its canvas clear.
        surface.background(palette.background);
        if (spec != null && spec.getPainter() != null) {
            spec.getPainter().paint(spec, surface, palette, canvasWidth, canvasHeight);
            return;
        }
        if (spec == null || spec.isEmpty()) {
            surface.text(GraphText.of("no data to plot"), canvasWidth / 2f, canvasHeight / 2f,
                    palette.text, 26f * fs, GraphSurface.Align.CENTER, false, 0);
            return;
        }

        Frame f = layout(spec, palette, surface, canvasWidth, canvasHeight);

        drawTitles(spec, surface, palette, canvasWidth, f);
        drawAxes(spec, surface, palette, f);

        for (GraphLayer layer : spec.getLayers()) {
            drawLayer(layer, surface, palette, f);
        }

        LegendPosition legend = legendPosition(spec, palette);
        if (legend != LegendPosition.HIDDEN) {
            drawLegend(spec.getLayers(), legend, surface, palette, f, canvasWidth);
        }

        if (!spec.getNote().isEmpty()) {
            surface.text(spec.getNote(), f.left, canvasHeight - 12f * fs, palette.text, 20f * fs,
                    GraphSurface.Align.LEFT, false, 0);
        }
    }

    static float fontScale(GraphPalette p) {
        return (p == null || !(p.fontScale > 0f)) ? 1f : p.fontScale;
    }

    static float lineScale(GraphPalette p) {
        return (p == null || !(p.lineScale > 0f)) ? 1f : p.lineScale;
    }

    /** The effective legend placement: HIDDEN when the graph has no legend to show. */
    static LegendPosition legendPosition(GraphSpec spec, GraphPalette p) {
        if (spec == null || !spec.isShowLegend()) return LegendPosition.HIDDEN;
        if (p == null || p.legend == null) return LegendPosition.BOTTOM;
        return p.legend;
    }

    private static float rightLegendWidth(List<GraphLayer> layers, GraphSurface s, float fs) {
        float widest = 0f;
        for (GraphLayer layer : layers) {
            String label = layer.getLegendLabel();
            float w = (s != null) ? s.measureText(label, LEGEND_TEXT * fs)
                    : label.length() * LEGEND_TEXT * fs * 0.54f;
            widest = Math.max(widest, w);
        }
        return 24f + (LEGEND_SWATCH + 8f) * fs + widest;
    }

    private static void drawTitles(GraphSpec spec, GraphSurface s, GraphPalette p,
                                   float canvasWidth, Frame f) {
        float fs = fontScale(p);
        if (!spec.getTitle().isEmpty()) {
            s.text(spec.getTitle(), canvasWidth / 2f, (MARGIN_TOP - 32f) * fs, p.title, 32f * fs,
                    GraphSurface.Align.CENTER, true, 0);
        }
        if (!spec.getSubtitle().isEmpty()) {
            s.text(spec.getSubtitle(), canvasWidth / 2f, (MARGIN_TOP - 10f) * fs, p.text, 22f * fs,
                    GraphSurface.Align.CENTER, false, 0);
        }
        if (!spec.getXTitle().isEmpty()) {
            s.text(spec.getXTitle(), f.left + f.width / 2f, f.top + f.height + 68f * fs, p.title, 26f * fs,
                    GraphSurface.Align.CENTER, false, 0);
        }
        if (!spec.getYTitle().isEmpty()) {
            float yTitleX = f.yLabelWidth > 0f
                    ? f.left - (12f + 14f + 13f) * fs - f.yLabelWidth
                    : f.left - 62f * fs;
            s.text(spec.getYTitle(), yTitleX, f.top + f.height / 2f, p.title, 26f * fs,
                    GraphSurface.Align.CENTER, false, -90f);
        }
    }

    private static void drawAxes(GraphSpec spec, GraphSurface s, GraphPalette p, Frame f) {
        float fs = fontScale(p);
        s.rect(f.left, f.top, f.left + f.width, f.top + f.height, 0, p.axis, 2.5f);

        for (double yVal : niceTicks(f.minY, f.maxY, TICK_COUNT)) {
            float y = f.top + f.height - (float) ((yVal - f.minY) / (f.maxY - f.minY)) * f.height;
            if (p.showGrid && y > f.top + 1f && y < f.top + f.height - 1f) {
                s.line(f.left, y, f.left + f.width, y, p.grid, 1.5f, true);
            }
            s.text(formatTick(yVal), f.left - 12f * fs, y + 8f * fs, p.text, 22f * fs,
                    GraphSurface.Align.RIGHT, false, 0);
        }
        for (double xVal : niceTicks(f.minX, f.maxX, TICK_COUNT)) {
            float x = f.left + (float) ((xVal - f.minX) / (f.maxX - f.minX)) * f.width;
            if (p.showGrid && x > f.left + 1f && x < f.left + f.width - 1f) {
                s.line(x, f.top, x, f.top + f.height, p.grid, 1.5f, true);
            }
            if (spec.isShowXTickLabels()) {
                s.text(formatTick(xVal), x, f.top + f.height + 32f * fs, p.text, 22f * fs,
                        GraphSurface.Align.CENTER, false, 0);
            }
        }
    }

    /**
     * Tick values at round steps (1, 2, 2.5 or 5 times a power of ten) inside [min, max],
     * so a time axis reads 122, 124, 126 rather than 122.2, 123.7.
     */
    public static double[] niceTicks(double min, double max, int target) {
        if (!(max > min) || Double.isInfinite(max - min)) return new double[]{min};
        double raw = (max - min) / Math.max(1, target);
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        double norm = raw / mag;
        double step = (norm <= 1 ? 1 : norm <= 2 ? 2 : norm <= 2.5 ? 2.5 : norm <= 5 ? 5 : 10) * mag;
        double first = Math.ceil(min / step - 1e-9) * step;
        java.util.List<Double> out = new java.util.ArrayList<>();
        for (double v = first; v <= max + step * 1e-9 && out.size() < 50; v += step) {
            out.add(Math.abs(v) < step * 1e-9 ? 0.0 : v);
        }
        double[] r = new double[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    private static void drawLayer(GraphLayer layer, GraphSurface s, GraphPalette p, Frame f) {
        int color = layerColor(layer, p);
        float lw = layer.getLineWidth() * lineScale(p);

        // The band goes down first so the fit line remains readable on top of it.
        if (layer.getKind().hasConfidenceBand() && layer.getCiLow().length > 0) {
            drawConfidenceBand(layer, s, color, f);
        }

        switch (layer.getKind()) {
            case SCATTER:
                drawMarkers(layer, s, color, f);
                break;
            case LINE:
                drawPolyline(layer.getXData(), layer.getYData(), s, color, lw, f);
                break;
            case CONNECTED:
                drawPolyline(layer.getXData(), layer.getYData(), s, color, lw, f);
                drawMarkers(layer, s, color, f);
                break;
            case AREA:
                drawArea(layer, s, color, f);
                drawPolyline(layer.getXData(), layer.getYData(), s, color, lw, f);
                break;
            case BAR:
                drawBars(layer, s, p, color, f);
                break;
            case BOX:
                drawBox(layer, s, p, color, f);
                break;
            case LFIT:
            case LFITCI:
            case QFIT:
            case QFITCI:
                drawPolyline(layer.getFitX(), layer.getFitY(), s, color, (layer.getLineWidth() + 1f) * lineScale(p), f);
                break;
            default:
                drawMarkers(layer, s, color, f);
        }
    }

    static int layerColor(GraphLayer layer, GraphPalette p) {
        return layer.isGrouped() ? p.groupColor(layer.getColorIndex()) : p.seriesColor(layer.getColorIndex());
    }

    private static void drawMarkers(GraphLayer layer, GraphSurface s, int color, Frame f) {
        double[] xs = layer.getXData();
        double[] ys = layer.getYData();
        int n = Math.min(xs.length, ys.length);
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(xs[i]) || Double.isNaN(ys[i])) continue;
            s.circle(f.toPixelX(xs[i]), f.toPixelY(ys[i]), layer.getMarkerSize(), color, true);
        }
    }

    private static void drawPolyline(double[] xs, double[] ys, GraphSurface s, int color, float width, Frame f) {
        int n = Math.min(xs.length, ys.length);
        if (n < 2) return;

        float[] px = new float[n];
        float[] py = new float[n];
        int count = 0;
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(xs[i]) || Double.isNaN(ys[i])) continue;
            px[count] = f.toPixelX(xs[i]);
            py[count] = f.toPixelY(ys[i]);
            count++;
        }
        if (count < 2) return;
        s.polyline(trim(px, count), trim(py, count), color, width);
    }

    private static void drawArea(GraphLayer layer, GraphSurface s, int color, Frame f) {
        double[] xs = layer.getXData();
        double[] ys = layer.getYData();
        int n = Math.min(xs.length, ys.length);
        if (n < 2) return;

        float[] px = new float[n + 2];
        float[] py = new float[n + 2];
        int count = 0;
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(xs[i]) || Double.isNaN(ys[i])) continue;
            px[count] = f.toPixelX(xs[i]);
            py[count] = f.toPixelY(ys[i]);
            count++;
        }
        if (count < 2) return;

        float baseline = f.top + f.height;
        px[count] = px[count - 1];
        py[count] = baseline;
        count++;
        px[count] = px[0];
        py[count] = baseline;
        count++;

        s.polygon(trim(px, count), trim(py, count), color, 0.25f);
    }

    private static void drawBars(GraphLayer layer, GraphSurface s, GraphPalette p, int color, Frame f) {
        double[] xs = layer.getXData();
        double[] ys = layer.getYData();
        int n = Math.min(xs.length, ys.length);
        if (n == 0) return;

        float fs = fontScale(p);
        float barWidth;
        if (!Double.isNaN(layer.getBarWidth()) && layer.getBarWidth() > 0) {
            barWidth = (float) (layer.getBarWidth() / (f.maxX - f.minX) * f.width);
        } else {
            barWidth = (f.width / Math.max(1, n)) * 0.7f;
        }
        barWidth = Math.max(2f, barWidth);
        float baseline = f.toPixelY(Math.max(0, f.minY));
        float alpha = layer.getFillAlpha();
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(xs[i]) || Double.isNaN(ys[i])) continue;
            float cx = f.toPixelX(xs[i]);
            float top = f.toPixelY(ys[i]);
            float l = cx - barWidth / 2f;
            float r = cx + barWidth / 2f;
            float t = Math.min(top, baseline);
            float b = Math.max(top, baseline);
            if (alpha < 1f) {
                s.polygon(new float[]{l, r, r, l}, new float[]{t, t, b, b}, color, alpha);
                s.rect(l, t, r, b, 0, color, 2f * lineScale(p));
            } else {
                s.rect(l, t, r, b, color, color, 1f);
            }
            if (layer.isValueLabels() && ys[i] != 0) {
                s.text(formatCount(ys[i]), cx, t - 6f * fs, p.text, 20f * fs,
                        GraphSurface.Align.CENTER, false, 0);
            }
        }
    }

    /** Box from Q1 to Q3 with the median, whiskers, and the outliers as open circles. */
    private static void drawBox(GraphLayer layer, GraphSurface s, GraphPalette p, int color, Frame f) {
        double[] st = layer.getBoxStats();
        if (st.length < 5) return;
        float ls = lineScale(p);
        float cx = f.toPixelX(layer.getBoxCenter());
        float boxWidth = Math.min(f.width * 0.4f, 160f * fontScale(p));
        float half = boxWidth / 2f;
        float yLow = f.toPixelY(st[0]);
        float yQ1 = f.toPixelY(st[1]);
        float yMed = f.toPixelY(st[2]);
        float yQ3 = f.toPixelY(st[3]);
        float yHigh = f.toPixelY(st[4]);

        s.line(cx, yQ3, cx, yHigh, p.axis, 3f * ls, false);
        s.line(cx - half / 2f, yHigh, cx + half / 2f, yHigh, p.axis, 3f * ls, false);
        s.line(cx, yQ1, cx, yLow, p.axis, 3f * ls, false);
        s.line(cx - half / 2f, yLow, cx + half / 2f, yLow, p.axis, 3f * ls, false);

        s.polygon(new float[]{cx - half, cx + half, cx + half, cx - half},
                new float[]{yQ3, yQ3, yQ1, yQ1}, color, 0.25f);
        s.rect(cx - half, yQ3, cx + half, yQ1, 0, color, 3f * ls);
        s.line(cx - half, yMed, cx + half, yMed, p.seriesColor(layer.getColorIndex() + 3), 4f * ls, false);

        double[] ox = layer.getXData();
        double[] oy = layer.getYData();
        int n = Math.min(ox.length, oy.length);
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(oy[i])) continue;
            s.circle(f.toPixelX(ox[i]), f.toPixelY(oy[i]), 8f, p.seriesColor(layer.getColorIndex() + 1), false);
        }
    }

    private static void drawConfidenceBand(GraphLayer layer, GraphSurface s, int color, Frame f) {
        double[] fx = layer.getFitX();
        double[] low = layer.getCiLow();
        double[] high = layer.getCiHigh();
        int n = Math.min(fx.length, Math.min(low.length, high.length));
        if (n < 2) return;

        float[] px = new float[n * 2];
        float[] py = new float[n * 2];
        for (int i = 0; i < n; i++) {
            px[i] = f.toPixelX(fx[i]);
            py[i] = f.toPixelY(high[i]);
        }
        for (int i = 0; i < n; i++) {
            px[n + i] = f.toPixelX(fx[n - 1 - i]);
            py[n + i] = f.toPixelY(low[n - 1 - i]);
        }
        s.polygon(px, py, color, 0.20f);
    }

    private static void drawLegend(List<GraphLayer> layers, LegendPosition position, GraphSurface s,
                                   GraphPalette p, Frame f, float canvasWidth) {
        float fs = fontScale(p);
        float size = LEGEND_TEXT * fs;
        float swatch = LEGEND_SWATCH * fs;
        float gap = 26f * fs;

        java.util.List<GraphLayer> unique = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (GraphLayer layer : layers) {
            if (seen.add(layer.getLegendLabel() + "\u0000" + layer.getColorIndex())) unique.add(layer);
        }
        layers = unique;

        if (position == LegendPosition.RIGHT) {
            float x = f.left + f.width + 16f;
            float y = f.top + 24f * fs;
            for (GraphLayer layer : layers) {
                drawLegendEntry(layer, s, p, x, y, swatch, size, fs);
                y += 32f * fs;
            }
            return;
        }

        float y = (position == LegendPosition.TOP)
                ? f.top - 14f * fs
                : f.top + f.height + (MARGIN_BOTTOM + LEGEND_BAND - 14f) * fs;

        float total = 0f;
        for (GraphLayer layer : layers) {
            total += swatch + 8f * fs + s.measureText(layer.getLegendLabel(), size) + gap;
        }
        float x = Math.max(f.left, (canvasWidth - total + gap) / 2f);

        for (GraphLayer layer : layers) {
            drawLegendEntry(layer, s, p, x, y, swatch, size, fs);
            x += swatch + 8f * fs + s.measureText(layer.getLegendLabel(), size) + gap;
        }
    }

    private static void drawLegendEntry(GraphLayer layer, GraphSurface s, GraphPalette p,
                                        float x, float y, float swatch, float size, float fs) {
        int color = layerColor(layer, p);
        if (layer.getKind().isFit() || layer.getKind() == GraphLayer.Kind.LINE) {
            s.line(x, y - 6f * fs, x + swatch, y - 6f * fs, color, 3f * lineScale(p), false);
        } else {
            s.circle(x + swatch / 2f, y - 6f * fs, 6f * fs, color, true);
        }
        s.text(layer.getLegendLabel(), x + swatch + 8f * fs, y, p.text, size,
                GraphSurface.Align.LEFT, false, 0);
    }

    private static String formatCount(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e9) return String.valueOf((long) v);
        return formatTick(v);
    }

    private static float[] trim(float[] src, int n) {
        if (src.length == n) return src;
        float[] out = new float[n];
        System.arraycopy(src, 0, out, 0, n);
        return out;
    }

    /** Formats an axis tick compactly, switching to scientific notation only when needed. */
    public static String formatTick(double v) {
        double a = Math.abs(v);
        if (a >= 1e6 || (a > 0 && a < 1e-4)) {
            return String.format(Locale.US, "%.1e", v);
        }
        if (a >= 1000 || (a >= 1 && Math.abs(v - Math.rint(v)) < 1e-9 * a)) {
            return String.format(Locale.US, "%.0f", v);
        }
        if (a >= 1) return String.format(Locale.US, "%.1f", v);
        if (a == 0) return "0";
        if (a >= 0.01) return String.format(Locale.US, "%.2f", v);
        // Densities and similar small scales: keep three significant digits.
        return String.format(Locale.US, "%.3g", v);
    }
}
