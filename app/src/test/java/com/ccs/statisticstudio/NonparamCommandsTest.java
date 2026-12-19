package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.Nonparametric;

import org.junit.Test;

/**
 * Nonparametric tests. Engine-level checks use published reference values (R / textbook);
 * command-level checks use the bundled auto dataset (75 obs in this build) and values
 * derived by hand from the same data.
 */
public class NonparamCommandsTest extends CommandTestBase {

    private double r(String name) {
        return context().getReturns().getR(name);
    }

    // ---------------- engine: reference values ----------------

    @Test
    public void swilkMatchesRWomenData() {
        // R: shapiro.test(women$height) -> W = 0.96359, p = 0.7545
        double[] h = new double[15];
        for (int i = 0; i < 15; i++) h[i] = 58 + i;
        double[] w = Nonparametric.swilk(h);
        assertEquals(0.96359, w[0], 5e-5);
        assertEquals(0.7545, w[3], 5e-4);
        // R: shapiro.test(women$weight) -> W = 0.96036, p = 0.6986
        double[] wt = {115, 117, 120, 123, 126, 129, 132, 135, 139, 142, 146, 150, 154, 159, 164};
        double[] w2 = Nonparametric.swilk(wt);
        assertEquals(0.96036, w2[0], 5e-5);
        assertEquals(0.6986, w2[3], 5e-4);
    }

    @Test
    public void fisherTeaTasting() {
        // Fisher's lady tasting tea: two-sided 0.4857, one-sided 0.2429
        long[][] t = {{3, 1}, {1, 3}};
        double[] p = Nonparametric.fisherExact(t, 1_000_000);
        assertEquals(0.4857, p[0], 1e-4);
        assertEquals(0.2429, p[1], 1e-4);
        // Same table padded with an empty row goes through the r x c enumerator
        double[] g = Nonparametric.fisherExact(new long[][]{{3, 1}, {1, 3}, {0, 0}}, 1_000_000);
        assertEquals(p[0], g[0], 1e-12);
    }

    @Test
    public void fisherRxCSymmetricUnderTranspose() {
        long[][] t = {{2, 0, 3}, {1, 4, 0}, {0, 2, 2}};
        long[][] tt = {{2, 1, 0}, {0, 4, 2}, {3, 0, 2}};
        double a = Nonparametric.fisherExact(t, 10_000_000)[0];
        double b = Nonparametric.fisherExact(tt, 10_000_000)[0];
        assertEquals(a, b, 1e-12);
        assertTrue(a > 0 && a < 1);
    }

    @Test
    public void ksExactNoOverlap() {
        // 1,2,3 vs 4,5,6: D = 1, exact P = 2 / C(6,3) = 0.1
        boolean[] b = {false, true, true, true, true, true, true};
        assertEquals(0.1, Nonparametric.ksExact(3, 3, 1.0, b), 1e-12);
    }

    @Test
    public void kendallByHand() {
        // x = 1..4, y = 1,3,2,4: concordant 5, discordant 1 -> S = 4, tau = 4/6
        double[] k = Nonparametric.kendall(new double[]{1, 2, 3, 4}, new double[]{1, 3, 2, 4});
        assertEquals(4, k[0], 0);
        assertEquals(4.0 / 6, k[1], 1e-12);
        assertEquals(4.0 / 6, k[2], 1e-12);
        // Var(S) = n(n-1)(2n+5)/18 = 4*3*13/18
        assertEquals(Math.sqrt(4 * 3 * 13 / 18.0), k[3], 1e-12);
    }

    @Test
    public void midranks() {
        double[] r = Nonparametric.ranks(new double[]{10, 20, 20, 5});
        assertEquals(2, r[0], 0);
        assertEquals(3.5, r[1], 0);
        assertEquals(3.5, r[2], 0);
        assertEquals(1, r[3], 0);
    }

    // ---------------- commands on auto ----------------

    @Test
    public void ranksumByForeign() {
        run("ranksum mpg, by(foreign)");
        assertNoErrors();
        assertEquals(54, r("N_1"), 0);
        assertEquals(21, r("N_2"), 0);
        // unadjusted variance n1 n2 (n+1)/12 = 54*21*76/12 = 7182
        assertTrue(allOutput().contains("7182.00"));
        assertEquals(2052, r("sum_exp"), 1e-9);
        assertEquals(-3.414, r("z"), 1e-3);
        assertEquals(0.0006, r("p"), 1e-4);
    }

    @Test
    public void ranksumRejectsThreeGroups() {
        run("ranksum mpg, by(rep78)");
        assertErrorContains("r(420)");
    }

    @Test
    public void signrankAgainstConstantAndVariable() {
        run("signrank mpg = 20");
        assertNoErrors();
        assertEquals(3, r("N_tie"), 0);
        assertEquals(1644 + 1200 + 6, r("sum_pos") + r("sum_neg") + 6, 1e-9);
        assertEquals(1.175, r("z"), 1e-3);
        run("signrank mpg = turn");
        assertNoErrors();
        assertTrue(r("z") < -7);
    }

    @Test
    public void kwallisByRep78() {
        run("kwallis mpg, by(rep78)");
        assertNoErrors();
        assertEquals(4, r("df"), 0);
        assertEquals(9.522, r("chi2"), 1e-3);
        assertTrue(r("chi2_adj") >= r("chi2"));
    }

    @Test
    public void spearmanAndKtau() {
        run("spearman mpg price");
        assertNoErrors();
        assertEquals(-0.5320, r("rho"), 1e-4);
        run("spearman mpg price weight, stats(rho p)");
        assertNoErrors();
        run("ktau mpg price");
        assertNoErrors();
        assertEquals(-1070, r("score"), 0);
        assertEquals(-1070 / (75 * 74 / 2.0), r("tau_a"), 1e-12);
        assertTrue(Math.abs(r("tau_b")) > Math.abs(r("tau_a")));
    }

    @Test
    public void ksmirnovTwoSampleAndOneSample() {
        run("ksmirnov mpg, by(foreign)");
        assertNoErrors();
        assertEquals(0.5106, r("D"), 1e-4);
        assertTrue(r("p_exact") < 0.001);
        run("ksmirnov mpg = normal((mpg-21.2933)/5.7134)");
        assertNoErrors();
        assertTrue(r("D") > 0 && r("D") < 0.2);
    }

    @Test
    public void swilkCommand() {
        run("swilk mpg trunk");
        assertNoErrors();
        assertTrue(allOutput().contains("Shapiro-Wilk"));
        assertTrue(r("p") > 0 && r("p") < 1);
    }

    @Test
    public void tabulateTwowayStatistics() {
        run("tabulate rep78 foreign, chi2 lrchi2 V exact expected");
        assertNoErrors();
        assertEquals(70, r("N"), 0);
        assertEquals(26.7881, r("chi2"), 1e-4);
        // Cramer's V = sqrt(chi2 / (N * min(r-1, c-1)))
        assertEquals(Math.sqrt(r("chi2") / 70), r("CramersV"), 1e-12);
        assertTrue(r("p_exact") < 0.001);
        assertTrue(allOutput().contains("expected frequency"));
    }

    @Test
    public void tabulateWithoutOptionsUnchanged() {
        run("tabulate rep78 foreign");
        assertNoErrors();
        assertTrue(!allOutput().contains("Fisher"));
    }

    @Test
    public void prtestForms() {
        run("prtest foreign == .4");
        assertNoErrors();
        // p = 21/75 = .28, z = (.28-.4)/sqrt(.4*.6/75)
        assertEquals((0.28 - 0.4) / Math.sqrt(0.24 / 75), r("z"), 1e-12);
        runAll("gen hi = mpg > 20", "prtest hi, by(foreign)");
        assertNoErrors();
        assertEquals(-3.5621, r("z"), 1e-4);
        run("prtest mpg == .5");
        assertErrorContains("r(450)");
    }

    @Test
    public void sdtestForms() {
        run("sdtest mpg == 5");
        assertNoErrors();
        assertEquals(74 * r("sd") * r("sd") / 25, r("chi2"), 1e-9);
        run("sdtest mpg, by(foreign)");
        assertNoErrors();
        assertEquals(r("sd_1") * r("sd_1") / (r("sd_2") * r("sd_2")), r("F"), 1e-12);
        assertEquals(53, r("df_1"), 0);
        assertEquals(0.0452, r("p"), 1e-4);
    }

    @Test
    public void ifQualifierRestrictsSample() {
        run("ranksum mpg if rep78 > 2, by(foreign)");
        assertNoErrors();
        assertEquals(44, r("N_1"), 0);
    }

    @Test
    public void helpPagesExist() {
        for (String c : new String[]{"ranksum", "signrank", "kwallis", "spearman", "ktau",
                "ksmirnov", "swilk", "prtest", "sdtest"}) {
            clearMessages();
            run("help " + c);
            assertTrue(c, allOutput().contains("Syntax"));
        }
    }
}
