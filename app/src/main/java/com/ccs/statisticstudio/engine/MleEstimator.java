package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayList;
import java.util.List;

/**
 * Maximum-likelihood estimation of binary-choice models: {@code logit} and {@code probit}.
 *
 * <p>Both likelihoods are globally concave in the linear index, so Newton-Raphson with
 * the expected Hessian (Fisher scoring, equivalently iteratively reweighted least
 * squares) converges from a cold start in a handful of iterations and cannot wander off
 * to a local optimum:
 *
 * <pre>
 *   score:    g(b) = X' s,        s_i = phi_i * (y_i - p_i) / (p_i * (1 - p_i))
 *   Hessian:  H(b) = -X' W X,     W_ii = phi_i^2 / (p_i * (1 - p_i))
 *   step:     b_new = b - H^-1 g
 * </pre>
 *
 * For the logit link {@code phi_i = p_i (1 - p_i)}, so those expressions collapse to the
 * familiar {@code X'(y - p)} and {@code W_ii = p_i (1 - p_i)}.
 */
public final class MleEstimator {

    /** Link function of the binary-choice model. */
    public enum Link {
        LOGIT("Logistic regression", "logit"),
        PROBIT("Probit regression", "probit");

        private final String title;
        private final String kind;

        Link(String title, String kind) {
            this.title = title;
            this.kind = kind;
        }

        public String getTitle() {
            return title;
        }

        public String getKind() {
            return kind;
        }

        /** Probability of a positive outcome at linear index {@code eta}. */
        public double cdf(double eta) {
            if (this == LOGIT) {
                if (eta >= 0) {
                    double e = Math.exp(-eta);
                    return 1.0 / (1.0 + e);
                }
                double e = Math.exp(eta);
                return e / (1.0 + e);
            }
            return LinAlg.normalCdf(eta);
        }

        /** First derivative of {@link #cdf(double)}. */
        public double pdf(double eta) {
            if (this == LOGIT) {
                double p = cdf(eta);
                return p * (1.0 - p);
            }
            return LinAlg.normalPdf(eta);
        }

        /** Second derivative of {@link #cdf(double)}, needed for delta-method gradients. */
        public double pdfDerivative(double eta) {
            if (this == LOGIT) {
                double p = cdf(eta);
                return p * (1.0 - p) * (1.0 - 2.0 * p);
            }
            return -eta * LinAlg.normalPdf(eta);
        }
    }

    private static final double EPS_P = 1e-12;
    private static final int MAX_ITERATIONS = 100;
    private static final double TOLERANCE = 1e-10;

    private MleEstimator() {
    }

    /** Everything the fit produced, kept so that {@code margins} can reuse the sample. */
    public static class Fit {
        public RegressionResult result;
        public DesignMatrix design;
        /** Linear index for every observation in the estimation sample. */
        public double[] eta;
        public double[][] x;
        public double[] y;
        public Link link;
        public int iterations;
        public double logLikelihood;
        public double logLikelihoodNull;
    }

    /**
     * Fits a binary-choice model.
     *
     * @param terms  independent variables, factor notation allowed
     * @param robust request the Huber/White sandwich variance estimator
     */
    public static Fit fit(DataFrame df, String depVar, List<String> terms, Link link, boolean robust) {
        DesignMatrix dm = DesignMatrix.build(df, terms, depVar);
        int n = dm.getRowCount();
        int k = dm.getColumnCount();
        int p = k + 1;

        if (n <= p) {
            throw new IllegalArgumentException("insufficient observations (" + n + " obs, "
                    + p + " parameters)\nr(2001);");
        }

        double[] rawY = dm.extractY(df, depVar);
        double[] y = new double[n];
        int ones = 0;
        for (int i = 0; i < n; i++) {
            double v = rawY[i];
            if (StatMissingValue.isMissing(v)) {
                throw new IllegalStateException("missing outcome survived listwise deletion");
            }
            if (v < 0) {
                throw new IllegalArgumentException("outcome variable " + depVar
                        + " must not be negative\nr(459);");
            }
            y[i] = (v != 0.0) ? 1.0 : 0.0;
            if (y[i] == 1.0) ones++;
        }
        if (ones == 0 || ones == n) {
            throw new IllegalArgumentException("outcome does not vary; remember that "
                    + depVar + " != 0 indicates a positive outcome\nr(2000);");
        }

        double[][] xCols = dm.getColumns().toArray(new double[0][]);
        // Regressor matrix with the intercept as the final column, matching the
        // coefficient ordering used everywhere else in the app.
        double[][] z = new double[p][];
        System.arraycopy(xCols, 0, z, 0, k);
        double[] ones1 = new double[n];
        java.util.Arrays.fill(ones1, 1.0);
        z[k] = ones1;

        double pBar = (double) ones / n;
        double[] beta = new double[p];
        beta[k] = (link == Link.LOGIT)
                ? Math.log(pBar / (1.0 - pBar))
                : LinAlg.normalInverseCdf(pBar);

        double[] eta = new double[n];
        double[] prob = new double[n];
        double logLik = Double.NEGATIVE_INFINITY;
        int iterations = 0;
        double[][] invHessian = null;

        // The C++ kernel runs the identical Fisher-scoring recursion; taking it when the
        // library is present keeps large samples fast, and its absence changes nothing
        // but the running time.
        NativeAccelerator.BinaryChoiceFit nativeFit = tryNativeFit(xCols, y, n, k, link, robust);
        if (nativeFit != null) {
            return buildFit(df, depVar, dm, link, robust, z, y, n, k, p, ones, pBar,
                    nativeFit.beta, unflatten(nativeFit.covariance, p),
                    nativeFit.logLikelihood, nativeFit.iterations);
        }

        for (int iter = 1; iter <= MAX_ITERATIONS; iter++) {
            iterations = iter;

            for (int i = 0; i < n; i++) {
                double e = 0.0;
                for (int j = 0; j < p; j++) {
                    e += beta[j] * z[j][i];
                }
                eta[i] = e;
                prob[i] = clampProbability(link.cdf(e));
            }

            double[] score = new double[p];
            double[][] xwx = new double[p][p];

            for (int i = 0; i < n; i++) {
                double pi = prob[i];
                double variance = pi * (1.0 - pi);
                if (variance < EPS_P) variance = EPS_P;
                double phi = link.pdf(eta[i]);
                double w = (phi * phi) / variance;
                double s = phi * (y[i] - pi) / variance;

                for (int j1 = 0; j1 < p; j1++) {
                    double v1 = z[j1][i];
                    if (v1 == 0.0) continue;
                    score[j1] += s * v1;
                    double wv1 = w * v1;
                    for (int j2 = j1; j2 < p; j2++) {
                        xwx[j1][j2] += wv1 * z[j2][i];
                    }
                }
            }
            for (int j1 = 0; j1 < p; j1++) {
                for (int j2 = 0; j2 < j1; j2++) {
                    xwx[j1][j2] = xwx[j2][j1];
                }
            }

            double[][] inv = LinAlg.invert(xwx);
            if (inv == null) {
                throw new IllegalStateException("collinear variables detected: information matrix is singular\nr(506);");
            }
            invHessian = inv;

            double[] step = LinAlg.multiply(inv, score);
            double maxStep = 0.0;
            for (int j = 0; j < p; j++) {
                beta[j] += step[j];
                maxStep = Math.max(maxStep, Math.abs(step[j]) / (1.0 + Math.abs(beta[j])));
            }

            double newLogLik = logLikelihood(link, z, beta, y, n, p);
            boolean converged = maxStep < TOLERANCE
                    || (logLik != Double.NEGATIVE_INFINITY && Math.abs(newLogLik - logLik) < 1e-12 * (1.0 + Math.abs(newLogLik)));
            logLik = newLogLik;
            if (converged) break;
        }

        // Refresh the index and probabilities at the converged coefficients.
        for (int i = 0; i < n; i++) {
            double e = 0.0;
            for (int j = 0; j < p; j++) {
                e += beta[j] * z[j][i];
            }
            eta[i] = e;
            prob[i] = clampProbability(link.cdf(e));
        }

        double[][] cov;
        if (robust) {
            cov = robustCovariance(link, z, eta, prob, y, invHessian, n, p);
        } else {
            cov = invHessian;
        }

        return buildFit(df, depVar, dm, link, robust, z, y, n, k, p, ones, pBar,
                beta, cov, logLik, iterations);
    }

    /** Hands the sample to the native kernel, or returns {@code null} to stay in Java. */
    private static NativeAccelerator.BinaryChoiceFit tryNativeFit(double[][] xCols, double[] y,
                                                                  int n, int k, Link link, boolean robust) {
        if (!NativeAccelerator.isAvailable() || k == 0) return null;
        double[] flat = new double[k * n];
        for (int j = 0; j < k; j++) {
            System.arraycopy(xCols[j], 0, flat, j * n, n);
        }
        int linkCode = (link == Link.LOGIT) ? NativeAccelerator.LINK_LOGIT : NativeAccelerator.LINK_PROBIT;
        return NativeAccelerator.fitBinaryChoice(flat, y, n, k, linkCode, robust);
    }

    private static double[][] unflatten(double[] flat, int p) {
        double[][] out = new double[p][p];
        for (int i = 0; i < p; i++) {
            System.arraycopy(flat, i * p, out[i], 0, p);
        }
        return out;
    }

    /** Assembles the reported result from converged coefficients, however they were obtained. */
    private static Fit buildFit(DataFrame df, String depVar, DesignMatrix dm, Link link, boolean robust,
                                double[][] z, double[] y, int n, int k, int p, int ones, double pBar,
                                double[] beta, double[][] cov, double logLik, int iterations) {
        double[] eta = new double[n];
        for (int i = 0; i < n; i++) {
            double e = 0.0;
            for (int j = 0; j < p; j++) {
                e += beta[j] * z[j][i];
            }
            eta[i] = e;
        }

        double logLikNull = ones * Math.log(pBar) + (n - ones) * Math.log(1.0 - pBar);
        double lrChi2 = 2.0 * (logLik - logLikNull);
        double lrP = JavaStatEngine.chiSquarePVal(lrChi2, k);
        double pseudoR2 = (logLikNull != 0.0) ? (1.0 - logLik / logLikNull) : 0.0;

        double crit = LinAlg.normalInverseCdf(0.975);
        double[] se = new double[p];
        double[] zStats = new double[p];
        double[] pVals = new double[p];
        double[] ciLow = new double[p];
        double[] ciHigh = new double[p];
        for (int j = 0; j < p; j++) {
            double varB = cov[j][j];
            se[j] = (varB > 0.0) ? Math.sqrt(varB) : 0.0;
            zStats[j] = (se[j] > 1e-14) ? (beta[j] / se[j]) : 0.0;
            pVals[j] = LinAlg.normalTwoSidedPval(zStats[j]);
            ciLow[j] = beta[j] - crit * se[j];
            ciHigh[j] = beta[j] + crit * se[j];
        }

        RegressionResult result = new RegressionResult(
                depVar, dm.getColumnNames(), n, k,
                beta, se, zStats, pVals, ciLow, ciHigh, cov,
                0.0, 0.0, 0.0,
                k, n - p, n - 1,
                0.0, 0.0,
                lrChi2, lrP,
                pseudoR2, pseudoR2, 0.0,
                robust);
        result.setModelTitle(link.getTitle());
        result.setEstimatorKind(link.getKind());
        result.setUseNormalInference(true);
        result.setHasConstant(true);
        result.setLayout(dm.getLayout());
        result.putExtraStat("ll", logLik);
        result.putExtraStat("ll_0", logLikNull);
        result.putExtraStat("chi2", lrChi2);
        result.putExtraStat("chi2_df", k);
        result.putExtraStat("chi2_p", lrP);
        result.putExtraStat("r2_p", pseudoR2);
        result.putExtraStat("iterations", iterations);
        result.putExtraStat("n_ones", ones);
        result.putExtraStat("n_zeros", n - ones);

        Fit fit = new Fit();
        fit.result = result;
        fit.design = dm;
        fit.eta = eta;
        fit.x = z;
        fit.y = y;
        fit.link = link;
        fit.iterations = iterations;
        fit.logLikelihood = logLik;
        fit.logLikelihoodNull = logLikNull;
        return fit;
    }

    private static double logLikelihood(Link link, double[][] z, double[] beta, double[] y, int n, int p) {
        double ll = 0.0;
        for (int i = 0; i < n; i++) {
            double e = 0.0;
            for (int j = 0; j < p; j++) {
                e += beta[j] * z[j][i];
            }
            double pi = clampProbability(link.cdf(e));
            ll += (y[i] == 1.0) ? Math.log(pi) : Math.log(1.0 - pi);
        }
        return ll;
    }

    private static double[][] robustCovariance(Link link, double[][] z, double[] eta, double[] prob,
                                               double[] y, double[][] invHessian, int n, int p) {
        double[][] meat = new double[p][p];
        for (int i = 0; i < n; i++) {
            double pi = prob[i];
            double variance = Math.max(EPS_P, pi * (1.0 - pi));
            double s = link.pdf(eta[i]) * (y[i] - pi) / variance;
            for (int j1 = 0; j1 < p; j1++) {
                double v1 = s * z[j1][i];
                if (v1 == 0.0) continue;
                for (int j2 = j1; j2 < p; j2++) {
                    meat[j1][j2] += v1 * s * z[j2][i];
                }
            }
        }
        for (int j1 = 0; j1 < p; j1++) {
            for (int j2 = 0; j2 < j1; j2++) {
                meat[j1][j2] = meat[j2][j1];
            }
        }
        double[][] cov = LinAlg.multiply(LinAlg.multiply(invHessian, meat), invHessian);
        double scale = (double) n / Math.max(1.0, n - p);
        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) {
                cov[i][j] *= scale;
            }
        }
        return cov;
    }

    private static double clampProbability(double p) {
        if (p < EPS_P) return EPS_P;
        if (p > 1.0 - EPS_P) return 1.0 - EPS_P;
        return p;
    }

    /**
     * Average marginal effects, {@code margins, dydx(*)}.
     *
     * <p>In a non-linear model a coefficient is not the marginal effect, so Stata always
     * requires this extra step. For a continuous regressor the effect is the average
     * derivative {@code (1/N) * sum_i f(eta_i) * b_m}; for a bare {@code i.var} indicator
     * it is the average discrete change from the base level, which is what Stata reports
     * for factor variables.
     *
     * <p>Standard errors come from the delta method, {@code SE = sqrt(G' V G)}, with the
     * gradient {@code G} differentiated analytically rather than numerically.
     */
    public static MarginsResult averageMarginalEffects(Fit fit) {
        int n = fit.y.length;
        int p = fit.x.length;
        int k = p - 1;
        double[] beta = fit.result.getCoefficients();
        double[][] v = fit.result.getCovMatrix();
        Link link = fit.link;

        List<String> names = fit.design.getColumnNames();
        double[] effects = new double[k];
        double[] se = new double[k];
        boolean[] discrete = new boolean[k];

        for (int m = 0; m < k; m++) {
            boolean useDiscrete = fit.design.isPureIndicator(m);
            discrete[m] = useDiscrete;
            double[] gradient = new double[p];
            double effect = 0.0;

            if (useDiscrete) {
                // Columns of the same factor: setting this level on means turning the
                // siblings off, and the comparison point is the (all-zero) base level.
                String termKey = fit.design.getColumnTermKey(m);
                List<Integer> siblings = new ArrayList<>();
                for (int j = 0; j < k; j++) {
                    if (fit.design.getColumnTermKey(j).equals(termKey) && fit.design.isPureIndicator(j)) {
                        siblings.add(j);
                    }
                }

                for (int i = 0; i < n; i++) {
                    double etaBase = fit.eta[i];
                    for (int j : siblings) {
                        etaBase -= beta[j] * fit.x[j][i];
                    }
                    double etaLevel = etaBase + beta[m];

                    effect += link.cdf(etaLevel) - link.cdf(etaBase);

                    double f1 = link.pdf(etaLevel);
                    double f0 = link.pdf(etaBase);
                    for (int j = 0; j < p; j++) {
                        double xij = fit.x[j][i];
                        double x1 = xij;
                        double x0 = xij;
                        if (siblings.contains(j)) {
                            x1 = (j == m) ? 1.0 : 0.0;
                            x0 = 0.0;
                        }
                        gradient[j] += f1 * x1 - f0 * x0;
                    }
                }
            } else {
                for (int i = 0; i < n; i++) {
                    double fPrime = link.pdf(fit.eta[i]);
                    double fSecond = link.pdfDerivative(fit.eta[i]);
                    effect += fPrime * beta[m];
                    for (int j = 0; j < p; j++) {
                        gradient[j] += beta[m] * fSecond * fit.x[j][i];
                    }
                    gradient[m] += fPrime;
                }
            }

            effects[m] = effect / n;
            for (int j = 0; j < p; j++) {
                gradient[j] /= n;
            }
            double variance = LinAlg.quadraticForm(gradient, v);
            se[m] = (variance > 0) ? Math.sqrt(variance) : 0.0;
        }

        double crit = LinAlg.normalInverseCdf(0.975);
        double[] zStats = new double[k];
        double[] pVals = new double[k];
        double[] ciLow = new double[k];
        double[] ciHigh = new double[k];
        for (int m = 0; m < k; m++) {
            zStats[m] = (se[m] > 1e-14) ? (effects[m] / se[m]) : 0.0;
            pVals[m] = LinAlg.normalTwoSidedPval(zStats[m]);
            ciLow[m] = effects[m] - crit * se[m];
            ciHigh[m] = effects[m] + crit * se[m];
        }

        return new MarginsResult(fit.result.getDepVarName(), names, effects, se, zStats, pVals,
                ciLow, ciHigh, discrete, n, link.getKind(), fit.design.getLayout());
    }
}
