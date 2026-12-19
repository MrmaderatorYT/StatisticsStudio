package com.ccs.statisticstudio.engine;

import java.util.Arrays;

/**
 * Numerical pieces shared by the replication-based variance estimators ({@code bootstrap},
 * {@code jackknife}) and by the descriptive-statistics commands ({@code tabstat},
 * {@code table}, {@code pwcorr}).
 *
 * <p>Everything here is pure arithmetic on arrays, so it can be unit-tested without a
 * dataset or an execution context.
 */
public final class Resampling {

    private Resampling() {
    }

    /**
     * Bootstrap covariance: {@code 1/(R-1) * sum (theta_r - mean)(theta_r - mean)'} over the
     * replications whose statistics are all non-missing.
     *
     * @param reps one row per replication, one column per statistic
     */
    public static double[][] bootstrapCov(double[][] reps) {
        return replicateCov(reps, false, Double.NaN);
    }

    /**
     * Jackknife covariance: {@code (n-1)/n * sum (theta_i - mean)(theta_i - mean)'} over the
     * leave-one-out replications.
     */
    public static double[][] jackknifeCov(double[][] reps) {
        return replicateCov(reps, true, Double.NaN);
    }

    private static double[][] replicateCov(double[][] reps, boolean jackknife, double unused) {
        int k = reps.length == 0 ? 0 : reps[0].length;
        double[] mean = new double[k];
        int used = 0;
        for (double[] r : reps) {
            if (!complete(r)) continue;
            used++;
            for (int j = 0; j < k; j++) mean[j] += r[j];
        }
        double[][] v = new double[k][k];
        if (used < 2) {
            for (double[] row : v) Arrays.fill(row, Double.NaN);
            return v;
        }
        for (int j = 0; j < k; j++) mean[j] /= used;
        for (double[] r : reps) {
            if (!complete(r)) continue;
            for (int a = 0; a < k; a++) {
                double da = r[a] - mean[a];
                for (int b = 0; b < k; b++) {
                    v[a][b] += da * (r[b] - mean[b]);
                }
            }
        }
        double scale = jackknife ? (used - 1.0) / used : 1.0 / (used - 1.0);
        for (int a = 0; a < k; a++) {
            for (int b = 0; b < k; b++) v[a][b] *= scale;
        }
        return v;
    }

    /** Number of replications with every statistic non-missing. */
    public static int completeCount(double[][] reps) {
        int c = 0;
        for (double[] r : reps) if (complete(r)) c++;
        return c;
    }

    private static boolean complete(double[] r) {
        for (double v : r) if (Double.isNaN(v) || Double.isInfinite(v)) return false;
        return true;
    }

    /**
     * Cameron-Gelbach-Miller two-way cluster covariance: {@code V1 + V2 - V12}, where each
     * term is a one-way cluster-robust covariance (already carrying its own small-sample
     * correction) for the first dimension, the second, and their intersection.
     */
    public static double[][] twoWayCombine(double[][] v1, double[][] v2, double[][] v12) {
        int p = v1.length;
        double[][] v = new double[p][p];
        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) {
                v[i][j] = v1[i][j] + v2[i][j] - v12[i][j];
            }
        }
        return v;
    }

    /**
     * Wald statistic {@code b' V^-1 b} for the first {@code k} coefficients, or NaN when
     * that block of {@code V} is singular.
     */
    public static double wald(double[] b, double[][] v, int k) {
        if (k <= 0) return Double.NaN;
        double[][] sub = new double[k][k];
        double[] bs = new double[k];
        for (int i = 0; i < k; i++) {
            bs[i] = b[i];
            System.arraycopy(v[i], 0, sub[i], 0, k);
        }
        double[][] inv = LinAlg.invert(sub);
        if (inv == null) return Double.NaN;
        return LinAlg.quadraticForm(bs, inv);
    }

    // =====================================================================
    // Descriptive statistics
    // =====================================================================

    /**
     * Percentile with the definition {@code summarize, detail} uses: with {@code P = n p/100},
     * the average of the two straddling order statistics when P is an integer, otherwise
     * the next order statistic up.
     *
     * @param sorted ascending, non-missing values
     */
    public static double percentile(double[] sorted, double p) {
        int n = sorted.length;
        if (n == 0) return Double.NaN;
        double pos = n * p / 100.0;
        int i = (int) Math.floor(pos);
        if (i <= 0) return sorted[0];
        if (i >= n) return sorted[n - 1];
        if (Math.abs(pos - i) < 1e-12) return (sorted[i - 1] + sorted[i]) / 2.0;
        return sorted[i];
    }

    /**
     * One named statistic of a sample, in the vocabulary of {@code tabstat}'s
     * {@code statistics()} option.
     *
     * @param sorted ascending, non-missing values
     * @return the value, NaN when undefined for this sample, or {@code null} for an unknown name
     */
    public static Double statistic(String name, double[] sorted) {
        int n = sorted.length;
        String s = canonicalStat(name);
        if (s == null) return null;
        if (s.equals("count")) return (double) n;
        if (n == 0) return s.equals("sum") ? 0.0 : Double.NaN;
        double sum = 0;
        for (double v : sorted) sum += v;
        double mean = sum / n;
        double m2 = 0, m3 = 0, m4 = 0;
        for (double v : sorted) {
            double d = v - mean;
            m2 += d * d;
            m3 += d * d * d;
            m4 += d * d * d * d;
        }
        double var = n > 1 ? m2 / (n - 1) : Double.NaN;
        switch (s) {
            case "mean": return mean;
            case "sum": return sum;
            case "max": return sorted[n - 1];
            case "min": return sorted[0];
            case "range": return sorted[n - 1] - sorted[0];
            case "sd": return Math.sqrt(var);
            case "variance": return var;
            case "cv": return Math.sqrt(var) / mean;
            case "semean": return Math.sqrt(var / n);
            case "skewness": {
                double mm2 = m2 / n;
                return (m3 / n) / Math.pow(mm2, 1.5);
            }
            case "kurtosis": {
                double mm2 = m2 / n;
                return (m4 / n) / (mm2 * mm2);
            }
            case "iqr": return percentile(sorted, 75) - percentile(sorted, 25);
            default:
                if (s.startsWith("p")) {
                    return percentile(sorted, Double.parseDouble(s.substring(1)));
                }
                return null;
        }
    }

    /** Maps the accepted spellings onto one canonical name, or {@code null} if unknown. */
    public static String canonicalStat(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT);
        switch (s) {
            case "mean": case "me": case "mea": return "mean";
            case "n": case "count": case "co": case "cou": case "coun": return "count";
            case "sum": case "su": return "sum";
            case "max": case "ma": return "max";
            case "min": case "mi": return "min";
            case "range": case "r": case "ra": case "ran": case "rang": return "range";
            case "sd": return "sd";
            case "variance": case "var": case "v": case "va": case "vari": return "variance";
            case "cv": return "cv";
            case "semean": case "sem": case "se(mean)": case "semea": return "semean";
            case "skewness": case "sk": case "skew": case "skewn": return "skewness";
            case "kurtosis": case "k": case "ku": case "kurt": case "kurto": return "kurtosis";
            case "median": case "med": case "p50": return "p50";
            case "iqr": return "iqr";
            default:
                if (s.matches("p(1|5|10|25|50|75|90|95|99)")) return s;
                return null;
        }
    }

    /** The column/row heading Stata 17 prints for a canonical statistic name. */
    public static String statLabel(String canonical) {
        switch (canonical) {
            case "mean": return "Mean";
            case "count": return "N";
            case "sum": return "Sum";
            case "max": return "Max";
            case "min": return "Min";
            case "range": return "Range";
            case "sd": return "SD";
            case "variance": return "Variance";
            case "cv": return "CV";
            case "semean": return "SE(mean)";
            case "skewness": return "Skewness";
            case "kurtosis": return "Kurtosis";
            case "iqr": return "IQR";
            default: return canonical;
        }
    }

    /** Pearson correlation of two equally long arrays, ignoring nothing. */
    public static double pearson(double[] x, double[] y) {
        int n = x.length;
        double mx = 0, my = 0;
        for (int i = 0; i < n; i++) {
            mx += x[i];
            my += y[i];
        }
        mx /= n;
        my /= n;
        double sxy = 0, sxx = 0, syy = 0;
        for (int i = 0; i < n; i++) {
            double dx = x[i] - mx, dy = y[i] - my;
            sxy += dx * dy;
            sxx += dx * dx;
            syy += dy * dy;
        }
        if (sxx <= 0 || syy <= 0) return Double.NaN;
        return sxy / Math.sqrt(sxx * syy);
    }

    /** Two-sided p-value of a Pearson correlation from {@code n} pairs (t with n-2 df). */
    public static double correlationPValue(double r, int n) {
        if (Double.isNaN(r) || n < 3) return Double.NaN;
        if (Math.abs(r) >= 1.0) return 0.0;
        double t = Math.abs(r) * Math.sqrt((n - 2.0) / (1.0 - r * r));
        return Math.min(1.0, 2.0 * Distributions.ttail(n - 2.0, t));
    }
}
