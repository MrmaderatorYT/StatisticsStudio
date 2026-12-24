package com.ccs.statisticstudio;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStats;
import com.ccs.statisticstudio.graph.GroupPainters;
import com.ccs.statisticstudio.graph.SvgSurface;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Graphs by group: colours, panels, boxes, violins, pyramids and heat maps. */
public class PlotCommandsTest extends CommandTestBase {

    private GraphSpec draw(String line) {
        clearMessages();
        context().setLastGraphSpec(null);
        run(line);
        assertNoErrors();
        GraphSpec spec = context().getLastGraphSpec();
        assertNotNull(line, spec);
        svg(spec);
        return spec;
    }

    /** Draws the graph the way the screen does, small and large; nothing may be off the numbers. */
    static String svg(GraphSpec spec) {
        String out = "";
        for (float[] size : new float[][]{{320, 200}, {900, 560}}) {
            SvgSurface s = new SvgSurface(size[0], size[1]);
            GraphRenderer.render(spec, s, GraphPalette.light(), size[0], size[1]);
            out = s.toSvg();
            assertFalse("NaN reached the drawing", out.contains("NaN"));
            assertFalse("infinity reached the drawing", out.contains("Infinity"));
        }
        return out;
    }

    private double[] values(String var, int foreign) {
        List<Double> v = new ArrayList<>();
        for (int i = 0; i < df().getRowCount(); i++) {
            double d = df().getColumn(var).getDouble(i);
            if (!Double.isNaN(d) && (foreign < 0 || df().getColumn("foreign").getDouble(i) == foreign)) v.add(d);
        }
        double[] a = v.stream().mapToDouble(Double::doubleValue).toArray();
        Arrays.sort(a);
        return a;
    }

    @Test
    public void scatterOverHasOneLayerPerGroup() {
        GraphSpec spec = draw("scatter price weight, over(foreign)");
        assertEquals(2, spec.getLayers().size());
        assertEquals(values("price", 0).length, spec.getLayers().get(0).getXData().length);
        assertEquals(values("price", 1).length, spec.getLayers().get(1).getXData().length);
        assertTrue(spec.isShowLegend());
        int fits = 0;
        for (GraphLayer l : draw("scatter price weight, over(foreign) lfit").getLayers()) if (l.getKind().isFit()) fits++;
        assertEquals(2, fits);
    }

    @Test
    public void panelsShareTheirAxes() {
        GraphSpec spec = draw("scatter price weight, by(rep78)");
        List<GraphSpec> panels = ((GroupPainters.Panels) spec.getPainter()).getPanels();
        assertEquals(5, panels.size());
        for (GraphSpec p : panels) {
            assertEquals(panels.get(0).getMinX(), p.getMinX(), 0);
            assertEquals(panels.get(0).getMaxY(), p.getMaxY(), 0);
        }
        draw("twoway (scatter price weight) (lfit price weight), by(foreign)");
        draw("histogram mpg, by(foreign)");
        draw("kdensity mpg, by(foreign)");
        draw("graph bar price, over(rep78) by(foreign)");
        draw("graph violin price, by(foreign)");
    }

    @Test
    public void plainCommandsStillDrawWhatTheyDid() {
        assertEquals(2, draw("scatter price weight").getLayers().size());
        draw("histogram price");
        draw("line price weight");
        draw("box price");
    }

    @Test
    public void histogramPercentAddsUpInEveryGroup() {
        GraphSpec spec = draw("histogram mpg, over(foreign) percent bins(8)");
        for (GraphLayer l : spec.getLayers()) assertEquals(100, Arrays.stream(l.getYData()).sum(), 1e-9);
        GraphSpec density = draw("histogram mpg, density bins(8)");
        GraphLayer d = density.getLayers().get(0);
        // Columns are drawn a little narrower than the bins they stand for.
        double bin = d.getXData()[1] - d.getXData()[0];
        assertEquals(1, Arrays.stream(d.getYData()).sum() * bin, 1e-9);
        assertTrue(d.getBarWidth() <= bin);
    }

    @Test
    public void boxesUseTheQuartilesOfSummarize() {
        GraphSpec spec = draw("graph box price, over(foreign)");
        double[][][] stats = ((GroupPainters.Boxes) spec.getPainter()).getStats();
        for (int g = 0; g < 2; g++) {
            double[] v = values("price", g);
            double[] box = stats[0][g] != null && stats[0].length == 2 ? stats[0][g] : stats[g][0];
            double q1 = GraphStats.percentile(v, 25);
            double q3 = GraphStats.percentile(v, 75);
            double lo = q1 - 1.5 * (q3 - q1);
            double hi = q3 + 1.5 * (q3 - q1);
            double[] inside = Arrays.stream(v).filter(d -> d >= lo && d <= hi).toArray();
            assertArrayEquals(new double[]{inside[0], q1, GraphStats.percentile(v, 50), q3,
                    inside[inside.length - 1]}, Arrays.copyOf(box, 5), 1e-9);
        }
        draw("graph hbox price mpg");
        draw("box price, over(rep78) horizontal");
    }

    @Test
    public void violinsShowTheDensityWithinTheData() {
        GraphSpec spec = draw("graph violin price, over(foreign)");
        GroupPainters.Violin v = (GroupPainters.Violin) spec.getPainter();
        int drawn = 0;
        for (int s = 0; s < v.getDensity().length; s++) {
            for (int c = 0; c < v.getDensity()[s].length; c++) {
                double[] f = v.getDensity()[s][c];
                double[] at = v.getAt()[s][c];
                if (f == null) continue;
                drawn++;
                double area = 0;
                for (int i = 1; i < f.length; i++) area += (f[i] + f[i - 1]) / 2 * (at[i] - at[i - 1]);
                // The shape stops at the extreme values, so a little of the area is cut off.
                assertTrue("area " + area, area > 0.8 && area < 1.005);
                assertEquals(values("price", c)[0], at[0], 1e-9);
            }
        }
        assertEquals(2, drawn);
    }

    @Test
    public void pyramidCountsBothSides() {
        GraphSpec spec = draw("graph pyramid mpg, over(foreign)");
        double[][] v = ((GroupPainters.Pyramid) spec.getPainter()).getValues();
        assertEquals(values("mpg", 0).length, Arrays.stream(v[0]).sum(), 0);
        assertEquals(values("mpg", 1).length, Arrays.stream(v[1]).sum(), 0);
        v = ((GroupPainters.Pyramid) draw("graph pyramid mpg, over(foreign) percent").getPainter()).getValues();
        assertEquals(100, Arrays.stream(v[0]).sum(), 1e-9);
        assertEquals(100, Arrays.stream(v[1]).sum(), 1e-9);
        clearMessages();
        run("graph pyramid mpg, over(rep78)");
        assertErrorContains("exactly two groups; rep78 has 5");
    }

    @Test
    public void heatmapShowsTheCorrelations() {
        double[][] r = ((GroupPainters.Heatmap) draw("graph heatmap price mpg weight").getPainter()).getValues();
        int n = df().getRowCount();
        double[] x = new double[n];
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = df().getColumn("price").getDouble(i);
            y[i] = df().getColumn("mpg").getDouble(i);
        }
        double mx = Arrays.stream(x).average().orElse(0);
        double my = Arrays.stream(y).average().orElse(0);
        double sxy = 0;
        double sxx = 0;
        double syy = 0;
        for (int i = 0; i < n; i++) {
            sxy += (x[i] - mx) * (y[i] - my);
            sxx += (x[i] - mx) * (x[i] - mx);
            syy += (y[i] - my) * (y[i] - my);
        }
        assertEquals(sxy / Math.sqrt(sxx * syy), r[1][0], 1e-12);
        assertEquals(r[1][0], r[0][1], 0);
        assertEquals(1, r[2][2], 1e-12);
        draw("graph heatmap price mpg weight, half");
    }

    @Test
    public void stackedPercentBarsReachOneHundred() {
        String svg = svg(draw("graph bar, over(foreign) over(rep78) stack percent"));
        assertTrue(svg.contains(">100<"));
        draw("graph hbar (mean) price, over(foreign) over(rep78)");
        draw("graph bar price mpg, over(foreign) stack");
    }

    @Test
    public void mistakesAreExplained() {
        String[][] cases = {
                {"scatter price weight, over(nothere)", "variable nothere not found"},
                {"scatter price mpg weight, over(foreign)", "only one y variable"},
                {"scatter price weight, over(price)", "distinct values"},
                {"histogram mpg, bins(0)", "bins() must be between"},
                {"graph heatmap price", "at least two variables"},
                {"graph heatmap price mpg, by(foreign)", "by() is not allowed"},
                {"graph bar price mpg, over(foreign) over(rep78)", "only one variable allowed"},
                {"box", "syntax"},
        };
        for (String[] c : cases) {
            clearMessages();
            run(c[0]);
            assertErrorContains(c[1]);
        }
    }
}
