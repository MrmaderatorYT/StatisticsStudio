package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Support vector classification (C-SVC).
 *
 * <p>The dual is solved by sequential minimal optimisation with second-order choice of the
 * working pair (Fan, Chen and Lin 2005), the method LIBSVM uses. Predictors are
 * standardised first, because the kernels measure distance and an income in thousands
 * would otherwise drown an age in years. More than two classes are handled by voting
 * between all pairs of classes.
 */
public final class Svm implements Classifier {

    /** Training needs a kernel row per support vector; beyond this a phone would crawl. */
    public static final int MAX_OBS = 10000;
    private static final double EPS = 1e-3;
    private static final double TAU = 1e-12;
    /** Memory for cached kernel rows. */
    private static final long CACHE_BYTES = 48L * 1024 * 1024;

    public enum Kernel {
        LINEAR("linear"), RBF("rbf"), POLY("poly");

        public final String token;

        Kernel(String token) {
            this.token = token;
        }

        public static Kernel parse(String s) {
            if (s == null) return RBF;
            String t = s.trim().toLowerCase(Locale.ROOT);
            if (t.equals("radial") || t.equals("gaussian")) return RBF;
            if (t.equals("polynomial")) return POLY;
            for (Kernel k : values()) if (k.token.equals(t)) return k;
            return null;
        }
    }

    public static final class Settings {
        public Kernel kernel = Kernel.RBF;
        /** Price of a training error; larger fits the sample more closely. */
        public double c = 1;
        /** Kernel width; NaN means one over the number of predictors. */
        public double gamma = Double.NaN;
        public int degree = 3;
        /** Called regularly so that the user can stop a long fit; may be null. */
        public Runnable check;
    }

    /** The boundary between two of the classes. */
    private static final class Pair {
        int positive;
        int negative;
        double[][] vectors;
        double[] coef;
        double rho;
        boolean converged;
    }

    private final Settings s;
    private final double gamma;
    private final double[] mean;
    private final double[] sd;
    private final int classes;
    private final List<Pair> pairs = new ArrayList<>();
    private int supportVectors;

    private Svm(Settings s, double gamma, double[] mean, double[] sd, int classes) {
        this.s = s;
        this.gamma = gamma;
        this.mean = mean;
        this.sd = sd;
        this.classes = classes;
    }

    /**
     * @param x complete cases, {@code [observation][predictor]}
     * @param y class index of each observation
     */
    public static Svm fit(double[][] x, int[] y, int classes, Settings s) {
        int n = x.length;
        if (n < 2) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        if (n > MAX_OBS) {
            throw new IllegalArgumentException("svm is limited to " + MAX_OBS + " observations; " + n
                    + " in the sample. Use an if or in range\nr(498);");
        }
        if (!(s.c > 0)) throw new IllegalArgumentException("c() must be positive\nr(198);");
        int p = x[0].length;
        double gamma = Double.isNaN(s.gamma) ? 1.0 / p : s.gamma;
        if (!(gamma > 0)) throw new IllegalArgumentException("gamma() must be positive\nr(198);");
        double[] sd = Clustering.sd(x);
        for (int j = 0; j < p; j++) if (!(sd[j] > 0)) sd[j] = 1;
        Svm m = new Svm(s, gamma, Clustering.mean(x), sd, classes);
        double[][] z = new double[n][];
        for (int i = 0; i < n; i++) z[i] = m.scale(x[i]);
        boolean[] support = new boolean[n];
        for (int a = 0; a < classes; a++) {
            for (int b = a + 1; b < classes; b++) {
                int[] rows = new int[n];
                int k = 0;
                int na = 0;
                for (int i = 0; i < n; i++) {
                    if (y[i] != a && y[i] != b) continue;
                    if (y[i] == a) na++;
                    rows[k++] = i;
                }
                // A class without observations (possible in a cross-validation fold) has no boundary.
                if (na == 0 || na == k) continue;
                m.pairs.add(m.solve(z, y, Arrays.copyOf(rows, k), a, b, support));
            }
        }
        for (boolean sv : support) if (sv) m.supportVectors++;
        return m;
    }

    private double[] scale(double[] row) {
        double[] z = new double[row.length];
        for (int j = 0; j < z.length; j++) z[j] = (row[j] - mean[j]) / sd[j];
        return z;
    }

    private double kernel(double[] a, double[] b) {
        switch (s.kernel) {
            case RBF:
                return Math.exp(-gamma * Clustering.dist2(a, b));
            case POLY:
                return Math.pow(gamma * dot(a, b) + 1, s.degree);
            default:
                return dot(a, b);
        }
    }

    private static double dot(double[] a, double[] b) {
        double v = 0;
        for (int i = 0; i < a.length; i++) v += a[i] * b[i];
        return v;
    }

    // =====================================================================
    // SMO
    // =====================================================================

    private Pair solve(double[][] z, int[] cls, int[] rows, int positive, int negative, boolean[] support) {
        int n = rows.length;
        double[] y = new double[n];
        double[] alpha = new double[n];
        double[] grad = new double[n];
        double[] diag = new double[n];
        for (int i = 0; i < n; i++) {
            y[i] = cls[rows[i]] == positive ? 1 : -1;
            grad[i] = -1;
            diag[i] = kernel(z[rows[i]], z[rows[i]]);
        }
        Cache cache = new Cache(n, (int) Math.max(2, Math.min(n, CACHE_BYTES / (4L * n + 64))));
        double c = s.c;
        Pair r = new Pair();
        r.positive = positive;
        r.negative = negative;
        long limit = Math.max(100000L, 100L * n);
        for (long it = 0; it < limit; it++) {
            if (s.check != null && (it & 127) == 0) s.check.run();
            // First index: the largest violation; second: the largest decrease it allows.
            int i = -1;
            double gMax = -Double.MAX_VALUE;
            for (int t = 0; t < n; t++) {
                boolean up = y[t] > 0 ? alpha[t] < c : alpha[t] > 0;
                if (up && -y[t] * grad[t] >= gMax) {
                    gMax = -y[t] * grad[t];
                    i = t;
                }
            }
            if (i < 0) {
                r.converged = true;
                break;
            }
            float[] ki = cache.row(i, z, rows);
            int j = -1;
            double gMin = Double.MAX_VALUE;
            double best = Double.MAX_VALUE;
            for (int t = 0; t < n; t++) {
                boolean low = y[t] > 0 ? alpha[t] > 0 : alpha[t] < c;
                if (!low) continue;
                double v = -y[t] * grad[t];
                gMin = Math.min(gMin, v);
                double diff = gMax - v;
                if (diff <= 0) continue;
                double curve = diag[i] + diag[t] - 2 * ki[t];
                if (curve <= 0) curve = TAU;
                double gain = -diff * diff / curve;
                if (gain <= best) {
                    best = gain;
                    j = t;
                }
            }
            if (gMax - gMin < EPS || j < 0) {
                r.converged = true;
                break;
            }
            float[] kj = cache.row(j, z, rows);
            double curve = diag[i] + diag[j] - 2 * ki[j];
            if (curve <= 0) curve = TAU;
            double oldI = alpha[i];
            double oldJ = alpha[j];
            // Move along the constraint sum(y * alpha) = 0, then back into the box.
            double step = (-y[i] * grad[i] + y[j] * grad[j]) / curve;
            double stepMax = Math.min(y[i] > 0 ? c - oldI : oldI, y[j] > 0 ? oldJ : c - oldJ);
            step = Math.min(step, stepMax);
            alpha[i] = clip(oldI + y[i] * step, c);
            alpha[j] = clip(oldJ - y[j] * step, c);
            double di = (alpha[i] - oldI) * y[i];
            double dj = (alpha[j] - oldJ) * y[j];
            for (int t = 0; t < n; t++) grad[t] += y[t] * (ki[t] * di + kj[t] * dj);
        }

        // The offset: the mean over free vectors, else the middle of the feasible interval.
        double sum = 0;
        int free = 0;
        double ub = Double.MAX_VALUE;
        double lb = -Double.MAX_VALUE;
        int sv = 0;
        for (int i = 0; i < n; i++) {
            double yg = y[i] * grad[i];
            if (alpha[i] >= c) {
                if (y[i] < 0) ub = Math.min(ub, yg);
                else lb = Math.max(lb, yg);
            } else if (alpha[i] <= 0) {
                if (y[i] > 0) ub = Math.min(ub, yg);
                else lb = Math.max(lb, yg);
            } else {
                free++;
                sum += yg;
            }
            if (alpha[i] > 0) sv++;
        }
        r.rho = free > 0 ? sum / free : (ub + lb) / 2;
        r.vectors = new double[sv][];
        r.coef = new double[sv];
        int k = 0;
        for (int i = 0; i < n; i++) {
            if (!(alpha[i] > 0)) continue;
            r.vectors[k] = z[rows[i]];
            r.coef[k++] = alpha[i] * y[i];
            support[rows[i]] = true;
        }
        return r;
    }

    /** Rounding must not leave a multiplier a hair inside its bound: it would count as free. */
    private static double clip(double a, double c) {
        if (a < 1e-12 * c) return 0;
        return a > c * (1 - 1e-12) ? c : a;
    }

    /** Kernel rows, the least recently used making way when memory is spent. */
    private final class Cache {
        private final float[][] row;
        private final long[] used;
        private final int capacity;
        private int held;
        private long clock;

        Cache(int n, int capacity) {
            row = new float[n][];
            used = new long[n];
            this.capacity = capacity;
        }

        float[] row(int i, double[][] z, int[] rows) {
            used[i] = ++clock;
            if (row[i] != null) return row[i];
            float[] r;
            if (held < capacity) {
                r = new float[row.length];
                held++;
            } else {
                int oldest = -1;
                for (int t = 0; t < row.length; t++) {
                    if (row[t] != null && t != i && (oldest < 0 || used[t] < used[oldest])) oldest = t;
                }
                r = row[oldest];
                row[oldest] = null;
            }
            for (int t = 0; t < r.length; t++) r[t] = (float) kernel(z[rows[i]], z[rows[t]]);
            row[i] = r;
            return r;
        }
    }

    // =====================================================================
    // Use
    // =====================================================================

    private double decision(Pair p, double[] z) {
        double v = -p.rho;
        for (int i = 0; i < p.vectors.length; i++) v += p.coef[i] * kernel(p.vectors[i], z);
        return v;
    }

    @Override
    public int classify(double[] x) {
        double[] z = scale(x);
        int[] votes = new int[classes];
        for (Pair p : pairs) votes[decision(p, z) > 0 ? p.positive : p.negative]++;
        int best = 0;
        for (int k = 1; k < classes; k++) if (votes[k] > votes[best]) best = k;
        return best;
    }

    /** Signed distance-like score of a two-class model: positive for the first class. */
    public double decision(double[] x) {
        if (pairs.size() != 1) throw new IllegalStateException("decision values need exactly two classes");
        return decision(pairs.get(0), scale(x));
    }

    public int getSupportVectors() {
        return supportVectors;
    }

    public double getGamma() {
        return gamma;
    }

    public boolean isConverged() {
        for (Pair p : pairs) if (!p.converged) return false;
        return true;
    }
}
