package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.RegressionResult;

import org.junit.Test;

/**
 * The estimators added beyond OLS, panel and binary choice.
 *
 * <p>Most assertions here are cross-checks against a model the app already computed
 * correctly, because that catches errors an eyeballed magnitude never would:
 *
 * <ul>
 *   <li>{@code areg y x, absorb(g)} must reproduce {@code regress y x i.g};</li>
 *   <li>{@code ivregress} with an instrument identical to the regressor must reproduce
 *       OLS;</li>
 *   <li>{@code ologit} and {@code mlogit} on a binary outcome must reproduce
 *       {@code logit};</li>
 *   <li>{@code tobit} with limits outside the data must reproduce OLS;</li>
 *   <li>{@code oneway}, {@code anova} and {@code regress} must agree on the F statistic
 *       for the same one-factor model.</li>
 * </ul>
 */
public class ModelCommandsTest extends CommandTestBase {

    private RegressionResult fit() {
        RegressionResult r = context().getLastRegressionResult();
        assertNotNull("the command must leave estimates behind", r);
        return r;
    }

    /** Coefficient on the named regressor of the last fit. */
    private double coef(String name) {
        RegressionResult r = fit();
        for (int i = 0; i < r.getIndepVarNames().size(); i++) {
            if (r.getIndepVarNames().get(i).equalsIgnoreCase(name)) {
                return r.getCoefficients()[i];
            }
        }
        throw new AssertionError("no coefficient named " + name
                + " in " + r.getIndepVarNames());
    }

    private double stdErr(String name) {
        RegressionResult r = fit();
        for (int i = 0; i < r.getIndepVarNames().size(); i++) {
            if (r.getIndepVarNames().get(i).equalsIgnoreCase(name)) {
                return r.getStdErrors()[i];
            }
        }
        throw new AssertionError("no coefficient named " + name);
    }

    // ---- clustered and weighted OLS --------------------------------------

    @Test
    public void regressAcceptsVceClusterAndReportsTheClusterCount() {
        run("regress price mpg weight, vce(cluster rep78)");
        assertNoErrors();
        // rep78 takes five values in the estimation sample.
        assertEquals(5.0, fit().getExtraStat("N_clust", 0), 1e-9);
        assertTrue(allOutput().contains("clusters in rep78"));
    }

    @Test
    public void clusterOptionIsEquivalentToVceCluster() {
        run("regress price mpg, cluster(rep78)");
        assertNoErrors();
        double seCluster = stdErr("mpg");
        double bCluster = coef("mpg");

        run("regress price mpg, vce(cluster rep78)");
        assertNoErrors();
        assertEquals(bCluster, coef("mpg"), 1e-12);
        assertEquals(seCluster, stdErr("mpg"), 1e-12);
    }

    @Test
    public void clusteringDoesNotChangeTheCoefficients() {
        // The cluster variable joins listwise deletion, so the comparison has to be made
        // on the sample that clustering actually uses.
        run("drop if rep78 >= .");
        run("regress price mpg weight");
        double bPlain = coef("mpg");
        run("regress price mpg weight, vce(cluster rep78)");
        assertNoErrors();
        assertEquals("only the variance estimate changes", bPlain, coef("mpg"), 1e-9);
    }

    @Test
    public void aMissingClusterVariableDropsTheObservation() {
        run("regress price mpg weight");
        int fullSample = fit().getNObs();
        run("regress price mpg weight, vce(cluster rep78)");
        assertNoErrors();
        assertTrue("observations with an unknown cluster must leave the sample",
                fit().getNObs() < fullSample);
    }

    @Test
    public void clusteringOnAConstantIsRejected() {
        run("gen one = 1");
        clearMessages();
        run("regress price mpg, vce(cluster one)");
        assertErrorContains("r(498)");
    }

    @Test
    public void unitFrequencyWeightsReproduceUnweightedOls() {
        run("regress price mpg weight");
        double b = coef("mpg");
        double se = stdErr("mpg");
        int n = fit().getNObs();

        run("gen w1 = 1");
        run("regress price mpg weight [fweight = w1]");
        assertNoErrors();
        assertEquals(b, coef("mpg"), 1e-9);
        assertEquals(se, stdErr("mpg"), 1e-9);
        assertEquals(n, fit().getNObs());
    }

    @Test
    public void frequencyWeightsOfTwoDoubleTheReportedObservations() {
        run("regress price mpg");
        double b = coef("mpg");
        int n = fit().getNObs();

        run("gen w2 = 2");
        run("regress price mpg [fweight = w2]");
        assertNoErrors();
        // Duplicating every observation leaves the fit alone but doubles the sample.
        assertEquals(b, coef("mpg"), 1e-9);
        assertEquals(2 * n, fit().getNObs());
    }

    @Test
    public void analyticWeightsAreNormalisedSoUnitWeightsChangeNothing() {
        run("regress price mpg");
        double b = coef("mpg");
        double se = stdErr("mpg");

        run("gen wa = 3");
        run("regress price mpg [aweight = wa]");
        assertNoErrors();
        assertEquals(b, coef("mpg"), 1e-9);
        assertEquals("a constant analytic weight must not move the standard error",
                se, stdErr("mpg"), 1e-9);
    }

    @Test
    public void samplingWeightsImplyRobustStandardErrors() {
        run("gen wp = 1");
        run("regress price mpg [pweight = wp]");
        assertNoErrors();
        assertTrue("pweight must switch on the sandwich estimator", fit().isRobust());
    }

    // ---- areg ------------------------------------------------------------

    @Test
    public void aregReproducesRegressionOnIndicators() {
        run("regress price mpg i.rep78");
        assertNoErrors();
        double bIndicators = coef("mpg");

        run("areg price mpg, absorb(rep78)");
        assertNoErrors();
        assertEquals("absorbing rep78 must equal including its indicators",
                bIndicators, coef("mpg"), 1e-7);
    }

    @Test
    public void aregStandardErrorsMatchTheIndicatorRegression() {
        run("regress price mpg i.rep78");
        double seIndicators = stdErr("mpg");
        run("areg price mpg, absorb(rep78)");
        assertNoErrors();
        assertEquals(seIndicators, stdErr("mpg"), 1e-7);
    }

    @Test
    public void aregRequiresAbsorb() {
        run("areg price mpg");
        assertErrorContains("r(198)");
    }

    @Test
    public void aregReportsTheAbsorbedCategoryCount() {
        run("areg price mpg, absorb(rep78)");
        assertNoErrors();
        assertEquals(5.0, fit().getExtraStat("n_groups", 0), 1e-9);
        assertTrue(allOutput().contains("absorbed"));
    }

    // ---- ivregress -------------------------------------------------------

    @Test
    public void twoStageLeastSquaresWithAPerfectInstrumentReproducesOls() {
        run("regress price mpg weight");
        assertNoErrors();
        double bMpg = coef("mpg");
        double bWeight = coef("weight");

        // An instrument identical to the endogenous regressor makes the projection the
        // identity, so 2SLS must collapse onto OLS.
        run("gen mpgCopy = mpg");
        run("ivregress 2sls price weight (mpg = mpgCopy)");
        assertNoErrors();
        assertEquals(bMpg, coef("mpg"), 1e-6);
        assertEquals(bWeight, coef("weight"), 1e-6);
    }

    @Test
    public void ivregressRejectsAnUnderidentifiedEquation() {
        run("ivregress 2sls price (mpg weight = headroom)");
        assertErrorContains("r(481)");
    }

    @Test
    public void ivregressReportsTheFirstStageDiagnostic() {
        run("ivregress 2sls price weight (mpg = headroom trunk)");
        assertNoErrors();
        assertTrue(allOutput().contains("First-stage F"));
    }

    @Test
    public void ivregressRejectsAnUnsupportedEstimator() {
        run("ivregress gmm price weight (mpg = headroom)");
        assertErrorContains("r(198)");
    }

    // ---- poisson / nbreg -------------------------------------------------

    @Test
    public void interceptOnlyPoissonRecoversTheSampleMean() {
        // With no regressor other than the constant, exp(_cons) is the mean of y.
        run("gen count = round(mpg)");
        run("gen zero = 0");
        run("poisson count zero");
        assertNoErrors();

        RegressionResult r = fit();
        double cons = r.getCoefficients()[r.getIndepVarNames().size()];
        double mean = 0.0;
        for (int i = 0; i < df().getRowCount(); i++) {
            mean += df().getColumn("count").getDouble(i);
        }
        mean /= df().getRowCount();
        assertEquals(Math.log(mean), cons, 1e-6);
    }

    @Test
    public void poissonProducesFiniteEstimatesAndALikelihood() {
        run("gen count = round(mpg)");
        run("poisson count weight foreign");
        assertNoErrors();
        RegressionResult r = fit();
        assertTrue(Double.isFinite(r.getExtraStat("ll", Double.NaN)));
        assertTrue("the coefficient on weight must be finite", Double.isFinite(coef("weight")));
        assertTrue("heavier cars use more fuel, so mpg falls", coef("weight") < 0);
    }

    @Test
    public void poissonRejectsANonCountOutcome() {
        run("poisson gear_ratio mpg");
        assertErrorContains("r(459)");
    }

    @Test
    public void negativeBinomialEstimatesAPositiveDispersion() {
        run("gen count = round(price/100)");
        run("nbreg count mpg foreign");
        assertNoErrors();
        double alpha = fit().getExtraStat("alpha", Double.NaN);
        assertTrue("alpha must be positive and finite, got " + alpha,
                Double.isFinite(alpha) && alpha > 0);
        assertTrue(allOutput().contains("alpha"));
    }

    @Test
    public void negativeBinomialBeatsPoissonOnOverdispersedData() {
        run("gen count = round(price/100)");
        run("nbreg count mpg foreign");
        assertNoErrors();
        // Overdispersed counts must reject the Poisson restriction alpha = 0.
        assertTrue(fit().getExtraStat("lr_alpha", 0) > 0);
        assertTrue(fit().getExtraStat("lr_alpha_p", 1) < 0.05);
    }

    @Test
    public void poissonExposureShiftsTheInterceptNotTheSlopes() {
        run("gen count = round(mpg)");
        run("gen expo = 1");
        run("poisson count weight");
        double b = coef("weight");
        run("poisson count weight, exposure(expo)");
        assertNoErrors();
        assertEquals("an exposure of one changes nothing", b, coef("weight"), 1e-6);
    }

    // ---- tobit -----------------------------------------------------------

    @Test
    public void tobitWithLimitsOutsideTheDataReproducesOls() {
        run("regress price mpg weight");
        double bMpg = coef("mpg");
        double bWeight = coef("weight");

        // No observation is censored, so the tobit likelihood is the normal one.
        run("tobit price mpg weight, ll(0)");
        assertNoErrors();
        assertEquals(bMpg, coef("mpg"), 1e-3);
        assertEquals(bWeight, coef("weight"), 1e-4);
    }

    @Test
    public void tobitCountsTheCensoredObservations() {
        run("tobit price mpg weight, ll(5000)");
        assertNoErrors();
        RegressionResult r = fit();
        double left = r.getExtraStat("n_left", 0);
        double uncensored = r.getExtraStat("n_uncensored", 0);
        assertTrue("some cars cost less than 5000", left > 0);
        assertEquals(df().getRowCount(), left + uncensored, 1e-9);
        assertTrue(allOutput().contains("Left-censored"));
    }

    @Test
    public void tobitRequiresALimit() {
        run("tobit price mpg weight");
        assertErrorContains("r(198)");
    }

    // ---- ologit / oprobit ------------------------------------------------

    @Test
    public void orderedLogitOnABinaryOutcomeReproducesLogit() {
        run("logit foreign mpg weight");
        assertNoErrors();
        double bMpg = coef("mpg");
        double bWeight = coef("weight");
        RegressionResult logit = fit();
        double logitCons = logit.getCoefficients()[logit.getIndepVarNames().size()];

        run("ologit foreign mpg weight");
        assertNoErrors();
        assertEquals("with two outcomes ologit is logit", bMpg, coef("mpg"), 1e-4);
        assertEquals(bWeight, coef("weight"), 1e-6);

        // The single cutpoint is the negated logit intercept.
        assertEquals(-logitCons, coef("cut1"), 1e-3);
    }

    @Test
    public void orderedProbitFitsAThreeLevelOutcome() {
        run("gen grade = 1");
        run("replace grade = 2 if price > 4500");
        run("replace grade = 3 if price > 6000");
        run("oprobit grade mpg weight");
        assertNoErrors();
        RegressionResult r = fit();
        assertEquals("two cutpoints for three outcomes", 3.0, r.getExtraStat("k_cat", 0), 1e-9);
        assertTrue("cutpoints must ascend", coef("cut2") > coef("cut1"));
    }

    @Test
    public void orderedLogitRejectsAConstantOutcome() {
        run("gen flat = 1");
        clearMessages();
        run("ologit flat mpg");
        assertErrorContains("r(2000)");
    }

    // ---- mlogit ----------------------------------------------------------

    @Test
    public void multinomialLogitOnABinaryOutcomeReproducesLogit() {
        run("logit foreign mpg weight");
        assertNoErrors();
        double bMpg = coef("mpg");
        double bWeight = coef("weight");

        run("mlogit foreign mpg weight, baseoutcome(0)");
        assertNoErrors();
        RegressionResult r = fit();
        // Names are prefixed with the outcome label, so find by suffix.
        double mMpg = Double.NaN;
        double mWeight = Double.NaN;
        for (int i = 0; i < r.getIndepVarNames().size(); i++) {
            String name = r.getIndepVarNames().get(i);
            if (name.endsWith(":mpg")) mMpg = r.getCoefficients()[i];
            if (name.endsWith(":weight")) mWeight = r.getCoefficients()[i];
        }
        assertEquals("with two outcomes mlogit is logit", bMpg, mMpg, 1e-4);
        assertEquals(bWeight, mWeight, 1e-6);
    }

    @Test
    public void multinomialLogitNamesItsBaseOutcome() {
        run("gen grade = 1");
        run("replace grade = 2 if price > 4500");
        run("replace grade = 3 if price > 6000");
        run("mlogit grade mpg");
        assertNoErrors();
        assertTrue(allOutput().contains("is the base outcome"));
        assertEquals(3.0, fit().getExtraStat("k_out", 0), 1e-9);
    }

    @Test
    public void multinomialRejectsAnAbsentBaseOutcome() {
        run("mlogit foreign mpg, baseoutcome(7)");
        assertErrorContains("r(198)");
    }

    // ---- oneway / anova --------------------------------------------------

    @Test
    public void onewayAgreesWithRegressionOnTheSameFactor() {
        run("regress price i.rep78");
        assertNoErrors();
        double fRegress = fit().getFStat();

        run("oneway price rep78");
        assertNoErrors();
        assertEquals("the one-factor F is the same however it is computed",
                fRegress, context().getReturns().getR("F"), 1e-6);
    }

    @Test
    public void onewayReportsBartlettsTest() {
        run("oneway price rep78");
        assertNoErrors();
        assertTrue(allOutput().contains("Bartlett"));
        assertTrue(Double.isFinite(context().getReturns().getR("chi2bart")));
    }

    @Test
    public void onewaySumsOfSquaresDecompose() {
        run("oneway price rep78");
        assertNoErrors();
        double between = context().getReturns().getR("mss");
        double within = context().getReturns().getR("rss");
        assertTrue(between > 0 && within > 0);
    }

    @Test
    public void onewayTabulateListsTheGroupMeans() {
        run("oneway price rep78, tabulate");
        assertNoErrors();
        assertTrue(allOutput().contains("Summary of price"));
    }

    @Test
    public void anovaOnOneFactorMatchesOneway() {
        run("oneway price rep78");
        double fOneway = context().getReturns().getR("F");

        run("anova price rep78");
        assertNoErrors();
        assertEquals(fOneway, context().getReturns().getE("F"), 1e-6);
    }

    @Test
    public void anovaPartialSumsOfSquaresAreReported() {
        run("drop if rep78 >= .");
        run("anova price rep78 foreign");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("rep78"));
        assertTrue(out.contains("foreign"));
        assertTrue(out.contains("Residual"));
    }

    @Test
    public void anovaTreatsBareTermsAsCategorical() {
        run("drop if rep78 >= .");
        run("anova price rep78");
        assertNoErrors();
        // Five repair categories cost four degrees of freedom, not one.
        assertEquals(4.0, context().getReturns().getE("df_m"), 1e-9);
    }

    @Test
    public void anovaRejectsATooShortCommand() {
        run("anova price");
        assertErrorContains("r(102)");
    }
}
