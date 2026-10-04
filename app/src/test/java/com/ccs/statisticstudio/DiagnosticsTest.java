package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.Diagnostics;
import com.ccs.statisticstudio.engine.ModelFit;

import org.junit.Test;

import java.util.List;

/** The estat diagnostics, on data whose answers are known by construction. */
public class DiagnosticsTest extends CommandTestBase {

    @Test
    public void hettestRunsAfterRegress() {
        runAll("regress price mpg weight");
        clearMessages();
        run("estat hettest");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("Breusch-Pagan"));
        assertTrue(allOutput(), allOutput().contains("chi2(1)"));
        assertTrue("a p-value must be stored for later use",
                !Double.isNaN(context().getReturns().getR("p")));
    }

    @Test
    public void hettestFindsHeteroskedasticityWhenItIsThere() {
        // Build a series whose error variance grows with x: the test must reject.
        runAll("clear", "set obs 300",
                "set seed 12345",
                "generate x = _n",
                "generate y = 2 * x + x * rnormal()",
                "regress y x");
        clearMessages();
        run("estat hettest");
        assertNoErrors();
        double p = context().getReturns().getR("p");
        assertTrue("expected to reject homoskedasticity, p = " + p, p < 0.01);
    }

    @Test
    public void hettestDoesNotRejectWhenVarianceIsConstant() {
        runAll("clear", "set obs 300",
                "set seed 999",
                "generate x = _n",
                "generate y = 2 * x + rnormal()",
                "regress y x");
        clearMessages();
        run("estat hettest");
        assertNoErrors();
        double p = context().getReturns().getR("p");
        assertTrue("expected not to reject homoskedasticity, p = " + p, p > 0.01);
    }

    @Test
    public void ovtestDetectsAnOmittedSquare() {
        // y is quadratic in x but fitted as linear, which is exactly what RESET looks for.
        runAll("clear", "set obs 200",
                "set seed 4242",
                "generate x = _n / 10",
                "generate y = x * x + rnormal()",
                "regress y x");
        clearMessages();
        run("estat ovtest");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("Ramsey RESET"));
        double p = context().getReturns().getR("p");
        assertTrue("a missing square should be detected, p = " + p, p < 0.01);
    }

    @Test
    public void ovtestIsQuietOnACorrectlySpecifiedModel() {
        runAll("clear", "set obs 200",
                "set seed 77",
                "generate x = _n / 10",
                "generate y = 3 * x + rnormal()",
                "regress y x");
        clearMessages();
        run("estat ovtest");
        assertNoErrors();
        double p = context().getReturns().getR("p");
        assertTrue("a correct model should not be flagged, p = " + p, p > 0.01);
    }

    @Test
    public void vifIsOneForUncorrelatedRegressors() {
        runAll("clear", "set obs 500",
                "set seed 31415",
                "generate x1 = rnormal()",
                "generate x2 = rnormal()",
                "generate y = x1 + x2 + rnormal()",
                "regress y x1 x2");
        ModelFit fit = context().getLastModelFit();
        List<Diagnostics.Vif> factors = Diagnostics.vif(fit, df());
        assertEquals(2, factors.size());
        for (Diagnostics.Vif factor : factors) {
            assertEquals("independent regressors inflate nothing", 1.0, factor.vif, 0.15);
        }
    }

    @Test
    public void vifRisesWithCollinearity() {
        // x2 is x1 plus a little noise, so both factors must be large.
        runAll("clear", "set obs 500",
                "set seed 271828",
                "generate x1 = rnormal()",
                "generate x2 = x1 + 0.1 * rnormal()",
                "generate y = x1 + rnormal()",
                "regress y x1 x2");
        clearMessages();
        run("estat vif");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("VIF"));

        List<Diagnostics.Vif> factors = Diagnostics.vif(context().getLastModelFit(), df());
        for (Diagnostics.Vif factor : factors) {
            assertTrue(factor.name + " should be heavily inflated but was " + factor.vif,
                    factor.vif > 50);
        }
    }

    @Test
    public void vifNeedsTwoRegressors() {
        runAll("regress price mpg");
        clearMessages();
        run("estat vif");
        assertErrorContains("at least two regressors");
    }

    @Test
    public void durbinWatsonIsNearTwoForIndependentErrors() {
        runAll("clear", "set obs 400",
                "set seed 8080",
                "generate t = _n",
                "generate y = 0.5 * t + rnormal()",
                "regress y t");
        clearMessages();
        run("estat dwatson");
        assertNoErrors();
        double d = context().getReturns().getR("dw");
        assertEquals("independent errors give d near 2", 2.0, d, 0.25);
    }

    @Test
    public void breuschGodfreyFindsSerialCorrelation() {
        // Errors follow their own lag closely, which is what the test is for.
        runAll("clear", "set obs 300",
                "set seed 5150",
                "generate t = _n",
                "generate e = rnormal()",
                "replace e = 0.9 * e[_n-1] + rnormal() if _n > 1",
                "generate y = t + e",
                "regress y t");
        clearMessages();
        run("estat bgodfrey");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("Breusch-Godfrey"));
        double p = context().getReturns().getR("p");
        assertTrue("serial correlation should be detected, p = " + p, p < 0.01);
    }

    @Test
    public void imtestPrintsTheDecomposition() {
        runAll("regress price mpg weight");
        clearMessages();
        run("estat imtest");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("Heteroskedasticity"));
        assertTrue(allOutput(), allOutput().contains("Skewness"));
        assertTrue(allOutput(), allOutput().contains("Kurtosis"));
        assertTrue(allOutput(), allOutput().contains("Total"));
    }

    @Test
    public void archlmAcceptsALagCount() {
        runAll("clear", "set obs 300",
                "set seed 606",
                "generate t = _n",
                "generate y = t + rnormal()",
                "regress y t");
        clearMessages();
        run("estat archlm, lags(2)");
        assertNoErrors();
        assertEquals(2, context().getReturns().getR("df"), 0);
    }

    @Test
    public void diagnosticsRefuseALikelihoodModel() {
        runAll("logit foreign mpg weight");
        clearMessages();
        run("estat hettest");
        assertErrorContains("least-squares");
    }

    @Test
    public void unknownSubcommandListsTheRealOnes() {
        runAll("regress price mpg");
        clearMessages();
        run("estat nonsense");
        assertErrorContains("hettest");
    }
}
