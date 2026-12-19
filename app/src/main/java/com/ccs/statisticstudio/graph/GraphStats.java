package com.ccs.statisticstudio.graph;

import com.ccs.statisticstudio.engine.Distributions;

import java.util.Arrays;
import java.util.Locale;

/**
 * Pure numerical helpers behind the distribution graphs ({@code kdensity}, {@code qnorm},
 * {@code pnorm}) and the summary statistics used by {@code graph bar}. Kept free of
 * Android and dataset types so they can be unit tested directly.
 */
public final class GraphStats {

    private GraphStats() {
    }

    /** Kernels accepted by {@code kdensity, kernel()}, with Stata's definitions. */
    public enum Kernel {
        /** Stata's default: 3/(4 sqrt 5) (1 - z^2/5) on |z| < sqrt 5. */
        EPANECHNIKOV("epanechnikov"),
        /** The textbook Epanechnikov kernel 3/4 (1 - z^2) on |z| < 1. */
        EPAN2("epan2"),
        GAUSSIAN("gaussian"),
        BIWEIGHT("biweight"),
        TRIANGLE("triangle"),
        RECTANGLE("rectangle"),
        COSINE("cosine");

        public final String token;

        Kernel(String token) {
            this.token = token;
        }

        public static Kernel parse(String s) {
            if (s == null || s.trim().isEmpty()) return EPANECHNIKOV;
            String t = s.trim().toLowerCase(Locale.US);
            for (Kernel k : values()) {
                if (k.token.equals(t)) return k;
            }
            if (t.startsWith("epan") && !t.equals("epan2")) return EPANECHNIKOV;
            if (t.startsWith("gau") || t.equals("normal")) return GAUSSIAN;
            if (t.startsWith("biw")) return BIWEIGHT;
            if (t.startsWith("tri")) return TRIANGLE;
            if (t.startsWith("rec") || t.equals("uniform")) return RECTANGLE;
            if (t.startsWith("cos")) return COSINE;
            return null;
        }

        public double weight(double z) {
            double a = Math.abs(z);
            switch (this) {
                case EPANECHNIKOV:
                    return a < Math.sqrt(5) ? 0.75 / Math.sqrt(5) * (1 - z * z / 5.0) : 0;
                case EPAN2:
                    return a < 1 ? 0.75 * (1 - z * z) : 0;
                case GAUSSIAN:
                    return Distributions.normalDen(z);
                case BIWEIGHT:
                    return a < 1 ? 15.0 / 16.0 * (1 - z * z) * (1 - z * z) : 0;
                case TRIANGLE:
                    return a < 1 ? 1 - a : 0;
                case RECTANGLE:
                    return a < 1 ? 0.5 : 0;
                case COSINE:
                    return a < 0.5 ? 1 + Math.cos(2 * Math.PI * z) : 0;
                default:
                    return 0;
            }
        }
    }

    /** Non-missing values of {@code data}, sorted ascending. */
    public static double[] sortedFinite(double[] data) {
        int n = 0;
        double[] out = new double[data.length];
        for (double v : data) {
            if (!Double.isNaN(v) && !Double.isInfinite(v)
                    && !com.ccs.statisticstudio.model.StatMissingValue.isMissing(v)) {
                out[n++] = v;
            }
        }
        out = Arrays.copyOf(out, n);
        Arrays.sort(out);
        return out;
    }

    public static double mean(double[] x) {
        double s = 0;
        for (double v : x) s += v;
        return x.length == 0 ? Double.NaN : s / x.length;
    }

    /** Sample standard deviation (n - 1 denominator). */
    public static double sd(double[] x) {
        if (x.length < 2) return Double.NaN;
        double m = mean(x);
        double ss = 0;
        for (double v : x) ss += (v - m) * (v - m);
        return Math.sqrt(ss / (x.length - 1));
    }

    /**
     * Percentile with the definition used by {@code summarize, detail}: with
     * {@code nP/100 = j + g}, the result is {@code x(j+1)} when {@code g > 0} and the
     * mean of {@code x(j)} and {@code x(j+1)} otherwise. {@code sorted} must be ascending.
     */
    public static double percentile(double[] sorted, double p) {
        int n = sorted.length;
        if (n == 0) return Double.NaN;
        double np = n * p / 100.0;
        int j = (int) Math.floor(np + 1e-12);
        double g = np - j;
        if (j <= 0) return sorted[0];
        if (j >= n) return sorted[n - 1];
        if (g > 1e-12) return sorted[j];
        return (sorted[j - 1] + sorted[j]) / 2.0;
    }

    /**
     * Stata's default ("optimal" for a Gaussian density) kernel bandwidth:
     * {@code 0.9 * min(sd, IQR/1.349) * n^(-1/5)}.
     */
    public static double defaultBandwidth(double[] sorted) {
        double s = sd(sorted);
        double iqr = percentile(sorted, 75) - percentile(sorted, 25);
        double m = Math.min(s, iqr / 1.349);
        if (!(m > 0)) m = (s > 0) ? s : 1.0;
        return 0.9 * m / Math.pow(sorted.length, 0.2);
    }

    /** Kernel density estimate at each point of {@code at}. */
    public static double[] kde(double[] data, double[] at, Kernel kernel, double h) {
        int n = data.length;
        double[] f = new double[at.length];
        for (int i = 0; i < at.length; i++) {
            double s = 0;
            for (double v : data) {
                s += kernel.weight((at[i] - v) / h);
            }
            f[i] = s / (n * h);
        }
        return f;
    }

    /** {@code n} equally spaced points from {@code lo} to {@code hi} inclusive. */
    public static double[] grid(double lo, double hi, int n) {
        double[] g = new double[n];
        if (n == 1) {
            g[0] = lo;
            return g;
        }
        double step = (hi - lo) / (n - 1);
        for (int i = 0; i < n; i++) g[i] = lo + i * step;
        return g;
    }

    /**
     * Points of a {@code qnorm} plot: y = the sorted data, x = the matching quantiles of
     * a normal with the sample mean and sd, at plotting positions {@code i/(N+1)}.
     *
     * @return {x[], y[]}
     */
    public static double[][] qnormPoints(double[] sorted) {
        int n = sorted.length;
        double m = mean(sorted);
        double s = sd(sorted);
        double[] x = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = m + s * Distributions.invnormal((i + 1.0) / (n + 1.0));
        }
        return new double[][]{x, sorted.clone()};
    }

    /**
     * Points of a {@code pnorm} (standardised normal probability) plot: x = empirical
     * probability {@code i/(N+1)}, y = {@code Phi((x_i - mean)/sd)}.
     */
    public static double[][] pnormPoints(double[] sorted) {
        int n = sorted.length;
        double m = mean(sorted);
        double s = sd(sorted);
        double[] x = new double[n];
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = (i + 1.0) / (n + 1.0);
            y[i] = Distributions.normal((sorted[i] - m) / s);
        }
        return new double[][]{x, y};
    }

    /** Statistics accepted by {@code graph bar (stat)}. */
    public static double statistic(String stat, double[] values) {
        double[] v = sortedFinite(values);
        switch (stat) {
            case "mean":
                return mean(v);
            case "sum":
                double s = 0;
                for (double d : v) s += d;
                return s;
            case "count":
                return v.length;
            case "median":
            case "p50":
                return percentile(v, 50);
            case "min":
                return v.length == 0 ? Double.NaN : v[0];
            case "max":
                return v.length == 0 ? Double.NaN : v[v.length - 1];
            case "sd":
                return sd(v);
            default:
                if (stat.matches("p\\d{1,2}")) {
                    return percentile(v, Integer.parseInt(stat.substring(1)));
                }
                throw new IllegalArgumentException("statistic " + stat + " not allowed\nr(198);");
        }
    }
}
