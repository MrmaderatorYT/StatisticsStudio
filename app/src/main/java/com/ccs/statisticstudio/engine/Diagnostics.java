package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The regression diagnostics behind {@code estat}.
 *
 * <p>Every one of these is an auxiliary regression on the residuals or their squares,
 * which is why they share one shape: rebuild the design that produced the fit, take the
 * residuals, regress something on something, and read a statistic off the auxiliary
 * R-squared. Nothing here re-derives the original estimator.
 *
 * <p>These are defined for a fit by least squares. Applying them to a likelihood model
 * would produce numbers, but not the ones the test is named after, so each entry point
 * says so and the caller checks.
 */
public final class Diagnostics {

    private Diagnostics() {}

    /** A chi-squared test: the statistic, its degrees of freedom and its p-value. */
    public static class ChiSquareTest {
        public final String title;
        public final String hypothesis;
        public final double statistic;
        public final int df;
        public final double pValue;

        public ChiSquareTest(String title, String hypothesis, double statistic, int df) {
            this.title = title;
            this.hypothesis = hypothesis;
            this.statistic = statistic;
            this.df = df;
            this.pValue = Distributions.chi2tail(df, statistic);
        }
    }

    /** An F test: the statistic, both degrees of freedom and its p-value. */
    public static class FTest {
        public final String title;
        public final String hypothesis;
        public final double statistic;
        public final int df1;
        public final int df2;
        public final double pValue;

        public FTest(String title, String hypothesis, double statistic, int df1, int df2) {
            this.title = title;
            this.hypothesis = hypothesis;
            this.statistic = statistic;
            this.df1 = df1;
            this.df2 = df2;
            this.pValue = Distributions.ftail(df1, df2, statistic);
        }
    }

    /** One variable's variance inflation factor. */
    public static class Vif {
        public final String name;
        public final double vif;

        public Vif(String name, double vif) {
            this.name = name;
            this.vif = vif;
        }

        public double tolerance() {
            return 1.0 / vif;
        }
    }

    // =====================================================================
    // Shared pieces
    // =====================================================================

    /** The fitted values and residuals of a least-squares fit, over its own sample. */
    public static class Residuals {
        public double[] fitted;
        public double[] residual;
        public double[][] z;
        public int[] rows;
        public int n;
        public int p;
    }

    /**
     * Recomputes the fitted values and residuals of {@code fit} over its estimation sample.
     *
     * @throws IllegalStateException when the fit is not a least-squares one
     */
    public static Residuals residuals(ModelFit fit, DataFrame df) {
        requireLeastSquares(fit);
        Postestimation.Design design = Postestimation.rebuild(fit, df, true);
        Series depCol = df.getColumn(fit.depVar);
        if (depCol == null) {
            throw new IllegalStateException("variable " + fit.depVar + " not found\nr(111);");
        }

        double[] b = fit.result.getCoefficients();
        Residuals out = new Residuals();
        out.n = design.n;
        out.p = design.p;
        out.z = design.z;
        out.rows = design.rows;
        out.fitted = new double[design.n];
        out.residual = new double[design.n];

        for (int i = 0; i < design.n; i++) {
            double eta = design.eta(b, i);
            out.fitted[i] = eta;
            out.residual[i] = depCol.getDouble(design.rows[i]) - eta;
        }
        return out;
    }

    private static void requireLeastSquares(ModelFit fit) {
        if (fit == null || fit.result == null) {
            throw new IllegalStateException("last estimates not found\nr(301);");
        }
        String kind = (fit.kind == null) ? "" : fit.kind;
        if (!kind.equals("ols") && !kind.equals("regress") && !kind.equals("areg")) {
            throw new IllegalStateException(
                    "this test is defined after a least-squares fit; the last estimates are "
                            + kind + "\nr(301);");
        }
    }

    /** R-squared of regressing {@code y} on {@code cols} with an intercept. */
    private static double auxiliaryR2(double[] y, double[][] cols) {
        List<String> names = new ArrayList<>();
        for (int j = 0; j < cols.length; j++) names.add("v" + j);
        OlsCore.Options options = new OlsCore.Options();
        RegressionResult aux = OlsCore.fit("aux", names, cols, y, options);
        return aux.getR2();
    }

    // =====================================================================
    // Heteroskedasticity
    // =====================================================================

    /**
     * The Breusch-Pagan / Cook-Weisberg test for heteroskedasticity.
     *
     * <p>Regresses the scaled squared residuals on the fitted values — Stata's default —
     * or on a list of variables when one is given. The statistic is half the explained
     * sum of squares of that auxiliary regression.
     *
     * @param variables the variables to test against, or null for the fitted values
     */
    public static ChiSquareTest breuschPagan(ModelFit fit, DataFrame df, List<String> variables) {
        Residuals r = residuals(fit, df);

        double meanSquare = 0;
        for (double e : r.residual) meanSquare += e * e;
        meanSquare /= r.n;
        if (meanSquare <= 0) {
            throw new IllegalStateException("residuals are all zero\nr(498);");
        }

        // g = e^2 / sigma^2 - 1, whose regression sum of squares is 2 * the statistic.
        double[] g = new double[r.n];
        for (int i = 0; i < r.n; i++) {
            g[i] = r.residual[i] * r.residual[i] / meanSquare;
        }

        double[][] cols;
        String hypothesis;
        if (variables == null || variables.isEmpty()) {
            cols = new double[][]{r.fitted.clone()};
            hypothesis = "Variables: fitted values of " + fit.depVar;
        } else {
            cols = new double[variables.size()][];
            for (int j = 0; j < variables.size(); j++) {
                Series col = df.getColumn(variables.get(j));
                if (col == null || !col.isNumeric()) {
                    throw new IllegalStateException(
                            "variable " + variables.get(j) + " not found\nr(111);");
                }
                double[] values = new double[r.n];
                for (int i = 0; i < r.n; i++) values[i] = col.getDouble(r.rows[i]);
                cols[j] = values;
            }
            hypothesis = "Variables: " + String.join(" ", variables);
        }

        double gMean = 0;
        for (double v : g) gMean += v;
        gMean /= r.n;
        double totalSs = 0;
        for (double v : g) totalSs += (v - gMean) * (v - gMean);

        double explained = auxiliaryR2(g, cols) * totalSs;
        return new ChiSquareTest("Breusch-Pagan / Cook-Weisberg test for heteroskedasticity",
                hypothesis, explained / 2.0, cols.length);
    }

    /**
     * White's test, and the Cameron-Trivedi decomposition {@code estat imtest} prints.
     *
     * <p>The auxiliary regression is the squared residuals on every regressor, every
     * square and every cross product. Its {@code n * R^2} is White's statistic, which is
     * also the sum of the three components of the decomposition.
     */
    public static ChiSquareTest[] informationMatrixTest(ModelFit fit, DataFrame df) {
        Residuals r = residuals(fit, df);

        // The regressors without the intercept; the intercept is the last column.
        int k = r.p - (fit.result.hasConstant() ? 1 : 0);
        List<double[]> terms = new ArrayList<>();
        List<Integer> squareOf = new ArrayList<>();
        for (int j = 0; j < k; j++) {
            terms.add(r.z[j].clone());
        }
        // Squares, skipping any regressor that is a constant or a dummy — the square of a
        // zero/one variable is itself, and including it makes the auxiliary design
        // singular rather than merely collinear.
        for (int j = 0; j < k; j++) {
            if (isBinary(r.z[j])) continue;
            double[] sq = new double[r.n];
            for (int i = 0; i < r.n; i++) sq[i] = r.z[j][i] * r.z[j][i];
            terms.add(sq);
            squareOf.add(j);
        }
        int skewnessTerms = squareOf.size();
        for (int a = 0; a < k; a++) {
            for (int b = a + 1; b < k; b++) {
                double[] cross = new double[r.n];
                for (int i = 0; i < r.n; i++) cross[i] = r.z[a][i] * r.z[b][i];
                terms.add(cross);
            }
        }

        double[] e2 = new double[r.n];
        for (int i = 0; i < r.n; i++) e2[i] = r.residual[i] * r.residual[i];

        double[][] cols = terms.toArray(new double[0][]);
        double white = r.n * auxiliaryR2(e2, cols);
        int whiteDf = cols.length;

        // Heteroskedasticity is the whole auxiliary regression; skewness is the block of
        // squares and kurtosis the single extra moment.
        ChiSquareTest heteroskedasticity = new ChiSquareTest(
                "White's test for heteroskedasticity", "Heteroskedasticity", white, whiteDf);

        double[][] linearOnly = Arrays.copyOfRange(cols, 0, k);
        double linear = r.n * auxiliaryR2(e2, linearOnly);
        ChiSquareTest skewness = new ChiSquareTest(
                "Cameron & Trivedi's decomposition", "Skewness",
                Math.max(0, white - linear), Math.max(1, skewnessTerms));

        double[] e3 = new double[r.n];
        for (int i = 0; i < r.n; i++) e3[i] = Math.pow(r.residual[i], 3);
        double kurtosisStat = r.n * auxiliaryR2(e3, linearOnly);
        ChiSquareTest kurtosis = new ChiSquareTest(
                "Cameron & Trivedi's decomposition", "Kurtosis", kurtosisStat, 1);

        return new ChiSquareTest[]{heteroskedasticity, skewness, kurtosis};
    }

    private static boolean isBinary(double[] column) {
        for (double v : column) {
            if (v != 0.0 && v != 1.0) return false;
        }
        return true;
    }

    // =====================================================================
    // Functional form
    // =====================================================================

    /**
     * Ramsey's RESET test: are powers of the fitted values significant when added back?
     *
     * <p>Uses the second, third and fourth powers, as Stata does.
     */
    public static FTest ramseyReset(ModelFit fit, DataFrame df) {
        Residuals r = residuals(fit, df);

        int k = r.p - (fit.result.hasConstant() ? 1 : 0);
        List<double[]> cols = new ArrayList<>();
        for (int j = 0; j < k; j++) cols.add(r.z[j].clone());

        // The fitted values can be large, so the powers are taken on a rescaled copy;
        // yhat^4 of a price in dollars overflows the useful range of a double long
        // before the test means anything.
        double scale = 0;
        for (double v : r.fitted) scale = Math.max(scale, Math.abs(v));
        if (scale == 0) scale = 1;

        for (int power = 2; power <= 4; power++) {
            double[] term = new double[r.n];
            for (int i = 0; i < r.n; i++) {
                term[i] = Math.pow(r.fitted[i] / scale, power);
            }
            cols.add(term);
        }

        Series depCol = df.getColumn(fit.depVar);
        double[] y = new double[r.n];
        for (int i = 0; i < r.n; i++) y[i] = depCol.getDouble(r.rows[i]);

        double restrictedSs = 0;
        for (double e : r.residual) restrictedSs += e * e;

        List<String> names = new ArrayList<>();
        for (int j = 0; j < cols.size(); j++) names.add("v" + j);
        RegressionResult unrestricted =
                OlsCore.fit(fit.depVar, names, cols.toArray(new double[0][]), y, new OlsCore.Options());

        int df1 = 3;
        int df2 = unrestricted.getDfResidual();
        double unrestrictedSs = unrestricted.getSsResidual();
        double f = ((restrictedSs - unrestrictedSs) / df1) / (unrestrictedSs / df2);

        return new FTest("Ramsey RESET test for omitted variables",
                "H0: model has no omitted variables", f, df1, df2);
    }

    // =====================================================================
    // Collinearity
    // =====================================================================

    /**
     * Variance inflation factors: how much each regressor's variance is inflated by its
     * correlation with the others.
     *
     * <p>Each factor is {@code 1/(1-R^2)} from regressing that regressor on all the rest.
     * A regressor that the others explain exactly is reported as infinite rather than
     * dividing by zero.
     */
    public static List<Vif> vif(ModelFit fit, DataFrame df) {
        Residuals r = residuals(fit, df);
        int k = r.p - (fit.result.hasConstant() ? 1 : 0);
        if (k < 2) {
            throw new IllegalStateException(
                    "at least two regressors are needed for a variance inflation factor\nr(198);");
        }

        List<String> names = fit.result.getIndepVarNames();
        List<Vif> out = new ArrayList<>();
        for (int j = 0; j < k; j++) {
            double[][] others = new double[k - 1][];
            int cursor = 0;
            for (int other = 0; other < k; other++) {
                if (other != j) others[cursor++] = r.z[other];
            }
            double r2 = auxiliaryR2(r.z[j], others);
            double factor = (r2 >= 1.0 - 1e-12) ? Double.POSITIVE_INFINITY : 1.0 / (1.0 - r2);
            String name = (j < names.size()) ? names.get(j) : ("x" + (j + 1));
            out.add(new Vif(name, factor));
        }
        return out;
    }

    // =====================================================================
    // Serial correlation
    // =====================================================================

    /**
     * The Durbin-Watson statistic.
     *
     * <p>Computed over the observations in the order the data are in, which is why it is
     * only meaningful on data that are {@code tsset} and sorted. The caller checks that;
     * this only does the arithmetic.
     */
    public static double durbinWatson(ModelFit fit, DataFrame df) {
        Residuals r = residuals(fit, df);
        double numerator = 0;
        double denominator = 0;
        for (int i = 0; i < r.n; i++) {
            denominator += r.residual[i] * r.residual[i];
            if (i > 0) {
                double diff = r.residual[i] - r.residual[i - 1];
                numerator += diff * diff;
            }
        }
        return (denominator == 0) ? Double.NaN : numerator / denominator;
    }

    /**
     * The Breusch-Godfrey test for serial correlation up to {@code lags} orders.
     *
     * <p>Regresses the residuals on the regressors and on their own lags; the statistic
     * is {@code n * R^2} of that auxiliary regression. Missing lags at the start of the
     * sample are set to zero, which is the usual convention and keeps the test using all
     * the observations.
     */
    public static ChiSquareTest breuschGodfrey(ModelFit fit, DataFrame df, int lags) {
        if (lags < 1) {
            throw new IllegalStateException("lags() must be at least 1\nr(198);");
        }
        Residuals r = residuals(fit, df);
        if (r.n <= lags + r.p) {
            throw new IllegalStateException("too few observations for " + lags + " lags\nr(2001);");
        }

        int k = r.p - (fit.result.hasConstant() ? 1 : 0);
        List<double[]> cols = new ArrayList<>();
        for (int j = 0; j < k; j++) cols.add(r.z[j].clone());
        for (int lag = 1; lag <= lags; lag++) {
            double[] lagged = new double[r.n];
            for (int i = 0; i < r.n; i++) {
                lagged[i] = (i >= lag) ? r.residual[i - lag] : 0.0;
            }
            cols.add(lagged);
        }

        double statistic = r.n * auxiliaryR2(r.residual.clone(), cols.toArray(new double[0][]));
        return new ChiSquareTest("Breusch-Godfrey LM test for autocorrelation",
                "H0: no serial correlation", statistic, lags);
    }

    /**
     * Engle's LM test for autoregressive conditional heteroskedasticity.
     *
     * <p>Regresses the squared residuals on their own lags; {@code n * R^2} is the
     * statistic.
     */
    public static ChiSquareTest archLm(ModelFit fit, DataFrame df, int lags) {
        if (lags < 1) {
            throw new IllegalStateException("lags() must be at least 1\nr(198);");
        }
        Residuals r = residuals(fit, df);
        if (r.n <= 2 * lags) {
            throw new IllegalStateException("too few observations for " + lags + " lags\nr(2001);");
        }

        int usable = r.n - lags;
        double[] y = new double[usable];
        double[][] cols = new double[lags][usable];
        for (int i = 0; i < usable; i++) {
            int t = i + lags;
            y[i] = r.residual[t] * r.residual[t];
            for (int lag = 1; lag <= lags; lag++) {
                cols[lag - 1][i] = r.residual[t - lag] * r.residual[t - lag];
            }
        }

        double statistic = usable * auxiliaryR2(y, cols);
        return new ChiSquareTest("LM test for autoregressive conditional heteroskedasticity",
                "H0: no ARCH effects", statistic, lags);
    }
}
