package com.ccs.statisticstudio.graph;

import java.util.Locale;

/** Painters for looking at a study rather than at one variable: missing values, survival, samples. */
public final class StudyPainters {

    private StudyPainters() {
    }

    // ------------------------------------------------------------------ missing values

    /**
     * Which variables are missing together. Each row is a pattern, as tall as it is common
     * up to a limit that keeps rare ones visible; a filled cell is a missing value.
     */
    public static class MissingMap implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final String[] variables;
        /** Share of observations missing each variable. */
        final double[] missing;
        /** {@code [pattern][variable]}: whether it is missing. */
        final boolean[][] patterns;
        /** Share of observations with each pattern. */
        final double[] shares;

        public MissingMap(String[] variables, double[] missing, boolean[][] patterns, double[] shares) {
            this.variables = variables.clone();
            this.missing = missing.clone();
            this.patterns = patterns;
            this.shares = shares.clone();
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            float f = ChartPainters.fs(p);
            ChartPainters.titles(spec, s, p, w);
            float left = 24f;
            float right = 96f * f;
            boolean titled = !spec.getTitle().isEmpty() || !spec.getSubtitle().isEmpty();
            float top = (titled ? 78f : 14f) * f + 34f * f;
            float bottom = 52f * f + (spec.getNote().isEmpty() ? 0f : 26f * f);
            float pw = Math.max(1f, w - left - right);
            float ph = Math.max(1f, h - top - bottom);
            float cell = pw / variables.length;
            float size = 20f * f;
            for (int v = 0; v < variables.length; v++) {
                float x = left + (v + 0.5f) * cell;
                s.text(GroupPainters.fit(ModelPainters.percent(missing[v]), cell * 0.96f, size, s), x, top - 12f * f,
                        p.text, size, GraphSurface.Align.CENTER, false, 0);
                s.text(GroupPainters.fit(variables[v], cell * 0.94f, size, s), x, top + ph + 28f * f, p.title, size,
                        GraphSurface.Align.CENTER, false, 0);
            }
            float[] heights = heights(ph);
            int filled = p.seriesColor(1);
            int present = GraphColors.blend(p.neutral(), p.seriesColor(0), 0.22f);
            float y = top;
            for (int r = 0; r < patterns.length; r++) {
                float gap = Math.min(3f, heights[r] * 0.12f);
                for (int v = 0; v < variables.length; v++) {
                    int c = patterns[r][v] ? filled : present;
                    s.rect(left + v * cell + 1.5f, y + gap / 2, left + (v + 1) * cell - 1.5f, y + heights[r] - gap / 2,
                            c, c, 0f);
                }
                s.text(ModelPainters.percent(shares[r]), left + pw + 12f * f, y + heights[r] / 2 + 7f * f, p.text,
                        Math.min(size, heights[r] * 0.95f), GraphSurface.Align.LEFT, false, 0);
                y += heights[r];
            }
            ChartPainters.Box box = new ChartPainters.Box();
            box.left = left;
            ChartPainters.note(spec, s, p, box, h);
        }

        /** Row heights: proportional to the share, with a floor so that no row disappears. */
        private float[] heights(float total) {
            int n = shares.length;
            double floor = Math.min(1.0 / n, 0.045);
            double rest = 1 - floor * n;
            double sum = 0;
            for (double v : shares) sum += v;
            float[] out = new float[n];
            for (int i = 0; i < n; i++) out[i] = (float) (total * (floor + rest * shares[i] / sum));
            return out;
        }
    }

    // ------------------------------------------------------------------ survival

    /** One group's stepwise curve. Its first point is time zero with everybody present. */
    public static class Steps implements java.io.Serializable {
        private static final long serialVersionUID = 1L;
        final String name;
        final double[] time;
        final double[] value;
        final double[] low;
        final double[] high;
        /** Times at which somebody left without the event. */
        final double[] censored;
        /** Numbers still followed at the ticks of the time axis. */
        int[] atRisk;

        public Steps(String name, double[] time, double[] value, double[] low, double[] high, double[] censored) {
            this.name = name;
            this.time = time;
            this.value = value;
            this.low = low;
            this.high = high;
            this.censored = censored;
        }

        double at(double t) {
            double v = value[0];
            for (int i = 0; i < time.length && time[i] <= t; i++) v = value[i];
            return v;
        }
    }

    /** Counts of those at risk at a time, asked for the ticks the axis turns out to have. */
    public interface AtRisk {
        int at(int group, double time);
    }

    /** Kaplan-Meier curves, optionally with bands, censoring marks and the numbers at risk. */
    public static class Survivors implements GraphPainter {
        private static final long serialVersionUID = 1L;
        private static final int TICKS = 6;
        final Steps[] curves;
        final double[] range;
        final boolean band;
        final double[] ticks;

        /** {@code atRisk} is null without a risk table. */
        public Survivors(Steps[] curves, double lastTime, boolean band, AtRisk atRisk) {
            this.curves = curves;
            this.band = band;
            range = new double[]{0, lastTime > 0 ? lastTime * 1.02 : 1};
            ticks = GraphRenderer.niceTicks(range[0], range[1], TICKS);
            if (atRisk == null) return;
            for (int g = 0; g < curves.length; g++) {
                curves[g].atRisk = new int[ticks.length];
                for (int i = 0; i < ticks.length; i++) curves[g].atRisk[i] = atRisk.at(g, ticks[i]);
            }
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        private String[] names() {
            String[] out = new String[curves.length];
            for (int i = 0; i < out.length; i++) out[i] = curves[i].name;
            return out;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            float f = ChartPainters.fs(p);
            boolean table = curves[0].atRisk != null;
            float size = 20f * f;
            ChartPainters.Box b = ChartPainters.box(spec, s, p, 118f, names());
            float rowHeight = 27f * f;
            float tableHeight = table ? rowHeight * (curves.length + 1) + 6f * f : 0f;
            if (table) {
                float widest = 0f;
                for (Steps c : curves) widest = Math.max(widest, s.measureText(ChartPainters.clip(c.name, 14), size));
                b.left = Math.max(b.left, widest + 34f * f);
                b.bottom += tableHeight;
            }
            float pw = b.plotWidth(w);
            float ph = b.plotHeight(h);
            float bottom = b.top + ph;
            ChartPainters.titles(spec, s, p, w);
            ChartPainters.valueAxis(s, p, new double[]{0, 1}, false, b.left, b.top, pw, ph);
            for (double t : ticks) {
                float x = x(t, b.left, pw);
                if (p.showGrid && t > range[0]) s.line(x, b.top, x, bottom, p.grid, 1.5f, true);
                s.text(GraphRenderer.formatTick(t), x, bottom + 30f * f, p.text, 22f * f, GraphSurface.Align.CENTER,
                        false, 0);
            }
            if (band) for (int g = 0; g < curves.length; g++) band(curves[g], p.groupColor(g), s, b, pw, ph);
            for (int g = 0; g < curves.length; g++) curve(curves[g], p.groupColor(g), s, p, b, pw, ph);
            s.line(b.left, b.top, b.left, bottom, p.axis, 2f, false);
            s.line(b.left, bottom, b.left + pw, bottom, p.axis, 2f, false);
            s.text(spec.getXTitle(), b.left + pw / 2, bottom + 62f * f, p.title, 24f * f, GraphSurface.Align.CENTER,
                    false, 0);
            s.text(spec.getYTitle(), Math.max(24f * f, b.left - 84f * f), b.top + ph / 2, p.title, 24f * f,
                    GraphSurface.Align.CENTER, false, -90f);
            if (table) {
                float y = bottom + 62f * f + rowHeight + 6f * f;
                s.text(GraphText.of(AT_RISK), 14f, y, p.title, size, GraphSurface.Align.LEFT, true, 0);
                for (int g = 0; g < curves.length; g++) {
                    y += rowHeight;
                    s.text(ChartPainters.clip(curves[g].name, 14), b.left - 26f * f, y, p.groupColor(g), size,
                            GraphSurface.Align.RIGHT, false, 0);
                    for (int i = 0; i < ticks.length; i++) {
                        s.text(String.valueOf(curves[g].atRisk[i]), x(ticks[i], b.left, pw), y, p.text, size,
                                GraphSurface.Align.CENTER, false, 0);
                    }
                }
            }
            ChartPainters.legend(names(), s, p, b, w, h, true);
            ChartPainters.note(spec, s, p, b, h);
        }

        private static final String AT_RISK = "Number at risk";

        private float x(double t, float left, float pw) {
            return left + (float) ((t - range[0]) / (range[1] - range[0])) * pw;
        }

        private void curve(Steps c, int color, GraphSurface s, GraphPalette p, ChartPainters.Box b, float pw, float ph) {
            float bottom = b.top + ph;
            int n = c.time.length;
            float[] xs = new float[2 * n];
            float[] ys = new float[2 * n];
            for (int i = 0; i < n; i++) {
                float x = x(c.time[i], b.left, pw);
                xs[2 * i] = x;
                ys[2 * i] = bottom - (float) c.value[i > 0 ? i - 1 : 0] * ph;
                xs[2 * i + 1] = x;
                ys[2 * i + 1] = bottom - (float) c.value[i] * ph;
            }
            s.polyline(xs, ys, color, 3.4f * ChartPainters.ls(p));
            float tick = 7f * ChartPainters.fs(p);
            for (double t : c.censored) {
                float x = x(t, b.left, pw);
                float y = bottom - (float) c.at(t) * ph;
                s.line(x, y - tick, x, y + tick, color, 2f * ChartPainters.ls(p), false);
            }
        }

        private void band(Steps c, int color, GraphSurface s, ChartPainters.Box b, float pw, float ph) {
            float bottom = b.top + ph;
            for (int i = 0; i + 1 < c.time.length; i++) {
                if (Double.isNaN(c.low[i]) || Double.isNaN(c.high[i]) || c.time[i + 1] <= c.time[i]) continue;
                float x0 = x(c.time[i], b.left, pw);
                float x1 = x(c.time[i + 1], b.left, pw);
                float y0 = bottom - (float) c.high[i] * ph;
                float y1 = bottom - (float) c.low[i] * ph;
                s.polygon(new float[]{x0, x1, x1, x0}, new float[]{y0, y0, y1, y1}, color, 0.16f);
            }
        }
    }

    // ------------------------------------------------------------------ repeated samples

    /** Confidence intervals of repeated samples against the value they aim at. */
    public static class Intervals implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final double[] estimate;
        final double[] low;
        final double[] high;
        final double truth;
        final String[] names;

        /** {@code names} are for the intervals that contain the truth and for those that do not. */
        public Intervals(double[] estimate, double[] low, double[] high, double truth, String[] names) {
            this.estimate = estimate;
            this.low = low;
            this.high = high;
            this.truth = truth;
            this.names = names;
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            float f = ChartPainters.fs(p);
            ChartPainters.Box b = ChartPainters.box(spec, s, p, 60f, names);
            float pw = b.plotWidth(w);
            float ph = b.plotHeight(h);
            double lo = truth;
            double hi = truth;
            for (int i = 0; i < low.length; i++) {
                lo = Math.min(lo, low[i]);
                hi = Math.max(hi, high[i]);
            }
            double[] r = ChartPainters.range(lo, hi, null);
            ChartPainters.titles(spec, s, p, w);
            ChartPainters.valueAxis(s, p, r, true, b.left, b.top, pw, ph);
            int n = low.length;
            float slot = ph / n;
            float width = Math.max(1.4f, Math.min(4f, slot * 0.42f)) * ChartPainters.ls(p);
            for (int i = 0; i < n; i++) {
                boolean hit = low[i] <= truth && truth <= high[i];
                int c = p.groupColor(hit ? 0 : 1);
                float y = b.top + (i + 0.5f) * slot;
                s.line(x(low[i], r, b.left, pw), y, x(high[i], r, b.left, pw), y, c, width, false);
                s.circle(x(estimate[i], r, b.left, pw), y, Math.min(5f * f, Math.max(1.6f, slot * 0.36f)), c, true);
            }
            float at = x(truth, r, b.left, pw);
            s.line(at, b.top, at, b.top + ph, p.title, 2.4f * ChartPainters.ls(p), true);
            s.line(b.left, b.top + ph, b.left + pw, b.top + ph, p.axis, 2f, false);
            s.text(spec.getXTitle(), b.left + pw / 2, b.top + ph + 62f * f, p.title, 24f * f,
                    GraphSurface.Align.CENTER, false, 0);
            s.text(spec.getYTitle(), 34f * f, b.top + ph / 2, p.title, 24f * f, GraphSurface.Align.CENTER, false, -90f);
            ChartPainters.legend(names, s, p, b, w, h, true);
            ChartPainters.note(spec, s, p, b, h);
        }

        private static float x(double v, double[] r, float left, float pw) {
            return left + (float) ((v - r[0]) / (r[1] - r[0])) * pw;
        }
    }

    /**
     * Histograms one above another on the same horizontal axis, each scaled to its own
     * height, with the normal curve of the same mean and spread.
     */
    public static class Stacked implements GraphPainter {
        private static final long serialVersionUID = 1L;
        private static final int BINS = 48;
        final String[] names;
        final double[] range;
        final int[][] counts;
        final double[] mean;
        final double[] sd;

        public Stacked(String[] names, double[][] values, double[] range) {
            this.names = names;
            this.range = range;
            counts = new int[values.length][BINS];
            mean = new double[values.length];
            sd = new double[values.length];
            for (int r = 0; r < values.length; r++) {
                for (double v : values[r]) {
                    mean[r] += v / values[r].length;
                    int bin = (int) ((v - range[0]) / (range[1] - range[0]) * BINS);
                    counts[r][Math.max(0, Math.min(BINS - 1, bin))]++;
                }
                for (double v : values[r]) sd[r] += (v - mean[r]) * (v - mean[r]) / values[r].length;
                sd[r] = Math.sqrt(sd[r]);
            }
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            float f = ChartPainters.fs(p);
            ChartPainters.Box b = ChartPainters.box(spec, s, p, 36f, null);
            float pw = b.plotWidth(w);
            float ph = b.plotHeight(h);
            ChartPainters.titles(spec, s, p, w);
            ChartPainters.valueAxis(s, p, range, true, b.left, b.top, pw, ph);
            float row = ph / names.length;
            for (int r = 0; r < names.length; r++) {
                float base = b.top + (r + 1) * row;
                float room = row * 0.80f;
                int most = 1;
                int total = 0;
                for (int c : counts[r]) {
                    most = Math.max(most, c);
                    total += c;
                }
                double width = (range[1] - range[0]) / BINS;
                double peak = sd[r] > 0 ? total * width / (sd[r] * Math.sqrt(2 * Math.PI)) : 0;
                double top = Math.max(most, peak);
                int fill = GraphColors.blend(p.neutral(), p.seriesColor(0), 0.62f);
                for (int k = 0; k < BINS; k++) {
                    if (counts[r][k] == 0) continue;
                    s.rect(b.left + pw * k / BINS + 0.5f, base - (float) (counts[r][k] / top) * room,
                            b.left + pw * (k + 1) / BINS - 0.5f, base, fill, fill, 0f);
                }
                if (peak > 0) {
                    float[] xs = new float[121];
                    float[] ys = new float[121];
                    for (int i = 0; i < xs.length; i++) {
                        double v = range[0] + (range[1] - range[0]) * i / (xs.length - 1);
                        double z = (v - mean[r]) / sd[r];
                        xs[i] = b.left + pw * i / (xs.length - 1);
                        ys[i] = base - (float) (peak * Math.exp(-z * z / 2) / top) * room;
                    }
                    s.polyline(xs, ys, p.seriesColor(1), 2.8f * ChartPainters.ls(p));
                }
                s.line(b.left, base, b.left + pw, base, p.axis, r == names.length - 1 ? 2f : 1f, false);
                float size = Math.min(22f * f, row * 0.24f);
                s.text(names[r], b.left + pw - 4f, base - row + size * 1.15f, p.title, size,
                        GraphSurface.Align.RIGHT, false, 0);
            }
            s.text(spec.getXTitle(), b.left + pw / 2, b.top + ph + 62f * f, p.title, 24f * f,
                    GraphSurface.Align.CENTER, false, 0);
            ChartPainters.note(spec, s, p, b, h);
        }
    }

    /** "12.3%" for a legend entry. */
    public static String share(int part, int whole) {
        return String.format(Locale.US, "%.1f%%", 100.0 * part / whole);
    }
}
