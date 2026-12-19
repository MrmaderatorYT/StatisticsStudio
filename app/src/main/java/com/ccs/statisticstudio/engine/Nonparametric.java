package com.ccs.statisticstudio.engine;

import java.util.Arrays;

/**
 * Numerical core of the nonparametric and contingency-table tests: ranking with ties,
 * Kendall's score and its variance, Shapiro–Wilk (Royston 1992/1995, AS R94),
 * Kolmogorov–Smirnov distributions, Fisher's exact test by enumeration and the
 * Pearson / likelihood-ratio statistics of a two-way table.
 *
 * <p>Every method here is pure: it takes complete-case arrays and returns numbers, so the
 * command layer owns missing-value handling and output.
 */
public final class Nonparametric {

    private Nonparametric() {
    }

    // =====================================================================
    // Ranks
    // =====================================================================

    /** Midranks (1-based) of {@code x}; tied values share the average of their ranks. */
    public static double[] ranks(double[] x) {
        int n = x.length;
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        Arrays.sort(idx, (a, b) -> Double.compare(x[a], x[b]));
        double[] r = new double[n];
        int i = 0;
        while (i < n) {
            int j = i;
            while (j + 1 < n && x[idx[j + 1]] == x[idx[i]]) j++;
            double avg = (i + j) / 2.0 + 1.0;
            for (int k = i; k <= j; k++) r[idx[k]] = avg;
            i = j + 1;
        }
        return r;
    }

    /** Sizes of tie groups (only groups with more than one member). */
    public static int[] tieSizes(double[] x) {
        double[] s = x.clone();
        Arrays.sort(s);
        int[] buf = new int[s.length];
        int m = 0;
        int i = 0;
        while (i < s.length) {
            int j = i;
            while (j + 1 < s.length && s[j + 1] == s[i]) j++;
            if (j > i) buf[m++] = j - i + 1;
            i = j + 1;
        }
        return Arrays.copyOf(buf, m);
    }

    /** {@code sum(t^3 - t)} over tie groups. */
    public static double tieSum(double[] x) {
        double s = 0;
        for (int t : tieSizes(x)) s += (double) t * t * t - t;
        return s;
    }

    public static double pearson(double[] x, double[] y) {
        int n = x.length;
        double mx = 0, my = 0;
        for (int i = 0; i < n; i++) {
            mx += x[i];
            my += y[i];
        }
        mx /= n;
        my /= n;
        double sxy = 0, sxx = 0, syy = 0;
        for (int i = 0; i < n; i++) {
            double dx = x[i] - mx, dy = y[i] - my;
            sxy += dx * dy;
            sxx += dx * dx;
            syy += dy * dy;
        }
        return sxy / Math.sqrt(sxx * syy);
    }

    // =====================================================================
    // Kendall
    // =====================================================================

    /** Kendall statistics: {score, tau_a, tau_b, se(score)}. */
    public static double[] kendall(double[] x, double[] y) {
        int n = x.length;
        double s = 0;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                s += Math.signum(x[i] - x[j]) * Math.signum(y[i] - y[j]);
            }
        }
        double nn = n;
        double n0 = nn * (nn - 1) / 2.0;
        double n1 = 0, n2 = 0, vt = 0, vu = 0, t1 = 0, u1 = 0, t2 = 0, u2 = 0;
        for (int t : tieSizes(x)) {
            n1 += t * (t - 1.0) / 2.0;
            vt += t * (t - 1.0) * (2.0 * t + 5);
            t1 += t * (t - 1.0);
            t2 += t * (t - 1.0) * (t - 2.0);
        }
        for (int u : tieSizes(y)) {
            n2 += u * (u - 1.0) / 2.0;
            vu += u * (u - 1.0) * (2.0 * u + 5);
            u1 += u * (u - 1.0);
            u2 += u * (u - 1.0) * (u - 2.0);
        }
        double v0 = nn * (nn - 1) * (2 * nn + 5);
        double var = (v0 - vt - vu) / 18.0;
        if (n > 1) var += t1 * u1 / (2.0 * nn * (nn - 1));
        if (n > 2) var += t2 * u2 / (9.0 * nn * (nn - 1) * (nn - 2));
        double tauA = s / n0;
        double tauB = s / Math.sqrt((n0 - n1) * (n0 - n2));
        return new double[]{s, tauA, tauB, Math.sqrt(var)};
    }

    // =====================================================================
    // Shapiro–Wilk (Royston)
    // =====================================================================

    private static double poly(double[] cc, int nord, double x) {
        double ret = cc[0];
        if (nord > 1) {
            double p = x * cc[nord - 1];
            for (int j = nord - 2; j > 0; j--) p = (p + cc[j]) * x;
            ret += p;
        }
        return ret;
    }

    /**
     * Shapiro–Wilk test. Returns {W, V, z, p}; {@code x} need not be sorted.
     * Valid for 4 &lt;= n &lt;= 5000 as in Royston (1995).
     */
    public static double[] swilk(double[] data) {
        double[] x = data.clone();
        Arrays.sort(x);
        int n = x.length;
        int nn2 = n / 2;
        double[] a = new double[nn2 + 1];
        double[] c1 = {0, 0.221157, -0.147981, -2.07119, 4.434685, -2.706056};
        double[] c2 = {0, 0.042981, -0.293762, -1.752461, 5.682633, -3.582633};
        double[] c3 = {0.544, -0.39978, 0.025054, -6.714e-4};
        double[] c4 = {1.3822, -0.77857, 0.062767, -0.0020322};
        double[] c5 = {-1.5861, -0.31082, -0.083751, 0.0038915};
        double[] c6 = {-0.4803, -0.082676, 0.0030302};
        double[] g = {-2.273, 0.459};
        double an = n;
        if (n == 3) {
            a[1] = Math.sqrt(0.5);
        } else {
            double an25 = an + 0.25;
            double summ2 = 0;
            double[] m = new double[nn2 + 1];
            for (int i = 1; i <= nn2; i++) {
                m[i] = Distributions.invnormal((i - 0.375) / an25);
                summ2 += m[i] * m[i];
            }
            summ2 *= 2;
            double ssumm2 = Math.sqrt(summ2);
            double rsn = 1.0 / Math.sqrt(an);
            double a1 = poly(c1, 6, rsn) - m[1] / ssumm2;
            int i1;
            double fac;
            if (n > 5) {
                i1 = 3;
                double a2 = -m[2] / ssumm2 + poly(c2, 6, rsn);
                fac = Math.sqrt((summ2 - 2 * m[1] * m[1] - 2 * m[2] * m[2])
                        / (1 - 2 * a1 * a1 - 2 * a2 * a2));
                a[2] = a2;
            } else {
                i1 = 2;
                fac = Math.sqrt((summ2 - 2 * m[1] * m[1]) / (1 - 2 * a1 * a1));
            }
            a[1] = a1;
            for (int i = i1; i <= nn2; i++) a[i] = -m[i] / fac;
        }
        double mean = 0;
        for (double v : x) mean += v;
        mean /= n;
        double ssq = 0;
        for (double v : x) ssq += (v - mean) * (v - mean);
        double num = 0;
        for (int i = 1; i <= nn2; i++) num += a[i] * (x[n - i] - x[i - 1]);
        double w = ssq > 0 ? num * num / ssq : 1.0;
        if (w > 1) w = 1;

        if (n == 3) {
            double pi6 = 1.90985931710274, stqr = 1.04719755119660;
            double pw = Math.max(0, pi6 * (Math.asin(Math.sqrt(w)) - stqr));
            return new double[]{w, Double.NaN, Double.NaN, pw};
        }
        double w1 = Math.log(1 - w);
        double xx = Math.log(an);
        double y, mu, s, medOneMinusW;
        if (n <= 11) {
            double gamma = poly(g, 2, an);
            if (w1 >= gamma) return new double[]{w, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 1e-99};
            y = -Math.log(gamma - w1);
            mu = poly(c3, 4, an);
            s = Math.exp(poly(c4, 4, an));
            medOneMinusW = Math.exp(gamma - Math.exp(-mu));
        } else {
            mu = poly(c5, 4, xx);
            s = Math.exp(poly(c6, 3, xx));
            y = w1;
            medOneMinusW = Math.exp(mu);
        }
        double z = (y - mu) / s;
        double p = 1 - Distributions.normal(z);
        double v = (1 - w) / medOneMinusW;
        return new double[]{w, v, z, p};
    }

    // =====================================================================
    // Kolmogorov–Smirnov
    // =====================================================================

    /** Asymptotic two-sided Kolmogorov tail {@code P(K > lambda)}. */
    public static double kolmogorovTail(double lambda) {
        if (lambda <= 0) return 1.0;
        if (lambda < 0.2) return 1.0;
        double sum = 0;
        for (int k = 1; k <= 200; k++) {
            double term = Math.exp(-2.0 * k * k * lambda * lambda);
            sum += (k % 2 == 1 ? 1 : -1) * term;
            if (term < 1e-16) break;
        }
        return Math.max(0, Math.min(1, 2 * sum));
    }

    /**
     * Exact permutation p-value of the two-sample combined statistic {@code D}: the
     * probability that a random assignment of group labels yields
     * {@code max|F1 - F2| >= D}. Ties are handled exactly by checking the empirical
     * distribution functions only where the pooled sorted sample changes value.
     *
     * @param boundary boundary[k] is true when the k-th and (k+1)-th smallest pooled
     *                 values differ (k = 1..n-1), or k == n
     */
    public static double ksExact(int n1, int n2, double d, boolean[] boundary) {
        double[][] p = new double[n1 + 1][n2 + 1];
        p[0][0] = 1.0;
        double tol = 1e-7;
        for (int i = 0; i <= n1; i++) {
            for (int j = 0; j <= n2; j++) {
                if (i == 0 && j == 0) continue;
                double v = 0;
                int rem = n1 + n2 - (i + j) + 1; // items left before the step
                if (i > 0) v += p[i - 1][j] * (double) (n1 - (i - 1)) / rem;
                if (j > 0) v += p[i][j - 1] * (double) (n2 - (j - 1)) / rem;
                int k = i + j;
                if (boundary[k] && Math.abs((double) i / n1 - (double) j / n2) >= d - tol) v = 0;
                p[i][j] = v;
            }
        }
        return Math.max(0, Math.min(1, 1 - p[n1][n2]));
    }

    // =====================================================================
    // Contingency tables
    // =====================================================================

    /** Expected counts under independence. */
    public static double[][] expected(long[][] t) {
        int r = t.length, c = t[0].length;
        double[] rs = new double[r], cs = new double[c];
        double n = 0;
        for (int i = 0; i < r; i++) {
            for (int j = 0; j < c; j++) {
                rs[i] += t[i][j];
                cs[j] += t[i][j];
                n += t[i][j];
            }
        }
        double[][] e = new double[r][c];
        for (int i = 0; i < r; i++) for (int j = 0; j < c; j++) e[i][j] = rs[i] * cs[j] / n;
        return e;
    }

    public static double pearsonChi2(long[][] t) {
        double[][] e = expected(t);
        double s = 0;
        for (int i = 0; i < t.length; i++) {
            for (int j = 0; j < t[0].length; j++) {
                double d = t[i][j] - e[i][j];
                s += d * d / e[i][j];
            }
        }
        return s;
    }

    public static double lrChi2(long[][] t) {
        double[][] e = expected(t);
        double s = 0;
        for (int i = 0; i < t.length; i++) {
            for (int j = 0; j < t[0].length; j++) {
                if (t[i][j] > 0) s += t[i][j] * Math.log(t[i][j] / e[i][j]);
            }
        }
        return 2 * s;
    }

    /** Cramér's V; signed for 2x2 tables as in Stata. */
    public static double cramersV(long[][] t) {
        int r = t.length, c = t[0].length;
        if (r == 2 && c == 2) {
            double a = t[0][0], b = t[0][1], cc = t[1][0], d = t[1][1];
            return (a * d - b * cc) / Math.sqrt((a + b) * (cc + d) * (a + cc) * (b + d));
        }
        double n = 0;
        for (long[] row : t) for (long v : row) n += v;
        return Math.sqrt(pearsonChi2(t) / (n * Math.min(r - 1, c - 1)));
    }

    private static double[] logFactorials(int n) {
        double[] lf = new double[n + 1];
        for (int i = 2; i <= n; i++) lf[i] = lf[i - 1] + Math.log(i);
        return lf;
    }

    /** Thrown when exact enumeration would take too long. */
    public static class TooLargeException extends RuntimeException {
        public TooLargeException() {
            super("table too large for exact computation");
        }
    }

    /**
     * Fisher's exact test. Returns {two-sided p, one-sided p}; the one-sided value is
     * {@code NaN} unless the table is 2x2.
     */
    public static double[] fisherExact(long[][] t, long maxNodes) {
        int r = t.length, c = t[0].length;
        int[] rs = new int[r], cs = new int[c];
        int n = 0;
        for (int i = 0; i < r; i++) {
            for (int j = 0; j < c; j++) {
                rs[i] += (int) t[i][j];
                cs[j] += (int) t[i][j];
                n += (int) t[i][j];
            }
        }
        double[] lf = logFactorials(n);
        double konst = -lf[n];
        for (int v : rs) konst += lf[v];
        for (int v : cs) konst += lf[v];
        double obs = konst;
        for (long[] row : t) for (long v : row) obs -= lf[(int) v];

        if (r == 2 && c == 2) {
            int r1 = rs[0], c1 = cs[0];
            int lo = Math.max(0, r1 + c1 - n), hi = Math.min(r1, c1);
            int a = (int) t[0][0];
            double two = 0, left = 0, right = 0;
            for (int x = lo; x <= hi; x++) {
                double lp = konst - lf[x] - lf[r1 - x] - lf[c1 - x] - lf[n - r1 - c1 + x];
                double p = Math.exp(lp);
                if (lp <= obs + 1e-7) two += p;
                if (x <= a) left += p;
                if (x >= a) right += p;
            }
            return new double[]{Math.min(1, two), Math.min(1, Math.min(left, right))};
        }

        double[] acc = new double[1];
        long[] nodes = new long[1];
        int[] colLeft = cs.clone();
        enumerate(0, 0, rs[0], rs, colLeft, r, c, konst, lf, obs, acc, nodes, maxNodes);
        return new double[]{Math.min(1, acc[0]), Double.NaN};
    }

    /**
     * Depth-first enumeration over cells in row-major order. {@code rowLeft} is what
     * remains to place in the current row; the last column of a row and the last row
     * are determined by the margins.
     */
    private static void enumerate(int i, int j, int rowLeft, int[] rs, int[] colLeft,
                                  int r, int c, double logp, double[] lf, double obs,
                                  double[] acc, long[] nodes, long maxNodes) {
        if (++nodes[0] > maxNodes) throw new TooLargeException();
        if (i == r - 1) {
            // last row is forced: cells equal remaining column totals
            double lp = logp;
            for (int k = 0; k < c; k++) lp -= lf[colLeft[k]];
            if (lp <= obs + 1e-7) acc[0] += Math.exp(lp);
            return;
        }
        if (j == c - 1) {
            int v = rowLeft;
            if (v > colLeft[j]) return;
            colLeft[j] -= v;
            enumerate(i + 1, 0, rs[i + 1], rs, colLeft, r, c, logp - lf[v], lf, obs, acc, nodes, maxNodes);
            colLeft[j] += v;
            return;
        }
        // remaining capacity of later columns in this row bounds the minimum here
        int later = 0;
        for (int k = j + 1; k < c; k++) later += colLeft[k];
        int min = Math.max(0, rowLeft - later);
        int max = Math.min(rowLeft, colLeft[j]);
        for (int v = min; v <= max; v++) {
            colLeft[j] -= v;
            enumerate(i, j + 1, rowLeft - v, rs, colLeft, r, c, logp - lf[v], lf, obs, acc, nodes, maxNodes);
            colLeft[j] += v;
        }
    }
}
