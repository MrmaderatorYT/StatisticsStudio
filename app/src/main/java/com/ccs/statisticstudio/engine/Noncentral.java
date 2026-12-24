package com.ccs.statisticstudio.engine;

/**
 * The noncentral t and F distributions: what a test statistic follows when the effect is
 * real. Power is a tail of them, and the confidence interval of a standardized effect is
 * the set of effects under which the observed statistic would not be surprising.
 */
public final class Noncentral {

    /** Nodes and weights of the 8-point Gauss-Legendre rule on [-1, 1], positive half. */
    private static final double[] NODE = {0.1834346424956498, 0.5255324099163290, 0.7966664774136267,
            0.9602898564975363};
    private static final double[] WEIGHT = {0.3626837833783620, 0.3137066458778873, 0.2223810344533745,
            0.1012285362903763};

    private Noncentral() {
    }

    /** P(T &le; t) for a t with {@code df} degrees of freedom and noncentrality {@code delta}. */
    public static double t(double df, double delta, double t) {
        return integrate(df, delta, t, false);
    }

    /** P(T &gt; t), computed directly so that a small tail keeps its digits. */
    public static double tTail(double df, double delta, double t) {
        return integrate(df, delta, t, true);
    }

    /**
     * T = (Z + delta) / U with U = sqrt(chi2(df) / df), so P(T &le; t) is the mean of
     * Phi(t U - delta) over U, whose density is concentrated around one.
     */
    private static double integrate(double df, double delta, double t, boolean upper) {
        if (!(df > 0) || Double.isNaN(t) || Double.isNaN(delta)) return Double.NaN;
        double reach = 12 / Math.sqrt(2 * df);
        double from = Math.max(0, 1 - reach);
        double to = 1 + reach;
        int panels = (int) Math.max(48, Math.min(4000, Math.ceil((to - from) * Math.abs(t))));
        double half = (to - from) / panels / 2;
        double logC = Math.log(2) + df / 2 * Math.log(df / 2) - JavaStatEngine.logGamma(df / 2);
        double sum = 0;
        for (int k = 0; k < panels; k++) {
            double mid = from + (2 * k + 1) * half;
            for (int j = 0; j < NODE.length; j++) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    double u = mid + sign * NODE[j] * half;
                    double density = Math.exp(logC + (df - 1) * Math.log(u) - df * u * u / 2);
                    double z = t * u - delta;
                    sum += WEIGHT[j] * density * LinAlg.normalCdf(upper ? -z : z);
                }
            }
        }
        return Math.max(0, Math.min(1, sum * half));
    }

    /** P(F &le; x) for an F with noncentrality {@code lambda}. */
    public static double f(double df1, double df2, double lambda, double x) {
        return mixture(df1, df2, lambda, x, false);
    }

    public static double fTail(double df1, double df2, double lambda, double x) {
        return mixture(df1, df2, lambda, x, true);
    }

    /** A Poisson mixture of central distributions, summed outwards from its heaviest term. */
    private static double mixture(double df1, double df2, double lambda, double x, boolean upper) {
        if (!(df1 > 0) || !(df2 > 0) || !(lambda >= 0) || Double.isNaN(x)) return Double.NaN;
        if (x <= 0) return upper ? 1 : 0;
        double y = df1 * x / (df1 * x + df2);
        double rate = lambda / 2;
        int mode = (int) Math.floor(rate);
        double sum = 0;
        for (int direction = -1; direction <= 1; direction += 2) {
            for (int j = direction < 0 ? mode : mode + 1; j >= 0; j += direction) {
                double weight = rate == 0 ? (j == 0 ? 1 : 0)
                        : Math.exp(j * Math.log(rate) - rate - JavaStatEngine.logGamma(j + 1.0));
                if (weight < 1e-17 && j != mode) break;
                sum += weight * (upper ? JavaStatEngine.regularizedIncompleteBeta(df2 / 2, df1 / 2 + j, 1 - y)
                        : JavaStatEngine.regularizedIncompleteBeta(df1 / 2 + j, df2 / 2, y));
            }
        }
        return Math.max(0, Math.min(1, sum));
    }

    /** The noncentrality at which P(T &le; t) equals {@code p}. */
    public static double tNoncentrality(double df, double t, double p) {
        double step = 4 + Math.abs(t) * (0.5 + 8 / Math.sqrt(2 * df));
        double lo = t - step;
        double hi = t + step;
        // The probability falls as the noncentrality grows.
        for (int i = 0; i < 60 && t(df, lo, t) < p; i++) lo -= step;
        for (int i = 0; i < 60 && t(df, hi, t) > p; i++) hi += step;
        for (int i = 0; i < 80 && hi - lo > 1e-10 * Math.max(1, Math.abs(lo)); i++) {
            double mid = (lo + hi) / 2;
            if (t(df, mid, t) > p) lo = mid;
            else hi = mid;
        }
        return (lo + hi) / 2;
    }

    /** The noncentrality at which P(F &le; x) equals {@code p}; zero when even none is too much. */
    public static double fNoncentrality(double df1, double df2, double x, double p) {
        if (!(x > 0) || f(df1, df2, 0, x) <= p) return 0;
        double lo = 0;
        double hi = Math.max(10, 2 * df1 * x);
        for (int i = 0; i < 60 && f(df1, df2, hi, x) > p; i++) hi *= 2;
        for (int i = 0; i < 80 && hi - lo > 1e-10 * Math.max(1, hi); i++) {
            double mid = (lo + hi) / 2;
            if (f(df1, df2, mid, x) > p) lo = mid;
            else hi = mid;
        }
        return (lo + hi) / 2;
    }
}
