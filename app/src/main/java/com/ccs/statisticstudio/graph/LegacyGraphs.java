package com.ccs.statisticstudio.graph;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Builds {@link GraphSpec}s for the single-plot commands ({@code scatter},
 * {@code histogram}, {@code line}, {@code graph box}).
 *
 * <p>These plots used to have their own hand-written canvas code, which meant they could
 * not be exported, did not follow the rendering settings and could not be recoloured.
 * Expressing them as ordinary layers lets one renderer, one export path and one set of
 * settings serve every graph in the app.
 */
public final class LegacyGraphs {

    /** Number of histogram bins, as the old chart drew. */
    public static final int HISTOGRAM_BINS = 10;

    private LegacyGraphs() {
    }

    /**
     * Builds the graph for a legacy chart type.
     *
     * @param type one of {@code scatter}, {@code histogram}, {@code line}, {@code box}
     * @return the spec, or {@code null} when the type or a variable is unknown
     */
    public static GraphSpec build(DataFrame df, String type, String yVar, String xVar,
                                  double slope, double intercept) {
        if (df == null || type == null) return null;
        switch (type) {
            case "scatter":
                return scatter(yVar, xVar, column(df, xVar), column(df, yVar), true, slope, intercept);
            case "line":
                return line(yVar, xVar, column(df, xVar), column(df, yVar));
            case "histogram":
                return histogram(xVar, column(df, xVar));
            case "box":
                return box(xVar, column(df, xVar));
            default:
                return null;
        }
    }

    private static double[] column(DataFrame df, String name) {
        if (name == null) return null;
        Series s = df.getColumn(name);
        if (s == null) return null;
        double[] out = new double[df.getRowCount()];
        for (int i = 0; i < out.length; i++) out[i] = s.getDouble(i);
        return out;
    }

    /** Scatter plot with an optional fitted OLS line {@code y = slope * x + intercept}. */
    public static GraphSpec scatter(String yVar, String xVar, double[] x, double[] y,
                                    boolean withFit, double slope, double intercept) {
        if (x == null || y == null) return null;
        double[][] xy = completeCases(x, y);
        GraphSpec spec = new GraphSpec()
                .setTitle(GraphText.format("%s vs %s", yVar, xVar))
                .setXTitle(xVar)
                .setYTitle(yVar);

        GraphLayer points = new GraphLayer(GraphLayer.Kind.SCATTER, yVar, xVar);
        points.setData(xy[0], xy[1]);
        points.setMarkerSize(6f);
        spec.addLayer(points);

        if (withFit && (slope != 0.0 || intercept != 0.0) && xy[0].length > 1) {
            double lo = min(xy[0]);
            double hi = max(xy[0]);
            GraphLayer fit = new GraphLayer(GraphLayer.Kind.LFIT, yVar, xVar);
            fit.setFit(new double[]{lo, hi}, new double[]{slope * lo + intercept, slope * hi + intercept});
            spec.addLayer(fit);
        }
        return spec;
    }

    /** Points joined in data order, with markers. */
    public static GraphSpec line(String yVar, String xVar, double[] x, double[] y) {
        if (x == null || y == null) return null;
        double[][] xy = completeCases(x, y);
        GraphLayer layer = new GraphLayer(GraphLayer.Kind.CONNECTED, yVar, xVar);
        layer.setData(xy[0], xy[1]);
        return new GraphSpec()
                .setTitle(GraphText.format("%s over %s", yVar, xVar))
                .setXTitle(xVar)
                .setYTitle(yVar)
                .addLayer(layer);
    }

    /** Frequency histogram over {@link #HISTOGRAM_BINS} equal-width bins. */
    public static GraphSpec histogram(String var, double[] data) {
        if (data == null) return null;
        double[] v = nonMissing(data);
        GraphSpec spec = new GraphSpec()
                .setTitle(var)
                .setXTitle(var)
                .setYTitle(GraphText.of("Frequency"));
        if (v.length == 0) return spec;

        double lo = min(v);
        double hi = max(v);
        if (lo >= hi) {
            lo -= 1;
            hi += 1;
        }
        int[] counts = binCounts(v, lo, hi, HISTOGRAM_BINS);
        double binWidth = (hi - lo) / HISTOGRAM_BINS;

        double[] centres = new double[HISTOGRAM_BINS];
        double[] freq = new double[HISTOGRAM_BINS];
        int maxFreq = 0;
        for (int i = 0; i < HISTOGRAM_BINS; i++) {
            centres[i] = lo + (i + 0.5) * binWidth;
            freq[i] = counts[i];
            maxFreq = Math.max(maxFreq, counts[i]);
        }

        GraphLayer bars = new GraphLayer(GraphLayer.Kind.BAR, var, var);
        bars.setData(centres, freq);
        bars.setBarWidth(binWidth * 0.94);
        bars.setFillAlpha(0.45f);
        bars.setValueLabels(true);
        bars.setLegendLabel(GraphText.of("Frequency"));
        spec.addLayer(bars);
        spec.setRanges(lo, hi, 0, Math.max(1, Math.ceil(maxFreq * 1.15)));
        return spec;
    }

    /** Counts of {@code values} in {@code bins} equal-width bins over [lo, hi]. */
    public static int[] binCounts(double[] values, double lo, double hi, int bins) {
        int[] counts = new int[bins];
        double width = (hi - lo) / bins;
        for (double d : values) {
            int b = (int) Math.floor((d - lo) / width);
            if (b >= bins) b = bins - 1;
            if (b < 0) b = 0;
            counts[b]++;
        }
        return counts;
    }

    /** Box-and-whisker plot with Tukey fences at 1.5 IQR. */
    public static GraphSpec box(String var, double[] data) {
        if (data == null) return null;
        double[] v = nonMissing(data);
        GraphSpec spec = new GraphSpec()
                .setTitle(var)
                .setYTitle(var)
                .setShowXTickLabels(false);
        if (v.length < 4) return spec;

        double[] stats = fiveNumber(v);
        List<Double> outliers = new ArrayList<>();
        for (double d : v) {
            if (d < stats[0] || d > stats[4]) outliers.add(d);
        }
        double[] ox = new double[outliers.size()];
        double[] oy = new double[outliers.size()];
        for (int i = 0; i < oy.length; i++) {
            ox[i] = 0.5;
            oy[i] = outliers.get(i);
        }

        GraphLayer layer = new GraphLayer(GraphLayer.Kind.BOX, var, null);
        layer.setBox(0.5, stats);
        layer.setData(ox, oy);
        spec.addLayer(layer);

        double lo = v[0];
        double hi = v[v.length - 1];
        double pad = (hi - lo) * 0.1;
        if (pad == 0) pad = 1;
        spec.setRanges(0, 1, lo - pad, hi + pad);
        return spec;
    }

    /**
     * Lower whisker, Q1, median, Q3, upper whisker of sorted {@code v}, with the
     * whiskers at the most extreme points inside 1.5 IQR of the box. The quartiles are
     * those of {@code summarize, detail}.
     */
    public static double[] fiveNumber(double[] sorted) {
        int n = sorted.length;
        double q1 = GraphStats.percentile(sorted, 25);
        double med = GraphStats.percentile(sorted, 50);
        double q3 = GraphStats.percentile(sorted, 75);
        double iqr = q3 - q1;
        double lowFence = q1 - 1.5 * iqr;
        double highFence = q3 + 1.5 * iqr;

        double low = q1;
        for (double d : sorted) {
            if (d >= lowFence) {
                low = d;
                break;
            }
        }
        double high = q3;
        for (int i = n - 1; i >= 0; i--) {
            if (sorted[i] <= highFence) {
                high = sorted[i];
                break;
            }
        }
        return new double[]{low, q1, med, q3, high};
    }

    private static double[][] completeCases(double[] x, double[] y) {
        int n = Math.min(x.length, y.length);
        double[] xs = new double[n];
        double[] ys = new double[n];
        int k = 0;
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(x[i]) || Double.isNaN(y[i])) continue;
            xs[k] = x[i];
            ys[k] = y[i];
            k++;
        }
        return new double[][]{Arrays.copyOf(xs, k), Arrays.copyOf(ys, k)};
    }

    /** Non-missing values, sorted ascending. */
    private static double[] nonMissing(double[] data) {
        double[] out = new double[data.length];
        int k = 0;
        for (double d : data) {
            if (!Double.isNaN(d)) out[k++] = d;
        }
        out = Arrays.copyOf(out, k);
        Arrays.sort(out);
        return out;
    }

    private static double min(double[] v) {
        double m = Double.MAX_VALUE;
        for (double d : v) m = Math.min(m, d);
        return m;
    }

    private static double max(double[] v) {
        double m = -Double.MAX_VALUE;
        for (double d : v) m = Math.max(m, d);
        return m;
    }

    /** Lower-case type token check, for callers holding user text. */
    public static boolean isLegacyType(String type) {
        if (type == null) return false;
        String t = type.toLowerCase(Locale.US);
        return t.equals("scatter") || t.equals("line") || t.equals("histogram") || t.equals("box");
    }
}
