package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.JavaStatEngine;

import org.junit.Test;

/**
 * The distribution functions the expression language exposes, checked against values
 * Stata prints for the same call.
 */
public class DistributionsTest {

    private static final double TOL = 1e-6;

    @Test
    public void incompleteBetaMatchesItsClosedForm() {
        // I_x(a,b) has an exact form for small integer parameters, which is the only way
        // to tell a converging continued fraction from a converging-to-the-wrong-number
        // one. The implementation used to apply one step of the recurrence twice and
        // landed on 0.6951 here.
        assertEquals(0.6875, JavaStatEngine.regularizedIncompleteBeta(2, 3, 0.5), 1e-9);
        assertEquals(0.0016, JavaStatEngine.regularizedIncompleteBeta(5, 2, 0.2), 1e-9);
        assertEquals(0.3, JavaStatEngine.regularizedIncompleteBeta(1, 1, 0.3), 1e-12);
    }

    @Test
    public void studentTMatchesStata() {
        // . display ttail(10, 2)  ->  .03669402
        assertEquals(0.03669402, Distributions.ttail(10, 2), 1e-7);
        assertEquals(0.96330598, Distributions.t(10, 2), 1e-7);
        // . display invttail(10, .025)  ->  2.2281389
        assertEquals(2.2281389, Distributions.invttail(10, 0.025), 1e-6);
        // Closed form: gamma(5.5)/(gamma(5)*sqrt(10*pi)) * 1.4^-5.5 = .06114577.
        // Not .05399, which is the standard normal density at 2 — the t has fatter tails.
        assertEquals(0.06114577, Distributions.tden(10, 2), 1e-7);
    }

    @Test
    public void fMatchesStata() {
        // With df1 = 2 the incomplete beta collapses to I_x(df2/2, 1) = x^(df2/2), so
        // this one can be checked by hand: x = 72/(72+2*15.44) = .6998447, and
        // .6998447^36 = 2.6306e-06. It is the Prob > F of regress price mpg weight.
        assertEquals(2.6306e-06, Distributions.ftail(2, 72, 15.44), 1e-10);
        assertEquals(1.0, Distributions.ftail(2, 72, 0) , TOL);
        // invFtail inverts it
        double x = Distributions.invftail(2, 72, 0.05);
        assertEquals(0.05, Distributions.ftail(2, 72, x), 1e-8);
    }

    @Test
    public void chiSquaredMatchesStata() {
        // . display chi2tail(3, 7.815)  ->  .04999884
        assertEquals(0.05, Distributions.chi2tail(3, 7.8147), 1e-5);
        assertEquals(0.95, Distributions.chi2(3, 7.8147), 1e-5);
        double x = Distributions.invchi2tail(3, 0.05);
        assertEquals(7.8147, x, 1e-3);
    }

    @Test
    public void binomialSumsToOne() {
        double total = 0;
        for (int k = 0; k <= 10; k++) {
            total += Distributions.binomialp(10, k, 0.3);
        }
        assertEquals(1.0, total, 1e-12);
        // . display binomial(10, 3, .3)  ->  .6496107
        assertEquals(0.6496107, Distributions.binomial(10, 3, 0.3), 1e-7);
        assertEquals(1.0, Distributions.binomial(10, 3, 0.3)
                + Distributions.binomialtail(10, 4, 0.3), 1e-12);
    }

    @Test
    public void poissonSumsToOne() {
        double total = 0;
        for (int k = 0; k <= 60; k++) {
            total += Distributions.poissonp(4, k);
        }
        assertEquals(1.0, total, 1e-10);
        // . display poisson(4, 2)  ->  .23810331
        assertEquals(0.23810331, Distributions.poisson(4, 2), 1e-7);
    }

    @Test
    public void tailsAndCdfsAreComplements() {
        for (double x = -3; x <= 3; x += 0.5) {
            assertEquals(1.0, Distributions.t(8, x) + Distributions.ttail(8, x), 1e-10);
        }
        for (double x = 0.5; x <= 8; x += 0.5) {
            assertEquals(1.0, Distributions.chi2(4, x) + Distributions.chi2tail(4, x), 1e-10);
            assertEquals(1.0, Distributions.f(3, 20, x) + Distributions.ftail(3, 20, x), 1e-10);
        }
    }

    @Test
    public void densitiesIntegrateToOne() {
        assertTrue(integrates(x -> Distributions.tden(6, x), -12, 12));
        assertTrue(integrates(x -> Distributions.chi2den(4, x), 1e-6, 40));
        assertTrue(integrates(x -> Distributions.fden(4, 10, x), 1e-6, 60));
    }

    private interface Density {
        double at(double x);
    }

    /** Trapezoid rule; enough to catch a density that is off by a normalising constant. */
    private boolean integrates(Density density, double from, double to) {
        int steps = 20000;
        double h = (to - from) / steps;
        double area = 0;
        for (int i = 0; i < steps; i++) {
            area += 0.5 * h * (density.at(from + i * h) + density.at(from + (i + 1) * h));
        }
        return Math.abs(area - 1.0) < 1e-3;
    }
}
