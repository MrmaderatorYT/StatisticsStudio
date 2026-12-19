package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.ReturnContext;
import com.ccs.statisticstudio.engine.Resampling;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import org.junit.Test;

/**
 * bootstrap / jackknife prefixes, vce(bootstrap|jackknife|cluster v1 v2), tabstat, table,
 * pwcorr. The bundled auto.csv has 75 observations (it is not byte-identical to Stata's
 * auto.dta), so reference values below were computed independently from that file
 * (Python statistics module) or by hand inside the test.
 */
public class RobustDescTest extends CommandTestBase {

    private ReturnContext ret() {
        return context().getReturns();
    }

    // ---------------------------------------------------------------- jackknife

    @Test
    public void jackknifeOfMeanEqualsClassicalStandardError() {
        // price: mean 6072.76, sd 2916.567, N 75 -> sd/sqrt(N) = 336.7762
        run("jackknife r(mean), nodots: summarize price");
        assertNoErrors();
        assertEquals(6072.76, ret().getE("b__jk_1"), 1e-6);
        assertEquals(2916.5673865007816 / Math.sqrt(75), ret().getE("se__jk_1"), 1e-6);
        assertEquals(75, ret().getE("N_reps"), 0);
        assertTrue(allOutput().contains("Jackknife results"));
    }

    @Test
    public void jackknifeRegressMatchesLeaveOneOutByHand() {
        DataFrame df = df();
        Series y = df.getColumn("price"), x = df.getColumn("mpg");
        int n = df.getRowCount();
        double[] slopes = new double[n];
        for (int out = 0; out < n; out++) {
            double sx = 0, sy = 0, sxx = 0, sxy = 0;
            int m = 0;
            for (int i = 0; i < n; i++) {
                if (i == out) continue;
                double xi = x.getDouble(i), yi = y.getDouble(i);
                sx += xi; sy += yi; sxx += xi * xi; sxy += xi * yi; m++;
            }
            slopes[out] = (sxy - sx * sy / m) / (sxx - sx * sx / m);
        }
        double mean = 0;
        for (double s : slopes) mean += s;
        mean /= n;
        double ss = 0;
        for (double s : slopes) ss += (s - mean) * (s - mean);
        double se = Math.sqrt((n - 1.0) / n * ss);

        run("regress price mpg");
        double bOls = ret().getE("b_mpg");
        run("regress price mpg, vce(jackknife)");
        assertNoErrors();
        assertEquals(bOls, ret().getE("b_mpg"), 1e-9);
        assertEquals(se, ret().getE("se_mpg"), 1e-6);
        assertEquals("jackknife", ret().getEMacro("vce"));
        assertTrue(allOutput().contains("Jackknife"));
    }

    // ---------------------------------------------------------------- bootstrap

    @Test
    public void bootstrapRegressIsReproducibleAndPlausible() {
        run("regress price mpg");
        double bOls = ret().getE("b_mpg");
        double seOls = ret().getE("se_mpg");
        run("bootstrap _b, reps(200) seed(12345) nodots: regress price mpg");
        assertNoErrors();
        double se1 = ret().getE("se_mpg");
        // Observed coefficient is the full-sample OLS one.
        assertEquals(bOls, ret().getE("b_mpg"), 1e-9);
        // The bootstrap SE must be in the region of the analytic one.
        assertTrue("bootstrap se " + se1 + " vs " + seOls, se1 > 0.6 * seOls && se1 < 1.6 * seOls);
        assertEquals(200, ret().getE("N_reps"), 0);
        assertTrue(allOutput().contains("Bootstrap"));
        assertTrue(allOutput().contains("Normal-based"));

        clearMessages();
        run("regress price mpg, vce(bootstrap, reps(200) seed(12345) nodots)");
        assertNoErrors();
        assertEquals(se1, ret().getE("se_mpg"), 1e-9);
        // Postestimation still works on the full-sample fit.
        run("predict yhat, xb");
        assertNoErrors();
        assertEquals(ret().getE("b__cons") + bOls * 22, df().getColumn("yhat").getDouble(0), 1e-6);
    }

    @Test
    public void bootstrapOfRclassStatistic() {
        run("bootstrap m=r(mean), reps(100) seed(1): summarize mpg");
        assertNoErrors();
        assertEquals(21.293333333, ret().getE("b_m"), 1e-6);
        double se = ret().getE("se_m");
        // classical: 5.713364/sqrt(75) = 0.6597
        assertTrue("se " + se, se > 0.45 && se < 0.95);
        assertTrue(allOutput().contains("r(mean)"));
    }

    @Test
    public void bootstrapRequiresColon() {
        run("bootstrap _b, reps(10)");
        assertErrorContains("r(198)");
    }

    // ---------------------------------------------------------------- two-way clustering

    @Test
    public void twoWayClusterWithSameVariableEqualsOneWay() {
        run("regress price mpg, vce(cluster rep78)");
        double se1 = ret().getE("se_mpg");
        run("regress price mpg, vce(cluster rep78 rep78)");
        assertNoErrors();
        assertEquals(se1, ret().getE("se_mpg"), 1e-8);
    }

    @Test
    public void twoWayClusterIsV1PlusV2MinusV12() {
        runAll("generate cell = rep78*10 + foreign",
                "regress price mpg weight if !missing(rep78), vce(cluster rep78)");
        double v1 = Math.pow(ret().getE("se_weight"), 2);
        run("regress price mpg weight if !missing(rep78), vce(cluster foreign)");
        double v2 = Math.pow(ret().getE("se_weight"), 2);
        run("regress price mpg weight if !missing(rep78), vce(cluster cell)");
        double v12 = Math.pow(ret().getE("se_weight"), 2);
        // All fits use the same 70-observation sample (rep78 non-missing).
        clearMessages();
        run("regress price mpg weight if !missing(rep78), vce(cluster rep78 foreign)");
        assertNoErrors();
        double expected = v1 + v2 - v12;
        assertEquals(Math.sqrt(expected), ret().getE("se_weight"), 1e-6);
        assertEquals(2, ret().getE("N_clust"), 0);
        assertEquals("rep78 foreign", ret().getEMacro("clustvar"));
        assertTrue(allOutput().contains("two-way"));
    }

    // ---------------------------------------------------------------- tabstat

    @Test
    public void tabstatBasicStatistics() {
        run("tabstat price mpg, statistics(mean sd p50 n min max)");
        assertNoErrors();
        double[][] m = ret().getRMatrix("StatTotal");
        assertEquals(6072.76, m[0][0], 1e-9);
        assertEquals(21.293333333, m[0][1], 1e-6);
        assertEquals(2916.5673865, m[1][0], 1e-6);
        assertEquals(5.7133635034, m[1][1], 1e-8);
        assertEquals(4890, m[2][0], 1e-9);
        assertEquals(75, m[3][0], 0);
        assertEquals(3291, m[4][0], 0);
        assertEquals(15906, m[5][0], 0);
        String out = allOutput();
        assertTrue(out, out.contains("6072.76"));
        assertTrue(out, out.contains("5.713364"));
        assertTrue(out, out.contains("Stats"));
    }

    @Test
    public void tabstatByGroup() {
        run("tabstat price, by(foreign) statistics(mean) columns(statistics)");
        assertNoErrors();
        assertEquals(6060.907407, ret().getRMatrix("Stat1")[0][0], 1e-5);
        assertEquals(6103.238095, ret().getRMatrix("Stat2")[0][0], 1e-5);
        assertTrue(allOutput().contains("Total"));
        assertTrue(allOutput().contains("Group variable: foreign"));
    }

    @Test
    public void tabstatRespectsIf() {
        run("tabstat mpg if foreign == 1");
        assertNoErrors();
        assertEquals(25.142857, ret().getRMatrix("StatTotal")[0][0], 1e-5);
    }

    @Test
    public void tabstatRejectsUnknownStatistic() {
        run("tabstat price, stat(bogus)");
        assertErrorContains("r(198)");
    }

    // ---------------------------------------------------------------- table

    @Test
    public void tableTwoWayFrequencies() {
        run("table rep78 foreign");
        assertNoErrors();
        String out = allOutput();
        assertEquals(70, ret().getR("N"), 0);
        // rep78 == 3: 29 domestic, 3 foreign, 32 total; column totals 50 / 20 / 70.
        assertTrue(out, out.matches("(?s).*\\n\\s+3\\s+\\|\\s+29\\s+3\\s+32\\n.*"));
        assertTrue(out, out.matches("(?s).*Total\\s+\\|\\s+50\\s+20\\s+70\\n.*"));
    }

    @Test
    public void tableWithStatistics() {
        run("table foreign, statistic(mean price) statistic(sd price)");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out, out.contains("6060.907"));
        assertTrue(out, out.contains("6103.238"));
        assertTrue(out, out.contains("3125.605"));
    }

    // ---------------------------------------------------------------- pwcorr

    @Test
    public void pwcorrPairwiseWithSignificance() {
        run("pwcorr price mpg, sig obs star(.05)");
        assertNoErrors();
        assertEquals(-0.4497260370, ret().getR("rho"), 1e-8);
        assertEquals(75, ret().getR("N"), 0);
        assertTrue(ret().getR("p") < 0.0001);
        String out = allOutput();
        assertTrue(out, out.contains("-0.4497*"));
        assertTrue(out, out.contains("0.0001"));
    }

    @Test
    public void pwcorrPairwiseVsListwiseObservations() {
        run("pwcorr price mpg rep78, obs");
        assertNoErrors();
        double[][] nobs = ret().getRMatrix("Nobs");
        assertEquals(75, nobs[1][0], 0);
        assertEquals(70, nobs[2][0], 0);
        run("pwcorr price mpg rep78, listwise");
        assertEquals(70, ret().getRMatrix("Nobs")[1][0], 0);
        assertEquals(70, ret().getR("N"), 0);
    }

    @Test
    public void percentileDefinitionMatchesSummarize() {
        double[] x = {1, 2, 3, 4};
        assertEquals(2.5, Resampling.percentile(x, 50), 0);
        assertEquals(1.5, Resampling.percentile(x, 25), 0);
        assertEquals(4, Resampling.percentile(x, 90), 0);
    }

    @Test
    public void helpPagesExist() {
        run("help tabstat");
        assertNoErrors();
        assertTrue(allOutput().contains("statistics"));
        run("help bootstrap");
        assertTrue(allOutput().contains("reps(#)"));
    }
}
