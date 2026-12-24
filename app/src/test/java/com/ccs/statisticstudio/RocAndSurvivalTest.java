package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.Roc;
import com.ccs.statisticstudio.engine.Survival;

import org.junit.Test;

import java.util.Random;

/** Engines of the ROC and survival commands against published worked examples. */
public class RocAndSurvivalTest {

    /** Hanley and McNeil's 109 CT images: how sure the reader was that the disease is present. */
    private static Roc hanley() {
        int[] normal = {33, 6, 6, 11, 2};
        int[] abnormal = {3, 2, 2, 11, 33};
        boolean[] sick = new boolean[109];
        double[] rating = new double[109];
        int at = 0;
        for (int k = 0; k < 5; k++) {
            for (int i = 0; i < normal[k]; i++) rating[at++] = k + 1;
            for (int i = 0; i < abnormal[k]; i++) {
                sick[at] = true;
                rating[at++] = k + 1;
            }
        }
        return Roc.of(sick, rating);
    }

    @Test
    public void rocAreaAndDeLongStandardError() {
        Roc r = hanley();
        assertEquals(0.8932, r.area, 5e-5);
        assertEquals(0.0307, r.se, 5e-5);
        assertEquals(6, r.cuts.length);
        assertEquals(1, r.cuts[0].sensitivity, 0);
        assertEquals(0, r.cuts[0].specificity, 0);
        // Calling 3 and above diseased: 46 of 51 found, 39 of 58 cleared.
        assertEquals(46 / 51.0, r.cuts[2].sensitivity, 1e-12);
        assertEquals(39 / 58.0, r.cuts[2].specificity, 1e-12);
        assertEquals(4, r.best().threshold, 0);
    }

    @Test
    public void comparingAScoreWithItselfFindsNothing() {
        Roc r = hanley();
        Roc.Comparison same = Roc.compare(new Roc[]{r, r});
        assertTrue(Double.isNaN(same.chi2));
        assertEquals(r.se * r.se, same.covariance[0][0], 1e-12);
    }

    @Test
    public void comparingAreasByHand() {
        Random random = new Random(3);
        int n = 200;
        boolean[] y = new boolean[n];
        double[] a = new double[n];
        double[] b = new double[n];
        for (int i = 0; i < n; i++) {
            y[i] = i % 2 == 0;
            a[i] = random.nextGaussian() + (y[i] ? 1.5 : 0);
            b[i] = random.nextGaussian() + (y[i] ? 0.2 : 0);
        }
        Roc[] r = {Roc.of(y, a), Roc.of(y, b)};
        Roc.Comparison c = Roc.compare(r);
        double d = r[0].area - r[1].area;
        double v = c.covariance[0][0] + c.covariance[1][1] - 2 * c.covariance[0][1];
        assertEquals(d * d / v, c.chi2, 1e-9);
        assertTrue(c.p < 0.001);
    }

    // Freireich's leukemia trial: weeks in remission, a minus sign marks a censored time.
    private static final int[] TREATED = {6, 6, 6, -6, 7, -9, 10, -10, -11, 13, 16, -17, -19, -20, 22, 23, -25, -32,
            -32, -34, -35};
    private static final int[] PLACEBO = {1, 1, 2, 2, 3, 4, 4, 5, 5, 8, 8, 8, 8, 11, 11, 12, 12, 15, 17, 22, 23};
    private static final double[] TIME = new double[42];
    private static final boolean[] EVENT = new boolean[42];
    private static final int[] GROUP = new int[42];
    private static final double[][] X = new double[42][1];

    static {
        for (int i = 0; i < 42; i++) {
            int v = i < 21 ? TREATED[i] : PLACEBO[i - 21];
            TIME[i] = Math.abs(v);
            EVENT[i] = v > 0;
            GROUP[i] = i < 21 ? 0 : 1;
            X[i][0] = GROUP[i];
        }
    }

    private static Survival.Curve curve(int[] weeks) {
        double[] t = new double[weeks.length];
        boolean[] e = new boolean[weeks.length];
        for (int i = 0; i < t.length; i++) {
            t[i] = Math.abs(weeks[i]);
            e[i] = weeks[i] > 0;
        }
        return Survival.kaplanMeier(t, e, 0.95);
    }

    @Test
    public void kaplanMeierCurve() {
        Survival.Curve c = curve(TREATED);
        assertEquals(0.8571, c.at(6), 5e-5);
        assertEquals(0.8067, c.at(7), 5e-5);
        assertEquals(0.7529, c.at(10), 5e-5);
        assertEquals(0.6902, c.at(13), 5e-5);
        assertEquals(0.6275, c.at(16), 5e-5);
        assertEquals(0.5378, c.at(22), 5e-5);
        assertEquals(0.4482, c.at(23), 5e-5);
        assertEquals(0.4482, c.at(100), 5e-5);
        assertEquals(0.0764, c.se[0], 5e-5);
        assertEquals(0.6197, c.low[0], 5e-5);
        assertEquals(0.9516, c.high[0], 5e-5);
        assertEquals(23, c.percentile(0.5), 0);
        assertEquals(8, curve(PLACEBO).percentile(0.5), 0);
        assertEquals(359, c.timeAtRisk, 0);
        assertEquals(9, c.totalEvents);
        assertEquals(17, c.atRisk(7));
    }

    @Test
    public void logRankAndWilcoxonTests() {
        Survival.Test logrank = Survival.compare(TIME, EVENT, GROUP, 2, false);
        assertEquals(16.79, logrank.chi2, 5e-3);
        assertEquals(9, logrank.observed[0], 0);
        assertEquals(19.25, logrank.expected[0], 5e-3);
        assertEquals(10.75, logrank.expected[1], 5e-3);
        assertEquals(13.46, Survival.compare(TIME, EVENT, GROUP, 2, true).chi2, 5e-3);
    }

    @Test
    public void coxRegressionWithBothTreatmentsOfTies() {
        Survival.Cox efron = Survival.cox(TIME, EVENT, X, true, null);
        assertTrue(efron.converged);
        assertEquals(1.5721, efron.beta[0], 5e-5);
        assertEquals(0.4124, Math.sqrt(efron.covariance[0][0]), 5e-5);
        assertEquals(16.35, 2 * (efron.logLik - efron.logLikNull), 5e-3);
        Survival.Cox breslow = Survival.cox(TIME, EVENT, X, false, null);
        assertEquals(1.5092, breslow.beta[0], 5e-5);
        assertEquals(0.4096, Math.sqrt(breslow.covariance[0][0]), 5e-5);
        assertEquals(15.21, 2 * (breslow.logLik - breslow.logLikNull), 5e-3);
        assertEquals(0.690, efron.concordance, 5e-3);
    }

    @Test
    public void coefficientsFollowTheUnitsOfTheCovariate() {
        double[][] scaled = new double[42][1];
        for (int i = 0; i < 42; i++) scaled[i][0] = 5 + 1e-7 * X[i][0];
        Survival.Cox a = Survival.cox(TIME, EVENT, X, true, null);
        Survival.Cox b = Survival.cox(TIME, EVENT, scaled, true, null);
        assertEquals(a.beta[0] * 1e7, b.beta[0], 1);
        assertEquals(a.logLik, b.logLik, 1e-6);
        Survival.Proportionality p = Survival.proportionality(a, a.eventTimes);
        Survival.Proportionality q = Survival.proportionality(b, b.eventTimes);
        assertEquals(p.global, q.global, 1e-6);
        assertEquals("one covariate: the global test is its own", p.chi2[0], p.global, 1e-9);
        assertTrue("the hazards are proportional here", p.global < 1);
    }

    @Test
    public void proportionalityTestNoticesACrossing() {
        // The first group fails early or never, the second only late.
        Random random = new Random(11);
        int n = 200;
        double[] time = new double[n];
        boolean[] event = new boolean[n];
        double[][] x = new double[n][1];
        for (int i = 0; i < n; i++) {
            boolean first = i % 2 == 0;
            x[i][0] = first ? 1 : 0;
            time[i] = first ? random.nextDouble() * 2 : 2 + random.nextDouble() * 5;
            event[i] = true;
            if (first && random.nextBoolean()) time[i] = 7 + random.nextDouble();
        }
        Survival.Cox r = Survival.cox(time, event, x, true, null);
        assertTrue(Survival.proportionality(r, r.eventTimes).global > 20);
    }
}
