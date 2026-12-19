package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.GraphCommands;
import com.ccs.statisticstudio.graph.ChartPainters;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStats;
import com.ccs.statisticstudio.graph.TwowayBuilder;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

public class GraphCommandsTest extends CommandTestBase {

    private static final double EPS = 1e-6;

    // ------------------------------------------------------------ numerics

    @Test
    public void percentileUsesSummarizeDetailDefinition() {
        // Stata: nP/100 = j + g; g > 0 -> x(j+1), else (x(j) + x(j+1))/2
        double[] four = {1, 2, 3, 4};
        assertEquals(1.5, GraphStats.percentile(four, 25), EPS);
        assertEquals(2.5, GraphStats.percentile(four, 50), EPS);
        double[] five = {1, 2, 3, 4, 5};
        assertEquals(2, GraphStats.percentile(five, 25), EPS);
        assertEquals(3, GraphStats.percentile(five, 50), EPS);
        assertEquals(4, GraphStats.percentile(five, 75), EPS);
    }

    @Test
    public void defaultBandwidthFollowsStataFormula() {
        // x = 1..10: sd = 3.02765, IQR = p75 - p25 = 8 - 3 = 5, 5/1.349 = 3.70645
        // h = 0.9 * min(3.02765, 3.70645) * 10^-0.2 = 1.719286
        double[] x = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        assertEquals(0.9 * Math.sqrt(55.0 / 6.0) * Math.pow(10, -0.2), GraphStats.defaultBandwidth(x), 1e-12);
        assertEquals(1.719286, GraphStats.defaultBandwidth(x), 1e-6);
        // Heavy tails: IQR branch is used. {0,0,0,0,1,1,1,1,100}: p25=0, p75=1
        double[] t = {0, 0, 0, 0, 1, 1, 1, 1, 100};
        assertEquals(0.9 * (1 / 1.349) * Math.pow(9, -0.2), GraphStats.defaultBandwidth(t), 1e-12);
    }

    @Test
    public void kernelsIntegrateToOne() {
        for (GraphStats.Kernel k : GraphStats.Kernel.values()) {
            double sum = 0;
            double step = 1e-3;
            for (double z = -6; z <= 6; z += step) sum += k.weight(z) * step;
            assertEquals(k.token, 1.0, sum, 2e-3);
        }
    }

    @Test
    public void gaussianKdeMatchesHandComputation() {
        double[] data = {1, 2, 4};
        double[] f = GraphStats.kde(data, new double[]{2}, GraphStats.Kernel.GAUSSIAN, 1.0);
        double phi = 1 / Math.sqrt(2 * Math.PI);
        double expected = (phi * Math.exp(-0.5) + phi + phi * Math.exp(-2)) / 3.0;
        assertEquals(expected, f[0], 1e-12);
    }

    @Test
    public void qnormUsesPlottingPositionsOverNPlusOne() {
        double[] x = {1, 2, 3};
        double[][] q = GraphStats.qnormPoints(x);
        // mean 2, sd 1; invnormal(0.25) = -0.6744898
        assertEquals(2 - 0.6744897502, q[0][0], 1e-6);
        assertEquals(2, q[0][1], 1e-9);
        double[][] p = GraphStats.pnormPoints(x);
        assertEquals(0.25, p[0][0], EPS);
        assertEquals(0.1586552539, p[1][0], 1e-6); // Phi(-1)
    }

    @Test
    public void barStatisticsByForeign() throws Exception {
        GraphSpec spec = GraphCommands.buildBarSpec(df(), "price", "foreign", false);
        ChartPainters.Bar bar = (ChartPainters.Bar) spec.getPainter();
        double[][] v = field(bar, "values");
        assertEquals(meanWhere("price", "foreign", 0), v[0][0], 1e-9);
        assertEquals(meanWhere("price", "foreign", 1), v[0][1], 1e-9);

        spec = GraphCommands.buildBarSpec(df(), "(count) mpg", "rep78", true);
        v = field((ChartPainters.Bar) spec.getPainter(), "values");
        assertEquals(5, v[0].length);
        assertEquals(countWhere("mpg", "rep78", 1), v[0][0], EPS);
        assertEquals(countWhere("mpg", "rep78", 3), v[0][2], EPS);
    }

    @Test
    public void barWithoutVariablesShowsPercent() throws Exception {
        GraphSpec spec = GraphCommands.buildBarSpec(df(), "", "foreign", false);
        double[][] v = field((ChartPainters.Bar) spec.getPainter(), "values");
        double n0 = countWhere("foreign", "foreign", 0);
        double n1 = countWhere("foreign", "foreign", 1);
        assertEquals(100.0 * n0 / (n0 + n1), v[0][0], 1e-9);
        assertEquals(100.0 * n1 / (n0 + n1), v[0][1], 1e-9);
    }

    @Test
    public void pieCountsGroups() throws Exception {
        GraphSpec spec = GraphCommands.buildPieSpec(df(), "", "foreign");
        double[] v = field((ChartPainters.Pie) spec.getPainter(), "values");
        assertEquals(countWhere("foreign", "foreign", 0), v[0], EPS);
        assertEquals(countWhere("foreign", "foreign", 1), v[1], EPS);
    }

    @Test
    public void exportSizesFollowTheSharedExportOptions() {
        GraphExportOptions svg = GraphExportOptions.fromCommand("a.svg", n -> null, n -> false, null);
        assertEquals(1920, svg.width);
        assertEquals(1200, svg.height);
        GraphExportOptions png = GraphExportOptions.fromCommand("a.png",
                n -> n.equals("width") ? "1200" : null, n -> false, null);
        assertEquals(1200, png.width);
        assertEquals(750, png.height);
    }

    // ------------------------------------------------------------ commands

    @Test
    public void kdensityCommandStoresBandwidth() {
        run("kdensity price, normal");
        assertNoErrors();
        double expected = GraphStats.defaultBandwidth(GraphStats.sortedFinite(col("price")));
        assertEquals(expected, context().getReturns().getR("bwidth"), 1e-9);
        GraphSpec spec = context().getLastGraphSpec();
        assertEquals(2, spec.getLayers().size());
        assertEquals(50, spec.getLayers().get(0).getXData().length, EPS);
    }

    @Test
    public void kdensityRejectsUnknownKernel() {
        run("kdensity price, kernel(foo)");
        assertErrorContains("r(198)");
    }

    @Test
    public void qnormPnormAndIfQualifier() {
        run("qnorm mpg if foreign == 1");
        assertNoErrors();
        assertEquals(countWhere("mpg", "foreign", 1), context().getLastGraphSpec().getLayers().get(0).getXData().length, EPS);
        run("pnorm price");
        assertNoErrors();
    }

    @Test
    public void graphBarHbarPieMatrixRun() {
        runAll("graph bar (mean) price mpg, over(foreign) title(\"Means\")",
                "graph hbar (sum) weight, over(rep78)",
                "graph pie, over(rep78)",
                "graph matrix price mpg weight, half");
        assertNoErrors();
        assertNotNull(context().getLastGraphSpec().getPainter());
    }

    @Test
    public void graphUnknownVariableErrors() {
        run("graph bar nosuchvar, over(foreign)");
        assertErrorContains("r(111)");
    }

    @Test
    public void coefplotUsesEstimationCi() throws Exception {
        run("regress price mpg weight");
        run("coefplot, drop(_cons)");
        assertNoErrors();
        ChartPainters.Interval p = (ChartPainters.Interval) context().getLastGraphSpec().getPainter();
        double[] est = field(p, "est");
        double[] lo = field(p, "lo");
        assertEquals(2, est.length);
        // 95% CI = b - invttail(df_r, .025) * se, exactly as regress reports it
        double b = context().getReturns().getE("b_mpg");
        double se = context().getReturns().getE("se_mpg");
        double dfr = context().getReturns().getE("df_r");
        assertEquals(b, est[0], 1e-12);
        assertEquals(b - com.ccs.statisticstudio.engine.Distributions.invttail(dfr, 0.025) * se, lo[0], 1e-9);
    }

    @Test
    public void coefplotWithoutEstimatesFails() {
        run("coefplot");
        assertErrorContains("r(301)");
    }

    @Test
    public void marginsplotAfterMargins() {
        runAll("logit foreign mpg weight", "margins, dydx(*)", "marginsplot");
        assertNoErrors();
        assertNotNull(context().getLastGraphSpec().getPainter());
    }

    @Test
    public void rvfplotResidualsSumToZero() {
        runAll("regress price mpg weight", "rvfplot");
        assertNoErrors();
        GraphLayer pts = context().getLastGraphSpec().getLayers().get(0);
        double s = 0;
        for (double r : pts.getYData()) s += r;
        assertEquals(context().getReturns().getE("N"), pts.getYData().length, EPS);
        assertEquals(0, s, 1e-5);
    }

    @Test
    public void graphExportSvgOfBarChart() throws Exception {
        run("graph bar price, over(foreign)");
        run("graph export bars.svg, width(1200)");
        assertNoErrors();
        File f = new File(tempDir(), "bars.svg");
        assertTrue(f.exists());
        String svg = new String(Files.readAllBytes(f.toPath()), "UTF-8");
        assertTrue(svg.contains("<svg"));
        assertTrue(svg.contains("Domestic") || svg.contains(">0<"));
        run("graph export bars.svg");
        assertErrorContains("r(602)");
    }

    @Test
    public void graphExportRejectsUnknownFormat() {
        run("qnorm price");
        run("graph export fig.jpg");
        assertErrorContains("r(198)");
    }

    @Test
    public void painterSpecRendersToSvg() {
        GraphSpec spec = GraphCommands.buildPieSpec(df(), "", "rep78");
        String svg = TwowayBuilder.toSvg(spec, GraphPalette.light(), 900, 620);
        assertTrue(svg.contains("%"));
    }

    @Test
    public void helpPagesExist() {
        run("help kdensity");
        assertNoErrors();
        assertTrue(allOutput().contains("bandwidth"));
    }

    // ------------------------------------------------------------ helpers

    private double meanWhere(String var, String by, double value) {
        double s = 0;
        int n = 0;
        for (int i = 0; i < df().getRowCount(); i++) {
            double b = df().getColumn(by).getDouble(i);
            double v = df().getColumn(var).getDouble(i);
            if (b == value && !com.ccs.statisticstudio.model.StatMissingValue.isMissing(v) && !Double.isNaN(v)) {
                s += v;
                n++;
            }
        }
        return s / n;
    }

    private double countWhere(String var, String by, double value) {
        int n = 0;
        for (int i = 0; i < df().getRowCount(); i++) {
            double b = df().getColumn(by).getDouble(i);
            double v = df().getColumn(var).getDouble(i);
            if (b == value && !com.ccs.statisticstudio.model.StatMissingValue.isMissing(v) && !Double.isNaN(v)) n++;
        }
        return n;
    }

    private double[] col(String name) {
        int n = df().getRowCount();
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = df().getColumn(name).getDouble(i);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    static { assertNull(null); }
}
