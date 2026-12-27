package com.ccs.statisticstudio.graph;

import com.ccs.statisticstudio.engine.DecisionTree;

import java.util.ArrayList;
import java.util.List;

/**
 * Painters for models that are understood by looking at them: a decision tree, the map of
 * a classifier's predictions, a dendrogram, and principal components with their loadings.
 */
public final class ModelPainters {

    private ModelPainters() {
    }

    // ------------------------------------------------------------------ decision tree

    /**
     * A tree drawn from the top down. Every fork asks its question, "yes" goes left, and
     * every leaf states its percentage (or mean) and how many observations stand behind it.
     */
    public static class Tree implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final DecisionTree tree;

        public Tree(DecisionTree tree) {
            this.tree = tree;
        }

        public DecisionTree getTree() {
            return tree;
        }

        private static final class Placed {
            DecisionTree.Node node;
            float x;
            float y;
            float halfWidth;
            float halfHeight;
            /** Horizontal room the subtree may use. */
            float room;
            Placed yes;
            Placed no;
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            ChartPainters.titles(spec, s, p, w);
            float f = ChartPainters.fs(p);
            String[] legend = tree.isRegression() ? new String[0] : tree.getClasses();
            ChartPainters.Box box = ChartPainters.box(spec, s, p, 16f, legend);
            box.left = 16f;
            float top = (spec.getSubtitle().isEmpty() ? 62f : 78f) * f
                    + (box.legend == LegendPosition.TOP ? 30f * f : 0f);
            float bottom = 14f * f + box.noteBand + (box.legend == LegendPosition.BOTTOM ? 34f * f : 0f);
            float areaW = Math.max(1f, w - box.left - Math.max(16f, box.right - 16f));
            float areaH = Math.max(1f, h - top - bottom);

            int leaves = tree.leaves().size();
            int rows = tree.depth() + 1;
            float slot = areaW / leaves;
            float rowH = areaH / rows;
            float[] nextLeaf = {0f};
            Placed root = place(tree.getRoot(), box.left, top, slot, rowH, f, nextLeaf);
            // Shrinking all leaves together keeps equal things the same size.
            float leafText = 34f * f;
            float smallText = 19f * f;
            for (DecisionTree.Node t : tree.leaves()) {
                float room = Math.min(slot * 0.86f, 190f * f);
                float wide = s.measureText(headline(t), leafText);
                if (wide > room) leafText *= room / wide;
                float below = Math.max(s.measureText("n = " + t.n, smallText), s.measureText(caption(t), smallText));
                if (below > room) smallText *= room / below;
            }
            edges(root, s, p, f);
            nodes(root, s, p, f, leafText, smallText);
            ChartPainters.legend(legend, s, p, box, w, h, false);
            ChartPainters.note(spec, s, p, box, h);
        }

        private Placed place(DecisionTree.Node t, float left, float top, float slot, float rowH, float f,
                             float[] nextLeaf) {
            Placed q = new Placed();
            q.node = t;
            q.y = top + (t.depth + 0.5f) * rowH;
            if (t.isLeaf()) {
                q.x = left + (nextLeaf[0] + 0.5f) * slot;
                nextLeaf[0]++;
                q.room = slot;
                q.halfWidth = Math.min(slot * 0.47f, 105f * f);
                q.halfHeight = Math.min(rowH * 0.36f, 52f * f);
                return q;
            }
            q.yes = place(t.yes, left, top, slot, rowH, f, nextLeaf);
            q.no = place(t.no, left, top, slot, rowH, f, nextLeaf);
            q.x = (q.yes.x + q.no.x) / 2f;
            q.room = q.yes.room + q.no.room;
            q.halfWidth = Math.min(q.room * 0.46f, 210f * f);
            q.halfHeight = Math.min(rowH * 0.28f, 38f * f);
            return q;
        }

        private void edges(Placed q, GraphSurface s, GraphPalette p, float f) {
            if (q.yes == null) return;
            float size = 19f * f;
            for (Placed c : new Placed[]{q.yes, q.no}) {
                float y0 = q.y + q.halfHeight;
                float y1 = c.y - c.halfHeight;
                s.line(q.x, y0, c.x, y1, p.axis, 2.5f * ChartPainters.ls(p), false);
                boolean yes = c == q.yes;
                float t = 0.55f;
                s.text(GraphText.of(yes ? "yes" : "no"), q.x + (c.x - q.x) * t + (yes ? -8f : 8f) * f, y0 + (y1 - y0) * t,
                        p.text, size, yes ? GraphSurface.Align.RIGHT : GraphSurface.Align.LEFT, true, 0);
                edges(c, s, p, f);
            }
        }

        private void nodes(Placed q, GraphSurface s, GraphPalette p, float f, float leafText, float smallText) {
            if (q.yes != null) {
                question(q, s, p, f);
                nodes(q.yes, s, p, f, leafText, smallText);
                nodes(q.no, s, p, f, leafText, smallText);
                return;
            }
            DecisionTree.Node t = q.node;
            int fill = leafColor(t, p);
            s.rect(q.x - q.halfWidth, q.y - q.halfHeight, q.x + q.halfWidth, q.y + q.halfHeight, fill, p.axis, 1.5f);
            float strip = tree.isRegression() ? 0f : Math.min(10f * f, q.halfHeight * 0.3f);
            float inner = q.halfHeight * 2 - strip;
            String caption = caption(t);
            boolean named = !caption.isEmpty();
            float big = Math.min(leafText, inner * (named ? 0.4f : 0.52f));
            float small = Math.min(smallText, inner * (named ? 0.22f : 0.3f));
            float y = q.y - q.halfHeight + (inner - big - small * (named ? 2.6f : 1.35f)) / 2f + big * 0.86f;
            int ink = ChartPainters.labelOn(fill);
            if (named) {
                s.text(caption, q.x, y - big * 0.86f + small * 0.9f, ink, small, GraphSurface.Align.CENTER, false, 0);
                y += small * 1.25f;
            }
            s.text(headline(t), q.x, y, ink, big, GraphSurface.Align.CENTER, true, 0);
            s.text("n = " + t.n, q.x, y + small * 1.35f, ink, small, GraphSurface.Align.CENTER, false, 0);
            if (strip > 0) {
                // The class shares as a bar along the bottom edge.
                float x = q.x - q.halfWidth;
                float full = q.halfWidth * 2;
                for (int k = 0; k < t.counts.length; k++) {
                    if (t.counts[k] <= 0) continue;
                    float part = (float) (full * t.share(k));
                    int c = p.groupColor(k);
                    s.rect(x, q.y + q.halfHeight - strip, x + part, q.y + q.halfHeight, c, 0, 0f);
                    x += part;
                }
            }
        }

        private void question(Placed q, GraphSurface s, GraphPalette p, float f) {
            String text = tree.question(q.node) + "?";
            int fill = GraphColors.blend(p.neutral(), p.axis, 0.14f);
            float max = q.halfWidth * 2 - 16f * f;
            float size = 22f * f;
            List<String> lines = new ArrayList<>();
            lines.add(text);
            float wide = s.measureText(text, size);
            if (wide > max) {
                int cut = text.indexOf(" < ");
                if (cut < 0) cut = text.indexOf(" = ");
                lines.clear();
                lines.add(text.substring(0, cut));
                lines.add(text.substring(cut + 1));
                wide = Math.max(s.measureText(lines.get(0), size), s.measureText(lines.get(1), size));
                if (wide > max) {
                    float shrunk = Math.max(size * max / wide, 12f * f);
                    for (int i = 0; i < 2; i++) lines.set(i, GroupPainters.fit(lines.get(i), max, shrunk, s));
                    size = shrunk;
                    wide = max;
                }
            }
            float hh = Math.max(q.halfHeight * (lines.size() == 1 ? 0.72f : 1f), size * 0.62f * lines.size());
            float hw = Math.min(q.halfWidth, wide / 2f + 16f * f);
            s.rect(q.x - hw, q.y - hh, q.x + hw, q.y + hh, fill, p.axis, 2f);
            // The edges were drawn to the full height of the row's box.
            if (hh < q.halfHeight) {
                s.line(q.x, q.y + hh, q.x, q.y + q.halfHeight, p.axis, 2.5f * ChartPainters.ls(p), false);
                if (q.node.depth > 0) {
                    s.line(q.x, q.y - q.halfHeight, q.x, q.y - hh, p.axis, 2.5f * ChartPainters.ls(p), false);
                }
            }
            float y = q.y - (lines.size() - 1) * size * 0.58f + size * 0.35f;
            for (String line : lines) {
                s.text(line, q.x, y, p.title, size, GraphSurface.Align.CENTER, false, 0);
                y += size * 1.16f;
            }
        }

        /** Two classes: the share of the second. More: the share of the commonest. Else the mean. */
        String headline(DecisionTree.Node t) {
            if (tree.isRegression()) return number(t.mean);
            return percent(t.share(tree.getClasses().length == 2 ? 1 : t.majority()));
        }

        /** Which group the headline is about, where it differs from leaf to leaf. */
        String caption(DecisionTree.Node t) {
            if (tree.isRegression() || tree.getClasses().length == 2) return "";
            return ChartPainters.clip(tree.getClasses()[t.majority()], 14);
        }

        private int leafColor(DecisionTree.Node t, GraphPalette p) {
            if (tree.isRegression()) {
                double lo = Double.MAX_VALUE;
                double hi = -Double.MAX_VALUE;
                for (DecisionTree.Node l : tree.leaves()) {
                    lo = Math.min(lo, l.mean);
                    hi = Math.max(hi, l.mean);
                }
                double at = hi > lo ? (t.mean - lo) / (hi - lo) : 0.5;
                return GraphColors.blend(p.neutral(), p.seriesColor(0), (float) (0.08 + 0.47 * at));
            }
            int k = t.majority();
            double even = 1.0 / tree.getClasses().length;
            double sure = (t.share(k) - even) / (1 - even);
            return GraphColors.blend(p.neutral(), p.groupColor(k), (float) (0.08 + 0.32 * sure));
        }
    }

    /** Whole percent, but never "100%" or "0%" unless it is exactly that. */
    public static String percent(double share) {
        double v = share * 100;
        if (v > 0 && v < 1) return "<1%";
        if (v < 100 && v > 99) return ">99%";
        return Math.round(v) + "%";
    }

    /** A mean to about four significant digits. */
    static String number(double v) {
        double a = Math.abs(v);
        if (a >= 1000 || v == Math.rint(v)) return String.format(java.util.Locale.US, "%.0f", v);
        if (a >= 100) return String.format(java.util.Locale.US, "%.1f", v);
        if (a >= 1) return String.format(java.util.Locale.US, "%.2f", v);
        return String.format(java.util.Locale.US, "%.3g", v);
    }

    // ------------------------------------------------------------------ prediction regions

    /**
     * Where in the plane of two predictors a classifier gives which answer, with the
     * observations on top. {@code mono} is the printed-book look: two greys, white and
     * black points.
     */
    public static class Regions implements GraphPainter {
        private static final long serialVersionUID = 1L;
        private static final int[] MONO_FILL = {0xFF9C9C9C, 0xFFDDDDDD};
        private static final int[] MONO_POINT = {0xFFFFFFFF, 0xFF000000};
        final String[] classes;
        /** Predicted class per cell, {@code [row from the bottom][column]}. */
        final int[][] cells;
        /** x from, x to, y from, y to. */
        final double[] extent;
        final double[] x;
        final double[] y;
        final int[] observed;
        final boolean mono;

        public Regions(String[] classes, int[][] cells, double[] extent, double[] x, double[] y, int[] observed,
                       boolean mono) {
            this.classes = classes;
            this.cells = cells;
            this.extent = extent;
            this.x = x;
            this.y = y;
            this.observed = observed;
            this.mono = mono;
        }

        public int[][] getCells() {
            return cells;
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            GraphPalette own = p;
            if (mono) {
                own = p.copy();
                own.seriesOverrides = MONO_POINT;
            }
            GraphSpec inner = new GraphSpec().setTitle(spec.getTitle()).setSubtitle(spec.getSubtitle())
                    .setXTitle(spec.getXTitle()).setYTitle(spec.getYTitle()).setNote(spec.getNote())
                    .setShowLegend(spec.isLegendRequested());
            int[] perClass = new int[classes.length];
            for (int c : observed) perClass[c]++;
            float marker = x.length > 1500 ? 3f : x.length > 400 ? 4.5f : 6.5f;
            for (int k = 0; k < classes.length; k++) {
                double[] px = new double[Math.max(1, perClass[k])];
                double[] py = new double[px.length];
                px[0] = Double.NaN;
                py[0] = Double.NaN;
                int n = 0;
                for (int i = 0; i < x.length; i++) {
                    if (observed[i] != k) continue;
                    px[n] = x[i];
                    py[n++] = y[i];
                }
                GraphLayer layer = new GraphLayer(GraphLayer.Kind.SCATTER, classes[k], "");
                layer.setData(px, py);
                layer.setMarkerSize(marker);
                inner.addLayer(layer);
                layer.setColorIndex(k);
                layer.setGrouped(true);
                layer.setLegendLabel(classes[k]);
            }
            inner.setRanges(extent[0], extent[1], extent[2], extent[3]);

            GraphRenderer.Frame f = GraphRenderer.layout(inner, own, s, w, h);
            int rows = cells.length;
            int cols = cells[0].length;
            // Blocks of equal rows and runs of equal cells become one rectangle each. They
            // overlap by more than a pixel, or anti-aliasing would leave a seam between them.
            float lap = 1.5f;
            for (int r = 0; r < rows; ) {
                int next = r + 1;
                while (next < rows && java.util.Arrays.equals(cells[next], cells[r])) next++;
                float bottom = f.top + f.height - f.height * r / rows;
                float top = Math.max(f.top, f.top + f.height - f.height * next / rows - lap);
                int from = 0;
                for (int c = 1; c <= cols; c++) {
                    if (c < cols && cells[r][c] == cells[r][from]) continue;
                    float right = Math.min(f.left + f.width, f.left + f.width * c / cols + lap);
                    s.rect(f.left + f.width * from / cols, top, right, bottom, fill(cells[r][from], p), 0, 0f);
                    from = c;
                }
                r = next;
            }
            // A thin rim keeps a point visible on a region of its own colour.
            int rim = mono ? GraphColors.BLACK : p.neutral();
            GraphRenderer.render(inner, new OffsetSurface(s, 0, 0) {
                @Override
                public void circle(float cx, float cy, float radius, int color, boolean filled) {
                    super.circle(cx, cy, radius, color, filled);
                    // In the legend the point lies on the page, where black may meet black.
                    boolean inside = cx <= f.left + f.width && cy >= f.top && cy <= f.top + f.height;
                    super.circle(cx, cy, radius, inside ? rim : p.axis, false);
                }
            }, own, w, h);
        }

        private int fill(int k, GraphPalette p) {
            if (mono) return MONO_FILL[Math.min(k, 1)];
            return GraphColors.blend(p.neutral(), p.groupColor(k), 0.26f);
        }
    }

    // ------------------------------------------------------------------ dendrogram

    /** The merge history of a hierarchical clustering, heights being dissimilarities. */
    public static class Dendrogram implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final String[] leaves;
        /** The two children of merge {@code i}: a leaf below {@code leaves.length}, else a merge. */
        final int[][] merges;
        final double[] heights;
        /** Group of each leaf, or null when the tree is not cut. */
        final int[] group;
        /** Height the tree is cut at, or NaN. */
        final double cut;

        public Dendrogram(String[] leaves, int[][] merges, double[] heights, int[] group, double cut) {
            this.leaves = leaves;
            this.merges = merges;
            this.heights = heights;
            this.group = group;
            this.cut = cut;
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            ChartPainters.titles(spec, s, p, w);
            float f = ChartPainters.fs(p);
            float l = ChartPainters.ls(p);
            int n = leaves.length;
            double max = 0;
            for (double v : heights) max = Math.max(max, v);
            double[] r = {0, max > 0 ? max * 1.05 : 1};
            float titleOffset = ChartPainters.valueTitleOffset(s, p, r);
            float left = Math.max(120f * f, titleOffset + 24f * f);
            float right = 24f;
            float top = 70f * f;
            float pw = Math.max(1f, w - left - right);
            float slot = pw / n;
            float size = Math.min(20f * f, Math.max(9f * f, slot * 0.8f));
            float widest = 0;
            for (String t : leaves) widest = Math.max(widest, s.measureText(ChartPainters.clip(t, 18), size));
            boolean upright = widest > slot * 0.95f;
            float noteBand = spec.getNote().isEmpty() ? 0f : 28f * f;
            float xTitle = spec.getXTitle().isEmpty() ? 0f : 30f * f;
            float bottom = (upright ? widest + 22f * f : 40f * f) + noteBand + xTitle;
            float ph = Math.max(1f, h - top - bottom);
            ChartPainters.valueAxis(s, p, r, false, left, top, pw, ph);
            s.line(left, top, left, top + ph, p.axis, 2f, false);
            if (!spec.getYTitle().isEmpty()) {
                s.text(spec.getYTitle(), left - titleOffset, top + ph / 2f, p.title, 24f * f, GraphSurface.Align.CENTER,
                        false, -90f);
            }

            int total = n + merges.length;
            float[] x = new float[total];
            float[] y = new float[total];
            int[] g = new int[total];
            List<Integer> order = new ArrayList<>();
            order(total - 1, order);
            for (int i = 0; i < order.size(); i++) x[order.get(i)] = left + (i + 0.5f) * slot;
            for (int i = 0; i < n; i++) {
                y[i] = top + ph;
                g[i] = group == null ? -1 : group[i];
            }
            for (int i = 0; i < merges.length; i++) {
                int a = merges[i][0];
                int b = merges[i][1];
                int id = n + i;
                x[id] = (x[a] + x[b]) / 2f;
                y[id] = (float) (top + ph - ph * heights[i] / r[1]);
                g[id] = g[a] == g[b] ? g[a] : -2;
                int colour = group == null ? p.seriesColor(0) : g[id] >= 0 ? p.groupColor(g[id]) : p.axis;
                s.polyline(new float[]{x[a], x[a], x[b], x[b]}, new float[]{y[a], y[id], y[id], y[b]}, colour, 2.5f * l);
                // The stem of a group that joins others higher up keeps the group's colour.
                for (int c : new int[]{a, b}) {
                    if (group != null && g[id] < 0 && g[c] >= 0) {
                        s.line(x[c], y[c], x[c], y[id], p.groupColor(g[c]), 2.5f * l, false);
                    }
                }
            }
            if (!Double.isNaN(cut) && cut > 0 && cut < r[1]) {
                float cy = (float) (top + ph - ph * cut / r[1]);
                s.line(left, cy, left + pw, cy, p.title, 2f, true);
            }
            for (int i = 0; i < n; i++) {
                String t = ChartPainters.clip(leaves[i], 18);
                int ink = group == null ? p.text : p.groupColor(group[i]);
                if (upright) {
                    s.text(t, x[i] + size * 0.35f, top + ph + 10f * f, ink, size, GraphSurface.Align.RIGHT, false, -90f);
                } else {
                    s.text(t, x[i], top + ph + 28f * f, ink, size, GraphSurface.Align.CENTER, false, 0);
                }
            }
            if (xTitle > 0) {
                s.text(spec.getXTitle(), left + pw / 2f, h - noteBand - 12f * f, p.title, 24f * f,
                        GraphSurface.Align.CENTER, false, 0);
            }
            if (noteBand > 0) {
                s.text(spec.getNote(), left, h - 8f * f, p.text, 20f * f, GraphSurface.Align.LEFT, false, 0);
            }
        }

        /** Leaves from left to right, without recursion: a chain can be as deep as it is long. */
        private void order(int root, List<Integer> out) {
            java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
            todo.push(root);
            while (!todo.isEmpty()) {
                int id = todo.pop();
                if (id < leaves.length) {
                    out.add(id);
                } else {
                    todo.push(merges[id - leaves.length][1]);
                    todo.push(merges[id - leaves.length][0]);
                }
            }
        }
    }

    // ------------------------------------------------------------------ biplot

    /** A scatter of component scores with one arrow per variable. */
    public static class Biplot implements GraphPainter {
        private static final long serialVersionUID = 1L;
        final GraphSpec scores;
        final String[] names;
        /** Arrow tips in the units of the score axes. */
        final double[][] tips;

        public Biplot(GraphSpec scores, String[] names, double[][] tips) {
            this.scores = scores;
            this.names = names;
            this.tips = tips;
        }

        @Override
        public boolean needsHeight() {
            return true;
        }

        @Override
        public void paint(GraphSpec spec, GraphSurface s, GraphPalette p, float w, float h) {
            scores.setTitle(spec.getTitle()).setSubtitle(spec.getSubtitle()).setNote(spec.getNote())
                    .setXTitle(spec.getXTitle()).setYTitle(spec.getYTitle()).setShowLegend(spec.isLegendRequested());
            GraphRenderer.render(scores, new OffsetSurface(s, 0, 0), p, w, h);
            GraphRenderer.Frame f = GraphRenderer.layout(scores, p, s, w, h);
            float fs = ChartPainters.fs(p);
            float l = ChartPainters.ls(p);
            float ox = f.toPixelX(0);
            float oy = f.toPixelY(0);
            int colour = p.title;
            List<float[]> taken = new ArrayList<>();
            for (int i = 0; i < names.length; i++) {
                float x = f.toPixelX(tips[i][0]);
                float y = f.toPixelY(tips[i][1]);
                float len = (float) Math.hypot(x - ox, y - oy);
                if (len < 1f) continue;
                float ux = (x - ox) / len;
                float uy = (y - oy) / len;
                float head = Math.min(14f * fs, len * 0.5f);
                s.line(ox, oy, x - ux * head * 0.8f, y - uy * head * 0.8f, colour, 2.5f * l, false);
                s.polygon(new float[]{x, x - ux * head - uy * head * 0.4f, x - ux * head + uy * head * 0.4f},
                        new float[]{y, y - uy * head + ux * head * 0.4f, y - uy * head - ux * head * 0.4f}, colour, 1f);
                float size = 21f * fs;
                GraphSurface.Align a = ux > 0.35f ? GraphSurface.Align.LEFT
                        : ux < -0.35f ? GraphSurface.Align.RIGHT : GraphSurface.Align.CENTER;
                float tx = x + ux * 8f * fs;
                float ty = y + uy * 10f * fs + (uy > 0.35f ? size * 0.75f : uy < -0.35f ? 0f : size * 0.35f);
                String name = ChartPainters.clip(names[i], 16);
                // A halo in the surface colour keeps the name legible over the points.
                float wide = s.measureText(name, size);
                float hx = a == GraphSurface.Align.LEFT ? tx : a == GraphSurface.Align.RIGHT ? tx - wide : tx - wide / 2;
                ty = freeLine(taken, hx, hx + wide, ty, size, f);
                s.polygon(new float[]{hx - 3, hx + wide + 3, hx + wide + 3, hx - 3},
                        new float[]{ty - size * 0.85f, ty - size * 0.85f, ty + size * 0.25f, ty + size * 0.25f},
                        p.neutral(), 0.72f);
                s.text(name, tx, ty, colour, size, a, true, 0);
            }
        }

        /** The baseline nearest {@code y} where a label does not cover an earlier one. */
        private static float freeLine(List<float[]> taken, float x0, float x1, float y, float size,
                                      GraphRenderer.Frame f) {
            float best = y;
            for (int step = 0; step <= 8; step++) {
                // 0, one line down, one up, two down, two up ...
                float t = y + (step % 2 == 1 ? 1 : -1) * ((step + 1) / 2) * size * 1.05f;
                if (t < f.top + size || t > f.top + f.height) continue;
                boolean free = true;
                for (float[] o : taken) free &= x1 < o[0] || x0 > o[1] || Math.abs(t - o[2]) >= size;
                if (free) {
                    best = t;
                    break;
                }
            }
            taken.add(new float[]{x0, x1, best});
            return best;
        }
    }
}
