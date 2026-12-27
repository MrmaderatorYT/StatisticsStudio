package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Comparing every pair of groups without letting the number of comparisons create false finds. */
public final class MultipleComparisons {

    /** How the p-values and the intervals allow for the number of comparisons. */
    public enum Method {
        NONE("noadjust", "Unadjusted"), BONFERRONI("bonferroni", "Bonferroni"), SIDAK("sidak", "Sidak"),
        HOLM("holm", "Holm"), TUKEY("tukey", "Tukey"), SCHEFFE("scheffe", "Scheffe");

        public final String option;
        public final String title;

        Method(String option, String title) {
            this.option = option;
            this.title = title;
        }

        /** The method called {@code word}, or null; Stata's three-letter shortenings count. */
        public static Method parse(String word) {
            String w = word.trim().toLowerCase(Locale.ROOT);
            if (w.equals("none")) return NONE;
            for (Method m : values()) if (w.length() >= 3 && m.option.startsWith(w)) return m;
            return null;
        }
    }

    /** Group {@link #b} minus group {@link #a}. */
    public static final class Pair {
        public final int a;
        public final int b;
        public double difference;
        public double stdError;
        public double df;
        /** t or z of the difference. */
        public double statistic;
        public double p;
        public double low = Double.NaN;
        public double high = Double.NaN;

        Pair(int a, int b) {
            this.a = a;
            this.b = b;
        }
    }

    private MultipleComparisons() {
    }

    /**
     * Every pair of means.
     *
     * @param stats    mean, standard deviation and size of each group
     * @param unequal  take each pair's own spread (Welch; with Tukey this is Games-Howell)
     * @param level    confidence level as a share
     */
    public static List<Pair> means(List<double[]> stats, Method method, boolean unequal, double level) {
        int k = stats.size();
        double within = 0;
        double dfWithin = 0;
        for (double[] s : stats) {
            if (s[2] > 1) within += (s[2] - 1) * s[1] * s[1];
            dfWithin += s[2] - 1;
        }
        double pooled = within / dfWithin;
        List<Pair> pairs = new ArrayList<>();
        for (int a = 0; a < k; a++) {
            for (int b = a + 1; b < k; b++) {
                Pair p = new Pair(a, b);
                double[] x = stats.get(a);
                double[] y = stats.get(b);
                p.difference = y[0] - x[0];
                if (unequal) {
                    double u = x[1] * x[1] / x[2];
                    double v = y[1] * y[1] / y[2];
                    p.stdError = x[2] > 1 && y[2] > 1 ? Math.sqrt(u + v) : Double.NaN;
                    p.df = (u + v) * (u + v) / (u * u / (x[2] - 1) + v * v / (y[2] - 1));
                } else {
                    p.stdError = Math.sqrt(pooled * (1 / x[2] + 1 / y[2]));
                    p.df = dfWithin;
                }
                p.statistic = p.difference / p.stdError;
                p.p = 2 * Distributions.ttail(p.df, Math.abs(p.statistic));
                pairs.add(p);
            }
        }
        int m = pairs.size();
        double alpha = 1 - level;
        // Pairs that share their degrees of freedom share the Tukey bound, which is slow to find.
        double rangeDf = Double.NaN;
        double rangeCritical = Double.NaN;
        for (Pair p : pairs) {
            double t = Math.abs(p.statistic);
            double critical;
            switch (method) {
                case TUKEY:
                    if (Double.isNaN(t)) {
                        p.p = Double.NaN;
                        critical = Double.NaN;
                        break;
                    }
                    p.p = studentizedRangeTail(t * Math.sqrt(2), k, p.df);
                    if (p.df != rangeDf) {
                        rangeCritical = studentizedRangeCritical(alpha, k, p.df) / Math.sqrt(2);
                        rangeDf = p.df;
                    }
                    critical = rangeCritical;
                    break;
                case SCHEFFE:
                    p.p = Distributions.ftail(k - 1, p.df, t * t / (k - 1));
                    critical = Math.sqrt((k - 1) * Distributions.invftail(k - 1, p.df, alpha));
                    break;
                case BONFERRONI:
                    critical = Distributions.invttail(p.df, alpha / 2 / m);
                    break;
                case SIDAK:
                    critical = Distributions.invttail(p.df, (1 - Math.pow(level, 1.0 / m)) / 2);
                    break;
                case HOLM:
                    // Holm works step by step and has no intervals of its own.
                    critical = Double.NaN;
                    break;
                default:
                    critical = Distributions.invttail(p.df, alpha / 2);
            }
            p.low = p.difference - critical * p.stdError;
            p.high = p.difference + critical * p.stdError;
        }
        adjust(pairs, method);
        return pairs;
    }

    /**
     * Dunn's comparison of mean ranks, the follow-up to the Kruskal-Wallis test.
     *
     * @param groups the values of each group
     */
    public static List<Pair> ranks(List<double[]> groups, Method method) {
        int k = groups.size();
        int n = 0;
        for (double[] g : groups) n += g.length;
        double[][] all = new double[n][];
        int at = 0;
        for (int g = 0; g < k; g++) for (double v : groups.get(g)) all[at++] = new double[]{v, g};
        java.util.Arrays.sort(all, (x, y) -> Double.compare(x[0], y[0]));
        double[] rankSum = new double[k];
        double ties = 0;
        for (int i = 0; i < n; ) {
            int j = i;
            while (j < n && all[j][0] == all[i][0]) j++;
            double t = j - i;
            ties += t * t * t - t;
            for (int r = i; r < j; r++) rankSum[(int) all[r][1]] += (i + 1 + j) / 2.0;
            i = j;
        }
        double variance = n * (n + 1.0) / 12 - ties / (12 * (n - 1.0));
        List<Pair> pairs = new ArrayList<>();
        for (int a = 0; a < k; a++) {
            for (int b = a + 1; b < k; b++) {
                Pair p = new Pair(a, b);
                double na = groups.get(a).length;
                double nb = groups.get(b).length;
                p.difference = rankSum[b] / nb - rankSum[a] / na;
                p.stdError = Math.sqrt(variance * (1 / na + 1 / nb));
                p.statistic = p.difference / p.stdError;
                p.p = LinAlg.normalTwoSidedPval(p.statistic);
                pairs.add(p);
            }
        }
        adjust(pairs, method);
        return pairs;
    }

    private static void adjust(List<Pair> pairs, Method method) {
        double[] p = new double[pairs.size()];
        for (int i = 0; i < p.length; i++) p[i] = pairs.get(i).p;
        double[] q = adjust(p, method);
        for (int i = 0; i < p.length; i++) pairs.get(i).p = q[i];
    }

    /** P-values raised for their number. Tukey and Scheffe do not work from p-values and change nothing here. */
    public static double[] adjust(double[] p, Method method) {
        double[] q = p.clone();
        int m = 0;
        for (double v : p) if (!Double.isNaN(v)) m++;
        if (method == Method.BONFERRONI) {
            for (int i = 0; i < q.length; i++) q[i] = Math.min(1, m * p[i]);
        } else if (method == Method.SIDAK) {
            // -expm1(m log1p(-p)) keeps its digits for tiny p.
            for (int i = 0; i < q.length; i++) q[i] = -Math.expm1(m * Math.log1p(-p[i]));
        } else if (method == Method.HOLM) {
            Integer[] order = new Integer[p.length];
            for (int i = 0; i < order.length; i++) order[i] = i;
            // NaN sorts last, so it takes no place in the sequence.
            java.util.Arrays.sort(order, (x, y) -> Double.compare(p[x], p[y]));
            double running = 0;
            for (int i = 0; i < m; i++) {
                running = Math.max(running, Math.min(1, (m - i) * p[order[i]]));
                q[order[i]] = running;
            }
        }
        return q;
    }

    // ------------------------------------------------------------------ studentized range

    private static final double[] NODE = {0.0950125098376374, 0.2816035507792589, 0.4580167776572274,
            0.6178762444026438, 0.7554044083550030, 0.8656312023878318, 0.9445750230732326, 0.9894009349916499};
    private static final double[] WEIGHT = {0.1894506104550685, 0.1826034150449236, 0.1691565193950025,
            0.1495959888165767, 0.1246289712555339, 0.0951585116824928, 0.0622535239386479, 0.0271524594117541};

    private interface Curve {
        double at(double x);
    }

    private static double integrate(Curve f, double from, double to, int pieces) {
        double sum = 0;
        double half = (to - from) / pieces / 2;
        for (int i = 0; i < pieces; i++) {
            double mid = from + (2 * i + 1) * half;
            for (int j = 0; j < NODE.length; j++) {
                sum += WEIGHT[j] * (f.at(mid - half * NODE[j]) + f.at(mid + half * NODE[j]));
            }
        }
        return sum * half;
    }

    // The largest of the values runs over the same points every time, so what depends on it
    // alone is worked out once.
    private static final int PIECES = 12;
    private static final double REACH = 8;
    private static final double[] LARGEST = new double[2 * PIECES * NODE.length];
    private static final double[] LARGEST_CDF = new double[LARGEST.length];
    private static final double[] LARGEST_WEIGHT = new double[LARGEST.length];

    static {
        double half = REACH / PIECES;
        int at = 0;
        for (int i = 0; i < PIECES; i++) {
            for (int j = 0; j < NODE.length; j++) {
                for (int side = -1; side <= 1; side += 2) {
                    double z = -REACH + (2 * i + 1) * half + side * half * NODE[j];
                    LARGEST[at] = z;
                    LARGEST_CDF[at] = LinAlg.normalCdf(z);
                    LARGEST_WEIGHT[at++] = half * WEIGHT[j] * LinAlg.normalPdf(z);
                }
            }
        }
    }

    /** The chance that the range of {@code k} standard normal values exceeds {@code w}. */
    private static double rangeTail(double w, int k) {
        if (w <= 0) return 1;
        // Conditioning on the largest value z: the others all lie within w below it.
        double inside = 0;
        for (int i = 0; i < LARGEST.length; i++) {
            double span = LARGEST_CDF[i] - LinAlg.normalCdf(LARGEST[i] - w);
            if (span > 0) inside += LARGEST_WEIGHT[i] * Math.pow(span, k - 1);
        }
        return Math.min(1, Math.max(0, 1 - k * inside));
    }

    /** Upper tail of the studentized range of {@code k} means with {@code df} degrees of freedom. */
    public static double studentizedRangeTail(double q, int k, double df) {
        if (Double.isNaN(q) || Double.isNaN(df)) return Double.NaN;
        if (q <= 0) return 1;
        if (df > 25000) return rangeTail(q, k);
        // s is the estimated over the true standard deviation: df s^2 is chi-squared.
        double spread = 1 / Math.sqrt(2 * df);
        double from = Math.max(0, 1 - 9 * spread);
        double to = df < 5 ? 1 + 14 * spread : 1 + 9 * spread;
        double p = integrate(s -> s <= 0 ? 0 : 2 * df * s * Distributions.chi2den(df, df * s * s) * rangeTail(q * s, k),
                from, to, 6);
        return Math.min(1, Math.max(0, p));
    }

    /** The value the studentized range exceeds with probability {@code alpha}. */
    public static double studentizedRangeCritical(double alpha, int k, double df) {
        double low = 0;
        double high = 5;
        double below = 1 - alpha;
        double above = studentizedRangeTail(high, k, df) - alpha;
        while (above > 0 && high < 1e6) {
            low = high;
            below = above;
            high *= 2;
            above = studentizedRangeTail(high, k, df) - alpha;
        }
        // False position with the Illinois correction: a handful of steps instead of thirty halvings.
        double guess = high;
        int side = 0;
        for (int i = 0; i < 60 && high - low > 1e-8 * high; i++) {
            double last = guess;
            guess = (low * above - high * below) / (above - below);
            double miss = studentizedRangeTail(guess, k, df) - alpha;
            if (Math.abs(guess - last) < 1e-8 * guess || miss == 0) break;
            if (miss > 0) {
                low = guess;
                below = miss;
                if (side == 1) above /= 2;
                side = 1;
            } else {
                high = guess;
                above = miss;
                if (side == -1) below /= 2;
                side = -1;
            }
        }
        return guess;
    }
}
