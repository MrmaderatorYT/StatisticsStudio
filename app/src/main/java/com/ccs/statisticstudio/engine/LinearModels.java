package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Linear estimators beyond plain OLS: instrumental variables ({@code ivregress 2sls}),
 * absorbed regression ({@code areg}), and the analysis-of-variance commands
 * ({@code oneway}, {@code anova}).
 *
 * <p>{@code areg} and {@code anova} both reduce to least squares on a transformed design,
 * so they reuse {@link OlsCore} rather than reimplementing the algebra. What they add is
 * the bookkeeping that makes the printed table correct: absorbed degrees of freedom for
 * {@code areg}, and sequential sums of squares for {@code anova}.
 */
public final class LinearModels {

    private LinearModels() {
    }

    // =====================================================================
    // Two-stage least squares
    // =====================================================================

    /**
     * Two-stage least squares.
     *
     * <p>Computed in one step from the projection onto the instrument space rather than
     * by literally running two regressions, because the naive two-step route produces
     * standard errors that are wrong — they ignore that the first-stage fitted values
     * are themselves estimated:
     * <pre>
     *   b    = (X' P_Z X)^-1 X' P_Z y,      P_Z = Z (Z'Z)^-1 Z'
     *   V    = s^2 (X' P_Z X)^-1
     * </pre>
     *
     * @param exogenous   included exogenous regressors
     * @param endogenous  endogenous regressors
     * @param instruments excluded instruments; at least as many as endogenous regressors
     */
    public static RegressionResult twoStageLeastSquares(DataFrame df, String depVar,
                                                        List<String> exogenous,
                                                        List<String> endogenous,
                                                        List<String> instruments,
                                                        boolean robust) {
        if (endogenous.isEmpty()) {
            throw new IllegalArgumentException(
                    "no endogenous regressors specified\nr(102);");
        }
        if (instruments.size() < endogenous.size()) {
            throw new IllegalArgumentException("equation not identified; "
                    + instruments.size() + " instrument(s) for " + endogenous.size()
                    + " endogenous regressor(s)\nr(481);");
        }

        // One listwise-deletion pass over every variable in the system, so all three
        // matrices describe the same sample.
        List<String> all = new ArrayList<>();
        all.add(depVar);
        all.addAll(exogenous);
        all.addAll(endogenous);
        all.addAll(instruments);
        int[] rows = completeRows(df, all);
        int n = rows.length;

        List<String> regressorNames = new ArrayList<>(endogenous);
        regressorNames.addAll(exogenous);
        int k = regressorNames.size();
        int p = k + 1;
        if (n <= p) {
            throw new IllegalArgumentException("insufficient observations (" + n + " obs, "
                    + p + " parameters)\nr(2001);");
        }

        double[] y = extract(df, depVar, rows);
        double[][] xCols = new double[p][];
        for (int c = 0; c < k; c++) {
            xCols[c] = extract(df, regressorNames.get(c), rows);
        }
        double[] ones = new double[n];
        Arrays.fill(ones, 1.0);
        xCols[k] = ones;

        // Instrument matrix: excluded instruments, the included exogenous regressors, and
        // the constant. The endogenous regressors are deliberately absent.
        List<String> zNames = new ArrayList<>(instruments);
        zNames.addAll(exogenous);
        int q = zNames.size() + 1;
        if (q < p) {
            throw new IllegalArgumentException("equation not identified\nr(481);");
        }
        double[][] zCols = new double[q][];
        for (int c = 0; c < zNames.size(); c++) {
            zCols[c] = extract(df, zNames.get(c), rows);
        }
        zCols[q - 1] = ones;

        double[][] ztz = cross(zCols, zCols, n);
        double[][] invZtZ = LinAlg.invert(ztz);
        if (invZtZ == null) {
            throw new IllegalStateException(
                    "collinear instruments detected\nr(506);");
        }

        // xHat = P_Z X, obtained per column so the full n-by-n projection is never formed.
        double[][] xHat = new double[p][];
        for (int c = 0; c < p; c++) {
            double[] ztx = new double[q];
            for (int r = 0; r < q; r++) {
                double acc = 0.0;
                for (int i = 0; i < n; i++) acc += zCols[r][i] * xCols[c][i];
                ztx[r] = acc;
            }
            double[] gamma = LinAlg.multiply(invZtZ, ztx);
            double[] fitted = new double[n];
            for (int i = 0; i < n; i++) {
                double v = 0.0;
                for (int r = 0; r < q; r++) v += gamma[r] * zCols[r][i];
                fitted[i] = v;
            }
            xHat[c] = fitted;
        }

        double[][] xHxH = cross(xHat, xHat, n);
        double[][] invXhXh = LinAlg.invert(xHxH);
        if (invXhXh == null) {
            throw new IllegalStateException(
                    "collinear variables detected: the projected design is singular\nr(506);");
        }
        double[] xHy = new double[p];
        for (int c = 0; c < p; c++) {
            double acc = 0.0;
            for (int i = 0; i < n; i++) acc += xHat[c][i] * y[i];
            xHy[c] = acc;
        }
        double[] beta = LinAlg.multiply(invXhXh, xHy);

        // Residuals use the actual regressors, not the projected ones.
        double[] residuals = new double[n];
        double ssRes = 0.0;
        double sumY = 0.0;
        for (double v : y) sumY += v;
        double meanY = sumY / n;
        double ssTot = 0.0;
        for (int i = 0; i < n; i++) {
            double fitted = 0.0;
            for (int c = 0; c < p; c++) fitted += beta[c] * xCols[c][i];
            residuals[i] = y[i] - fitted;
            ssRes += residuals[i] * residuals[i];
            ssTot += (y[i] - meanY) * (y[i] - meanY);
        }

        int dfRes = n - p;
        double msRes = ssRes / dfRes;
        double[][] cov;
        if (robust) {
            double[][] meat = new double[p][p];
            for (int i = 0; i < n; i++) {
                double e2 = residuals[i] * residuals[i];
                for (int j1 = 0; j1 < p; j1++) {
                    double v1 = xHat[j1][i];
                    for (int j2 = j1; j2 < p; j2++) {
                        meat[j1][j2] += e2 * v1 * xHat[j2][i];
                    }
                }
            }
            for (int j1 = 0; j1 < p; j1++) {
                for (int j2 = 0; j2 < j1; j2++) meat[j1][j2] = meat[j2][j1];
            }
            cov = LinAlg.multiply(LinAlg.multiply(invXhXh, meat), invXhXh);
            double scale = (double) n / Math.max(1, dfRes);
            for (int i = 0; i < p; i++) {
                for (int jj = 0; jj < p; jj++) cov[i][jj] *= scale;
            }
        } else {
            cov = new double[p][p];
            for (int i = 0; i < p; i++) {
                for (int jj = 0; jj < p; jj++) cov[i][jj] = msRes * invXhXh[i][jj];
            }
        }

        double ssMod = Math.max(0.0, ssTot - ssRes);
        double r2 = (ssTot > 1e-14) ? Math.max(0.0, 1.0 - ssRes / ssTot) : 0.0;
        double adjR2 = 1.0 - (ssRes / dfRes) / (ssTot / Math.max(1, n - 1));

        // Inference is Wald-based, which is why 2SLS reports chi-square rather than F.
        double[][] vSub = new double[k][k];
        for (int i = 0; i < k; i++) {
            System.arraycopy(cov[i], 0, vSub[i], 0, k);
        }
        double waldChi2 = 0.0;
        double[][] invVSub = LinAlg.invert(vSub);
        if (invVSub != null) {
            double[] bSub = Arrays.copyOf(beta, k);
            waldChi2 = LinAlg.quadraticForm(bSub, invVSub);
        }
        double waldP = JavaStatEngine.chiSquarePVal(waldChi2, k);

        double crit = LinAlg.normalInverseCdf(0.975);
        double[] se = new double[p];
        double[] zStats = new double[p];
        double[] pVals = new double[p];
        double[] ciLow = new double[p];
        double[] ciHigh = new double[p];
        for (int i = 0; i < p; i++) {
            se[i] = (cov[i][i] > 0) ? Math.sqrt(cov[i][i]) : 0.0;
            zStats[i] = (se[i] > 1e-14) ? beta[i] / se[i] : 0.0;
            pVals[i] = LinAlg.normalTwoSidedPval(zStats[i]);
            ciLow[i] = beta[i] - crit * se[i];
            ciHigh[i] = beta[i] + crit * se[i];
        }

        RegressionResult r = new RegressionResult(
                depVar, regressorNames, n, k,
                beta, se, zStats, pVals, ciLow, ciHigh, cov,
                ssMod, ssRes, ssTot,
                k, dfRes, n - 1,
                (k > 0) ? ssMod / k : 0.0, msRes,
                waldChi2, waldP,
                r2, adjR2, Math.sqrt(msRes),
                robust);
        r.setModelTitle("Instrumental variables 2SLS regression");
        r.setEstimatorKind("ivregress");
        r.setUseNormalInference(true);
        r.setHasConstant(true);
        r.putExtraStat("chi2", waldChi2);
        r.putExtraStat("chi2_df", k);
        r.putExtraStat("chi2_p", waldP);
        r.putExtraStat("n_endog", endogenous.size());
        r.putExtraStat("n_inst", instruments.size());
        r.putExtraLabel("instd", String.join(" ", endogenous));
        r.putExtraLabel("insts", String.join(" ", instruments));

        // First-stage F for the weakest endogenous regressor: the diagnostic that decides
        // whether these estimates mean anything at all.
        double weakestF = Double.NaN;
        for (String endog : endogenous) {
            double f = firstStageF(df, endog, exogenous, instruments, rows);
            if (Double.isNaN(weakestF) || f < weakestF) weakestF = f;
        }
        if (!Double.isNaN(weakestF)) {
            r.putExtraStat("first_stage_F", weakestF);
        }
        return r;
    }

    /** F statistic on the excluded instruments in the first stage for one regressor. */
    private static double firstStageF(DataFrame df, String endog, List<String> exogenous,
                                      List<String> instruments, int[] rows) {
        int n = rows.length;
        double[] y = extract(df, endog, rows);

        List<String> full = new ArrayList<>(instruments);
        full.addAll(exogenous);
        double[][] fullCols = new double[full.size()][];
        for (int c = 0; c < full.size(); c++) fullCols[c] = extract(df, full.get(c), rows);

        double[][] restrictedCols = new double[exogenous.size()][];
        for (int c = 0; c < exogenous.size(); c++) {
            restrictedCols[c] = extract(df, exogenous.get(c), rows);
        }

        try {
            RegressionResult unrestricted = OlsCore.fit(endog, full, fullCols, y,
                    new OlsCore.Options().addConstant(true));
            double ssrU = unrestricted.getSsResidual();
            double ssrR;
            if (exogenous.isEmpty()) {
                double sum = 0.0;
                for (double v : y) sum += v;
                double mean = sum / n;
                ssrR = 0.0;
                for (double v : y) ssrR += (v - mean) * (v - mean);
            } else {
                ssrR = OlsCore.fit(endog, exogenous, restrictedCols, y,
                        new OlsCore.Options().addConstant(true)).getSsResidual();
            }
            int q = instruments.size();
            int dfRes = unrestricted.getDfResidual();
            if (q <= 0 || dfRes <= 0 || ssrU <= 0) return Double.NaN;
            return ((ssrR - ssrU) / q) / (ssrU / dfRes);
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }

    // =====================================================================
    // Absorbed regression
    // =====================================================================

    /**
     * {@code areg y x, absorb(id)} — OLS with one fixed effect swept out.
     *
     * <p>Mathematically identical to {@code xtreg, fe}, but the reported degrees of
     * freedom and R-squared refer to the model <em>including</em> the absorbed indicators,
     * which is what makes {@code areg}'s table differ from the panel one.
     */
    public static RegressionResult absorbedRegression(DataFrame df, String depVar,
                                                      List<String> terms, String absorbVar,
                                                      boolean robust) {
        Series absorb = df.getColumn(absorbVar);
        if (absorb == null) {
            throw new IllegalArgumentException("variable " + absorbVar + " not found\nr(111);");
        }

        List<String> all = new ArrayList<>();
        all.add(depVar);
        all.add(absorbVar);
        all.addAll(terms);
        int[] rows = completeRows(df, all);
        int n = rows.length;
        int k = terms.size();
        if (k == 0) {
            throw new IllegalArgumentException("at least one regressor is required\nr(102);");
        }

        double[] y = extract(df, depVar, rows);
        double[][] x = new double[k][];
        for (int c = 0; c < k; c++) x[c] = extract(df, terms.get(c), rows);

        // Map each observation to its absorb group.
        Map<String, Integer> groupIndex = new LinkedHashMap<>();
        int[] group = new int[n];
        for (int i = 0; i < n; i++) {
            String key = absorb.isNumeric()
                    ? String.valueOf(absorb.getDouble(rows[i]))
                    : absorb.getString(rows[i]);
            group[i] = groupIndex.computeIfAbsent(key, kk -> groupIndex.size());
        }
        int groups = groupIndex.size();
        if (groups >= n) {
            throw new IllegalArgumentException("absorb(" + absorbVar
                    + ") leaves no residual degrees of freedom\nr(2001);");
        }

        // Within transformation: subtract the group mean, then add the grand mean back so
        // the intercept stays interpretable.
        double[] yWithin = demean(y, group, groups, n, true);
        double[][] xWithin = new double[k][];
        for (int c = 0; c < k; c++) xWithin[c] = demean(x[c], group, groups, n, true);

        OlsCore.Options opts = new OlsCore.Options()
                .addConstant(true)
                .robust(robust)
                // Each absorbed group costs one degree of freedom beyond the printed
                // parameters; without this the standard errors come out too small.
                .extraDfLost(groups - 1);
        RegressionResult r = OlsCore.fit(depVar, terms, xWithin, yWithin, opts);
        r.setModelTitle("Linear regression, absorbing indicators");
        r.setEstimatorKind("areg");
        r.putExtraStat("df_a", groups - 1);
        r.putExtraStat("n_groups", groups);
        r.putExtraLabel("absvar", absorbVar);

        // F test that the absorbed effects are jointly zero.
        try {
            RegressionResult pooled = OlsCore.fit(depVar, terms, x, y,
                    new OlsCore.Options().addConstant(true));
            double ssrPooled = pooled.getSsResidual();
            double ssrWithin = r.getSsResidual();
            int dfNum = groups - 1;
            int dfDen = r.getDfResidual();
            if (dfNum > 0 && dfDen > 0 && ssrWithin > 0) {
                double f = ((ssrPooled - ssrWithin) / dfNum) / (ssrWithin / dfDen);
                r.putExtraStat("f_absorb", f);
                r.putExtraStat("f_absorb_df1", dfNum);
                r.putExtraStat("f_absorb_df2", dfDen);
                r.putExtraStat("f_absorb_p", JavaStatEngine.fDistPval(f, dfNum, dfDen));
            }
        } catch (RuntimeException ignored) {
            // The diagnostic is optional; the estimates themselves are already computed.
        }
        return r;
    }

    private static double[] demean(double[] v, int[] group, int groups, int n, boolean addGrandMean) {
        double[] sums = new double[groups];
        int[] counts = new int[groups];
        double total = 0.0;
        for (int i = 0; i < n; i++) {
            sums[group[i]] += v[i];
            counts[group[i]]++;
            total += v[i];
        }
        double grand = addGrandMean ? total / n : 0.0;
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = v[i] - sums[group[i]] / counts[group[i]] + grand;
        }
        return out;
    }

    // =====================================================================
    // One-way ANOVA
    // =====================================================================

    /** The table {@code oneway} prints, plus the homogeneity-of-variance test. */
    public static class OnewayResult {
        public String depVar;
        public String groupVar;
        public int groups;
        public int nObs;
        public double ssBetween;
        public double ssWithin;
        public double ssTotal;
        public int dfBetween;
        public int dfWithin;
        public double msBetween;
        public double msWithin;
        public double f;
        public double p;
        public double bartlett;
        public double bartlettP;
        public double rootMse;
        public double r2;
        /** Per-group mean, standard deviation and count, in ascending group order. */
        public List<double[]> groupStats = new ArrayList<>();
        public List<String> groupLabels = new ArrayList<>();
    }

    /**
     * One-way analysis of variance.
     *
     * <p>Bartlett's test is reported alongside, because the F test assumes equal group
     * variances and a user needs to know when that assumption is the thing that failed.
     */
    public static OnewayResult oneway(DataFrame df, String depVar, String groupVar) {
        Series dep = df.getColumn(depVar);
        Series grp = df.getColumn(groupVar);
        if (dep == null) {
            throw new IllegalArgumentException("variable " + depVar + " not found\nr(111);");
        }
        if (grp == null) {
            throw new IllegalArgumentException("variable " + groupVar + " not found\nr(111);");
        }
        if (!dep.isNumeric()) {
            throw new IllegalArgumentException(depVar + " is a string variable\nr(109);");
        }

        Map<String, List<Double>> buckets = new java.util.TreeMap<>();
        for (int i = 0; i < df.getRowCount(); i++) {
            double v = dep.getDouble(i);
            if (Double.isNaN(v)) continue;
            String key = grp.isNumeric()
                    ? (Double.isNaN(grp.getDouble(i)) ? null : sortableKey(grp.getDouble(i)))
                    : grp.getString(i);
            if (key == null || key.isEmpty()) continue;
            buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(v);
        }
        if (buckets.size() < 2) {
            throw new IllegalArgumentException("fewer than 2 groups with observations\nr(2000);");
        }

        OnewayResult out = new OnewayResult();
        out.depVar = depVar;
        out.groupVar = groupVar;
        out.groups = buckets.size();

        double grandSum = 0.0;
        int n = 0;
        for (List<Double> values : buckets.values()) {
            for (double v : values) grandSum += v;
            n += values.size();
        }
        if (n <= buckets.size()) {
            throw new IllegalArgumentException("insufficient observations\nr(2001);");
        }
        double grandMean = grandSum / n;
        out.nObs = n;

        double ssBetween = 0.0;
        double ssWithin = 0.0;
        double bartlettNumerator = 0.0;
        double bartlettDenominator = 0.0;
        int index = 0;
        for (Map.Entry<String, List<Double>> e : buckets.entrySet()) {
            List<Double> values = e.getValue();
            int ni = values.size();
            double sum = 0.0;
            for (double v : values) sum += v;
            double mean = sum / ni;
            double ss = 0.0;
            for (double v : values) ss += (v - mean) * (v - mean);
            double variance = (ni > 1) ? ss / (ni - 1) : 0.0;

            ssBetween += ni * (mean - grandMean) * (mean - grandMean);
            ssWithin += ss;

            if (ni > 1) {
                bartlettNumerator += (ni - 1) * Math.log(variance);
                bartlettDenominator += 1.0 / (ni - 1);
            }

            out.groupStats.add(new double[]{mean, Math.sqrt(variance), ni});
            out.groupLabels.add(displayLabel(grp, e.getKey()));
            index++;
        }

        out.ssBetween = ssBetween;
        out.ssWithin = ssWithin;
        out.ssTotal = ssBetween + ssWithin;
        out.dfBetween = out.groups - 1;
        out.dfWithin = n - out.groups;
        out.msBetween = ssBetween / out.dfBetween;
        out.msWithin = ssWithin / out.dfWithin;
        out.f = (out.msWithin > 1e-14) ? out.msBetween / out.msWithin : 0.0;
        out.p = JavaStatEngine.fDistPval(out.f, out.dfBetween, out.dfWithin);
        out.rootMse = Math.sqrt(out.msWithin);
        out.r2 = (out.ssTotal > 1e-14) ? ssBetween / out.ssTotal : 0.0;

        double pooledVariance = ssWithin / out.dfWithin;
        double correction = 1.0 + (1.0 / (3.0 * (out.groups - 1)))
                * (bartlettDenominator - 1.0 / out.dfWithin);
        out.bartlett = (out.dfWithin * Math.log(pooledVariance) - bartlettNumerator) / correction;
        out.bartlettP = JavaStatEngine.chiSquarePVal(out.bartlett, out.groups - 1);
        return out;
    }

    private static String sortableKey(double v) {
        return String.format(java.util.Locale.US, "%020.6f", v);
    }

    private static String displayLabel(Series grp, String key) {
        if (!grp.isNumeric()) return key;
        try {
            double v = Double.parseDouble(key);
            String label = grp.getMeta().getLabelForValue(v);
            if (label != null && !label.isEmpty()) return label;
            if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
            return String.format(java.util.Locale.US, "%g", v);
        } catch (NumberFormatException e) {
            return key;
        }
    }

    // =====================================================================
    // N-way ANOVA
    // =====================================================================

    /** The {@code anova} table: one row per model term plus the model and residual rows. */
    public static class AnovaResult {
        public String depVar;
        public int nObs;
        public double ssModel;
        public double ssResidual;
        public double ssTotal;
        public int dfModel;
        public int dfResidual;
        public double f;
        public double p;
        public double r2;
        public double adjR2;
        public double rootMse;
        public List<String> termNames = new ArrayList<>();
        public List<double[]> termStats = new ArrayList<>();
    }

    /**
     * N-way analysis of variance with partial (Stata's default, "type III") sums of
     * squares: each term is tested against the model that contains every other term.
     *
     * <p>Terms are treated as categorical unless prefixed with {@code c.}, which is
     * {@code anova}'s convention and the opposite of {@code regress}'s.
     */
    public static AnovaResult anova(DataFrame df, String depVar, List<String> terms) {
        if (terms.isEmpty()) {
            throw new IllegalArgumentException("at least one term is required\nr(102);");
        }

        // anova treats a bare variable name as categorical, so mark it explicitly before
        // handing the list to the design-matrix builder.
        List<String> marked = new ArrayList<>();
        for (String t : terms) {
            marked.add(markCategorical(t));
        }

        DesignMatrix full = DesignMatrix.build(df, marked, depVar);
        double[] y = full.extractY(df, depVar);
        int n = full.getRowCount();
        double[][] cols = full.getColumns().toArray(new double[0][]);

        RegressionResult fullFit = OlsCore.fit(depVar, full.getColumnNames(), cols, y,
                new OlsCore.Options().addConstant(true));

        AnovaResult out = new AnovaResult();
        out.depVar = depVar;
        out.nObs = n;
        out.ssModel = fullFit.getSsModel();
        out.ssResidual = fullFit.getSsResidual();
        out.ssTotal = fullFit.getSsTotal();
        out.dfModel = fullFit.getDfModel();
        out.dfResidual = fullFit.getDfResidual();
        out.f = fullFit.getFStat();
        out.p = fullFit.getProbF();
        out.r2 = fullFit.getR2();
        out.adjR2 = fullFit.getAdjR2();
        out.rootMse = fullFit.getRootMse();

        double msResidual = out.ssResidual / Math.max(1, out.dfResidual);

        for (int dropped = 0; dropped < marked.size(); dropped++) {
            List<String> reduced = new ArrayList<>(marked);
            reduced.remove(dropped);

            double ssrReduced;
            int dfReduced;
            if (reduced.isEmpty()) {
                double sum = 0.0;
                for (double v : y) sum += v;
                double mean = sum / n;
                ssrReduced = 0.0;
                for (double v : y) ssrReduced += (v - mean) * (v - mean);
                dfReduced = n - 1;
            } else {
                DesignMatrix sub = DesignMatrix.build(df, reduced, depVar);
                // Restrict to the same sample: a term dropped from the model must not
                // change which observations are used, or the sums of squares are not
                // comparable.
                double[] ySub = sub.extractY(df, depVar);
                if (sub.getRowCount() != n) {
                    throw new IllegalStateException(
                            "the estimation sample changes when " + terms.get(dropped)
                            + " is dropped; drop observations with missing values first\nr(2000);");
                }
                RegressionResult reducedFit = OlsCore.fit(depVar, sub.getColumnNames(),
                        sub.getColumns().toArray(new double[0][]), ySub,
                        new OlsCore.Options().addConstant(true));
                ssrReduced = reducedFit.getSsResidual();
                dfReduced = reducedFit.getDfResidual();
            }

            double ssTerm = Math.max(0.0, ssrReduced - out.ssResidual);
            int dfTerm = dfReduced - out.dfResidual;
            double msTerm = (dfTerm > 0) ? ssTerm / dfTerm : 0.0;
            double fTerm = (msResidual > 1e-14) ? msTerm / msResidual : 0.0;
            double pTerm = (dfTerm > 0)
                    ? JavaStatEngine.fDistPval(fTerm, dfTerm, out.dfResidual)
                    : 1.0;

            out.termNames.add(terms.get(dropped));
            out.termStats.add(new double[]{ssTerm, dfTerm, msTerm, fTerm, pTerm});
        }
        return out;
    }

    /** Prefixes a bare term with {@code i.}, leaving explicit {@code c.} and {@code i.} alone. */
    private static String markCategorical(String term) {
        StringBuilder sb = new StringBuilder();
        String[] parts = term.split("#");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('#');
            String part = parts[i].trim();
            String lower = part.toLowerCase(java.util.Locale.US);
            if (lower.startsWith("c.") || lower.startsWith("i.")) sb.append(part);
            else sb.append("i.").append(part);
        }
        return sb.toString();
    }

    // =====================================================================
    // Shared helpers
    // =====================================================================

    /** Observations where every variable in {@code names} is non-missing. */
    private static int[] completeRows(DataFrame df, List<String> names) {
        List<Series> cols = new ArrayList<>();
        for (String name : names) {
            Series s = df.getColumn(name);
            if (s == null) {
                throw new IllegalArgumentException("variable " + name + " not found\nr(111);");
            }
            if (!s.isNumeric()) {
                throw new IllegalArgumentException(name + " is a string variable\nr(109);");
            }
            cols.add(s);
        }
        List<Integer> keep = new ArrayList<>();
        for (int i = 0; i < df.getRowCount(); i++) {
            boolean complete = true;
            for (Series s : cols) {
                if (Double.isNaN(s.getDouble(i))) {
                    complete = false;
                    break;
                }
            }
            if (complete) keep.add(i);
        }
        int[] out = new int[keep.size()];
        for (int i = 0; i < out.length; i++) out[i] = keep.get(i);
        return out;
    }

    private static double[] extract(DataFrame df, String name, int[] rows) {
        Series s = df.getColumn(name);
        double[] out = new double[rows.length];
        for (int i = 0; i < rows.length; i++) out[i] = s.getDouble(rows[i]);
        return out;
    }

    private static double[][] cross(double[][] a, double[][] b, int n) {
        double[][] out = new double[a.length][b.length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < b.length; j++) {
                double acc = 0.0;
                for (int r = 0; r < n; r++) acc += a[i][r] * b[j][r];
                out[i][j] = acc;
            }
        }
        return out;
    }
}
