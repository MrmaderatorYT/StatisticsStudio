package com.ccs.statisticstudio.engine;

/**
 * How large an effect is, as opposed to how surprising: standardized differences, shares
 * of variance, and ratios of risks, each with a confidence interval.
 */
public final class EffectSizes {

    /** The usual verbal scale. The limits are Cohen's conventions, not laws of nature. */
    public enum Magnitude {
        NEGLIGIBLE, SMALL, MEDIUM, LARGE;

        static Magnitude of(double value, double small, double medium, double large) {
            double a = Math.abs(value);
            return a < small ? NEGLIGIBLE : a < medium ? SMALL : a < large ? MEDIUM : LARGE;
        }
    }

    /** A value with its confidence limits, which are NaN when there is no interval. */
    public static final class Estimate {
        public final double value;
        public final double low;
        public final double high;

        public Estimate(double value, double low, double high) {
            this.value = value;
            this.low = low;
            this.high = high;
        }

        Estimate times(double k) {
            return k >= 0 ? new Estimate(value * k, low * k, high * k) : new Estimate(value * k, high * k, low * k);
        }
    }

    private EffectSizes() {
    }

    public static Magnitude ofDifference(double d) {
        return Magnitude.of(d, 0.2, 0.5, 0.8);
    }

    public static Magnitude ofCorrelation(double r) {
        return Magnitude.of(r, 0.1, 0.3, 0.5);
    }

    /** For a share of variance such as eta-squared. */
    public static Magnitude ofShare(double share) {
        return Magnitude.of(share, 0.01, 0.06, 0.14);
    }

    /** Cramer's V means more in a larger table, so its scale depends on the shorter side. */
    public static Magnitude ofCramersV(double v, int rows, int cols) {
        return Magnitude.of(v * Math.sqrt(Math.max(1, Math.min(rows, cols) - 1)), 0.1, 0.3, 0.5);
    }

    // ------------------------------------------------------------------ two means

    /** Standardized differences between two independent groups. */
    public static final class TwoGroups {
        public Estimate cohen;
        public Estimate hedges;
        /** The difference in standard deviations of the first and of the second group. */
        public Estimate glass1;
        public Estimate glass2;
        public Estimate pointBiserial;
        public double pooledSd;
        public double df;
        public double t;
    }

    /** The factor that removes the small-sample bias of Cohen's d. */
    public static double hedgesCorrection(double df) {
        return Math.exp(JavaStatEngine.logGamma(df / 2) - JavaStatEngine.logGamma((df - 1) / 2)) / Math.sqrt(df / 2);
    }

    /** Difference {@code m1 - m2} on the scale of the standard deviation; {@code level} is e.g. 0.95. */
    public static TwoGroups twoGroups(int n1, double m1, double sd1, int n2, double m2, double sd2, double level) {
        TwoGroups r = new TwoGroups();
        r.df = n1 + n2 - 2.0;
        r.pooledSd = Math.sqrt(((n1 - 1) * sd1 * sd1 + (n2 - 1) * sd2 * sd2) / r.df);
        double scale = Math.sqrt(1.0 / n1 + 1.0 / n2);
        r.t = (m1 - m2) / (r.pooledSd * scale);
        double[] delta = noncentralityLimits(r.t, r.df, level);
        r.cohen = new Estimate((m1 - m2) / r.pooledSd, delta[0] * scale, delta[1] * scale);
        r.hedges = r.cohen.times(hedgesCorrection(r.df));
        r.glass1 = glass(m1 - m2, sd1, n1, scale, level);
        r.glass2 = glass(m1 - m2, sd2, n2, scale, level);
        r.pointBiserial = new Estimate(toCorrelation(r.t, r.df), toCorrelation(delta[0], r.df),
                toCorrelation(delta[1], r.df));
        return r;
    }

    private static Estimate glass(double diff, double sd, int n, double scale, double level) {
        if (!(sd > 0) || n < 2) return new Estimate(Double.NaN, Double.NaN, Double.NaN);
        double[] delta = noncentralityLimits(diff / (sd * scale), n - 1.0, level);
        return new Estimate(diff / sd, delta[0] * scale, delta[1] * scale);
    }

    private static double toCorrelation(double t, double df) {
        return t / Math.sqrt(t * t + df);
    }

    /** Mean of paired differences in units of their own standard deviation. */
    public static Estimate paired(int n, double meanDiff, double sdDiff, double level) {
        double t = meanDiff / (sdDiff / Math.sqrt(n));
        double[] delta = noncentralityLimits(t, n - 1.0, level);
        double k = 1 / Math.sqrt(n);
        return new Estimate(meanDiff / sdDiff, delta[0] * k, delta[1] * k);
    }

    private static double[] noncentralityLimits(double t, double df, double level) {
        if (Double.isNaN(t) || Double.isInfinite(t)) return new double[]{Double.NaN, Double.NaN};
        double tail = (1 - level) / 2;
        return new double[]{Noncentral.tNoncentrality(df, t, 1 - tail), Noncentral.tNoncentrality(df, t, tail)};
    }

    /**
     * How often a random member of the first group exceeds one of the second when both are
     * normal with the same spread and the means differ by {@code d}.
     */
    public static double superiority(double d) {
        return LinAlg.normalCdf(d / Math.sqrt(2));
    }

    // ------------------------------------------------------------------ several means

    /** Shares of the variance explained by a grouping. */
    public static final class Variance {
        public Estimate eta;
        public Estimate omega;
        public Estimate epsilon;
        public double f;
        public double p;
        public double df1;
        public double df2;
    }

    public static Variance variance(double ssBetween, double ssWithin, double df1, double df2, double level) {
        Variance r = new Variance();
        r.df1 = df1;
        r.df2 = df2;
        double msw = ssWithin / df2;
        double total = ssBetween + ssWithin;
        r.f = ssBetween / df1 / msw;
        r.p = Noncentral.fTail(df1, df2, 0, r.f);
        double tail = (1 - level) / 2;
        double lo = Noncentral.fNoncentrality(df1, df2, r.f, 1 - tail);
        double hi = Noncentral.fNoncentrality(df1, df2, r.f, tail);
        double n = df1 + df2 + 1;
        r.eta = new Estimate(ssBetween / total, lo / (lo + n), hi / (hi + n));
        // Omega- and epsilon-squared are functions of eta-squared, so are their limits.
        r.epsilon = new Estimate(epsilon(r.eta.value, df1, df2), Math.max(0, epsilon(r.eta.low, df1, df2)),
                Math.max(0, epsilon(r.eta.high, df1, df2)));
        r.omega = new Estimate(omega(r.eta.value, df1, df2), Math.max(0, omega(r.eta.low, df1, df2)),
                Math.max(0, omega(r.eta.high, df1, df2)));
        return r;
    }

    private static double epsilon(double eta, double df1, double df2) {
        return eta - df1 / df2 * (1 - eta);
    }

    private static double omega(double eta, double df1, double df2) {
        return (eta - df1 / df2 * (1 - eta)) / (1 + (1 - eta) / df2);
    }

    // ------------------------------------------------------------------ ranks

    /** Share of pairs in which the first group's value is larger, ties counted as half. */
    public static double superiority(double[] a, double[] b) {
        double[] all = new double[a.length + b.length];
        System.arraycopy(a, 0, all, 0, a.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        double[] ranks = Nonparametric.ranks(all);
        double sum = 0;
        for (int i = 0; i < a.length; i++) sum += ranks[i];
        return (sum - a.length * (a.length + 1.0) / 2) / ((double) a.length * b.length);
    }

    // ------------------------------------------------------------------ tables

    /** Comparisons of the risk of the second column between the two rows of a 2x2 table. */
    public static final class Risks {
        /** Share of the second column in the first and in the second row. */
        public double risk1;
        public double risk2;
        /** Second row minus the first, second row over the first. */
        public Estimate difference;
        public Estimate ratio;
        public Estimate oddsRatio;
        /** Whether a half was added to every cell because one of them was empty. */
        public boolean corrected;
    }

    /** {@code t} holds counts as {@code [row][column]}. */
    public static Risks risks(long[][] t, double level) {
        double z = LinAlg.normalInverseCdf(0.5 + level / 2);
        Risks r = new Risks();
        double n1 = t[0][0] + t[0][1];
        double n2 = t[1][0] + t[1][1];
        r.risk1 = t[0][1] / n1;
        r.risk2 = t[1][1] / n2;
        double diff = r.risk2 - r.risk1;
        double[] w1 = wilson(t[0][1], n1, z);
        double[] w2 = wilson(t[1][1], n2, z);
        // Newcombe's interval stays inside -1..1, unlike the one built on standard errors.
        r.difference = new Estimate(diff,
                diff - Math.sqrt(square(r.risk2 - w2[0]) + square(w1[1] - r.risk1)),
                diff + Math.sqrt(square(w2[1] - r.risk2) + square(r.risk1 - w1[0])));
        r.corrected = t[0][0] == 0 || t[0][1] == 0 || t[1][0] == 0 || t[1][1] == 0;
        double add = r.corrected ? 0.5 : 0;
        double a = t[0][0] + add;
        double b = t[0][1] + add;
        double c = t[1][0] + add;
        double d = t[1][1] + add;
        double rr = d / (c + d) / (b / (a + b));
        double seRr = Math.sqrt(1 / d - 1 / (c + d) + 1 / b - 1 / (a + b));
        r.ratio = new Estimate(rr, rr * Math.exp(-z * seRr), rr * Math.exp(z * seRr));
        double or = a * d / (b * c);
        double seOr = Math.sqrt(1 / a + 1 / b + 1 / c + 1 / d);
        r.oddsRatio = new Estimate(or, or * Math.exp(-z * seOr), or * Math.exp(z * seOr));
        return r;
    }

    /** Wilson's limits for a proportion. */
    public static double[] wilson(double hits, double n, double z) {
        double p = hits / n;
        double z2 = z * z;
        double mid = (p + z2 / (2 * n)) / (1 + z2 / n);
        double half = z / (1 + z2 / n) * Math.sqrt(p * (1 - p) / n + z2 / (4 * n * n));
        return new double[]{Math.max(0, mid - half), Math.min(1, mid + half)};
    }

    /** Limits of a correlation through Fisher's transformation. */
    public static Estimate correlation(double r, int n, double level) {
        if (n < 4 || Math.abs(r) >= 1) return new Estimate(r, Double.NaN, Double.NaN);
        double z = 0.5 * Math.log((1 + r) / (1 - r));
        double half = LinAlg.normalInverseCdf(0.5 + level / 2) / Math.sqrt(n - 3.0);
        return new Estimate(r, Math.tanh(z - half), Math.tanh(z + half));
    }

    private static double square(double v) {
        return v * v;
    }
}
