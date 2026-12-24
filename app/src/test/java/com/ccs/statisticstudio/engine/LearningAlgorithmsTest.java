package com.ccs.statisticstudio.engine;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * The learning algorithms against answers found another way: exhaustive search over small
 * samples, closed forms, and the optimality conditions of the problem being solved.
 */
public class LearningAlgorithmsTest {

    private static double[][] cloud(int n, int p, long seed) {
        Random r = new Random(seed);
        double[][] x = new double[n][p];
        for (double[] row : x) for (int j = 0; j < p; j++) row[j] = r.nextGaussian() * (j + 1);
        return x;
    }

    // ------------------------------------------------------------ principal components

    @Test
    public void twoCorrelatedVariablesHaveKnownComponents() {
        // On correlations the eigenvalues of two variables are 1 + |r| and 1 - |r|.
        double[][] x = {{1, 2}, {2, 1}, {3, 5}, {4, 3}, {5, 6}};
        double r = 10 / Math.sqrt(10 * 17.2);
        Pca p = Pca.fit(x, new String[]{"a", "b"}, false);
        assertEquals(1 + r, p.eigenvalues[0], 1e-12);
        assertEquals(1 - r, p.eigenvalues[1], 1e-12);
        assertEquals(Math.sqrt(0.5), p.vectors[0][0], 1e-12);
        assertEquals(Math.sqrt(0.5), p.vectors[1][0], 1e-12);
    }

    @Test
    public void componentsAreOrthonormalAndScoresCarryTheirVariance() {
        double[][] x = cloud(60, 5, 3);
        for (double[] row : x) row[4] += 2 * row[0] - row[2];
        for (boolean covariance : new boolean[]{false, true}) {
            Pca p = Pca.fit(x, new String[]{"a", "b", "c", "d", "e"}, covariance);
            for (int a = 0; a < 5; a++) {
                for (int b = 0; b < 5; b++) {
                    double dot = 0;
                    double cov = 0;
                    for (int j = 0; j < 5; j++) dot += p.vectors[j][a] * p.vectors[j][b];
                    for (double[] row : x) cov += p.score(row, a) * p.score(row, b) / (x.length - 1);
                    assertEquals(a == b ? 1 : 0, dot, 1e-10);
                    // Uncorrelated scores whose variances are the eigenvalues define the solution.
                    assertEquals(a == b ? p.eigenvalues[a] : 0, cov, 1e-9);
                }
                if (a > 0) assertTrue(p.eigenvalues[a] <= p.eigenvalues[a - 1]);
            }
            if (!covariance) assertEquals(5, p.totalVariance(), 1e-10);
        }
    }

    // ------------------------------------------------------------ k-means

    @Test
    public void kmeansFindsTheBestOfAllPartitions() {
        for (long seed = 1; seed <= 6; seed++) {
            double[][] x = cloud(9, 2, seed);
            double best = Double.MAX_VALUE;
            int all = (int) Math.pow(3, 9);
            for (int code = 0; code < all; code++) {
                int[] g = new int[9];
                for (int i = 0, c = code; i < 9; i++, c /= 3) g[i] = c % 3;
                best = Math.min(best, within(x, g, 3));
            }
            Clustering.KMeans k = Clustering.kmeans(x, 3, 25, new Random(1), null);
            assertEquals("seed " + seed, best, k.within, 1e-9);
            assertEquals(within(x, k.group, 3), k.within, 1e-9);
            assertTrue(k.converged);
            assertEquals(9, Arrays.stream(k.sizes).sum());
            for (int c = 1; c < 3; c++) assertTrue(k.sizes[c] <= k.sizes[c - 1]);
        }
    }

    @Test
    public void kmeansRecoversGroupsInALargeSample() {
        // More observations than the starts are compared on, with one group far smaller.
        Random r = new Random(8);
        double[][] x = new double[20000][];
        int[] truth = new int[x.length];
        for (int i = 0; i < x.length; i++) {
            truth[i] = i % 200 == 0 ? 3 : i % 3;
            x[i] = new double[]{truth[i] * 12 + r.nextGaussian(), (truth[i] % 2) * 9 + r.nextGaussian()};
        }
        Clustering.KMeans k = Clustering.kmeans(x, 4, 25, new Random(1), null);
        assertEquals(100, k.sizes[3]);
        int[] label = new int[4];
        for (int i = 0; i < 12; i++) label[truth[i]] = k.group[i];
        for (int i = 0; i < x.length; i++) assertEquals(label[truth[i]], k.group[i]);
    }

    @Test
    public void kmeansCopesWithRepeatedValues() {
        double[][] x = {{1}, {1}, {1}, {1}, {1}, {2}};
        Clustering.KMeans k = Clustering.kmeans(x, 3, 5, new Random(1), null);
        assertEquals(0, k.within, 1e-12);
        assertEquals(6, Arrays.stream(k.sizes).sum());
    }

    private static double within(double[][] x, int[] g, int k) {
        double s = 0;
        for (int c = 0; c < k; c++) {
            List<double[]> in = new ArrayList<>();
            for (int i = 0; i < x.length; i++) if (g[i] == c) in.add(x[i]);
            if (in.isEmpty()) continue;
            double[] m = Clustering.mean(in.toArray(new double[0][]));
            for (double[] row : in) s += Clustering.dist2(row, m);
        }
        return s;
    }

    // ------------------------------------------------------------ hierarchical clustering

    @Test
    public void linkagesMatchTheirDefinitions() {
        for (Clustering.Linkage linkage : Clustering.Linkage.values()) {
            for (long seed = 1; seed <= 4; seed++) {
                double[][] x = cloud(24, 3, seed);
                Clustering.Hierarchy h = Clustering.hierarchical(x, linkage, null);
                List<List<Integer>> groups = new ArrayList<>();
                for (int i = 0; i < x.length; i++) groups.add(new ArrayList<>(List.of(i)));
                for (int step = 0; step < x.length - 1; step++) {
                    int a = -1;
                    int b = -1;
                    double best = Double.MAX_VALUE;
                    for (int i = 0; i < groups.size(); i++) {
                        for (int j = i + 1; j < groups.size(); j++) {
                            double d = between(x, groups.get(i), groups.get(j), linkage);
                            if (d < best) {
                                best = d;
                                a = i;
                                b = j;
                            }
                        }
                    }
                    assertEquals(linkage + " step " + step, best, h.heights[step], 1e-4 * Math.max(1, best));
                    groups.get(a).addAll(groups.remove(b));
                    // The cut into the same number of groups must be the same partition.
                    int[] cut = h.cut(groups.size());
                    for (List<Integer> g : groups) for (int i : g) assertEquals(cut[g.get(0)], cut[i]);
                }
            }
        }
    }

    private static double between(double[][] x, List<Integer> a, List<Integer> b, Clustering.Linkage linkage) {
        if (linkage == Clustering.Linkage.WARDS) {
            double[][] xa = a.stream().map(i -> x[i]).toArray(double[][]::new);
            double[][] xb = b.stream().map(i -> x[i]).toArray(double[][]::new);
            return 2.0 * a.size() * b.size() / (a.size() + b.size())
                    * Clustering.dist2(Clustering.mean(xa), Clustering.mean(xb));
        }
        double min = Double.MAX_VALUE;
        double max = 0;
        double sum = 0;
        for (int i : a) {
            for (int j : b) {
                double d = Math.sqrt(Clustering.dist2(x[i], x[j]));
                min = Math.min(min, d);
                max = Math.max(max, d);
                sum += d;
            }
        }
        switch (linkage) {
            case SINGLE:
                return min;
            case COMPLETE:
                return max;
            default:
                return sum / (a.size() * b.size());
        }
    }

    @Test
    public void cutHeightSeparatesTheGroups() {
        double[][] x = {{0}, {1}, {10}, {11}, {30}};
        Clustering.Hierarchy h = Clustering.hierarchical(x, Clustering.Linkage.SINGLE, null);
        assertArrayEquals(new double[]{1, 1, 9, 19}, h.heights, 1e-5);
        assertArrayEquals(new int[]{0, 0, 1, 1, 2}, h.cut(3));
        assertTrue(h.cutHeight(3) > 1 && h.cutHeight(3) < 9);
    }

    // ------------------------------------------------------------ decision tree

    @Test
    public void rootQuestionIsTheBestOfAll() {
        for (long seed = 1; seed <= 8; seed++) {
            double[][] x = cloud(80, 3, seed);
            Random r = new Random(seed + 100);
            double[] cls = new double[80];
            double[] amount = new double[80];
            for (int i = 0; i < 80; i++) {
                cls[i] = x[i][1] + r.nextGaussian() > 0.4 ? 1 : 0;
                amount[i] = x[i][2] * 3 + r.nextGaussian();
            }
            for (boolean regression : new boolean[]{false, true}) {
                double[] y = regression ? amount : cls;
                DecisionTree.Settings s = new DecisionTree.Settings();
                s.maxDepth = 1;
                s.cp = 0;
                DecisionTree t = DecisionTree.fit(x, y, numeric(3), regression ? null : new String[]{"0", "1"}, s);
                double best = Double.MAX_VALUE;
                for (int f = 0; f < 3; f++) {
                    for (double[] at : x) {
                        double cut = at[f];
                        int left = 0;
                        for (double[] row : x) if (row[f] <= cut) left++;
                        if (left < s.minLeaf || 80 - left < s.minLeaf) continue;
                        best = Math.min(best, impurity(x, y, f, cut, true) + impurity(x, y, f, cut, false));
                    }
                }
                DecisionTree.Node root = t.getRoot();
                assertEquals(best, root.yes.impurity + root.no.impurity, 1e-7);
                assertEquals(80, root.yes.n + root.no.n);
            }
        }
    }

    /** Sum of squares around the mean; for 0/1 outcomes n p (1 - p), half of n times Gini. */
    private static double impurity(double[][] x, double[] y, int f, double cut, boolean left) {
        double n = 0;
        double sum = 0;
        double sq = 0;
        boolean binary = true;
        for (int i = 0; i < y.length; i++) {
            binary &= y[i] == 0 || y[i] == 1;
            if (x[i][f] <= cut != left) continue;
            n++;
            sum += y[i];
            sq += y[i] * y[i];
        }
        return (sq - sum * sum / n) * (binary ? 2 : 1);
    }

    private static DecisionTree.Feature[] numeric(int p) {
        DecisionTree.Feature[] f = new DecisionTree.Feature[p];
        for (int j = 0; j < p; j++) f[j] = new DecisionTree.Feature("x" + j, null);
        return f;
    }

    @Test
    public void leavesKeepTheirPromises() {
        double[][] x = cloud(300, 3, 5);
        double[] y = new double[300];
        for (int i = 0; i < 300; i++) y[i] = x[i][0] > 0 ? (x[i][1] > 0 ? 2 : 1) : 0;
        DecisionTree.Settings s = new DecisionTree.Settings();
        s.minLeaf = 12;
        DecisionTree t = DecisionTree.fit(x, y, numeric(3), new String[]{"a", "b", "c"}, s);
        int n = 0;
        for (DecisionTree.Node leaf : t.leaves()) {
            assertTrue(leaf.n >= 12);
            n += leaf.n;
            double share = 0;
            for (int k = 0; k < 3; k++) share += leaf.share(k);
            assertEquals(1, share, 1e-12);
        }
        assertEquals(300, n);
        assertTrue(t.depth() <= 3);
        // The groups are defined by two cuts, so the tree recovers them exactly.
        for (int i = 0; i < 300; i++) assertEquals((int) y[i], t.classify(x[i]));
    }

    @Test
    public void noiseIsNotGrownIntoATree() {
        double[][] x = cloud(200, 2, 9);
        double[] same = new double[200];
        assertTrue(DecisionTree.fit(x, same, numeric(2), null, new DecisionTree.Settings()).getRoot().isLeaf());
    }

    @Test
    public void categoriesAreSplitAsSets() {
        // Levels 0 and 2 belong together, which no threshold on the codes can say.
        double[][] x = new double[90][1];
        double[] y = new double[90];
        for (int i = 0; i < 90; i++) {
            x[i][0] = i % 3;
            y[i] = i % 3 == 1 ? 1 : 0;
        }
        DecisionTree.Feature[] f = {new DecisionTree.Feature("region", new String[]{"north", "south", "west"})};
        DecisionTree t = DecisionTree.fit(x, y, f, new String[]{"no", "yes"}, new DecisionTree.Settings());
        assertEquals(2, t.leaves().size());
        for (int i = 0; i < 90; i++) assertEquals((int) y[i], t.classify(x[i]));
    }

    // ------------------------------------------------------------ support vector machine

    @Test
    public void separableGroupsGetTheWidestMargin() {
        // The closest points of the two groups are (1, 0) and (3, 0): the boundary is x = 2.
        double[][] x = {{1, 0}, {0, 1}, {0, -1}, {3, 0}, {4, 1}, {4, -1}};
        int[] y = {0, 0, 0, 1, 1, 1};
        Svm.Settings s = new Svm.Settings();
        s.kernel = Svm.Kernel.LINEAR;
        s.c = 1e4;
        Svm m = Svm.fit(x, y, 2, s);
        assertTrue(m.isConverged());
        assertEquals(0, m.decision(new double[]{2, 0}), 1e-2);
        assertEquals(0, m.decision(new double[]{2, 5}), 1e-2);
        assertEquals(1, m.decision(new double[]{1, 0}), 1e-2);
        assertEquals(-1, m.decision(new double[]{3, 0}), 1e-2);
    }

    @Test
    public void overlappingGroupsReachTheOptimum() {
        // The problem is convex, so a solution no nearby change improves is the solution.
        Random r = new Random(4);
        double[][] raw = cloud(80, 2, 12);
        int[] y = new int[80];
        for (int i = 0; i < 80; i++) y[i] = raw[i][0] + 0.5 * raw[i][1] + r.nextGaussian() > 0 ? 0 : 1;
        double[][] x = Clustering.standardize(raw);
        for (double c : new double[]{0.1, 1, 10}) {
            Svm.Settings s = new Svm.Settings();
            s.kernel = Svm.Kernel.LINEAR;
            s.c = c;
            Svm m = Svm.fit(x, y, 2, s);
            double b = m.decision(new double[]{0, 0});
            double[] w = {m.decision(new double[]{1, 0}) - b, m.decision(new double[]{0, 1}) - b};
            double at = objective(x, y, w[0], w[1], b, c);
            for (int k = 0; k < 4000; k++) {
                double step = Math.pow(10, -3 * r.nextDouble());
                double other = objective(x, y, w[0] + step * r.nextGaussian(), w[1] + step * r.nextGaussian(),
                        b + step * r.nextGaussian(), c);
                assertTrue("c = " + c + ": " + other + " < " + at, other >= at - 2e-3 * at);
            }
        }
    }

    private static double objective(double[][] x, int[] y, double w0, double w1, double b, double c) {
        double loss = 0;
        for (int i = 0; i < x.length; i++) {
            double f = w0 * x[i][0] + w1 * x[i][1] + b;
            loss += Math.max(0, 1 - (y[i] == 0 ? f : -f));
        }
        return 0.5 * (w0 * w0 + w1 * w1) + c * loss;
    }

    @Test
    public void curvedKernelSeparatesARing() {
        Random r = new Random(2);
        double[][] x = new double[160][2];
        int[] y = new int[160];
        for (int i = 0; i < 160; i++) {
            double a = 2 * Math.PI * r.nextDouble();
            double radius = i % 2 == 0 ? 0.6 * r.nextDouble() : 1.6 + 0.5 * r.nextDouble();
            x[i][0] = radius * Math.cos(a);
            x[i][1] = radius * Math.sin(a);
            y[i] = i % 2;
        }
        Svm m = Svm.fit(x, y, 2, new Svm.Settings());
        for (int i = 0; i < 160; i++) assertEquals(y[i], m.classify(x[i]));
    }

    @Test
    public void severalGroupsAreToldApart() {
        double[][] x = cloud(90, 2, 6);
        int[] y = new int[90];
        for (int i = 0; i < 90; i++) {
            y[i] = i % 3;
            x[i][0] = x[i][0] * 0.4 + 5 * (i % 3);
            x[i][1] = x[i][1] * 0.3;
        }
        Svm m = Svm.fit(x, y, 3, new Svm.Settings());
        for (int i = 0; i < 90; i++) assertEquals(y[i], m.classify(x[i]));
    }
}
