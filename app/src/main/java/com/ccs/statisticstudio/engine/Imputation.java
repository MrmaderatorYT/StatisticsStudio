package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Multiple imputation by chained equations: each incomplete variable is drawn from a model on
 * the others, in turn, several times over. The parameters of every model are drawn as well, so
 * the spread between imputations carries the full uncertainty about the missing values.
 */
public final class Imputation {

    /** How a variable is drawn. */
    public enum Method {
        /** Normal regression: any value on the line is possible. */
        REGRESS,
        /** Predictive mean matching: borrows a value seen in a similar row. */
        PMM,
        /** Logistic regression for a yes-or-no variable. */
        LOGIT
    }

    /** One incomplete variable. */
    public static final class Target {
        public final String name;
        public final Method method;
        /** Values with NaN where missing. */
        final double[] values;
        final int[] missing;
        final int[] observed;

        public Target(String name, Method method, double[] values) {
            this.name = name;
            this.method = method;
            this.values = values;
            List<Integer> gone = new ArrayList<>();
            List<Integer> seen = new ArrayList<>();
            for (int i = 0; i < values.length; i++) (Double.isNaN(values[i]) ? gone : seen).add(i);
            missing = gone.stream().mapToInt(Integer::intValue).toArray();
            observed = seen.stream().mapToInt(Integer::intValue).toArray();
        }

        public int missingCount() {
            return missing.length;
        }
    }

    private final List<Target> targets;
    private final double[][] complete;
    private final int neighbours;
    private final int n;
    private final Random random;
    private final Runnable check;

    /**
     * @param complete   columns of the predictors without missing values, no constant
     * @param neighbours how many similar rows predictive mean matching chooses from
     */
    public Imputation(List<Target> targets, double[][] complete, int neighbours, long seed, Runnable check) {
        this.targets = new ArrayList<>(targets);
        // The fullest variable first, so later ones lean on as few guesses as possible.
        this.targets.sort((a, b) -> Integer.compare(a.missing.length, b.missing.length));
        this.complete = complete;
        this.neighbours = neighbours;
        this.n = targets.get(0).values.length;
        this.random = new Random(seed);
        this.check = check;
    }

    /** One completed set of values: an array for each target, in the order they were given to {@code order}. */
    public double[][] draw(List<Target> order, int burnIn) {
        double[][] filled = new double[targets.size()][];
        for (int t = 0; t < filled.length; t++) {
            Target target = targets.get(t);
            filled[t] = target.values.clone();
            for (int i : target.missing) filled[t][i] = target.values[pick(target.observed)];
        }
        int rounds = targets.size() == 1 ? 1 : burnIn;
        for (int round = 0; round < rounds; round++) {
            for (int t = 0; t < filled.length; t++) {
                check.run();
                impute(t, filled);
            }
        }
        double[][] out = new double[order.size()][];
        for (int t = 0; t < out.length; t++) out[t] = filled[targets.indexOf(order.get(t))];
        return out;
    }

    private int pick(int[] from) {
        return from[random.nextInt(from.length)];
    }

    /** Predictors of target {@code t}, scaled, with the constant first and without repeats. */
    private double[][] design(int t, double[][] filled, int[] fitRows) {
        List<double[]> raw = new ArrayList<>(Arrays.asList(complete));
        for (int o = 0; o < filled.length; o++) if (o != t) raw.add(filled[o]);
        List<double[]> columns = new ArrayList<>();
        List<double[]> basis = new ArrayList<>();
        double[] one = new double[n];
        Arrays.fill(one, 1);
        raw.add(0, one);
        for (double[] c : raw) {
            double[] v = new double[n];
            double mean = 0;
            for (int i : fitRows) mean += c[i] / fitRows.length;
            double sd = 0;
            for (int i : fitRows) sd += (c[i] - mean) * (c[i] - mean) / fitRows.length;
            sd = Math.sqrt(sd);
            boolean constant = columns.isEmpty();
            if (!constant && !(sd > 1e-10 * Math.max(1, Math.abs(mean)))) continue;
            for (int i = 0; i < n; i++) v[i] = constant ? 1 : (c[i] - mean) / sd;
            // A column that repeats the others in the rows used for fitting is left out.
            double[] left = new double[fitRows.length];
            for (int i = 0; i < left.length; i++) left[i] = v[fitRows[i]];
            double before = norm(left);
            for (int pass = 0; pass < 2; pass++) {
                for (double[] b : basis) {
                    double dot = 0;
                    for (int i = 0; i < left.length; i++) dot += left[i] * b[i];
                    for (int i = 0; i < left.length; i++) left[i] -= dot * b[i];
                }
            }
            double after = norm(left);
            if (!(after > 1e-7 * before)) continue;
            for (int i = 0; i < left.length; i++) left[i] /= after;
            basis.add(left);
            columns.add(v);
        }
        return columns.toArray(new double[0][]);
    }

    private static double norm(double[] v) {
        double s = 0;
        for (double a : v) s += a * a;
        return Math.sqrt(s);
    }

    private void impute(int t, double[][] filled) {
        Target target = targets.get(t);
        if (target.missing.length == 0) return;
        double[][] x = design(t, filled, target.observed);
        int p = x.length;
        if (target.observed.length <= p + 1) {
            throw new IllegalArgumentException("too few observed values of " + target.name
                    + " for the number of predictors\nr(2001);");
        }
        if (target.method == Method.LOGIT) {
            logit(target, x, filled[t]);
            return;
        }
        double[][] xx = new double[p][p];
        double[] xy = new double[p];
        for (int i : target.observed) {
            for (int a = 0; a < p; a++) {
                xy[a] += x[a][i] * target.values[i];
                for (int b = 0; b <= a; b++) xx[a][b] += x[a][i] * x[b][i];
            }
        }
        mirror(xx);
        double[][] inverse = LinAlg.invert(xx);
        double[] beta = LinAlg.multiply(inverse, xy);
        double rss = 0;
        for (int i : target.observed) {
            double e = target.values[i] - at(x, beta, i);
            rss += e * e;
        }
        int df = target.observed.length - p;
        double chi2 = 0;
        for (int i = 0; i < df; i++) {
            double z = random.nextGaussian();
            chi2 += z * z;
        }
        double sigma = Math.sqrt(rss / chi2);
        double[] drawn = around(beta, inverse, sigma);
        if (target.method == Method.REGRESS) {
            for (int i : target.missing) filled[t][i] = at(x, drawn, i) + sigma * random.nextGaussian();
            return;
        }
        // The nearest observed predictions lie side by side once sorted.
        int m = target.observed.length;
        double[][] near = new double[m][];
        for (int i = 0; i < m; i++) {
            int row = target.observed[i];
            near[i] = new double[]{at(x, beta, row), target.values[row]};
        }
        Arrays.sort(near, (a, b) -> Double.compare(a[0], b[0]));
        int k = Math.min(neighbours, m);
        for (int i : target.missing) {
            double wanted = at(x, drawn, i);
            int low = 0;
            int high = m;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (near[mid][0] < wanted) low = mid + 1;
                else high = mid;
            }
            int left = low;
            int right = low;
            while (right - left < k) {
                if (left == 0) right++;
                else if (right == m || wanted - near[left - 1][0] <= near[right][0] - wanted) left--;
                else right++;
            }
            filled[t][i] = near[left + random.nextInt(k)][1];
        }
    }

    private void logit(Target target, double[][] x, double[] out) {
        int p = x.length;
        double[] beta = new double[p];
        double[][] covariance = null;
        // A slight pull towards zero keeps the estimates finite when a predictor separates the outcome perfectly.
        double ridge = 0.05;
        for (int step = 0; step < 50; step++) {
            double[][] info = new double[p][p];
            double[] score = new double[p];
            for (int i : target.observed) {
                double q = 1 / (1 + Math.exp(-at(x, beta, i)));
                double w = q * (1 - q);
                for (int a = 0; a < p; a++) {
                    score[a] += x[a][i] * (target.values[i] - q);
                    for (int b = 0; b <= a; b++) info[a][b] += w * x[a][i] * x[b][i];
                }
            }
            for (int a = 1; a < p; a++) {
                info[a][a] += ridge;
                score[a] -= ridge * beta[a];
            }
            mirror(info);
            covariance = LinAlg.invert(info);
            double[] move = LinAlg.multiply(covariance, score);
            double largest = 0;
            for (double v : move) largest = Math.max(largest, Math.abs(v));
            double shorten = largest > 3 ? 3 / largest : 1;
            for (int a = 0; a < p; a++) beta[a] += shorten * move[a];
            if (largest < 1e-8) break;
        }
        double[] drawn = around(beta, covariance, 1);
        for (int i : target.missing) out[i] = random.nextDouble() < 1 / (1 + Math.exp(-at(x, drawn, i))) ? 1 : 0;
    }

    private static void mirror(double[][] lower) {
        for (int a = 0; a < lower.length; a++) for (int b = 0; b < a; b++) lower[b][a] = lower[a][b];
    }

    private static double at(double[][] x, double[] beta, int row) {
        double s = 0;
        for (int a = 0; a < beta.length; a++) s += x[a][row] * beta[a];
        return s;
    }

    /** A normal draw around {@code mean} with covariance {@code scale^2 * covariance}. */
    private double[] around(double[] mean, double[][] covariance, double scale) {
        int p = mean.length;
        double[][] l = new double[p][p];
        double[] out = mean.clone();
        double[] z = new double[p];
        for (int i = 0; i < p; i++) z[i] = random.nextGaussian();
        for (int i = 0; i < p; i++) {
            for (int j = 0; j <= i; j++) {
                double s = covariance[i][j];
                for (int k = 0; k < j; k++) s -= l[i][k] * l[j][k];
                l[i][j] = i == j ? Math.sqrt(Math.max(0, s)) : l[j][j] > 0 ? s / l[j][j] : 0;
                out[i] += scale * l[i][j] * z[j];
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ combining

    /** Results of one model on every completed dataset, combined by Rubin's rules. */
    public static final class Pooled {
        public double[] estimate;
        public double[][] covariance;
        public double[] stdError;
        /** Degrees of freedom of each estimate. */
        public double[] df;
        /** Relative increase in variance due to the missing values. */
        public double[] increase;
        /** Fraction of the information lost with the missing values. */
        public double[] lost;
    }

    /**
     * @param estimates   coefficients of each fit
     * @param covariances their covariance matrices
     * @param dfComplete  degrees of freedom the complete data would have, infinite for z-based models
     */
    public static Pooled pool(List<double[]> estimates, List<double[][]> covariances, double dfComplete) {
        int m = estimates.size();
        int k = estimates.get(0).length;
        Pooled r = new Pooled();
        r.estimate = new double[k];
        for (double[] e : estimates) for (int j = 0; j < k; j++) r.estimate[j] += e[j] / m;
        double[][] within = new double[k][k];
        double[][] between = new double[k][k];
        for (int s = 0; s < m; s++) {
            for (int i = 0; i < k; i++) {
                for (int j = 0; j < k; j++) {
                    within[i][j] += covariances.get(s)[i][j] / m;
                    between[i][j] += (estimates.get(s)[i] - r.estimate[i]) * (estimates.get(s)[j] - r.estimate[j])
                            / (m - 1);
                }
            }
        }
        r.covariance = new double[k][k];
        r.stdError = new double[k];
        r.df = new double[k];
        r.increase = new double[k];
        r.lost = new double[k];
        double more = 1 + 1.0 / m;
        for (int i = 0; i < k; i++) {
            for (int j = 0; j < k; j++) r.covariance[i][j] = within[i][j] + more * between[i][j];
            r.stdError[i] = Math.sqrt(r.covariance[i][i]);
            double extra = more * between[i][i];
            double share = r.covariance[i][i] > 0 ? extra / r.covariance[i][i] : 0;
            r.increase[i] = within[i][i] > 0 ? extra / within[i][i] : 0;
            double large = share > 1e-12 ? (m - 1) / (share * share) : Double.POSITIVE_INFINITY;
            if (Double.isInfinite(dfComplete)) {
                r.df[i] = large;
            } else {
                // Barnard and Rubin: never more than the complete data would give.
                double observed = (dfComplete + 1) / (dfComplete + 3) * dfComplete * (1 - share);
                r.df[i] = 1 / (1 / large + 1 / observed);
            }
            double q = r.increase[i];
            r.lost[i] = (q + (Double.isInfinite(r.df[i]) ? 0 : 2 / (r.df[i] + 3))) / (q + 1);
            if (share <= 1e-12) r.lost[i] = 0;
        }
        return r;
    }
}
