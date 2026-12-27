package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.engine.MultipleComparisons;
import com.ccs.statisticstudio.engine.MultipleComparisons.Method;

import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.Locale;

/** pwmean, dunntest and the corrections behind them. */
public class PairwiseTest extends CommandTestBase {

    @After
    public void resetLanguage() {
        AdvancedHelpUk.setLocaleSource(null);
    }

    /** Upper 5% and 1% points from the published tables of the studentized range. */
    @Test
    public void studentizedRangeMatchesTables() {
        double[][] table = {{0.05, 3, 10, 3.877}, {0.05, 2, 5, 3.635}, {0.05, 5, 20, 4.232}, {0.05, 10, 60, 4.646},
                {0.05, 4, 120, 3.685}, {0.01, 3, 10, 5.270}, {0.01, 5, 30, 5.048}, {0.05, 3, 1e9, 3.314},
                {0.05, 3, 2, 8.331}};
        for (double[] t : table) {
            assertEquals(Arrays.toString(t), t[3],
                    MultipleComparisons.studentizedRangeCritical(t[0], (int) t[1], t[2]), 0.0015);
            assertEquals(t[0], MultipleComparisons.studentizedRangeTail(t[3], (int) t[1], t[2]), 0.0003);
        }
    }

    /** With two groups there is nothing to correct: Tukey is the t test. */
    @Test
    public void twoGroupsNeedNoCorrection() {
        run("ttest price, by(foreign)");
        double p = context().getReturns().getR("p");
        for (String m : new String[]{"tukey", "bonferroni", "holm", "sidak", "scheffe", "noadjust"}) {
            run("pwmean price, over(foreign) mcompare(" + m + ")");
            assertEquals(m, p, context().getReturns().getRMatrix("table")[0][3], 1e-6);
        }
        assertNoErrors();
    }

    @Test
    public void adjustsAsPublished() {
        double[] p = {0.01, 0.04, 0.03, 0.005};
        assertArray(new double[]{0.04, 0.16, 0.12, 0.02}, MultipleComparisons.adjust(p, Method.BONFERRONI));
        assertArray(new double[]{0.03, 0.06, 0.06, 0.02}, MultipleComparisons.adjust(p, Method.HOLM));
        assertEquals(1 - Math.pow(0.99, 4), MultipleComparisons.adjust(p, Method.SIDAK)[0], 1e-12);
        assertArray(new double[]{0.02, Double.NaN, 0.02},
                MultipleComparisons.adjust(new double[]{0.01, Double.NaN, 0.02}, Method.HOLM));
    }

    private static void assertArray(double[] a, double[] b) {
        org.junit.Assert.assertArrayEquals(a, b, 1e-12);
    }

    @Test
    public void ordersOfStrictness() {
        double[] smallest = new double[4];
        String[] methods = {"noadjust", "tukey", "bonferroni", "scheffe"};
        for (int i = 0; i < 4; i++) {
            run("pwmean mpg, over(rep78) mcompare(" + methods[i] + ")");
            smallest[i] = context().getReturns().getRMatrix("table")[9][3];
            assertEquals(10, context().getReturns().getR("k_pairs"), 0);
        }
        assertNoErrors();
        assertTrue(smallest[0] < smallest[1] && smallest[1] < smallest[2]);
        assertTrue(smallest[0] < smallest[3]);
    }

    @Test
    public void ownSpreadIsWelch() {
        run("ttest price, by(foreign) unequal");
        double p = context().getReturns().getR("p");
        run("pwmean price, over(foreign) mcompare(noadjust) unequal");
        assertEquals(p, context().getReturns().getRMatrix("table")[0][3], 1e-4);
        assertNoErrors();
    }

    /** Dunn's z for two groups squared is the Kruskal-Wallis statistic with ties. */
    @Test
    public void dunnAgreesWithKruskalWallis() {
        run("dunntest price, by(foreign) ma(noadjust)");
        double z = context().getReturns().getRMatrix("table")[0][2];
        run("kwallis price, by(foreign)");
        double chi2 = context().getReturns().hasR("chi2_adj") ? context().getReturns().getR("chi2_adj")
                : context().getReturns().getR("chi2");
        assertEquals(chi2, z * z, 0.01);
        assertNoErrors();
    }

    @Test
    public void onewayTakesACorrection() {
        run("oneway mpg rep78, bonferroni");
        assertTrue(allOutput().contains("Analysis of Variance"));
        assertTrue(allOutput().contains("Correction: Bonferroni"));
        assertNoErrors();
    }

    @Test
    public void drawsIntervals() {
        run("pwmean mpg, over(rep78) graph");
        assertNoErrors();
        assertFalse(context().getLastGraphSpec().isEmpty() && context().getLastGraphSpec().getPainter() == null);
        run("pwmean mpg, over(rep78) mcompare(holm) graph");
        assertErrorContains("no intervals to draw");
    }

    @Test
    public void explainsPairs() {
        run("pwmean mpg, over(foreign)");
        run("explain");
        assertTrue(allOutput(), allOutput().replace('\n', ' ').contains("Pairs compared: 1, of them clearly different: 1"));
        AdvancedHelpUk.setLocaleSource(() -> new Locale("uk"));
        clearMessages();
        run("dunntest mpg, by(rep78)");
        run("explain");
        assertTrue(allOutput().contains("Порівняно пар: 10"));
        assertNoErrors();
    }

    @Test
    public void refusesNonsense() {
        run("pwmean mpg");
        assertErrorContains("syntax: pwmean");
        clearMessages();
        run("pwmean mpg, over(rep78) mcompare(magic)");
        assertErrorContains("mcompare(magic) invalid");
        clearMessages();
        run("dunntest mpg, by(price)");
        assertErrorContains("too many groups");
        clearMessages();
        run("dunntest mpg, by(rep78) ma(tukey)");
        assertErrorContains("ma(tukey) invalid");
    }
}
