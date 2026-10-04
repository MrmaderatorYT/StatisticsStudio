package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Multi-outcome choice models: {@code ologit}, {@code oprobit} and {@code mlogit}.
 *
 * <p>Both families report more parameters than they have regressors, and the coefficient
 * table has to show that structure or it is unreadable:
 *
 * <ul>
 *   <li>an <b>ordered</b> model has one coefficient vector and {@code J-1} cutpoints, and
 *       carries no intercept — the cutpoints absorb it, which is why an ordered model
 *       with a constant would be unidentified;</li>
 *   <li>a <b>multinomial</b> model has one coefficient vector per outcome except the
 *       base, each with its own intercept.</li>
 * </ul>
 *
 * <p>The layout returned in the {@link RegressionResult} encodes those blocks, so the
 * shared formatter prints equation headings without knowing anything about these models.
 */
public final class ChoiceModels {

    private ChoiceModels() {
    }

    /** Link of an ordered model. */
    public enum OrderedLink {
        LOGIT("Ordered logistic regression", "ologit"),
        PROBIT("Ordered probit regression", "oprobit");

        private final String title;
        private final String kind;

        OrderedLink(String title, String kind) {
            this.title = title;
            this.kind = kind;
        }

        double cdf(double v) {
            if (this == LOGIT) {
                if (v >= 0) {
                    double e = Math.exp(-v);
                    return 1.0 / (1.0 + e);
                }
                double e = Math.exp(v);
                return e / (1.0 + e);
            }
            return LinAlg.normalCdf(v);
        }

        double pdf(double v) {
            if (this == LOGIT) {
                double p = cdf(v);
                return p * (1.0 - p);
            }
            return LinAlg.normalPdf(v);
        }
    }

    /** A fitted ordered or multinomial model. */
    public static class Fit {
        public RegressionResult result;
        public DesignMatrix design;
        public double[] outcomes;
        /** Cutpoints of an ordered model, ascending; null for a multinomial one. */
        public double[] cutpoints;
        /** Index into {@link #outcomes} of a multinomial model's base outcome. */
        public int baseOutcomeIndex = -1;
        public double logLikelihood;
        public int iterations;
    }

    // =====================================================================
    // Ordered logit / probit
    // =====================================================================

    /**
     * Fits an ordered choice model.
     *
     * <pre>
     *   P(y = j) = F(kappa_j - x'b) - F(kappa_{j-1} - x'b)
     * </pre>
     *
     * with {@code kappa_0 = -inf} and {@code kappa_J = +inf}. The cutpoints are estimated
     * as a first value plus positive increments, so they cannot cross during the ascent —
     * an unconstrained parameterisation lets the optimiser produce negative cell
     * probabilities and stall.
     */
    public static Fit ordered(DataFrame df, String depVar, List<String> terms,
                              OrderedLink link, boolean robust) {
        DesignMatrix dm = DesignMatrix.build(df, terms, depVar);
        int n = dm.getRowCount();
        final int k = dm.getColumnCount();
        if (k == 0) {
            throw new IllegalArgumentException("at least one regressor is required\nr(102);");
        }

        double[] rawY = dm.extractY(df, depVar);
        TreeSet<Double> levelSet = new TreeSet<>();
        for (double v : rawY) {
            if (StatMissingValue.isMissing(v)) {
                throw new IllegalStateException("missing outcome survived listwise deletion");
            }
            levelSet.add(v);
        }
        final int j = levelSet.size();
        if (j < 2) {
            throw new IllegalArgumentException("outcome does not vary\nr(2000);");
        }
        if (j > 20) {
            throw new IllegalArgumentException(depVar + " takes on " + j
                    + " values; an ordered model needs a small number of ordered outcomes\nr(134);");
        }
        List<Double> levels = new ArrayList<>(levelSet);

        final int[] yIndex = new int[n];
        for (int i = 0; i < n; i++) {
            yIndex[i] = levels.indexOf(rawY[i]);
        }

        final double[][] x = dm.getColumns().toArray(new double[0][]);
        final int cuts = j - 1;
        final int total = k + cuts;
        final OrderedLink f = link;
        final int nObs = n;

        GeneralMle.Objective objective = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] params) {
                double[] kappa = cutpoints(params, k, cuts);
                double ll = 0.0;
                for (int i = 0; i < nObs; i++) {
                    double xb = 0.0;
                    for (int c = 0; c < k; c++) xb += params[c] * x[c][i];
                    double prob = cellProbability(f, kappa, yIndex[i], xb, cuts);
                    if (prob <= 0) return Double.NEGATIVE_INFINITY;
                    ll += Math.log(prob);
                }
                return ll;
            }

            @Override
            public double[] gradient(double[] params) {
                double[] kappa = cutpoints(params, k, cuts);
                double[] g = new double[total];
                // Gradients are taken with respect to the cutpoints themselves and then
                // mapped onto the increment parameterisation by the chain rule.
                double[] dKappa = new double[cuts];

                for (int i = 0; i < nObs; i++) {
                    double xb = 0.0;
                    for (int c = 0; c < k; c++) xb += params[c] * x[c][i];
                    int outcome = yIndex[i];
                    double prob = Math.max(1e-300, cellProbability(f, kappa, outcome, xb, cuts));

                    double fUpper = (outcome < cuts) ? f.pdf(kappa[outcome] - xb) : 0.0;
                    double fLower = (outcome > 0) ? f.pdf(kappa[outcome - 1] - xb) : 0.0;

                    double dxb = (fLower - fUpper) / prob;
                    for (int c = 0; c < k; c++) g[c] += dxb * x[c][i];

                    if (outcome < cuts) dKappa[outcome] += fUpper / prob;
                    if (outcome > 0) dKappa[outcome - 1] -= fLower / prob;
                }

                // kappa_0 = p_0 and kappa_m = kappa_{m-1} + exp(p_m), so p_m influences
                // every later cutpoint.
                g[k] = 0.0;
                for (int m = 0; m < cuts; m++) g[k] += dKappa[m];
                for (int m = 1; m < cuts; m++) {
                    double increment = Math.exp(clamp(params[k + m]));
                    double acc = 0.0;
                    for (int later = m; later < cuts; later++) acc += dKappa[later];
                    g[k + m] = acc * increment;
                }
                return g;
            }
        };

        // Start from the empirical cumulative shares, which is where an intercept-only
        // ordered model would land.
        double[] start = new double[total];
        int[] counts = new int[j];
        for (int idx : yIndex) counts[idx]++;
        double cumulative = 0.0;
        double previous = Double.NaN;
        for (int m = 0; m < cuts; m++) {
            cumulative += counts[m] / (double) n;
            double share = Math.min(0.999, Math.max(0.001, cumulative));
            double value = (link == OrderedLink.LOGIT)
                    ? Math.log(share / (1.0 - share))
                    : LinAlg.normalInverseCdf(share);
            if (m == 0) {
                start[k] = value;
            } else {
                start[k + m] = Math.log(Math.max(1e-3, value - previous));
            }
            previous = value;
        }

        GeneralMle.Result fit = GeneralMle.maximize(objective, start);
        double[] kappa = cutpoints(fit.params, k, cuts);

        // Report the cutpoints themselves, so the delta method has to move the covariance
        // matrix from the increment parameterisation onto the cutpoint scale.
        double[][] jacobian = new double[total][total];
        for (int c = 0; c < k; c++) jacobian[c][c] = 1.0;
        for (int m = 0; m < cuts; m++) {
            jacobian[k + m][k] = 1.0;
            for (int q = 1; q <= m; q++) {
                jacobian[k + m][k + q] = Math.exp(clamp(fit.params[k + q]));
            }
        }
        double[][] cov = LinAlg.multiply(LinAlg.multiply(jacobian, fit.covariance), transpose(jacobian));

        double[] reported = new double[total];
        System.arraycopy(fit.params, 0, reported, 0, k);
        System.arraycopy(kappa, 0, reported, k, cuts);

        double llNull = orderedNullLogLikelihood(counts, n);

        List<String> names = new ArrayList<>(dm.getColumnNames());
        List<DesignMatrix.CoefRow> layout = new ArrayList<>(dm.getLayout());
        layout.add(DesignMatrix.CoefRow.header("/"));
        for (int m = 0; m < cuts; m++) {
            names.add("cut" + (m + 1));
            layout.add(DesignMatrix.CoefRow.coefficient("cut" + (m + 1), k + m));
        }

        RegressionResult r = assembleMulti(depVar, names, layout, n, k, reported, cov,
                fit.logLikelihood, llNull, fit.iterations, robust, link.title, link.kind);
        r.putExtraStat("k_cat", j);

        Fit out = new Fit();
        out.result = r;
        out.design = dm;
        out.cutpoints = kappa;
        out.outcomes = new double[j];
        for (int m = 0; m < j; m++) out.outcomes[m] = levels.get(m);
        out.logLikelihood = fit.logLikelihood;
        out.iterations = fit.iterations;
        return out;
    }

    /** Turns the increment parameterisation into ascending cutpoints. */
    private static double[] cutpoints(double[] params, int k, int cuts) {
        double[] kappa = new double[cuts];
        kappa[0] = params[k];
        for (int m = 1; m < cuts; m++) {
            kappa[m] = kappa[m - 1] + Math.exp(clamp(params[k + m]));
        }
        return kappa;
    }

    private static double cellProbability(OrderedLink f, double[] kappa, int outcome,
                                          double xb, int cuts) {
        double upper = (outcome < cuts) ? f.cdf(kappa[outcome] - xb) : 1.0;
        double lower = (outcome > 0) ? f.cdf(kappa[outcome - 1] - xb) : 0.0;
        return upper - lower;
    }

    private static double orderedNullLogLikelihood(int[] counts, int n) {
        double ll = 0.0;
        for (int c : counts) {
            if (c > 0) ll += c * Math.log(c / (double) n);
        }
        return ll;
    }

    // =====================================================================
    // Multinomial logit
    // =====================================================================

    /**
     * Multinomial logit.
     *
     * <pre>
     *   P(y = m) = exp(x'b_m) / sum_l exp(x'b_l),   b_base = 0
     * </pre>
     *
     * <p>The base outcome's coefficients are fixed at zero for identification; Stata
     * defaults to the most frequent outcome, and so does this.
     *
     * @param baseOutcome the value to use as the base, or {@code NaN} for the modal outcome
     */
    public static Fit multinomial(DataFrame df, String depVar, List<String> terms,
                                  double baseOutcome, boolean robust) {
        DesignMatrix dm = DesignMatrix.build(df, terms, depVar);
        int n = dm.getRowCount();
        final int k = dm.getColumnCount();
        final int p = k + 1;

        double[] rawY = dm.extractY(df, depVar);
        TreeSet<Double> levelSet = new TreeSet<>();
        for (double v : rawY) {
            if (StatMissingValue.isMissing(v)) {
                throw new IllegalStateException("missing outcome survived listwise deletion");
            }
            levelSet.add(v);
        }
        final int j = levelSet.size();
        if (j < 2) {
            throw new IllegalArgumentException("outcome does not vary\nr(2000);");
        }
        if (j > 30) {
            throw new IllegalArgumentException(depVar + " takes on " + j + " values\nr(134);");
        }
        List<Double> levels = new ArrayList<>(levelSet);

        int[] counts = new int[j];
        int[] yIndexTmp = new int[n];
        for (int i = 0; i < n; i++) {
            yIndexTmp[i] = levels.indexOf(rawY[i]);
            counts[yIndexTmp[i]]++;
        }

        int base = 0;
        if (!Double.isNaN(baseOutcome)) {
            base = levels.indexOf(baseOutcome);
            if (base < 0) {
                throw new IllegalArgumentException("outcome " + baseOutcome
                        + " does not occur in " + depVar + "\nr(198);");
            }
        } else {
            for (int m = 1; m < j; m++) {
                if (counts[m] > counts[base]) base = m;
            }
        }

        final int[] yIndex = yIndexTmp;
        final int baseIndex = base;
        final int equations = j - 1;
        final int total = equations * p;
        final int nObs = n;

        final double[][] z = new double[p][];
        double[][] xCols = dm.getColumns().toArray(new double[0][]);
        System.arraycopy(xCols, 0, z, 0, k);
        double[] ones = new double[n];
        Arrays.fill(ones, 1.0);
        z[k] = ones;

        // Equation e corresponds to outcome eqOutcome[e]; the base is skipped.
        final int[] eqOutcome = new int[equations];
        int cursor = 0;
        for (int m = 0; m < j; m++) {
            if (m != baseIndex) eqOutcome[cursor++] = m;
        }

        GeneralMle.Objective objective = new GeneralMle.Objective() {
            @Override
            public double logLikelihood(double[] params) {
                double ll = 0.0;
                double[] eta = new double[equations];
                for (int i = 0; i < nObs; i++) {
                    double maxEta = 0.0;
                    for (int e = 0; e < equations; e++) {
                        double v = 0.0;
                        for (int c = 0; c < p; c++) v += params[e * p + c] * z[c][i];
                        eta[e] = v;
                        maxEta = Math.max(maxEta, v);
                    }
                    // Subtracting the maximum before exponentiating keeps the sum finite
                    // when one linear index runs large.
                    double denom = Math.exp(-maxEta);
                    for (int e = 0; e < equations; e++) denom += Math.exp(eta[e] - maxEta);
                    double logDenom = maxEta + Math.log(denom);

                    double own = 0.0;
                    for (int e = 0; e < equations; e++) {
                        if (eqOutcome[e] == yIndex[i]) {
                            own = eta[e];
                            break;
                        }
                    }
                    ll += own - logDenom;
                }
                return ll;
            }

            @Override
            public double[] gradient(double[] params) {
                double[] g = new double[total];
                double[] eta = new double[equations];
                double[] prob = new double[equations];
                for (int i = 0; i < nObs; i++) {
                    double maxEta = 0.0;
                    for (int e = 0; e < equations; e++) {
                        double v = 0.0;
                        for (int c = 0; c < p; c++) v += params[e * p + c] * z[c][i];
                        eta[e] = v;
                        maxEta = Math.max(maxEta, v);
                    }
                    double denom = Math.exp(-maxEta);
                    for (int e = 0; e < equations; e++) denom += Math.exp(eta[e] - maxEta);
                    for (int e = 0; e < equations; e++) {
                        prob[e] = Math.exp(eta[e] - maxEta) / denom;
                    }

                    for (int e = 0; e < equations; e++) {
                        double indicator = (eqOutcome[e] == yIndex[i]) ? 1.0 : 0.0;
                        double resid = indicator - prob[e];
                        for (int c = 0; c < p; c++) {
                            g[e * p + c] += resid * z[c][i];
                        }
                    }
                }
                return g;
            }
        };

        double[] start = new double[total];
        for (int e = 0; e < equations; e++) {
            double share = Math.max(1e-6, counts[eqOutcome[e]] / (double) n);
            double baseShare = Math.max(1e-6, counts[baseIndex] / (double) n);
            start[e * p + k] = Math.log(share / baseShare);
        }

        GeneralMle.Result fit = GeneralMle.maximize(objective, start);
        double llNull = 0.0;
        for (int c : counts) {
            if (c > 0) llNull += c * Math.log(c / (double) n);
        }

        List<String> names = new ArrayList<>();
        List<DesignMatrix.CoefRow> layout = new ArrayList<>();
        List<String> baseNames = dm.getColumnNames();
        for (int e = 0; e < equations; e++) {
            String outcomeLabel = labelFor(df, depVar, levels.get(eqOutcome[e]));
            layout.add(DesignMatrix.CoefRow.header(outcomeLabel));
            for (int c = 0; c < k; c++) {
                names.add(outcomeLabel + ":" + baseNames.get(c));
                layout.add(DesignMatrix.CoefRow.coefficient(baseNames.get(c), e * p + c));
            }
            names.add(outcomeLabel + ":_cons");
            layout.add(DesignMatrix.CoefRow.coefficient("_cons", e * p + k));
        }

        RegressionResult r = assembleMulti(depVar, names, layout, n, equations * k,
                fit.params, fit.covariance, fit.logLikelihood, llNull, fit.iterations, robust,
                "Multinomial logistic regression", "mlogit");
        r.putExtraStat("k_out", j);
        r.putExtraLabel("baseout", labelFor(df, depVar, levels.get(baseIndex)));

        Fit out = new Fit();
        out.result = r;
        out.design = dm;
        out.baseOutcomeIndex = baseIndex;
        out.outcomes = new double[j];
        for (int m = 0; m < j; m++) out.outcomes[m] = levels.get(m);
        out.logLikelihood = fit.logLikelihood;
        out.iterations = fit.iterations;
        return out;
    }

    /** Prefers the value label for an outcome, falling back to the number. */
    private static String labelFor(DataFrame df, String depVar, double value) {
        Series s = df.getColumn(depVar);
        if (s != null) {
            String label = s.getMeta().getLabelForValue(value);
            if (label != null && !label.isEmpty()) return label;
        }
        if (Math.abs(value - Math.rint(value)) < 1e-9) {
            return String.valueOf((long) Math.rint(value));
        }
        return String.format(Locale.US, "%g", value);
    }

    // =====================================================================
    // Shared assembly
    // =====================================================================

    /**
     * Builds the reported result for a model whose parameter vector is longer than its
     * regressor list. {@code hasConstant} is false because these models place their
     * intercepts (or cutpoints) inside the layout, where the block structure lives.
     */
    private static RegressionResult assembleMulti(String depVar, List<String> names,
                                                  List<DesignMatrix.CoefRow> layout,
                                                  int n, int dfModel, double[] beta,
                                                  double[][] cov, double ll, double llNull,
                                                  int iterations, boolean robust,
                                                  String title, String kind) {
        int p = beta.length;
        double crit = LinAlg.normalInverseCdf(0.975);
        double[] se = new double[p];
        double[] zStats = new double[p];
        double[] pVals = new double[p];
        double[] ciLow = new double[p];
        double[] ciHigh = new double[p];
        for (int i = 0; i < p; i++) {
            double varB = cov[i][i];
            se[i] = (varB > 0.0) ? Math.sqrt(varB) : 0.0;
            zStats[i] = (se[i] > 1e-14) ? (beta[i] / se[i]) : 0.0;
            pVals[i] = LinAlg.normalTwoSidedPval(zStats[i]);
            ciLow[i] = beta[i] - crit * se[i];
            ciHigh[i] = beta[i] + crit * se[i];
        }

        double lrChi2 = 2.0 * (ll - llNull);
        double lrP = JavaStatEngine.chiSquarePVal(lrChi2, dfModel);
        double pseudoR2 = (llNull != 0.0) ? (1.0 - ll / llNull) : 0.0;

        RegressionResult r = new RegressionResult(
                depVar, names, n, dfModel,
                beta, se, zStats, pVals, ciLow, ciHigh, cov,
                0.0, 0.0, 0.0,
                dfModel, n - p, n - 1,
                0.0, 0.0,
                lrChi2, lrP,
                pseudoR2, pseudoR2, 0.0,
                robust);
        r.setModelTitle(title);
        r.setEstimatorKind(kind);
        r.setUseNormalInference(true);
        r.setHasConstant(false);
        r.setLayout(layout);
        r.putExtraStat("ll", ll);
        r.putExtraStat("ll_0", llNull);
        r.putExtraStat("chi2", lrChi2);
        r.putExtraStat("chi2_df", dfModel);
        r.putExtraStat("chi2_p", lrP);
        r.putExtraStat("r2_p", pseudoR2);
        r.putExtraStat("iterations", iterations);
        return r;
    }

    private static double[][] transpose(double[][] a) {
        double[][] out = new double[a[0].length][a.length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[0].length; j++) out[j][i] = a[i][j];
        }
        return out;
    }

    private static double clamp(double v) {
        if (v > 30) return 30;
        if (v < -30) return -30;
        return v;
    }
}
