package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Panel-data estimators: the within (fixed-effects) estimator, the Swamy-Arora
 * feasible GLS random-effects estimator, the between estimator that supplies the
 * random-effects variance components, and the Hausman specification test.
 *
 * <p>All three estimators reuse {@link OlsCore}; the panel structure only decides how
 * the data are transformed before the least-squares step, which is exactly how Stata
 * organises {@code xtreg}.
 */
public final class PanelEstimator {

    /** Everything an estimator needs after listwise deletion and panel grouping. */
    private static class Prepared {
        DesignMatrix dm;
        PanelSettings.Structure st;
        double[] y;
        double[][] x;
        int n;
        int k;
        /** Group means of y, indexed by group. */
        double[] yBar;
        /** Group means of each regressor: {@code xBar[j][group]}. */
        double[][] xBar;
        double yGrand;
        double[] xGrand;
    }

    private PanelEstimator() {
    }

    private static Prepared prepare(DataFrame df, String depVar, List<String> terms, PanelSettings ps) {
        // Only the panel identifier joins the listwise-deletion set. The time variable
        // is used for the balance report alone, so a missing time value must not drop
        // an otherwise complete observation from estimation.
        List<String> extra = new ArrayList<>();
        extra.add(ps.getPanelVar());

        DesignMatrix dm = DesignMatrix.build(df, terms, depVar, extra, null);
        if (dm.getColumnCount() == 0) {
            throw new IllegalArgumentException("no regressors specified\nr(102);");
        }

        Prepared p = new Prepared();
        p.dm = dm;
        p.st = ps.buildStructure(df, dm.getRowIndices());
        p.y = dm.extractY(df, depVar);
        p.x = dm.getColumns().toArray(new double[0][]);
        p.n = p.y.length;
        p.k = p.x.length;

        if (p.st.nObs != p.n) {
            throw new IllegalStateException("panel structure does not line up with the estimation sample");
        }
        if (p.st.nGroups < 2) {
            throw new IllegalArgumentException("panel variable " + ps.getPanelVar()
                    + " has fewer than 2 groups in the estimation sample\nr(2000);");
        }

        int g = p.st.nGroups;
        p.yBar = new double[g];
        p.xBar = new double[p.k][g];
        double[] counts = new double[g];

        for (int i = 0; i < p.n; i++) {
            int gi = p.st.groupOfRow[i];
            counts[gi] += 1.0;
            p.yBar[gi] += p.y[i];
            for (int j = 0; j < p.k; j++) {
                p.xBar[j][gi] += p.x[j][i];
            }
        }
        for (int gi = 0; gi < g; gi++) {
            if (counts[gi] > 0) {
                p.yBar[gi] /= counts[gi];
                for (int j = 0; j < p.k; j++) {
                    p.xBar[j][gi] /= counts[gi];
                }
            }
        }

        p.yGrand = 0.0;
        p.xGrand = new double[p.k];
        for (int i = 0; i < p.n; i++) {
            p.yGrand += p.y[i];
            for (int j = 0; j < p.k; j++) {
                p.xGrand[j] += p.x[j][i];
            }
        }
        p.yGrand /= p.n;
        for (int j = 0; j < p.k; j++) {
            p.xGrand[j] /= p.n;
        }

        return p;
    }

    /**
     * Within (fixed-effects) estimator, {@code xtreg depvar indepvars, fe}.
     *
     * <p>Each variable is replaced by its deviation from the panel mean, with the grand
     * mean added back so that the intercept Stata reports, {@code ybar - xbar'b}, comes
     * straight out of the least-squares step instead of being patched in afterwards.
     * Slopes are unaffected by that shift.
     *
     * <p>Residual degrees of freedom are {@code N - K - G}: the {@code G} absorbed panel
     * effects are charged through {@code extraDfLost}.
     */
    public static RegressionResult fixedEffects(DataFrame df, String depVar, List<String> terms,
                                                PanelSettings ps, boolean robust, boolean clusterByPanel) {
        Prepared p = prepare(df, depVar, terms, ps);
        int g = p.st.nGroups;

        double[] yw = new double[p.n];
        double[][] xw = new double[p.k][p.n];
        withinTransform(p, yw, xw);

        OlsCore.Options opts = new OlsCore.Options()
                .addConstant(true)
                .robust(robust)
                .extraDfLost(g - 1);
        if (clusterByPanel) {
            opts.cluster(p.st.groupOfRow.clone());
        }

        RegressionResult r = OlsCore.fit(depVar, p.dm.getColumnNames(), xw, yw, opts);
        r.setLayout(p.dm.getLayout());
        r.setModelTitle("Fixed-effects (within) regression");
        r.setEstimatorKind("fe");

        double[] beta = r.getCoefficients();
        double cons = beta[p.k];
        double sigmaE = r.getRootMse();

        // Estimated panel effects and the ANOVA variance component derived from them.
        // Var(u_hat_i) = sigma_u^2 + sigma_e^2 / T_i, so the weighted sum of squares is
        // deflated by (G - 1) * sigma_e^2 before being turned into sigma_u^2.
        double ssu = 0.0;
        for (int gi = 0; gi < g; gi++) {
            double u = p.yBar[gi] - cons;
            for (int j = 0; j < p.k; j++) {
                u -= beta[j] * p.xBar[j][gi];
            }
            ssu += p.st.groupSize(gi) * u * u;
        }
        double sigmaU2 = Math.max(0.0, (ssu - (g - 1) * sigmaE * sigmaE) / p.n);
        double sigmaU = Math.sqrt(sigmaU2);
        double rho = (sigmaU2 + sigmaE * sigmaE > 1e-300)
                ? sigmaU2 / (sigmaU2 + sigmaE * sigmaE) : 0.0;

        attachPanelStats(r, p, beta, cons, sigmaU, sigmaE, rho, ps);

        // F test that all u_i = 0: pooled OLS against the within model.
        try {
            RegressionResult pooled = OlsCore.fit(depVar, p.dm.getColumnNames(), p.x, p.y,
                    new OlsCore.Options().addConstant(true));
            double ssrPooled = pooled.getSsResidual();
            double ssrWithin = r.getSsResidual();
            int dfNum = g - 1;
            int dfDen = r.getDfResidual();
            if (dfNum > 0 && dfDen > 0 && ssrWithin > 1e-300) {
                double fU = ((ssrPooled - ssrWithin) / dfNum) / (ssrWithin / dfDen);
                r.putExtraStat("f_u", fU);
                r.putExtraStat("f_u_df1", dfNum);
                r.putExtraStat("f_u_df2", dfDen);
                r.putExtraStat("f_u_p", JavaStatEngine.fDistPval(fU, dfNum, dfDen));
            }
        } catch (RuntimeException ignored) {
            // A pooled fit can fail on collinearity that the within transformation removes;
            // the F test is supplementary, so the main results still stand.
        }

        return r;
    }

    /**
     * Between estimator: ordinary least squares on the {@code G} panel means.
     * Used on its own by {@code xtreg, be} and internally to obtain the between
     * variance component for the random-effects model.
     */
    public static RegressionResult between(DataFrame df, String depVar, List<String> terms,
                                           PanelSettings ps) {
        Prepared p = prepare(df, depVar, terms, ps);
        RegressionResult r = betweenFit(p, depVar);
        r.setLayout(p.dm.getLayout());
        r.setModelTitle("Between regression (regression on group means)");
        r.setEstimatorKind("be");
        r.putExtraStat("n_groups", p.st.nGroups);
        r.putExtraStat("t_min", p.st.tMin);
        r.putExtraStat("t_avg", p.st.tAvg);
        r.putExtraStat("t_max", p.st.tMax);
        r.putExtraLabel("panelvar", ps.getPanelVar());
        r.putExtraLabel("timevar", ps.hasTimeVar() ? ps.getTimeVar() : "");
        return r;
    }

    /**
     * Applies the within transformation to the dependent variable and every regressor.
     *
     * <p>Prefers the C++ kernel when it is loaded; the pure-Java path below computes the
     * identical values, so which one runs affects only the running time.
     */
    private static void withinTransform(Prepared p, double[] yOut, double[][] xOut) {
        int cols = p.k + 1;
        if (NativeAccelerator.isAvailable() && p.n > 0) {
            // Column-major buffer: the dependent variable first, then the regressors.
            double[] flat = new double[cols * p.n];
            System.arraycopy(p.y, 0, flat, 0, p.n);
            for (int j = 0; j < p.k; j++) {
                System.arraycopy(p.x[j], 0, flat, (j + 1) * p.n, p.n);
            }
            if (NativeAccelerator.withinTransform(flat, p.n, cols, p.st.groupOfRow, p.st.nGroups)) {
                System.arraycopy(flat, 0, yOut, 0, p.n);
                for (int j = 0; j < p.k; j++) {
                    System.arraycopy(flat, (j + 1) * p.n, xOut[j], 0, p.n);
                }
                return;
            }
        }

        for (int i = 0; i < p.n; i++) {
            int gi = p.st.groupOfRow[i];
            yOut[i] = p.y[i] - p.yBar[gi] + p.yGrand;
            for (int j = 0; j < p.k; j++) {
                xOut[j][i] = p.x[j][i] - p.xBar[j][gi] + p.xGrand[j];
            }
        }
    }

    private static RegressionResult betweenFit(Prepared p, String depVar) {
        int g = p.st.nGroups;
        double[][] xb = new double[p.k][g];
        for (int j = 0; j < p.k; j++) {
            System.arraycopy(p.xBar[j], 0, xb[j], 0, g);
        }
        return OlsCore.fit(depVar, p.dm.getColumnNames(), xb, p.yBar.clone(),
                new OlsCore.Options().addConstant(true));
    }

    /**
     * Swamy-Arora random-effects estimator, {@code xtreg depvar indepvars, re}.
     *
     * <p>The idiosyncratic variance comes from the within regression and the panel-level
     * variance from the between regression; each observation is then quasi-demeaned by
     * {@code theta_i = 1 - sqrt(sigma_e^2 / (T_i * sigma_u^2 + sigma_e^2))} before the
     * least-squares step. The intercept is carried as a real {@code 1 - theta_i} column
     * so that it is transformed alongside the regressors.
     */
    public static RegressionResult randomEffects(DataFrame df, String depVar, List<String> terms,
                                                 PanelSettings ps, boolean robust, boolean clusterByPanel) {
        Prepared p = prepare(df, depVar, terms, ps);
        int g = p.st.nGroups;

        // sigma_e from the within regression.
        double[] yw = new double[p.n];
        double[][] xw = new double[p.k][p.n];
        withinTransform(p, yw, xw);
        RegressionResult within = OlsCore.fit(depVar, p.dm.getColumnNames(), xw, yw,
                new OlsCore.Options().addConstant(true).extraDfLost(g - 1));
        double sigmaE2 = within.getMsResidual();

        // sigma_between from the between regression on the G group means.
        RegressionResult btw = betweenFit(p, depVar);
        int dfBetween = g - p.k - 1;
        double sigmaB2 = (dfBetween > 0) ? (btw.getSsResidual() / dfBetween) : 0.0;

        // Harmonic mean of the group sizes; equals T for a balanced panel.
        double invSum = 0.0;
        for (int gi = 0; gi < g; gi++) {
            invSum += 1.0 / p.st.groupSize(gi);
        }
        double tBar = (invSum > 0) ? (g / invSum) : 1.0;

        double sigmaU2 = Math.max(0.0, sigmaB2 - sigmaE2 / tBar);
        double sigmaU = Math.sqrt(sigmaU2);
        double sigmaE = Math.sqrt(sigmaE2);

        // With no idiosyncratic variance left, theta reaches 1: the GLS transformation
        // becomes full demeaning, its intercept column collapses to zero, and the model
        // is no longer identified. That limit is exactly the fixed-effects estimator, so
        // say so instead of failing later with a confusing collinearity message.
        double yScale = 0.0;
        for (double v : p.y) {
            yScale = Math.max(yScale, Math.abs(v));
        }
        if (sigmaE2 <= 1e-24 * Math.max(1.0, yScale * yScale)) {
            throw new IllegalStateException("the within-panel residual variance is zero, so the "
                    + "random-effects transformation is undefined; the model fits each panel "
                    + "exactly and the fixed-effects estimator (xtreg, fe) is the applicable one\nr(498);");
        }

        double[] theta = new double[g];
        double thetaMin = Double.MAX_VALUE;
        double thetaMax = -Double.MAX_VALUE;
        double thetaSum = 0.0;
        for (int gi = 0; gi < g; gi++) {
            int t = p.st.groupSize(gi);
            double denom = t * sigmaU2 + sigmaE2;
            theta[gi] = (denom > 1e-300) ? (1.0 - Math.sqrt(sigmaE2 / denom)) : 0.0;
            thetaMin = Math.min(thetaMin, theta[gi]);
            thetaMax = Math.max(thetaMax, theta[gi]);
            thetaSum += theta[gi];
        }

        double[] yStar = new double[p.n];
        double[][] xStar = new double[p.k][p.n];
        double[] constCol = new double[p.n];
        for (int i = 0; i < p.n; i++) {
            int gi = p.st.groupOfRow[i];
            double th = theta[gi];
            yStar[i] = p.y[i] - th * p.yBar[gi];
            constCol[i] = 1.0 - th;
            for (int j = 0; j < p.k; j++) {
                xStar[j][i] = p.x[j][i] - th * p.xBar[j][gi];
            }
        }

        OlsCore.Options opts = new OlsCore.Options()
                .addConstant(true)
                .constantColumn(constCol)
                .robust(robust)
                .normalInference(true);
        if (clusterByPanel) {
            opts.cluster(p.st.groupOfRow.clone());
        }
        opts.uncenteredTss = Boolean.FALSE;

        RegressionResult r = OlsCore.fit(depVar, p.dm.getColumnNames(), xStar, yStar, opts);
        r.setLayout(p.dm.getLayout());
        r.setModelTitle("Random-effects GLS regression");
        r.setEstimatorKind("re");
        r.setUseNormalInference(true);

        double[] beta = r.getCoefficients();
        double cons = beta[p.k];
        double rho = (sigmaU2 + sigmaE2 > 1e-300) ? sigmaU2 / (sigmaU2 + sigmaE2) : 0.0;
        attachPanelStats(r, p, beta, cons, sigmaU, sigmaE, rho, ps);

        r.putExtraStat("theta", (g > 0) ? thetaSum / g : 0.0);
        r.putExtraStat("theta_min", thetaMin);
        r.putExtraStat("theta_max", thetaMax);
        r.putExtraStat("sigma_b", Math.sqrt(Math.max(0.0, sigmaB2)));
        r.putExtraStat("t_bar", tBar);

        // Wald chi2 on the slopes, which is what Stata prints for a GLS fit.
        if (p.k > 0) {
            double[][] v = r.getCovMatrix();
            double[][] vSub = new double[p.k][p.k];
            for (int i = 0; i < p.k; i++) {
                System.arraycopy(v[i], 0, vSub[i], 0, p.k);
            }
            double[][] invV = LinAlg.invert(vSub);
            if (invV != null) {
                double[] bSub = new double[p.k];
                System.arraycopy(beta, 0, bSub, 0, p.k);
                double chi2 = LinAlg.quadraticForm(bSub, invV);
                r.putExtraStat("chi2", chi2);
                r.putExtraStat("chi2_df", p.k);
                r.putExtraStat("chi2_p", JavaStatEngine.chiSquarePVal(chi2, p.k));
            }
        }

        return r;
    }

    /**
     * Fills in the three R-squared measures Stata prints for a panel model plus the
     * variance components, using coefficients {@code beta} and intercept {@code cons}.
     */
    private static void attachPanelStats(RegressionResult r, Prepared p, double[] beta, double cons,
                                         double sigmaU, double sigmaE, double rho, PanelSettings ps) {
        int g = p.st.nGroups;

        // Overall: squared correlation between y and its linear prediction.
        double[] fitted = new double[p.n];
        for (int i = 0; i < p.n; i++) {
            double v = cons;
            for (int j = 0; j < p.k; j++) {
                v += beta[j] * p.x[j][i];
            }
            fitted[i] = v;
        }
        double r2Overall = squaredCorrelation(p.y, fitted);

        // Between: squared correlation of the group means with their prediction.
        double[] fittedBar = new double[g];
        for (int gi = 0; gi < g; gi++) {
            double v = cons;
            for (int j = 0; j < p.k; j++) {
                v += beta[j] * p.xBar[j][gi];
            }
            fittedBar[gi] = v;
        }
        double r2Between = squaredCorrelation(p.yBar, fittedBar);

        // Within: squared correlation of the demeaned series.
        double[] yDev = new double[p.n];
        double[] fitDev = new double[p.n];
        double[] fitBarByGroup = new double[g];
        double[] counts = new double[g];
        for (int i = 0; i < p.n; i++) {
            int gi = p.st.groupOfRow[i];
            fitBarByGroup[gi] += fitted[i];
            counts[gi] += 1.0;
        }
        for (int gi = 0; gi < g; gi++) {
            if (counts[gi] > 0) fitBarByGroup[gi] /= counts[gi];
        }
        for (int i = 0; i < p.n; i++) {
            int gi = p.st.groupOfRow[i];
            yDev[i] = p.y[i] - p.yBar[gi];
            fitDev[i] = fitted[i] - fitBarByGroup[gi];
        }
        double r2Within = squaredCorrelation(yDev, fitDev);

        r.putExtraStat("r2_within", r2Within);
        r.putExtraStat("r2_between", r2Between);
        r.putExtraStat("r2_overall", r2Overall);
        r.putExtraStat("sigma_u", sigmaU);
        r.putExtraStat("sigma_e", sigmaE);
        r.putExtraStat("rho", rho);
        r.putExtraStat("n_groups", g);
        r.putExtraStat("t_min", p.st.tMin);
        r.putExtraStat("t_avg", p.st.tAvg);
        r.putExtraStat("t_max", p.st.tMax);
        r.putExtraLabel("panelvar", ps.getPanelVar());
        r.putExtraLabel("timevar", ps.hasTimeVar() ? ps.getTimeVar() : "");
        r.putExtraLabel("balance", p.st.balance.getLabel());
    }

    private static double squaredCorrelation(double[] a, double[] b) {
        int n = Math.min(a.length, b.length);
        if (n < 2) return 0.0;
        double sa = 0.0;
        double sb = 0.0;
        for (int i = 0; i < n; i++) {
            sa += a[i];
            sb += b[i];
        }
        double ma = sa / n;
        double mb = sb / n;
        double cov = 0.0;
        double va = 0.0;
        double vb = 0.0;
        for (int i = 0; i < n; i++) {
            double da = a[i] - ma;
            double db = b[i] - mb;
            cov += da * db;
            va += da * da;
            vb += db * db;
        }
        if (va < 1e-300 || vb < 1e-300) return 0.0;
        double rr = cov / Math.sqrt(va * vb);
        return Math.max(0.0, Math.min(1.0, rr * rr));
    }

    /**
     * Hausman specification test.
     *
     * <p>Compares the consistent-but-inefficient estimator against the efficient-under-H0
     * one on their shared coefficients:
     * {@code W = (b_c - b_e)' [V_c - V_e]^-1 (b_c - b_e) ~ chi2(K)}.
     * A large statistic rejects the exogeneity of the panel effects, which is the case
     * for preferring fixed effects over random effects.
     */
    public static HausmanResult hausman(RegressionResult consistent, RegressionResult efficient) {
        return hausman(consistent, efficient, consistent.getEstimatorKind(), efficient.getEstimatorKind());
    }

    /**
     * Hausman test labelled with the names the two models were stored under, which is what
     * the reader needs when both happen to come from the same estimator family.
     */
    public static HausmanResult hausman(RegressionResult consistent, RegressionResult efficient,
                                        String consistentName, String efficientName) {
        List<String> namesC = consistent.getIndepVarNames();
        List<String> namesE = efficient.getIndepVarNames();

        List<String> shared = new ArrayList<>();
        List<Integer> idxC = new ArrayList<>();
        List<Integer> idxE = new ArrayList<>();
        for (int i = 0; i < namesC.size(); i++) {
            int j = indexOfIgnoreCase(namesE, namesC.get(i));
            if (j >= 0) {
                shared.add(namesC.get(i));
                idxC.add(i);
                idxE.add(j);
            }
        }
        if (shared.isEmpty()) {
            throw new IllegalArgumentException("the two models share no coefficients to compare\nr(198);");
        }

        int k = shared.size();
        double[] diff = new double[k];
        double[] bC = new double[k];
        double[] bE = new double[k];
        double[][] vDiff = new double[k][k];

        double[] coefC = consistent.getCoefficients();
        double[] coefE = efficient.getCoefficients();
        double[][] vC = consistent.getCovMatrix();
        double[][] vE = efficient.getCovMatrix();

        for (int i = 0; i < k; i++) {
            bC[i] = coefC[idxC.get(i)];
            bE[i] = coefE[idxE.get(i)];
            diff[i] = bC[i] - bE[i];
            for (int j = 0; j < k; j++) {
                vDiff[i][j] = vC[idxC.get(i)][idxC.get(j)] - vE[idxE.get(i)][idxE.get(j)];
            }
        }

        double[][] invDiff = LinAlg.pseudoInvertSymmetric(vDiff);
        double chi2 = (invDiff != null) ? LinAlg.quadraticForm(diff, invDiff) : Double.NaN;
        boolean notPositiveDefinite = false;
        if (Double.isNaN(chi2) || chi2 < 0) {
            notPositiveDefinite = true;
            chi2 = Math.max(0.0, Double.isNaN(chi2) ? 0.0 : chi2);
        }

        double[] seDiff = new double[k];
        for (int i = 0; i < k; i++) {
            seDiff[i] = (vDiff[i][i] > 0) ? Math.sqrt(vDiff[i][i]) : Double.NaN;
        }

        double p = JavaStatEngine.chiSquarePVal(chi2, k);
        return new HausmanResult(shared, bC, bE, diff, seDiff, chi2, k, p,
                consistentName, efficientName, notPositiveDefinite);
    }

    private static int indexOfIgnoreCase(List<String> list, String target) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).equalsIgnoreCase(target)) return i;
        }
        return -1;
    }

    /** Formats a group count for the header block. */
    public static String formatGroupSummary(RegressionResult r) {
        return String.format(Locale.US, "min = %.0f, avg = %.1f, max = %.0f",
                r.getExtraStat("t_min", 0), r.getExtraStat("t_avg", 0), r.getExtraStat("t_max", 0));
    }

    public static class HausmanResult implements java.io.Serializable {
        public final List<String> sharedVars;
        public final double[] bConsistent;
        public final double[] bEfficient;
        public final double[] diff;
        public final double[] seDiff;
        public final double chi2;
        public final int df;
        public final double pValue;
        public final String estimatorConsistent;
        public final String estimatorEfficient;
        public final boolean notPositiveDefinite;

        public HausmanResult(List<String> sharedVars, double[] bConsistent, double[] bEfficient,
                             double[] diff, double[] seDiff, double chi2, int df, double pValue,
                             String estimatorConsistent, String estimatorEfficient, boolean notPositiveDefinite) {
            this.sharedVars = sharedVars;
            this.bConsistent = bConsistent;
            this.bEfficient = bEfficient;
            this.diff = diff;
            this.seDiff = seDiff;
            this.chi2 = chi2;
            this.df = df;
            this.pValue = pValue;
            this.estimatorConsistent = estimatorConsistent;
            this.estimatorEfficient = estimatorEfficient;
            this.notPositiveDefinite = notPositiveDefinite;
        }
    }
}
