package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Count-data and censored regression: {@code poisson}, {@code nbreg} and {@code tobit}.
 *
 * <p>All three share the same shape — a linear index through a non-linear mean or
 * likelihood — but differ in what else they estimate: {@code nbreg} adds a dispersion
 * parameter, {@code tobit} adds the error standard deviation. Both extras are estimated
 * in log form so the optimiser cannot walk them into negative territory, and are
 * reported back on the natural scale.
 */
public final class CountModels {

    private CountModels() {
    }

    /** Everything a fitted count/censored model needs to report and to predict from. */
    public static class Fit {
        public RegressionResult result;
        public DesignMatrix design;
        public double[] eta;
        public double[][] x;
        public double[] y;
        public double logLikelihood;
        public int iterations;
    }

    // =====================================================================
    // Poisson
    // =====================================================================

    /**
     * Poisson regression with a log link.
     *
     * <p>The likelihood is globally concave, so a cold start at the sample mean converges
     * reliably:
     * <pre>
     *   ll   = sum_i [ y_i * eta_i - exp(eta_i) - ln(y_i!) ]
     *   grad = X' (y - mu)
     * </pre>
     *
     * @param exposure per-observation offset (from {@code exposure()}/{@code offset()}), or null
     */
    public static Fit poisson(DataFrame df, String depVar, List<String> terms,
                              boolean robust, double[] exposure) {
        Prepared prep = prepare(df, depVar, terms, exposure);
        for (double v : prep.y) {
            if (v < 0 || Math.abs(v - Math.rint(v)) > 1e-9) {
                throw new IllegalArgumentException(depVar
                        + " must be a non-negative count\nr(459);");
            }
        }

        final double[][] z = prep.z;
        final double[] y = prep.y;
        final double[] off = prep.offset;
        final int n = prep.n;
        final int p = prep.p;

        GeneralMle.Objective objective = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] b) {
                double ll = 0.0;
                for (int i = 0; i < n; i++) {
                    double eta = index(z, b, i, p) + off[i];
                    if (eta > 700) return Double.NEGATIVE_INFINITY;
                    ll += y[i] * eta - Math.exp(eta) - JavaStatEngine.logGamma(y[i] + 1.0);
                }
                return ll;
            }

            @Override
            public double[] gradient(double[] b) {
                double[] g = new double[p];
                for (int i = 0; i < n; i++) {
                    double mu = Math.exp(Math.min(700, index(z, b, i, p) + off[i]));
                    double resid = y[i] - mu;
                    for (int j = 0; j < p; j++) g[j] += resid * z[j][i];
                }
                return g;
            }
        };

        double meanY = 0.0;
        for (double v : y) meanY += v;
        meanY /= n;
        double[] start = new double[p];
        start[p - 1] = Math.log(Math.max(meanY, 1e-6));

        GeneralMle.Result fit = GeneralMle.maximize(objective, start);
        double[][] cov = robust
                ? sandwich(fit.covariance, poissonScores(z, y, off, fit.params, n, p), n, p)
                : fit.covariance;

        // The null model is an intercept-only Poisson, whose MLE is the sample mean.
        double llNull = 0.0;
        for (int i = 0; i < n; i++) {
            llNull += y[i] * Math.log(Math.max(meanY, 1e-300)) - meanY - JavaStatEngine.logGamma(y[i] + 1.0);
        }

        RegressionResult r = assemble(depVar, prep, fit.params, cov, fit.logLikelihood, llNull,
                prep.k, fit.iterations, robust, "Poisson regression", "poisson");
        return buildFit(prep, fit, r, off);
    }

    private static double[][] poissonScores(double[][] z, double[] y, double[] off,
                                            double[] b, int n, int p) {
        double[][] scores = new double[n][p];
        for (int i = 0; i < n; i++) {
            double mu = Math.exp(Math.min(700, index(z, b, i, p) + off[i]));
            double resid = y[i] - mu;
            for (int j = 0; j < p; j++) scores[i][j] = resid * z[j][i];
        }
        return scores;
    }

    // =====================================================================
    // Negative binomial (NB2)
    // =====================================================================

    /**
     * Negative binomial regression in the NB2 parameterisation, where the variance is
     * {@code mu + alpha * mu^2}.
     *
     * <p>{@code alpha} is estimated as {@code lnalpha} and reported both ways, together
     * with the likelihood-ratio test of {@code alpha = 0} against Poisson — the statistic
     * that decides whether the extra parameter was worth estimating at all. That test is
     * one-sided (alpha cannot be negative), so its p-value is halved, as Stata's is.
     */
    public static Fit negativeBinomial(DataFrame df, String depVar, List<String> terms,
                                       boolean robust, double[] exposure) {
        Prepared prep = prepare(df, depVar, terms, exposure);
        for (double v : prep.y) {
            if (v < 0 || Math.abs(v - Math.rint(v)) > 1e-9) {
                throw new IllegalArgumentException(depVar
                        + " must be a non-negative count\nr(459);");
            }
        }

        final double[][] z = prep.z;
        final double[] y = prep.y;
        final double[] off = prep.offset;
        final int n = prep.n;
        final int p = prep.p;
        final int total = p + 1;

        GeneralMle.Objective objective = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] params) {
                double alpha = Math.exp(clamp(params[p]));
                double theta = 1.0 / alpha;
                double ll = 0.0;
                for (int i = 0; i < n; i++) {
                    double eta = index(z, params, i, p) + off[i];
                    if (eta > 700) return Double.NEGATIVE_INFINITY;
                    double mu = Math.exp(eta);
                    ll += JavaStatEngine.logGamma(y[i] + theta) - JavaStatEngine.logGamma(theta)
                            - JavaStatEngine.logGamma(y[i] + 1.0)
                            + theta * Math.log(theta / (theta + mu))
                            + y[i] * Math.log(mu / (theta + mu));
                }
                return ll;
            }

            @Override
            public double[] gradient(double[] params) {
                double alpha = Math.exp(clamp(params[p]));
                double theta = 1.0 / alpha;
                double[] g = new double[total];
                double dAlpha = 0.0;
                for (int i = 0; i < n; i++) {
                    double mu = Math.exp(Math.min(700, index(z, params, i, p) + off[i]));
                    double weight = theta / (theta + mu);
                    double resid = (y[i] - mu) * weight;
                    for (int j = 0; j < p; j++) g[j] += resid * z[j][i];

                    dAlpha += (1.0 / (alpha * alpha))
                            * (Math.log(1.0 + alpha * mu)
                               - GeneralMle.digamma(y[i] + theta) + GeneralMle.digamma(theta))
                            + (y[i] - mu) / (alpha * (1.0 + alpha * mu));
                }
                // Chain rule for the log parameterisation.
                g[p] = alpha * dAlpha;
                return g;
            }
        };

        // Poisson gives the coefficients a good starting point; alpha starts small.
        Fit poissonStart = poisson(df, depVar, terms, false, exposure);
        double[] start = new double[total];
        System.arraycopy(poissonStart.result.getCoefficients(), 0, start, 0, p);
        start[p] = Math.log(0.5);

        GeneralMle.Result fit = GeneralMle.maximize(objective, start);

        double[] beta = Arrays.copyOf(fit.params, p);
        double[][] covFull = fit.covariance;
        double[][] cov = new double[p][p];
        for (int i = 0; i < p; i++) {
            System.arraycopy(covFull[i], 0, cov[i], 0, p);
        }

        double lnAlpha = fit.params[p];
        double alpha = Math.exp(lnAlpha);
        double seLnAlpha = (covFull[p][p] > 0) ? Math.sqrt(covFull[p][p]) : 0.0;

        double meanY = 0.0;
        for (double v : y) meanY += v;
        meanY /= n;
        double llNull = nullNegBinLogLikelihood(y, n, meanY, alpha);

        RegressionResult r = assemble(depVar, prep, beta, cov, fit.logLikelihood, llNull,
                prep.k, fit.iterations, robust, "Negative binomial regression", "nbreg");
        r.putExtraStat("alpha", alpha);
        r.putExtraStat("lnalpha", lnAlpha);
        r.putExtraStat("se_lnalpha", seLnAlpha);
        r.putExtraStat("alpha_ci_low", Math.exp(lnAlpha - 1.959963984540054 * seLnAlpha));
        r.putExtraStat("alpha_ci_high", Math.exp(lnAlpha + 1.959963984540054 * seLnAlpha));

        // LR test against Poisson: alpha >= 0 makes it a one-sided test.
        double llPoisson = poissonStart.logLikelihood;
        double lrAlpha = Math.max(0.0, 2.0 * (fit.logLikelihood - llPoisson));
        r.putExtraStat("lr_alpha", lrAlpha);
        r.putExtraStat("lr_alpha_p", JavaStatEngine.chiSquarePVal(lrAlpha, 1) / 2.0);

        return buildFit(prep, fit, r, off);
    }

    private static double nullNegBinLogLikelihood(double[] y, int n, double mu, double alpha) {
        double theta = 1.0 / alpha;
        double ll = 0.0;
        for (int i = 0; i < n; i++) {
            ll += JavaStatEngine.logGamma(y[i] + theta) - JavaStatEngine.logGamma(theta)
                    - JavaStatEngine.logGamma(y[i] + 1.0)
                    + theta * Math.log(theta / (theta + mu))
                    + y[i] * Math.log(mu / (theta + mu));
        }
        return ll;
    }

    // =====================================================================
    // Tobit
    // =====================================================================

    /**
     * Censored (tobit) regression.
     *
     * <p>Observations at the censoring limits contribute a tail probability rather than a
     * density, which is what distinguishes tobit from running OLS on censored data:
     * <pre>
     *   uncensored:      ln phi((y - xb)/s) - ln s
     *   left-censored:   ln Phi((L - xb)/s)
     *   right-censored:  ln Phi((xb - U)/s)
     * </pre>
     *
     * @param lower lower censoring limit, or {@code NaN} for none
     * @param upper upper censoring limit, or {@code NaN} for none
     */
    public static Fit tobit(DataFrame df, String depVar, List<String> terms,
                            double lower, double upper, boolean robust) {
        if (Double.isNaN(lower) && Double.isNaN(upper)) {
            throw new IllegalArgumentException("at least one of ll() or ul() is required\nr(198);");
        }
        Prepared prep = prepare(df, depVar, terms, null);

        final double[][] z = prep.z;
        final double[] y = prep.y;
        final int n = prep.n;
        final int p = prep.p;
        final int total = p + 1;
        final double lo = lower;
        final double hi = upper;

        int leftCensored = 0;
        int rightCensored = 0;
        for (double v : y) {
            if (!Double.isNaN(lo) && v <= lo + 1e-12) leftCensored++;
            else if (!Double.isNaN(hi) && v >= hi - 1e-12) rightCensored++;
        }
        int uncensored = n - leftCensored - rightCensored;
        if (uncensored <= p) {
            throw new IllegalArgumentException(
                    "too few uncensored observations to fit the model\nr(2001);");
        }

        GeneralMle.Objective objective = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] params) {
                double sigma = Math.exp(clamp(params[p]));
                if (sigma <= 0) return Double.NEGATIVE_INFINITY;
                double ll = 0.0;
                for (int i = 0; i < n; i++) {
                    double xb = index(z, params, i, p);
                    if (!Double.isNaN(lo) && y[i] <= lo + 1e-12) {
                        ll += Math.log(Math.max(1e-300, LinAlg.normalCdf((lo - xb) / sigma)));
                    } else if (!Double.isNaN(hi) && y[i] >= hi - 1e-12) {
                        ll += Math.log(Math.max(1e-300, LinAlg.normalCdf((xb - hi) / sigma)));
                    } else {
                        double e = (y[i] - xb) / sigma;
                        ll += -0.5 * Math.log(2.0 * Math.PI) - Math.log(sigma) - 0.5 * e * e;
                    }
                }
                return ll;
            }

            @Override
            public double[] gradient(double[] params) {
                double sigma = Math.exp(clamp(params[p]));
                double[] g = new double[total];
                double dSigma = 0.0;
                for (int i = 0; i < n; i++) {
                    double xb = index(z, params, i, p);
                    if (!Double.isNaN(lo) && y[i] <= lo + 1e-12) {
                        double a = (lo - xb) / sigma;
                        double ratio = hazard(a);
                        for (int j = 0; j < p; j++) g[j] += -ratio / sigma * z[j][i];
                        dSigma += -ratio * a / sigma;
                    } else if (!Double.isNaN(hi) && y[i] >= hi - 1e-12) {
                        double a = (xb - hi) / sigma;
                        double ratio = hazard(a);
                        for (int j = 0; j < p; j++) g[j] += ratio / sigma * z[j][i];
                        dSigma += -ratio * a / sigma;
                    } else {
                        double e = (y[i] - xb) / sigma;
                        for (int j = 0; j < p; j++) g[j] += e / sigma * z[j][i];
                        dSigma += (e * e - 1.0) / sigma;
                    }
                }
                g[p] = sigma * dSigma;
                return g;
            }
        };

        // OLS on the observed data is a consistent-enough starting point.
        double[][] cols = new double[prep.k][];
        System.arraycopy(z, 0, cols, 0, prep.k);
        RegressionResult ols = OlsCore.fit(depVar, prep.design.getColumnNames(), cols, y,
                new OlsCore.Options().addConstant(true));
        double[] start = new double[total];
        System.arraycopy(ols.getCoefficients(), 0, start, 0, p);
        start[p] = Math.log(Math.max(ols.getRootMse(), 1e-6));

        GeneralMle.Result fit = GeneralMle.maximize(objective, start);

        double[] beta = Arrays.copyOf(fit.params, p);
        double[][] cov = new double[p][p];
        for (int i = 0; i < p; i++) {
            System.arraycopy(fit.covariance[i], 0, cov[i], 0, p);
        }

        double sigma = Math.exp(fit.params[p]);
        double seLnSigma = (fit.covariance[p][p] > 0) ? Math.sqrt(fit.covariance[p][p]) : 0.0;

        // Intercept-only tobit, for the model chi-square.
        double llNull = nullTobitLogLikelihood(y, n, lo, hi);

        RegressionResult r = assemble(depVar, prep, beta, cov, fit.logLikelihood, llNull,
                prep.k, fit.iterations, robust, "Tobit regression", "tobit");
        r.putExtraStat("sigma", sigma);
        r.putExtraStat("se_sigma", sigma * seLnSigma);
        r.putExtraStat("n_left", leftCensored);
        r.putExtraStat("n_right", rightCensored);
        r.putExtraStat("n_uncensored", uncensored);
        if (!Double.isNaN(lo)) r.putExtraStat("llopt", lo);
        if (!Double.isNaN(hi)) r.putExtraStat("ulopt", hi);

        return buildFit(prep, fit, r, prep.offset);
    }

    /** Inverse Mills ratio {@code phi(a)/Phi(a)}, guarded in the far left tail. */
    private static double hazard(double a) {
        double cdf = LinAlg.normalCdf(a);
        if (cdf < 1e-300) {
            // For very negative a the ratio approaches -a, which keeps the gradient finite.
            return -a;
        }
        return LinAlg.normalPdf(a) / cdf;
    }

    private static double nullTobitLogLikelihood(double[] y, int n, double lo, double hi) {
        List<Double> uncensored = new ArrayList<>();
        for (double v : y) {
            boolean left = !Double.isNaN(lo) && v <= lo + 1e-12;
            boolean right = !Double.isNaN(hi) && v >= hi - 1e-12;
            if (!left && !right) uncensored.add(v);
        }
        if (uncensored.size() < 2) return Double.NaN;
        double mean = 0.0;
        for (double v : uncensored) mean += v;
        mean /= uncensored.size();
        double ss = 0.0;
        for (double v : uncensored) ss += (v - mean) * (v - mean);
        double sigma = Math.sqrt(ss / uncensored.size());
        if (sigma <= 0) return Double.NaN;

        double ll = 0.0;
        for (double v : y) {
            if (!Double.isNaN(lo) && v <= lo + 1e-12) {
                ll += Math.log(Math.max(1e-300, LinAlg.normalCdf((lo - mean) / sigma)));
            } else if (!Double.isNaN(hi) && v >= hi - 1e-12) {
                ll += Math.log(Math.max(1e-300, LinAlg.normalCdf((mean - hi) / sigma)));
            } else {
                double e = (v - mean) / sigma;
                ll += -0.5 * Math.log(2.0 * Math.PI) - Math.log(sigma) - 0.5 * e * e;
            }
        }
        return ll;
    }

    // =====================================================================
    // Shared plumbing
    // =====================================================================

    /** The design matrix, outcome and offset, with the intercept as the final column. */
    private static class Prepared {
        DesignMatrix design;
        double[][] z;
        double[] y;
        double[] offset;
        int n;
        int k;
        int p;
    }

    private static Prepared prepare(DataFrame df, String depVar, List<String> terms, double[] exposure) {
        DesignMatrix dm = DesignMatrix.build(df, terms, depVar);
        int n = dm.getRowCount();
        int k = dm.getColumnCount();
        int p = k + 1;
        if (n <= p) {
            throw new IllegalArgumentException("insufficient observations (" + n + " obs, "
                    + p + " parameters)\nr(2001);");
        }

        double[] rawY = dm.extractY(df, depVar);
        for (double v : rawY) {
            if (StatMissingValue.isMissing(v)) {
                throw new IllegalStateException("missing outcome survived listwise deletion");
            }
        }

        double[][] xCols = dm.getColumns().toArray(new double[0][]);
        double[][] z = new double[p][];
        System.arraycopy(xCols, 0, z, 0, k);
        double[] ones = new double[n];
        Arrays.fill(ones, 1.0);
        z[k] = ones;

        double[] offset = new double[n];
        if (exposure != null) {
            int[] rows = dm.getRowIndices();
            for (int i = 0; i < n; i++) {
                double e = exposure[rows[i]];
                if (Double.isNaN(e) || e <= 0) {
                    throw new IllegalArgumentException("exposure must be positive\nr(459);");
                }
                offset[i] = Math.log(e);
            }
        }

        Prepared prep = new Prepared();
        prep.design = dm;
        prep.z = z;
        prep.y = rawY;
        prep.offset = offset;
        prep.n = n;
        prep.k = k;
        prep.p = p;
        return prep;
    }

    private static RegressionResult assemble(String depVar, Prepared prep, double[] beta,
                                             double[][] cov, double ll, double llNull, int k,
                                             int iterations, boolean robust,
                                             String title, String kind) {
        int p = beta.length;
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

        double lrChi2 = Double.isNaN(llNull) ? 0.0 : 2.0 * (ll - llNull);
        double lrP = JavaStatEngine.chiSquarePVal(lrChi2, k);
        double pseudoR2 = (!Double.isNaN(llNull) && llNull != 0.0) ? (1.0 - ll / llNull) : 0.0;

        RegressionResult r = new RegressionResult(
                depVar, prep.design.getColumnNames(), prep.n, k,
                beta, se, zStats, pVals, ciLow, ciHigh, cov,
                0.0, 0.0, 0.0,
                k, prep.n - p, prep.n - 1,
                0.0, 0.0,
                lrChi2, lrP,
                pseudoR2, pseudoR2, 0.0,
                robust);
        r.setModelTitle(title);
        r.setEstimatorKind(kind);
        r.setUseNormalInference(true);
        r.setHasConstant(true);
        r.setLayout(prep.design.getLayout());
        r.putExtraStat("ll", ll);
        r.putExtraStat("ll_0", llNull);
        r.putExtraStat("chi2", lrChi2);
        r.putExtraStat("chi2_df", k);
        r.putExtraStat("chi2_p", lrP);
        r.putExtraStat("r2_p", pseudoR2);
        r.putExtraStat("iterations", iterations);
        return r;
    }

    private static Fit buildFit(Prepared prep, GeneralMle.Result fit, RegressionResult r, double[] offset) {
        double[] eta = new double[prep.n];
        for (int i = 0; i < prep.n; i++) {
            eta[i] = index(prep.z, fit.params, i, prep.p) + ((offset != null) ? offset[i] : 0.0);
        }
        Fit out = new Fit();
        out.result = r;
        out.design = prep.design;
        out.eta = eta;
        out.x = prep.z;
        out.y = prep.y;
        out.logLikelihood = fit.logLikelihood;
        out.iterations = fit.iterations;
        return out;
    }

    /** Huber/White sandwich from per-observation scores. */
    static double[][] sandwich(double[][] bread, double[][] scores, int n, int p) {
        double[][] meat = new double[p][p];
        for (int i = 0; i < n; i++) {
            for (int j1 = 0; j1 < p; j1++) {
                double s1 = scores[i][j1];
                if (s1 == 0.0) continue;
                for (int j2 = j1; j2 < p; j2++) {
                    meat[j1][j2] += s1 * scores[i][j2];
                }
            }
        }
        for (int j1 = 0; j1 < p; j1++) {
            for (int j2 = 0; j2 < j1; j2++) meat[j1][j2] = meat[j2][j1];
        }
        double[][] cov = LinAlg.multiply(LinAlg.multiply(bread, meat), bread);
        double scale = (double) n / Math.max(1.0, n - p);
        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) cov[i][j] *= scale;
        }
        return cov;
    }

    static double index(double[][] z, double[] beta, int row, int p) {
        double e = 0.0;
        for (int j = 0; j < p; j++) e += beta[j] * z[j][row];
        return e;
    }

    /** Keeps a log-scale parameter inside the range where {@code exp} is finite. */
    private static double clamp(double v) {
        if (v > 30) return 30;
        if (v < -30) return -30;
        return v;
    }
}
