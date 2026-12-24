package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Time until an event when some observations end before it: Kaplan-Meier curves, tests that
 * compare them, and Cox's proportional-hazards regression.
 */
public final class Survival {

    private Survival() {
    }

    // ------------------------------------------------------------------ Kaplan-Meier

    /** The survivor function, one entry per distinct time. */
    public static final class Curve {
        public double[] time;
        public int[] atRisk;
        public int[] events;
        public int[] censored;
        public double[] survival;
        public double[] se;
        /** Log-minus-log limits, which stay between 0 and 1; NaN where S is 1 or 0. */
        public double[] low;
        public double[] high;
        public int n;
        public int totalEvents;
        public double timeAtRisk;

        /** First time at which the survivor function is at or below {@code 1 - share}; NaN if never. */
        public double percentile(double share) {
            return firstAtOrBelow(survival, 1 - share);
        }

        /** Confidence limits of {@link #percentile}, from the band around the curve. */
        public double[] percentileLimits(double share) {
            return new double[]{firstAtOrBelow(low, 1 - share), firstAtOrBelow(high, 1 - share)};
        }

        private double firstAtOrBelow(double[] values, double level) {
            for (int i = 0; i < time.length; i++) {
                double v = values[i];
                if (Double.isNaN(v)) v = survival[i];
                if (v <= level + 1e-12) return time[i];
            }
            return Double.NaN;
        }

        /** The survivor function at {@code t}. */
        public double at(double t) {
            double s = 1;
            for (int i = 0; i < time.length && time[i] <= t; i++) s = survival[i];
            return s;
        }

        /** How many are still followed just before {@code t}. */
        public int atRisk(double t) {
            for (int i = 0; i < time.length; i++) if (time[i] >= t) return atRisk[i];
            return 0;
        }
    }

    public static Curve kaplanMeier(double[] time, boolean[] event, double level) {
        Integer[] order = order(time);
        int n = time.length;
        List<double[]> steps = new ArrayList<>();
        double s = 1;
        double greenwood = 0;
        double z = LinAlg.normalInverseCdf(0.5 + level / 2);
        Curve c = new Curve();
        c.n = n;
        for (int i = 0; i < n; ) {
            double t = time[order[i]];
            int d = 0;
            int lost = 0;
            int j = i;
            for (; j < n && time[order[j]] == t; j++) {
                if (event[order[j]]) d++;
                else lost++;
            }
            int risk = n - i;
            s *= 1 - (double) d / risk;
            if (d > 0 && risk > d) greenwood += (double) d / ((double) risk * (risk - d));
            double low = Double.NaN;
            double high = Double.NaN;
            if (s > 0 && s < 1) {
                double half = z * Math.sqrt(greenwood) / Math.abs(Math.log(s));
                low = Math.pow(s, Math.exp(half));
                high = Math.pow(s, Math.exp(-half));
            }
            steps.add(new double[]{t, risk, d, lost, s, s > 0 ? s * Math.sqrt(greenwood) : Double.NaN, low, high});
            c.totalEvents += d;
            c.timeAtRisk += t * (d + lost);
            i = j;
        }
        int k = steps.size();
        c.time = new double[k];
        c.atRisk = new int[k];
        c.events = new int[k];
        c.censored = new int[k];
        c.survival = new double[k];
        c.se = new double[k];
        c.low = new double[k];
        c.high = new double[k];
        for (int i = 0; i < k; i++) {
            double[] v = steps.get(i);
            c.time[i] = v[0];
            c.atRisk[i] = (int) v[1];
            c.events[i] = (int) v[2];
            c.censored[i] = (int) v[3];
            c.survival[i] = v[4];
            c.se[i] = v[5];
            c.low[i] = v[6];
            c.high[i] = v[7];
        }
        return c;
    }

    // ------------------------------------------------------------------ tests

    /** A comparison of the survivor functions of several groups. */
    public static final class Test {
        public double[] observed;
        public double[] expected;
        public double chi2;
        public int df;
        public double p;
    }

    /**
     * The log-rank test, or with {@code wilcoxon} the Wilcoxon-Breslow-Gehan test, which
     * gives early differences more weight.
     */
    public static Test compare(double[] time, boolean[] event, int[] group, int groups, boolean wilcoxon) {
        Integer[] order = order(time);
        int n = time.length;
        double[] risk = new double[groups];
        for (int g : group) risk[g]++;
        double total = n;
        Test r = new Test();
        r.observed = new double[groups];
        r.expected = new double[groups];
        double[] u = new double[groups];
        double[][] v = new double[groups][groups];
        for (int i = 0; i < n; ) {
            double t = time[order[i]];
            double[] left = new double[groups];
            double[] died = new double[groups];
            double d = 0;
            int j = i;
            for (; j < n && time[order[j]] == t; j++) {
                int g = group[order[j]];
                left[g]++;
                if (event[order[j]]) {
                    died[g]++;
                    d++;
                }
            }
            if (d > 0) {
                double w = wilcoxon ? total : 1;
                double spread = total > 1 ? d * (total - d) / (total - 1) : 0;
                for (int g = 0; g < groups; g++) {
                    double share = risk[g] / total;
                    r.observed[g] += died[g];
                    r.expected[g] += d * share;
                    u[g] += w * (died[g] - d * share);
                    for (int h = 0; h < groups; h++) {
                        v[g][h] += w * w * spread * share * ((g == h ? 1 : 0) - risk[h] / total);
                    }
                }
            }
            for (int g = 0; g < groups; g++) risk[g] -= left[g];
            total -= j - i;
            i = j;
        }
        r.df = groups - 1;
        double[][] reduced = new double[r.df][r.df];
        for (int g = 0; g < r.df; g++) reduced[g] = Arrays.copyOf(v[g], r.df);
        double[][] inverse = LinAlg.invert(reduced);
        if (inverse == null) r.chi2 = Double.NaN;
        else for (int g = 0; g < r.df; g++) for (int h = 0; h < r.df; h++) r.chi2 += u[g] * inverse[g][h] * u[h];
        r.p = Distributions.chi2tail(r.df, r.chi2);
        return r;
    }

    // ------------------------------------------------------------------ Cox regression

    /** A fitted proportional-hazards model. */
    public static final class Cox {
        public double[] beta;
        public double[][] covariance;
        public double logLik;
        public double logLikNull;
        public int iterations;
        public boolean converged;
        public int events;
        /** Harrell's C: how often the one predicted to fail earlier does. */
        public double concordance;
        /** Times of the events, in order. */
        public double[] eventTimes;
        /** Schoenfeld residuals scaled by the variance, in units of the coefficients. */
        public double[][] schoenfeld;
        /** Inverse of {@link #covariance}. */
        private double[][] information;
    }

    /** {@code x} is by observation and has no constant. Ties are handled by Efron's or Breslow's method. */
    public static Cox cox(double[] time, boolean[] event, double[][] x, boolean efron, Runnable check) {
        int n = time.length;
        int p = x[0].length;
        Integer[] order = order(time);
        // Standardizing keeps exp(xb) in range and the information matrix well scaled.
        double[] mean = new double[p];
        double[] sd = new double[p];
        for (double[] row : x) for (int j = 0; j < p; j++) mean[j] += row[j] / n;
        for (double[] row : x) for (int j = 0; j < p; j++) sd[j] += (row[j] - mean[j]) * (row[j] - mean[j]) / n;
        double[][] z = new double[n][p];
        for (int j = 0; j < p; j++) {
            sd[j] = Math.sqrt(sd[j]);
            if (!(sd[j] > 0)) throw new IllegalArgumentException("a covariate does not vary\nr(459);");
            for (int i = 0; i < n; i++) z[i][j] = (x[i][j] - mean[j]) / sd[j];
        }

        Cox r = new Cox();
        for (boolean e : event) if (e) r.events++;
        double[] beta = new double[p];
        Score at = score(time, event, z, order, beta, efron);
        r.logLikNull = at.logLik;
        for (r.iterations = 0; r.iterations < 50; ) {
            if (check != null) check.run();
            double[][] inverse = inverse(at.information);
            double[] step = new double[p];
            double gain = 0;
            for (int a = 0; a < p; a++) {
                for (int b = 0; b < p; b++) step[a] += inverse[a][b] * at.gradient[b];
                gain += step[a] * at.gradient[a];
            }
            if (gain < 1e-10) {
                r.converged = true;
                break;
            }
            r.iterations++;
            double size = 1;
            Score next = null;
            double[] moved = beta;
            for (int half = 0; half < 30; half++, size /= 2) {
                moved = new double[p];
                for (int j = 0; j < p; j++) moved[j] = beta[j] + size * step[j];
                next = score(time, event, z, order, moved, efron);
                if (next.logLik >= at.logLik - 1e-12 * Math.abs(at.logLik)) break;
            }
            beta = moved;
            at = next;
        }
        r.beta = beta;
        r.information = at.information;
        r.covariance = inverse(at.information);
        r.logLik = at.logLik;
        r.concordance = concordance(time, event, z, order, beta);
        schoenfeld(r, time, event, z, order);
        // Back to the units of the data.
        for (int a = 0; a < p; a++) {
            r.beta[a] /= sd[a];
            for (double[] s : r.schoenfeld) s[a] /= sd[a];
            for (int b = 0; b < p; b++) {
                r.covariance[a][b] /= sd[a] * sd[b];
                r.information[a][b] *= sd[a] * sd[b];
            }
        }
        return r;
    }

    private static double[][] inverse(double[][] information) {
        double[][] inverse = LinAlg.invert(information);
        if (inverse != null) return inverse;
        throw new IllegalArgumentException("the covariates are collinear or say nothing about the time\nr(498);");
    }

    private static final class Score {
        double logLik;
        double[] gradient;
        double[][] information;
    }

    private static Score score(double[] time, boolean[] event, double[][] z, Integer[] order, double[] beta,
                               boolean efron) {
        int n = time.length;
        int p = beta.length;
        Score s = new Score();
        s.gradient = new double[p];
        s.information = new double[p][p];
        double s0 = 0;
        double[] s1 = new double[p];
        double[][] s2 = new double[p][p];
        // From the last time backwards the risk set only grows.
        for (int i = n - 1; i >= 0; ) {
            double t = time[order[i]];
            double d0 = 0;
            double[] d1 = new double[p];
            double[][] d2 = new double[p][p];
            int d = 0;
            for (; i >= 0 && time[order[i]] == t; i--) {
                double[] row = z[order[i]];
                double eta = 0;
                for (int j = 0; j < p; j++) eta += row[j] * beta[j];
                double w = Math.exp(eta);
                boolean died = event[order[i]];
                if (died) {
                    d++;
                    s.logLik += eta;
                    d0 += w;
                }
                s0 += w;
                for (int a = 0; a < p; a++) {
                    s1[a] += w * row[a];
                    if (died) {
                        s.gradient[a] += row[a];
                        d1[a] += w * row[a];
                    }
                    for (int b = 0; b <= a; b++) {
                        s2[a][b] += w * row[a] * row[b];
                        if (died) d2[a][b] += w * row[a] * row[b];
                    }
                }
            }
            for (int k = 0; k < d; k++) {
                double take = efron ? (double) k / d : 0;
                double r0 = s0 - take * d0;
                s.logLik -= Math.log(r0);
                for (int a = 0; a < p; a++) {
                    double ma = (s1[a] - take * d1[a]) / r0;
                    s.gradient[a] -= ma;
                    for (int b = 0; b <= a; b++) {
                        double mb = (s1[b] - take * d1[b]) / r0;
                        s.information[a][b] += (s2[a][b] - take * d2[a][b]) / r0 - ma * mb;
                    }
                }
            }
        }
        for (int a = 0; a < p; a++) for (int b = a + 1; b < p; b++) s.information[a][b] = s.information[b][a];
        return s;
    }

    /** Scaled Schoenfeld residuals: at each event, how far its covariates are from expected. */
    private static void schoenfeld(Cox r, double[] time, boolean[] event, double[][] z, Integer[] order) {
        int n = time.length;
        int p = r.beta.length;
        r.eventTimes = new double[r.events];
        double[][] raw = new double[r.events][];
        double s0 = 0;
        double[] s1 = new double[p];
        int at = r.events;
        for (int i = n - 1; i >= 0; ) {
            double t = time[order[i]];
            int from = i;
            for (; i >= 0 && time[order[i]] == t; i--) {
                double[] row = z[order[i]];
                double eta = 0;
                for (int j = 0; j < p; j++) eta += row[j] * r.beta[j];
                double w = Math.exp(eta);
                s0 += w;
                for (int a = 0; a < p; a++) s1[a] += w * row[a];
            }
            for (int k = from; k > i; k--) {
                if (!event[order[k]]) continue;
                double[] e = new double[p];
                for (int a = 0; a < p; a++) e[a] = z[order[k]][a] - s1[a] / s0;
                at--;
                r.eventTimes[at] = t;
                raw[at] = e;
            }
        }
        r.schoenfeld = new double[r.events][p];
        for (int k = 0; k < r.events; k++) {
            for (int a = 0; a < p; a++) {
                double v = 0;
                for (int b = 0; b < p; b++) v += r.covariance[a][b] * raw[k][b];
                r.schoenfeld[k][a] = r.beta[a] + r.events * v;
            }
        }
    }

    /** Tests of proportional hazards. */
    public static final class Proportionality {
        /** Per coefficient: correlation of its residuals with time, and a chi-squared with 1 df. */
        public double[] rho;
        public double[] chi2;
        public double global;
    }

    /** Grambsch and Therneau's test, with {@code g} the transformed times of the events. */
    public static Proportionality proportionality(Cox r, double[] g) {
        int d = r.events;
        int p = r.beta.length;
        double mean = Arrays.stream(g).average().orElse(0);
        double ss = 0;
        for (double v : g) ss += (v - mean) * (v - mean);
        Proportionality out = new Proportionality();
        out.rho = new double[p];
        out.chi2 = new double[p];
        double[] slope = new double[p];
        for (int a = 0; a < p; a++) {
            double avg = 0;
            for (double[] s : r.schoenfeld) avg += s[a] / d;
            double sr = 0;
            double rr = 0;
            for (int k = 0; k < d; k++) {
                sr += (g[k] - mean) * r.schoenfeld[k][a];
                rr += (r.schoenfeld[k][a] - avg) * (r.schoenfeld[k][a] - avg);
            }
            slope[a] = sr;
            out.rho[a] = sr / Math.sqrt(ss * rr);
            out.chi2[a] = sr * sr / (d * r.covariance[a][a] * ss);
        }
        for (int a = 0; a < p; a++) {
            for (int b = 0; b < p; b++) out.global += slope[a] * r.information[a][b] * slope[b];
        }
        out.global /= d * ss;
        return out;
    }

    /**
     * Harrell's C. A pair counts when one fails while the other is still followed; it is
     * right when the one that failed had the higher predicted hazard, ties counting half.
     */
    private static double concordance(double[] time, boolean[] event, double[][] z, Integer[] order, double[] beta) {
        int n = time.length;
        double[] eta = new double[n];
        for (int i = 0; i < n; i++) for (int j = 0; j < beta.length; j++) eta[i] += z[i][j] * beta[j];
        double[] sorted = eta.clone();
        Arrays.sort(sorted);
        int[] rank = new int[n];
        for (int i = 0; i < n; i++) {
            // The first position of the value, so that ties share a rank.
            int lo = 0;
            int hi = n;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (sorted[mid] < eta[i]) lo = mid + 1;
                else hi = mid;
            }
            rank[i] = lo + 1;
        }
        // Counts by rank of those followed longer than the current time, as prefix sums.
        int[] tree = new int[n + 1];
        double right = 0;
        double pairs = 0;
        int inside = 0;
        for (int i = n - 1; i >= 0; ) {
            int from = i;
            double t = time[order[i]];
            for (; i >= 0 && time[order[i]] == t; i--) {
                if (event[order[i]]) continue;
                add(tree, rank[order[i]]);
                inside++;
            }
            for (int k = from; k > i; k--) {
                if (!event[order[k]]) continue;
                int below = sum(tree, rank[order[k]] - 1);
                int equal = sum(tree, rank[order[k]]) - below;
                right += below + 0.5 * equal;
                pairs += inside;
            }
            for (int k = from; k > i; k--) {
                if (!event[order[k]]) continue;
                add(tree, rank[order[k]]);
                inside++;
            }
        }
        return pairs == 0 ? Double.NaN : right / pairs;
    }

    private static void add(int[] tree, int at) {
        for (int i = at; i < tree.length; i += i & -i) tree[i]++;
    }

    private static int sum(int[] tree, int upTo) {
        int s = 0;
        for (int i = upTo; i > 0; i -= i & -i) s += tree[i];
        return s;
    }

    private static Integer[] order(double[] time) {
        Integer[] order = new Integer[time.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> Double.compare(time[a], time[b]));
        return order;
    }
}
