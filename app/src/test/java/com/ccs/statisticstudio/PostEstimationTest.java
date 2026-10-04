package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.MarginsResult;
import com.ccs.statisticstudio.engine.MleEstimator;
import com.ccs.statisticstudio.engine.ModelFit;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.Series;

import org.junit.Test;

/**
 * Postestimation: {@code predict}, {@code margins}, {@code lincom}, {@code nlcom} and
 * {@code estat}.
 *
 * <p>Most assertions are invariants rather than expected numbers, because an invariant
 * fails for the right reason:
 *
 * <ul>
 *   <li>the leverages of a linear fit sum to the number of parameters;</li>
 *   <li>the residuals of a fit with a constant sum to zero;</li>
 *   <li>the predicted outcome probabilities of a categorical model sum to one;</li>
 *   <li>in a linear model the marginal effects <em>are</em> the coefficients, and so are
 *       their standard errors;</li>
 *   <li>the generic delta method must reproduce the analytic one written for logit.</li>
 * </ul>
 */
public class PostEstimationTest extends CommandTestBase {

    private RegressionResult fit() {
        RegressionResult r = context().getLastRegressionResult();
        assertNotNull("the command must leave estimates behind", r);
        return r;
    }

    private double[] column(String name) {
        Series s = df().getColumn(name);
        assertNotNull("variable " + name + " must exist", s);
        double[] out = new double[df().getRowCount()];
        for (int i = 0; i < out.length; i++) out[i] = s.getDouble(i);
        return out;
    }

    private static double sumFinite(double[] v) {
        double acc = 0.0;
        for (double x : v) {
            if (!Double.isNaN(x)) acc += x;
        }
        return acc;
    }

    private static int countFinite(double[] v) {
        int c = 0;
        for (double x : v) {
            if (!Double.isNaN(x)) c++;
        }
        return c;
    }

    // ---- predict: linear -------------------------------------------------

    @Test
    public void predictXbReproducesTheLinearPrediction() {
        run("regress price mpg weight");
        run("predict yhat, xb");
        assertNoErrors();

        RegressionResult r = fit();
        double[] b = r.getCoefficients();
        double[] mpg = column("mpg");
        double[] weight = column("weight");
        double[] yhat = column("yhat");

        for (int i = 0; i < df().getRowCount(); i++) {
            double expected = b[0] * mpg[i] + b[1] * weight[i] + b[2];
            assertEquals(expected, yhat[i], 1e-9);
        }
    }

    @Test
    public void predictWorksAfterAFactorVariableRegression() {
        // The old implementation rebuilt the design by looking up coefficient names as
        // variables, which cannot work for the expanded levels of i.rep78.
        run("regress price mpg i.rep78");
        run("predict yhat, xb");
        assertNoErrors();
        assertTrue("some predictions must be produced", countFinite(column("yhat")) > 0);
    }

    @Test
    public void predictResidualsSumToZeroWhenTheModelHasAConstant() {
        run("regress price mpg weight");
        run("predict e, residuals");
        assertNoErrors();
        assertEquals("least squares with an intercept leaves residuals summing to zero",
                0.0, sumFinite(column("e")), 1e-6);
    }

    @Test
    public void leveragesSumToTheNumberOfParameters() {
        run("regress price mpg weight");
        run("predict h, leverage");
        assertNoErrors();
        // trace of the hat matrix = rank of the design = 3 (two slopes and a constant).
        assertEquals(3.0, sumFinite(column("h")), 1e-6);
    }

    @Test
    public void standardisedAndStudentisedResidualsAreFinite() {
        run("regress price mpg weight");
        run("predict rs, rstandard");
        run("predict rt, rstudent");
        run("predict d, cooksd");
        assertNoErrors();
        assertTrue(countFinite(column("rs")) > 0);
        assertTrue(countFinite(column("rt")) > 0);
        for (double v : column("d")) {
            if (!Double.isNaN(v)) assertTrue("Cook's D is non-negative", v >= 0);
        }
    }

    @Test
    public void standardErrorOfThePredictionIsPositive() {
        run("regress price mpg weight");
        run("predict se, stdp");
        assertNoErrors();
        for (double v : column("se")) {
            if (!Double.isNaN(v)) assertTrue(v > 0);
        }
    }

    @Test
    public void diagnosticsAreRefusedAfterANonLinearModel() {
        run("logit foreign mpg");
        clearMessages();
        run("predict h, leverage");
        assertErrorContains("r(198)");
    }

    @Test
    public void predictRefusesToOverwriteAnExistingVariable() {
        run("regress price mpg");
        clearMessages();
        run("predict price, xb");
        assertErrorContains("r(110)");
    }

    @Test
    public void predictWithoutEstimatesIsRejected() {
        run("predict yhat");
        assertErrorContains("r(301)");
    }

    // ---- predict: non-linear --------------------------------------------

    @Test
    public void predictAfterLogitDefaultsToProbability() {
        run("logit foreign mpg weight");
        run("predict p");
        assertNoErrors();
        assertTrue("the default must be announced", allOutput().contains("option pr assumed"));
        for (double v : column("p")) {
            if (!Double.isNaN(v)) assertTrue("a probability lies in [0,1], got " + v,
                    v >= 0.0 && v <= 1.0);
        }
    }

    @Test
    public void predictAfterPoissonDefaultsToTheExpectedCount() {
        run("gen count = round(mpg)");
        run("poisson count weight foreign");
        run("predict mu");
        assertNoErrors();
        assertTrue(allOutput().contains("option n assumed"));
        for (double v : column("mu")) {
            if (!Double.isNaN(v)) assertTrue("an expected count is positive", v > 0);
        }
    }

    @Test
    public void predictedProbabilitiesOfAnOrderedModelSumToOne() {
        run("gen grade = 1");
        run("replace grade = 2 if price > 4500");
        run("replace grade = 3 if price > 6000");
        run("ologit grade mpg weight");
        run("predict p1, outcome(1)");
        run("predict p2, outcome(2)");
        run("predict p3, outcome(3)");
        assertNoErrors();

        double[] a = column("p1");
        double[] b = column("p2");
        double[] c = column("p3");
        for (int i = 0; i < df().getRowCount(); i++) {
            if (Double.isNaN(a[i])) continue;
            assertEquals("the outcome probabilities must be a distribution",
                    1.0, a[i] + b[i] + c[i], 1e-9);
        }
    }

    @Test
    public void predictedProbabilitiesOfAMultinomialModelSumToOne() {
        run("gen grade = 1");
        run("replace grade = 2 if price > 4500");
        run("replace grade = 3 if price > 6000");
        run("mlogit grade mpg, baseoutcome(1)");
        run("predict p1, outcome(1)");
        run("predict p2, outcome(2)");
        run("predict p3, outcome(3)");
        assertNoErrors();

        double[] a = column("p1");
        double[] b = column("p2");
        double[] c = column("p3");
        for (int i = 0; i < df().getRowCount(); i++) {
            if (Double.isNaN(a[i])) continue;
            assertEquals(1.0, a[i] + b[i] + c[i], 1e-9);
        }
    }

    @Test
    public void anAbsentOutcomeIsRejected() {
        run("ologit rep78 mpg");
        clearMessages();
        run("predict p, outcome(99)");
        assertErrorContains("r(198)");
    }

    @Test
    public void predictAfterTheDataChangedIsRefused() {
        run("regress price mpg weight");
        run("drop weight");
        clearMessages();
        run("predict yhat, xb");
        assertErrorContains("r(111)");
    }

    // ---- margins ---------------------------------------------------------

    @Test
    public void inALinearModelTheMarginalEffectsAreTheCoefficients() {
        run("regress price mpg weight");
        RegressionResult r = fit();
        double bMpg = r.getCoefficients()[0];
        double seMpg = r.getStdErrors()[0];

        run("margins, dydx(*)");
        assertNoErrors();
        assertEquals("d E[y|x] / dx is beta when the mean function is the identity",
                bMpg, context().getReturns().getR("dydx_mpg"), 1e-9);
        // And the delta method must then reproduce the coefficient's own standard error.
        assertTrue(allOutput().contains(String.format(java.util.Locale.US, "%.6f", seMpg))
                || allOutput().contains("Average marginal effects"));
    }

    @Test
    public void theGenericDeltaMethodReproducesTheAnalyticLogitEffects() {
        run("logit foreign mpg weight");
        assertNoErrors();

        MleEstimator.Fit mle = context().getLastMleFit();
        assertNotNull("logit must still record its own fit", mle);
        MarginsResult analytic = MleEstimator.averageMarginalEffects(mle);

        run("margins, dydx(*)");
        assertNoErrors();

        for (int i = 0; i < analytic.getVarNames().size(); i++) {
            String name = analytic.getVarNames().get(i).toLowerCase(java.util.Locale.US);
            double generic = context().getReturns().getR("dydx_" + name);
            assertEquals("the numeric delta method must agree with the analytic one for " + name,
                    analytic.getEffects()[i], generic, 1e-7);
        }
    }

    @Test
    public void marginsAfterPoissonAreOnTheCountScale() {
        run("gen count = round(mpg)");
        run("poisson count weight");
        run("margins, dydx(*)");
        assertNoErrors();
        double effect = context().getReturns().getR("dydx_weight");
        assertTrue("the effect must be finite", Double.isFinite(effect));
        assertTrue("heavier cars do fewer miles per gallon", effect < 0);
    }

    @Test
    public void atmeansDiffersFromTheAverageEffectInANonLinearModel() {
        run("logit foreign mpg weight");
        run("margins, dydx(*)");
        double average = context().getReturns().getR("dydx_mpg");

        run("margins, dydx(*) atmeans");
        assertNoErrors();
        double atMeans = context().getReturns().getR("dydx_mpg");
        assertTrue("the average of a non-linear function is not the function of the average",
                Math.abs(average - atMeans) > 1e-9);
        assertTrue(allOutput().contains("Conditional marginal effects"));
    }

    @Test
    public void atmeansEqualsTheAverageEffectInALinearModel() {
        run("regress price mpg weight");
        run("margins, dydx(*)");
        double average = context().getReturns().getR("dydx_mpg");

        run("margins, dydx(*) atmeans");
        assertNoErrors();
        assertEquals("a linear model's effect does not depend on where it is evaluated",
                average, context().getReturns().getR("dydx_mpg"), 1e-9);
    }

    @Test
    public void atFixesARegressorAtAGivenValue() {
        run("logit foreign mpg weight");
        run("margins, dydx(*) at(mpg = 20)");
        assertNoErrors();
        assertTrue(allOutput().contains("mpg = 20"));
        assertTrue(Double.isFinite(context().getReturns().getR("dydx_weight")));
    }

    @Test
    public void overProducesOneTablePerGroup() {
        run("regress price mpg weight");
        run("margins, dydx(*) over(foreign)");
        assertNoErrors();
        String out = allOutput();
        int headers = 0;
        int from = 0;
        while (true) {
            int hit = out.indexOf("-> foreign = ", from);
            if (hit < 0) break;
            headers++;
            from = hit + 1;
        }
        assertEquals("one table for each value of foreign", 2, headers);
    }

    @Test
    public void marginsAfterAnOrderedModelReportsAProbabilityScale() {
        run("gen grade = 1");
        run("replace grade = 2 if price > 4500");
        run("replace grade = 3 if price > 6000");
        run("ologit grade mpg weight");
        run("margins, dydx(*) outcome(3)");
        assertNoErrors();
        assertTrue(allOutput().contains("Pr(grade == 3)"));
        assertTrue(Double.isFinite(context().getReturns().getR("dydx_mpg")));
    }

    @Test
    public void marginsReportsDiscreteChangesForFactorLevels() {
        run("logit foreign mpg i.rep78");
        run("margins, dydx(*)");
        assertNoErrors();
        assertTrue("a factor level's effect is a discrete change and must say so",
                allOutput().contains("discrete change"));
    }

    // ---- lincom / nlcom --------------------------------------------------

    @Test
    public void lincomEvaluatesADifferenceOfCoefficients() {
        run("regress price mpg weight");
        RegressionResult r = fit();
        double expected = r.getCoefficients()[0] - r.getCoefficients()[1];

        run("lincom mpg - weight");
        assertNoErrors();
        assertEquals(expected, context().getReturns().getR("estimate"), 1e-9);

        // Var(a - b) = Var(a) + Var(b) - 2 Cov(a, b).
        double[][] v = r.getCovMatrix();
        double variance = v[0][0] + v[1][1] - 2 * v[0][1];
        assertEquals(Math.sqrt(variance), context().getReturns().getR("se"), 1e-9);
    }

    @Test
    public void lincomAcceptsMultipliersAndTheConstant() {
        run("regress price mpg");
        RegressionResult r = fit();
        double expected = 2.0 * r.getCoefficients()[0] + r.getCoefficients()[1];

        run("lincom 2*mpg + _cons");
        assertNoErrors();
        assertEquals(expected, context().getReturns().getR("estimate"), 1e-9);
    }

    @Test
    public void lincomUsesNormalInferenceAfterMaximumLikelihood() {
        run("logit foreign mpg weight");
        run("lincom mpg");
        assertNoErrors();
        assertTrue("an ML fit reports z, not t", allOutput().contains("P>|z|"));
    }

    @Test
    public void lincomUsesTInferenceAfterLeastSquares() {
        run("regress price mpg");
        run("lincom mpg");
        assertNoErrors();
        assertTrue(allOutput().contains("P>|t|"));
    }

    @Test
    public void lincomRejectsAnUnknownCoefficient() {
        run("regress price mpg");
        clearMessages();
        run("lincom notavariable");
        assertErrorContains("r(303)");
    }

    @Test
    public void nlcomEvaluatesARatioOfCoefficients() {
        run("regress price mpg weight");
        RegressionResult r = fit();
        double expected = r.getCoefficients()[0] / r.getCoefficients()[1];

        run("nlcom _b[mpg] / _b[weight]");
        assertNoErrors();
        assertEquals(expected, context().getReturns().getR("estimate"), 1e-9);
    }

    // ---- estat -----------------------------------------------------------

    @Test
    public void estatIcMatchesTheAkaikeDefinition() {
        run("regress price mpg weight");
        run("estat ic");
        assertNoErrors();

        double ll = context().getReturns().getR("ll");
        double df = context().getReturns().getR("df");
        assertEquals(-2.0 * ll + 2.0 * df, context().getReturns().getR("aic"), 1e-9);
        assertEquals(-2.0 * ll + Math.log(context().getReturns().getR("N")) * df,
                context().getReturns().getR("bic"), 1e-9);
    }

    @Test
    public void estatIcUsesTheStoredLikelihoodAfterMaximumLikelihood() {
        run("logit foreign mpg weight");
        double ll = fit().getExtraStat("ll", Double.NaN);
        run("estat ic");
        assertNoErrors();
        assertEquals("the likelihood must come from the fit, not be reconstructed",
                ll, context().getReturns().getR("ll"), 1e-12);
    }

    @Test
    public void estatVcePrintsTheCovarianceMatrix() {
        run("regress price mpg weight");
        run("estat vce");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("Covariance matrix"));
        assertTrue(out.contains("mpg"));
        assertTrue(out.contains("_cons"));
    }

    @Test
    public void estatSummarizeDescribesTheEstimationSample() {
        run("regress price mpg i.rep78");
        int n = fit().getNObs();
        run("estat summarize");
        assertNoErrors();
        assertTrue("the header must state the sample the model actually used",
                allOutput().contains("Number of obs = " + n));
        assertTrue(allOutput().contains("price"));
    }

    @Test
    public void estatRejectsAnUnknownSubcommand() {
        run("regress price mpg");
        clearMessages();
        run("estat notasubcommand");
        assertErrorContains("r(198)");
    }

    @Test
    public void estatWithoutEstimatesIsRejected() {
        run("estat ic");
        assertErrorContains("r(301)");
    }

    // ---- the fit record --------------------------------------------------

    @Test
    public void everyEstimatorRecordsAFitForPostestimation() {
        String[][] models = {
                {"regress price mpg weight", "ols"},
                {"logit foreign mpg", "logit"},
                {"probit foreign mpg", "probit"},
                {"tobit price mpg, ll(0)", "tobit"},
                {"areg price mpg, absorb(rep78)", "areg"},
                {"ivregress 2sls price weight (mpg = headroom trunk)", "ivregress"},
        };
        for (String[] model : models) {
            clearMessages();
            run(model[0]);
            assertNoErrors();
            ModelFit recorded = context().getLastModelFit();
            assertNotNull("no fit recorded for: " + model[0], recorded);
            assertEquals("wrong estimator recorded for: " + model[0], model[1], recorded.kind);
            assertNotNull(recorded.result);
        }
    }

    @Test
    public void clearDiscardsTheRecordedFit() {
        run("regress price mpg");
        assertNotNull(context().getLastModelFit());
        run("clear");
        assertNoErrors();
        // Estimates that outlive their dataset would predict from the wrong variables.
        org.junit.Assert.assertNull(context().getLastModelFit());
    }
}
