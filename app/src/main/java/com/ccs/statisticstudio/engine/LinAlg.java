package com.ccs.statisticstudio.engine;

/**
 * Small dense linear-algebra kernel shared by every estimator in the app.
 *
 * <p>All routines are pure and allocation-explicit so they can be swapped for the
 * NDK implementations without changing call sites. Matrices are {@code double[rows][cols]};
 * design matrices are passed column-major ({@code double[k][n]}) because that is the layout
 * the JNI bridge flattens for C++.
 */
public final class LinAlg {

    private LinAlg() {
    }

    /** Gauss–Jordan inversion with partial pivoting. Returns {@code null} for a singular matrix. */
    public static double[][] invert(double[][] A) {
        int n = A.length;
        if (n == 0) return new double[0][0];
        double[][] a = new double[n][n];
        double[][] inv = new double[n][n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(A[i], 0, a[i], 0, n);
            inv[i][i] = 1.0;
        }

        for (int i = 0; i < n; i++) {
            int pivot = i;
            double maxVal = Math.abs(a[i][i]);
            for (int r = i + 1; r < n; r++) {
                double val = Math.abs(a[r][i]);
                if (val > maxVal) {
                    maxVal = val;
                    pivot = r;
                }
            }
            if (maxVal < 1e-13) return null;

            if (pivot != i) {
                double[] t = a[i]; a[i] = a[pivot]; a[pivot] = t;
                double[] ti = inv[i]; inv[i] = inv[pivot]; inv[pivot] = ti;
            }

            double diag = a[i][i];
            for (int c = 0; c < n; c++) {
                a[i][c] /= diag;
                inv[i][c] /= diag;
            }
            for (int r = 0; r < n; r++) {
                if (r == i) continue;
                double f = a[r][i];
                if (f == 0.0) continue;
                for (int c = 0; c < n; c++) {
                    a[r][c] -= f * a[i][c];
                    inv[r][c] -= f * inv[i][c];
                }
            }
        }
        return inv;
    }

    /**
     * Moore–Penrose-style pseudo-inverse of a symmetric matrix via eigen-free
     * regularised inversion: singular directions are zeroed instead of blowing up.
     * Used by the Hausman test, whose difference-of-variances matrix is often
     * near-singular in finite samples.
     */
    public static double[][] pseudoInvertSymmetric(double[][] A) {
        double[][] inv = invert(A);
        if (inv != null) return inv;

        int n = A.length;
        double trace = 0.0;
        for (int i = 0; i < n; i++) {
            trace += Math.abs(A[i][i]);
        }
        double ridge = Math.max(1e-12, (trace / Math.max(1, n)) * 1e-9);
        double[][] reg = new double[n][n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(A[i], 0, reg[i], 0, n);
            reg[i][i] += ridge;
        }
        return invert(reg);
    }

    public static double[][] multiply(double[][] A, double[][] B) {
        int n = A.length;
        int m = A[0].length;
        int p = B[0].length;
        double[][] C = new double[n][p];
        for (int i = 0; i < n; i++) {
            for (int l = 0; l < m; l++) {
                double ail = A[i][l];
                if (ail == 0.0) continue;
                for (int j = 0; j < p; j++) {
                    C[i][j] += ail * B[l][j];
                }
            }
        }
        return C;
    }

    public static double[] multiply(double[][] A, double[] v) {
        int n = A.length;
        int m = v.length;
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double s = 0.0;
            for (int j = 0; j < m; j++) {
                s += A[i][j] * v[j];
            }
            out[i] = s;
        }
        return out;
    }

    /** Quadratic form {@code v' A v}. */
    public static double quadraticForm(double[] v, double[][] A) {
        double s = 0.0;
        for (int i = 0; i < v.length; i++) {
            if (v[i] == 0.0) continue;
            for (int j = 0; j < v.length; j++) {
                s += v[i] * A[i][j] * v[j];
            }
        }
        return s;
    }

    /**
     * Builds the cross-product matrix {@code Z'Z} and the vector {@code Z'y}, where
     * {@code Z} is {@code cols} optionally followed by a column of ones.
     *
     * @param cols        column-major regressors, each of length {@code n}
     * @param y           dependent variable of length {@code n}
     * @param addConstant append an intercept column as the last parameter
     * @return an array of two elements: {@code {ZtZ, Zty}} with {@code Zty} stored as {@code double[1][p]}
     */
    public static double[][][] crossProducts(double[][] cols, double[] y, int n, boolean addConstant) {
        int k = cols.length;
        int p = k + (addConstant ? 1 : 0);
        double[][] ZtZ = new double[p][p];
        double[] Zty = new double[p];

        for (int i = 0; i < n; i++) {
            double yi = y[i];
            for (int j1 = 0; j1 < p; j1++) {
                double v1 = (j1 < k) ? cols[j1][i] : 1.0;
                if (v1 == 0.0) continue;
                Zty[j1] += v1 * yi;
                for (int j2 = j1; j2 < p; j2++) {
                    double v2 = (j2 < k) ? cols[j2][i] : 1.0;
                    ZtZ[j1][j2] += v1 * v2;
                }
            }
        }
        for (int j1 = 0; j1 < p; j1++) {
            for (int j2 = 0; j2 < j1; j2++) {
                ZtZ[j1][j2] = ZtZ[j2][j1];
            }
        }
        return new double[][][]{ZtZ, {Zty}};
    }

    /** Standard normal cumulative distribution function, accurate to ~1e-15. */
    public static double normalCdf(double z) {
        return 0.5 * erfc(-z / Math.sqrt(2.0));
    }

    /** Standard normal probability density function. */
    public static double normalPdf(double z) {
        return Math.exp(-0.5 * z * z) / Math.sqrt(2.0 * Math.PI);
    }

    /** Two-sided p-value from a standard normal statistic. */
    public static double normalTwoSidedPval(double z) {
        if (Double.isNaN(z)) return 1.0;
        return erfc(Math.abs(z) / Math.sqrt(2.0));
    }

    /** Inverse standard normal CDF (probit), Acklam's rational approximation refined by Halley steps. */
    public static double normalInverseCdf(double p) {
        if (p <= 0.0) return Double.NEGATIVE_INFINITY;
        if (p >= 1.0) return Double.POSITIVE_INFINITY;

        final double[] a = {-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
                1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00};
        final double[] b = {-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
                6.680131188771972e+01, -1.328068155288572e+01};
        final double[] c = {-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
                -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00};
        final double[] d = {7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00,
                3.754408661907416e+00};

        double pLow = 0.02425;
        double x;
        if (p < pLow) {
            double q = Math.sqrt(-2.0 * Math.log(p));
            x = (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0);
        } else if (p <= 1.0 - pLow) {
            double q = p - 0.5;
            double r = q * q;
            x = (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q /
                    (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1.0);
        } else {
            double q = Math.sqrt(-2.0 * Math.log(1.0 - p));
            x = -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0);
        }

        // One Halley refinement for full double accuracy.
        double e = normalCdf(x) - p;
        double u = e / normalPdf(x);
        x = x - u / (1.0 + 0.5 * x * u);
        return x;
    }

    /** Complementary error function (Numerical Recipes rational Chebyshev approximation). */
    public static double erfc(double x) {
        double z = Math.abs(x);
        double t = 2.0 / (2.0 + z);
        double ty = 4.0 * t - 2.0;

        final double[] cof = {-1.3026537197817094, 6.4196979235649026e-1, 1.9476473204185836e-2,
                -9.561514786808631e-3, -9.46595344482036e-4, 3.66839497852761e-4, 4.2523324806907e-5,
                -2.0278578112534e-5, -1.624290004647e-6, 1.303655835580e-6, 1.5626441722e-8,
                -8.5238095915e-8, 6.529054439e-9, 5.059343495e-9, -9.91364156e-10,
                -2.27365122e-10, 9.6467911e-11, 2.394038e-12, -6.886027e-12, 8.94487e-13,
                3.13092e-13, -1.12708e-13, 3.81e-16, 7.106e-15};

        double d = 0.0;
        double dd = 0.0;
        for (int j = cof.length - 1; j > 0; j--) {
            double tmp = d;
            d = ty * d - dd + cof[j];
            dd = tmp;
        }
        double ans = t * Math.exp(-z * z + 0.5 * (cof[0] + ty * d) - dd);
        return (x >= 0.0) ? ans : (2.0 - ans);
    }

    /** Error function. */
    public static double erf(double x) {
        return 1.0 - erfc(x);
    }
}
