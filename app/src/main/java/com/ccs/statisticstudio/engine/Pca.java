package com.ccs.statisticstudio.engine;

/** Principal components of a correlation or covariance matrix. */
public final class Pca {

    /** Eigenvalues, largest first. */
    public double[] eigenvalues;
    /** {@code vectors[variable][component]}, unit length columns. */
    public double[][] vectors;
    public double[] means;
    /** What each variable was divided by: its standard deviation, or 1 on covariances. */
    public double[] scales;
    public int n;
    public boolean covariance;

    private Pca() {
    }

    /** @param x complete cases, {@code [observation][variable]} */
    public static Pca fit(double[][] x, String[] names, boolean covariance) {
        int n = x.length;
        if (n < 2) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        int p = x[0].length;
        Pca r = new Pca();
        r.n = n;
        r.covariance = covariance;
        r.means = Clustering.mean(x);
        double[] sd = Clustering.sd(x);
        r.scales = new double[p];
        for (int j = 0; j < p; j++) {
            if (!(sd[j] > 0)) {
                throw new IllegalArgumentException(names[j] + " does not vary in the sample\nr(498);");
            }
            r.scales[j] = covariance ? 1 : sd[j];
        }
        double[][] c = new double[p][p];
        for (double[] row : x) {
            for (int a = 0; a < p; a++) {
                double za = (row[a] - r.means[a]) / r.scales[a];
                for (int b = a; b < p; b++) c[a][b] += za * (row[b] - r.means[b]) / r.scales[b];
            }
        }
        for (int a = 0; a < p; a++) {
            for (int b = a; b < p; b++) {
                c[a][b] /= n - 1;
                c[b][a] = c[a][b];
            }
        }
        double[][] v = new double[p][p];
        double[] e = jacobi(c, v);
        Integer[] order = new Integer[p];
        for (int i = 0; i < p; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Double.compare(e[b], e[a]));
        r.eigenvalues = new double[p];
        r.vectors = new double[p][p];
        for (int k = 0; k < p; k++) {
            r.eigenvalues[k] = Math.max(0, e[order[k]]);
            // The sign of a component is arbitrary; its largest loading is made positive.
            int big = 0;
            for (int j = 1; j < p; j++) {
                if (Math.abs(v[j][order[k]]) > Math.abs(v[big][order[k]]) + 1e-9) big = j;
            }
            double sign = v[big][order[k]] < 0 ? -1 : 1;
            for (int j = 0; j < p; j++) r.vectors[j][k] = sign * v[j][order[k]];
        }
        return r;
    }

    /** The score of one observation on component {@code k}. */
    public double score(double[] row, int k) {
        double s = 0;
        for (int j = 0; j < row.length; j++) s += (row[j] - means[j]) / scales[j] * vectors[j][k];
        return s;
    }

    public double totalVariance() {
        double s = 0;
        for (double v : eigenvalues) s += v;
        return s;
    }

    /**
     * Eigenvalues of a symmetric matrix by cyclic Jacobi rotations. Slow for large
     * matrices, but simple and accurate to rounding for the few dozen variables a
     * component analysis has.
     *
     * @param a destroyed
     * @param v receives the eigenvectors as columns
     */
    static double[] jacobi(double[][] a, double[][] v) {
        int n = a.length;
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) v[i][j] = i == j ? 1 : 0;
        for (int sweep = 0; sweep < 100; sweep++) {
            double off = 0;
            double diag = 0;
            for (int i = 0; i < n; i++) {
                diag += a[i][i] * a[i][i];
                for (int j = i + 1; j < n; j++) off += a[i][j] * a[i][j];
            }
            if (off <= 1e-28 * Math.max(diag, 1e-300)) break;
            for (int p = 0; p < n - 1; p++) {
                for (int q = p + 1; q < n; q++) {
                    if (a[p][q] == 0) continue;
                    double theta = (a[q][q] - a[p][p]) / (2 * a[p][q]);
                    double t = (theta >= 0 ? 1 : -1) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
                    double c = 1 / Math.sqrt(t * t + 1);
                    double s = t * c;
                    for (int k = 0; k < n; k++) {
                        double kp = a[k][p];
                        double kq = a[k][q];
                        a[k][p] = c * kp - s * kq;
                        a[k][q] = s * kp + c * kq;
                    }
                    for (int k = 0; k < n; k++) {
                        double pk = a[p][k];
                        double qk = a[q][k];
                        a[p][k] = c * pk - s * qk;
                        a[q][k] = s * pk + c * qk;
                    }
                    for (int k = 0; k < n; k++) {
                        double kp = v[k][p];
                        double kq = v[k][q];
                        v[k][p] = c * kp - s * kq;
                        v[k][q] = s * kp + c * kq;
                    }
                }
            }
        }
        double[] e = new double[n];
        for (int i = 0; i < n; i++) e[i] = a[i][i];
        return e;
    }
}
