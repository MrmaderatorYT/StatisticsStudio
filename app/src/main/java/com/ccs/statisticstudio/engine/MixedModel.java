package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Linear mixed models with nested groups, fitted by maximum likelihood or REML.
 *
 * <p>The random effects are written as b = sigma * L * u with u standard normal, L the relative
 * Cholesky factor of their covariance. For a given L the effects of each group are eliminated
 * from the group's cross-products, innermost level first; what is left is an ordinary least
 * squares problem for the fixed effects. So the data are read once, and the search over L costs
 * the same however many rows each group has. A variance of zero needs no special treatment.
 */
public final class MixedModel {

    /** Shape of the covariance of one level's random effects. */
    public enum Covariance { INDEPENDENT, UNSTRUCTURED, IDENTITY }

    /** One level of grouping. Levels are listed from the outermost in. */
    public static final class Level {
        final int[] group;
        final double[][] z;
        final Covariance covariance;
        final int size;
        int start;
        /** Basis the search works in: z * basis is centred and scaled. */
        double[][] basis;
        double[][] inverse;

        /**
         * @param group for each row the number of its group, 0 to size-1, a group never spanning
         *              two groups of the level above
         * @param z     columns of the random effects; for an unstructured covariance the last one
         *              has to be the constant for the slopes to be centred
         */
        public Level(int[] group, int size, double[][] z, Covariance covariance) {
            this.group = group;
            this.size = size;
            this.z = z;
            this.covariance = z.length < 2 && covariance == Covariance.UNSTRUCTURED ? Covariance.INDEPENDENT : covariance;
        }

        int parameters() {
            int q = z.length;
            return covariance == Covariance.IDENTITY ? 1 : covariance == Covariance.INDEPENDENT ? q : q * (q + 1) / 2;
        }
    }

    public double[] beta;
    public double[][] betaCovariance;
    public double sigma2;
    public double logLik;
    /** Log-likelihood of the same model without random effects. */
    public double logLikLinear;
    /** Covariance of the random effects of each level. */
    public double[][][] g;
    /** Standard errors of the variances and covariances, NaN at the edge of what is possible. */
    public double[][][] gStdError;
    public double sigma2StdError;
    public boolean converged;
    /** True for columns of x that repeat others and were left out. */
    public boolean[] omitted;
    /** Predicted random effects: level, group, effect. */
    public double[][][] effects;

    private final List<Level> levels;
    private final boolean reml;
    private final Runnable check;
    private final int n;
    private final int p;
    private final int width;
    private final int random;
    /** Cross-products of every innermost group over [z of all levels, x, y]. */
    private final double[][][] cross;
    private final int[][] parent;

    /** Entries of the relative factors at the best fit. */
    private double[] theta;
    private double logDet;
    private double rss;
    private double[][] fixed;
    private double[] coefficient;

    private MixedModel(double[] y, double[][] x, List<Level> levels, boolean reml, Runnable check) {
        this.levels = levels;
        this.reml = reml;
        this.check = check;
        n = y.length;
        p = x.length;
        int q = 0;
        for (Level l : levels) {
            l.start = q;
            q += l.z.length;
            standardize(l);
        }
        random = q;
        width = q + p + 1;
        double[][] columns = new double[width][];
        for (Level l : levels) {
            for (int j = 0; j < l.z.length; j++) {
                double[] c = new double[n];
                for (int k = 0; k < l.z.length; k++) {
                    if (l.basis[k][j] == 0) continue;
                    for (int i = 0; i < n; i++) c[i] += l.z[k][i] * l.basis[k][j];
                }
                columns[l.start + j] = c;
            }
        }
        System.arraycopy(x, 0, columns, q, p);
        columns[width - 1] = y;

        Level inner = levels.get(levels.size() - 1);
        cross = new double[inner.size][width][width];
        double[] row = new double[width];
        for (int i = 0; i < n; i++) {
            for (int c = 0; c < width; c++) row[c] = columns[c][i];
            double[][] m = cross[inner.group[i]];
            for (int a = 0; a < width; a++) {
                if (row[a] == 0) continue;
                for (int b = a; b < width; b++) m[a][b] += row[a] * row[b];
            }
        }
        parent = new int[levels.size()][];
        for (int l = 1; l < levels.size(); l++) {
            parent[l] = new int[levels.get(l).size];
            for (int i = 0; i < n; i++) parent[l][levels.get(l).group[i]] = levels.get(l - 1).group[i];
        }
    }

    private void standardize(Level l) {
        int q = l.z.length;
        l.basis = new double[q][q];
        boolean centre = l.covariance == Covariance.UNSTRUCTURED;
        if (centre) for (double v : l.z[q - 1]) centre &= v == 1;
        for (int j = 0; j < q; j++) {
            double mean = 0;
            double square = 0;
            for (double v : l.z[j]) {
                mean += v / n;
                square += v * v / n;
            }
            boolean slope = centre && j < q - 1;
            double scale = Math.sqrt(slope ? square - mean * mean : square);
            if (l.covariance == Covariance.IDENTITY || !(scale > 1e-12 * Math.sqrt(square)) || scale == 0) scale = 1;
            l.basis[j][j] = 1 / scale;
            if (slope) l.basis[q - 1][j] = -mean / scale;
        }
        l.inverse = LinAlg.invert(l.basis);
    }

    /**
     * Fits the model.
     *
     * @param x     columns of the fixed part, the constant included
     * @param check called between steps, to stop on request
     */
    public static MixedModel fit(double[] y, double[][] x, List<Level> levels, boolean reml, Runnable check) {
        boolean[] omitted = collinear(x);
        List<double[]> kept = new ArrayList<>();
        for (int j = 0; j < x.length; j++) if (!omitted[j]) kept.add(x[j]);
        if (y.length <= kept.size()) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        MixedModel m = new MixedModel(y, kept.toArray(new double[0][]), levels, reml, check);
        m.omitted = omitted;
        m.search();
        m.finish();
        return m;
    }

    private static boolean[] collinear(double[][] x) {
        boolean[] out = new boolean[x.length];
        List<double[]> basis = new ArrayList<>();
        // The constant comes last and must not be the one to go, so it is taken first.
        for (int step = 0; step < x.length; step++) {
            int j = step == 0 ? x.length - 1 : step - 1;
            double[] v = x[j].clone();
            double before = norm(v);
            for (int pass = 0; pass < 2; pass++) {
                for (double[] b : basis) {
                    double dot = 0;
                    for (int i = 0; i < v.length; i++) dot += v[i] * b[i];
                    for (int i = 0; i < v.length; i++) v[i] -= dot * b[i];
                }
            }
            double after = norm(v);
            if (!(after > 1e-8 * before)) {
                out[j] = true;
                continue;
            }
            for (int i = 0; i < v.length; i++) v[i] /= after;
            basis.add(v);
        }
        return out;
    }

    private static double norm(double[] v) {
        double s = 0;
        for (double a : v) s += a * a;
        return Math.sqrt(s);
    }

    // ------------------------------------------------------------------ likelihood

    /** The lower Cholesky factor, or null when {@code a} is not positive definite. */
    private static double[][] cholesky(double[][] a) {
        int k = a.length;
        double[][] l = new double[k][k];
        for (int i = 0; i < k; i++) {
            for (int j = 0; j <= i; j++) {
                double s = a[i][j];
                for (int m = 0; m < j; m++) s -= l[i][m] * l[j][m];
                if (i == j) {
                    if (!(s > 0)) return null;
                    l[i][i] = Math.sqrt(s);
                } else {
                    l[i][j] = s / l[j][j];
                }
            }
        }
        return l;
    }

    private static double at(double[][] upper, int a, int b) {
        return a <= b ? upper[a][b] : upper[b][a];
    }

    /** L' M L + I for the block of one level, factored. */
    private static double[][] penalized(double[][] m, int s, double[][] lambda) {
        int q = lambda.length;
        double[][] ml = new double[q][q];
        for (int i = 0; i < q; i++) {
            for (int j = 0; j < q; j++) for (int k = j; k < q; k++) ml[i][j] += at(m, s + i, s + k) * lambda[k][j];
        }
        double[][] a = new double[q][q];
        for (int i = 0; i < q; i++) {
            for (int j = 0; j <= i; j++) {
                for (int k = i; k < q; k++) a[i][j] += lambda[k][i] * ml[k][j];
                if (i == j) a[i][j] += 1;
            }
        }
        return cholesky(a);
    }

    /** Takes the effects at {@code s} out of the cross-products {@code m} and adds the rest to {@code to}. */
    private void sweep(double[][] m, double[][] chol, int s, double[][] lambda, double[][] to) {
        int q = lambda.length;
        double[][] w = new double[width][];
        for (int c = 0; c < width; c++) {
            // Levels further in have gone already.
            if (c >= s && c < random) continue;
            w[c] = new double[q];
            for (int i = 0; i < q; i++) {
                double v = 0;
                for (int k = i; k < q; k++) v += lambda[k][i] * at(m, s + k, c);
                for (int k = 0; k < i; k++) v -= chol[i][k] * w[c][k];
                w[c][i] = v / chol[i][i];
            }
        }
        for (int a = 0; a < width; a++) {
            if (w[a] == null) continue;
            for (int b = a; b < width; b++) {
                if (w[b] == null) continue;
                double v = m[a][b];
                for (int i = 0; i < q; i++) v -= w[a][i] * w[b][i];
                to[a][b] += v;
            }
        }
    }

    /** Eliminates the random effects for these relative factors; false when the numbers break down. */
    private boolean eliminate(double[][][] lambda) {
        check.run();
        logDet = 0;
        double[][][] current = cross;
        for (int l = levels.size() - 1; l >= 0; l--) {
            Level level = levels.get(l);
            int q = level.z.length;
            int s = level.start;
            int groups = l == 0 ? 1 : levels.get(l - 1).size;
            double[][][] next = new double[groups][width][width];
            for (int g = 0; g < level.size; g++) {
                double[][] chol = penalized(current[g], s, lambda[l]);
                if (chol == null) return false;
                for (int i = 0; i < q; i++) logDet += 2 * Math.log(chol[i][i]);
                sweep(current[g], chol, s, lambda[l], next[l == 0 ? 0 : parent[l][g]]);
            }
            current = next;
        }
        double[][] xx = new double[p][p];
        double[] xy = new double[p];
        double[][] m = current[0];
        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) xx[i][j] = at(m, random + i, random + j);
            xy[i] = m[random + i][width - 1];
        }
        fixed = cholesky(xx);
        if (p > 0 && fixed == null) return false;
        double[] h = new double[p];
        rss = m[width - 1][width - 1];
        for (int i = 0; i < p; i++) {
            double v = xy[i];
            for (int k = 0; k < i; k++) v -= fixed[i][k] * h[k];
            h[i] = v / fixed[i][i];
            rss -= h[i] * h[i];
        }
        coefficient = new double[p];
        for (int i = p - 1; i >= 0; i--) {
            double v = h[i];
            for (int k = i + 1; k < p; k++) v -= fixed[k][i] * coefficient[k];
            coefficient[i] = v / fixed[i][i];
        }
        return rss > 0;
    }

    private double logDetFixed() {
        double s = 0;
        for (int i = 0; i < p; i++) s += 2 * Math.log(fixed[i][i]);
        return s;
    }

    /** Minus twice the log-likelihood, the residual variance taken at its best. */
    private double deviance(double[][][] lambda) {
        if (!eliminate(lambda)) return Double.MAX_VALUE;
        double df = reml ? n - p : n;
        return df * (Math.log(2 * Math.PI * rss / df) + 1) + logDet + (reml ? logDetFixed() : 0);
    }

    private double deviance(double[][][] lambda, double sigma2) {
        if (!eliminate(lambda)) return Double.NaN;
        double df = reml ? n - p : n;
        return df * Math.log(2 * Math.PI * sigma2) + rss / sigma2 + logDet + (reml ? logDetFixed() : 0);
    }

    // ------------------------------------------------------------------ search

    private double[][][] unpack(double[] theta) {
        double[][][] out = new double[levels.size()][][];
        int at = 0;
        for (int l = 0; l < out.length; l++) {
            Level level = levels.get(l);
            int q = level.z.length;
            out[l] = new double[q][q];
            if (level.covariance == Covariance.UNSTRUCTURED) {
                for (int i = 0; i < q; i++) for (int j = 0; j <= i; j++) out[l][i][j] = theta[at++];
            } else {
                for (int i = 0; i < q; i++) {
                    out[l][i][i] = theta[at];
                    if (level.covariance == Covariance.INDEPENDENT) at++;
                }
                if (level.covariance == Covariance.IDENTITY) at++;
            }
        }
        return out;
    }

    private void search() {
        int k = 0;
        for (Level l : levels) k += l.parameters();
        double[] best = null;
        double value = Double.MAX_VALUE;
        // Several starting points: the surface may have a second, lower hill near a zero variance.
        for (double start : new double[]{1, 0.2, 4}) {
            double[] theta = new double[k];
            int at = 0;
            for (Level l : levels) {
                int q = l.z.length;
                if (l.covariance == Covariance.UNSTRUCTURED) {
                    for (int i = 0; i < q; i++) for (int j = 0; j <= i; j++) theta[at++] = i == j ? start : 0;
                } else {
                    for (int i = 0; i < l.parameters(); i++) theta[at++] = start;
                }
            }
            boolean[] ok = new boolean[1];
            theta = minimize(theta, ok);
            double d = deviance(unpack(theta));
            if (d < value - 1e-7 || best == null) {
                value = d;
                best = theta;
                converged = ok[0];
            }
        }
        if (value == Double.MAX_VALUE) throw new IllegalArgumentException("model could not be fitted\nr(498);");
        // A deviance unchanged without a component means its estimate is zero, not merely small.
        for (int i = 0; i < k; i++) {
            if (best[i] == 0 || Math.abs(best[i]) > 0.02) continue;
            double[] without = best.clone();
            without[i] = 0;
            if (deviance(unpack(without)) <= value + 1e-6) best = without;
        }
        theta = best;
        logLik = -deviance(unpack(best)) / 2;
    }

    private double[] gradient(double[] x) {
        double[] g = new double[x.length];
        for (int i = 0; i < x.length; i++) {
            double h = 1e-5 * Math.max(1, Math.abs(x[i]));
            double[] a = x.clone();
            a[i] = x[i] + h;
            double up = deviance(unpack(a));
            a[i] = x[i] - h;
            g[i] = (up - deviance(unpack(a))) / (2 * h);
        }
        return g;
    }

    /** Quasi-Newton (BFGS) descent with a halving line search. */
    private double[] minimize(double[] start, boolean[] ok) {
        int k = start.length;
        double[] x = start;
        double f = deviance(unpack(x));
        double[] g = gradient(x);
        double[][] h = null;
        for (int step = 0; step < 300; step++) {
            double[] d = new double[k];
            double slope = 0;
            for (int i = 0; i < k; i++) {
                if (h == null) d[i] = -g[i];
                else for (int j = 0; j < k; j++) d[i] -= h[i][j] * g[j];
                slope += d[i] * g[i];
            }
            if (!(slope < 0)) {
                if (h == null) {
                    ok[0] = true;
                    return x;
                }
                h = null;
                continue;
            }
            double longest = 0;
            for (double v : d) longest = Math.max(longest, Math.abs(v));
            double t = Math.min(1, 2 / longest);
            double[] y = null;
            double fy = 0;
            for (int half = 0; half < 40; half++, t /= 2) {
                y = x.clone();
                for (int i = 0; i < k; i++) y[i] += t * d[i];
                fy = deviance(unpack(y));
                if (fy <= f + 1e-4 * t * slope) break;
                y = null;
            }
            if (y == null) {
                if (h == null) {
                    ok[0] = true;
                    return x;
                }
                h = null;
                continue;
            }
            double[] gy = gradient(y);
            double sy = 0;
            double yy = 0;
            double largest = 0;
            double[] s = new double[k];
            double[] c = new double[k];
            for (int i = 0; i < k; i++) {
                s[i] = y[i] - x[i];
                c[i] = gy[i] - g[i];
                sy += s[i] * c[i];
                yy += c[i] * c[i];
                largest = Math.max(largest, Math.abs(gy[i]) * Math.max(1, Math.abs(y[i])));
            }
            double gain = f - fy;
            x = y;
            f = fy;
            g = gy;
            if (largest < 1e-4 && gain < 1e-8) {
                ok[0] = true;
                return x;
            }
            if (sy > 1e-12) {
                if (h == null) {
                    h = new double[k][k];
                    for (int i = 0; i < k; i++) h[i][i] = sy / yy;
                }
                double[] hc = LinAlg.multiply(h, c);
                double chc = 0;
                for (int i = 0; i < k; i++) chc += c[i] * hc[i];
                for (int i = 0; i < k; i++) {
                    for (int j = 0; j < k; j++) {
                        h[i][j] += (1 + chc / sy) * s[i] * s[j] / sy - (hc[i] * s[j] + s[i] * hc[j]) / sy;
                    }
                }
            } else {
                h = null;
            }
        }
        return x;
    }

    // ------------------------------------------------------------------ results

    private void finish() {
        double[][][] lambda = unpack(theta);
        eliminate(lambda);
        sigma2 = rss / (reml ? n - p : n);
        int full = omitted.length;
        beta = new double[full];
        betaCovariance = new double[full][full];
        double[][] xx = new double[p][p];
        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) for (int m = 0; m <= Math.min(i, j); m++) xx[i][j] += fixed[i][m] * fixed[j][m];
        }
        double[][] inv = p == 0 ? xx : LinAlg.invert(xx);
        int a = 0;
        for (int i = 0; i < full; i++) {
            if (omitted[i]) continue;
            beta[i] = coefficient[a];
            int b = 0;
            for (int j = 0; j < full; j++) if (!omitted[j]) betaCovariance[i][j] = sigma2 * inv[a][b++];
            a++;
        }
        predictEffects(lambda, coefficient.clone());

        g = new double[levels.size()][][];
        for (int l = 0; l < g.length; l++) {
            Level level = levels.get(l);
            // b = basis * L * u, so its covariance is sigma2 * (basis L)(basis L)'.
            double[][] f = LinAlg.multiply(level.basis, lambda[l]);
            int q = f.length;
            g[l] = new double[q][q];
            for (int i = 0; i < q; i++) {
                for (int j = 0; j < q; j++) for (int m = 0; m < q; m++) g[l][i][j] += sigma2 * f[i][m] * f[j][m];
            }
        }
        double[][][] none = new double[levels.size()][][];
        for (int l = 0; l < none.length; l++) none[l] = new double[levels.get(l).z.length][levels.get(l).z.length];
        logLikLinear = -deviance(none) / 2;
        varianceErrors();
    }

    /** Solves for the effects from the outermost level in: each needs those above it. */
    private void predictEffects(double[][][] lambda, double[] b) {
        // The cross-products after eliminating everything below a level.
        double[][][][] stage = new double[levels.size()][][][];
        stage[levels.size() - 1] = cross;
        for (int l = levels.size() - 1; l > 0; l--) {
            Level level = levels.get(l);
            double[][][] next = new double[levels.get(l - 1).size][width][width];
            for (int g = 0; g < level.size; g++) {
                double[][] m = stage[l][g];
                sweep(m, penalized(m, level.start, lambda[l]), level.start, lambda[l], next[parent[l][g]]);
            }
            stage[l - 1] = next;
        }
        effects = new double[levels.size()][][];
        // Effects in the centred and scaled basis, turned into the user's units at the end.
        double[][][] inner = new double[levels.size()][][];
        for (int l = 0; l < levels.size(); l++) {
            Level level = levels.get(l);
            int q = level.z.length;
            effects[l] = new double[level.size][];
            inner[l] = new double[level.size][];
            for (int g = 0; g < level.size; g++) {
                double[][] m = stage[l][g];
                double[] left = new double[q];
                for (int i = 0; i < q; i++) {
                    left[i] = at(m, level.start + i, width - 1);
                    for (int j = 0; j < p; j++) left[i] -= at(m, level.start + i, random + j) * b[j];
                    int up = g;
                    for (int o = l - 1; o >= 0; o--) {
                        up = parent[o + 1][up];
                        for (int j = 0; j < inner[o][up].length; j++) {
                            left[i] -= at(m, level.start + i, levels.get(o).start + j) * inner[o][up][j];
                        }
                    }
                }
                double[][] chol = penalized(m, level.start, lambda[l]);
                double[] u = new double[q];
                for (int i = 0; i < q; i++) {
                    double v = 0;
                    for (int k = i; k < q; k++) v += lambda[l][k][i] * left[k];
                    for (int k = 0; k < i; k++) v -= chol[i][k] * u[k];
                    u[i] = v / chol[i][i];
                }
                for (int i = q - 1; i >= 0; i--) {
                    for (int k = i + 1; k < q; k++) u[i] -= chol[k][i] * u[k];
                    u[i] /= chol[i][i];
                }
                inner[l][g] = LinAlg.multiply(lambda[l], u);
                effects[l][g] = LinAlg.multiply(level.basis, inner[l][g]);
            }
        }
    }

    /** One free number of the covariance matrices: a log standard deviation or a Fisher z. */
    private static final class Free {
        final int level;
        final int i;
        final int j;

        Free(int level, int i, int j) {
            this.level = level;
            this.i = i;
            this.j = j;
        }
    }

    /** Standard errors from the curvature of the log-likelihood in log standard deviations. */
    private void varianceErrors() {
        gStdError = new double[levels.size()][][];
        List<Free> free = new ArrayList<>();
        for (int l = 0; l < levels.size(); l++) {
            Level level = levels.get(l);
            int q = level.z.length;
            gStdError[l] = new double[q][q];
            for (double[] row : gStdError[l]) Arrays.fill(row, Double.NaN);
            boolean edge = false;
            for (int i = 0; i < q; i++) edge |= tiny(level, l, i);
            if (level.covariance == Covariance.UNSTRUCTURED) {
                for (int i = 0; i < q; i++) for (int j = 0; j < i; j++) edge |= Math.abs(correlation(l, i, j)) > 0.9999;
                // A singular matrix has no curvature to read for any of its entries.
                if (edge) continue;
                for (int i = 0; i < q; i++) for (int j = 0; j <= i; j++) free.add(new Free(l, i, j));
            } else if (level.covariance == Covariance.IDENTITY) {
                if (!edge) free.add(new Free(l, 0, 0));
            } else {
                for (int i = 0; i < q; i++) if (!tiny(level, l, i)) free.add(new Free(l, i, i));
            }
        }
        int k = free.size() + 1;
        double[][] hessian = new double[k][k];
        double h = 2e-3;
        double centre = at(free, new double[k]);
        for (int a = 0; a < k; a++) {
            for (int b = a; b < k; b++) {
                double[] d = new double[k];
                if (a == b) {
                    d[a] = h;
                    double up = at(free, d);
                    d[a] = -h;
                    hessian[a][a] = (up - 2 * centre + at(free, d)) / (h * h) / 2;
                } else {
                    double sum = 0;
                    for (int s = 0; s < 4; s++) {
                        d[a] = s < 2 ? h : -h;
                        d[b] = s % 2 == 0 ? h : -h;
                        sum += (s == 0 || s == 3 ? 1 : -1) * at(free, d);
                    }
                    hessian[a][b] = hessian[b][a] = sum / (4 * h * h) / 2;
                }
            }
        }
        sigma2StdError = Double.NaN;
        if (cholesky(hessian) == null) return;
        double[][] v = LinAlg.invert(hessian);
        sigma2StdError = 2 * sigma2 * Math.sqrt(v[k - 1][k - 1]);
        for (int a = 0; a < free.size(); a++) {
            Free f = free.get(a);
            Level level = levels.get(f.level);
            if (f.i == f.j) {
                double se = 2 * g[f.level][f.i][f.i] * Math.sqrt(v[a][a]);
                if (level.covariance == Covariance.IDENTITY) {
                    for (int i = 0; i < level.z.length; i++) gStdError[f.level][i][i] = se;
                } else {
                    gStdError[f.level][f.i][f.i] = se;
                }
                continue;
            }
            // cov = r s1 s2, with r = tanh(z).
            double c = g[f.level][f.i][f.j];
            double sds = Math.sqrt(g[f.level][f.i][f.i] * g[f.level][f.j][f.j]);
            double r = c / sds;
            double[] slope = new double[k];
            for (int b = 0; b < free.size(); b++) {
                Free o = free.get(b);
                if (o.level == f.level && o.i == o.j && (o.i == f.i || o.i == f.j)) slope[b] = c;
            }
            slope[a] = (1 - r * r) * sds;
            double se = Math.sqrt(LinAlg.quadraticForm(slope, v));
            gStdError[f.level][f.i][f.j] = gStdError[f.level][f.j][f.i] = se;
        }
    }

    private boolean tiny(Level level, int l, int i) {
        double square = 0;
        for (double v : level.z[i]) square += v * v / n;
        return !(g[l][i][i] * square > 1e-7 * sigma2);
    }

    public double correlation(int level, int i, int j) {
        return g[level][i][j] / Math.sqrt(g[level][i][i] * g[level][j][j]);
    }

    /** Minus twice the log-likelihood a step away from the estimates. */
    private double at(List<Free> free, double[] step) {
        double[][][] moved = new double[g.length][][];
        for (int l = 0; l < g.length; l++) {
            int q = g[l].length;
            double[] sd = new double[q];
            double[][] r = new double[q][q];
            for (int i = 0; i < q; i++) {
                sd[i] = Math.sqrt(g[l][i][i]);
                r[i][i] = 1;
                for (int j = 0; j < i; j++) r[i][j] = r[j][i] = sd[i] > 0 && sd[j] > 0 ? correlation(l, i, j) : 0;
            }
            for (int a = 0; a < free.size(); a++) {
                Free f = free.get(a);
                if (f.level != l) continue;
                if (f.i != f.j) {
                    double z = 0.5 * Math.log((1 + r[f.i][f.j]) / (1 - r[f.i][f.j])) + step[a];
                    r[f.i][f.j] = r[f.j][f.i] = Math.tanh(z);
                } else if (levels.get(l).covariance == Covariance.IDENTITY) {
                    for (int i = 0; i < q; i++) sd[i] *= Math.exp(step[a]);
                } else {
                    sd[f.i] *= Math.exp(step[a]);
                }
            }
            double s2 = sigma2 * Math.exp(2 * step[step.length - 1]);
            double[][] rel = new double[q][q];
            for (int i = 0; i < q; i++) for (int j = 0; j < q; j++) rel[i][j] = r[i][j] * sd[i] * sd[j] / s2;
            // Into the basis of the search: G' = T^-1 G T^-T.
            double[][] t = levels.get(l).inverse;
            double[][] left = LinAlg.multiply(t, rel);
            double[][] back = new double[q][q];
            for (int i = 0; i < q; i++) {
                for (int j = 0; j < q; j++) for (int m = 0; m < q; m++) back[i][j] += left[i][m] * t[j][m];
            }
            moved[l] = semiCholesky(back);
        }
        return deviance(moved, sigma2 * Math.exp(2 * step[step.length - 1]));
    }

    /** Cholesky factor that lets a zero variance through. */
    private static double[][] semiCholesky(double[][] a) {
        int k = a.length;
        double[][] l = new double[k][k];
        for (int j = 0; j < k; j++) {
            double d = a[j][j];
            for (int m = 0; m < j; m++) d -= l[j][m] * l[j][m];
            if (!(d > 1e-14 * Math.abs(a[j][j])) || d <= 0) continue;
            l[j][j] = Math.sqrt(d);
            for (int i = j + 1; i < k; i++) {
                double s = a[i][j];
                for (int m = 0; m < j; m++) s -= l[i][m] * l[j][m];
                l[i][j] = s / l[j][j];
            }
        }
        return l;
    }
}
