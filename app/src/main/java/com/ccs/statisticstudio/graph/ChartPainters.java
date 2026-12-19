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

    private ChartPainters() {
    }

    // ------------------------------------------------------------------ helpers

    static void titles(GraphSpec spec, GraphSurface s, GraphPalette p, float w) {
        if (!spec.getTitle().isEmpty()) {
            s.text(spec.getTitle(), w / 2f, MT - 34f, p.title, 32f, GraphSurface.Align.CENTER, true, 0);
        }
        if (!spec.getSubtitle().isEmpty()) {
            s.text(spec.getSubtitle(), w / 2f, MT - 10f, p.text, 22f, GraphSurface.Align.CENTER, false, 0);
        }
    }

    static void note(GraphSpec spec, GraphSurface s, GraphPalette p, float h) {
        if (!spec.getNote().isEmpty()) {
            s.text(spec.getNote(), ML, h - 10f, p.text, 20f, GraphSurface.Align.LEFT, false, 0);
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

    static void legend(String[] names, GraphSurface s, GraphPalette p, float w, float h, boolean lines) {
        if (names == null || names.length < 2) return;
        float size = 21f;
        float sw = 22f;
        float gap = 26f;
        float total = 0;
        for (String n : names) total += sw + 8f + s.measureText(n, size) + gap;
        float x = Math.max(ML, (w - total + gap) / 2f);
        float y = h - 30f;
        for (int i = 0; i < names.length; i++) {
            int c = p.seriesColor(i);
            if (lines) s.line(x, y - 6f, x + sw, y - 6f, c, 3f, false);
            else s.rect(x, y - 16f, x + sw, y + 2f, c, c, 1f);
            s.text(names[i], x + sw + 8f, y, p.text, size, GraphSurface.Align.LEFT, false, 0);
            x += sw + 8f + s.measureText(names[i], size) + gap;
        }
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "\u2026";
    }

    // ------------------------------------------------------------------ bar / hbar

    /** Bars for each category (outer) and series (inner), as {@code graph bar} draws. */
    public static class Bar implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final String[] categories;
        final String[] series;
        final double[][] values; // [series][category]
        final boolean horizontal;
        final String valueTitle;

        public Bar(String[] categories, String[] series, double[][] values, boolean horizontal, String valueTitle) {
            this.categories = categories;
            this.series = series;
            this.values = values;
            this.horizontal = horizontal;
            this.valueTitle = valueTitle == null ? "" : valueTitle;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            titles(spec, s, p, w);
            float left = horizontal ? 190f : ML;
            float top = MT;
            float pw = Math.max(1f, w - left - MR);
            float ph = Math.max(1f, h - top - MB);
            double lo = Double.MAX_VALUE;
            double hi = -Double.MAX_VALUE;
            for (double[] row : values) {
                for (double v : row) {
                    if (Double.isNaN(v)) continue;
                    lo = Math.min(lo, v);
                    hi = Math.max(hi, v);
                }
            }
            if (lo > hi) {
                lo = 0;
                hi = 1;
            }
            double[] r = range(lo, hi, 0.0);
            s.rect(left, top, left + pw, top + ph, 0, p.axis, 2f);

            for (int i = 0; i <= TICKS; i++) {
                double v = r[0] + (r[1] - r[0]) * i / TICKS;
                if (horizontal) {
                    float x = left + pw * i / TICKS;
                    if (i > 0 && i < TICKS) s.line(x, top, x, top + ph, p.grid, 1.5f, true);
                    s.text(GraphRenderer.formatTick(v), x, top + ph + 30f, p.text, 22f, GraphSurface.Align.CENTER, false, 0);
                } else {
                    float y = top + ph - ph * i / TICKS;
                    if (i > 0 && i < TICKS) s.line(left, y, left + pw, y, p.grid, 1.5f, true);
                    s.text(GraphRenderer.formatTick(v), left - 12f, y + 8f, p.text, 22f, GraphSurface.Align.RIGHT, false, 0);
                }
            }
            if (horizontal) {
                s.text(valueTitle, left + pw / 2f, top + ph + 64f, p.title, 24f, GraphSurface.Align.CENTER, false, 0);
            } else {
                s.text(valueTitle, left - 84f, top + ph / 2f, p.title, 24f, GraphSurface.Align.CENTER, false, -90f);
            }

            int nc = categories.length;
            int ns = series.length;
            float slot = (horizontal ? ph : pw) / Math.max(1, nc);
            float barW = slot * 0.8f / Math.max(1, ns);
            for (int c = 0; c < nc; c++) {
                float start = c * slot + slot * 0.1f;
                for (int k = 0; k < ns; k++) {
                    double v = values[k][c];
                    if (Double.isNaN(v)) continue;
                    int color = p.seriesColor(k);
                    float a = start + k * barW;
                    float b = a + barW * 0.92f;
                    float z = (float) ((0 - r[0]) / (r[1] - r[0]));
                    float t = (float) ((v - r[0]) / (r[1] - r[0]));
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
                    s.text(clip(label, 16), left - 10f, top + c * slot + slot / 2f + 8f, p.text, 21f,
                            GraphSurface.Align.RIGHT, false, 0);
                } else if (!label.isEmpty()) {
                    int max = Math.max(3, (int) (slot / 11f));
                    s.text(clip(label, max), left + c * slot + slot / 2f, top + ph + 30f, p.text, 21f,
                            GraphSurface.Align.CENTER, false, 0);
                }
            }
            legend(series, s, p, w, h, false);
            note(spec, s, p, h);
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
            double total = 0;
            for (double v : values) if (v > 0) total += v;
            float cx = w / 2f;
            float cy = MT + (h - MT - MB) / 2f + 10f;
            float rad = Math.max(10f, Math.min(w, h - MT - MB) / 2f - 10f);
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
                s.polygon(xs, ys, p.seriesColor(i), 1f);
                double mid = angle + sweep / 2;
                String pct = String.format(Locale.US, "%.1f%%", 100 * values[i] / total);
                s.text(pct, (float) (cx + rad * 0.65 * Math.cos(mid)), (float) (cy + rad * 0.65 * Math.sin(mid)) + 8f,
                        p.background, 22f, GraphSurface.Align.CENTER, true, 0);
                angle += sweep;
            }
            legend(labels, s, p, w, h, false);
            note(spec, s, p, h);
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
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            titles(spec, s, p, w);
            int k = names.length;
            float left = 40f;
            float top = MT;
            float size = Math.min(w - left - MR, h - top - 40f);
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
            float dot = Math.max(1.5f, Math.min(4f, cell / 40f));
            int n = k == 0 ? 0 : cols[0].length;
            for (int r = 0; r < k; r++) {
                for (int c = 0; c < k; c++) {
                    if (half && c > r) continue;
                    float x0 = left + c * cell;
                    float y0 = top + r * cell;
                    s.rect(x0 + 2, y0 + 2, x0 + cell - 2, y0 + cell - 2, 0, p.axis, 1.5f);
                    if (r == c) {
                        s.text(clip(names[r], 14), x0 + cell / 2f, y0 + cell / 2f, p.title,
                                Math.min(24f, cell / 6f), GraphSurface.Align.CENTER, true, 0);
                        s.text(GraphRenderer.formatTick(lo[r]), x0 + 6f, y0 + cell - 8f, p.text,
                                Math.min(16f, cell / 9f), GraphSurface.Align.LEFT, false, 0);
                        s.text(GraphRenderer.formatTick(hi[r]), x0 + cell - 6f, y0 + 20f, p.text,
                                Math.min(16f, cell / 9f), GraphSurface.Align.RIGHT, false, 0);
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
            note(spec, s, p, h);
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
            float left = horizontal ? 190f : ML;
            float top = MT;
            float pw = Math.max(1f, w - left - MR);
            float ph = Math.max(1f, h - top - MB);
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
            for (int i = 0; i <= TICKS; i++) {
                double v = r[0] + (r[1] - r[0]) * i / TICKS;
                if (horizontal) {
                    float x = left + pw * i / TICKS;
                    if (i > 0 && i < TICKS) s.line(x, top, x, top + ph, p.grid, 1.5f, true);
                    s.text(GraphRenderer.formatTick(v), x, top + ph + 30f, p.text, 22f, GraphSurface.Align.CENTER, false, 0);
                } else {
                    float y = top + ph - ph * i / TICKS;
                    if (i > 0 && i < TICKS) s.line(left, y, left + pw, y, p.grid, 1.5f, true);
                    s.text(GraphRenderer.formatTick(v), left - 12f, y + 8f, p.text, 22f, GraphSurface.Align.RIGHT, false, 0);
                }
            }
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
                        s.line(left + pw * tl, y, left + pw * th, y, color, 3f, false);
                        s.line(left + pw * tl, y - 8f, left + pw * tl, y + 8f, color, 2f, false);
                        s.line(left + pw * th, y - 8f, left + pw * th, y + 8f, color, 2f, false);
                    }
                    px[i] = left + pw * te;
                    py[i] = y;
                    s.text(clip(labels[i], 16), left - 10f, y + 8f, p.text, 21f, GraphSurface.Align.RIGHT, false, 0);
                } else {
                    float x = left + c;
                    if (!Double.isNaN(lo[i]) && !Double.isNaN(hi[i])) {
                        s.line(x, top + ph - ph * tl, x, top + ph - ph * th, color, 3f, false);
                        s.line(x - 8f, top + ph - ph * tl, x + 8f, top + ph - ph * tl, color, 2f, false);
                        s.line(x - 8f, top + ph - ph * th, x + 8f, top + ph - ph * th, color, 2f, false);
                    }
                    px[i] = x;
                    py[i] = top + ph - ph * te;
                    int max = Math.max(3, (int) (slot / 11f));
                    s.text(clip(labels[i], max), x, top + ph + 30f, p.text, 21f, GraphSurface.Align.CENTER, false, 0);
                }
            }
            if (connect && n > 1) s.polyline(px, py, color, 2.5f);
            for (int i = 0; i < n; i++) {
                if (!Double.isNaN(est[i])) s.circle(px[i], py[i], 7f, color, true);
            }
            if (horizontal) {
                s.text(valueTitle, left + pw / 2f, top + ph + 64f, p.title, 24f, GraphSurface.Align.CENTER, false, 0);
            } else {
                s.text(valueTitle, left - 84f, top + ph / 2f, p.title, 24f, GraphSurface.Align.CENTER, false, -90f);
            }
            note(spec, s, p, h);
        }
    }
}
