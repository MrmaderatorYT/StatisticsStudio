package com.ccs.statisticstudio.engine;

/** Student's t tests on plain arrays, at any confidence level. */
public final class TTests {

    /** What is assumed about the spread of two groups. */
    public enum Variance {
        EQUAL, SATTERTHWAITE, WELCH
    }

    private TTests() {
    }

    public static TTestResult oneSample(String name, double[] v, double mu0, double level) {
        double[] m = moments(v);
        double se = m[1] / Math.sqrt(v.length);
        double df = v.length - 1.0;
        double diff = m[0] - mu0;
        double half = critical(df, level) * se;
        double t = statistic(diff, se);
        return new TTestResult(name, v.length, m[0], se, m[1], m[0] - half, m[0] + half, mu0,
                diff, se, diff - half, diff + half, t, df,
                JavaStatEngine.studentTCdf(t, df), JavaStatEngine.studentTPval(t, df),
                1 - JavaStatEngine.studentTCdf(t, df)).withLevel(level);
    }

    public static TTestResult twoSample(String name, String groupVar, String label1, String label2,
                                        double[] a, double[] b, Variance variance, double level) {
        double[] m1 = moments(a);
        double[] m2 = moments(b);
        double v1 = m1[1] * m1[1] / a.length;
        double v2 = m2[1] * m2[1] / b.length;
        double se;
        double df = a.length + b.length - 2.0;
        if (variance == Variance.EQUAL) {
            double pooled = ((a.length - 1) * m1[1] * m1[1] + (b.length - 1) * m2[1] * m2[1]) / df;
            se = Math.sqrt(pooled * (1.0 / a.length + 1.0 / b.length));
        } else {
            se = Math.sqrt(v1 + v2);
            double square = (v1 + v2) * (v1 + v2);
            if (square > 0) {
                df = variance == Variance.SATTERTHWAITE
                        ? square / (v1 * v1 / (a.length - 1) + v2 * v2 / (b.length - 1))
                        : square / (v1 * v1 / (a.length + 1) + v2 * v2 / (b.length + 1)) - 2;
            }
        }
        return combine(name, groupVar, label1, label2, variance != Variance.EQUAL, a.length, m1, b.length, m2,
                m1[0] - m2[0], se, df, level).withLevel(level);
    }

    /** The same subjects measured twice: a test of the mean difference {@code a - b}. */
    public static TTestResult paired(String name1, String name2, double[] a, double[] b, double level) {
        double[] d = new double[a.length];
        for (int i = 0; i < d.length; i++) d[i] = a[i] - b[i];
        double[] m = moments(d);
        return combine(name1, null, name1, name2, false, a.length, moments(a), b.length, moments(b),
                m[0], m[1] / Math.sqrt(d.length), d.length - 1.0, level).withLevel(level).asPaired();
    }

    private static TTestResult combine(String name, String groupVar, String label1, String label2, boolean unequal,
                                       int n1, double[] m1, int n2, double[] m2, double diff, double se, double df,
                                       double level) {
        double half1 = critical(n1 - 1.0, level) * m1[1] / Math.sqrt(n1);
        double half2 = critical(n2 - 1.0, level) * m2[1] / Math.sqrt(n2);
        double half = critical(df, level) * se;
        double t = statistic(diff, se);
        return new TTestResult(name, groupVar, label1, label2, unequal,
                n1, m1[0], m1[1] / Math.sqrt(n1), m1[1], m1[0] - half1, m1[0] + half1,
                n2, m2[0], m2[1] / Math.sqrt(n2), m2[1], m2[0] - half2, m2[0] + half2,
                diff, se, diff - half, diff + half, t, df,
                JavaStatEngine.studentTCdf(t, df), JavaStatEngine.studentTPval(t, df),
                1 - JavaStatEngine.studentTCdf(t, df));
    }

    private static double critical(double df, double level) {
        return Distributions.invt(df, 0.5 + level / 2);
    }

    private static double statistic(double diff, double se) {
        if (se > 0) return diff / se;
        throw new IllegalArgumentException("the values do not vary, so there is nothing to test\nr(459);");
    }

    /** Mean and standard deviation. */
    static double[] moments(double[] v) {
        if (v.length == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        if (v.length < 2) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        double mean = 0;
        for (double x : v) mean += x;
        mean /= v.length;
        double ss = 0;
        for (double x : v) ss += (x - mean) * (x - mean);
        return new double[]{mean, Math.sqrt(ss / (v.length - 1))};
    }
}
