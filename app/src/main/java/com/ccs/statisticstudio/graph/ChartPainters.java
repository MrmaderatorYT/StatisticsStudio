package com.ccs.statisticstudio.graph;

import java.util.Locale;

/**
 * Painters for charts that are not a twoway overlay: bar/hbar, pie, scatter-plot
 * matrix and dot-with-interval charts (coefplot, marginsplot).
 */
public final class ChartPainters {

    private static final float ML = 120f;
    private static final float MR = 32f;
    private static final float MT = 70f;
    private static final float MB = 110f;
    private static final int TICKS = 5;
    /** Part of {@link #MB} kept for a legend under the plot. */
    private static final float LEGEND_BAND = 30f;

    private ChartPainters() {
    }

    // ------------------------------------------------------------------ helpers

    /** Text size multiplier from the rendering settings. */
    static float fs(GraphPalette p) {
        return GraphRenderer.fontScale(p);
    }

    /** Data line width multiplier from the rendering settings. */
    static float ls(GraphPalette p) {
        return GraphRenderer.lineScale(p);
    }

    /**
     * Margins around the plotting area, scaled with the font and leaving room for the
     * legend wherever the rendering settings put it and for the note.
     */
    static final class Box {
        float left;
        float top;
        float right;
        float bottom;
        LegendPosition legend = LegendPosition.HIDDEN;
        float noteBand;

        float plotWidth(float w) {
            return Math.max(1f, w - left - right);
        }

        float plotHeight(float h) {
            return Math.max(1f, h - top - bottom);
        }
    }

    private static final float LEGEND_TEXT = 21f;
    private static final float LEGEND_SWATCH = 22f;

    static Box box(GraphSpec spec, GraphSurface s, GraphPalette p, float baseLeft, String[] legendNames) {
        float f = fs(p);
        Box b = new Box();
        b.left = baseLeft * f;
        b.top = MT * f;
        b.right = MR;
        b.noteBand = spec.getNote().isEmpty() ? 0f : 26f * f;
        b.bottom = (MB - LEGEND_BAND) * f + b.noteBand;
        b.legend = legendPosition(spec, p, legendNames);
        if (b.legend == LegendPosition.BOTTOM) {
            b.bottom += LEGEND_BAND * f;
        } else if (b.legend == LegendPosition.TOP) {
            b.top += LEGEND_BAND * f;
        } else if (b.legend == LegendPosition.RIGHT) {
            float widest = 0f;
            for (String n : legendNames) widest = Math.max(widest, s.measureText(n, LEGEND_TEXT * f));
            b.right += 24f + (LEGEND_SWATCH + 8f) * f + widest;
        }
        return b;
    }

    /** Where the legend goes; HIDDEN when there is nothing to tell apart or it is turned off. */
    static LegendPosition legendPosition(GraphSpec spec, GraphPalette p, String[] names) {
        if (names == null || names.length < 2 || !spec.isLegendRequested()) return LegendPosition.HIDDEN;
        return (p == null || p.legend == null) ? LegendPosition.BOTTOM : p.legend;
    }

    static void titles(GraphSpec spec, GraphSurface s, GraphPalette p, float w) {
        float f = fs(p);
        if (!spec.getTitle().isEmpty()) {
            s.text(spec.getTitle(), w / 2f, (MT - 34f) * f, p.title, 32f * f, GraphSurface.Align.CENTER, true, 0);
        }
        if (!spec.getSubtitle().isEmpty()) {
            s.text(spec.getSubtitle(), w / 2f, (MT - 10f) * f, p.text, 22f * f, GraphSurface.Align.CENTER, false, 0);
        }
    }

    static void note(GraphSpec spec, GraphSurface s, GraphPalette p, Box b, float h) {
        if (!spec.getNote().isEmpty()) {
            s.text(spec.getNote(), b.left, h - 10f * fs(p), p.text, 20f * fs(p), GraphSurface.Align.LEFT, false, 0);
        }
    }

    /** Value range including {@code base} (0 for bars), padded 5% at the far end. */
    static double[] range(double lo, double hi, Double base) {
        if (base != null) {
            lo = Math.min(lo, base);
            hi = Math.max(hi, base);
        }
        if (!(hi > lo)) {
            lo -= 1;
            hi += 1;
        }
        double pad = (hi - lo) * 0.05;
        return new double[]{(base != null && lo == base) ? lo : lo - pad,
                (base != null && hi == base) ? hi : hi + pad};
    }

    /** Value-axis ticks and grid, along x when {@code horizontal}, else along y. */
    static void valueAxis(GraphSurface s, GraphPalette p, double[] r, boolean horizontal,
                          float left, float top, float pw, float ph) {
        float f = fs(p);
        for (double v : GraphRenderer.niceTicks(r[0], r[1], TICKS)) {
            float t = (float) ((v - r[0]) / (r[1] - r[0]));
            boolean inner = t > 0.002f && t < 0.998f;
            if (horizontal) {
                float x = left + pw * t;
                if (inner && p.showGrid) s.line(x, top, x, top + ph, p.grid, 1.5f, true);
                s.text(GraphRenderer.formatTick(v), x, top + ph + 30f * f, p.text, 22f * f,
                        GraphSurface.Align.CENTER, false, 0);
            } else {
                float y = top + ph - ph * t;
                if (inner && p.showGrid) s.line(left, y, left + pw, y, p.grid, 1.5f, true);
                s.text(GraphRenderer.formatTick(v), left - 12f * f, y + 8f * f, p.text, 22f * f,
                        GraphSurface.Align.RIGHT, false, 0);
            }
        }
    }

    /** Distance from a vertical value axis to the baseline of its title, clear of the tick labels. */
    static float valueTitleOffset(GraphSurface s, GraphPalette p, double[] r) {
        float f = fs(p);
        float widest = 0;
        for (double v : GraphRenderer.niceTicks(r[0], r[1], TICKS)) {
            widest = Math.max(widest, s.measureText(GraphRenderer.formatTick(v), 22f * f));
        }
        return Math.max(84f * f, widest + 27f * f);
    }

    /** A painter with one numeric axis, whose scale small multiples can share. */
    interface ValueScaled {
        /** Smallest and largest value drawn, or {@code null} when there is none. */
        double[] valueExtent();

        /** Draws on this axis range from now on instead of one computed from the data. */
        void fixValueRange(double[] range);

        /** Names of the coloured series, for a legend shared by all panels. */
        String[] seriesNames();
    }

    static void legend(String[] names, GraphSurface s, GraphPalette p, Box b, float w, float h, boolean lines) {
        if (b.legend == LegendPosition.HIDDEN) return;
        float f = fs(p);
        float size = LEGEND_TEXT * f;
        float sw = LEGEND_SWATCH * f;
        float gap = 26f * f;
        if (b.legend == LegendPosition.RIGHT) {
            float x = w - b.right + 16f;
            float y = b.top + 24f * f;
            for (int i = 0; i < names.length; i++) {
                legendEntry(names[i], p.groupColor(i), s, p, x, y, sw, size, lines);
                y += 32f * f;
            }
            return;
        }
        float total = 0;
        for (String n : names) total += sw + 8f * f + s.measureText(n, size) + gap;
        float x = Math.max(b.left, (w - total + gap) / 2f);
        float y = (b.legend == LegendPosition.TOP)
                ? b.top - 14f * f
                : h - b.noteBand - 14f * f;
        for (int i = 0; i < names.length; i++) {
            legendEntry(names[i], p.groupColor(i), s, p, x, y, sw, size, lines);
            x += sw + 8f * f + s.measureText(names[i], size) + gap;
        }
    }

    private static void legendEntry(String name, int c, GraphSurface s, GraphPalette p, float x, float y,
                                    float sw, float size, boolean lines) {
        float f = fs(p);
        if (lines) s.line(x, y - 6f * f, x + sw, y - 6f * f, c, 3f * ls(p), false);
        else s.rect(x, y - 16f * f, x + sw, y + 2f * f, c, c, 1f);
        s.text(name, x + sw + 8f * f, y, p.text, size, GraphSurface.Align.LEFT, false, 0);
    }

    /** Black or white, whichever reads better on {@code fill}. */
    static int labelOn(int fill) {
        return GraphColors.isDark(fill) ? GraphColors.WHITE : GraphColors.BLACK;
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "\u2026";
    }

    // ------------------------------------------------------------------ bar / hbar

    /** Bars for each category (outer) and series (inner), as {@code graph bar} draws. */
    public static class Bar implements GraphPainter, ValueScaled {
        private static final long serialVersionUID = 2L;
        final String[] categories;
        final String[] series;
        final double[][] values; // [series][category]
        final boolean horizontal;
        final String valueTitle;
        /** Series on top of each other instead of side by side. */
        final boolean stacked;
        private double[] fixedRange;

        public Bar(String[] categories, String[] series, double[][] values, boolean horizontal, String valueTitle) {
            this(categories, series, values, horizontal, valueTitle, false);
        }

        public Bar(String[] categories, String[] series, double[][] values, boolean horizontal,
                   String valueTitle, boolean stacked) {
            this.stacked = stacked;
            this.categories = categories;
            this.series = series;
            this.values = values;
            this.horizontal = horizontal;
            this.valueTitle = valueTitle == null ? "" : valueTitle;
        }

        /** Positive parts of a stack pile up from zero, negative ones hang below it. */
        @Override
        public double[] valueExtent() {
            double lo = Double.MAX_VALUE;
            double hi = -Double.MAX_VALUE;
            for (int c = 0; c < categories.length; c++) {
                double up = 0;
                double down = 0;
                for (double[] row : values) {
                    double v = row[c];
                    if (Double.isNaN(v)) continue;
                    if (stacked) {
                        if (v >= 0) up += v;
                        else down += v;
                        lo = Math.min(lo, down);
                        hi = Math.max(hi, up);
                    } else {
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
            titles(spec, s, p, w);
            float f = fs(p);
            Box box = box(spec, s, p, horizontal ? 190f : ML, series);
            double[] ext = valueExtent();
            double[] r = fixedRange != null ? fixedRange
                    : ext == null ? new double[]{0, 1} : range(ext[0], ext[1], 0.0);
            float titleOffset = valueTitleOffset(s, p, r);
            if (!horizontal) box.left = Math.max(box.left, titleOffset + 24f * f);
            float left = box.left;
            float top = box.top;
            float pw = box.plotWidth(w);
            float ph = box.plotHeight(h);
            s.rect(left, top, left + pw, top + ph, 0, p.axis, 2f);
            valueAxis(s, p, r, horizontal, left, top, pw, ph);
            if (horizontal) {
                s.text(valueTitle, left + pw / 2f, top + ph + 64f * f, p.title, 24f * f, GraphSurface.Align.CENTER, false, 0);
            } else {
                s.text(valueTitle, left - titleOffset, top + ph / 2f, p.title, 24f * f, GraphSurface.Align.CENTER, false, -90f);
            }

            if (!spec.getXTitle().isEmpty()) {
                if (horizontal) {
                    s.text(spec.getXTitle(), left - 160f * f, top + ph / 2f, p.title, 24f * f, GraphSurface.Align.CENTER, false, -90f);
                } else {
                    s.text(spec.getXTitle(), left + pw / 2f, top + ph + 64f * f, p.title, 24f * f, GraphSurface.Align.CENTER, false, 0);
                }
            }

            int nc = categories.length;
            int ns = series.length;
            float slot = (horizontal ? ph : pw) / Math.max(1, nc);
            float barW = slot * 0.8f / (stacked ? 1 : Math.max(1, ns));
            for (int c = 0; c < nc; c++) {
                float start = c * slot + slot * 0.1f;
                double up = 0;
                double down = 0;
                for (int k = 0; k < ns; k++) {
                    double v = values[k][c];
                    if (Double.isNaN(v)) continue;
                    int color = p.groupColor(k);
                    float a = stacked ? start : start + k * barW;
                    float b = a + barW * (stacked ? 1f : 0.92f);
                    double from = 0;
                    double to = v;
                    if (stacked) {
                        from = v >= 0 ? up : down;
                        to = from + v;
                        if (v >= 0) up = to;
                        else down = to;
                    }
                    float z = (float) ((from - r[0]) / (r[1] - r[0]));
                    float t = (float) ((to - r[0]) / (r[1] - r[0]));
                    if (horizontal) {
                        float x0 = left + pw * Math.min(z, t);
                        float x1 = left + pw * Math.max(z, t);
                        s.rect(x0, top + a, x1, top + b, color, color, 1f);
                    } else {
                        float y0 = top + ph - ph * Math.max(z, t);
                        float y1 = top + ph - ph * Math.min(z, t);
                        s.rect(left + a, y0, left + b, y1, color, color, 1f);
                    }
                }
                String label = categories[c];
                if (horizontal) {
                    s.text(clip(label, 16), left - 10f * f, top + c * slot + slot / 2f + 8f * f, p.text, 21f * f,
                            GraphSurface.Align.RIGHT, false, 0);
                } else if (!label.isEmpty()) {
                    int max = Math.max(3, (int) (slot / (11f * f)));
                    s.text(clip(label, max), left + c * slot + slot / 2f, top + ph + 30f * f, p.text, 21f * f,
                            GraphSurface.Align.CENTER, false, 0);
                }
            }
            legend(series, s, p, box, w, h, false);
            note(spec, s, p, box, h);
        }
    }

    // ------------------------------------------------------------------ pie

    public static class Pie implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final String[] labels;
        final double[] values;

        public Pie(String[] labels, double[] values) {
            this.labels = labels;
            this.values = values;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            titles(spec, s, p, w);
            float f = fs(p);
            Box box = box(spec, s, p, ML, labels);
            double total = 0;
            for (double v : values) if (v > 0) total += v;
            float pw = w - box.right - MR;
            float ph = box.plotHeight(h);
            float cx = MR + pw / 2f;
            float cy = box.top + ph / 2f + 10f * f;
            float rad = Math.max(10f, Math.min(pw, ph) / 2f - 10f);
            double angle = -Math.PI / 2; // start at 12 o'clock, clockwise like Stata
            for (int i = 0; i < values.length; i++) {
                if (!(values[i] > 0) || total <= 0) continue;
                double sweep = 2 * Math.PI * values[i] / total;
                int steps = Math.max(2, (int) Math.ceil(sweep / (Math.PI / 90)));
                float[] xs = new float[steps + 2];
                float[] ys = new float[steps + 2];
                xs[0] = cx;
                ys[0] = cy;
                for (int k = 0; k <= steps; k++) {
                    double a = angle + sweep * k / steps;
                    xs[k + 1] = (float) (cx + rad * Math.cos(a));
                    ys[k + 1] = (float) (cy + rad * Math.sin(a));
                }
                int fill = p.seriesColor(i);
                s.polygon(xs, ys, fill, 1f);
                double mid = angle + sweep / 2;
                String pct = String.format(Locale.US, "%.1f%%", 100 * values[i] / total);
                // Contrast with the slice, not the canvas: a transparent canvas has no colour.
                s.text(pct, (float) (cx + rad * 0.65 * Math.cos(mid)), (float) (cy + rad * 0.65 * Math.sin(mid)) + 8f * f,
                        labelOn(fill), 22f * f, GraphSurface.Align.CENTER, true, 0);
                angle += sweep;
            }
            legend(labels, s, p, box, w, h, false);
            note(spec, s, p, box, h);
        }
    }

    // ------------------------------------------------------------------ matrix

    /** Scatter-plot matrix: variable names on the diagonal, y = row var, x = column var. */
    public static class Matrix implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final String[] names;
        final double[][] cols;
        final boolean half;

        public Matrix(String[] names, double[][] cols, boolean half) {
            this.names = names;
            this.cols = cols;
            this.half = half;
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            titles(spec, s, p, w);
            float f = fs(p);
            int k = names.length;
            float top = MT * f;
            float size = Math.max(1f, Math.min(w - 40f - MR, h - top - 40f * f));
            float left = Math.max(40f, (w - size) / 2f);
            float cell = size / k;
            double[] lo = new double[k];
            double[] hi = new double[k];
            for (int j = 0; j < k; j++) {
                lo[j] = Double.MAX_VALUE;
                hi[j] = -Double.MAX_VALUE;
                for (double v : cols[j]) {
                    if (Double.isNaN(v)) continue;
                    lo[j] = Math.min(lo[j], v);
                    hi[j] = Math.max(hi[j], v);
                }
                double[] r = range(lo[j], hi[j], null);
                lo[j] = r[0];
                hi[j] = r[1];
            }
            float dot = Math.max(1.5f, Math.min(4f, cell / 40f)) * Math.max(1f, ls(p));
            int n = k == 0 ? 0 : cols[0].length;
            for (int r = 0; r < k; r++) {
                for (int c = 0; c < k; c++) {
                    if (half && c > r) continue;
                    float x0 = left + c * cell;
                    float y0 = top + r * cell;
                    s.rect(x0 + 2, y0 + 2, x0 + cell - 2, y0 + cell - 2, 0, p.axis, 1.5f);
                    if (r == c) {
                        s.text(clip(names[r], 14), x0 + cell / 2f, y0 + cell / 2f, p.title,
                                Math.min(24f * f, cell / 6f), GraphSurface.Align.CENTER, true, 0);
                        s.text(GraphRenderer.formatTick(lo[r]), x0 + 6f, y0 + cell - 8f, p.text,
                                Math.min(16f * f, cell / 9f), GraphSurface.Align.LEFT, false, 0);
                        s.text(GraphRenderer.formatTick(hi[r]), x0 + cell - 6f, y0 + 20f, p.text,
                                Math.min(16f * f, cell / 9f), GraphSurface.Align.RIGHT, false, 0);
                        continue;
                    }
                    for (int i = 0; i < n; i++) {
                        double xv = cols[c][i];
                        double yv = cols[r][i];
                        if (Double.isNaN(xv) || Double.isNaN(yv)) continue;
                        float px = (float) (x0 + 4 + (xv - lo[c]) / (hi[c] - lo[c]) * (cell - 8));
                        float py = (float) (y0 + cell - 4 - (yv - lo[r]) / (hi[r] - lo[r]) * (cell - 8));
                        s.circle(px, py, dot, p.seriesColor(0), true);
                    }
                }
            }
            Box box = new Box();
            box.left = left;
            note(spec, s, p, box, h);
        }
    }

    // ------------------------------------------------------------------ coefplot / marginsplot

    /**
     * Point estimates with confidence intervals. Horizontal (coefplot default): labels on
     * the y axis, values along x, a dashed reference line at {@code ref}. Vertical
     * (marginsplot): labels along x, optionally joined by a line.
     */
    public static class Interval implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final String[] labels;
        final double[] est;
        final double[] lo;
        final double[] hi;
        final boolean horizontal;
        final boolean connect;
        final double ref;
        final String valueTitle;

        public Interval(String[] labels, double[] est, double[] lo, double[] hi, boolean horizontal,
                        boolean connect, double ref, String valueTitle) {
            this.labels = labels;
            this.est = est;
            this.lo = lo;
            this.hi = hi;
            this.horizontal = horizontal;
            this.connect = connect;
            this.ref = ref;
            this.valueTitle = valueTitle == null ? "" : valueTitle;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            titles(spec, s, p, w);
            float f = fs(p);
            float l = ls(p);
            Box box = box(spec, s, p, horizontal ? 190f : ML, null);
            float left = box.left;
            float top = box.top;
            float pw = box.plotWidth(w);
            float ph = box.plotHeight(h);
            double a = Double.MAX_VALUE;
            double b = -Double.MAX_VALUE;
            for (int i = 0; i < est.length; i++) {
                for (double v : new double[]{est[i], lo[i], hi[i]}) {
                    if (Double.isNaN(v) || Double.isInfinite(v)) continue;
                    a = Math.min(a, v);
                    b = Math.max(b, v);
                }
            }
            if (a > b) {
                a = 0;
                b = 1;
            }
            if (!Double.isNaN(ref)) {
                a = Math.min(a, ref);
                b = Math.max(b, ref);
            }
            double[] r = range(a, b, null);
            s.rect(left, top, left + pw, top + ph, 0, p.axis, 2f);
            valueAxis(s, p, r, horizontal, left, top, pw, ph);
            int n = est.length;
            float slot = (horizontal ? ph : pw) / Math.max(1, n);
            int color = p.seriesColor(0);
            if (!Double.isNaN(ref)) {
                float t = (float) ((ref - r[0]) / (r[1] - r[0]));
                if (horizontal) s.line(left + pw * t, top, left + pw * t, top + ph, p.axis, 2f, true);
                else s.line(left, top + ph - ph * t, left + pw, top + ph - ph * t, p.axis, 2f, true);
            }
            float[] px = new float[n];
            float[] py = new float[n];
            for (int i = 0; i < n; i++) {
                float c = i * slot + slot / 2f;
                float te = (float) ((est[i] - r[0]) / (r[1] - r[0]));
                float tl = (float) ((lo[i] - r[0]) / (r[1] - r[0]));
                float th = (float) ((hi[i] - r[0]) / (r[1] - r[0]));
                if (horizontal) {
                    float y = top + c;
                    if (!Double.isNaN(lo[i]) && !Double.isNaN(hi[i])) {
                        s.line(left + pw * tl, y, left + pw * th, y, color, 3f * l, false);
                        s.line(left + pw * tl, y - 8f * f, left + pw * tl, y + 8f * f, color, 2f * l, false);
                        s.line(left + pw * th, y - 8f * f, left + pw * th, y + 8f * f, color, 2f * l, false);
                    }
                    px[i] = left + pw * te;
                    py[i] = y;
                    s.text(clip(labels[i], 16), left - 10f * f, y + 8f * f, p.text, 21f * f, GraphSurface.Align.RIGHT, false, 0);
                } else {
                    float x = left + c;
                    if (!Double.isNaN(lo[i]) && !Double.isNaN(hi[i])) {
                        s.line(x, top + ph - ph * tl, x, top + ph - ph * th, color, 3f * l, false);
                        s.line(x - 8f * f, top + ph - ph * tl, x + 8f * f, top + ph - ph * tl, color, 2f * l, false);
                        s.line(x - 8f * f, top + ph - ph * th, x + 8f * f, top + ph - ph * th, color, 2f * l, false);
                    }
                    px[i] = x;
                    py[i] = top + ph - ph * te;
                    int max = Math.max(3, (int) (slot / (11f * f)));
                    s.text(clip(labels[i], max), x, top + ph + 30f * f, p.text, 21f * f, GraphSurface.Align.CENTER, false, 0);
                }
            }
            if (connect && n > 1) s.polyline(px, py, color, 2.5f * l);
            for (int i = 0; i < n; i++) {
                if (!Double.isNaN(est[i])) s.circle(px[i], py[i], 7f * Math.max(1f, l), color, true);
            }
            if (horizontal) {
                s.text(valueTitle, left + pw / 2f, top + ph + 64f * f, p.title, 24f * f, GraphSurface.Align.CENTER, false, 0);
            } else {
                s.text(valueTitle, left - 84f * f, top + ph / 2f, p.title, 24f * f, GraphSurface.Align.CENTER, false, -90f);
            }
            note(spec, s, p, box, h);
        }
    }
}
