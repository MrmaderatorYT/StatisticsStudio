package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Everything that happens after an estimation command: {@code predict}, {@code margins},
 * {@code lincom} and the {@code estat} reports.
 *
 * <p>Two decisions shape this class.
 *
 * <p><b>The design matrix is rebuilt, not remembered.</b> {@link ModelFit} stores only the
 * variable list, so the regressors are reconstructed from the current data. That is what
 * lets {@code predict} produce out-of-sample values, and it is why a prediction is
 * computed wherever the regressors are complete rather than only inside the estimation
 * sample.
 *
 * <p><b>Standard errors come from a numerically differentiated delta method.</b> A
 * marginal effect is a function of the parameter vector; its variance is
 * {@code G' V G} with {@code G} that function's gradient. Writing {@code G} by hand for
 * six different likelihoods — each with its own extra parameters, and ordered and
 * multinomial models needing one effect per outcome — is where this kind of code goes
 * wrong. Differencing the effect itself is one implementation instead of eight, and it is
 * accurate to about ten digits, far below the precision anyone reads off the table.
 */
public final class Postestimation {

    /** Relative step used to difference the marginal effect with respect to a parameter. */
    private static final double DELTA_STEP = 1e-6;

    private Postestimation() {
    }

    // =====================================================================
    // Rebuilding the regressors
    // =====================================================================

    /** The regressor matrix for a fit, evaluated against the data currently in memory. */
    public static class Design {
        /** {@code z[j][i]}: parameter j, sample observation i. The intercept is last. */
        public double[][] z;
        /** Absolute row index in the DataFrame of each sample observation. */
        public int[] rows;
        /** Column names without the intercept. */
        public List<String> names;
        public DesignMatrix matrix;
        public int n;
        /** Parameters of the linear index: regressors plus the intercept when present. */
        public int p;

        /** Linear index of sample observation {@code i} at coefficient vector {@code b}. */
        public double eta(double[] b, int i) {
            double acc = 0.0;
            for (int j = 0; j < p; j++) acc += b[j] * z[j][i];
            return acc;
        }
    }

    /**
     * Rebuilds the regressors of {@code fit} against {@code df}.
     *
     * @param restrictToEstimationSample when true the dependent variable joins listwise
     *                                   deletion, reproducing the estimation sample;
     *                                   when false only the regressors must be present,
     *                                   which is what {@code predict} wants
     */
    public static Design rebuild(ModelFit fit, DataFrame df, boolean restrictToEstimationSample) {
        String depVar = restrictToEstimationSample ? fit.depVar : null;
        DesignMatrix dm = DesignMatrix.build(df, fit.terms, depVar);

        Design d = new Design();
        d.matrix = dm;
        d.names = dm.getColumnNames();
        d.rows = dm.getRowIndices();
        d.n = dm.getRowCount();

        int k = dm.getColumnCount();
        // An ordered model genuinely has no intercept — the cutpoints absorb it. A
        // multinomial one does have an intercept per equation; its RegressionResult
        // reports hasConstant() as false only because the printed layout owns those rows.
        boolean hasConstant = fit.result.hasConstant() || fit.isMultiEquation();
        d.p = k + (hasConstant ? 1 : 0);

        double[][] cols = dm.getColumns().toArray(new double[0][]);
        d.z = new double[d.p][];
        System.arraycopy(cols, 0, d.z, 0, k);
        if (hasConstant) {
            double[] ones = new double[d.n];
            Arrays.fill(ones, 1.0);
            d.z[k] = ones;
        }

        int expected = expectedIndexLength(fit);
        if (d.p != expected) {
            // The commonest cause is a factor variable that has gained or lost a level
            // since the model was fitted, which silently changes what the coefficients
            // mean. Refusing is better than predicting from a mismatched design.
            throw new IllegalStateException(
                    "the current data no longer match the last estimates ("
                    + d.p + " regressors now, " + expected + " when fitted); "
                    + "re-run the estimation command\nr(322);");
        }
        return d;
    }

    /** Length of the linear-index parameter block of a fit. */
    private static int expectedIndexLength(ModelFit fit) {
        int total = fit.result.getCoefficients().length;
        if (fit.isOrdered()) {
            // Coefficients then cutpoints; the index itself carries no intercept.
            return total - (fit.cutpoints != null ? fit.cutpoints.length : 0);
        }
        if (fit.isMultiEquation()) {
            int equations = fit.outcomeCount() - 1;
            return (equations > 0) ? total / equations : total;
        }
        return total;
    }

    // =====================================================================
    // predict
    // =====================================================================

    /** Statistics {@code predict} can produce. */
    public enum Statistic {
        /** Linear prediction. */
        XB("xb"),
        /** Probability of a positive outcome, or of a named outcome. */
        PR("pr"),
        /** Expected count. */
        COUNT("n"),
        /** Hazard relative to an observation with every covariate at zero. */
        HR("hr"),
        /** Residual, on the scale of the dependent variable. */
        RESIDUALS("residuals"),
        /** Standard error of the linear prediction. */
        STDP("stdp"),
        /** Standardised residual. */
        RSTANDARD("rstandard"),
        /** Studentised (jackknifed) residual. */
        RSTUDENT("rstudent"),
        /** Diagonal of the hat matrix. */
        LEVERAGE("leverage"),
        /** Cook's distance. */
        COOKSD("cooksd");

        private final String spelling;

        Statistic(String spelling) {
            this.spelling = spelling;
        }

        public String getSpelling() {
            return spelling;
        }

        /** Resolves an option name, allowing Stata's synonyms. */
        public static Statistic parse(String token) {
            String t = token.trim().toLowerCase(Locale.US);
            switch (t) {
                case "xb": return XB;
                case "pr": case "p": case "probability": return PR;
                case "n": case "count": return COUNT;
                case "hr": case "hratio": return HR;
                case "residuals": case "resid": case "res": case "r": return RESIDUALS;
                case "stdp": return STDP;
                case "rstandard": return RSTANDARD;
                case "rstudent": return RSTUDENT;
                case "leverage": case "hat": return LEVERAGE;
                case "cooksd": return COOKSD;
                default: return null;
            }
        }
    }

    /** What {@code predict} produces without an explicit option. */
    public static Statistic defaultStatistic(ModelFit fit) {
        switch (fit.kind) {
            case "logit":
            case "probit":
            case "cloglog":
                return Statistic.PR;
            case "poisson":
            case "nbreg":
                return Statistic.COUNT;
            case "cox":
                return Statistic.HR;
            default:
                return Statistic.XB;
        }
    }

    /**
     * Computes {@code statistic} for every observation of {@code df}.
     *
     * @param outcome for an ordered or multinomial model, the outcome whose probability is
     *                wanted; {@code NaN} asks for the highest outcome's probability
     * @return one value per row, missing where the regressors are incomplete
     */
    public static double[] predict(ModelFit fit, DataFrame df, Statistic statistic, double outcome) {
        boolean cox = "cox".equals(fit.kind);
        if (cox && statistic != Statistic.HR && statistic != Statistic.XB && statistic != Statistic.STDP
                || !cox && statistic == Statistic.HR) {
            throw new IllegalArgumentException("option " + statistic.getSpelling() + " not allowed after "
                    + (cox ? "stcox" : fit.commandName()) + "\nr(198);");
        }
        boolean needsSample = statistic == Statistic.RESIDUALS
                || statistic == Statistic.RSTANDARD
                || statistic == Statistic.RSTUDENT
                || statistic == Statistic.LEVERAGE
                || statistic == Statistic.COOKSD;
        Design d = rebuild(fit, df, needsSample);

        double[] out = new double[df.getRowCount()];
        Arrays.fill(out, StatMissingValue.SYSTEM);
        double[] beta = fit.result.getCoefficients();

        if (fit.isOrdered() || fit.isMultiEquation()) {
            fillCategoricalPrediction(fit, d, statistic, outcome, out);
            return out;
        }

        double[] eta = new double[d.n];
        for (int i = 0; i < d.n; i++) {
            eta[i] = d.eta(beta, i) + offsetFor(fit, d, i);
        }

        switch (statistic) {
            case XB:
                for (int i = 0; i < d.n; i++) out[d.rows[i]] = eta[i];
                return out;
            case HR:
                for (int i = 0; i < d.n; i++) out[d.rows[i]] = Math.exp(eta[i]);
                return out;
            case PR:
            case COUNT: {
                ModelFit.ResponseFunction f = fit.response();
                for (int i = 0; i < d.n; i++) out[d.rows[i]] = f.mean(eta[i]);
                return out;
            }
            case RESIDUALS: {
                Series dep = df.getColumn(fit.depVar);
                ModelFit.ResponseFunction f = fit.response();
                boolean onMeanScale = !"ols".equals(fit.kind) && !"tobit".equals(fit.kind)
                        && !"ivregress".equals(fit.kind) && !"areg".equals(fit.kind)
                        && !"fe".equals(fit.kind) && !"re".equals(fit.kind) && !"be".equals(fit.kind);
                for (int i = 0; i < d.n; i++) {
                    int row = d.rows[i];
                    double y = (dep != null) ? dep.getDouble(row) : Double.NaN;
                    if (Double.isNaN(y)) continue;
                    // For a non-linear model the residual is measured against the fitted
                    // mean, not against the linear index, which is on a different scale.
                    double fitted = onMeanScale ? f.mean(eta[i]) : eta[i];
                    out[row] = y - fitted;
                }
                return out;
            }
            case STDP: {
                double[][] v = fit.result.getCovMatrix();
                for (int i = 0; i < d.n; i++) {
                    double[] x = new double[d.p];
                    for (int j = 0; j < d.p; j++) x[j] = d.z[j][i];
                    double variance = LinAlg.quadraticForm(x, v);
                    out[d.rows[i]] = (variance > 0) ? Math.sqrt(variance) : 0.0;
                }
                return out;
            }
            default:
                fillLinearDiagnostic(fit, df, d, eta, statistic, out);
                return out;
        }
    }

    private static double offsetFor(ModelFit fit, Design d, int i) {
        if (fit.offset == null) return 0.0;
        int row = d.rows[i];
        return (row < fit.offset.length) ? fit.offset[row] : 0.0;
    }

    /**
     * Regression diagnostics, which exist only for a linear fit because they are all
     * defined through the hat matrix of least squares.
     */
    private static void fillLinearDiagnostic(ModelFit fit, DataFrame df, Design d, double[] eta,
                                             Statistic statistic, double[] out) {
        if (!isLinear(fit)) {
            throw new IllegalArgumentException(statistic.getSpelling()
                    + " is not available after " + fit.kind + "\nr(198);");
        }

        // h_i = x_i' (X'X)^-1 x_i. The inverse cross-product matrix is recovered from the
        // reported covariance matrix, which is s^2 (X'X)^-1 for an unadjusted fit.
        double[][] xtxInv = crossProductInverse(d);
        if (xtxInv == null) {
            throw new IllegalStateException("cannot compute diagnostics: the design is singular\nr(506);");
        }

        Series dep = df.getColumn(fit.depVar);
        int p = d.p;
        int n = d.n;
        double sigmaSq = fit.result.getRootMse() * fit.result.getRootMse();

        double[] leverage = new double[n];
        for (int i = 0; i < n; i++) {
            double[] x = new double[p];
            for (int j = 0; j < p; j++) x[j] = d.z[j][i];
            leverage[i] = LinAlg.quadraticForm(x, xtxInv);
        }

        for (int i = 0; i < n; i++) {
            int row = d.rows[i];
            double y = (dep != null) ? dep.getDouble(row) : Double.NaN;
            if (Double.isNaN(y)) continue;
            double e = y - eta[i];
            double h = leverage[i];

            switch (statistic) {
                case LEVERAGE:
                    out[row] = h;
                    break;
                case RSTANDARD: {
                    double denom = sigmaSq * (1.0 - h);
                    out[row] = (denom > 1e-14) ? e / Math.sqrt(denom) : StatMissingValue.SYSTEM;
                    break;
                }
                case RSTUDENT: {
                    // Leave-one-out variance, obtained without refitting.
                    int dfRes = fit.result.getDfResidual();
                    double denom = 1.0 - h;
                    if (denom <= 1e-14 || dfRes <= 1) {
                        out[row] = StatMissingValue.SYSTEM;
                        break;
                    }
                    double s2Excl = (dfRes * sigmaSq - e * e / denom) / (dfRes - 1);
                    out[row] = (s2Excl > 1e-14)
                            ? e / Math.sqrt(s2Excl * denom)
                            : StatMissingValue.SYSTEM;
                    break;
                }
                case COOKSD: {
                    double denom = sigmaSq * p * (1.0 - h) * (1.0 - h);
                    out[row] = (denom > 1e-14) ? (e * e * h) / denom : StatMissingValue.SYSTEM;
                    break;
                }
                default:
                    break;
            }
        }
    }

    /** True for the estimators whose fit is ordinary or generalised least squares. */
    public static boolean isLinear(ModelFit fit) {
        switch (fit.kind) {
            case "ols":
            case "areg":
            case "ivregress":
            case "fe":
            case "re":
            case "be":
                return true;
            default:
                return false;
        }
    }

    /** {@code (X'X)^-1}, computed directly from the rebuilt design. */
    private static double[][] crossProductInverse(Design d) {
        double[][] xtx = new double[d.p][d.p];
        for (int j1 = 0; j1 < d.p; j1++) {
            for (int j2 = j1; j2 < d.p; j2++) {
                double acc = 0.0;
                for (int i = 0; i < d.n; i++) acc += d.z[j1][i] * d.z[j2][i];
                xtx[j1][j2] = acc;
                xtx[j2][j1] = acc;
            }
        }
        return LinAlg.invert(xtx);
    }

    // =====================================================================
    // Categorical prediction
    // =====================================================================

    private static void fillCategoricalPrediction(ModelFit fit, Design d, Statistic statistic,
                                                  double outcome, double[] out) {
        if (statistic != Statistic.PR && statistic != Statistic.XB) {
            throw new IllegalArgumentException(statistic.getSpelling()
                    + " is not available after " + fit.kind + "\nr(198);");
        }
        int outcomeIndex = resolveOutcome(fit, outcome);
        double[] beta = fit.result.getCoefficients();

        for (int i = 0; i < d.n; i++) {
            double[] probabilities = outcomeProbabilities(fit, d, beta, i);
            out[d.rows[i]] = probabilities[outcomeIndex];
        }
    }

    /** Index into {@code fit.outcomes} of the requested outcome value. */
    public static int resolveOutcome(ModelFit fit, double outcome) {
        if (fit.outcomes == null || fit.outcomes.length == 0) {
            throw new IllegalStateException("the last estimates record no outcomes\nr(301);");
        }
        if (Double.isNaN(outcome)) {
            // Stata's default for a binary-style prediction is the highest outcome.
            return fit.outcomes.length - 1;
        }
        for (int i = 0; i < fit.outcomes.length; i++) {
            if (Math.abs(fit.outcomes[i] - outcome) < 1e-9) return i;
        }
        throw new IllegalArgumentException("outcome " + trim(outcome)
                + " does not occur in " + fit.depVar + "\nr(198);");
    }

    /**
     * Probability of every outcome for one observation of an ordered or multinomial model.
     */
    public static double[] outcomeProbabilities(ModelFit fit, Design d, double[] params, int i) {
        int categories = fit.outcomeCount();
        double[] p = new double[categories];

        if (fit.isOrdered()) {
            int k = d.p;
            double xb = 0.0;
            for (int j = 0; j < k; j++) xb += params[j] * d.z[j][i];
            int cuts = categories - 1;
            for (int m = 0; m < categories; m++) {
                double upper = (m < cuts) ? orderedCdf(fit, params[k + m] - xb) : 1.0;
                double lower = (m > 0) ? orderedCdf(fit, params[k + m - 1] - xb) : 0.0;
                p[m] = Math.max(0.0, upper - lower);
            }
            return p;
        }

        // Multinomial: one block of d.p parameters per non-base outcome.
        int block = d.p;
        int equations = categories - 1;
        double[] eta = new double[equations];
        double maxEta = 0.0;
        for (int e = 0; e < equations; e++) {
            double acc = 0.0;
            for (int j = 0; j < block; j++) acc += params[e * block + j] * d.z[j][i];
            eta[e] = acc;
            maxEta = Math.max(maxEta, acc);
        }
        double denom = Math.exp(-maxEta);
        for (int e = 0; e < equations; e++) denom += Math.exp(eta[e] - maxEta);

        int cursor = 0;
        for (int m = 0; m < categories; m++) {
            if (m == fit.baseOutcomeIndex) {
                p[m] = Math.exp(-maxEta) / denom;
            } else {
                p[m] = Math.exp(eta[cursor] - maxEta) / denom;
                cursor++;
            }
        }
        return p;
    }

    private static double orderedCdf(ModelFit fit, double v) {
        if ("ologit".equals(fit.kind)) {
            if (v >= 0) {
                double e = Math.exp(-v);
                return 1.0 / (1.0 + e);
            }
            double e = Math.exp(v);
            return e / (1.0 + e);
        }
        return LinAlg.normalCdf(v);
    }

    // =====================================================================
    // margins
    // =====================================================================

    /** How the marginal effects are to be evaluated. */
    public static class MarginsSpec {
        /** Average the effect over the sample (the default) rather than evaluate at a point. */
        public boolean atMeans = false;
        /** Fixed values imposed on named variables before evaluating. */
        public final Map<String, Double> at = new LinkedHashMap<>();
        /** Report a separate table for each level of this variable. */
        public String over;
        /** Outcome whose probability the effects refer to, for a categorical model. */
        public double outcome = Double.NaN;
    }

    /** One table of marginal effects, together with the label of the group it describes. */
    public static class MarginsTable {
        public final String groupLabel;
        public final MarginsResult result;

        MarginsTable(String groupLabel, MarginsResult result) {
            this.groupLabel = groupLabel;
            this.result = result;
        }
    }

    /**
     * Average (or, with {@code atmeans}, representative) marginal effects for any fitted
     * model.
     *
     * <p>For a continuous regressor the effect is {@code d E[y|x] / d x_m}; for a bare
     * indicator it is the discrete change from the base level, which is what Stata reports
     * for factor variables and what a coefficient on a dummy actually means.
     */
    public static List<MarginsTable> margins(ModelFit fit, DataFrame df, MarginsSpec spec) {
        Design d = rebuild(fit, df, true);
        if (d.n == 0) {
            throw new IllegalStateException("no observations\nr(2000);");
        }

        List<MarginsTable> tables = new ArrayList<>();
        if (spec.over == null) {
            boolean[] all = new boolean[d.n];
            Arrays.fill(all, true);
            tables.add(new MarginsTable(null, marginsFor(fit, df, d, spec, all)));
            return tables;
        }

        Series groupSeries = df.getColumn(spec.over);
        if (groupSeries == null) {
            throw new IllegalArgumentException("variable " + spec.over + " not found\nr(111);");
        }
        Map<String, List<Integer>> buckets = new java.util.TreeMap<>();
        for (int i = 0; i < d.n; i++) {
            String key = groupSeries.isNumeric()
                    ? sortableKey(groupSeries.getDouble(d.rows[i]))
                    : groupSeries.getString(d.rows[i]);
            if (key == null || key.isEmpty()) continue;
            buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
        }
        for (Map.Entry<String, List<Integer>> e : buckets.entrySet()) {
            boolean[] mask = new boolean[d.n];
            for (int i : e.getValue()) mask[i] = true;
            String label = spec.over + " = " + displayKey(groupSeries, e.getKey());
            tables.add(new MarginsTable(label, marginsFor(fit, df, d, spec, mask)));
        }
        if (tables.isEmpty()) {
            throw new IllegalStateException("no observations\nr(2000);");
        }
        return tables;
    }

    private static MarginsResult marginsFor(ModelFit fit, DataFrame df, Design d,
                                            MarginsSpec spec, boolean[] mask) {
        double[][] evaluationPoints = evaluationPoints(fit, d, spec, mask);
        double[] params = fit.result.getCoefficients();
        int k = numberOfEffects(fit, d);

        double[] effects = effectsAt(fit, d, params, evaluationPoints, spec);
        boolean[] discrete = new boolean[k];
        for (int m = 0; m < k && m < d.matrix.getColumnCount(); m++) {
            discrete[m] = d.matrix.isPureIndicator(m);
        }

        // Delta method with a numerically differentiated gradient: SE = sqrt(G' V G).
        double[][] v = fit.result.getCovMatrix();
        int total = params.length;
        double[][] gradient = new double[k][total];
        double[] work = Arrays.copyOf(params, total);
        for (int j = 0; j < total; j++) {
            double step = DELTA_STEP * Math.max(1.0, Math.abs(params[j]));
            work[j] = params[j] + step;
            double[] plus = effectsAt(fit, d, work, evaluationPoints, spec);
            work[j] = params[j] - step;
            double[] minus = effectsAt(fit, d, work, evaluationPoints, spec);
            work[j] = params[j];
            for (int m = 0; m < k; m++) {
                gradient[m][j] = (plus[m] - minus[m]) / (2.0 * step);
            }
        }

        double crit = LinAlg.normalInverseCdf(0.975);
        double[] se = new double[k];
        double[] zStats = new double[k];
        double[] pVals = new double[k];
        double[] ciLow = new double[k];
        double[] ciHigh = new double[k];
        for (int m = 0; m < k; m++) {
            double variance = LinAlg.quadraticForm(gradient[m], v);
            se[m] = (variance > 0) ? Math.sqrt(variance) : 0.0;
            zStats[m] = (se[m] > 1e-14) ? effects[m] / se[m] : 0.0;
            pVals[m] = LinAlg.normalTwoSidedPval(zStats[m]);
            ciLow[m] = effects[m] - crit * se[m];
            ciHigh[m] = effects[m] + crit * se[m];
        }

        int reported = countTrue(mask);
        return new MarginsResult(fit.depVar, d.names, effects, se, zStats, pVals,
                ciLow, ciHigh, discrete, reported, fit.kind, d.matrix.getLayout());
    }

    private static int numberOfEffects(ModelFit fit, Design d) {
        return d.matrix.getColumnCount();
    }

    /**
     * The observations, possibly modified, at which the effect is evaluated.
     *
     * <p>The default averages over the sample. {@code atmeans} collapses it to a single
     * observation holding each regressor's mean, and {@code at()} overrides named
     * variables — both of which answer "what is the effect for a typical case" rather
     * than "what is the average effect", a distinction that matters in a non-linear model.
     */
    private static double[][] evaluationPoints(ModelFit fit, Design d, MarginsSpec spec, boolean[] mask) {
        if (!spec.atMeans && spec.at.isEmpty()) {
            List<double[]> points = new ArrayList<>();
            for (int i = 0; i < d.n; i++) {
                if (!mask[i]) continue;
                double[] x = new double[d.p];
                for (int j = 0; j < d.p; j++) x[j] = d.z[j][i];
                points.add(x);
            }
            return points.toArray(new double[0][]);
        }

        double[] mean = new double[d.p];
        int count = 0;
        for (int i = 0; i < d.n; i++) {
            if (!mask[i]) continue;
            for (int j = 0; j < d.p; j++) mean[j] += d.z[j][i];
            count++;
        }
        if (count == 0) {
            throw new IllegalStateException("no observations\nr(2000);");
        }
        for (int j = 0; j < d.p; j++) mean[j] /= count;

        for (Map.Entry<String, Double> entry : spec.at.entrySet()) {
            int column = indexOfName(d.names, entry.getKey());
            if (column < 0) {
                throw new IllegalArgumentException("at(" + entry.getKey()
                        + ") does not name a regressor of the last model\nr(198);");
            }
            mean[column] = entry.getValue();
        }
        return new double[][]{mean};
    }

    /** The marginal effects implied by {@code params} at the given evaluation points. */
    private static double[] effectsAt(ModelFit fit, Design d, double[] params,
                                      double[][] points, MarginsSpec spec) {
        int k = numberOfEffects(fit, d);
        double[] effects = new double[k];
        if (points.length == 0) return effects;

        if (fit.isOrdered() || fit.isMultiEquation()) {
            int outcomeIndex = resolveOutcome(fit, spec.outcome);
            for (double[] x : points) {
                double[] partial = categoricalEffects(fit, d, params, x, outcomeIndex, k);
                for (int m = 0; m < k; m++) effects[m] += partial[m];
            }
        } else {
            ModelFit.ResponseFunction f = fit.response();
            for (double[] x : points) {
                double[] partial = singleIndexEffects(fit, d, params, x, f, k);
                for (int m = 0; m < k; m++) effects[m] += partial[m];
            }
        }

        for (int m = 0; m < k; m++) effects[m] /= points.length;
        return effects;
    }

    /** Effects on {@code E[y|x]} for a model with one linear index. */
    private static double[] singleIndexEffects(ModelFit fit, Design d, double[] beta, double[] x,
                                               ModelFit.ResponseFunction f, int k) {
        double[] effects = new double[k];
        double eta = dot(beta, x, d.p);

        for (int m = 0; m < k; m++) {
            if (d.matrix.isPureIndicator(m)) {
                // A discrete change: turn this level on, its siblings off, and compare
                // with the base level where all of them are zero.
                List<Integer> siblings = siblingsOf(d, m);
                double etaBase = eta;
                for (int j : siblings) etaBase -= beta[j] * x[j];
                effects[m] = f.mean(etaBase + beta[m]) - f.mean(etaBase);
            } else {
                effects[m] = f.derivative(eta) * beta[m];
            }
        }
        return effects;
    }

    /** Effects on the probability of one outcome of an ordered or multinomial model. */
    private static double[] categoricalEffects(ModelFit fit, Design d, double[] params, double[] x,
                                               int outcomeIndex, int k) {
        double[] effects = new double[k];
        double[] base = probabilitiesAtPoint(fit, d, params, x);

        for (int m = 0; m < k; m++) {
            if (d.matrix.isPureIndicator(m)) {
                List<Integer> siblings = siblingsOf(d, m);
                double[] on = Arrays.copyOf(x, x.length);
                double[] off = Arrays.copyOf(x, x.length);
                for (int j : siblings) {
                    on[j] = (j == m) ? 1.0 : 0.0;
                    off[j] = 0.0;
                }
                effects[m] = probabilitiesAtPoint(fit, d, params, on)[outcomeIndex]
                        - probabilitiesAtPoint(fit, d, params, off)[outcomeIndex];
            } else {
                // The derivative of a multi-outcome probability has no compact closed
                // form once factor blocks are involved, so it is taken numerically in the
                // regressor, at a step scaled to the regressor's own magnitude.
                double step = 1e-5 * Math.max(1.0, Math.abs(x[m]));
                double[] plus = Arrays.copyOf(x, x.length);
                double[] minus = Arrays.copyOf(x, x.length);
                plus[m] += step;
                minus[m] -= step;
                effects[m] = (probabilitiesAtPoint(fit, d, params, plus)[outcomeIndex]
                        - probabilitiesAtPoint(fit, d, params, minus)[outcomeIndex]) / (2.0 * step);
            }
        }
        return effects;
    }

    /** Outcome probabilities at an arbitrary regressor vector rather than an observation. */
    private static double[] probabilitiesAtPoint(ModelFit fit, Design d, double[] params, double[] x) {
        int categories = fit.outcomeCount();
        double[] p = new double[categories];

        if (fit.isOrdered()) {
            int k = d.p;
            double xb = dot(params, x, k);
            int cuts = categories - 1;
            for (int m = 0; m < categories; m++) {
                double upper = (m < cuts) ? orderedCdf(fit, params[k + m] - xb) : 1.0;
                double lower = (m > 0) ? orderedCdf(fit, params[k + m - 1] - xb) : 0.0;
                p[m] = Math.max(0.0, upper - lower);
            }
            return p;
        }

        int block = d.p;
        int equations = categories - 1;
        double[] eta = new double[equations];
        double maxEta = 0.0;
        for (int e = 0; e < equations; e++) {
            double acc = 0.0;
            for (int j = 0; j < block; j++) acc += params[e * block + j] * x[j];
            eta[e] = acc;
            maxEta = Math.max(maxEta, acc);
        }
        double denom = Math.exp(-maxEta);
        for (int e = 0; e < equations; e++) denom += Math.exp(eta[e] - maxEta);

        int cursor = 0;
        for (int m = 0; m < categories; m++) {
            if (m == fit.baseOutcomeIndex) {
                p[m] = Math.exp(-maxEta) / denom;
            } else {
                p[m] = Math.exp(eta[cursor] - maxEta) / denom;
                cursor++;
            }
        }
        return p;
    }

    /** Columns belonging to the same factor as column {@code m}, itself included. */
    private static List<Integer> siblingsOf(Design d, int m) {
        List<Integer> out = new ArrayList<>();
        String term = d.matrix.getColumnTermKey(m);
        for (int j = 0; j < d.matrix.getColumnCount(); j++) {
            if (d.matrix.isPureIndicator(j) && d.matrix.getColumnTermKey(j).equals(term)) {
                out.add(j);
            }
        }
        return out;
    }

    // =====================================================================
    // lincom
    // =====================================================================

    /** A linear combination of coefficients, with its delta-method standard error. */
    public static class Combination {
        public double estimate;
        public double stdError;
        public double statistic;
        public double pValue;
        public double ciLow;
        public double ciHigh;
        public boolean normalInference;
        public int dfResidual;
    }

    /**
     * Evaluates {@code weights' b} and its standard error from the estimated covariance
     * matrix. The inference follows the model: z for a maximum-likelihood fit, t for a
     * least-squares one.
     */
    public static Combination linearCombination(ModelFit fit, double[] weights) {
        RegressionResult r = fit.result;
        double[] b = r.getCoefficients();
        if (weights.length != b.length) {
            throw new IllegalArgumentException("the combination does not match the parameter vector");
        }

        double estimate = 0.0;
        for (int i = 0; i < b.length; i++) estimate += weights[i] * b[i];
        double variance = LinAlg.quadraticForm(weights, r.getCovMatrix());

        Combination c = new Combination();
        c.estimate = estimate;
        c.stdError = (variance > 0) ? Math.sqrt(variance) : 0.0;
        c.normalInference = r.isUseNormalInference();
        c.dfResidual = r.getDfResidual();
        c.statistic = (c.stdError > 1e-14) ? estimate / c.stdError : 0.0;

        if (c.normalInference) {
            c.pValue = LinAlg.normalTwoSidedPval(c.statistic);
            double crit = LinAlg.normalInverseCdf(0.975);
            c.ciLow = estimate - crit * c.stdError;
            c.ciHigh = estimate + crit * c.stdError;
        } else {
            c.pValue = JavaStatEngine.studentTPval(c.statistic, c.dfResidual);
            double crit = JavaStatEngine.studentTCrit(0.05, c.dfResidual);
            c.ciLow = estimate - crit * c.stdError;
            c.ciHigh = estimate + crit * c.stdError;
        }
        return c;
    }

    // =====================================================================
    // estat ic
    // =====================================================================

    /** Akaike and Schwarz information criteria. */
    public static class InformationCriteria {
        public int nObs;
        public double logLikelihoodNull;
        public double logLikelihood;
        public int dfModel;
        public double aic;
        public double bic;
    }

    /**
     * Information criteria for the last fit.
     *
     * <p>A least-squares fit has no likelihood stored, so its Gaussian log-likelihood is
     * reconstructed from the residual sum of squares — the same value Stata reports, and
     * the reason {@code estat ic} works after {@code regress} at all.
     */
    public static InformationCriteria informationCriteria(ModelFit fit) {
        RegressionResult r = fit.result;
        InformationCriteria ic = new InformationCriteria();
        ic.nObs = r.getNObs();

        double ll = r.getExtraStat("ll", Double.NaN);
        if (Double.isNaN(ll)) {
            if (!isLinear(fit)) {
                throw new IllegalStateException(
                        "the last estimates record no log likelihood\nr(321);");
            }
            double n = r.getNObs();
            double rss = r.getSsResidual();
            if (!(rss > 0) || n <= 0) {
                throw new IllegalStateException("cannot compute a log likelihood\nr(321);");
            }
            ll = -0.5 * n * (Math.log(2.0 * Math.PI) + Math.log(rss / n) + 1.0);
        }

        // Parameters: the estimated coefficients plus, for a linear model, the variance.
        int params = r.getCoefficients().length + (isLinear(fit) ? 1 : 0)
                + (int) r.getExtraStat("k_extra", 0);
        ic.logLikelihood = ll;
        ic.logLikelihoodNull = r.getExtraStat("ll_0", Double.NaN);
        ic.dfModel = params;
        ic.aic = -2.0 * ll + 2.0 * params;
        ic.bic = -2.0 * ll + Math.log(Math.max(1, ic.nObs)) * params;
        return ic;
    }

    // =====================================================================
    // Small helpers
    // =====================================================================

    private static double dot(double[] a, double[] b, int length) {
        double acc = 0.0;
        for (int i = 0; i < length; i++) acc += a[i] * b[i];
        return acc;
    }

    private static int countTrue(boolean[] mask) {
        int c = 0;
        for (boolean b : mask) if (b) c++;
        return c;
    }

    /** Index of {@code name} in a coefficient-name list, ignoring case. */
    public static int indexOfName(List<String> names, String name) {
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).equalsIgnoreCase(name)) return i;
        }
        return -1;
    }

    private static String sortableKey(double v) {
        return Double.isNaN(v) ? "" : String.format(Locale.US, "%020.6f", v);
    }

    private static String displayKey(Series s, String key) {
        if (!s.isNumeric()) return key;
        try {
            double v = Double.parseDouble(key);
            String label = s.getMeta().getLabelForValue(v);
            if (label != null && !label.isEmpty()) return label;
            return trim(v);
        } catch (NumberFormatException e) {
            return key;
        }
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.format(Locale.US, "%g", v);
    }
}
