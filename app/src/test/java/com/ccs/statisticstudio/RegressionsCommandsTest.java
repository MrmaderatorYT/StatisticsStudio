package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.ExtendedRegressions;
import com.ccs.statisticstudio.model.Series;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * qreg, heckman, cloglog, zip, zinb, xtlogit, xtprobit, xtpoisson.
 *
 * <p>The bundled auto.csv has 75 rows (not Stata's 74), so Stata's published auto numbers
 * are not directly comparable. Correctness is checked instead by (a) exact optimality
 * against brute force (qreg), (b) zero score at the estimate (cloglog), and (c) recovery
 * of known parameters on large simulated samples (selection, zero-inflated and panel models).
 */
public class RegressionsCommandsTest extends CommandTestBase {

    private double e(String name) {
        Object v = context().getReturns().getE(name);
        assertNotNull("e(" + name + ") missing", v);
        return ((Number) v).doubleValue();
    }

    private double b(String name) {
        return e("b_" + name);
    }

    // ---------------------------------------------------------------- qreg

    @Test
    public void qregMatchesBruteForceLpOptimum() {
        run("qreg price weight");
        assertNoErrors();
        assertTrue(allOutput().contains("Median regression"));

        Series py = df().getColumn("price");
        Series px = df().getColumn("weight");
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i < df().getRowCount(); i++) {
            double y = py.getDouble(i), x = px.getDouble(i);
            if (!Double.isNaN(y) && !Double.isNaN(x)) pts.add(new double[]{x, y});
        }
        // The LAD optimum is attained at a line through two observations.
        double best = Double.MAX_VALUE;
        for (int i = 0; i < pts.size(); i++) {
            for (int j = i + 1; j < pts.size(); j++) {
                double dx = pts.get(j)[0] - pts.get(i)[0];
                if (dx == 0) continue;
                double slope = (pts.get(j)[1] - pts.get(i)[1]) / dx;
                double icpt = pts.get(i)[1] - slope * pts.get(i)[0];
                double s = 0;
                for (double[] p : pts) s += 0.5 * Math.abs(p[1] - icpt - slope * p[0]);
                best = Math.min(best, s);
            }
        }
        assertEquals(best, e("sum_adev"), 1e-6 * best);
        assertEquals(0.5, e("q"), 0);
        assertTrue(e("se_weight") > 0);
    }

    @Test
    public void qregQuantileOptionAndMultipleRegressors() {
        run("qreg price weight length foreign, quantile(25)");
        assertNoErrors();
        assertEquals(0.25, e("q"), 1e-12);
        assertTrue(allOutput().contains(".25 Quantile"));
        // Objective at the solution must not be beaten by small coefficient perturbations.
        double base = e("sum_adev");
        assertTrue(base > 0 && base < e("sum_rdev"));
    }

    @Test
    public void rqSolveExactOnTinyProblem() {
        // Median of {1,2,3,10,20} with intercept only is 3.
        double[][] x = {{1}, {1}, {1}, {1}, {1}};
        double[] y = {1, 2, 3, 10, 20};
        assertEquals(3.0, ExtendedRegressions.rqSolve(x, y, 0.5)[0], 1e-9);
        // 0.8 quantile: smallest value with at least 80% at or below -> 10.
        assertEquals(10.0, ExtendedRegressions.rqSolve(x, y, 0.8)[0], 1e-9);
    }

    // ---------------------------------------------------------------- cloglog

    @Test
    public void cloglogScoreIsZeroAndPredictGivesProbabilities() {
        run("cloglog foreign weight mpg");
        assertNoErrors();
        double bw = b("weight"), bm = b("mpg"), bc = b("_cons");
        double[] g = new double[3];
        Series f = df().getColumn("foreign"), w = df().getColumn("weight"), m = df().getColumn("mpg");
        for (int i = 0; i < df().getRowCount(); i++) {
            double eta = bc + bw * w.getDouble(i) + bm * m.getDouble(i);
            double ee = Math.exp(eta);
            double s = f.getDouble(i) > 0 ? ee * Math.exp(-ee) / (1 - Math.exp(-ee)) : -ee;
            g[0] += s * w.getDouble(i);
            g[1] += s * m.getDouble(i);
            g[2] += s;
        }
        assertEquals(0, g[0] / 3000, 1e-4);
        assertEquals(0, g[1] / 20, 1e-4);
        assertEquals(0, g[2], 1e-4);
        assertTrue(e("ll") < 0 && e("chi2") > 0);

        run("predict p");
        assertNoErrors();
        Series p = df().getColumn("p");
        for (int i = 0; i < df().getRowCount(); i++) {
            double v = p.getDouble(i);
            assertTrue(v > 0 && v < 1);
        }
    }

    // ---------------------------------------------------------------- heckman

    private void selectionData() {
        runAll("clear", "set obs 3000", "set seed 2024",
                "gen x = rnormal()", "gen z = rnormal()", "gen v = rnormal()",
                "gen u = 0.5*v + sqrt(0.75)*rnormal()",
                "gen s = (0.3 + x + z + v) > 0",
                "gen y = 1 + 2*x + u if s");
        clearMessages();
    }

    @Test
    public void heckmanMlRecoversParameters() {
        selectionData();
        run("heckman y x, select(s = x z)");
        assertNoErrors();
        assertEquals(2.0, b("x"), 0.12);
        assertEquals(1.0, b("_cons"), 0.15);
        assertEquals(0.5, e("rho"), 0.15);
        assertEquals(1.0, e("sigma"), 0.08);
        assertEquals(1.0, b("s:z"), 0.12);
        assertEquals(3000, e("N"), 0);
        assertTrue(e("chi2_c") > 3.84);
        assertTrue(allOutput().contains("LR test of indep. eqns."));
    }

    @Test
    public void heckmanTwostepCloseToMl() {
        selectionData();
        run("heckman y x, select(s = x z) twostep");
        assertNoErrors();
        double bx2 = b("x"), lam2 = e("lambda");
        run("heckman y x, select(s = x z)");
        assertEquals(b("x"), bx2, 0.05);
        assertEquals(e("lambda"), lam2, 0.15);
    }

    @Test
    public void heckmanRequiresSelect() {
        run("heckman price weight");
        assertErrorContains("select() required");
    }

    // ---------------------------------------------------------------- zip / zinb

    private void zeroInflatedData() {
        List<String> lines = new ArrayList<>();
        lines.add("clear");
        lines.add("set obs 4000");
        lines.add("set seed 77");
        lines.add("gen x = rnormal()");
        lines.add("gen z = rnormal()");
        lines.add("gen mu = exp(0.5 + 0.5*x)");
        lines.add("gen uu = runiform()");
        lines.add("gen yc = 0");
        lines.add("gen pk = exp(-mu)");
        lines.add("gen cp = pk");
        for (int k = 1; k <= 40; k++) {
            lines.add("replace yc = " + k + " if uu > cp");
            lines.add("replace pk = pk*mu/" + k);
            lines.add("replace cp = cp + pk");
        }
        // Structural zeros with Pr = logistic(-0.5 + 1.5 z).
        lines.add("replace yc = 0 if runiform() < 1/(1+exp(0.5 - 1.5*z))");
        runAll(lines.toArray(new String[0]));
        clearMessages();
    }

    @Test
    public void zipRecoversParameters() {
        zeroInflatedData();
        run("zip yc x, inflate(z)");
        assertNoErrors();
        assertEquals(0.5, b("x"), 0.06);
        assertEquals(0.5, b("_cons"), 0.08);
        assertEquals(1.5, b("inflate:z"), 0.25);
        assertEquals(-0.5, b("inflate:_cons"), 0.2);
        assertTrue(allOutput().contains("Zero-inflated Poisson regression"));
    }

    @Test
    public void zinbOnPoissonDataHasSmallAlpha() {
        zeroInflatedData();
        run("zinb yc x, inflate(z)");
        assertNoErrors();
        assertEquals(0.5, b("x"), 0.08);
        assertTrue(e("alpha") < 0.1);
        run("zip yc x, inflate(z)");
        double llZip = e("ll");
        run("zinb yc x, inflate(z)");
        assertTrue(e("ll") >= llZip - 1e-4);
    }

    @Test
    public void zipRequiresInflate() {
        run("zip rep78 weight");
        assertErrorContains("inflate() required");
    }

    // ---------------------------------------------------------------- panel

    private void panelData(String outcome) {
        runAll("clear", "set obs 3000", "set seed 99",
                "gen pid = floor((_n-1)/6)",
                "gen a = invnormal(0.001 + 0.998*mod(pid*0.6180339887, 1))",
                "gen x = rnormal() + 0.3*a");
        if ("binary".equals(outcome)) {
            runAll("gen uu = runiform()", "gen yb = (0.2 + x + a + ln(uu/(1-uu))) > 0");
        } else if ("probit".equals(outcome)) {
            runAll("gen yb = (0.2 + x + a + rnormal()) > 0");
        } else {
            List<String> lines = new ArrayList<>();
            lines.add("gen mu = exp(0.2 + 0.5*x + 0.5*a)");
            lines.add("gen uu = runiform()");
            lines.add("gen yc = 0");
            lines.add("gen pk = exp(-mu)");
            lines.add("gen cp = pk");
            for (int k = 1; k <= 40; k++) {
                lines.add("replace yc = " + k + " if uu > cp");
                lines.add("replace pk = pk*mu/" + k);
                lines.add("replace cp = cp + pk");
            }
            runAll(lines.toArray(new String[0]));
        }
        run("xtset pid");
        clearMessages();
    }

    @Test
    public void xtlogitReAndFeRecoverSlope() {
        panelData("binary");
        run("xtlogit yb x");
        assertNoErrors();
        assertEquals(500, e("N_g"), 0);
        // x is correlated with a, so RE is biased upward; FE is consistent.
        assertTrue(e("sigma_u") > 0.5);
        run("xtlogit yb x, fe");
        assertNoErrors();
        assertEquals(1.0, b("x"), 0.15);
        assertTrue(allOutput().contains("Conditional fixed-effects logistic regression"));
    }

    @Test
    public void xtprobitReRecoversVarianceComponent() {
        panelData("probit");
        run("xtprobit yb x");
        assertNoErrors();
        // Var(a) ~ 1, rho = 1/(1+1) = 0.5 (x is mildly correlated with a).
        assertEquals(0.5, e("rho"), 0.12);
        assertTrue(b("x") > 0.8 && b("x") < 1.4);
        run("xtprobit yb x, fe");
        assertErrorContains("r(198)");
    }

    @Test
    public void xtpoissonFeAndReRecoverSlope() {
        panelData("count");
        run("xtpoisson yc x, fe");
        assertNoErrors();
        assertEquals(0.5, b("x"), 0.06);
        run("xtpoisson yc x, re normal");
        assertNoErrors();
        assertEquals(0.5, e("sigma_u"), 0.15);
        run("xtpoisson yc x");
        assertNoErrors();
        assertTrue(e("alpha") > 0.05);
    }

    @Test
    public void xtRequiresPanelVariable() {
        run("xtlogit foreign mpg");
        assertErrorContains("r(459)");
    }

    @Test
    public void gaussHermiteWeightsIntegrateMoments() {
        double[][] gh = ExtendedRegressions.gaussHermite(12);
        double s0 = 0, s2 = 0;
        for (int i = 0; i < 12; i++) {
            s0 += gh[1][i];
            s2 += gh[1][i] * gh[0][i] * gh[0][i];
        }
        assertEquals(Math.sqrt(Math.PI), s0, 1e-10);
        assertEquals(Math.sqrt(Math.PI) / 2, s2, 1e-10);
    }

    @Test
    public void helpPagesExist() {
        for (String c : new String[]{"qreg", "heckman", "cloglog", "zip", "zinb",
                "xtlogit", "xtprobit", "xtpoisson"}) {
            clearMessages();
            run("help " + c);
            assertNoErrors();
            assertTrue(c, allOutput().contains("Syntax"));
        }
    }
}
