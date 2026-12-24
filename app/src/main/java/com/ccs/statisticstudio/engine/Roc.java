package com.ccs.statisticstudio.engine;

import java.util.Arrays;

/**
 * The ROC curve of a score that should be higher in the positive group, and the area under
 * it with DeLong's standard error.
 */
public final class Roc {

    /** One cutoff: an observation at or above it is called positive. */
    public static final class Cut {
        /** Positive infinity for the cut that calls nobody positive. */
        public final double threshold;
        public final double sensitivity;
        public final double specificity;
        public final double correct;

        Cut(double threshold, double sensitivity, double specificity, double correct) {
            this.threshold = threshold;
            this.sensitivity = sensitivity;
            this.specificity = specificity;
            this.correct = correct;
        }

        /** Sensitivity plus specificity minus one: zero for guessing, one for perfection. */
        public double youden() {
            return sensitivity + specificity - 1;
        }
    }

    /** From "everybody is positive" to "nobody is". */
    public final Cut[] cuts;
    public final double area;
    public final double se;
    public final int positives;
    public final int negatives;
    /** For each positive (negative) the share of the other group it is ranked right against. */
    private final double[] placePositive;
    private final double[] placeNegative;

    private Roc(Cut[] cuts, double area, double se, double[] placePositive, double[] placeNegative) {
        this.cuts = cuts;
        this.area = area;
        this.se = se;
        this.placePositive = placePositive;
        this.placeNegative = placeNegative;
        this.positives = placePositive.length;
        this.negatives = placeNegative.length;
    }

    /** {@code positive[i]} tells the group of {@code score[i]}; both groups must be present. */
    public static Roc of(boolean[] positive, double[] score) {
        int n = score.length;
        int m1 = 0;
        for (boolean p : positive) if (p) m1++;
        int m0 = n - m1;
        double[] pos = new double[m1];
        double[] neg = new double[m0];
        for (int i = 0, a = 0, b = 0; i < n; i++) {
            if (positive[i]) pos[a++] = score[i];
            else neg[b++] = score[i];
        }
        double[] sortedPos = pos.clone();
        double[] sortedNeg = neg.clone();
        Arrays.sort(sortedPos);
        Arrays.sort(sortedNeg);

        double[] v10 = new double[m1];
        double area = 0;
        for (int i = 0; i < m1; i++) {
            v10[i] = (below(sortedNeg, pos[i]) + 0.5 * equal(sortedNeg, pos[i])) / m0;
            area += v10[i];
        }
        area /= m1;
        double[] v01 = new double[m0];
        for (int j = 0; j < m0; j++) {
            v01[j] = (m1 - below(sortedPos, neg[j]) - 0.5 * equal(sortedPos, neg[j])) / m1;
        }
        double se = Math.sqrt(covariance(v10, area, v10, area) / m1 + covariance(v01, area, v01, area) / m0);

        double[] all = score.clone();
        Arrays.sort(all);
        int distinct = 0;
        for (int i = 0; i < n; i++) if (i == 0 || all[i] != all[i - 1]) all[distinct++] = all[i];
        Cut[] cuts = new Cut[distinct + 1];
        for (int k = 0; k <= distinct; k++) {
            double at = k < distinct ? all[k] : Double.POSITIVE_INFINITY;
            double hits = k < distinct ? m1 - below(sortedPos, at) : 0;
            double rejected = k < distinct ? below(sortedNeg, at) : m0;
            cuts[k] = new Cut(at, hits / m1, rejected / m0, (hits + rejected) / n);
        }
        return new Roc(cuts, area, se, v10, v01);
    }

    /** The cutoff with the largest Youden index. */
    public Cut best() {
        Cut best = cuts[0];
        for (Cut c : cuts) if (c.youden() > best.youden() + 1e-12) best = c;
        return best;
    }

    /** Comparison of the areas of several scores of the same observations. */
    public static final class Comparison {
        public double chi2;
        public int df;
        public double p;
        /** Covariance matrix of the areas. */
        public double[][] covariance;
    }

    public static Comparison compare(Roc[] r) {
        int k = r.length;
        Comparison out = new Comparison();
        out.covariance = new double[k][k];
        for (int a = 0; a < k; a++) {
            for (int b = 0; b < k; b++) {
                out.covariance[a][b] = covariance(r[a].placePositive, r[a].area, r[b].placePositive, r[b].area)
                        / r[a].positives
                        + covariance(r[a].placeNegative, r[a].area, r[b].placeNegative, r[b].area) / r[a].negatives;
            }
        }
        // Differences from the first area.
        double[] d = new double[k - 1];
        double[][] v = new double[k - 1][k - 1];
        double[][] s = out.covariance;
        for (int a = 1; a < k; a++) {
            d[a - 1] = r[a].area - r[0].area;
            for (int b = 1; b < k; b++) v[a - 1][b - 1] = s[a][b] - s[a][0] - s[0][b] + s[0][0];
        }
        out.df = k - 1;
        // Null when the curves are identical or combinations of each other.
        double[][] inverse = LinAlg.invert(v);
        if (inverse == null) out.chi2 = Double.NaN;
        else for (int a = 0; a < d.length; a++) for (int b = 0; b < d.length; b++) out.chi2 += d[a] * inverse[a][b] * d[b];
        out.p = Double.isNaN(out.chi2) ? Double.NaN : Distributions.chi2tail(out.df, out.chi2);
        return out;
    }

    private static double covariance(double[] a, double meanA, double[] b, double meanB) {
        if (a.length < 2) return Double.NaN;
        double s = 0;
        for (int i = 0; i < a.length; i++) s += (a[i] - meanA) * (b[i] - meanB);
        return s / (a.length - 1);
    }

    /** How many sorted values are below {@code v}. */
    private static int below(double[] sorted, double v) {
        int lo = 0;
        int hi = sorted.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted[mid] < v) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static int equal(double[] sorted, double v) {
        int from = below(sorted, v);
        int to = from;
        while (to < sorted.length && sorted[to] == v) to++;
        return to - from;
    }
}
