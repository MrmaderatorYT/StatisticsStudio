package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Univariate and multivariate time-series estimators: unit-root tests (augmented
 * Dickey-Fuller, Phillips-Perron), autocorrelations, ARIMA by exact Gaussian maximum
 * likelihood (Kalman filter), vector autoregressions and their impulse responses.
 *
 * <p>Every routine takes plain arrays already in time order without gaps; the command
 * layer is responsible for ordering the sample and rejecting gaps.
 */
public final class TimeSeriesModels {

    private TimeSeriesModels() {
    }

    // =====================================================================
    // Small OLS helper
    // =====================================================================

    /** Least-squares fit of y on the columns of X (no implicit constant). */
    public static final class Ols {
        public double[] b;
        public double[] se;
        public double[] resid;
        public double rss;
        public double tss;
        public int n;
        public int k;
        public double[][] xtxInv;
        public double s2;
    }

    public static Ols ols(double[][] X, double[] y) {
        int n = y.length;
        int k = (n == 0) ? 0 : X[0].length;
        double[][] xtx = new double[k][k];
        double[] xty = new double[k];
        for (int i = 0; i < n; i++) {
            double[] row = X[i];
            for (int a = 0; a < k; a++) {
                xty[a] += row[a] * y[i];
                for (int c = a; c < k; c++) xtx[a][c] += row[a] * row[c];
            }
        }
        for (int a = 0; a < k; a++) for (int c = 0; c < a; c++) xtx[a][c] = xtx[c][a];
        double[][] inv = LinAlg.invert(xtx);
        if (inv == null) throw new IllegalStateException("regressors are collinear\nr(2001);");
        Ols o = new Ols();
        o.n = n;
        o.k = k;
        o.xtxInv = inv;
        o.b = LinAlg.multiply(inv, xty);
        o.resid = new double[n];
        double mean = 0;
        for (double v : y) mean += v;
        mean /= Math.max(1, n);
        for (int i = 0; i < n; i++) {
            double fit = 0;
            for (int a = 0; a < k; a++) fit += X[i][a] * o.b[a];
            o.resid[i] = y[i] - fit;
            o.rss += o.resid[i] * o.resid[i];
            o.tss += (y[i] - mean) * (y[i] - mean);
        }
        o.s2 = (n > k) ? o.rss / (n - k) : Double.NaN;
        o.se = new double[k];
        for (int a = 0; a < k; a++) o.se[a] = Math.sqrt(o.s2 * inv[a][a]);
        return o;
    }

    // =====================================================================
    // Unit-root tests
    // =====================================================================

    /** Deterministic terms of a unit-root regression. */
    public enum Deterministic { NONE, CONSTANT, TREND, DRIFT }

    public static final class UnitRootResult {
        public String test;
        public Deterministic det;
        public int nObs;
        public int lags;
        public double stat;        // Z(t) or ADF t
        public double[] cv = new double[3]; // 1%, 5%, 10%
        public double pValue = Double.NaN;  // MacKinnon approximate p (or t p with drift)
        public double zRho = Double.NaN;
        public double[] cvRho = new double[3];
        public Ols regression;
        public List<String> names = new ArrayList<>();
        public double rho;
    }

    /**
     * Augmented Dickey-Fuller: {@code D.y = a + b*L.y [+ d*t] + sum g_j*LjD.y + e}.
     * Matches Stata's {@code dfuller}: the trend variable is the observation's period
     * index, and lagged differences are included in the order L1D ... LkD.
     */
    public static UnitRootResult dfuller(double[] y, int lags, Deterministic det) {
        int T = y.length;
        int start = lags + 1;
        int n = T - start;
        if (n <= lags + 3) throw new IllegalStateException("insufficient observations\nr(2001);");
        List<String> names = new ArrayList<>();
        names.add("L1.");
        if (det == Deterministic.TREND) names.add("_trend");
        for (int j = 1; j <= lags; j++) names.add("L" + j + "D.");
        boolean cons = det != Deterministic.NONE;
        if (cons) names.add("_cons");
        int k = names.size();
        double[][] X = new double[n][k];
        double[] dy = new double[n];
        for (int r = 0; r < n; r++) {
            int t = start + r;
            dy[r] = y[t] - y[t - 1];
            int c = 0;
            X[r][c++] = y[t - 1];
            if (det == Deterministic.TREND) X[r][c++] = t + 1;
            for (int j = 1; j <= lags; j++) X[r][c++] = y[t - j] - y[t - j - 1];
            if (cons) X[r][c] = 1;
        }
        Ols o = ols(X, dy);
        UnitRootResult res = new UnitRootResult();
        res.test = "dfuller";
        res.det = det;
        res.nObs = n;
        res.lags = lags;
        res.regression = o;
        res.names = names;
        res.stat = o.b[0] / o.se[0];
        res.rho = o.b[0];
        fillCritical(res, n, o.n - o.k);
        return res;
    }

    /**
     * Phillips-Perron: {@code y = a + rho*L.y [+ d*t] + e} with the Newey-West long-run
     * variance of e (Bartlett kernel) correcting the rho and t statistics.
     */
    public static UnitRootResult pperron(double[] y, int nwLags, Deterministic det) {
        int T = y.length;
        int n = T - 1;
        if (n < 5) throw new IllegalStateException("insufficient observations\nr(2001);");
        if (nwLags < 0) nwLags = (int) Math.floor(4 * Math.pow(n / 100.0, 2.0 / 9.0));
        List<String> names = new ArrayList<>();
        names.add("L1.");
        if (det == Deterministic.TREND) names.add("_trend");
        boolean cons = det != Deterministic.NONE;
        if (cons) names.add("_cons");
        int k = names.size();
        double[][] X = new double[n][k];
        double[] yy = new double[n];
        for (int r = 0; r < n; r++) {
            int t = r + 1;
            yy[r] = y[t];
            int c = 0;
            X[r][c++] = y[t - 1];
            if (det == Deterministic.TREND) X[r][c++] = t + 1;
            if (cons) X[r][c] = 1;
        }
        Ols o = ols(X, yy);
        double[] u = o.resid;
        double g0 = 0;
        for (double v : u) g0 += v * v;
        g0 /= n;
        double lambda2 = g0;
        for (int j = 1; j <= nwLags; j++) {
            double gj = 0;
            for (int t = j; t < n; t++) gj += u[t] * u[t - j];
            gj /= n;
            lambda2 += 2.0 * (1.0 - j / (nwLags + 1.0)) * gj;
        }
        double s2 = o.s2;
        double rho = o.b[0];
        double seRho = o.se[0];
        double tRho = (rho - 1) / seRho;
        double lambda = Math.sqrt(lambda2);
        UnitRootResult res = new UnitRootResult();
        res.test = "pperron";
        res.det = det;
        res.nObs = n;
        res.lags = nwLags;
        res.regression = o;
        res.names = names;
        res.rho = rho;
        res.zRho = n * (rho - 1) - 0.5 * n * n * seRho * seRho / s2 * (lambda2 - g0);
        res.stat = Math.sqrt(g0 / lambda2) * tRho - 0.5 * (lambda2 - g0) / lambda * (n * seRho / Math.sqrt(s2));
        fillCritical(res, n, o.n - o.k);
        res.cvRho = interpolateTable(RHO_TABLE[tableIndex(det)], n);
        if (det == Deterministic.DRIFT) res.cvRho = new double[]{Double.NaN, Double.NaN, Double.NaN};
        return res;
    }

    private static void fillCritical(UnitRootResult res, int n, int dfResid) {
        if (res.det == Deterministic.DRIFT) {
            res.cv = new double[]{
                    -Distributions.invttail(dfResid, 0.01),
                    -Distributions.invttail(dfResid, 0.05),
                    -Distributions.invttail(dfResid, 0.10)};
            res.pValue = Distributions.t(dfResid, res.stat);
        } else {
            res.cv = interpolateTable(TAU_TABLE[tableIndex(res.det)], n);
            res.pValue = mackinnonP(res.stat, res.det);
        }
    }

    private static int tableIndex(Deterministic d) {
        switch (d) {
            case NONE: return 0;
            case TREND: return 2;
            default: return 1;
        }
    }

    /** Sample sizes of Fuller's (1976) tables; the last column is the asymptotic value. */
    private static final double[] TABLE_N = {25, 50, 100, 250, 500, Double.POSITIVE_INFINITY};

    /** Fuller (1976) Table 8.5.2 critical values of the t statistic; [case][level][size]. */
    private static final double[][][] TAU_TABLE = {
            {{-2.66, -2.62, -2.60, -2.58, -2.58, -2.58},
                    {-1.95, -1.95, -1.95, -1.95, -1.95, -1.95},
                    {-1.60, -1.61, -1.61, -1.62, -1.62, -1.62}},
            {{-3.75, -3.58, -3.51, -3.46, -3.44, -3.43},
                    {-3.00, -2.93, -2.89, -2.88, -2.87, -2.86},
                    {-2.63, -2.60, -2.58, -2.57, -2.57, -2.57}},
            {{-4.38, -4.15, -4.04, -3.99, -3.98, -3.96},
                    {-3.60, -3.50, -3.45, -3.43, -3.42, -3.41},
                    {-3.24, -3.18, -3.15, -3.13, -3.13, -3.12}}};

    /** Fuller (1976) Table 8.5.1 critical values of n(rho - 1). */
    private static final double[][][] RHO_TABLE = {
            {{-11.9, -12.9, -13.3, -13.6, -13.7, -13.8},
                    {-7.3, -7.7, -7.9, -8.0, -8.0, -8.1},
                    {-5.3, -5.5, -5.6, -5.7, -5.7, -5.7}},
            {{-17.2, -18.9, -19.8, -20.3, -20.5, -20.7},
                    {-12.5, -13.3, -13.7, -14.0, -14.0, -14.1},
                    {-10.2, -10.7, -11.0, -11.2, -11.2, -11.3}},
            {{-22.5, -25.7, -27.4, -28.4, -28.9, -29.5},
                    {-17.9, -19.8, -20.7, -21.3, -21.5, -21.8},
                    {-15.6, -16.8, -17.5, -18.0, -18.1, -18.3}}};

    /** Interpolates a Fuller table linearly in 1/n, as Stata does between tabulated sizes. */
    static double[] interpolateTable(double[][] table, int n) {
        double[] out = new double[3];
        double x = 1.0 / n;
        for (int lvl = 0; lvl < 3; lvl++) {
            double[] row = table[lvl];
            if (n <= TABLE_N[0]) {
                out[lvl] = row[0];
                continue;
            }
            out[lvl] = row[5];
            for (int i = 0; i < 5; i++) {
                if (n >= TABLE_N[i] && n <= TABLE_N[i + 1]) {
                    double x0 = 1.0 / TABLE_N[i];
                    double x1 = (i + 1 == 5) ? 0.0 : 1.0 / TABLE_N[i + 1];
                    double w = (x0 - x) / (x0 - x1);
                    out[lvl] = row[i] + w * (row[i + 1] - row[i]);
                    break;
                }
            }
        }
        return out;
    }

    // MacKinnon (1994) response surfaces for one integrated variable.
    private static final double[] TAU_MAX = {Double.POSITIVE_INFINITY, 2.74, 0.70};
    private static final double[] TAU_MIN = {-19.04, -18.83, -16.18};
    private static final double[] TAU_STAR = {-1.04, -1.61, -2.89};
    private static final double[][] SMALLP = {
            {0.6344, 1.2378, 3.2496 * 1e-2},
            {2.1659, 1.4412, 3.8269 * 1e-2},
            {3.2512, 1.6047, 4.9588 * 1e-2}};
    private static final double[][] LARGEP = {
            {0.4797, 9.3557 * 1e-1, -0.6999 * 1e-1, 3.3066 * 1e-2},
            {1.7339, 9.3202 * 1e-1, -1.2745 * 1e-1, -1.0368 * 1e-2},
            {2.5261, 6.1654 * 1e-1, -3.7956 * 1e-1, -6.0285 * 1e-2}};

    /** MacKinnon's (1994) approximate asymptotic p-value for a Dickey-Fuller t statistic. */
    public static double mackinnonP(double tau, Deterministic det) {
        int c = tableIndex(det);
        if (Double.isNaN(tau)) return Double.NaN;
        if (tau > TAU_MAX[c]) return 1.0;
        if (tau < TAU_MIN[c]) return 0.0;
        double[] coef = (tau <= TAU_STAR[c]) ? SMALLP[c] : LARGEP[c];
        double v = 0, pow = 1;
        for (double a : coef) {
            v += a * pow;
            pow *= tau;
        }
        return Distributions.normal(v);
    }

    // =====================================================================
    // Autocorrelations
    // =====================================================================

    public static final class Corrgram {
        public int n;
        public double[] ac;
        public double[] pac;
        public double[] q;
        public double[] pq;
        public double[] acSe;   // Bartlett standard errors
        public double pacSe;
    }

    public static Corrgram corrgram(double[] x, int lags) {
        int n = x.length;
        Corrgram c = new Corrgram();
        c.n = n;
        c.ac = new double[lags];
        c.pac = new double[lags];
        c.q = new double[lags];
        c.pq = new double[lags];
        c.acSe = new double[lags];
        c.pacSe = 1.0 / Math.sqrt(n);
        double m = 0;
        for (double v : x) m += v;
        m /= n;
        double d = 0;
        for (double v : x) d += (v - m) * (v - m);
        double qsum = 0, se2 = 0;
        for (int k = 1; k <= lags; k++) {
            double s = 0;
            for (int t = k; t < n; t++) s += (x[t] - m) * (x[t - k] - m);
            double r = s / d;
            c.ac[k - 1] = r;
            c.acSe[k - 1] = Math.sqrt((1.0 + 2.0 * se2) / n);
            se2 += r * r;
            qsum += r * r / (n - k);
            c.q[k - 1] = n * (n + 2.0) * qsum;
            c.pq[k - 1] = Distributions.chi2tail(k, c.q[k - 1]);
            c.pac[k - 1] = partialAutocorrelation(x, k);
        }
        return c;
    }

    /** Regression-based PAC: the coefficient on lag k in a regression on lags 1..k. */
    static double partialAutocorrelation(double[] x, int k) {
        int n = x.length - k;
        if (n <= k + 1) return Double.NaN;
        double[][] X = new double[n][k + 1];
        double[] y = new double[n];
        for (int r = 0; r < n; r++) {
            int t = r + k;
            y[r] = x[t];
            for (int j = 1; j <= k; j++) X[r][j - 1] = x[t - j];
            X[r][k] = 1;
        }
        try {
            return ols(X, y).b[k - 1];
        } catch (IllegalStateException e) {
            return Double.NaN;
        }
    }

    // =====================================================================
    // ARIMA by exact maximum likelihood
    // =====================================================================

    public static final class ArimaSpec {
        public int[] arLags = new int[0];
        public int[] maLags = new int[0];
        public boolean constant = true;
    }

    public static final class ArimaResult {
        public List<String> names = new ArrayList<>();
        public double[] b;
        public double[] se;
        public double[][] V;
        public double ll;
        public int nObs;
        public int iterations;
        public boolean converged;
        public double[] resid;
        public int nX;
        public boolean constant;
        public int nAr;
        public int nMa;
        public String vceType = "OPG";
    }

    /**
     * Fits {@code y_t = x_t b + c + u_t}, {@code u_t} ARMA with the given lags, by exact
     * Gaussian maximum likelihood via the Kalman filter. Parameter vector order:
     * regressors, constant, ar lags, ma lags, sigma.
     */
    public static ArimaResult arima(double[] y, double[][] X, ArimaSpec spec, boolean oim) {
        int n = y.length;
        int nx = (X == null) ? 0 : X[0].length;
        int nAr = spec.arLags.length, nMa = spec.maLags.length;
        int nb = nx + (spec.constant ? 1 : 0);
        int np = nb + nAr + nMa + 1;
        if (n <= np) throw new IllegalStateException("insufficient observations\nr(2001);");

        // Starting values: OLS for the mean equation, regression of the residual on its
        // AR lags for phi, zero for theta.
        double[] start = new double[np];
        double[] u = y.clone();
        if (nb > 0) {
            double[][] Z = new double[n][nb];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < nx; j++) Z[i][j] = X[i][j];
                if (spec.constant) Z[i][nx] = 1;
            }
            Ols o = ols(Z, y);
            System.arraycopy(o.b, 0, start, 0, nb);
            u = o.resid;
        }
        if (nAr > 0) {
            int maxP = spec.arLags[nAr - 1];
            int m = n - maxP;
            if (m > nAr + 2) {
                double[][] Z = new double[m][nAr];
                double[] yy = new double[m];
                for (int r = 0; r < m; r++) {
                    int t = r + maxP;
                    yy[r] = u[t];
                    for (int j = 0; j < nAr; j++) Z[r][j] = u[t - spec.arLags[j]];
                }
                try {
                    Ols o = ols(Z, yy);
                    for (int j = 0; j < nAr; j++) start[nb + j] = clamp(o.b[j], -0.95, 0.95);
                } catch (IllegalStateException ignored) {
                }
            }
        }
        double v = 0;
        for (double e : u) v += e * e;
        start[np - 1] = Math.sqrt(v / n);

        ArimaLik lik = new ArimaLik(y, X, nx, spec);
        double[] theta = Bfgs.maximize(lik::logLik, start, 300, 1e-9);
        ArimaResult res = new ArimaResult();
        res.iterations = Bfgs.lastIterations;
        res.converged = Bfgs.lastConverged;
        theta[np - 1] = Math.abs(theta[np - 1]);
        res.b = theta;
        res.ll = lik.logLik(theta);
        res.nObs = n;
        res.nX = nx;
        res.constant = spec.constant;
        res.nAr = nAr;
        res.nMa = nMa;

        double[][] info;
        if (oim) {
            info = numericHessian(lik::logLik, theta);
            for (double[] row : info) for (int j = 0; j < row.length; j++) row[j] = -row[j];
            res.vceType = "OIM";
        } else {
            // Outer product of per-observation scores, by central differences.
            double[][] scores = new double[n][np];
            for (int j = 0; j < np; j++) {
                double h = 1e-5 * Math.max(1.0, Math.abs(theta[j]));
                double[] tp = theta.clone(), tm = theta.clone();
                tp[j] += h;
                tm[j] -= h;
                double[] lp = lik.contributions(tp), lm = lik.contributions(tm);
                for (int t = 0; t < n; t++) scores[t][j] = (lp[t] - lm[t]) / (2 * h);
            }
            info = new double[np][np];
            for (int t = 0; t < n; t++)
                for (int a = 0; a < np; a++)
                    for (int c = 0; c < np; c++) info[a][c] += scores[t][a] * scores[t][c];
        }
        double[][] V = LinAlg.invert(info);
        if (V == null) V = LinAlg.pseudoInvertSymmetric(info);
        res.V = V;
        res.se = new double[np];
        for (int j = 0; j < np; j++) res.se[j] = (V == null) ? Double.NaN : Math.sqrt(Math.max(0, V[j][j]));
        res.resid = lik.innovations(theta);
        return res;
    }

    /** Exact log likelihood of the model at a given parameter vector (for checks and tests). */
    public static double arimaLogLik(double[] y, double[][] X, ArimaSpec spec, double[] theta) {
        int nx = (X == null) ? 0 : X[0].length;
        return new ArimaLik(y, X, nx, spec).logLik(theta);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** The exact ARMA likelihood for given parameters, from a Kalman filter. */
    static final class ArimaLik {
        final double[] y;
        final double[][] X;
        final int nx;
        final ArimaSpec spec;

        ArimaLik(double[] y, double[][] X, int nx, ArimaSpec spec) {
            this.y = y;
            this.X = X;
            this.nx = nx;
            this.spec = spec;
        }

        double logLik(double[] theta) {
            double[] c = contributions(theta);
            if (c == null) return Double.NEGATIVE_INFINITY;
            double s = 0;
            for (double v : c) s += v;
            return Double.isNaN(s) ? Double.NEGATIVE_INFINITY : s;
        }

        double[] contributions(double[] theta) {
            KalmanOut k = filter(theta);
            return (k == null) ? null : k.ll;
        }

        double[] innovations(double[] theta) {
            KalmanOut k = filter(theta);
            return (k == null) ? new double[y.length] : k.v;
        }

        KalmanOut filter(double[] theta) {
            int n = y.length;
            int nb = nx + (spec.constant ? 1 : 0);
            int p = spec.arLags.length == 0 ? 0 : spec.arLags[spec.arLags.length - 1];
            int q = spec.maLags.length == 0 ? 0 : spec.maLags[spec.maLags.length - 1];
            double[] phi = new double[p];
            double[] th = new double[q];
            for (int j = 0; j < spec.arLags.length; j++) phi[spec.arLags[j] - 1] = theta[nb + j];
            for (int j = 0; j < spec.maLags.length; j++)
                th[spec.maLags[j] - 1] = theta[nb + spec.arLags.length + j];
            double sigma = theta[theta.length - 1];
            double s2 = sigma * sigma;
            if (!(s2 > 0)) return null;
            double[] z = new double[n];
            for (int t = 0; t < n; t++) {
                double m = 0;
                for (int j = 0; j < nx; j++) m += X[t][j] * theta[j];
                if (spec.constant) m += theta[nx];
                z[t] = y[t] - m;
            }
            int r = Math.max(p, q + 1);
            double[] Rv = new double[r];
            Rv[0] = 1;
            for (int j = 1; j < r; j++) Rv[j] = (j - 1 < q) ? th[j - 1] : 0;
            double[] phiR = new double[r];
            for (int j = 0; j < p; j++) phiR[j] = phi[j];
            // Unconditional state covariance (scaled by sigma^2): P = T P T' + R R'.
            double[][] P = stationaryCov(phiR, Rv, r);
            if (P == null) return null;
            double[] a = new double[r];
            KalmanOut out = new KalmanOut(n);
            double ln2pi = Math.log(2 * Math.PI);
            for (int t = 0; t < n; t++) {
                double F = P[0][0];
                if (!(F > 0)) return null;
                double v = z[t] - a[0];
                out.v[t] = v;
                out.ll[t] = -0.5 * (ln2pi + Math.log(s2 * F) + v * v / (s2 * F));
                // Update.
                double[] K = new double[r];
                for (int i = 0; i < r; i++) K[i] = P[i][0] / F;
                double[] au = new double[r];
                for (int i = 0; i < r; i++) au[i] = a[i] + K[i] * v;
                double[][] Pu = new double[r][r];
                for (int i = 0; i < r; i++)
                    for (int j = 0; j < r; j++) Pu[i][j] = P[i][j] - K[i] * P[0][j];
                // Predict: T has phi in the first column and ones on the superdiagonal.
                double[] an = new double[r];
                for (int i = 0; i < r; i++) an[i] = phiR[i] * au[0] + ((i + 1 < r) ? au[i + 1] : 0);
                double[][] TP = new double[r][r];
                for (int i = 0; i < r; i++)
                    for (int j = 0; j < r; j++)
                        TP[i][j] = phiR[i] * Pu[0][j] + ((i + 1 < r) ? Pu[i + 1][j] : 0);
                double[][] Pn = new double[r][r];
                for (int i = 0; i < r; i++)
                    for (int j = 0; j < r; j++)
                        Pn[i][j] = TP[i][0] * phiR[j] + ((j + 1 < r) ? TP[i][j + 1] : 0) + Rv[i] * Rv[j];
                a = an;
                P = Pn;
            }
            return out;
        }
    }

    /**
     * One-step-ahead predictions of a zero-mean ARMA process from the Kalman filter, with
     * missing values allowed: a {@code NaN} in {@code z} is not observed, so the filter only
     * predicts through it (this is how dynamic, multi-step forecasts are produced).
     * {@code arma} holds the AR coefficients for {@code spec.arLags} followed by the MA
     * coefficients for {@code spec.maLags}. Returns {prediction, mse} for every t.
     */
    public static double[][] armaPredict(double[] z, ArimaSpec spec, double[] arma, double sigma) {
        int n = z.length;
        int p = spec.arLags.length == 0 ? 0 : spec.arLags[spec.arLags.length - 1];
        int q = spec.maLags.length == 0 ? 0 : spec.maLags[spec.maLags.length - 1];
        double[] phi = new double[p];
        double[] th = new double[q];
        for (int j = 0; j < spec.arLags.length; j++) phi[spec.arLags[j] - 1] = arma[j];
        for (int j = 0; j < spec.maLags.length; j++) th[spec.maLags[j] - 1] = arma[spec.arLags.length + j];
        double s2 = sigma * sigma;
        int r = Math.max(p, q + 1);
        double[] Rv = new double[r];
        Rv[0] = 1;
        for (int j = 1; j < r; j++) Rv[j] = (j - 1 < q) ? th[j - 1] : 0;
        double[] phiR = new double[r];
        for (int j = 0; j < p; j++) phiR[j] = phi[j];
        double[][] P = stationaryCov(phiR, Rv, r);
        if (P == null) throw new IllegalStateException("AR part of the model is not stationary\nr(498);");
        double[] a = new double[r];
        double[][] out = new double[2][n];
        for (int t = 0; t < n; t++) {
            double F = P[0][0];
            out[0][t] = a[0];
            out[1][t] = s2 * F;
            double[] au = a.clone();
            double[][] Pu = new double[r][];
            for (int i = 0; i < r; i++) Pu[i] = P[i].clone();
            if (!Double.isNaN(z[t]) && F > 0) {
                double v = z[t] - a[0];
                double[] K = new double[r];
                for (int i = 0; i < r; i++) K[i] = P[i][0] / F;
                for (int i = 0; i < r; i++) au[i] = a[i] + K[i] * v;
                for (int i = 0; i < r; i++)
                    for (int j = 0; j < r; j++) Pu[i][j] = P[i][j] - K[i] * P[0][j];
            }
            double[] an = new double[r];
            for (int i = 0; i < r; i++) an[i] = phiR[i] * au[0] + ((i + 1 < r) ? au[i + 1] : 0);
            double[][] TP = new double[r][r];
            for (int i = 0; i < r; i++)
                for (int j = 0; j < r; j++)
                    TP[i][j] = phiR[i] * Pu[0][j] + ((i + 1 < r) ? Pu[i + 1][j] : 0);
            double[][] Pn = new double[r][r];
            for (int i = 0; i < r; i++)
                for (int j = 0; j < r; j++)
                    Pn[i][j] = TP[i][0] * phiR[j] + ((j + 1 < r) ? TP[i][j + 1] : 0) + Rv[i] * Rv[j];
            a = an;
            P = Pn;
        }
        return out;
    }

    /** Moving-average matrices Phi_0..Phi_steps of a VAR (Phi_0 = I). */
    public static double[][][] varMa(VarResult v, int steps) {
        int K = v.endog.size();
        int p = v.A.length - 1;
        double[][][] phi = new double[steps + 1][K][K];
        for (int i = 0; i < K; i++) phi[0][i][i] = 1;
        for (int s = 1; s <= steps; s++)
            for (int j = 1; j <= Math.min(s, p); j++) {
                double[][] prod = LinAlg.multiply(v.A[j], phi[s - j]);
                for (int a = 0; a < K; a++) for (int b = 0; b < K; b++) phi[s][a][b] += prod[a][b];
            }
        return phi;
    }

    static final class KalmanOut {
        final double[] ll;
        final double[] v;

        KalmanOut(int n) {
            ll = new double[n];
            v = new double[n];
        }
    }

    /** Solves the discrete Lyapunov equation for the companion-form ARMA state. */
    static double[][] stationaryCov(double[] phi, double[] R, int r) {
        // Reject non-stationary AR parts: the companion matrix must have spectral radius < 1.
        if (!isStationary(phi)) return null;
        int m = r * r;
        double[][] A = new double[m][m];
        double[] rhs = new double[m];
        for (int i = 0; i < r; i++) {
            for (int j = 0; j < r; j++) {
                int row = i * r + j;
                A[row][row] += 1;
                // (T P T')_{ij} = sum_{k,l} T_ik P_kl T_jl
                for (int k = 0; k < r; k++) {
                    double tik = tEntry(phi, r, i, k);
                    if (tik == 0) continue;
                    for (int l = 0; l < r; l++) {
                        double tjl = tEntry(phi, r, j, l);
                        if (tjl == 0) continue;
                        A[row][k * r + l] -= tik * tjl;
                    }
                }
                rhs[row] = R[i] * R[j];
            }
        }
        double[][] inv = LinAlg.invert(A);
        if (inv == null) return null;
        double[] vec = LinAlg.multiply(inv, rhs);
        double[][] P = new double[r][r];
        for (int i = 0; i < r; i++) for (int j = 0; j < r; j++) P[i][j] = vec[i * r + j];
        return P;
    }

    private static double tEntry(double[] phi, int r, int i, int k) {
        double v = (k == 0) ? phi[i] : 0;
        if (k == i + 1) v += 1;
        return v;
    }

    /** Checks the AR polynomial's roots lie outside the unit circle (by power iteration bound). */
    static boolean isStationary(double[] phi) {
        int p = phi.length;
        while (p > 0 && phi[p - 1] == 0) p--;
        if (p == 0) return true;
        // Companion matrix powers must decay; use the Schur-Cohn (Jury) recursion.
        double[] a = new double[p];
        for (int i = 0; i < p; i++) a[i] = phi[i];
        for (int k = p; k >= 1; k--) {
            double kk = a[k - 1];
            if (Math.abs(kk) >= 1 - 1e-8) return false;
            double[] next = new double[k - 1];
            for (int i = 0; i < k - 1; i++) next[i] = (a[i] + kk * a[k - 2 - i]) / (1 - kk * kk);
            a = next;
        }
        return true;
    }

    // =====================================================================
    // Optimisation helpers
    // =====================================================================

    interface Objective {
        double value(double[] x);
    }

    /** BFGS maximiser with numerical gradients and a backtracking line search. */
    static final class Bfgs {
        static int lastIterations;
        static boolean lastConverged;

        static double[] maximize(Objective f, double[] x0, int maxIter, double tol) {
            int n = x0.length;
            double[] x = x0.clone();
            double fx = f.value(x);
            if (!Double.isFinite(fx)) {
                // Fall back to a conservative start: no ARMA dynamics.
                for (int i = 0; i < n - 1; i++) if (Math.abs(x[i]) < 1) x[i] = 0;
                fx = f.value(x);
            }
            double[][] H = identity(n);
            double[] g = gradient(f, x, fx);
            lastConverged = false;
            int it;
            for (it = 0; it < maxIter; it++) {
                double[] d = LinAlg.multiply(H, g);
                double slope = dot(d, g);
                if (slope <= 0) {
                    H = identity(n);
                    d = g.clone();
                    slope = dot(d, g);
                }
                double step = 1;
                double[] xn = null;
                double fn = Double.NEGATIVE_INFINITY;
                for (int ls = 0; ls < 60; ls++) {
                    xn = new double[n];
                    for (int i = 0; i < n; i++) xn[i] = x[i] + step * d[i];
                    fn = f.value(xn);
                    if (Double.isFinite(fn) && fn >= fx + 1e-4 * step * slope) break;
                    step *= 0.5;
                }
                if (!Double.isFinite(fn) || fn < fx) {
                    lastConverged = true;
                    break;
                }
                double[] gn = gradient(f, xn, fn);
                double[] s = new double[n], yv = new double[n];
                for (int i = 0; i < n; i++) {
                    s[i] = xn[i] - x[i];
                    yv[i] = -(gn[i] - g[i]);
                }
                double change = Math.abs(fn - fx) / (Math.abs(fx) + 1e-8);
                x = xn;
                fx = fn;
                g = gn;
                double sy = dot(s, yv);
                if (sy > 1e-12) {
                    double[] Hy = LinAlg.multiply(H, yv);
                    double yHy = dot(yv, Hy);
                    for (int i = 0; i < n; i++)
                        for (int j = 0; j < n; j++)
                            H[i][j] += ((sy + yHy) * s[i] * s[j]) / (sy * sy)
                                    - (Hy[i] * s[j] + s[i] * Hy[j]) / sy;
                }
                if (change < tol && maxAbs(g) < 1e-3) {
                    lastConverged = true;
                    it++;
                    break;
                }
            }
            lastIterations = it;
            return x;
        }

        static double[] gradient(Objective f, double[] x, double fx) {
            int n = x.length;
            double[] g = new double[n];
            for (int i = 0; i < n; i++) {
                double h = 1e-6 * Math.max(1.0, Math.abs(x[i]));
                double[] xp = x.clone(), xm = x.clone();
                xp[i] += h;
                xm[i] -= h;
                double fp = f.value(xp), fm = f.value(xm);
                if (Double.isFinite(fp) && Double.isFinite(fm)) g[i] = (fp - fm) / (2 * h);
                else if (Double.isFinite(fp)) g[i] = (fp - fx) / h;
                else if (Double.isFinite(fm)) g[i] = (fx - fm) / h;
            }
            return g;
        }
    }

    static double[][] numericHessian(Objective f, double[] x) {
        int n = x.length;
        double[][] H = new double[n][n];
        double f0 = f.value(x);
        double[] h = new double[n];
        for (int i = 0; i < n; i++) h[i] = 1e-4 * Math.max(1.0, Math.abs(x[i]));
        for (int i = 0; i < n; i++) {
            for (int j = i; j < n; j++) {
                double v;
                if (i == j) {
                    double[] xp = x.clone(), xm = x.clone();
                    xp[i] += h[i];
                    xm[i] -= h[i];
                    v = (f.value(xp) - 2 * f0 + f.value(xm)) / (h[i] * h[i]);
                } else {
                    double[] pp = x.clone(), pm = x.clone(), mp = x.clone(), mm = x.clone();
                    pp[i] += h[i]; pp[j] += h[j];
                    pm[i] += h[i]; pm[j] -= h[j];
                    mp[i] -= h[i]; mp[j] += h[j];
                    mm[i] -= h[i]; mm[j] -= h[j];
                    v = (f.value(pp) - f.value(pm) - f.value(mp) + f.value(mm)) / (4 * h[i] * h[j]);
                }
                H[i][j] = v;
                H[j][i] = v;
            }
        }
        return H;
    }

    private static double[][] identity(int n) {
        double[][] I = new double[n][n];
        for (int i = 0; i < n; i++) I[i][i] = 1;
        return I;
    }

    private static double dot(double[] a, double[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) s += a[i] * b[i];
        return s;
    }

    private static double maxAbs(double[] a) {
        double m = 0;
        for (double v : a) m = Math.max(m, Math.abs(v));
        return m;
    }

    // =====================================================================
    // Vector autoregression
    // =====================================================================

    public static final class VarResult {
        public List<String> endog;
        public int[] lags;
        public int nObs;
        public boolean constant;
        /** coef[eq][j] in order: lags of each variable (lag-major within variable), then _cons. */
        public double[][] coef;
        public double[][] se;
        public List<String> coefNames = new ArrayList<>();
        public double[] rmse;
        public double[] r2;
        public double[] chi2;
        public double[] pChi2;
        public double[][] sigmaMl;
        public double detSigmaMl;
        public double ll;
        public double aic;
        public double hqic;
        public double sbic;
        public double fpe;
        public int parmsPerEq;
        public double[][] xtxInv;
        /** Coefficient matrices A_l (K x K) indexed by lag 1..maxLag. */
        public double[][][] A;
    }

    /**
     * Equation-by-equation OLS VAR. {@code data[t][k]} holds variable k at time t; the
     * first {@code max(lags)} observations are used only as presample values.
     */
    public static VarResult var(double[][] data, List<String> names, int[] lags, boolean constant) {
        int T0 = data.length;
        int K = names.size();
        int maxLag = 0;
        for (int l : lags) maxLag = Math.max(maxLag, l);
        int T = T0 - maxLag;
        int kp = K * lags.length + (constant ? 1 : 0);
        if (T <= kp) throw new IllegalStateException("insufficient observations\nr(2001);");
        double[][] X = new double[T][kp];
        for (int r = 0; r < T; r++) {
            int t = r + maxLag;
            int c = 0;
            for (int k = 0; k < K; k++)
                for (int l : lags) X[r][c++] = data[t - l][k];
            if (constant) X[r][c] = 1;
        }
        VarResult res = new VarResult();
        res.endog = names;
        res.lags = lags;
        res.nObs = T;
        res.constant = constant;
        res.parmsPerEq = kp;
        for (String nm : names) for (int l : lags) res.coefNames.add("L" + (l == 1 ? "" : l) + "." + nm);
        if (constant) res.coefNames.add("_cons");
        res.coef = new double[K][];
        res.se = new double[K][kp];
        res.rmse = new double[K];
        res.r2 = new double[K];
        res.chi2 = new double[K];
        res.pChi2 = new double[K];
        double[][] resid = new double[K][];
        for (int k = 0; k < K; k++) {
            double[] y = new double[T];
            for (int r = 0; r < T; r++) y[r] = data[r + maxLag][k];
            Ols o = ols(X, y);
            res.coef[k] = o.b;
            resid[k] = o.resid;
            res.xtxInv = o.xtxInv;
            res.rmse[k] = Math.sqrt(o.rss / (T - kp));
            res.r2[k] = 1 - o.rss / o.tss;
        }
        res.sigmaMl = new double[K][K];
        for (int i = 0; i < K; i++)
            for (int j = 0; j < K; j++) {
                double s = 0;
                for (int r = 0; r < T; r++) s += resid[i][r] * resid[j][r];
                res.sigmaMl[i][j] = s / T;
            }
        for (int k = 0; k < K; k++) {
            for (int j = 0; j < kp; j++) res.se[k][j] = Math.sqrt(res.sigmaMl[k][k] * res.xtxInv[j][j]);
            // Wald test that all slope coefficients of the equation are zero.
            int m = kp - (constant ? 1 : 0);
            double[][] sub = new double[m][m];
            double[] bb = new double[m];
            for (int a = 0; a < m; a++) {
                bb[a] = res.coef[k][a];
                for (int c = 0; c < m; c++) sub[a][c] = res.sigmaMl[k][k] * res.xtxInv[a][c];
            }
            double[][] subInv = LinAlg.invert(sub);
            res.chi2[k] = (subInv == null) ? Double.NaN : LinAlg.quadraticForm(bb, subInv);
            res.pChi2[k] = Distributions.chi2tail(m, res.chi2[k]);
        }
        res.detSigmaMl = determinant(res.sigmaMl);
        double tp = (double) K * kp;
        res.ll = -0.5 * T * (K * (1 + Math.log(2 * Math.PI)) + Math.log(res.detSigmaMl));
        res.aic = -2 * res.ll / T + 2 * tp / T;
        res.sbic = -2 * res.ll / T + Math.log(T) * tp / T;
        res.hqic = -2 * res.ll / T + 2 * Math.log(Math.log(T)) * tp / T;
        res.fpe = res.detSigmaMl * Math.pow((T + (double) kp) / (T - (double) kp), K);
        res.A = new double[maxLag + 1][K][K];
        for (int k = 0; k < K; k++) {
            int c = 0;
            for (int v = 0; v < K; v++)
                for (int l : lags) res.A[l][k][v] = res.coef[k][c++];
        }
        return res;
    }

    public static double determinant(double[][] M) {
        int n = M.length;
        double[][] a = new double[n][];
        for (int i = 0; i < n; i++) a[i] = M[i].clone();
        double det = 1;
        for (int i = 0; i < n; i++) {
            int piv = i;
            for (int r = i + 1; r < n; r++) if (Math.abs(a[r][i]) > Math.abs(a[piv][i])) piv = r;
            if (a[piv][i] == 0) return 0;
            if (piv != i) {
                double[] t = a[i]; a[i] = a[piv]; a[piv] = t;
                det = -det;
            }
            det *= a[i][i];
            for (int r = i + 1; r < n; r++) {
                double f = a[r][i] / a[i][i];
                for (int c = i; c < n; c++) a[r][c] -= f * a[i][c];
            }
        }
        return det;
    }

    /** Lower-triangular Cholesky factor; null if not positive definite. */
    public static double[][] cholesky(double[][] S) {
        int n = S.length;
        double[][] L = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j <= i; j++) {
                double s = S[i][j];
                for (int k = 0; k < j; k++) s -= L[i][k] * L[j][k];
                if (i == j) {
                    if (s <= 0) return null;
                    L[i][i] = Math.sqrt(s);
                } else {
                    L[i][j] = s / L[j][j];
                }
            }
        }
        return L;
    }

    /** Impulse responses of a VAR for steps 0..steps. */
    public static final class Irf {
        public List<String> names;
        public int steps;
        /** irf[s][response][impulse] */
        public double[][][] irf;
        public double[][][] oirf;
        public double[][][] coirf;
        public double[][][] cirf;
        public double[][][] fevd;
    }

    public static Irf irf(VarResult v, int steps) {
        int K = v.endog.size();
        int p = v.A.length - 1;
        double[][][] phi = new double[steps + 1][K][K];
        for (int i = 0; i < K; i++) phi[0][i][i] = 1;
        for (int s = 1; s <= steps; s++)
            for (int j = 1; j <= Math.min(s, p); j++) {
                double[][] prod = LinAlg.multiply(v.A[j], phi[s - j]);
                for (int a = 0; a < K; a++) for (int b = 0; b < K; b++) phi[s][a][b] += prod[a][b];
            }
        double[][] P = cholesky(v.sigmaMl);
        if (P == null) throw new IllegalStateException("Sigma matrix is not positive definite\nr(506);");
        Irf r = new Irf();
        r.names = v.endog;
        r.steps = steps;
        r.irf = phi;
        r.oirf = new double[steps + 1][][];
        r.cirf = new double[steps + 1][K][K];
        r.coirf = new double[steps + 1][K][K];
        r.fevd = new double[steps + 1][K][K];
        double[][] mse = new double[K][K];
        double[] tot = new double[K];
        for (int s = 0; s <= steps; s++) {
            r.oirf[s] = LinAlg.multiply(phi[s], P);
            for (int a = 0; a < K; a++)
                for (int b = 0; b < K; b++) {
                    r.cirf[s][a][b] = phi[s][a][b] + (s > 0 ? r.cirf[s - 1][a][b] : 0);
                    r.coirf[s][a][b] = r.oirf[s][a][b] + (s > 0 ? r.coirf[s - 1][a][b] : 0);
                }
            // Stata's fevd at step s uses the responses at steps 0..s-1 (zero at step 0).
            if (s > 0) {
                for (int a = 0; a < K; a++)
                    for (int b = 0; b < K; b++) {
                        double o = r.oirf[s - 1][a][b];
                        mse[a][b] += o * o;
                        tot[a] += o * o;
                    }
                for (int a = 0; a < K; a++)
                    for (int b = 0; b < K; b++) r.fevd[s][a][b] = mse[a][b] / tot[a];
            }
        }
        return r;
    }

    /** Parses Stata numlists such as "1 2", "1/3" or "1(1)4" into sorted unique ints. */
    public static int[] parseNumlist(String s) {
        List<Integer> out = new ArrayList<>();
        for (String tok : s.trim().split("[\\s,]+")) {
            if (tok.isEmpty()) continue;
            if (tok.contains("/")) {
                String[] ab = tok.split("/");
                int a = Integer.parseInt(ab[0].trim()), b = Integer.parseInt(ab[1].trim());
                for (int i = a; i <= b; i++) out.add(i);
            } else if (tok.matches("\\d+\\(\\d+\\)\\d+")) {
                String[] parts = tok.split("[()]");
                int a = Integer.parseInt(parts[0]), st = Integer.parseInt(parts[1]),
                        b = Integer.parseInt(parts[2]);
                for (int i = a; i <= b; i += Math.max(1, st)) out.add(i);
            } else {
                out.add(Integer.parseInt(tok));
            }
        }
        int[] arr = out.stream().mapToInt(Integer::intValue).distinct().sorted().toArray();
        for (int v : arr) if (v < 1) throw new IllegalArgumentException("lags must be positive");
        return arr;
    }

    static String describe(int[] a) {
        return Arrays.toString(a);
    }
}
