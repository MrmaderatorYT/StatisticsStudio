package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.EffectSizes;
import com.ccs.statisticstudio.engine.Noncentral;
import com.ccs.statisticstudio.engine.PowerAnalysis;

import org.junit.Test;

/** Engines of esize and power against independently computed and published values. */
public class EffectAndPowerTest {

    @Test
    public void noncentralTMatchesTheSeriesExpansion() {
        // AS 243, computed separately.
        assertEquals(0.807611562530, Noncentral.t(10, 1, 2), 1e-10);
        assertEquals(0.092121209814, Noncentral.t(3, 0.5, -1), 1e-10);
        assertEquals(0.206505842800, Noncentral.t(126, 2.8, 1.979), 1e-10);
        assertEquals(0.999482747114, Noncentral.t(9, -2, 1.5), 1e-10);
        assertEquals(0.838818762782, Noncentral.t(998, 5, 6), 1e-9);
        assertEquals(1, Noncentral.t(10, 1, 2) + Noncentral.tTail(10, 1, 2), 1e-12);
    }

    @Test
    public void noncentralTWithoutNoncentralityIsStudents() {
        for (double df : new double[]{1, 2, 5, 40, 3000}) {
            for (double t : new double[]{-3, -0.4, 0, 1.7, 6}) {
                assertEquals("df " + df + " t " + t, com.ccs.statisticstudio.engine.Distributions.t(df, t),
                        Noncentral.t(df, 0, t), 1e-8);
            }
        }
    }

    @Test
    public void noncentralFMatchesTheSeriesExpansion() {
        assertEquals(0.206822259415, Noncentral.f(2, 57, 10, 3.16), 1e-10);
        assertEquals(0.204940633304, Noncentral.f(3, 20, 4, 1.0), 1e-10);
        assertEquals(1 - 0.204940633304, Noncentral.fTail(3, 20, 4, 1.0), 1e-10);
        // A squared t is an F with one numerator degree of freedom.
        assertEquals(Noncentral.t(12, 1.5, 2) - Noncentral.t(12, 1.5, -2), Noncentral.f(1, 12, 2.25, 4), 1e-9);
    }

    @Test
    public void cohensDAndItsLimits() {
        EffectSizes.TwoGroups r = EffectSizes.twoGroups(10, 2.5 * Math.sqrt(0.2), 1, 10, 0, 1, 0.95);
        assertEquals(1.1180339887, r.cohen.value, 1e-9);
        assertEquals(0.1562719246, r.cohen.low, 1e-7);
        assertEquals(2.0533903610, r.cohen.high, 1e-7);
        double scale = Math.sqrt(1 / 15.0 + 1 / 40.0);
        EffectSizes.TwoGroups other = EffectSizes.twoGroups(15, -1.2 * scale, 1, 40, 0, 1, 0.90);
        assertEquals(-0.8629809630, other.cohen.low, 1e-7);
        assertEquals(0.1397378938, other.cohen.high, 1e-7);
        // Hedges's factor is close to 1 - 3 / (4 df - 1).
        assertEquals(1 - 3 / 71.0, r.hedges.value / r.cohen.value, 1e-3);
    }

    @Test
    public void shareOfVarianceLimitsReachZeroWithoutAnEffect() {
        double msw = 1;
        EffectSizes.Variance weak = EffectSizes.variance(4 * 2 * msw, 27 * msw, 2, 27, 0.95);
        assertEquals(4, weak.f, 1e-12);
        assertEquals(0, weak.eta.low, 0);
        assertEquals(0.4316102843, weak.eta.high, 1e-6);
        assertEquals(8 / 35.0, weak.eta.value, 1e-12);
        // omega-squared = (SSb - df1 MSw) / (SSt + MSw)
        assertEquals((8 - 2) / 36.0, weak.omega.value, 1e-12);
        assertEquals((8 - 2) / 35.0, weak.epsilon.value, 1e-12);
    }

    @Test
    public void risksOfATwoByTwoTable() {
        EffectSizes.Risks r = EffectSizes.risks(new long[][]{{90, 10}, {70, 30}}, 0.95);
        assertEquals(0.2, r.difference.value, 1e-12);
        assertEquals(3, r.ratio.value, 1e-12);
        assertEquals(30.0 * 90 / (10 * 70), r.oddsRatio.value, 1e-12);
        double se = Math.sqrt(1 / 30.0 - 1 / 100.0 + 1 / 10.0 - 1 / 100.0);
        assertEquals(3 * Math.exp(-1.959963984540054 * se), r.ratio.low, 1e-9);
        assertTrue(r.difference.low > 0.08 && r.difference.high < 0.31);
        assertTrue(EffectSizes.risks(new long[][]{{10, 0}, {7, 3}}, 0.95).corrected);
    }

    @Test
    public void superiorityCountsTiesAsHalf() {
        assertEquals(0.5, EffectSizes.superiority(new double[]{1, 2, 3}, new double[]{1, 2, 3}), 1e-12);
        assertEquals(1, EffectSizes.superiority(new double[]{4, 5}, new double[]{1, 2, 3}), 1e-12);
    }

    @Test
    public void sampleSizesAgreeWithPublishedTables() {
        // Cohen (1988): d = 0.5 needs 64 a group, a paired d of 0.5 needs 34 pairs.
        PowerAnalysis.Design two = PowerAnalysis.twoMeans(0.5, 1, 1, 0.05, false);
        assertEquals(64, PowerAnalysis.sampleSize(two, 0.8, 1));
        assertEquals(0.8014596, PowerAnalysis.power(two, 64, 1), 1e-6);
        PowerAnalysis.Design one = PowerAnalysis.oneMean(0.5, 0.05, false);
        assertEquals(34, PowerAnalysis.sampleSize(one, 0.8, 1));
        assertEquals(0.8077775, PowerAnalysis.power(one, 34, 1), 1e-6);
        // f = 0.25 with three groups: 53 each.
        double a = 0.25 * Math.sqrt(1.5);
        assertEquals(53, PowerAnalysis.sampleSize(PowerAnalysis.means(new double[]{-a, 0, a}, 1, 0.05), 0.8, 1));
        // 10% against 20%: 199 each. A correlation of 0.3: 85; of 0.5: 29 or 30 by Fisher's z.
        assertEquals(199, PowerAnalysis.sampleSize(PowerAnalysis.twoProportions(0.1, 0.2, 0.05, false), 0.8, 1));
        assertEquals(85, PowerAnalysis.sampleSize(PowerAnalysis.correlation(0, 0.3, 0.05, false), 0.8, 1));
    }

    @Test
    public void unequalGroupsAndSpreads() {
        PowerAnalysis.Design equal = PowerAnalysis.twoMeans(0.5, 1, 1, 0.05, false);
        int n1 = PowerAnalysis.sampleSize(equal, 0.8, 2);
        assertTrue(n1 < 64 && 3 * n1 > 128);
        // With equal numbers Satterthwaite's degrees of freedom tend to the pooled ones.
        double pooled = PowerAnalysis.power(equal, 200, 1);
        double separate = PowerAnalysis.power(PowerAnalysis.twoMeans(0.5, 1, 1 + 1e-9, 0.05, false), 200, 1);
        assertEquals(pooled, separate, 1e-6);
    }

    @Test
    public void detectableEffectInvertsPower() {
        double d = PowerAnalysis.detectable(e -> PowerAnalysis.power(
                PowerAnalysis.twoMeans(e, 1, 1, 0.05, false), 64, 1), 0.8, 0, Double.POSITIVE_INFINITY);
        assertEquals(0.4990, d, 5e-4);
        assertEquals(0.8, PowerAnalysis.power(PowerAnalysis.twoMeans(d, 1, 1, 0.05, false), 64, 1), 1e-8);
        assertTrue(Double.isNaN(PowerAnalysis.detectable(e -> PowerAnalysis.power(
                PowerAnalysis.oneProportion(0.5, e, 0.05, false), 3, 1), 0.999999, 0.5, 0.6)));
    }

    @Test
    public void surveySizes() {
        assertEquals(385, PowerAnalysis.sampleForShare(0.5, 0.05, 0.95, Double.NaN));
        assertEquals(278, PowerAnalysis.sampleForShare(0.5, 0.05, 0.95, 1000));
        assertEquals(1068, PowerAnalysis.sampleForShare(0.5, 0.03, 0.95, Double.NaN));
        int n = PowerAnalysis.sampleForMean(10, 2, 0.95);
        assertTrue(PowerAnalysis.meanMargin(10, n, 0.95) <= 2 && PowerAnalysis.meanMargin(10, n - 1, 0.95) > 2);
        assertEquals(0, PowerAnalysis.shareMargin(0.5, 1000, 0.95, 1000), 0);
    }
}
