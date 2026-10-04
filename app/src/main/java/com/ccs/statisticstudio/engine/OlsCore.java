package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * General least-squares solver used by every linear estimator in the app:
 * {@code regress}, the within transformation of {@code xtreg, fe}, the quasi-demeaned
 * GLS step of {@code xtreg, re}, and the between regression that supplies the
 * variance components.
 *
 * <p>It works on an already-built column-major design matrix, so callers stay free to
 * assemble that matrix however they like — expanded factor variables, demeaned panel
 * data, or plain columns pulled from a {@link com.ccs.statisticstudio.model.DataFrame}.
 *
 * <p>Internally the intercept is materialised as a real column so that a caller can
 * substitute a non-constant "constant" — which is exactly what the random-effects GLS
 * transformation needs, since there the intercept column becomes {@code 1 - theta_i}.
 */
public final class OlsCore {

    /** Knobs that differ between the estimators sharing this solver. */
    public static class Options {
        /** Append an intercept as the final parameter. */
        public boolean addConstant = true;
        /** Huber/White heteroskedasticity-consistent (HC1) standard errors. */
        public boolean robust = false;
        /** Cluster identifiers, one per observation; enables the cluster-robust sandwich. */
        public int[] clusterIds = null;
        /** Degrees of freedom consumed outside the printed parameters (absorbed panel effects). */
        public int extraDfLost = 0;
        /** Report z rather than t statistics (used by the GLS random-effects estimator). */
        public boolean normalInference = false;
        /**
         * Replaces the column of ones. Used by {@code xtreg, re}, where the GLS
         * transformation turns the intercept into {@code 1 - theta_i}.
         */
        public double[] constantColumn = null;
        /**
         * Force the total sum of squares to be measured about zero instead of about
         * the mean of y. Stata does this whenever the model has no intercept.
         */
        public Boolean uncenteredTss = null;
        /**
         * Per-observation weights, or {@code null} for unweighted least squares.
         *
         * <p>Analytic weights are expected to be normalised to sum to the number of
         * observations before they get here; frequency weights are not, and
         * {@link #frequencyWeights} says which convention applies to the degrees of
         * freedom.
         */
        public double[] weights = null;
        /** True when {@link #weights} count observations rather than scale their variance. */
        public boolean frequencyWeights = false;

        public Options addConstant(boolean v) { this.addConstant = v; return this; }
        public Options robust(boolean v) { this.robust = v; return this; }
        public Options cluster(int[] ids) { this.clusterIds = ids; return this; }
        public Options extraDfLost(int v) { this.extraDfLost = v; return this; }
        public Options normalInference(boolean v) { this.normalInference = v; return this; }
        public Options constantColumn(double[] col) { this.constantColumn = col; return this; }
        public Options weights(double[] w) { this.weights = w; return this; }
        public Options frequencyWeights(boolean v) { this.frequencyWeights = v; return this; }
    }

    private OlsCore() {
    }

    /**
     * Fits {@code y} on {@code cols}.
     *
     * @param depVar   name of the dependent variable, for the printed table
     * @param colNames one name per column of {@code cols}
     * @param cols     column-major regressors, {@code cols[j][i]}
     * @param y        dependent variable
     */
    public static RegressionResult fit(String depVar, List<String> colNames, double[][] cols,
                                       double[] y, Options opts) {
        if (opts == null) opts = new Options();
        int k = cols.length;
        int n = y.length;
        int p = k + (opts.addConstant ? 1 : 0);

        if (p == 0) {
            throw new IllegalArgumentException("no regressors specified\nr(102);");
        }
        if (n <= p + opts.extraDfLost) {
            throw new IllegalArgumentException("insufficient observations (" + n + " obs, "
                    + (p + opts.extraDfLost) + " parameters)\nr(2001);");
        }

        // Materialise the full regressor matrix, intercept included.
        double[][] z = new double[p][];
        System.arraycopy(cols, 0, z, 0, k);
        if (opts.addConstant) {
            if (opts.constantColumn != null) {
                if (opts.constantColumn.length != n) {
                    throw new IllegalArgumentException("constant column length mismatch");
                }
                z[k] = opts.constantColumn;
            } else {
                double[] ones = new double[n];
                java.util.Arrays.fill(ones, 1.0);
                z[k] = ones;
            }
        }

        // A weight of 1 for every observation reproduces ordinary least squares exactly,
        // so the weighted path can be the only path.
        final double[] w;
        if (opts.weights != null) {
            if (opts.weights.length != n) {
                throw new IllegalArgumentException("weight vector length does not match the sample");
            }
            w = opts.weights;
        } else {
            w = null;
        }
        double sumW = 0.0;
        if (w != null) {
            for (double v : w) sumW += v;
        } else {
            sumW = n;
        }

        double[][] ZtZ = new double[p][p];
        double[] Zty = new double[p];
        for (int j1 = 0; j1 < p; j1++) {
            double[] c1 = z[j1];
            double acc = 0.0;
            for (int i = 0; i < n; i++) {
                double wi = (w != null) ? w[i] : 1.0;
                acc += wi * c1[i] * y[i];
            }
            Zty[j1] = acc;
            for (int j2 = j1; j2 < p; j2++) {
                double[] c2 = z[j2];
                double s = 0.0;
                for (int i = 0; i < n; i++) {
                    double wi = (w != null) ? w[i] : 1.0;
                    s += wi * c1[i] * c2[i];
                }
                ZtZ[j1][j2] = s;
                ZtZ[j2][j1] = s;
            }
        }

        double[][] invZtZ = LinAlg.invert(ZtZ);
        if (invZtZ == null) {
            throw new IllegalStateException("collinear variables detected: cross-product matrix is singular\nr(506);");
        }

        double[] beta = LinAlg.multiply(invZtZ, Zty);

        boolean uncentered = (opts.uncenteredTss != null) ? opts.uncenteredTss : !opts.addConstant;
        double meanY = 0.0;
        if (!uncentered) {
            double sumY = 0.0;
            for (int i = 0; i < n; i++) {
                sumY += ((w != null) ? w[i] : 1.0) * y[i];
            }
            meanY = sumY / sumW;
        }

        double[] residuals = new double[n];
        double ssRes = 0.0;
        double ssTot = 0.0;
        for (int i = 0; i < n; i++) {
            double yHat = 0.0;
            for (int j = 0; j < p; j++) {
                yHat += beta[j] * z[j][i];
            }
            double e = y[i] - yHat;
            residuals[i] = e;
            double wi = (w != null) ? w[i] : 1.0;
            ssRes += wi * e * e;
            double dy = y[i] - meanY;
            ssTot += wi * dy * dy;
        }

        double ssMod = Math.max(0.0, ssTot - ssRes);
        int dfMod = k;
        // Frequency weights make each observation stand for several, so they enter the
        // degrees of freedom; analytic weights do not.
        int effectiveN = (w != null && opts.frequencyWeights) ? (int) Math.round(sumW) : n;
        int dfRes = effectiveN - p - opts.extraDfLost;
        if (dfRes <= 0) {
            throw new IllegalArgumentException("insufficient observations after weighting\nr(2001);");
        }
        int dfTot = uncentered ? effectiveN : (effectiveN - 1);

        double msMod = (dfMod > 0) ? (ssMod / dfMod) : 0.0;
        double msRes = ssRes / dfRes;
        double rootMse = Math.sqrt(msRes);

        double r2 = (ssTot > 1e-14) ? Math.max(0.0, Math.min(1.0, 1.0 - ssRes / ssTot)) : 0.0;
        double adjR2 = (dfTot > 0 && ssTot > 1e-14) ? (1.0 - (ssRes / dfRes) / (ssTot / dfTot)) : 0.0;

        double[][] cov;
        if (opts.clusterIds != null) {
            cov = clusterSandwich(z, residuals, invZtZ, opts, n, p, dfRes, w);
        } else if (opts.robust) {
            cov = robustSandwich(z, residuals, invZtZ, n, p, dfRes, w);
        } else {
            cov = new double[p][p];
            for (int i = 0; i < p; i++) {
                for (int j = 0; j < p; j++) {
                    cov[i][j] = msRes * invZtZ[i][j];
                }
            }
        }

        boolean waldStyle = opts.robust || opts.clusterIds != null;
        int fDf2 = (opts.clusterIds != null) ? (countGroups(opts.clusterIds) - 1) : dfRes;

        double fStat;
        double probF;
        if (dfMod <= 0) {
            fStat = 0.0;
            probF = 1.0;
        } else if (waldStyle) {
            double[][] vSub = new double[k][k];
            for (int i = 0; i < k; i++) {
                System.arraycopy(cov[i], 0, vSub[i], 0, k);
            }
            double[][] invVSub = LinAlg.invert(vSub);
            if (invVSub != null) {
                double[] bSub = new double[k];
                System.arraycopy(beta, 0, bSub, 0, k);
                fStat = LinAlg.quadraticForm(bSub, invVSub) / k;
                probF = JavaStatEngine.fDistPval(fStat, k, Math.max(1, fDf2));
            } else {
                fStat = 0.0;
                probF = 1.0;
            }
        } else {
            fStat = (msRes > 1e-14) ? (msMod / msRes) : 0.0;
            probF = JavaStatEngine.fDistPval(fStat, dfMod, dfRes);
        }

        double crit = opts.normalInference
                ? LinAlg.normalInverseCdf(0.975)
                : JavaStatEngine.studentTCrit(0.05, dfRes);

        double[] se = new double[p];
        double[] tStats = new double[p];
        double[] pVals = new double[p];
        double[] ciLow = new double[p];
        double[] ciHigh = new double[p];

        for (int j = 0; j < p; j++) {
            double varB = cov[j][j];
            se[j] = (varB > 0.0) ? Math.sqrt(varB) : 0.0;
            tStats[j] = (se[j] > 1e-14) ? (beta[j] / se[j]) : 0.0;
            pVals[j] = opts.normalInference
                    ? LinAlg.normalTwoSidedPval(tStats[j])
                    : JavaStatEngine.studentTPval(tStats[j], dfRes);
            ciLow[j] = beta[j] - crit * se[j];
            ciHigh[j] = beta[j] + crit * se[j];
        }

        RegressionResult result = new RegressionResult(
                depVar, new ArrayList<>(colNames), effectiveN, k,
                beta, se, tStats, pVals, ciLow, ciHigh, cov,
                ssMod, ssRes, ssTot,
                dfMod, dfRes, dfTot,
                msMod, msRes,
                fStat, probF,
                r2, adjR2, rootMse,
                waldStyle);
        result.setHasConstant(opts.addConstant);
        result.setUseNormalInference(opts.normalInference);
        return result;
    }

    private static double[][] robustSandwich(double[][] z, double[] residuals, double[][] invZtZ,
                                             int n, int p, int dfRes, double[] w) {
        double[][] middle = new double[p][p];
        for (int i = 0; i < n; i++) {
            double wi = (w != null) ? w[i] : 1.0;
            // The weighted score is w*e*x, so its outer product carries w squared.
            double e2 = wi * wi * residuals[i] * residuals[i];
            for (int j1 = 0; j1 < p; j1++) {
                double v1 = z[j1][i];
                if (v1 == 0.0) continue;
                for (int j2 = j1; j2 < p; j2++) {
                    middle[j1][j2] += e2 * v1 * z[j2][i];
                }
            }
        }
        symmetrise(middle, p);
        double[][] cov = LinAlg.multiply(LinAlg.multiply(invZtZ, middle), invZtZ);
        // Stata's HC1 finite-sample correction.
        scaleInPlace(cov, p, (double) n / (double) Math.max(1, dfRes));
        return cov;
    }

    private static double[][] clusterSandwich(double[][] z, double[] residuals, double[][] invZtZ,
                                              Options opts, int n, int p, int dfRes, double[] w) {
        int[] ids = opts.clusterIds;
        HashMap<Integer, double[]> scores = new HashMap<>();
        for (int i = 0; i < n; i++) {
            double[] sc = scores.get(ids[i]);
            if (sc == null) {
                sc = new double[p];
                scores.put(ids[i], sc);
            }
            double e = residuals[i] * ((w != null) ? w[i] : 1.0);
            for (int j = 0; j < p; j++) {
                sc[j] += e * z[j][i];
            }
        }

        double[][] middle = new double[p][p];
        for (double[] sc : scores.values()) {
            for (int j1 = 0; j1 < p; j1++) {
                if (sc[j1] == 0.0) continue;
                for (int j2 = j1; j2 < p; j2++) {
                    middle[j1][j2] += sc[j1] * sc[j2];
                }
            }
        }
        symmetrise(middle, p);

        double[][] cov = LinAlg.multiply(LinAlg.multiply(invZtZ, middle), invZtZ);
        int g = scores.size();
        // Stata's cluster correction: (G/(G-1)) * ((N-1)/(N-k)).
        double scale = (g > 1)
                ? ((double) g / (g - 1.0)) * ((n - 1.0) / Math.max(1.0, dfRes))
                : 1.0;
        scaleInPlace(cov, p, scale);
        return cov;
    }

    private static void symmetrise(double[][] m, int p) {
        for (int j1 = 0; j1 < p; j1++) {
            for (int j2 = 0; j2 < j1; j2++) {
                m[j1][j2] = m[j2][j1];
            }
        }
    }

    private static void scaleInPlace(double[][] m, int p, double scale) {
        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) {
                m[i][j] *= scale;
            }
        }
    }

    private static int countGroups(int[] ids) {
        HashSet<Integer> set = new HashSet<>();
        for (int id : ids) set.add(id);
        return set.size();
    }
}
