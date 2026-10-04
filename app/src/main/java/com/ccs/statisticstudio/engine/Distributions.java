package com.ccs.statisticstudio.engine;

/**
 * The probability distributions the expression language exposes.
 *
 * <p>Stata's naming is followed exactly, because the point of these is that an expression
 * copied out of a do-file behaves the same here. In particular {@code ttail} is the upper
 * tail and {@code t} is the cdf, {@code chi2tail} is upper while {@code chi2} is the cdf,
 * and the {@code inv*} functions invert the cdf rather than the tail — except
 * {@code invttail} and {@code invchi2tail}, which invert the tail, as they do in Stata.
 *
 * <p>The continuous distributions are built on the regularized incomplete beta and gamma
 * functions already in {@link JavaStatEngine}; the discrete ones sum terms in log space so
 * that a factorial of a few hundred does not overflow before it is divided away.
 */
public final class Distributions {

    private Distributions() {}

    // ---- Normal -----------------------------------------------------------------

    public static double normalDen(double z) {
        return LinAlg.normalPdf(z);
    }

    public static double normalDen(double x, double mean, double sd) {
        if (sd <= 0) return Double.NaN;
        return LinAlg.normalPdf((x - mean) / sd) / sd;
    }

    public static double normal(double z) {
        return LinAlg.normalCdf(z);
    }

    public static double invnormal(double p) {
        if (p <= 0 || p >= 1) return Double.NaN;
        return LinAlg.normalInverseCdf(p);
    }

    // ---- Student's t ------------------------------------------------------------

    public static double t(double df, double x) {
        if (df <= 0) return Double.NaN;
        return JavaStatEngine.studentTCdf(x, df);
    }

    public static double tden(double df, double x) {
        if (df <= 0) return Double.NaN;
        double logDen = JavaStatEngine.logGamma((df + 1) / 2.0)
                - JavaStatEngine.logGamma(df / 2.0)
                - 0.5 * Math.log(df * Math.PI)
                - ((df + 1) / 2.0) * Math.log1p(x * x / df);
        return Math.exp(logDen);
    }

    /** Upper tail: the probability that a t with {@code df} degrees exceeds {@code x}. */
    public static double ttail(double df, double x) {
        if (df <= 0) return Double.NaN;
        return 1.0 - JavaStatEngine.studentTCdf(x, df);
    }

    /** Inverts {@link #ttail}: the x with that much probability above it. */
    public static double invttail(double df, double p) {
        if (df <= 0 || p <= 0 || p >= 1) return Double.NaN;
        return solveIncreasing(x -> JavaStatEngine.studentTCdf(x, df), 1.0 - p, -1e4, 1e4);
    }

    public static double invt(double df, double p) {
        if (df <= 0 || p <= 0 || p >= 1) return Double.NaN;
        return solveIncreasing(x -> JavaStatEngine.studentTCdf(x, df), p, -1e4, 1e4);
    }

    // ---- F ----------------------------------------------------------------------

    public static double f(double df1, double df2, double x) {
        if (df1 <= 0 || df2 <= 0 || x <= 0) return (x <= 0) ? 0.0 : Double.NaN;
        return 1.0 - JavaStatEngine.fDistPval(x, df1, df2);
    }

    public static double fden(double df1, double df2, double x) {
        if (df1 <= 0 || df2 <= 0 || x <= 0) return (x <= 0) ? 0.0 : Double.NaN;
        double logDen = 0.5 * df1 * Math.log(df1) + 0.5 * df2 * Math.log(df2)
                + (0.5 * df1 - 1) * Math.log(x)
                - 0.5 * (df1 + df2) * Math.log(df2 + df1 * x)
                + JavaStatEngine.logGamma(0.5 * (df1 + df2))
                - JavaStatEngine.logGamma(0.5 * df1)
                - JavaStatEngine.logGamma(0.5 * df2);
        return Math.exp(logDen);
    }

    public static double ftail(double df1, double df2, double x) {
        if (df1 <= 0 || df2 <= 0) return Double.NaN;
        if (x <= 0) return 1.0;
        return JavaStatEngine.fDistPval(x, df1, df2);
    }

    public static double invftail(double df1, double df2, double p) {
        if (df1 <= 0 || df2 <= 0 || p <= 0 || p >= 1) return Double.NaN;
        return solveIncreasing(x -> 1.0 - JavaStatEngine.fDistPval(x, df1, df2), 1.0 - p, 0, 1e8);
    }

    public static double invf(double df1, double df2, double p) {
        if (df1 <= 0 || df2 <= 0 || p <= 0 || p >= 1) return Double.NaN;
        return solveIncreasing(x -> 1.0 - JavaStatEngine.fDistPval(x, df1, df2), p, 0, 1e8);
    }

    // ---- Chi-squared ------------------------------------------------------------

    public static double chi2(double df, double x) {
        if (df <= 0) return Double.NaN;
        if (x <= 0) return 0.0;
        return 1.0 - JavaStatEngine.chiSquarePVal(x, df);
    }

    public static double chi2den(double df, double x) {
        if (df <= 0 || x < 0) return Double.NaN;
        if (x == 0) return (df < 2) ? Double.POSITIVE_INFINITY : (df == 2 ? 0.5 : 0.0);
        double logDen = (0.5 * df - 1) * Math.log(x) - 0.5 * x
                - 0.5 * df * Math.log(2.0) - JavaStatEngine.logGamma(0.5 * df);
        return Math.exp(logDen);
    }

    public static double chi2tail(double df, double x) {
        if (df <= 0) return Double.NaN;
        if (x <= 0) return 1.0;
        return JavaStatEngine.chiSquarePVal(x, df);
    }

    public static double invchi2tail(double df, double p) {
        if (df <= 0 || p <= 0 || p >= 1) return Double.NaN;
        return solveIncreasing(x -> 1.0 - JavaStatEngine.chiSquarePVal(x, df), 1.0 - p, 0, 1e8);
    }

    public static double invchi2(double df, double p) {
        if (df <= 0 || p <= 0 || p >= 1) return Double.NaN;
        return solveIncreasing(x -> 1.0 - JavaStatEngine.chiSquarePVal(x, df), p, 0, 1e8);
    }

    // ---- Binomial ---------------------------------------------------------------

    /** Probability of exactly {@code k} successes in {@code n} trials. */
    public static double binomialp(double n, double k, double p) {
        if (n < 0 || k < 0 || k > n || p < 0 || p > 1) return Double.NaN;
        double kk = Math.rint(k);
        double nn = Math.rint(n);
        if (p == 0) return (kk == 0) ? 1.0 : 0.0;
        if (p == 1) return (kk == nn) ? 1.0 : 0.0;
        double logP = logChoose(nn, kk) + kk * Math.log(p) + (nn - kk) * Math.log1p(-p);
        return Math.exp(logP);
    }

    /** Probability of {@code k} or fewer successes. */
    public static double binomial(double n, double k, double p) {
        if (n < 0 || p < 0 || p > 1) return Double.NaN;
        double kk = Math.floor(k);
        if (kk < 0) return 0.0;
        if (kk >= n) return 1.0;
        double sum = 0;
        for (double i = 0; i <= kk; i++) {
            sum += binomialp(n, i, p);
        }
        return Math.min(sum, 1.0);
    }

    /** Probability of {@code k} or more successes. */
    public static double binomialtail(double n, double k, double p) {
        if (n < 0 || p < 0 || p > 1) return Double.NaN;
        double kk = Math.ceil(k);
        if (kk <= 0) return 1.0;
        if (kk > n) return 0.0;
        double sum = 0;
        for (double i = kk; i <= n; i++) {
            sum += binomialp(n, i, p);
        }
        return Math.min(sum, 1.0);
    }

    // ---- Poisson ----------------------------------------------------------------

    /** Probability of exactly {@code k} events when the mean is {@code m}. */
    public static double poissonp(double m, double k) {
        if (m < 0 || k < 0) return Double.NaN;
        double kk = Math.rint(k);
        return Math.exp(-m + kk * Math.log(m) - JavaStatEngine.logGamma(kk + 1));
    }

    /** Probability of {@code k} or fewer events. */
    public static double poisson(double m, double k) {
        if (m < 0) return Double.NaN;
        double kk = Math.floor(k);
        if (kk < 0) return 0.0;
        double sum = 0;
        for (double i = 0; i <= kk; i++) {
            sum += poissonp(m, i);
        }
        return Math.min(sum, 1.0);
    }

    /** Probability of {@code k} or more events. */
    public static double poissontail(double m, double k) {
        if (m < 0) return Double.NaN;
        double kk = Math.ceil(k);
        if (kk <= 0) return 1.0;
        return Math.max(0.0, 1.0 - poisson(m, kk - 1));
    }

    // ---- Gamma and beta ---------------------------------------------------------

    public static double gammap(double a, double x) {
        if (a <= 0 || x < 0) return Double.NaN;
        return 1.0 - JavaStatEngine.chiSquarePVal(2 * x, 2 * a);
    }

    public static double ibeta(double a, double b, double x) {
        if (a <= 0 || b <= 0) return Double.NaN;
        return JavaStatEngine.regularizedIncompleteBeta(a, b, x);
    }

    // ---- Shared -----------------------------------------------------------------

    private interface Cdf {
        double at(double x);
    }

    /**
     * Inverts a monotonically increasing cdf by bisection.
     *
     * <p>Slower than a closed-form approximation and far easier to be sure of: every one
     * of these functions is exact to the tolerance below, and none of them needs its own
     * series expansion.
     */
    private static double solveIncreasing(Cdf cdf, double target, double low, double high) {
        double lo = low;
        double hi = high;
        for (int i = 0; i < 200; i++) {
            double mid = 0.5 * (lo + hi);
            if (cdf.at(mid) < target) {
                lo = mid;
            } else {
                hi = mid;
            }
            if (hi - lo < 1e-10 * Math.max(1.0, Math.abs(hi))) break;
        }
        return 0.5 * (lo + hi);
    }

    private static double logChoose(double n, double k) {
        return JavaStatEngine.logGamma(n + 1)
                - JavaStatEngine.logGamma(k + 1)
                - JavaStatEngine.logGamma(n - k + 1);
    }
}
