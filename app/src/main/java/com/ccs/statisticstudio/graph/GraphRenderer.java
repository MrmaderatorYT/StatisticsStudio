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

    private GraphRenderer() {
    }

    /** Pixel geometry of the plotting area, reused for hit-testing on screen. */
    public static class Frame {
        public float left;
        public float top;
        public float width;
        public float height;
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

    /** Computes the plotting frame for a canvas of the given size. */
    public static Frame layout(GraphSpec spec, float canvasWidth, float canvasHeight) {
        Frame f = new Frame();
        f.left = MARGIN_LEFT;
        f.top = MARGIN_TOP;
        f.width = Math.max(1f, canvasWidth - MARGIN_LEFT - MARGIN_RIGHT);
        f.height = Math.max(1f, canvasHeight - MARGIN_TOP - MARGIN_BOTTOM);
        f.minX = spec.getMinX();
        f.maxX = spec.getMaxX();
        f.minY = spec.getMinY();
        f.maxY = spec.getMaxY();
        return f;
    }

    /** Draws the whole graph. */
    public static void render(GraphSpec spec, GraphSurface surface, GraphPalette palette,
                              float canvasWidth, float canvasHeight) {
        surface.background(palette.background);
        if (spec != null && spec.getPainter() != null) {
            spec.getPainter().paint(spec, surface, palette, canvasWidth, canvasHeight);
            return;
        }
        if (spec == null || spec.isEmpty()) {
            surface.text("no data to plot", canvasWidth / 2f, canvasHeight / 2f,
                    palette.text, 26f, GraphSurface.Align.CENTER, false, 0);
            return;
        }

        Frame f = layout(spec, canvasWidth, canvasHeight);

        drawTitles(spec, surface, palette, canvasWidth, f);
        drawAxes(spec, surface, palette, f);

        for (GraphLayer layer : spec.getLayers()) {
            drawLayer(layer, surface, palette, f);
        }

        if (spec.isShowLegend()) {
            drawLegend(spec.getLayers(), surface, palette, f, canvasWidth, canvasHeight);
        }

        if (!spec.getNote().isEmpty()) {
            surface.text(spec.getNote(), f.left, canvasHeight - 12f, palette.text, 20f,
                    GraphSurface.Align.LEFT, false, 0);
        }
    }

    private static void drawTitles(GraphSpec spec, GraphSurface s, GraphPalette p,
                                   float canvasWidth, Frame f) {
        if (!spec.getTitle().isEmpty()) {
            s.text(spec.getTitle(), canvasWidth / 2f, MARGIN_TOP - 32f, p.title, 32f,
                    GraphSurface.Align.CENTER, true, 0);
        }
        if (!spec.getSubtitle().isEmpty()) {
            s.text(spec.getSubtitle(), canvasWidth / 2f, MARGIN_TOP - 10f, p.text, 22f,
                    GraphSurface.Align.CENTER, false, 0);
        }
        if (!spec.getXTitle().isEmpty()) {
            s.text(spec.getXTitle(), f.left + f.width / 2f, f.top + f.height + 68f, p.title, 26f,
                    GraphSurface.Align.CENTER, false, 0);
        }
        if (!spec.getYTitle().isEmpty()) {
            s.text(spec.getYTitle(), f.left - 62f, f.top + f.height / 2f, p.title, 26f,
                    GraphSurface.Align.CENTER, false, -90f);
        }
    }

    private static void drawAxes(GraphSpec spec, GraphSurface s, GraphPalette p, Frame f) {
        s.rect(f.left, f.top, f.left + f.width, f.top + f.height, 0, p.axis, 2.5f);

        for (double yVal : niceTicks(f.minY, f.maxY, TICK_COUNT)) {
            float y = f.top + f.height - (float) ((yVal - f.minY) / (f.maxY - f.minY)) * f.height;
            if (y > f.top + 1f && y < f.top + f.height - 1f) {
                s.line(f.left, y, f.left + f.width, y, p.grid, 1.5f, true);
            }
            s.text(formatTick(yVal), f.left - 12f, y + 8f, p.text, 22f, GraphSurface.Align.RIGHT, false, 0);
        }
        for (double xVal : niceTicks(f.minX, f.maxX, TICK_COUNT)) {
            float x = f.left + (float) ((xVal - f.minX) / (f.maxX - f.minX)) * f.width;
            if (x > f.left + 1f && x < f.left + f.width - 1f) {
                s.line(x, f.top, x, f.top + f.height, p.grid, 1.5f, true);
            }
            s.text(formatTick(xVal), x, f.top + f.height + 32f, p.text, 22f, GraphSurface.Align.CENTER, false, 0);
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
        int color = p.seriesColor(layer.getColorIndex());

        // The band goes down first so the fit line remains readable on top of it.
        if (layer.getKind().hasConfidenceBand() && layer.getCiLow().length > 0) {
            drawConfidenceBand(layer, s, color, f);
        }

        switch (layer.getKind()) {
            case SCATTER:
                drawMarkers(layer, s, color, f);
                break;
            case LINE:
                drawPolyline(layer.getXData(), layer.getYData(), s, color, layer.getLineWidth(), f);
                break;
            case CONNECTED:
                drawPolyline(layer.getXData(), layer.getYData(), s, color, layer.getLineWidth(), f);
                drawMarkers(layer, s, color, f);
                break;
            case AREA:
                drawArea(layer, s, color, f);
                drawPolyline(layer.getXData(), layer.getYData(), s, color, layer.getLineWidth(), f);
                break;
            case BAR:
                drawBars(layer, s, color, f);
                break;
            case LFIT:
            case LFITCI:
            case QFIT:
            case QFITCI:
                drawPolyline(layer.getFitX(), layer.getFitY(), s, color, layer.getLineWidth() + 1f, f);
                break;
            default:
                drawMarkers(layer, s, color, f);
        }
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

    private static void drawBars(GraphLayer layer, GraphSurface s, int color, Frame f) {
        double[] xs = layer.getXData();
        double[] ys = layer.getYData();
        int n = Math.min(xs.length, ys.length);
        if (n == 0) return;

        float barWidth = Math.max(2f, (f.width / Math.max(1, n)) * 0.7f);
        float baseline = f.toPixelY(Math.max(0, f.minY));
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(xs[i]) || Double.isNaN(ys[i])) continue;
            float cx = f.toPixelX(xs[i]);
            float top = f.toPixelY(ys[i]);
            s.rect(cx - barWidth / 2f, Math.min(top, baseline), cx + barWidth / 2f,
                    Math.max(top, baseline), color, color, 1f);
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

    private static void drawLegend(List<GraphLayer> layers, GraphSurface s, GraphPalette p,
                                   Frame f, float canvasWidth, float canvasHeight) {
        float size = 21f;
        float swatch = 22f;
        float gap = 26f;
        float y = canvasHeight - 34f;

        java.util.List<GraphLayer> unique = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (GraphLayer layer : layers) {
            if (seen.add(layer.getLegendLabel() + "\u0000" + layer.getColorIndex())) unique.add(layer);
        }
        layers = unique;
        float total = 0f;
        for (GraphLayer layer : layers) {
            total += swatch + 8f + s.measureText(layer.getLegendLabel(), size) + gap;
        }
        float x = Math.max(f.left, (canvasWidth - total + gap) / 2f);

        for (GraphLayer layer : layers) {
            int color = p.seriesColor(layer.getColorIndex());
            if (layer.getKind().isFit() || layer.getKind() == GraphLayer.Kind.LINE) {
                s.line(x, y - 6f, x + swatch, y - 6f, color, 3f, false);
            } else {
                s.circle(x + swatch / 2f, y - 6f, 6f, color, true);
            }
            String label = layer.getLegendLabel();
            s.text(label, x + swatch + 8f, y, p.text, size, GraphSurface.Align.LEFT, false, 0);
            x += swatch + 8f + s.measureText(label, size) + gap;
        }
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
