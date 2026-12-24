package com.ccs.statisticstudio.engine;

import java.util.function.DoubleUnaryOperator;

/**
 * Power of the common tests, and what follows from it: the sample a study needs and the
 * smallest effect it can detect.
 *
 * <p>Each design only knows its power at given group sizes. The other two questions are
 * answered by searching on that, so they cannot disagree with it.
 */
public final class PowerAnalysis {

    /** Beyond this many observations per group the answer is "out of reach". */
    public static final int MAX_N = 100_000_000;

    private PowerAnalysis() {
    }

    /** A test, its significance level and the effect it is meant to detect. */
    public interface Design {
        /** Number of groups the sample is divided into. */
        int groups();

        /** Fewest observations in the first group at which the test exists. */
        int minimum();

        /** Power at {@code n[g]} observations in group g. */
        double power(int[] n);
    }

    // ------------------------------------------------------------------ designs

    /** One mean against a constant, or the mean of paired differences; {@code d} is in SDs. */
    public static Design oneMean(double d, double alpha, boolean oneSided) {
        return new Design() {
            @Override
            public int groups() {
                return 1;
            }

            @Override
            public int minimum() {
                return 2;
            }

            @Override
            public double power(int[] n) {
                return tPower(n[0] - 1.0, Math.abs(d) * Math.sqrt(n[0]), alpha, oneSided);
            }
        };
    }

    /** Two independent means with their standard deviations; unequal ones use Satterthwaite. */
    public static Design twoMeans(double diff, double sd1, double sd2, double alpha, boolean oneSided) {
        return new Design() {
            @Override
            public int groups() {
                return 2;
            }

            @Override
            public int minimum() {
                return 2;
            }

            @Override
            public double power(int[] n) {
                double v1 = sd1 * sd1 / n[0];
                double v2 = sd2 * sd2 / n[1];
                double df = sd1 == sd2 ? n[0] + n[1] - 2.0
                        : (v1 + v2) * (v1 + v2) / (v1 * v1 / (n[0] - 1.0) + v2 * v2 / (n[1] - 1.0));
                double se = sd1 == sd2 ? sd1 * Math.sqrt(1.0 / n[0] + 1.0 / n[1]) : Math.sqrt(v1 + v2);
                return tPower(df, Math.abs(diff) / se, alpha, oneSided);
            }
        };
    }

    private static double tPower(double df, double delta, double alpha, boolean oneSided) {
        double crit = Distributions.invt(df, 1 - (oneSided ? alpha : alpha / 2));
        double power = Noncentral.tTail(df, delta, crit);
        return oneSided ? power : power + Noncentral.t(df, delta, -crit);
    }

    /** One proportion against a constant, score test. */
    public static Design oneProportion(double p0, double pa, double alpha, boolean oneSided) {
        return new Design() {
            @Override
            public int groups() {
                return 1;
            }

            @Override
            public int minimum() {
                return 1;
            }

            @Override
            public double power(int[] n) {
                double s0 = Math.sqrt(p0 * (1 - p0) / n[0]);
                double sa = Math.sqrt(pa * (1 - pa) / n[0]);
                return zPower(Math.abs(pa - p0), s0, sa, alpha, oneSided);
            }
        };
    }

    /** Two independent proportions, Pearson's chi-squared test. */
    public static Design twoProportions(double p1, double p2, double alpha, boolean oneSided) {
        return new Design() {
            @Override
            public int groups() {
                return 2;
            }

            @Override
            public int minimum() {
                return 1;
            }

            @Override
            public double power(int[] n) {
                double pooled = (n[0] * p1 + n[1] * p2) / ((double) n[0] + n[1]);
                double s0 = Math.sqrt(pooled * (1 - pooled) * (1.0 / n[0] + 1.0 / n[1]));
                double sa = Math.sqrt(p1 * (1 - p1) / n[0] + p2 * (1 - p2) / n[1]);
                return zPower(Math.abs(p2 - p1), s0, sa, alpha, oneSided);
            }
        };
    }

    private static double zPower(double diff, double seNull, double seAlt, double alpha, boolean oneSided) {
        double z = LinAlg.normalInverseCdf(1 - (oneSided ? alpha : alpha / 2));
        if (seAlt == 0) return diff > z * seNull ? 1 : 0;
        double power = LinAlg.normalCdf((diff - z * seNull) / seAlt);
        return oneSided ? power : power + LinAlg.normalCdf((-diff - z * seNull) / seAlt);
    }

    /** A correlation against a constant, Fisher's transformation. */
    public static Design correlation(double r0, double ra, double alpha, boolean oneSided) {
        double shift = Math.abs(atanh(ra) - atanh(r0));
        return new Design() {
            @Override
            public int groups() {
                return 1;
            }

            @Override
            public int minimum() {
                return 4;
            }

            @Override
            public double power(int[] n) {
                double se = 1 / Math.sqrt(n[0] - 3.0);
                return zPower(shift, se, se, alpha, oneSided);
            }
        };
    }

    private static double atanh(double r) {
        return 0.5 * Math.log((1 + r) / (1 - r));
    }

    /** Several means with a common within-group variance, equal groups or not. */
    public static Design means(double[] means, double errorVariance, double alpha) {
        return new Design() {
            @Override
            public int groups() {
                return means.length;
            }

            @Override
            public int minimum() {
                return 2;
            }

            @Override
            public double power(int[] n) {
                double total = 0;
                double grand = 0;
                for (int g = 0; g < means.length; g++) {
                    total += n[g];
                    grand += n[g] * means[g];
                }
                grand /= total;
                double lambda = 0;
                for (int g = 0; g < means.length; g++) {
                    lambda += n[g] * (means[g] - grand) * (means[g] - grand) / errorVariance;
                }
                double df1 = means.length - 1.0;
                double df2 = total - means.length;
                return Noncentral.fTail(df1, df2, lambda, Distributions.invftail(df1, df2, alpha));
            }
        };
    }

    /** Two survival curves by the log-rank test, Freedman's method: the shares alive at the end. */
    public static Design logrank(double s1, double s2, double alpha, boolean oneSided) {
        double hr = Math.log(s2) / Math.log(s1);
        return new Design() {
            @Override
            public int groups() {
                return 2;
            }

            @Override
            public int minimum() {
                return 1;
            }

            @Override
            public double power(int[] n) {
                double ratio = (double) n[1] / n[0];
                double events = n[0] * (1 - s1) + n[1] * (1 - s2);
                double shift = Math.sqrt(events * ratio) * Math.abs(1 - hr) / (1 + ratio * hr);
                return zPower(shift, 1, 1, alpha, oneSided);
            }
        };
    }

    // ------------------------------------------------------------------ searches

    /** Group sizes with {@code n1} in the first group and {@code ratio} times as many in the others. */
    public static int[] sizes(int groups, int n1, double ratio) {
        int[] n = new int[groups];
        n[0] = n1;
        for (int g = 1; g < groups; g++) n[g] = (int) Math.min(Integer.MAX_VALUE / 4, Math.ceil(n1 * ratio - 1e-9));
        return n;
    }

    public static double power(Design d, int n1, double ratio) {
        return d.power(sizes(d.groups(), n1, ratio));
    }

    /** Fewest observations in the first group that reach {@code power}, or -1 beyond {@link #MAX_N}. */
    public static int sampleSize(Design d, double power, double ratio) {
        int lo = d.minimum() - 1;
        if (d.groups() > 1) while (sizes(d.groups(), lo + 1, ratio)[1] < d.minimum()) lo++;
        int hi = Math.max(lo + 1, 8);
        while (power(d, hi, ratio) < power) {
            lo = hi;
            if (hi >= MAX_N) return -1;
            hi = Math.min(MAX_N, hi * 2);
        }
        while (hi - lo > 1) {
            int mid = lo + (hi - lo) / 2;
            if (power(d, mid, ratio) >= power) hi = mid;
            else lo = mid;
        }
        return hi;
    }

    /**
     * The smallest value in {@code (from, to]} at which {@code powerAt} reaches the target,
     * assuming that it grows; NaN when it never does.
     */
    public static double detectable(DoubleUnaryOperator powerAt, double power, double from, double to) {
        double lo = from;
        double hi = to;
        if (Double.isInfinite(to)) {
            double step = 1;
            hi = from + step;
            for (int i = 0; i < 200 && !(powerAt.applyAsDouble(hi) >= power); i++) {
                step *= 2;
                hi = from + step;
            }
        }
        if (!(powerAt.applyAsDouble(hi) >= power)) return Double.NaN;
        for (int i = 0; i < 100 && hi - lo > 1e-10 * Math.max(1e-6, Math.abs(hi)); i++) {
            double mid = (lo + hi) / 2;
            if (powerAt.applyAsDouble(mid) >= power) hi = mid;
            else lo = mid;
        }
        return hi;
    }

    // ------------------------------------------------------------------ precision

    /**
     * Sample needed to know a share to within {@code margin} either way.
     *
     * @param population size of the population sampled from, or NaN when it is very large
     */
    public static long sampleForShare(double p, double margin, double level, double population) {
        double z = LinAlg.normalInverseCdf(0.5 + level / 2);
        double n = z * z * p * (1 - p) / (margin * margin);
        if (!Double.isNaN(population)) n = n / (1 + (n - 1) / population);
        return (long) Math.ceil(n - 1e-9);
    }

    /** Sample needed for a confidence interval of a mean no wider than {@code margin} either way. */
    public static int sampleForMean(double sd, double margin, double level) {
        int lo = 1;
        int hi = 2;
        while (meanMargin(sd, hi, level) > margin) {
            lo = hi;
            if (hi >= MAX_N) return -1;
            hi = Math.min(MAX_N, hi * 2);
        }
        while (hi - lo > 1) {
            int mid = lo + (hi - lo) / 2;
            if (meanMargin(sd, mid, level) <= margin) hi = mid;
            else lo = mid;
        }
        return hi;
    }

    /** Half the width of the confidence interval of a mean. */
    public static double meanMargin(double sd, int n, double level) {
        return Distributions.invt(n - 1.0, 0.5 + level / 2) * sd / Math.sqrt(n);
    }

    /** Half the width of the interval of a share, with an optional finite population. */
    public static double shareMargin(double p, double n, double level, double population) {
        double fpc = Double.isNaN(population) ? 1 : Math.max(0, (population - n) / (population - 1));
        return LinAlg.normalInverseCdf(0.5 + level / 2) * Math.sqrt(p * (1 - p) / n * fpc);
    }
}
