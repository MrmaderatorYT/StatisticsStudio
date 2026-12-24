package com.ccs.statisticstudio.graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Painters for charts that compare groups: box plots and violins over categories, the
 * two-sided pyramid, the correlation heat map, and small multiples of any other graph.
 */
public final class GroupPainters {

    private static final float ML = 120f;
    private static final float ML_HORIZONTAL = 190f;

    private GroupPainters() {
    }

    // ------------------------------------------------------------------ shared drawing

    /** Position of {@code v} along the value axis, 0..1. */
    private static float along(double v, double[] r) {
        return (float) ((v - r[0]) / (r[1] - r[0]));
    }

    /** Category labels under (or left of) their slots, plus the titles of both axes. */
    private static void categoryAxis(GraphSpec spec, String[] categories, String valueTitle, boolean horizontal,
                                     GraphSurface s, GraphPalette p, float left, float top, float pw, float ph, float titleOffset) {
        float f = ChartPainters.fs(p);
        int nc = Math.max(1, categories.length);
        float slot = (horizontal ? ph : pw) / nc;
        float size = 21f * f;
        for (int c = 0; c < categories.length; c++) {
            String label = categories[c];
            if (label.isEmpty()) continue;
            if (horizontal) {
                s.text(ChartPainters.clip(label, 16), left - 10f * f, top + c * slot + slot / 2f + 8f * f, p.text,
                        size, GraphSurface.Align.RIGHT, false, 0);
            } else {
                s.text(fit(label, slot * 0.96f, size, s), left + c * slot + slot / 2f, top + ph + 30f * f, p.text,
                        size, GraphSurface.Align.CENTER, false, 0);
            }
        }
        String xt = horizontal ? valueTitle : spec.getXTitle();
        String yt = horizontal ? spec.getXTitle() : valueTitle;
        if (!spec.getYTitle().isEmpty() && !horizontal) yt = spec.getYTitle();
        if (!spec.getYTitle().isEmpty() && horizontal) xt = spec.getYTitle();
        if (!xt.isEmpty()) {
            s.text(xt, left + pw / 2f, top + ph + 64f * f, p.title, 24f * f, GraphSurface.Align.CENTER, false, 0);
        }
        if (!yt.isEmpty()) {
            s.text(yt, Math.max(24f * f, left - (horizontal ? (ML_HORIZONTAL - 30f) * f : titleOffset)), top + ph / 2f,
                    p.title, 24f * f, GraphSurface.Align.CENTER, false, -90f);
        }
    }

    /** {@code text} shortened with an ellipsis until it is at most {@code width} wide. */
    static String fit(String text, float width, float size, GraphSurface s) {
        if (s.measureText(text, size) <= width) return text;
        for (int n = text.length() - 1; n >= 1; n--) {
            String t = text.substring(0, n) + "\u2026";
            if (s.measureText(t, size) <= width) return t;
        }
        return text.substring(0, 1);
    }

    /** A filled quadrilateral given as value/position pairs, whichever way the axis runs. */
    private static void quad(GraphSurface s, boolean horizontal, float v0, float v1, float a, float b,
                             int color, float alpha) {
        if (horizontal) {
            s.polygon(new float[]{v0, v1, v1, v0}, new float[]{a, a, b, b}, color, alpha);
        } else {
            s.polygon(new float[]{a, b, b, a}, new float[]{v0, v0, v1, v1}, color, alpha);
        }
    }

    private static void segment(GraphSurface s, boolean horizontal, float v0, float a, float v1, float b,
                                int color, float width) {
        if (horizontal) s.line(v0, a, v1, b, color, width, false);
        else s.line(a, v0, b, v1, color, width, false);
    }

    // ------------------------------------------------------------------ box over groups

    /** Box plots of one or more variables within categories. */
    public static class Boxes implements GraphPainter, ChartPainters.ValueScaled {
        private static final long serialVersionUID = 1L;
        final String[] categories;
        final String[] series;
        /** {@code [series][category]}: low whisker, Q1, median, Q3, high whisker, or null. */
        final double[][][] stats;
        /** {@code [series][category]}: the values beyond the whiskers. */
        final double[][][] outliers;
        final boolean horizontal;
        final String valueTitle;
        private double[] fixedRange;

        public Boxes(String[] categories, String[] series, double[][][] stats, double[][][] outliers,
                     boolean horizontal, String valueTitle) {
            this.categories = categories;
            this.series = series;
            this.stats = stats;
            this.outliers = outliers;
            this.horizontal = horizontal;
            this.valueTitle = valueTitle == null ? "" : valueTitle;
        }

        public double[][][] getStats() {
            return stats;
        }

        @Override
        public double[] valueExtent() {
            double lo = Double.MAX_VALUE;
            double hi = -Double.MAX_VALUE;
            for (int k = 0; k < series.length; k++) {
                for (int c = 0; c < categories.length; c++) {
                    if (stats[k][c] == null) continue;
                    lo = Math.min(lo, stats[k][c][0]);
                    hi = Math.max(hi, stats[k][c][4]);
                    for (double v : outliers[k][c]) {
                        lo = Math.min(lo, v);
                        hi = Math.max(hi, v);
                    }
                }
            }
            return lo > hi ? null : new double[]{lo, hi};
        }

        @Override
        public void fixValueRange(double[] range) {
            this.fixedRange = range;
        }

        @Override
        public String[] seriesNames() {
            return series;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            ChartPainters.titles(spec, s, p, w);
            float f = ChartPainters.fs(p);
            float l = ChartPainters.ls(p);
            ChartPainters.Box box = ChartPainters.box(spec, s, p, horizontal ? ML_HORIZONTAL : ML, series);
            double[] ext = valueExtent();
            double[] r = fixedRange != null ? fixedRange
                    : ext == null ? new double[]{0, 1} : ChartPainters.range(ext[0], ext[1], null);
            float titleOffset = ChartPainters.valueTitleOffset(s, p, r);
            if (!horizontal) box.left = Math.max(box.left, titleOffset + 24f * ChartPainters.fs(p));
            float left = box.left;
            float top = box.top;
            float pw = box.plotWidth(w);
            float ph = box.plotHeight(h);
            s.rect(left, top, left + pw, top + ph, 0, p.axis, 2f);
            ChartPainters.valueAxis(s, p, r, horizontal, left, top, pw, ph);

            int nc = categories.length;
            int ns = series.length;
            float slot = (horizontal ? ph : pw) / Math.max(1, nc);
            float cell = slot * 0.8f / Math.max(1, ns);
            float half = Math.min(cell * 0.38f, 80f * f);
            for (int c = 0; c < nc; c++) {
                for (int k = 0; k < ns; k++) {
                    double[] st = stats[k][c];
                    if (st == null) continue;
                    float mid = (horizontal ? top : left) + c * slot + slot * 0.1f + (k + 0.5f) * cell;
                    int color = p.groupColor(k);
                    float[] v = new float[5];
                    for (int i = 0; i < 5; i++) v[i] = pixel(st[i], r, left, top, pw, ph);
                    segment(s, horizontal, v[3], mid, v[4], mid, p.axis, 2.5f * l);
                    segment(s, horizontal, v[0], mid, v[1], mid, p.axis, 2.5f * l);
                    segment(s, horizontal, v[4], mid - half / 2, v[4], mid + half / 2, p.axis, 2.5f * l);
                    segment(s, horizontal, v[0], mid - half / 2, v[0], mid + half / 2, p.axis, 2.5f * l);
                    quad(s, horizontal, v[1], v[3], mid - half, mid + half, color, 0.35f);
                    segment(s, horizontal, v[1], mid - half, v[3], mid - half, color, 2.5f * l);
                    segment(s, horizontal, v[1], mid + half, v[3], mid + half, color, 2.5f * l);
                    segment(s, horizontal, v[1], mid - half, v[1], mid + half, color, 2.5f * l);
                    segment(s, horizontal, v[3], mid - half, v[3], mid + half, color, 2.5f * l);
                    segment(s, horizontal, v[2], mid - half, v[2], mid + half, p.title, 4f * l);
                    for (double o : outliers[k][c]) {
                        float at = pixel(o, r, left, top, pw, ph);
                        s.circle(horizontal ? at : mid, horizontal ? mid : at, 5f, color, true);
                    }
                }
            }
            categoryAxis(spec, categories, valueTitle, horizontal, s, p, left, top, pw, ph, titleOffset);
            ChartPainters.legend(series, s, p, box, w, h, false);
            ChartPainters.note(spec, s, p, box, h);
        }

        private float pixel(double v, double[] r, float left, float top, float pw, float ph) {
            return horizontal ? left + pw * along(v, r) : top + ph - ph * along(v, r);
        }
    }

    // ------------------------------------------------------------------ violin

    /** Mirrored density of a variable within each category, with its quartiles inside. */
    public static class Violin implements GraphPainter, ChartPainters.ValueScaled {
        private static final long serialVersionUID = 1L;
        final String[] categories;
        final String[] series;
        /** {@code [series][category]}: where the density is evaluated, or null. */
        final double[][][] at;
        final double[][][] density;
        final double[][][] stats;
        final String valueTitle;
        private double[] fixedRange;

        public Violin(String[] categories, String[] series, double[][][] at, double[][][] density,
                      double[][][] stats, String valueTitle) {
            this.categories = categories;
            this.series = series;
            this.at = at;
            this.density = density;
            this.stats = stats;
            this.valueTitle = valueTitle == null ? "" : valueTitle;
        }

        public double[][][] getAt() {
            return at;
        }

        public double[][][] getDensity() {
            return density;
        }

        @Override
        public double[] valueExtent() {
            double lo = Double.MAX_VALUE;
            double hi = -Double.MAX_VALUE;
            for (double[][] perSeries : at) {
                for (double[] g : perSeries) {
                    if (g == null) continue;
                    lo = Math.min(lo, g[0]);
                    hi = Math.max(hi, g[g.length - 1]);
                }
            }
            return lo > hi ? null : new double[]{lo, hi};
        }

        @Override
        public void fixValueRange(double[] range) {
            this.fixedRange = range;
        }

        @Override
        public String[] seriesNames() {
            return series;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            ChartPainters.titles(spec, s, p, w);
            float l = ChartPainters.ls(p);
            ChartPainters.Box box = ChartPainters.box(spec, s, p, ML, series);
            double[] ext = valueExtent();
            double[] r = fixedRange != null ? fixedRange
                    : ext == null ? new double[]{0, 1} : ChartPainters.range(ext[0], ext[1], null);
            float titleOffset = ChartPainters.valueTitleOffset(s, p, r);
            box.left = Math.max(box.left, titleOffset + 24f * ChartPainters.fs(p));
            float left = box.left;
            float top = box.top;
            float pw = box.plotWidth(w);
            float ph = box.plotHeight(h);
            s.rect(left, top, left + pw, top + ph, 0, p.axis, 2f);
            ChartPainters.valueAxis(s, p, r, false, left, top, pw, ph);

            int nc = categories.length;
            int ns = series.length;
            float slot = pw / Math.max(1, nc);
            float cell = slot * 0.88f / Math.max(1, ns);
            for (int k = 0; k < ns; k++) {
                // One scale per variable: equal areas, so a wide violin really is a dense one.
                double peak = 0;
                for (double[] d : density[k]) {
                    if (d != null) for (double v : d) peak = Math.max(peak, v);
                }
                if (!(peak > 0)) continue;
                for (int c = 0; c < nc; c++) {
                    if (at[k][c] == null) continue;
                    float mid = left + c * slot + slot * 0.06f + (k + 0.5f) * cell;
                    int n = at[k][c].length;
                    float[] xs = new float[2 * n + 1];
                    float[] ys = new float[2 * n + 1];
                    for (int i = 0; i < n; i++) {
                        float half = (float) (density[k][c][i] / peak * cell * 0.46);
                        float y = top + ph - ph * along(at[k][c][i], r);
                        xs[i] = mid + half;
                        ys[i] = y;
                        xs[2 * n - 1 - i] = mid - half;
                        ys[2 * n - 1 - i] = y;
                    }
                    xs[2 * n] = xs[0];
                    ys[2 * n] = ys[0];
                    int color = p.groupColor(k);
                    s.polygon(xs, ys, color, 0.35f);
                    s.polyline(xs, ys, color, 2.5f * l);
                    double[] st = stats[k][c];
                    float q1 = top + ph - ph * along(st[1], r);
                    float q3 = top + ph - ph * along(st[3], r);
                    s.line(mid, top + ph - ph * along(st[0], r), mid, top + ph - ph * along(st[4], r),
                            p.title, 2f * l, false);
                    s.line(mid, q1, mid, q3, p.title, 8f * l, false);
                    float m = top + ph - ph * along(st[2], r);
                    s.circle(mid, m, 6.5f * Math.max(1f, l), p.title, true);
                    s.circle(mid, m, 4f * Math.max(1f, l), p.neutral(), true);
                }
            }
            categoryAxis(spec, categories, valueTitle, false, s, p, left, top, pw, ph, titleOffset);
            ChartPainters.legend(series, s, p, box, w, h, false);
            ChartPainters.note(spec, s, p, box, h);
        }
    }

    // ------------------------------------------------------------------ pyramid

    /** Two groups back to back: bars grow left and right from a shared centre line. */
    public static class Pyramid implements GraphPainter {
        private static final long serialVersionUID = 1L;
        /** Category names from the bottom of the chart upwards. */
        final String[] categories;
        final String[] sides;
        /** {@code [side][category]}, both non-negative. */
        final double[][] values;
        final String valueTitle;

        public Pyramid(String[] categories, String[] sides, double[][] values, String valueTitle) {
            this.categories = categories;
            this.sides = sides;
            this.values = values;
            this.valueTitle = valueTitle == null ? "" : valueTitle;
        }

        public double[][] getValues() {
            return values;
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            ChartPainters.titles(spec, s, p, w);
            float f = ChartPainters.fs(p);
            ChartPainters.Box box = ChartPainters.box(spec, s, p, ML_HORIZONTAL, sides);
            float left = box.left;
            float top = box.top;
            float pw = box.plotWidth(w);
            float ph = box.plotHeight(h);
            double max = 0;
            for (double[] side : values) for (double v : side) max = Math.max(max, v);
            if (!(max > 0)) max = 1;
            max *= 1.05;
            s.rect(left, top, left + pw, top + ph, 0, p.axis, 2f);
            float centre = left + pw / 2f;
            // Both halves carry the same scale and print it without a sign.
            for (double t : GraphRenderer.niceTicks(0, max, 3)) {
                float off = (float) (t / max) * pw / 2f;
                for (int dir = -1; dir <= 1; dir += 2) {
                    float x = centre + dir * off;
                    if (t > 0 && p.showGrid) s.line(x, top, x, top + ph, p.grid, 1.5f, true);
                    if (t > 0 || dir > 0) {
                        s.text(GraphRenderer.formatTick(t), x, top + ph + 30f * f, p.text, 22f * f,
                                GraphSurface.Align.CENTER, false, 0);
                    }
                }
            }
            int n = categories.length;
            float slot = ph / Math.max(1, n);
            float size = Math.min(21f * f, slot * 0.8f);
            // Thin slots print every second or third label rather than an unreadable stack.
            int every = Math.max(1, (int) Math.ceil(15f * f / Math.max(1f, slot)));
            size = Math.max(size, Math.min(21f * f, slot * every * 0.8f));
            for (int c = 0; c < n; c++) {
                float y1 = top + ph - c * slot - slot * 0.06f;
                float y0 = top + ph - (c + 1) * slot + slot * 0.06f;
                for (int k = 0; k < 2; k++) {
                    double v = values[k][c];
                    if (!(v > 0)) continue;
                    float off = (float) (v / max) * pw / 2f;
                    int color = p.groupColor(k);
                    if (k == 0) s.rect(centre - off, y0, centre, y1, color, color, 1f);
                    else s.rect(centre, y0, centre + off, y1, color, color, 1f);
                }
                if (c % every == 0) {
                    s.text(ChartPainters.clip(categories[c], 16), left - 10f * f, (y0 + y1) / 2f + size * 0.36f,
                            p.text, size, GraphSurface.Align.RIGHT, false, 0);
                }
            }
            s.line(centre, top, centre, top + ph, p.axis, 2f, false);
            String xt = spec.getXTitle().isEmpty() ? valueTitle : spec.getXTitle();
            s.text(xt, centre, top + ph + 64f * f, p.title, 24f * f, GraphSurface.Align.CENTER, false, 0);
            if (!spec.getYTitle().isEmpty()) {
                s.text(spec.getYTitle(), 30f * f, top + ph / 2f, p.title, 24f * f, GraphSurface.Align.CENTER, false, -90f);
            }
            ChartPainters.legend(sides, s, p, box, w, h, false);
            ChartPainters.note(spec, s, p, box, h);
        }
    }

    // ------------------------------------------------------------------ heat map

    /** Correlation matrix as coloured cells: one hue per sign, stronger towards one. */
    public static class Heatmap implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final String[] names;
        final double[][] values;
        final boolean half;

        public Heatmap(String[] names, double[][] values, boolean half) {
            this.names = names;
            this.values = values;
            this.half = half;
        }

        public double[][] getValues() {
            return values;
        }

        private static int cellColor(double v, GraphPalette p) {
            float t = (float) Math.min(1, Math.abs(v));
            return GraphColors.blend(p.neutral(), p.seriesColor(v >= 0 ? 0 : 1), t);
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            ChartPainters.titles(spec, s, p, w);
            float f = ChartPainters.fs(p);
            int k = names.length;
            float labelSize = 21f * f;
            float widest = 0;
            for (String n : names) widest = Math.max(widest, s.measureText(ChartPainters.clip(n, 16), labelSize));
            float left = widest + 26f * f;
            float top = 70f * f;
            float right = 100f * f;
            float noteBand = spec.getNote().isEmpty() ? 0f : 28f * f;
            float cw = (w - left - right) / k;
            boolean slanted = widest > cw * 0.95f;
            float bottom = (slanted ? widest * 0.72f + 24f * f : 44f * f) + noteBand;
            float ch = Math.max(1f, (h - top - bottom) / k);
            for (int r = 0; r < k; r++) {
                for (int c = 0; c < k; c++) {
                    if (half && c > r) continue;
                    float x0 = left + c * cw;
                    float y0 = top + r * ch;
                    double v = values[r][c];
                    int fill = Double.isNaN(v) ? p.grid : cellColor(v, p);
                    s.rect(x0 + 1, y0 + 1, x0 + cw - 1, y0 + ch - 1, fill, p.grid, 1f);
                    String t = Double.isNaN(v) ? "." : String.format(Locale.US, "%.2f", v);
                    float size = Math.min(24f * f, Math.min(ch * 0.5f, cw * 0.3f));
                    s.text(t, x0 + cw / 2f, y0 + ch / 2f + size * 0.36f, ChartPainters.labelOn(fill), size,
                            GraphSurface.Align.CENTER, false, 0);
                }
                float ls = Math.min(labelSize, ch * 0.7f);
                s.text(ChartPainters.clip(names[r], 16), left - 12f * f, top + (r + 0.5f) * ch + ls * 0.36f, p.text,
                        ls, GraphSurface.Align.RIGHT, false, 0);
                float bx = left + (r + 0.5f) * cw;
                if (slanted) {
                    s.text(ChartPainters.clip(names[r], 16), bx + labelSize * 0.3f, top + k * ch + 22f * f, p.text,
                            Math.min(labelSize, cw * 0.8f), GraphSurface.Align.RIGHT, false, -45f);
                } else {
                    s.text(ChartPainters.clip(names[r], 16), bx, top + k * ch + 30f * f, p.text, labelSize,
                            GraphSurface.Align.CENTER, false, 0);
                }
            }
            // Colour key from -1 to 1.
            float kx = w - right + 24f * f;
            float kw = 22f * f;
            float kh = k * ch;
            int steps = 40;
            for (int i = 0; i < steps; i++) {
                double v = 1 - 2.0 * (i + 0.5) / steps;
                int c = cellColor(v, p);
                s.rect(kx, top + kh * i / steps, kx + kw, top + kh * (i + 1) / steps + 0.5f, c, 0, 0f);
            }
            s.rect(kx, top, kx + kw, top + kh, 0, p.axis, 1.5f);
            for (int i = 0; i <= 2; i++) {
                s.text(String.valueOf(1 - i), kx + kw + 8f * f, top + kh * i / 2f + (i == 0 ? 16f : i == 2 ? 0f : 7f) * f,
                        p.text, 20f * f, GraphSurface.Align.LEFT, false, 0);
            }
            if (!spec.getNote().isEmpty()) {
                s.text(spec.getNote(), left, h - 10f * f, p.text, 20f * f, GraphSurface.Align.LEFT, false, 0);
            }
        }
    }

    // ------------------------------------------------------------------ small multiples

    /** One graph per group, on common axes, so the panels can be compared by eye. */
    public static class Panels implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final List<GraphSpec> panels;

        public Panels(List<GraphSpec> panels) {
            this.panels = new ArrayList<>(panels);
            shareScales();
        }

        public List<GraphSpec> getPanels() {
            return panels;
        }

        private void shareScales() {
            double[] r = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
            boolean layered = false;
            double lo = Double.MAX_VALUE;
            double hi = -Double.MAX_VALUE;
            boolean fromZero = false;
            for (GraphSpec g : panels) {
                if (g.getPainter() == null) {
                    layered = true;
                    r[0] = Math.min(r[0], g.getMinX());
                    r[1] = Math.max(r[1], g.getMaxX());
                    r[2] = Math.min(r[2], g.getMinY());
                    r[3] = Math.max(r[3], g.getMaxY());
                } else if (g.getPainter() instanceof ChartPainters.ValueScaled) {
                    double[] e = ((ChartPainters.ValueScaled) g.getPainter()).valueExtent();
                    if (e == null) continue;
                    lo = Math.min(lo, e[0]);
                    hi = Math.max(hi, e[1]);
                    fromZero |= g.getPainter() instanceof ChartPainters.Bar;
                }
            }
            for (GraphSpec g : panels) {
                if (layered && g.getPainter() == null) {
                    g.setRanges(r[0], r[1], r[2], r[3]);
                } else if (lo <= hi && g.getPainter() instanceof ChartPainters.ValueScaled) {
                    ((ChartPainters.ValueScaled) g.getPainter())
                            .fixValueRange(ChartPainters.range(lo, hi, fromZero ? 0.0 : null));
                }
            }
        }

        /** Series named in any panel, in colour order, for the one legend under them all. */
        private String[] legendNames() {
            Map<Integer, String> names = new LinkedHashMap<>();
            for (GraphSpec g : panels) {
                if (g.getPainter() instanceof ChartPainters.ValueScaled) {
                    String[] n = ((ChartPainters.ValueScaled) g.getPainter()).seriesNames();
                    for (int i = 0; i < n.length; i++) names.putIfAbsent(i, n[i]);
                } else {
                    for (GraphLayer l : g.getLayers()) names.putIfAbsent(l.getColorIndex(), l.getLegendLabel());
                }
            }
            String[] out = new String[names.size()];
            for (int i = 0; i < out.length; i++) {
                String n = names.get(i);
                // Colour indexes with a gap cannot be drawn by the shared legend.
                if (n == null) return new String[0];
                out[i] = n;
            }
            return out;
        }

        /** The column count whose panels come closest to a comfortable 4:3. */
        static int columns(int n, float w, float h) {
            int best = 1;
            double score = Double.MAX_VALUE;
            for (int cols = 1; cols <= n; cols++) {
                int rows = (n + cols - 1) / cols;
                double aspect = (w / cols) / (h / rows);
                double d = Math.abs(Math.log(aspect / 1.35)) + 0.12 * (cols * rows - n);
                if (d < score) {
                    score = d;
                    best = cols;
                }
            }
            return best;
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            float f = ChartPainters.fs(p);
            ChartPainters.titles(spec, s, p, w);
            String[] names = legendNames();
            ChartPainters.Box box = new ChartPainters.Box();
            box.noteBand = spec.getNote().isEmpty() ? 0f : 26f * f;
            box.legend = ChartPainters.legendPosition(spec, p, names);
            // Panels leave no side margin to spare, so a right-hand legend goes below.
            if (box.legend == LegendPosition.RIGHT) box.legend = LegendPosition.BOTTOM;
            boolean titled = !spec.getTitle().isEmpty() || !spec.getSubtitle().isEmpty();
            box.top = (titled ? 66f : 8f) * f + (box.legend == LegendPosition.TOP ? 34f * f : 0f);
            float bottom = box.noteBand + (box.legend == LegendPosition.BOTTOM ? 40f * f : 6f * f);
            int n = panels.size();
            float areaH = Math.max(1f, h - box.top - bottom);
            int cols = columns(n, w, areaH);
            int rows = (n + cols - 1) / cols;
            float cw = w / cols;
            float ch = areaH / rows;
            GraphPalette small = p.copy();
            float shrink = Math.min(1f, Math.max(0.42f, Math.min(cw / 640f, ch / 420f)));
            small.fontScale = f * shrink;
            small.legend = LegendPosition.HIDDEN;
            for (int i = 0; i < n; i++) {
                GraphRenderer.render(panels.get(i), new OffsetSurface(s, (i % cols) * cw, box.top + (i / cols) * ch),
                        small, cw, ch);
            }
            box.left = 16f;
            ChartPainters.legend(names, s, p, box, w, h, false);
            ChartPainters.note(spec, s, p, box, h);
        }
    }
}
