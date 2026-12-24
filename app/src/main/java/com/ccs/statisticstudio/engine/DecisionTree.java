package com.ccs.statisticstudio.engine;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Binary classification and regression trees (Breiman, Friedman, Olshen and Stone).
 *
 * <p>Each split asks one yes/no question about one predictor and is the question that
 * reduces impurity most: the Gini index for classes, the sum of squares for a numeric
 * outcome. Growth stops at {@link Settings}, and splits whose contribution is below
 * {@code cp} times the impurity of the whole sample are pruned away afterwards.
 *
 * <p>Thresholds are the roundest number that separates the two sides, not the midpoint:
 * "income &lt; 5000" splits the sample exactly as "income &lt; 4987.5" does and can be read
 * aloud.
 */
public final class DecisionTree implements Classifier, Serializable {

    private static final long serialVersionUID = 1L;

    /** Above this many levels a multi-class split is searched along one ordering only. */
    private static final int EXHAUSTIVE_LEVELS = 10;

    /** One predictor: numeric values, or level codes 0..k-1 when {@link #levels} is set. */
    public static final class Feature implements Serializable {
        private static final long serialVersionUID = 1L;
        public final String name;
        /** Level names of a categorical predictor, or null for a numeric one. */
        public final String[] levels;

        public Feature(String name, String[] levels) {
            this.name = name;
            this.levels = levels;
        }

        public boolean isCategorical() {
            return levels != null;
        }
    }

    /** When to stop growing. */
    public static final class Settings {
        public int maxDepth = 3;
        /** Smallest node that may be split. */
        public int minSplit = 20;
        /** Smallest node a split may create. */
        public int minLeaf = 7;
        /** Complexity parameter: share of the root impurity a split has to be worth. */
        public double cp = 0.01;
        /** Called before each node, so that a long fit can be interrupted; may be null. */
        public Runnable check;
    }

    /** One node; a leaf when {@link #yes} is null. */
    public static final class Node implements Serializable {
        private static final long serialVersionUID = 1L;
        public int depth;
        public int n;
        /** Observations per class, or null in a regression tree. */
        public double[] counts;
        /** Mean outcome in a regression tree. */
        public double mean;
        /** Impurity summed over the node's observations. */
        public double impurity;
        public int feature = -1;
        public double threshold = Double.NaN;
        /** Levels that answer yes, for a categorical predictor. */
        public boolean[] yesLevels;
        public Node yes;
        public Node no;

        public boolean isLeaf() {
            return yes == null;
        }

        /** Most frequent class; the lower index wins a tie. */
        public int majority() {
            int best = 0;
            for (int k = 1; k < counts.length; k++) if (counts[k] > counts[best]) best = k;
            return best;
        }

        public double share(int k) {
            return n == 0 ? 0 : counts[k] / n;
        }

        private void collapse() {
            feature = -1;
            threshold = Double.NaN;
            yesLevels = null;
            yes = null;
            no = null;
        }
    }

    private final Feature[] features;
    /** Class names, or null for a regression tree. */
    private final String[] classes;
    private final Node root;

    private DecisionTree(Feature[] features, String[] classes, Node root) {
        this.features = features;
        this.classes = classes;
        this.root = root;
    }

    // =====================================================================
    // Fitting
    // =====================================================================

    /**
     * Grows and prunes a tree.
     *
     * @param x       {@code [observation][feature]}, complete cases
     * @param y       class index per observation, or the outcome itself when {@code classes} is null
     * @param classes class names, or null for a regression tree
     */
    public static DecisionTree fit(double[][] x, double[] y, Feature[] features, String[] classes, Settings s) {
        if (x.length == 0) throw new IllegalArgumentException("no observations\nr(2000);");
        int[] rows = new int[x.length];
        for (int i = 0; i < rows.length; i++) rows[i] = i;
        double shift = 0;
        double[] outcome = y;
        if (classes == null) {
            // Sums of squares are taken around the mean: with outcomes such as 2,000,000 plus
            // a little, squaring them raw would lose the differences the tree is looking for.
            for (double v : y) shift += v / y.length;
            outcome = new double[y.length];
            for (int i = 0; i < y.length; i++) outcome[i] = y[i] - shift;
        }
        Grower g = new Grower(x, outcome, features, classes == null ? 0 : classes.length, s);
        Node root = g.grow(rows, 0);
        if (classes == null) shiftMeans(root, shift);
        prune(root, s.cp * root.impurity);
        return new DecisionTree(features, classes, root);
    }

    private static void shiftMeans(Node t, double by) {
        t.mean += by;
        if (t.isLeaf()) return;
        shiftMeans(t.yes, by);
        shiftMeans(t.no, by);
    }

    /** Weakest-link pruning: removes branches that gain less than {@code alpha} per split. */
    private static void prune(Node root, double alpha) {
        while (true) {
            Node[] weakest = new Node[1];
            double[] gain = {Double.MAX_VALUE};
            weakestLink(root, weakest, gain);
            if (weakest[0] == null || gain[0] >= alpha) return;
            weakest[0].collapse();
        }
    }

    /** Returns {impurity of the leaves, number of leaves} below {@code t}. */
    private static double[] weakestLink(Node t, Node[] weakest, double[] gain) {
        if (t.isLeaf()) return new double[]{t.impurity, 1};
        double[] a = weakestLink(t.yes, weakest, gain);
        double[] b = weakestLink(t.no, weakest, gain);
        double below = a[0] + b[0];
        double leaves = a[1] + b[1];
        double g = (t.impurity - below) / (leaves - 1);
        if (g < gain[0]) {
            gain[0] = g;
            weakest[0] = t;
        }
        return new double[]{below, leaves};
    }

    private static final class Split {
        int feature = -1;
        double threshold = Double.NaN;
        boolean[] yesLevels;
        double impurity = Double.MAX_VALUE;
    }

    private static final class Grower {
        final double[][] x;
        final double[] y;
        final Feature[] features;
        final int nc;
        final Settings s;

        Grower(double[][] x, double[] y, Feature[] features, int nc, Settings s) {
            this.x = x;
            this.y = y;
            this.features = features;
            this.nc = nc;
            this.s = s;
        }

        Node grow(int[] rows, int depth) {
            if (s.check != null) s.check.run();
            Node t = new Node();
            t.depth = depth;
            t.n = rows.length;
            Tally all = new Tally(nc);
            for (int r : rows) all.add(y[r]);
            if (nc > 0) t.counts = all.counts.clone();
            else t.mean = all.mean();
            t.impurity = all.impurity();
            if (depth >= s.maxDepth || rows.length < s.minSplit || rows.length < 2 * s.minLeaf
                    || t.impurity <= 1e-12 * Math.max(1, rows.length)) {
                return t;
            }
            Split best = new Split();
            for (int f = 0; f < features.length; f++) {
                if (features[f].isCategorical()) categorical(rows, f, best);
                else numeric(rows, f, best);
            }
            if (best.feature < 0 || !(best.impurity < t.impurity - 1e-10 * Math.max(1, t.impurity))) return t;

            t.feature = best.feature;
            t.threshold = best.threshold;
            t.yesLevels = best.yesLevels;
            int[] yes = new int[rows.length];
            int[] no = new int[rows.length];
            int a = 0;
            int b = 0;
            for (int r : rows) {
                if (answer(t, features, x[r])) yes[a++] = r;
                else no[b++] = r;
            }
            t.yes = grow(Arrays.copyOf(yes, a), depth + 1);
            t.no = grow(Arrays.copyOf(no, b), depth + 1);
            return t;
        }

        private void numeric(int[] rows, int f, Split best) {
            int n = rows.length;
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) order[i] = rows[i];
            Arrays.sort(order, (p, q) -> Double.compare(x[p][f], x[q][f]));
            Tally left = new Tally(nc);
            Tally right = new Tally(nc);
            for (int r : rows) right.add(y[r]);
            for (int i = 0; i < n - 1; i++) {
                left.add(y[order[i]]);
                right.remove(y[order[i]]);
                double lo = x[order[i]][f];
                double hi = x[order[i + 1]][f];
                if (!(hi > lo) || i + 1 < s.minLeaf || n - i - 1 < s.minLeaf) continue;
                double imp = left.impurity() + right.impurity();
                if (imp < best.impurity - 1e-12) {
                    best.impurity = imp;
                    best.feature = f;
                    best.threshold = roundThreshold(lo, hi);
                    best.yesLevels = null;
                }
            }
        }

        private void categorical(int[] rows, int f, Split best) {
            int k = features[f].levels.length;
            Tally[] by = new Tally[k];
            for (int r : rows) {
                int c = (int) x[r][f];
                if (by[c] == null) by[c] = new Tally(nc);
                by[c].add(y[r]);
            }
            List<Integer> present = new ArrayList<>();
            for (int c = 0; c < k; c++) if (by[c] != null) present.add(c);
            int m = present.size();
            if (m < 2) return;
            if (nc > 2 && m <= EXHAUSTIVE_LEVELS) {
                // Every way of dividing the levels; fixing the last one skips mirror images.
                for (int mask = 1; mask < 1 << (m - 1); mask++) {
                    boolean[] yes = new boolean[k];
                    for (int j = 0; j < m - 1; j++) if ((mask >> j & 1) == 1) yes[present.get(j)] = true;
                    consider(by, present, yes, f, best);
                }
                return;
            }
            // With two classes or a numeric outcome the best division is contiguous once the
            // levels are ordered by their mean outcome. With more classes and many levels the
            // node's commonest class stands in, which is an approximation.
            int target = 0;
            if (nc > 0) {
                double[] sum = new double[nc];
                for (int c : present) for (int j = 0; j < nc; j++) sum[j] += by[c].counts[j];
                if (nc == 2) target = 1;
                else for (int j = 1; j < nc; j++) if (sum[j] > sum[target]) target = j;
            }
            final int cls = target;
            present.sort((p, q) -> Double.compare(by[p].level(cls), by[q].level(cls)));
            boolean[] yes = new boolean[k];
            for (int j = 0; j < m - 1; j++) {
                yes[present.get(j)] = true;
                consider(by, present, yes.clone(), f, best);
            }
        }

        private void consider(Tally[] by, List<Integer> present, boolean[] yes, int f, Split best) {
            Tally left = new Tally(nc);
            Tally right = new Tally(nc);
            int inYes = 0;
            for (int c : present) {
                (yes[c] ? left : right).merge(by[c]);
                if (yes[c]) inYes++;
            }
            if (left.n < s.minLeaf || right.n < s.minLeaf) return;
            double imp = left.impurity() + right.impurity();
            if (!(imp < best.impurity - 1e-12)) return;
            // Ask about the shorter list, and of two levels about the second: "union = 1?"
            // is the natural way round. Levels unseen here answer no either way.
            int last = present.get(0);
            for (int c : present) last = Math.max(last, c);
            if (inYes * 2 > present.size() || (present.size() == 2 && !yes[last])) {
                boolean[] flipped = new boolean[yes.length];
                for (int c : present) flipped[c] = !yes[c];
                yes = flipped;
            }
            best.impurity = imp;
            best.feature = f;
            best.threshold = Double.NaN;
            best.yesLevels = yes;
        }
    }

    /** Running class counts, or running mean and sum of squares for a numeric outcome. */
    private static final class Tally {
        final double[] counts;
        int n;
        double sum;
        double sumSq;

        Tally(int nc) {
            counts = nc > 0 ? new double[nc] : null;
        }

        void add(double v) {
            n++;
            if (counts != null) {
                counts[(int) v]++;
            } else {
                sum += v;
                sumSq += v * v;
            }
        }

        void remove(double v) {
            n--;
            if (counts != null) {
                counts[(int) v]--;
            } else {
                sum -= v;
                sumSq -= v * v;
            }
        }

        void merge(Tally o) {
            n += o.n;
            sum += o.sum;
            sumSq += o.sumSq;
            if (counts != null) for (int i = 0; i < counts.length; i++) counts[i] += o.counts[i];
        }

        double mean() {
            return n == 0 ? 0 : sum / n;
        }

        double level(int cls) {
            return counts == null ? mean() : counts[cls] / Math.max(1, n);
        }

        double impurity() {
            if (n == 0) return 0;
            if (counts == null) return Math.max(0, sumSq - sum * sum / n);
            double sq = 0;
            for (double c : counts) sq += c * c;
            return n - sq / n;
        }
    }

    /** The number with the fewest digits in {@code (lo, hi]}, nearest the middle of the gap. */
    static double roundThreshold(double lo, double hi) {
        double mid = lo + (hi - lo) / 2;
        double step = Math.pow(10, Math.ceil(Math.log10(Math.max(Math.max(Math.abs(lo), Math.abs(hi)), hi - lo))));
        for (int i = 0; i < 40; i++) {
            for (double m : new double[]{1, 0.5}) {
                double u = step * m;
                double t = Math.rint(mid / u) * u;
                // Rounded through text so 0.30000000000000004 is stored as 0.3.
                double clean = Double.parseDouble(String.format(Locale.US, "%.12g", t));
                if (clean > lo && clean <= hi) return clean;
            }
            step /= 10;
        }
        return hi;
    }

    // =====================================================================
    // Use
    // =====================================================================

    private static boolean answer(Node t, Feature[] features, double[] x) {
        double v = x[t.feature];
        if (features[t.feature].isCategorical()) {
            int c = (int) v;
            return c >= 0 && c < t.yesLevels.length && t.yesLevels[c];
        }
        return v < t.threshold;
    }

    /** The leaf an observation falls into. */
    public Node leafOf(double[] x) {
        Node t = root;
        while (!t.isLeaf()) t = answer(t, features, x) ? t.yes : t.no;
        return t;
    }

    @Override
    public int classify(double[] x) {
        return leafOf(x).majority();
    }

    /** Predicted mean of a regression tree. */
    public double predict(double[] x) {
        return leafOf(x).mean;
    }

    /** The question a node asks: {@code income < 5000}, {@code region = South, West}. */
    public String question(Node t) {
        if (t.isLeaf()) return "";
        Feature f = features[t.feature];
        if (!f.isCategorical()) return f.name + " < " + format(t.threshold);
        StringBuilder sb = new StringBuilder(f.name).append(" = ");
        boolean first = true;
        for (int c = 0; c < t.yesLevels.length; c++) {
            if (!t.yesLevels[c]) continue;
            if (!first) sb.append(", ");
            sb.append(f.levels[c]);
            first = false;
        }
        return sb.toString();
    }

    /** The complementary statement, for listing the "no" branch as a rule. */
    public String negation(Node t) {
        Feature f = features[t.feature];
        if (!f.isCategorical()) return f.name + " >= " + format(t.threshold);
        return question(t).replaceFirst(" = ", " != ");
    }

    /** A threshold as it was rounded: no trailing zeros, no exponent for ordinary sizes. */
    public static String format(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e12) return String.valueOf((long) v);
        String s = new java.math.BigDecimal(String.format(Locale.US, "%.12g", v)).stripTrailingZeros().toPlainString();
        return s.length() > 14 ? String.format(Locale.US, "%.6g", v) : s;
    }

    public Feature[] getFeatures() {
        return features;
    }

    public String[] getClasses() {
        return classes;
    }

    public boolean isRegression() {
        return classes == null;
    }

    public Node getRoot() {
        return root;
    }

    /** Leaves from the yes side to the no side. */
    public List<Node> leaves() {
        List<Node> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Node t, List<Node> out) {
        if (t.isLeaf()) {
            out.add(t);
            return;
        }
        collect(t.yes, out);
        collect(t.no, out);
    }

    public int depth() {
        int d = 0;
        for (Node t : leaves()) d = Math.max(d, t.depth);
        return d;
    }

    /** Share of the total impurity reduction owed to each predictor; sums to one. */
    public double[] importance() {
        double[] out = new double[features.length];
        addImportance(root, out);
        double sum = 0;
        for (double v : out) sum += v;
        if (sum > 0) for (int i = 0; i < out.length; i++) out[i] /= sum;
        return out;
    }

    private static void addImportance(Node t, double[] out) {
        if (t.isLeaf()) return;
        out[t.feature] += t.impurity - t.yes.impurity - t.no.impurity;
        addImportance(t.yes, out);
        addImportance(t.no, out);
    }
}
