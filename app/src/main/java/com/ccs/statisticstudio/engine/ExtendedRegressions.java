package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Additional regression estimators: {@code qreg}, {@code heckman}, {@code cloglog},
 * {@code zip}, {@code zinb}, {@code xtlogit}, {@code xtprobit} and {@code xtpoisson}.
 *
 * <p>Every estimator returns a {@link MultiFit}: the full parameter vector across all
 * equations, its covariance, the per-parameter equation/label, ancillary (transformed)
 * parameters and the header statistics. The command layer turns the main equation into
 * a {@link RegressionResult} for {@code predict}/{@code esttab}, and publishes the whole
 * vector to {@code e(b)}/{@code e(V)}.
 */
public final class ExtendedRegressions {

    private ExtendedRegressions() {
    }

    // =====================================================================
    // Result container
    // =====================================================================

    /** A transformed parameter reported under the table (rho, sigma, alpha, ...). */
    public static class Aux {
        public final String label;
        public final double est;
        public final double se;
        public final double lo;
        public final double hi;

        public Aux(String label, double est, double se, double lo, double hi) {
            this.label = label;
            this.est = est;
            this.se = se;
            this.lo = lo;
            this.hi = hi;
        }
    }

    public static class MultiFit {
        public String title;
        public String kind;
        public String depVar;
        public int n;
        public double[] b;
        public double[][] V;
        /** Equation name per parameter; "" for the main equation. */
        public List<String> eq = new ArrayList<>();
        public List<String> labels = new ArrayList<>();
        /** Number of leading parameters that form the main (predictable) equation. */
        public int mainCount;
        public boolean mainHasCons = true;
        public List<String> mainColumns = new ArrayList<>();
        public boolean tStats;
        public int dfResid;
        public double ll = Double.NaN;
        /** Header rows: {left caption, key, value}. */
        public List<String[]> header = new ArrayList<>();
        public List<Aux> aux = new ArrayList<>();
        public List<String> footer = new ArrayList<>();
        public List<String> notes = new ArrayList<>();
        public Map<String, Double> stats = new LinkedHashMap<>();
        public int iterations;
        /** Index of the first parameter of an ancillary block shown after a divider. */
        public int ancillaryStart = -1;

        public double se(int j) {
            double v = V[j][j];
            return v > 0 ? Math.sqrt(v) : 0.0;
        }
    }

    // =====================================================================
    // Design helpers
    // =====================================================================

    static class Data {
        double[][] x;
        double[] y;
        int[] rows;
        List<String> names;
        List<String> columns;
        int n;
        int p;
    }

    static Data design(DataFrame df, List<String> terms, String dep, List<String> extra,
                       boolean[] filter, boolean cons) {
        DesignMatrix dm = DesignMatrix.build(df, terms, dep, extra, filter);
        int n = dm.getRowCount();
        int k = dm.getColumnCount();
        int p = k + (cons ? 1 : 0);
        List<double[]> cols = dm.getColumns();
        Data d = new Data();
        d.x = new double[n][p];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < k; j++) d.x[i][j] = cols.get(j)[i];
            if (cons) d.x[i][k] = 1.0;
        }
        d.columns = new ArrayList<>(dm.getColumnNames());
        d.names = new ArrayList<>(d.columns);
        if (cons) d.names.add("_cons");
        d.rows = dm.getRowIndices();
        d.y = (dep != null) ? dm.extractY(df, dep) : null;
        d.n = n;
        d.p = p;
        return d;
    }

    /**
     * BFGS ascent with backtracking from {@code start} (robust far from the optimum, where
     * the Hessian may be indefinite), then Newton polishing and the ML covariance from
     * {@link GeneralMle}.
     */
    static GeneralMle.Result fit(GeneralMle.Objective obj, double[] start) {
        int p = start.length;
        double[] x = start.clone();
        double f = obj.logLikelihood(x);
        if (!Double.isFinite(f)) return GeneralMle.maximize(obj, start);
        double[] g = obj.gradient(x);
        double[][] H = new double[p][p];
        for (int i = 0; i < p; i++) H[i][i] = 1.0 / Math.max(1.0, Math.sqrt(dot(g, g)));
        for (int it = 0; it < 300; it++) {
            double[] d = LinAlg.multiply(H, g);
            double slope = dot(d, g);
            if (slope <= 0) {
                for (int i = 0; i < p; i++) {
                    Arrays.fill(H[i], 0);
                    H[i][i] = 1.0 / Math.max(1.0, Math.sqrt(dot(g, g)));
                }
                d = LinAlg.multiply(H, g);
                slope = dot(d, g);
            }
            double step = 1.0, fn = Double.NEGATIVE_INFINITY;
            double[] xn = null;
            for (int h = 0; h < 50; h++) {
                xn = new double[p];
                for (int i = 0; i < p; i++) xn[i] = x[i] + step * d[i];
                obj.constrain(xn);
                fn = obj.logLikelihood(xn);
                if (Double.isFinite(fn) && fn >= f + 1e-4 * step * slope) break;
                step *= 0.5;
            }
            if (!Double.isFinite(fn) || fn < f) break;
            double[] gn = obj.gradient(xn);
            double[] sv = new double[p], yv = new double[p];
            for (int i = 0; i < p; i++) {
                sv[i] = xn[i] - x[i];
                yv[i] = g[i] - gn[i];
            }
            double done = Math.abs(fn - f) / (1 + Math.abs(fn));
            x = xn;
            f = fn;
            g = gn;
            if (done < 1e-12) break;
            double sy = dot(sv, yv);
            if (sy > 1e-14) {
                // Inverse-Hessian update for minimising -f.
                double[] Hy = LinAlg.multiply(H, yv);
                double yHy = dot(yv, Hy);
                for (int i = 0; i < p; i++) {
                    for (int j = 0; j < p; j++) {
                        H[i][j] += ((sy + yHy) * sv[i] * sv[j]) / (sy * sy)
                                - (Hy[i] * sv[j] + sv[i] * Hy[j]) / sy;
                    }
                }
            }
        }
        GeneralMle.Result r = GeneralMle.maximize(obj, x);
        r.iterations += 0;
        return r;
    }

    static double dot(double[] a, double[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) s += a[i] * b[i];
        return s;
    }

    static double dot(double[] a, double[] b, int off) {
        double s = 0;
        for (int i = 0; i < a.length; i++) s += a[i] * b[off + i];
        return s;
    }

    static double[] wls(double[][] x, double[] y, double[] w) {
        int n = x.length, p = x[0].length;
        double[][] xtx = new double[p][p];
        double[] xty = new double[p];
        for (int i = 0; i < n; i++) {
            double wi = (w == null) ? 1.0 : w[i];
            for (int a = 0; a < p; a++) {
                double v = wi * x[i][a];
                xty[a] += v * y[i];
                for (int c = 0; c < p; c++) xtx[a][c] += v * x[i][c];
            }
        }
        double[][] inv = LinAlg.invert(xtx);
        if (inv == null) inv = LinAlg.pseudoInvertSymmetric(xtx);
        return LinAlg.multiply(inv, xty);
    }

    static double[][] crossInv(double[][] x) {
        int p = x[0].length;
        double[][] xtx = new double[p][p];
        for (double[] row : x) {
            for (int a = 0; a < p; a++) for (int c = 0; c < p; c++) xtx[a][c] += row[a] * row[c];
        }
        double[][] inv = LinAlg.invert(xtx);
        return inv != null ? inv : LinAlg.pseudoInvertSymmetric(xtx);
    }

    static void requireObs(int n, int p) {
        if (n == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        if (n <= p) {
            throw new IllegalArgumentException("insufficient observations (" + n + " obs, "
                    + p + " parameters)\nr(2001);");
        }
    }

    static double waldChi2(double[] b, double[][] V, int from, int count) {
        if (count <= 0) return 0;
        double[] sub = new double[count];
        double[][] vs = new double[count][count];
        for (int i = 0; i < count; i++) {
            sub[i] = b[from + i];
            for (int j = 0; j < count; j++) vs[i][j] = V[from + i][from + j];
        }
        double[][] inv = LinAlg.invert(vs);
        if (inv == null) inv = LinAlg.pseudoInvertSymmetric(vs);
        return LinAlg.quadraticForm(sub, inv);
    }

    static String fmt(String pattern, Object... args) {
        return String.format(java.util.Locale.US, pattern, args);
    }

    static double logistic(double e) {
        if (e >= 0) return 1.0 / (1.0 + Math.exp(-e));
        double x = Math.exp(e);
        return x / (1.0 + x);
    }

    /** log Phi(z) with a tail-safe expansion. */
    static double logPhi(double z) {
        if (z > -30) return Math.log(Math.max(LinAlg.normalCdf(z), 1e-300));
        return -0.5 * z * z - Math.log(-z) - 0.5 * Math.log(2 * Math.PI);
    }

    /** phi(z)/Phi(z), stable in the left tail. */
    static double mills(double z) {
        if (z < -30) return -z;
        double c = LinAlg.normalCdf(z);
        if (c < 1e-300) return -z;
        return LinAlg.normalPdf(z) / c;
    }

    static double logGamma(double x) {
        return JavaStatEngine.logGamma(x);
    }

    // =====================================================================
    // qreg
    // =====================================================================

    public static MultiFit qreg(DataFrame df, String dep, List<String> terms, double tau) {
        if (!(tau > 0 && tau < 1)) {
            throw new IllegalArgumentException("quantile(" + tau + ") out of range\nr(198);");
        }
        Data d = design(df, terms, dep, null, null, true);
        requireObs(d.n, d.p);
        int n = d.n, p = d.p;
        double[] b = rqSolve(d.x, d.y, tau);
        double minDev = rqObjective(d.x, d.y, b, tau);

        double[][] ones = new double[n][1];
        for (double[] r : ones) r[0] = 1.0;
        double[] b0 = rqSolve(ones, d.y, tau);
        double rawDev = rqObjective(ones, d.y, b0, tau);

        // Sparsity by the fitted method with the Hall-Sheather bandwidth (Stata default).
        double zq = LinAlg.normalInverseCdf(tau);
        double h = Math.pow(n, -1.0 / 3.0) * Math.pow(LinAlg.normalInverseCdf(0.975), 2.0 / 3.0)
                * Math.pow(1.5 * Math.pow(LinAlg.normalPdf(zq), 2) / (2 * zq * zq + 1), 1.0 / 3.0);
        double hLo = Math.max(1e-4, tau - h), hHi = Math.min(1 - 1e-4, tau + h);
        double[] bHi = rqSolve(d.x, d.y, hHi);
        double[] bLo = rqSolve(d.x, d.y, hLo);
        double[] xbar = new double[p];
        for (double[] r : d.x) for (int j = 0; j < p; j++) xbar[j] += r[j] / n;
        double sparsity = 0;
        for (int j = 0; j < p; j++) sparsity += xbar[j] * (bHi[j] - bLo[j]);
        sparsity /= (hHi - hLo);
        double[][] inv = crossInv(d.x);
        double[][] V = new double[p][p];
        double scale = tau * (1 - tau) * sparsity * sparsity;
        for (int a = 0; a < p; a++) for (int c = 0; c < p; c++) V[a][c] = scale * inv[a][c];

        MultiFit f = new MultiFit();
        f.kind = "qreg";
        f.depVar = dep;
        f.n = n;
        f.b = b;
        f.V = V;
        for (String s : d.names) {
            f.eq.add("");
            f.labels.add(s);
        }
        f.mainCount = p;
        f.mainColumns = d.columns;
        f.tStats = true;
        f.dfResid = n - p;
        f.title = Math.abs(tau - 0.5) < 1e-12 ? "Median regression"
                : fmt("%s quantile regression", ordinal(tau));
        double r2 = rawDev > 0 ? 1 - minDev / rawDev : 0;
        f.header.add(new String[]{f.title, "Number of obs", String.valueOf(n)});
        f.header.add(new String[]{fmt("  Raw sum of deviations %10.6g (about %s)", rawDev, trimNum(b0[0])), "", ""});
        f.header.add(new String[]{fmt("  Min sum of deviations %10.6g", minDev), "Pseudo R2",
                fmt("%.4f", r2)});
        f.stats.put("q", tau);
        f.stats.put("q_v", b0[0]);
        f.stats.put("sum_adev", minDev);
        f.stats.put("sum_rdev", rawDev);
        f.stats.put("r2_p", r2);
        f.stats.put("f_r", 1.0 / sparsity);
        f.stats.put("sparsity", sparsity);
        f.stats.put("bwidth", h);
        return f;
    }

    private static String trimNum(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) return String.valueOf((long) Math.rint(v));
        return fmt("%.6g", v);
    }

    private static String ordinal(double tau) {
        double pct = tau * 100;
        String s = (Math.abs(pct - Math.rint(pct)) < 1e-9) ? String.valueOf((long) Math.rint(pct))
                : fmt("%.4g", pct);
        return "." + s.replace(".", "") + " Quantile";
    }

    static double rqObjective(double[][] x, double[] y, double[] b, double tau) {
        double s = 0;
        for (int i = 0; i < x.length; i++) {
            double r = y[i] - dot(x[i], b);
            s += r * (r >= 0 ? tau : tau - 1);
        }
        return s;
    }

    /**
     * Exact quantile-regression solution by a vertex-exchange (simplex-type) descent:
     * start from the p observations closest to an IRLS fit, then repeatedly move along the
     * edge with the steepest decrease of the check-function objective, with an exact
     * weighted-median line search, until no edge descends.
     */
    public static double[] rqSolve(double[][] x, double[] y, double tau) {
        int n = x.length, p = x[0].length;
        double[] b = wls(x, y, null);
        double scale = 0;
        for (double v : y) scale += Math.abs(v);
        scale = Math.max(1e-12, scale / n);
        double[] w = new double[n];
        for (int it = 0; it < 60; it++) {
            for (int i = 0; i < n; i++) {
                double r = y[i] - dot(x[i], b);
                w[i] = (r >= 0 ? tau : 1 - tau) / Math.max(Math.abs(r), 1e-7 * scale);
            }
            b = wls(x, y, w);
        }

        Integer[] order = new Integer[n];
        final double[] absr = new double[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
            absr[i] = Math.abs(y[i] - dot(x[i], b));
        }
        Arrays.sort(order, (a, c) -> Double.compare(absr[a], absr[c]));
        int[] basis = chooseBasis(x, order, p);
        if (basis == null) return b;

        boolean[] inBasis = new boolean[n];
        for (int h : basis) inBasis[h] = true;
        double eps = 1e-10 * scale;
        int maxIter = 50 * n + 200;
        for (int iter = 0; iter < maxIter; iter++) {
            double[][] xh = new double[p][];
            double[] yh = new double[p];
            for (int j = 0; j < p; j++) {
                xh[j] = x[basis[j]];
                yh[j] = y[basis[j]];
            }
            double[][] inv = LinAlg.invert(xh);
            if (inv == null) break;
            b = LinAlg.multiply(inv, yh);
            double[] r = new double[n];
            for (int i = 0; i < n; i++) r[i] = y[i] - dot(x[i], b);

            double bestG = -1e-12;
            int bestJ = -1;
            double[] bestD = null;
            double[] bestXd = null;
            for (int j = 0; j < p; j++) {
                for (int s = -1; s <= 1; s += 2) {
                    double[] dir = new double[p];
                    for (int k = 0; k < p; k++) dir[k] = s * inv[k][j];
                    double[] xd = new double[n];
                    double g = (s > 0) ? (1 - tau) : tau;
                    for (int i = 0; i < n; i++) {
                        if (inBasis[i]) continue;
                        xd[i] = dot(x[i], dir);
                        if (Math.abs(r[i]) > eps) {
                            g -= xd[i] * (r[i] > 0 ? tau : tau - 1);
                        } else {
                            g += xd[i] > 0 ? (1 - tau) * xd[i] : -tau * xd[i];
                        }
                    }
                    double norm = Math.sqrt(dot(dir, dir));
                    double gn = g / Math.max(norm, 1e-300);
                    if (gn < bestG) {
                        bestG = gn;
                        bestJ = j;
                        bestD = dir;
                        bestXd = xd;
                    }
                }
            }
            if (bestJ < 0) break;

            // Line search: slope starts at g and rises by |x_i d| at each breakpoint.
            double g = bestG * Math.sqrt(dot(bestD, bestD));
            List<double[]> bps = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (inBasis[i] || Math.abs(r[i]) <= eps || bestXd[i] == 0) continue;
                double t = r[i] / bestXd[i];
                if (t > 0) bps.add(new double[]{t, i});
            }
            if (bps.isEmpty()) break;
            bps.sort((a, c) -> Double.compare(a[0], c[0]));
            int enter = -1;
            double slope = g;
            for (double[] bp : bps) {
                int i = (int) bp[1];
                slope += Math.abs(bestXd[i]);
                if (slope >= 0) {
                    enter = i;
                    break;
                }
            }
            if (enter < 0) break;
            inBasis[basis[bestJ]] = false;
            basis[bestJ] = enter;
            inBasis[enter] = true;
        }
        return b;
    }

    private static int[] chooseBasis(double[][] x, Integer[] order, int p) {
        List<double[]> ortho = new ArrayList<>();
        int[] basis = new int[p];
        int m = 0;
        for (Integer idx : order) {
            double[] v = Arrays.copyOf(x[idx], p);
            double orig = Math.sqrt(dot(v, v));
            if (orig == 0) continue;
            for (double[] q : ortho) {
                double c = dot(v, q);
                for (int k = 0; k < p; k++) v[k] -= c * q[k];
            }
            double nv = Math.sqrt(dot(v, v));
            if (nv > 1e-9 * orig) {
                for (int k = 0; k < p; k++) v[k] /= nv;
                ortho.add(v);
                basis[m++] = idx;
                if (m == p) return basis;
            }
        }
        return null;
    }

    // =====================================================================
    // Binary helpers (probit/logit/cloglog), used by heckman, cloglog, xt*
    // =====================================================================

    enum Link { LOGIT, PROBIT, CLOGLOG }

    /** log f(y|eta) and d/deta for a binary outcome. */
    static double binLl(Link link, double y, double eta, double[] score) {
        switch (link) {
            case LOGIT: {
                double p = logistic(eta);
                score[0] = y - p;
                return y > 0 ? -Math.log1p(Math.exp(-eta)) : -Math.log1p(Math.exp(eta));
            }
            case PROBIT: {
                double q = y > 0 ? 1 : -1;
                double m = mills(q * eta);
                score[0] = q * m;
                return logPhi(q * eta);
            }
            default: {
                double e = Math.exp(Math.min(eta, 700));
                if (y > 0) {
                    double emu = Math.exp(-e);
                    double denom = -Math.expm1(-e);
                    score[0] = (denom > 1e-300) ? e * emu / denom : 1.0;
                    return (denom > 1e-300) ? Math.log(denom) : eta;
                }
                score[0] = -e;
                return -e;
            }
        }
    }

    static GeneralMle.Result binaryFit(final double[][] x, final double[] y, final Link link) {
        final int n = x.length, p = x[0].length;
        GeneralMle.Objective obj = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] b) {
                double ll = 0;
                double[] s = new double[1];
                for (int i = 0; i < n; i++) ll += binLl(link, y[i], dot(x[i], b), s);
                return ll;
            }

            @Override
            public double[] gradient(double[] b) {
                double[] g = new double[p];
                double[] s = new double[1];
                for (int i = 0; i < n; i++) {
                    binLl(link, y[i], dot(x[i], b), s);
                    for (int j = 0; j < p; j++) g[j] += s[0] * x[i][j];
                }
                return g;
            }
        };
        double ybar = 0;
        for (double v : y) ybar += v;
        ybar /= n;
        double[] start = new double[p];
        start[p - 1] = (link == Link.LOGIT) ? Math.log(ybar / (1 - ybar))
                : (link == Link.PROBIT) ? LinAlg.normalInverseCdf(ybar)
                : Math.log(-Math.log(1 - ybar));
        return fit(obj, start);
    }

    static double binaryNullLl(double[] y) {
        int n = y.length;
        double k = 0;
        for (double v : y) k += v;
        if (k == 0 || k == n) return 0;
        double pb = k / n;
        return k * Math.log(pb) + (n - k) * Math.log(1 - pb);
    }

    static void checkBinary(double[] y, String dep) {
        boolean any0 = false, any1 = false;
        for (double v : y) {
            if (v == 0) any0 = true;
            else any1 = true;
        }
        if (!any0 || !any1) {
            throw new IllegalArgumentException("outcome does not vary; remember:\n"
                    + "                                  0 = negative outcome,\n"
                    + "        all other nonmissing values = positive outcome\nr(2000);");
        }
        for (int i = 0; i < y.length; i++) y[i] = (y[i] != 0) ? 1 : 0;
    }

    // =====================================================================
    // cloglog
    // =====================================================================

    public static MultiFit cloglog(DataFrame df, String dep, List<String> terms) {
        Data d = design(df, terms, dep, null, null, true);
        requireObs(d.n, d.p);
        checkBinary(d.y, dep);
        GeneralMle.Result r = binaryFit(d.x, d.y, Link.CLOGLOG);
        double llNull = binaryNullLl(d.y);
        MultiFit f = singleEq("cloglog", "Complementary log-log regression", dep, d, r);
        int zeros = 0;
        for (double v : d.y) if (v == 0) zeros++;
        double chi2 = 2 * (r.logLikelihood - llNull);
        int k = d.p - 1;
        f.header.add(new String[]{"Complementary log-log regression", "Number of obs", String.valueOf(d.n)});
        f.header.add(new String[]{"", "Zero outcomes", String.valueOf(zeros)});
        f.header.add(new String[]{"", "Nonzero outcomes", String.valueOf(d.n - zeros)});
        f.header.add(new String[]{"", "", ""});
        f.header.add(new String[]{"", fmt("LR chi2(%d)", k), fmt("%.2f", chi2)});
        f.header.add(new String[]{fmt("Log likelihood = %.5f", r.logLikelihood), "Prob > chi2",
                fmt("%.4f", JavaStatEngine.chiSquarePVal(chi2, k))});
        f.stats.put("ll_0", llNull);
        f.stats.put("chi2", chi2);
        f.stats.put("chi2_df", (double) k);
        f.stats.put("chi2_p", JavaStatEngine.chiSquarePVal(chi2, k));
        f.stats.put("N_f", (double) zeros);
        f.stats.put("N_s", (double) (d.n - zeros));
        return f;
    }

    private static MultiFit singleEq(String kind, String title, String dep, Data d, GeneralMle.Result r) {
        MultiFit f = new MultiFit();
        f.kind = kind;
        f.title = title;
        f.depVar = dep;
        f.n = d.n;
        f.b = r.params;
        f.V = r.covariance;
        f.ll = r.logLikelihood;
        f.iterations = r.iterations;
        for (String s : d.names) {
            f.eq.add("");
            f.labels.add(s);
        }
        f.mainCount = d.p;
        f.mainColumns = d.columns;
        f.stats.put("ll", r.logLikelihood);
        f.stats.put("converged", r.converged ? 1.0 : 0.0);
        return f;
    }

    // =====================================================================
    // heckman
    // =====================================================================

    /**
     * Heckman selection model.
     *
     * @param selDep selection indicator variable, or null for {@code select(varlist)} where
     *               an observation is selected when {@code dep} is non-missing
     */
    public static MultiFit heckman(DataFrame df, String dep, List<String> terms,
                                   String selDep, List<String> selTerms, boolean twostep) {
        int N = df.getRowCount();
        Series ycol = df.getColumn(dep);
        // Selection sample: selection regressors (and indicator) non-missing.
        Data zd = design(df, selTerms, selDep, null, null, true);
        boolean[] inSel = new boolean[N];
        for (int r : zd.rows) inSel[r] = true;
        boolean[] selected = new boolean[N];
        for (int i = 0; i < zd.n; i++) {
            int row = zd.rows[i];
            if (selDep != null) {
                selected[row] = zd.y[i] != 0;
            } else {
                double v = ycol.getDouble(row);
                selected[row] = !StatMissingValue.isMissing(v) && !Double.isNaN(v);
            }
        }
        boolean[] outFilter = new boolean[N];
        for (int r = 0; r < N; r++) outFilter[r] = inSel[r] && selected[r];
        Data xd = design(df, terms, dep, null, outFilter, true);
        // Selected observations with missing outcome-equation data leave the sample.
        boolean[] usable = new boolean[N];
        for (int r : xd.rows) usable[r] = true;
        boolean[] finalFilter = new boolean[N];
        for (int r = 0; r < N; r++) finalFilter[r] = inSel[r] && (!selected[r] || usable[r]);
        zd = design(df, selTerms, selDep, null, finalFilter, true);

        int n = zd.n, n1 = xd.n;
        if (n1 == 0 || n1 == n) {
            throw new IllegalArgumentException("selection indicator does not vary\nr(2000);");
        }
        requireObs(n1, xd.p + 1);
        int[] xIndex = new int[N];
        Arrays.fill(xIndex, -1);
        for (int i = 0; i < n1; i++) xIndex[xd.rows[i]] = i;
        final double[] s = new double[n];
        final int[] map = new int[n];
        for (int i = 0; i < n; i++) {
            map[i] = xIndex[zd.rows[i]];
            s[i] = map[i] >= 0 ? 1 : 0;
        }

        // Step 1: probit.
        GeneralMle.Result pr = binaryFit(zd.x, s, Link.PROBIT);
        double[] g = pr.params;
        int kx = xd.p, kz = zd.p;
        double[][] xs = new double[n1][kx + 1];
        double[] delta = new double[n1];
        double[][] zsel = new double[n1][];
        for (int i = 0; i < n; i++) {
            int j = map[i];
            if (j < 0) continue;
            double a = dot(zd.x[i], g);
            double lam = mills(a);
            System.arraycopy(xd.x[j], 0, xs[j], 0, kx);
            xs[j][kx] = lam;
            delta[j] = lam * (lam + a);
            zsel[j] = zd.x[i];
        }
        double[] bs = wls(xs, xd.y, null);
        double rss = 0, dbar = 0;
        for (int j = 0; j < n1; j++) {
            double e = xd.y[j] - dot(xs[j], bs);
            rss += e * e;
            dbar += delta[j];
        }
        dbar /= n1;
        double bl = bs[kx];
        double sigma2 = rss / n1 + bl * bl * dbar;
        double sigma = Math.sqrt(sigma2);
        double rho = bl / sigma;
        if (rho > 1) rho = 1;
        if (rho < -1) rho = -1;

        MultiFit f = new MultiFit();
        f.kind = "heckman";
        f.depVar = dep;
        f.n = n;
        f.mainCount = kx;
        f.mainColumns = xd.columns;
        int nSel = n1, nNon = n - n1;
        f.stats.put("N_selected", (double) nSel);
        f.stats.put("N_nonselected", (double) nNon);
        String selName = selDep != null ? selDep : "select";

        if (twostep) {
            // Heckman (1979) corrected covariance.
            double[][] xtxInv = crossInv(xs);
            int q = kx + 1;
            double r2 = rho * rho;
            double[][] mid = new double[q][q];
            for (int j = 0; j < n1; j++) {
                double w = 1 - r2 * delta[j];
                for (int a = 0; a < q; a++) for (int c = 0; c < q; c++) mid[a][c] += w * xs[j][a] * xs[j][c];
            }
            double[][] xdz = new double[q][kz];
            for (int j = 0; j < n1; j++) {
                for (int a = 0; a < q; a++) for (int c = 0; c < kz; c++) xdz[a][c] += delta[j] * xs[j][a] * zsel[j][c];
            }
            double[][] qm = LinAlg.multiply(LinAlg.multiply(xdz, pr.covariance), transpose(xdz));
            for (int a = 0; a < q; a++) for (int c = 0; c < q; c++) mid[a][c] += r2 * qm[a][c];
            double[][] vb = LinAlg.multiply(LinAlg.multiply(xtxInv, mid), xtxInv);
            for (int a = 0; a < q; a++) for (int c = 0; c < q; c++) vb[a][c] *= sigma2;

            int P = kx + kz + 1;
            double[] b = new double[P];
            double[][] V = new double[P][P];
            for (int a = 0; a < kx; a++) b[a] = bs[a];
            for (int a = 0; a < kz; a++) b[kx + a] = g[a];
            b[P - 1] = bl;
            int[] ix = new int[P];
            for (int a = 0; a < kx; a++) ix[a] = a;
            ix[P - 1] = kx;
            for (int a = 0; a < P; a++) {
                for (int c = 0; c < P; c++) {
                    boolean aOut = a < kx || a == P - 1, cOut = c < kx || c == P - 1;
                    if (aOut && cOut) V[a][c] = vb[ix[a]][ix[c]];
                    else if (!aOut && !cOut) V[a][c] = pr.covariance[a - kx][c - kx];
                }
            }
            f.b = b;
            f.V = V;
            for (String nm : xd.names) {
                f.eq.add(dep);
                f.labels.add(nm);
            }
            for (String nm : zd.names) {
                f.eq.add(selName);
                f.labels.add(nm);
            }
            f.eq.add("/mills");
            f.labels.add("lambda");
            f.ancillaryStart = P - 1;
            f.aux.add(new Aux("rho", rho, Double.NaN, Double.NaN, Double.NaN));
            f.aux.add(new Aux("sigma", sigma, Double.NaN, Double.NaN, Double.NaN));
            double wald = waldChi2(b, V, 0, kx - 1);
            f.title = "Heckman selection model -- two-step estimates";
            f.header.add(new String[]{f.title, "Number of obs", String.valueOf(n)});
            f.header.add(new String[]{"(regression model with sample selection)", "Selected", String.valueOf(nSel)});
            f.header.add(new String[]{"", "Nonselected", String.valueOf(nNon)});
            f.header.add(new String[]{"", "", ""});
            f.header.add(new String[]{"", fmt("Wald chi2(%d)", kx - 1), fmt("%.2f", wald)});
            f.header.add(new String[]{"", "Prob > chi2", fmt("%.4f", JavaStatEngine.chiSquarePVal(wald, kx - 1))});
            f.stats.put("rho", rho);
            f.stats.put("sigma", sigma);
            f.stats.put("lambda", bl);
            f.stats.put("selambda", Math.sqrt(Math.max(0, V[P - 1][P - 1])));
            f.stats.put("chi2", wald);
            f.mainCount = kx;
            return f;
        }

        // Maximum likelihood, started from the two-step estimates.
        final double[][] X = xd.x, Z = zd.x;
        final double[] Y = xd.y;
        final int P = kx + kz + 2;
        double r0 = Math.max(-0.9, Math.min(0.9, rho));
        double[] start = new double[P];
        System.arraycopy(bs, 0, start, 0, kx);
        System.arraycopy(g, 0, start, kx, kz);
        start[P - 2] = 0.5 * Math.log((1 + r0) / (1 - r0));
        start[P - 1] = Math.log(sigma);
        final int fkx = kx, fkz = kz;
        GeneralMle.Objective obj = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] t) {
                return heckLl(t, null);
            }

            @Override
            public double[] gradient(double[] t) {
                double[] gr = new double[P];
                heckLl(t, gr);
                return gr;
            }

            double heckLl(double[] t, double[] gr) {
                double th = Math.max(-15, Math.min(15, t[P - 2]));
                double rr = Math.tanh(th);
                double sg = Math.exp(t[P - 1]);
                double sq = Math.sqrt(1 - rr * rr);
                double ll = 0;
                for (int i = 0; i < n; i++) {
                    double a = dot(Z[i], t, fkx);
                    int j = map[i];
                    if (j < 0) {
                        ll += logPhi(-a);
                        if (gr != null) {
                            double m = mills(-a);
                            for (int c = 0; c < fkz; c++) gr[fkx + c] -= m * Z[i][c];
                        }
                    } else {
                        double e = Y[j] - dot(X[j], t, 0);
                        double u = e / sg;
                        double A = (a + rr * u) / sq;
                        ll += logPhi(A) - Math.log(sg) - 0.5 * u * u - 0.5 * Math.log(2 * Math.PI);
                        if (gr != null) {
                            double m = mills(A);
                            double db = -m * rr / (sg * sq) + u / sg;
                            for (int c = 0; c < fkx; c++) gr[c] += db * X[j][c];
                            for (int c = 0; c < fkz; c++) gr[fkx + c] += m / sq * Z[i][c];
                            gr[P - 2] += m * (u * sq + A * rr);
                            gr[P - 1] += -m * rr * u / sq - 1 + u * u;
                        }
                    }
                }
                return ll;
            }
        };
        GeneralMle.Result r = fit(obj, start);
        if (!r.converged) {
            // A two-step rho at or near the boundary is a poor start; retry from rho = 0.
            double[] alt = start.clone();
            alt[P - 2] = 0.0;
            try {
                GeneralMle.Result r2 = fit(obj, alt);
                if (r2.logLikelihood >= r.logLikelihood - 1e-9 || !Double.isFinite(r.logLikelihood)) r = r2;
            } catch (RuntimeException ignored) {
            }
        }
        if (!r.converged) f.notes.add("convergence not achieved");
        f.b = r.params;
        f.V = r.covariance;
        f.ll = r.logLikelihood;
        f.iterations = r.iterations;
        for (String nm : xd.names) {
            f.eq.add(dep);
            f.labels.add(nm);
        }
        for (String nm : zd.names) {
            f.eq.add(selName);
            f.labels.add(nm);
        }
        f.eq.add("");
        f.labels.add("/athrho");
        f.eq.add("");
        f.labels.add("/lnsigma");
        f.ancillaryStart = P - 2;
        double th = f.b[P - 2], ls = f.b[P - 1];
        double seTh = f.se(P - 2), seLs = f.se(P - 1);
        double rr = Math.tanh(th), sg = Math.exp(ls);
        double seR = (1 - rr * rr) * seTh, seS = sg * seLs;
        double lam = rr * sg;
        double vLam = Math.pow(sg * (1 - rr * rr), 2) * f.V[P - 2][P - 2]
                + Math.pow(lam, 2) * f.V[P - 1][P - 1]
                + 2 * sg * (1 - rr * rr) * lam * f.V[P - 2][P - 1];
        double seL = Math.sqrt(Math.max(0, vLam));
        f.aux.add(new Aux("rho", rr, seR, Math.tanh(th - 1.96 * seTh), Math.tanh(th + 1.96 * seTh)));
        f.aux.add(new Aux("sigma", sg, seS, Math.exp(ls - 1.96 * seLs), Math.exp(ls + 1.96 * seLs)));
        f.aux.add(new Aux("lambda", lam, seL, lam - 1.96 * seL, lam + 1.96 * seL));

        // LR test of independent equations: probit + OLS (ML variance).
        double rssO = 0;
        double[] bo = wls(X, Y, null);
        for (int j = 0; j < n1; j++) {
            double e = Y[j] - dot(X[j], bo);
            rssO += e * e;
        }
        double llOls = -0.5 * n1 * (Math.log(2 * Math.PI) + Math.log(rssO / n1) + 1);
        double lrInd = Math.max(0, 2 * (f.ll - (pr.logLikelihood + llOls)));
        double wald = waldChi2(f.b, f.V, 0, kx - 1);
        f.title = "Heckman selection model";
        f.header.add(new String[]{f.title, "Number of obs", String.valueOf(n)});
        f.header.add(new String[]{"(regression model with sample selection)", "Selected", String.valueOf(nSel)});
        f.header.add(new String[]{"", "Nonselected", String.valueOf(nNon)});
        f.header.add(new String[]{"", "", ""});
        f.header.add(new String[]{"", fmt("Wald chi2(%d)", kx - 1), fmt("%.2f", wald)});
        f.header.add(new String[]{fmt("Log likelihood = %.5f", f.ll), "Prob > chi2",
                fmt("%.4f", JavaStatEngine.chiSquarePVal(wald, kx - 1))});
        f.footer.add(fmt("LR test of indep. eqns. (rho = 0): chi2(1) = %.2f   Prob > chi2 = %.4f",
                lrInd, JavaStatEngine.chiSquarePVal(lrInd, 1)));
        f.stats.put("ll", f.ll);
        f.stats.put("rho", rr);
        f.stats.put("sigma", sg);
        f.stats.put("lambda", lam);
        f.stats.put("selambda", seL);
        f.stats.put("chi2", wald);
        f.stats.put("chi2_c", lrInd);
        f.stats.put("converged", r.converged ? 1.0 : 0.0);
        return f;
    }

    static double[][] transpose(double[][] a) {
        double[][] t = new double[a[0].length][a.length];
        for (int i = 0; i < a.length; i++) for (int j = 0; j < a[0].length; j++) t[j][i] = a[i][j];
        return t;
    }

    // =====================================================================
    // zip / zinb
    // =====================================================================

    public static MultiFit zeroInflated(DataFrame df, String dep, List<String> terms,
                                        List<String> inflTerms, final boolean negbin) {
        List<String> inflVars = new ArrayList<>();
        for (String t : inflTerms) inflVars.add(t.replaceAll("^[a-z0-9]*\\.", ""));
        List<String> mainVars = new ArrayList<>();
        for (String t : terms) mainVars.add(t.replaceAll("^[a-z0-9]*\\.", ""));
        Data xd = design(df, terms, dep, inflVars, null, true);
        List<String> extra = new ArrayList<>(mainVars);
        extra.add(dep);
        boolean[] filt = new boolean[df.getRowCount()];
        for (int r : xd.rows) filt[r] = true;
        Data zd = design(df, inflTerms, null, extra, filt, true);
        if (zd.n != xd.n) throw new IllegalStateException("sample mismatch\nr(459);");
        final int n = xd.n, kx = xd.p, kz = zd.p;
        requireObs(n, kx + kz + (negbin ? 1 : 0));
        final double[] y = xd.y;
        int zeros = 0;
        for (double v : y) {
            if (v < 0 || Math.abs(v - Math.rint(v)) > 1e-9) {
                throw new IllegalArgumentException(dep + " must be a non-negative count\nr(459);");
            }
            if (v == 0) zeros++;
        }
        if (zeros == 0) throw new IllegalArgumentException("no zero outcomes; zero inflation is not identified\nr(2000);");
        final double[][] X = xd.x, Z = zd.x;
        final int P = kx + kz + (negbin ? 1 : 0);

        GeneralMle.Objective obj = zinfObjective(X, Z, y, n, kx, kz, P, negbin, false);
        // Starting values: Poisson on the count part, constant-only logit on inflation.
        double[] bp = poissonFit(X, y).params;
        double[] start = new double[P];
        System.arraycopy(bp, 0, start, 0, kx);
        start[kx + kz - 1] = -1.0;
        if (negbin) start[P - 1] = 0.0;
        GeneralMle.Result r = fit(obj, start);

        // Restricted model: count equation constant only.
        double[][] X0 = new double[n][1];
        for (double[] row : X0) row[0] = 1;
        GeneralMle.Objective obj0 = zinfObjective(X0, Z, y, n, 1, kz, 1 + kz + (negbin ? 1 : 0), negbin, false);
        double[] s0 = new double[1 + kz + (negbin ? 1 : 0)];
        s0[0] = r.params[kx - 1];
        System.arraycopy(r.params, kx, s0, 1, kz);
        if (negbin) s0[s0.length - 1] = r.params[P - 1];
        double ll0 = Double.NaN;
        try {
            ll0 = fit(obj0, s0).logLikelihood;
        } catch (RuntimeException ignored) {
        }

        MultiFit f = new MultiFit();
        f.kind = negbin ? "zinb" : "zip";
        f.depVar = dep;
        f.n = n;
        f.b = r.params;
        f.V = r.covariance;
        f.ll = r.logLikelihood;
        f.iterations = r.iterations;
        f.mainCount = kx;
        f.mainColumns = xd.columns;
        for (String nm : xd.names) {
            f.eq.add(dep);
            f.labels.add(nm);
        }
        for (String nm : zd.names) {
            f.eq.add("inflate");
            f.labels.add(nm);
        }
        if (negbin) {
            f.eq.add("");
            f.labels.add("/lnalpha");
            f.ancillaryStart = P - 1;
            double la = f.b[P - 1], sla = f.se(P - 1);
            f.aux.add(new Aux("alpha", Math.exp(la), Math.exp(la) * sla,
                    Math.exp(la - 1.96 * sla), Math.exp(la + 1.96 * sla)));
            f.stats.put("alpha", Math.exp(la));
        }
        double chi2 = Double.isNaN(ll0) ? Double.NaN : 2 * (f.ll - ll0);
        int df1 = kx - 1;
        f.title = negbin ? "Zero-inflated negative binomial regression" : "Zero-inflated Poisson regression";
        f.header.add(new String[]{f.title, "Number of obs", String.valueOf(n)});
        f.header.add(new String[]{"", "Nonzero obs", String.valueOf(n - zeros)});
        f.header.add(new String[]{"", "Zero obs", String.valueOf(zeros)});
        f.header.add(new String[]{"", "", ""});
        f.header.add(new String[]{"Inflation model: logit", fmt("LR chi2(%d)", df1), fmt("%.2f", chi2)});
        f.header.add(new String[]{fmt("Log likelihood = %.5f", f.ll), "Prob > chi2",
                fmt("%.4f", JavaStatEngine.chiSquarePVal(chi2, df1))});
        f.stats.put("ll", f.ll);
        f.stats.put("ll_0", ll0);
        f.stats.put("chi2", chi2);
        f.stats.put("df_m", (double) df1);
        f.stats.put("N_zero", (double) zeros);
        f.stats.put("converged", r.converged ? 1.0 : 0.0);
        return f;
    }

    static GeneralMle.Objective zinfObjective(final double[][] X, final double[][] Z, final double[] y,
                                              final int n, final int kx, final int kz, final int P,
                                              final boolean negbin, boolean unused) {
        return new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] t) {
                return eval(t, null);
            }

            @Override
            public double[] gradient(double[] t) {
                double[] g = new double[P];
                eval(t, g);
                return g;
            }

            double eval(double[] t, double[] g) {
                double m = negbin ? Math.exp(-Math.max(-30, Math.min(30, t[P - 1]))) : 0;
                double ll = 0;
                for (int i = 0; i < n; i++) {
                    double eta = Math.min(dot(X[i], t, 0), 700);
                    double mu = Math.exp(eta);
                    double gz = dot(Z[i], t, kx);
                    double pi = logistic(gz);
                    double dEta, dGz, dM = 0;
                    if (y[i] == 0) {
                        double lp0, dlp0Eta, dlp0M = 0;
                        if (negbin) {
                            double rr = m / (m + mu);
                            lp0 = m * Math.log(rr);
                            dlp0Eta = -m * mu / (m + mu);
                            dlp0M = Math.log(rr) + mu / (m + mu);
                        } else {
                            lp0 = -mu;
                            dlp0Eta = -mu;
                        }
                        double p0 = Math.exp(lp0);
                        double L = pi + (1 - pi) * p0;
                        ll += Math.log(Math.max(L, 1e-300));
                        double invL = 1.0 / Math.max(L, 1e-300);
                        dGz = pi * (1 - pi) * (1 - p0) * invL;
                        dEta = (1 - pi) * p0 * dlp0Eta * invL;
                        if (negbin) dM = (1 - pi) * p0 * dlp0M * invL;
                    } else {
                        double l1p = (gz > 0) ? -gz - Math.log1p(Math.exp(-gz)) : -Math.log1p(Math.exp(gz));
                        ll += l1p;
                        dGz = -pi;
                        if (negbin) {
                            ll += logGamma(y[i] + m) - logGamma(m) - logGamma(y[i] + 1)
                                    + m * Math.log(m / (m + mu)) + y[i] * Math.log(mu / (m + mu));
                            dEta = m * (y[i] - mu) / (m + mu);
                            dM = GeneralMle.digamma(y[i] + m) - GeneralMle.digamma(m)
                                    + Math.log(m / (m + mu)) + (mu - y[i]) / (m + mu);
                        } else {
                            ll += y[i] * eta - mu - logGamma(y[i] + 1);
                            dEta = y[i] - mu;
                        }
                    }
                    if (g != null) {
                        for (int c = 0; c < kx; c++) g[c] += dEta * X[i][c];
                        for (int c = 0; c < kz; c++) g[kx + c] += dGz * Z[i][c];
                        if (negbin) g[P - 1] += -m * dM;
                    }
                }
                return ll;
            }
        };
    }

    static GeneralMle.Result poissonFit(final double[][] x, final double[] y) {
        final int n = x.length, p = x[0].length;
        GeneralMle.Objective obj = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] b) {
                double ll = 0;
                for (int i = 0; i < n; i++) {
                    double e = dot(x[i], b);
                    if (e > 700) return Double.NEGATIVE_INFINITY;
                    ll += y[i] * e - Math.exp(e) - logGamma(y[i] + 1);
                }
                return ll;
            }

            @Override
            public double[] gradient(double[] b) {
                double[] g = new double[p];
                for (int i = 0; i < n; i++) {
                    double r = y[i] - Math.exp(Math.min(700, dot(x[i], b)));
                    for (int j = 0; j < p; j++) g[j] += r * x[i][j];
                }
                return g;
            }
        };
        double my = 0;
        for (double v : y) my += v;
        my /= n;
        double[] start = new double[p];
        start[p - 1] = Math.log(Math.max(my, 1e-6));
        return fit(obj, start);
    }

    // =====================================================================
    // Panel: xtlogit / xtprobit / xtpoisson
    // =====================================================================

    public enum PanelFamily { LOGIT, PROBIT, POISSON }

    static class Panel {
        Data d;
        List<int[]> groups = new ArrayList<>();
        int minT, maxT;
    }

    static Panel panel(DataFrame df, String dep, List<String> terms, String panelVar, boolean cons) {
        List<String> extra = new ArrayList<>();
        extra.add(panelVar);
        Data d = design(df, terms, dep, extra, null, cons);
        Series pv = df.getColumn(panelVar);
        Map<Double, List<Integer>> map = new LinkedHashMap<>();
        Integer[] order = new Integer[d.n];
        for (int i = 0; i < d.n; i++) order[i] = i;
        for (int i = 0; i < d.n; i++) {
            double key = pv.getDouble(d.rows[i]);
            map.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
        }
        Panel p = new Panel();
        p.d = d;
        p.minT = Integer.MAX_VALUE;
        for (List<Integer> l : map.values()) {
            int[] a = new int[l.size()];
            for (int i = 0; i < a.length; i++) a[i] = l.get(i);
            p.groups.add(a);
            p.minT = Math.min(p.minT, a.length);
            p.maxT = Math.max(p.maxT, a.length);
        }
        return p;
    }

    /** Gauss-Hermite nodes and weights (weight function exp(-x^2)). */
    public static double[][] gaussHermite(int m) {
        double[] x = new double[m], w = new double[m];
        double pim4 = Math.pow(Math.PI, -0.25);
        double z = 0, z1, pp = 0;
        for (int i = 0; i < (m + 1) / 2; i++) {
            if (i == 0) z = Math.sqrt(2.0 * m + 1) - 1.85575 * Math.pow(2.0 * m + 1, -0.16667);
            else if (i == 1) z -= 1.14 * Math.pow(m, 0.426) / z;
            else if (i == 2) z = 1.86 * z - 0.86 * x[0];
            else if (i == 3) z = 1.91 * z - 0.91 * x[1];
            else z = 2.0 * z - x[i - 2];
            for (int its = 0; its < 100; its++) {
                double p1 = pim4, p2 = 0, p3;
                for (int j = 0; j < m; j++) {
                    p3 = p2;
                    p2 = p1;
                    p1 = z * Math.sqrt(2.0 / (j + 1)) * p2 - Math.sqrt((double) j / (j + 1)) * p3;
                }
                pp = Math.sqrt(2.0 * m) * p2;
                z1 = z;
                z = z1 - p1 / pp;
                if (Math.abs(z - z1) <= 1e-14) break;
            }
            x[i] = z;
            x[m - 1 - i] = -z;
            w[i] = 2.0 / (pp * pp);
            w[m - 1 - i] = w[i];
        }
        return new double[][]{x, w};
    }

    static double famLl(PanelFamily fam, double y, double eta, double[] s) {
        switch (fam) {
            case LOGIT: return binLl(Link.LOGIT, y, eta, s);
            case PROBIT: return binLl(Link.PROBIT, y, eta, s);
            default: {
                double mu = Math.exp(Math.min(eta, 700));
                s[0] = y - mu;
                return y * eta - mu - logGamma(y + 1);
            }
        }
    }

    public static MultiFit xtRandom(DataFrame df, String dep, List<String> terms, String panelVar,
                                    PanelFamily fam, int intPoints, boolean normalRe) {
        final Panel pn = panel(df, dep, terms, panelVar, true);
        final Data d = pn.d;
        requireObs(d.n, d.p + 1);
        if (fam != PanelFamily.POISSON) checkBinary(d.y, dep);
        else checkCounts(d.y, dep);
        final int p = d.p, P = p + 1;
        final double[][] X = d.x;
        final double[] y = d.y;
        GeneralMle.Result pooled = (fam == PanelFamily.POISSON) ? poissonFit(X, y)
                : binaryFit(X, y, fam == PanelFamily.LOGIT ? Link.LOGIT : Link.PROBIT);

        GeneralMle.Objective obj;
        final boolean gammaRe = fam == PanelFamily.POISSON && !normalRe;
        if (gammaRe) {
            obj = new GeneralMle.Objective() {
                @Override
                public double logLikelihood(double[] t) {
                    return eval(t, null);
                }

                @Override
                public double[] gradient(double[] t) {
                    double[] g = new double[P];
                    eval(t, g);
                    return g;
                }

                double eval(double[] t, double[] g) {
                    double th = Math.exp(-Math.max(-30, Math.min(30, t[p])));
                    double ll = 0;
                    for (int[] grp : pn.groups) {
                        double Y = 0, L = 0;
                        double[] lam = new double[grp.length];
                        for (int k = 0; k < grp.length; k++) {
                            int i = grp[k];
                            double eta = Math.min(700, dot(X[i], t, 0));
                            lam[k] = Math.exp(eta);
                            Y += y[i];
                            L += lam[k];
                            ll += y[i] * eta - logGamma(y[i] + 1);
                        }
                        ll += th * Math.log(th) - logGamma(th) + logGamma(th + Y) - (th + Y) * Math.log(th + L);
                        if (g != null) {
                            double c = (th + Y) / (th + L);
                            for (int k = 0; k < grp.length; k++) {
                                int i = grp[k];
                                double sc = y[i] - c * lam[k];
                                for (int j = 0; j < p; j++) g[j] += sc * X[i][j];
                            }
                            double dth = Math.log(th) + 1 - GeneralMle.digamma(th)
                                    + GeneralMle.digamma(th + Y) - Math.log(th + L) - c;
                            g[p] += -th * dth;
                        }
                    }
                    return ll;
                }
            };
        } else {
            final double[][] gh = gaussHermite(intPoints);
            final PanelFamily ff = fam;
            obj = new GeneralMle.Objective() {
                @Override
                public double logLikelihood(double[] t) {
                    return eval(t, null);
                }

                @Override
                public double[] gradient(double[] t) {
                    double[] g = new double[P];
                    eval(t, g);
                    return g;
                }

                double eval(double[] t, double[] g) {
                    double su = Math.exp(0.5 * Math.max(-30, Math.min(30, t[p])));
                    int m = gh[0].length;
                    double ll = 0;
                    double[] s = new double[1];
                    double[] lq = new double[m];
                    double[][] gq = (g != null) ? new double[m][P] : null;
                    for (int[] grp : pn.groups) {
                        double max = Double.NEGATIVE_INFINITY;
                        for (int q = 0; q < m; q++) {
                            double v = Math.sqrt(2.0) * gh[0][q];
                            double acc = Math.log(gh[1][q] / Math.sqrt(Math.PI));
                            if (gq != null) Arrays.fill(gq[q], 0);
                            for (int i : grp) {
                                double eta = dot(X[i], t, 0) + su * v;
                                acc += famLl(ff, y[i], eta, s);
                                if (gq != null) {
                                    for (int j = 0; j < p; j++) gq[q][j] += s[0] * X[i][j];
                                    gq[q][p] += s[0] * v * su * 0.5;
                                }
                            }
                            lq[q] = acc;
                            if (acc > max) max = acc;
                        }
                        double sum = 0;
                        for (int q = 0; q < m; q++) sum += Math.exp(lq[q] - max);
                        ll += max + Math.log(sum);
                        if (g != null) {
                            for (int q = 0; q < m; q++) {
                                double wq = Math.exp(lq[q] - max) / sum;
                                for (int j = 0; j < P; j++) g[j] += wq * gq[q][j];
                            }
                        }
                    }
                    return ll;
                }
            };
        }
        double[] start = new double[P];
        System.arraycopy(pooled.params, 0, start, 0, p);
        start[p] = gammaRe ? 0.0 : -1.0;
        GeneralMle.Result r = fit(obj, start);

        MultiFit f = new MultiFit();
        f.kind = fam == PanelFamily.LOGIT ? "xtlogit" : fam == PanelFamily.PROBIT ? "xtprobit" : "xtpoisson";
        f.depVar = dep;
        f.n = d.n;
        f.b = r.params;
        f.V = r.covariance;
        f.ll = r.logLikelihood;
        f.iterations = r.iterations;
        f.mainCount = p;
        f.mainColumns = d.columns;
        for (String nm : d.names) {
            f.eq.add(dep);
            f.labels.add(nm);
        }
        f.eq.add("");
        f.labels.add(gammaRe ? "/lnalpha" : "/lnsig2u");
        f.ancillaryStart = p;
        double lv = f.b[p], slv = f.se(p);
        String famTitle = fam == PanelFamily.LOGIT ? "logistic" : fam == PanelFamily.PROBIT ? "probit" : "Poisson";
        f.title = "Random-effects " + famTitle + " regression";
        if (gammaRe) {
            double a = Math.exp(lv);
            f.aux.add(new Aux("alpha", a, a * slv, Math.exp(lv - 1.96 * slv), Math.exp(lv + 1.96 * slv)));
            f.stats.put("alpha", a);
        } else {
            double su = Math.exp(0.5 * lv), ssu = 0.5 * su * slv;
            double ve = fam == PanelFamily.LOGIT ? Math.PI * Math.PI / 3 : 1.0;
            double rho = su * su / (su * su + ve);
            double drho = rho * (1 - rho);
            f.aux.add(new Aux("sigma_u", su, ssu, Math.exp(0.5 * (lv - 1.96 * slv)), Math.exp(0.5 * (lv + 1.96 * slv))));
            if (fam != PanelFamily.POISSON) {
                double lo = Math.exp(lv - 1.96 * slv), hi = Math.exp(lv + 1.96 * slv);
                f.aux.add(new Aux("rho", rho, drho * slv, lo / (lo + ve), hi / (hi + ve)));
                f.stats.put("rho", rho);
            }
            f.stats.put("sigma_u", su);
        }
        double wald = waldChi2(f.b, f.V, 0, p - 1);
        double lr = Math.max(0, 2 * (f.ll - pooled.logLikelihood));
        double lrp = 0.5 * JavaStatEngine.chiSquarePVal(lr, 1);
        addPanelHeader(f, pn, "Random effects u_i ~ " + (gammaRe ? "Gamma" : "Gaussian"));
        if (!gammaRe) f.header.add(new String[]{"Integration method: Gauss-Hermite", "Integration pts.", String.valueOf(intPoints)});
        f.header.add(new String[]{"", "", ""});
        f.header.add(new String[]{"", fmt("Wald chi2(%d)", p - 1), fmt("%.2f", wald)});
        f.header.add(new String[]{fmt("Log likelihood = %.5f", f.ll), "Prob > chi2",
                fmt("%.4f", JavaStatEngine.chiSquarePVal(wald, p - 1))});
        f.footer.add(fmt("LR test of %s=0: chibar2(01) = %.2f%sProb >= chibar2 = %.3f",
                gammaRe ? "alpha" : "rho", lr, "   ", lrp));
        f.stats.put("ll", f.ll);
        f.stats.put("ll_c", pooled.logLikelihood);
        f.stats.put("chi2", wald);
        f.stats.put("chi2_c", lr);
        f.stats.put("N_g", (double) pn.groups.size());
        f.stats.put("n_quad", (double) intPoints);
        f.stats.put("converged", r.converged ? 1.0 : 0.0);
        return f;
    }

    private static void addPanelHeader(MultiFit f, Panel pn, String reLine) {
        int ng = pn.groups.size();
        f.header.add(new String[]{f.title, "Number of obs", String.valueOf(f.n)});
        f.header.add(new String[]{"Group variable: (panel)", "Number of groups", String.valueOf(ng)});
        f.header.add(new String[]{"", "", ""});
        f.header.add(new String[]{reLine, "Obs per group:", ""});
        f.header.add(new String[]{"", "           min", String.valueOf(pn.minT)});
        f.header.add(new String[]{"", "           avg", fmt("%.1f", (double) f.n / Math.max(1, ng))});
        f.header.add(new String[]{"", "           max", String.valueOf(pn.maxT)});
    }

    static void checkCounts(double[] y, String dep) {
        for (double v : y) {
            if (v < 0 || Math.abs(v - Math.rint(v)) > 1e-9) {
                throw new IllegalArgumentException(dep + " must be a non-negative count\nr(459);");
            }
        }
    }

    /** Conditional fixed-effects logit or Poisson. */
    public static MultiFit xtFixed(DataFrame df, String dep, List<String> terms, String panelVar,
                                   PanelFamily fam) {
        if (fam == PanelFamily.PROBIT) {
            throw new IllegalArgumentException("option fe not allowed; xtprobit has no "
                    + "sufficient statistic for the fixed effects\nr(198);");
        }
        Panel all = panel(df, dep, terms, panelVar, false);
        if (fam == PanelFamily.LOGIT) checkBinary(all.d.y, dep);
        else checkCounts(all.d.y, dep);
        final Data d = all.d;
        final int p = d.p;
        if (p == 0) throw new IllegalArgumentException("no regressors\nr(102);");
        final List<int[]> groups = new ArrayList<>();
        int droppedG = 0, droppedN = 0, used = 0;
        int minT = Integer.MAX_VALUE, maxT = 0;
        for (int[] g : all.groups) {
            double sy = 0;
            for (int i : g) sy += d.y[i];
            boolean drop = (fam == PanelFamily.LOGIT) ? (sy == 0 || sy == g.length) : sy == 0;
            if (drop || g.length < 2) {
                droppedG++;
                droppedN += g.length;
            } else {
                groups.add(g);
                used += g.length;
                minT = Math.min(minT, g.length);
                maxT = Math.max(maxT, g.length);
            }
        }
        if (groups.isEmpty()) throw new IllegalArgumentException("no observations\nr(2000);");
        final double[][] X = d.x;
        final double[] y = d.y;
        final boolean logit = fam == PanelFamily.LOGIT;
        GeneralMle.Objective obj = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] b) {
                return eval(b, null);
            }

            @Override
            public double[] gradient(double[] b) {
                double[] g = new double[p];
                eval(b, g);
                return g;
            }

            double eval(double[] b, double[] g) {
                double ll = 0;
                for (int[] grp : groups) {
                    int T = grp.length;
                    double[] eta = new double[T];
                    double mean = 0;
                    for (int k = 0; k < T; k++) {
                        eta[k] = dot(X[grp[k]], b);
                        mean += eta[k] / T;
                    }
                    for (int k = 0; k < T; k++) eta[k] -= mean;
                    if (logit) {
                        int K = 0;
                        for (int i : grp) K += (int) y[i];
                        // B[k] = sum over subsets of size k of exp(sum eta); G[k] = weighted x sums.
                        double[] B = new double[K + 1];
                        double[][] G = new double[K + 1][p];
                        B[0] = 1;
                        double logScale = 0;
                        for (int t = 0; t < T; t++) {
                            double e = Math.exp(eta[t]);
                            double[] xt = X[grp[t]];
                            for (int k = Math.min(K, t + 1); k >= 1; k--) {
                                for (int j = 0; j < p; j++) G[k][j] += e * (G[k - 1][j] + xt[j] * B[k - 1]);
                                B[k] += e * B[k - 1];
                            }
                            double mx = 0;
                            for (double v : B) mx = Math.max(mx, v);
                            if (mx > 1e100) {
                                for (int k = 0; k <= K; k++) {
                                    B[k] /= mx;
                                    for (int j = 0; j < p; j++) G[k][j] /= mx;
                                }
                                logScale += Math.log(mx);
                            }
                        }
                        double num = 0;
                        for (int t = 0; t < T; t++) num += y[grp[t]] * eta[t];
                        ll += num - (Math.log(B[K]) + logScale);
                        if (g != null) {
                            for (int t = 0; t < T; t++) {
                                for (int j = 0; j < p; j++) g[j] += y[grp[t]] * X[grp[t]][j];
                            }
                            for (int j = 0; j < p; j++) g[j] -= G[K][j] / B[K];
                        }
                    } else {
                        double mx = Double.NEGATIVE_INFINITY;
                        for (double e : eta) mx = Math.max(mx, e);
                        double S = 0, Y = 0;
                        for (int k = 0; k < T; k++) {
                            S += Math.exp(eta[k] - mx);
                            Y += y[grp[k]];
                        }
                        double logS = mx + Math.log(S);
                        for (int k = 0; k < T; k++) {
                            double yi = y[grp[k]];
                            ll += yi * (eta[k] - logS) - logGamma(yi + 1);
                            if (g != null) {
                                double pk = Math.exp(eta[k] - logS);
                                for (int j = 0; j < p; j++) g[j] += (yi - pk * Y) * X[grp[k]][j];
                            }
                        }
                        ll += logGamma(Y + 1);
                    }
                }
                return ll;
            }
        };
        double[] zero = new double[p];
        double ll0 = obj.logLikelihood(zero);
        GeneralMle.Result r = fit(obj, zero);
        MultiFit f = new MultiFit();
        f.kind = logit ? "xtlogit" : "xtpoisson";
        f.depVar = dep;
        f.n = used;
        f.b = r.params;
        f.V = r.covariance;
        f.ll = r.logLikelihood;
        f.iterations = r.iterations;
        f.mainCount = p;
        f.mainHasCons = false;
        f.mainColumns = d.columns;
        for (String nm : d.names) {
            f.eq.add("");
            f.labels.add(nm);
        }
        if (droppedG > 0) {
            f.notes.add(fmt("note: %d group%s (%d obs) dropped because of %s", droppedG,
                    droppedG == 1 ? "" : "s", droppedN,
                    logit ? "all positive or\n      all negative outcomes." : "all zero outcomes."));
        }
        f.title = logit ? "Conditional fixed-effects logistic regression"
                : "Conditional fixed-effects Poisson regression";
        Panel shown = new Panel();
        shown.groups = groups;
        shown.minT = minT;
        shown.maxT = maxT;
        double chi2 = 2 * (f.ll - ll0);
        addPanelHeader(f, shown, "");
        f.header.add(new String[]{"", "", ""});
        f.header.add(new String[]{"", fmt("LR chi2(%d)", p), fmt("%.2f", chi2)});
        f.header.add(new String[]{fmt("Log likelihood = %.5f", f.ll), "Prob > chi2",
                fmt("%.4f", JavaStatEngine.chiSquarePVal(chi2, p))});
        f.stats.put("ll", f.ll);
        f.stats.put("ll_0", ll0);
        f.stats.put("chi2", chi2);
        f.stats.put("N_g", (double) groups.size());
        f.stats.put("converged", r.converged ? 1.0 : 0.0);
        return f;
    }
}
