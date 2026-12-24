package com.ccs.statisticstudio.engine;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/** K-means and agglomerative hierarchical clustering on complete numeric data. */
public final class Clustering {

    /** Pairwise dissimilarities are held in memory, so their number has to be bounded. */
    public static final int MAX_HIERARCHICAL = 4000;

    private Clustering() {
    }

    // =====================================================================
    // k-means
    // =====================================================================

    /** Above this many observations the starts of k-means are compared on a random part. */
    public static final int START_SAMPLE = 5000;

    /** The best of several k-means runs. */
    public static final class KMeans {
        /** Cluster of each observation, 0..k-1, largest cluster first. */
        public int[] group;
        public double[][] centers;
        public int[] sizes;
        /** Sum of squared distances to the own centre. */
        public double within;
        /** The same sum with every observation in one cluster. */
        public double total;
        public int iterations;
        public boolean converged;
    }

    /**
     * Lloyd's algorithm from k-means++ starts. The run with the smallest within sum of
     * squares wins, because any single start can settle in a poor local optimum.
     *
     * @param check called once per iteration so that the user can stop a long run; may be null
     */
    public static KMeans kmeans(double[][] x, int k, int starts, Random rng, Runnable check) {
        int n = x.length;
        if (k < 1 || k > n) {
            throw new IllegalArgumentException("k() must be between 1 and the number of observations, " + n
                    + "\nr(198);");
        }
        KMeans best;
        if (n <= START_SAMPLE || k > START_SAMPLE / 10) {
            best = bestOf(x, k, starts, rng, check);
        } else {
            // On a large dataset the starts compete on a random part of it, and only the
            // winner runs on everything. One start on all the data goes with it, in case
            // the part missed a small distant cluster.
            double[][] centers = bestOf(sample(x, START_SAMPLE, rng), k, starts, rng, check).centers;
            best = lloyd(x, centers, check);
            KMeans full = lloyd(x, plusPlus(x, k, rng), check);
            if (full.within < best.within) best = full;
        }
        double[] mean = mean(x);
        for (double[] row : x) best.total += dist2(row, mean);
        bySize(best);
        return best;
    }

    private static KMeans bestOf(double[][] x, int k, int starts, Random rng, Runnable check) {
        KMeans best = null;
        for (int s = 0; s < Math.max(1, starts); s++) {
            KMeans r = lloyd(x, plusPlus(x, k, rng), check);
            if (best == null || r.within < best.within) best = r;
        }
        return best;
    }

    /** {@code m} different rows of {@code x} drawn at random. */
    private static double[][] sample(double[][] x, int m, Random rng) {
        int[] index = new int[x.length];
        for (int i = 0; i < index.length; i++) index[i] = i;
        double[][] out = new double[m][];
        for (int i = 0; i < m; i++) {
            int j = i + rng.nextInt(index.length - i);
            out[i] = x[index[j]];
            index[j] = index[i];
        }
        return out;
    }

    /** k-means++: each further centre is drawn with probability proportional to its distance. */
    private static double[][] plusPlus(double[][] x, int k, Random rng) {
        int n = x.length;
        double[][] c = new double[k][];
        c[0] = x[rng.nextInt(n)].clone();
        double[] d = new double[n];
        Arrays.fill(d, Double.MAX_VALUE);
        for (int j = 1; j < k; j++) {
            double sum = 0;
            for (int i = 0; i < n; i++) {
                d[i] = Math.min(d[i], dist2(x[i], c[j - 1]));
                sum += d[i];
            }
            int pick = n - 1;
            if (sum > 0) {
                double u = rng.nextDouble() * sum;
                for (int i = 0; i < n; i++) {
                    u -= d[i];
                    if (u < 0) {
                        pick = i;
                        break;
                    }
                }
            } else {
                pick = rng.nextInt(n);
            }
            c[j] = x[pick].clone();
        }
        return c;
    }

    private static KMeans lloyd(double[][] x, double[][] c, Runnable check) {
        int n = x.length;
        int k = c.length;
        int p = x[0].length;
        int[] g = new int[n];
        Arrays.fill(g, -1);
        KMeans r = new KMeans();
        for (int it = 1; it <= 300; it++) {
            if (check != null) check.run();
            boolean changed = false;
            double within = 0;
            double worst = -1;
            int farthest = 0;
            for (int i = 0; i < n; i++) {
                int best = 0;
                double bd = Double.MAX_VALUE;
                for (int j = 0; j < k; j++) {
                    double d = dist2(x[i], c[j]);
                    if (d < bd) {
                        bd = d;
                        best = j;
                    }
                }
                if (g[i] != best) {
                    g[i] = best;
                    changed = true;
                }
                within += bd;
                if (bd > worst) {
                    worst = bd;
                    farthest = i;
                }
            }
            r.within = within;
            r.iterations = it;
            if (!changed) {
                r.converged = true;
                break;
            }
            int[] size = new int[k];
            double[][] sum = new double[k][p];
            for (int i = 0; i < n; i++) {
                size[g[i]]++;
                for (int v = 0; v < p; v++) sum[g[i]][v] += x[i][v];
            }
            for (int j = 0; j < k; j++) {
                if (size[j] == 0) {
                    // An emptied cluster restarts at the observation served worst.
                    c[j] = x[farthest].clone();
                } else {
                    for (int v = 0; v < p; v++) c[j][v] = sum[j][v] / size[j];
                }
            }
        }
        r.group = g;
        r.centers = c;
        r.sizes = new int[k];
        for (int v : g) r.sizes[v]++;
        return r;
    }

    /** Numbers the clusters by size, so the labels do not depend on the random start. */
    private static void bySize(KMeans r) {
        int k = r.sizes.length;
        Integer[] order = new Integer[k];
        for (int i = 0; i < k; i++) order[i] = i;
        final double[][] c = r.centers;
        Arrays.sort(order, (a, b) -> {
            if (r.sizes[a] != r.sizes[b]) return Integer.compare(r.sizes[b], r.sizes[a]);
            for (int v = 0; v < c[a].length; v++) {
                int cmp = Double.compare(c[a][v], c[b][v]);
                if (cmp != 0) return cmp;
            }
            return 0;
        });
        int[] rank = new int[k];
        double[][] centers = new double[k][];
        int[] sizes = new int[k];
        for (int i = 0; i < k; i++) {
            rank[order[i]] = i;
            centers[i] = c[order[i]];
            sizes[i] = r.sizes[order[i]];
        }
        for (int i = 0; i < r.group.length; i++) r.group[i] = rank[r.group[i]];
        r.centers = centers;
        r.sizes = sizes;
    }

    // =====================================================================
    // Hierarchical clustering
    // =====================================================================

    public enum Linkage {
        SINGLE("singlelinkage", "single linkage"), COMPLETE("completelinkage", "complete linkage"),
        AVERAGE("averagelinkage", "average linkage"), WARDS("wardslinkage", "Ward's linkage");

        public final String token;
        public final String title;

        Linkage(String token, String title) {
            this.token = token;
            this.title = title;
        }

        /** Stata's names and their abbreviations: {@code wards}, {@code average}, {@code single}. */
        public static Linkage parse(String s) {
            String t = s.toLowerCase(Locale.ROOT);
            if (t.length() < 4) return null;
            for (Linkage l : values()) if (l.token.startsWith(t)) return l;
            return null;
        }
    }

    /** The merge history: {@code n - 1} merges ordered by height. */
    public static final class Hierarchy {
        public Linkage linkage;
        public int n;
        /** The clusters joined by merge {@code i}: an observation below n, else merge id - n. */
        public int[][] merges;
        /** Dissimilarity of each merge; squared Euclidean for Ward's method, as in Stata. */
        public double[] heights;

        /** Splits the tree into {@code k} groups, numbered in the order observations meet them. */
        public int[] cut(int k) {
            if (k < 1 || k > n) {
                throw new IllegalArgumentException("groups() must be between 1 and " + n + "\nr(198);");
            }
            int[] parent = new int[2 * n - 1];
            for (int i = 0; i < parent.length; i++) parent[i] = i;
            for (int m = 0; m < n - k; m++) {
                parent[merges[m][0]] = n + m;
                parent[merges[m][1]] = n + m;
            }
            int[] label = new int[2 * n - 1];
            Arrays.fill(label, -1);
            int next = 0;
            int[] out = new int[n];
            for (int i = 0; i < n; i++) {
                int r = i;
                while (parent[r] != r) r = parent[r];
                // Path compression keeps long chains linear.
                int q = i;
                while (parent[q] != r && parent[q] != q) {
                    int up = parent[q];
                    parent[q] = r;
                    q = up;
                }
                if (label[r] < 0) label[r] = next++;
                out[i] = label[r];
            }
            return out;
        }

        /** A height between the last merge kept and the first one undone by {@link #cut}. */
        public double cutHeight(int k) {
            if (k <= 1 || k > n) return Double.NaN;
            double above = heights[n - k];
            double below = n - k - 1 >= 0 ? heights[n - k - 1] : 0;
            return (above + below) / 2;
        }
    }

    /**
     * Agglomerative clustering by the nearest-neighbour chain, which needs n squared steps
     * instead of n cubed and is exact for these four linkages.
     */
    public static Hierarchy hierarchical(double[][] x, Linkage linkage, Runnable check) {
        int n = x.length;
        if (n < 2) throw new IllegalArgumentException("insufficient observations\nr(2001);");
        if (n > MAX_HIERARCHICAL) {
            throw new IllegalArgumentException("hierarchical clustering is limited to " + MAX_HIERARCHICAL
                    + " observations; " + n + " in the sample. Use cluster kmeans, or an if or in range\nr(498);");
        }
        boolean ward = linkage == Linkage.WARDS;
        // Condensed upper triangle; float keeps 4000 observations at about 32 MB.
        float[][] d = new float[n][];
        for (int i = 0; i < n; i++) {
            if (check != null) check.run();
            d[i] = new float[i];
            for (int j = 0; j < i; j++) {
                double v = dist2(x[i], x[j]);
                d[i][j] = (float) (ward ? v : Math.sqrt(v));
            }
        }
        int[] size = new int[n];
        Arrays.fill(size, 1);
        boolean[] alive = new boolean[n];
        Arrays.fill(alive, true);
        int[] chain = new int[n];
        int len = 0;
        int[][] raw = new int[n - 1][2];
        double[] h = new double[n - 1];
        for (int m = 0; m < n - 1; m++) {
            if (check != null) check.run();
            if (len == 0) {
                int first = 0;
                while (!alive[first]) first++;
                chain[len++] = first;
            }
            int a;
            int b;
            while (true) {
                a = chain[len - 1];
                b = len > 1 ? chain[len - 2] : -1;
                float best = b >= 0 ? get(d, a, b) : Float.MAX_VALUE;
                for (int j = 0; j < n; j++) {
                    if (!alive[j] || j == a) continue;
                    float v = get(d, a, j);
                    if (v < best || b < 0) {
                        best = v;
                        b = j;
                    }
                }
                if (len > 1 && b == chain[len - 2]) break;
                chain[len++] = b;
            }
            len -= 2;
            double dab = get(d, a, b);
            raw[m][0] = a;
            raw[m][1] = b;
            h[m] = dab;
            // b carries the merged cluster on; a is retired.
            for (int j = 0; j < n; j++) {
                if (!alive[j] || j == a || j == b) continue;
                double da = get(d, a, j);
                double db = get(d, b, j);
                double v;
                switch (linkage) {
                    case SINGLE:
                        v = Math.min(da, db);
                        break;
                    case COMPLETE:
                        v = Math.max(da, db);
                        break;
                    case AVERAGE:
                        v = (size[a] * da + size[b] * db) / (size[a] + size[b]);
                        break;
                    default:
                        double t = size[a] + size[b] + size[j];
                        v = ((size[a] + size[j]) * da + (size[b] + size[j]) * db - size[j] * dab) / t;
                }
                set(d, b, j, (float) v);
            }
            size[b] += size[a];
            alive[a] = false;
        }
        return ordered(linkage, n, raw, h);
    }

    /** Sorts the chain's merges by height and renames clusters by the merge that made them. */
    private static Hierarchy ordered(Linkage linkage, int n, int[][] raw, double[] h) {
        Integer[] order = new Integer[n - 1];
        for (int i = 0; i < order.length; i++) order[i] = i;
        // Stable, so equal heights stay in the order in which they were merged.
        Arrays.sort(order, (a, b) -> Double.compare(h[a], h[b]));
        int[] up = new int[n];
        int[] id = new int[n];
        for (int i = 0; i < n; i++) {
            up[i] = i;
            id[i] = i;
        }
        Hierarchy r = new Hierarchy();
        r.linkage = linkage;
        r.n = n;
        r.merges = new int[n - 1][2];
        r.heights = new double[n - 1];
        for (int m = 0; m < n - 1; m++) {
            int a = find(up, raw[order[m]][0]);
            int b = find(up, raw[order[m]][1]);
            r.merges[m][0] = Math.min(id[a], id[b]);
            r.merges[m][1] = Math.max(id[a], id[b]);
            r.heights[m] = h[order[m]];
            up[a] = b;
            id[b] = n + m;
        }
        return r;
    }

    private static int find(int[] up, int i) {
        while (up[i] != i) {
            up[i] = up[up[i]];
            i = up[i];
        }
        return i;
    }

    private static float get(float[][] d, int i, int j) {
        return i > j ? d[i][j] : d[j][i];
    }

    private static void set(float[][] d, int i, int j, float v) {
        if (i > j) d[i][j] = v;
        else d[j][i] = v;
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    static double dist2(double[] a, double[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) {
            double d = a[i] - b[i];
            s += d * d;
        }
        return s;
    }

    static double[] mean(double[][] x) {
        double[] m = new double[x[0].length];
        for (double[] row : x) for (int j = 0; j < m.length; j++) m[j] += row[j] / x.length;
        return m;
    }

    /** Column standard deviations with n - 1; 0 for a constant column. */
    public static double[] sd(double[][] x) {
        double[] m = mean(x);
        double[] s = new double[m.length];
        for (double[] row : x) for (int j = 0; j < m.length; j++) s[j] += (row[j] - m[j]) * (row[j] - m[j]);
        for (int j = 0; j < s.length; j++) s[j] = x.length < 2 ? 0 : Math.sqrt(s[j] / (x.length - 1));
        return s;
    }

    /** Columns rescaled to mean 0 and standard deviation 1; a constant column becomes 0. */
    public static double[][] standardize(double[][] x) {
        double[] m = mean(x);
        double[] s = sd(x);
        double[][] z = new double[x.length][m.length];
        for (int i = 0; i < x.length; i++) {
            for (int j = 0; j < m.length; j++) z[i][j] = s[j] > 0 ? (x[i][j] - m[j]) / s[j] : 0;
        }
        return z;
    }
}
