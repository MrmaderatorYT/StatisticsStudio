package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelp;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.TimeSeriesModels;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.model.DataFrame;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Random;

/** dfuller, pperron, corrgram, ac/pac, arima, var and irf. */
public class TimeSeriesCommandsTest extends CommandTestBase {

    @Before
    public void loadMacro() throws Exception {
        File f = new File("src/main/assets/tsmacro.csv");
        if (!f.exists()) f = new File("app/src/main/assets/tsmacro.csv");
        try (InputStream is = new FileInputStream(f)) {
            DataFrame df = CsvManager.loadFromStream(is, "tsmacro");
            context().setActiveDataFrame(df);
        }
        run("tsset t");
        clearMessages();
    }

    private double r(String name) {
        return context().getReturns().getR(name);
    }

    private double e(String name) {
        return context().getReturns().getE(name);
    }

    // ---------------------------------------------------------------- dfuller

    @Test
    public void dfullerMatchesTheTestRegression() {
        run("dfuller inflation, lags(2) regress");
        assertNoErrors();
        assertTrue(allOutput().contains("Augmented Dickey-Fuller test for unit root"));
        double zt = r("Zt");
        assertEquals(117, r("N"), 0);

        // The same regression by hand: D.y on L.y, LD.y, L2D.y and a constant.
        clearMessages();
        runAll("generate dy = D.inflation", "generate ly = L.inflation",
                "generate ld1 = L.dy", "generate ld2 = L2.dy",
                "regress dy ly ld1 ld2");
        assertNoErrors();
        RegressionResult reg = context().getLastRegressionResult();
        assertEquals(117, reg.getNObs());
        assertEquals(reg.getCoefficients()[0] / reg.getStdErrors()[0], zt, 1e-8);
    }

    @Test
    public void dfullerCriticalValuesFollowFullersTable() {
        run("dfuller interest");
        assertNoErrors();
        // n = 119: between Fuller's 100 and 250 rows, constant case.
        assertTrue(r("cv_1") < -3.46 && r("cv_1") > -3.51);
        assertTrue(r("cv_5") < -2.88 && r("cv_5") > -2.89);
        // A stationary AR(1) with coefficient 0.75 should reject.
        assertTrue("stationary interest should reject: Zt=" + r("Zt"), r("p") < 0.05);
    }

    @Test
    public void dfullerDoesNotRejectARandomWalk() {
        run("dfuller gdp, trend");
        assertNoErrors();
        assertTrue(r("p") > 0.10);
    }

    @Test
    public void mackinnonPValuesAtKnownAsymptoticCriticalValues() {
        // MacKinnon (1994): asymptotic 5% critical values are -2.86 (constant) and
        // -3.41 (trend); 1% constant is -3.43.
        assertEquals(0.05, TimeSeriesModels.mackinnonP(-2.86, TimeSeriesModels.Deterministic.CONSTANT), 0.005);
        assertEquals(0.05, TimeSeriesModels.mackinnonP(-3.41, TimeSeriesModels.Deterministic.TREND), 0.005);
        assertEquals(0.01, TimeSeriesModels.mackinnonP(-3.43, TimeSeriesModels.Deterministic.CONSTANT), 0.003);
        assertEquals(0.05, TimeSeriesModels.mackinnonP(-1.95, TimeSeriesModels.Deterministic.NONE), 0.005);
    }

    @Test
    public void dfullerRequiresTsset() {
        clearMessages();
        context().setPanelSettings(null);
        run("dfuller inflation");
        assertErrorContains("r(111)");
    }

    // ---------------------------------------------------------------- pperron

    @Test
    public void pperronWithoutNeweyWestLagsIsTheDickeyFullerTest() {
        run("dfuller inflation");
        double zt = r("Zt");
        run("pperron inflation, lags(0)");
        assertNoErrors();
        assertEquals(zt, r("Zt"), 1e-8);
        assertTrue(allOutput().contains("Z(rho)"));
    }

    @Test
    public void pperronDefaultLagsFollowNeweyWestRule() {
        run("pperron inflation");
        assertNoErrors();
        // int(4*(119/100)^(2/9)) = 4
        assertEquals(4, r("lags"), 0);
        assertTrue(r("pval") < 0.05);
    }

    // ---------------------------------------------------------------- corrgram

    @Test
    public void corrgramMatchesTheDefinitions() {
        run("corrgram inflation, lags(5)");
        assertNoErrors();
        DataFrame df = df();
        int n = df.getRowCount();
        double[] x = new double[n];
        double m = 0;
        for (int i = 0; i < n; i++) {
            x[i] = df.getColumn("inflation").getDouble(i);
            m += x[i];
        }
        m /= n;
        double num = 0, den = 0;
        for (int i = 0; i < n; i++) den += (x[i] - m) * (x[i] - m);
        for (int i = 1; i < n; i++) num += (x[i] - m) * (x[i - 1] - m);
        double ac1 = num / den;
        assertEquals(ac1, r("ac1"), 1e-10);
        assertEquals(n * (n + 2.0) * ac1 * ac1 / (n - 1), r("q1"), 1e-8);
        assertEquals(5, r("lags"), 0);
        assertTrue(allOutput().contains("Prob>Q"));
    }

    @Test
    public void acAndPacDrawGraphs() {
        run("ac inflation, lags(10)");
        assertNoErrors();
        GraphSpec g = context().getLastGraphSpec();
        assertNotNull(g);
        assertTrue(g.getTitle().startsWith("Autocorrelations"));
        run("pac inflation, lags(10)");
        assertNoErrors();
        assertTrue(context().getLastGraphSpec().getTitle().startsWith("Partial"));
    }

    // ---------------------------------------------------------------- arima

    @Test
    public void kalmanLikelihoodOfAr1MatchesTheClosedForm() {
        double[] y = simulateArma(0.6, 0.0, 50, 7);
        double phi = 0.55, sigma = 1.1, mu = 0.2;
        TimeSeriesModels.ArimaSpec spec = new TimeSeriesModels.ArimaSpec();
        spec.arLags = new int[]{1};
        double ll = TimeSeriesModels.arimaLogLik(y, null, spec, new double[]{mu, phi, sigma});
        double s2 = sigma * sigma;
        double z0 = y[0] - mu;
        double exact = -0.5 * (Math.log(2 * Math.PI * s2 / (1 - phi * phi)) + z0 * z0 * (1 - phi * phi) / s2);
        for (int t = 1; t < y.length; t++) {
            double e = (y[t] - mu) - phi * (y[t - 1] - mu);
            exact += -0.5 * (Math.log(2 * Math.PI * s2) + e * e / s2);
        }
        assertEquals(exact, ll, 1e-8);
    }

    @Test
    public void kalmanLikelihoodOfArma11MatchesTheMultivariateNormal() {
        int n = 30;
        double[] y = simulateArma(0.5, 0.4, n, 11);
        double phi = 0.45, theta = 0.3, sigma = 0.9;
        TimeSeriesModels.ArimaSpec spec = new TimeSeriesModels.ArimaSpec();
        spec.arLags = new int[]{1};
        spec.maLags = new int[]{1};
        spec.constant = false;
        double ll = TimeSeriesModels.arimaLogLik(y, null, spec, new double[]{phi, theta, sigma});
        double s2 = sigma * sigma;
        double[] gamma = new double[n];
        gamma[0] = s2 * (1 + 2 * phi * theta + theta * theta) / (1 - phi * phi);
        gamma[1] = s2 * (1 + phi * theta) * (phi + theta) / (1 - phi * phi);
        for (int k = 2; k < n; k++) gamma[k] = phi * gamma[k - 1];
        double[][] S = new double[n][n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) S[i][j] = gamma[Math.abs(i - j)];
        double[][] L = TimeSeriesModels.cholesky(S);
        double logdet = 0;
        double[] z = new double[n];
        for (int i = 0; i < n; i++) {
            logdet += 2 * Math.log(L[i][i]);
            double s = y[i];
            for (int k = 0; k < i; k++) s -= L[i][k] * z[k];
            z[i] = s / L[i][i];
        }
        double q = 0;
        for (double v : z) q += v * v;
        double exact = -0.5 * (n * Math.log(2 * Math.PI) + logdet + q);
        assertEquals(exact, ll, 1e-7);
    }

    @Test
    public void arimaRecoversSimulatedArma11() {
        double[] y = simulateArma(0.7, 0.4, 2000, 3);
        TimeSeriesModels.ArimaSpec spec = new TimeSeriesModels.ArimaSpec();
        spec.arLags = new int[]{1};
        spec.maLags = new int[]{1};
        TimeSeriesModels.ArimaResult res = TimeSeriesModels.arima(y, null, spec, false);
        assertEquals(0.7, res.b[1], 0.06);
        assertEquals(0.4, res.b[2], 0.06);
        assertEquals(1.0, res.b[3], 0.05);
        assertTrue(res.converged);
        // OPG and OIM standard errors agree in large samples.
        TimeSeriesModels.ArimaResult oim = TimeSeriesModels.arima(y, null, spec, true);
        assertEquals(res.se[1], oim.se[1], 0.3 * oim.se[1]);
    }

    @Test
    public void arimaCommandStoresResults() {
        run("arima inflation, arima(1,0,0)");
        assertNoErrors();
        assertTrue(allOutput().contains("ARIMA regression"));
        assertTrue(allOutput().contains("/sigma"));
        // Exact ML AR(1) estimate is close to the OLS slope on this sample.
        assertEquals(0.6, e("b_ar_l1"), 0.15);
        assertTrue(e("ll") < 0);
        assertEquals("arima", context().getReturns().getEMacro("cmd"));
        assertEquals(120, e("N"), 0);
    }

    @Test
    public void arimaDifferencesWithD() {
        run("arima gdp, arima(1,1,0)");
        assertNoErrors();
        assertEquals(119, e("N"), 0);
        assertTrue(allOutput().contains("D.gdp"));
        // Growth was simulated with mean 0.5/(1-0.3) and AR coefficient 0.3.
        assertEquals(0.3, e("b_ar_l1"), 0.2);
    }

    @Test
    public void arimaArOptionAndRegressors() {
        run("arima interest inflation, ar(1) ma(1)");
        assertNoErrors();
        assertTrue(allOutput().contains("ARMA"));
        run("arima inflation");
        assertErrorContains("r(198)");
    }

    // ---------------------------------------------------------------- var / irf

    @Test
    public void varEquationsMatchOls() {
        run("var inflation interest, lags(1/2)");
        assertNoErrors();
        assertTrue(allOutput().contains("Vector autoregression"));
        assertEquals(118, e("N"), 0);
        double bvar = e("b_interest_l_inflation");
        clearMessages();
        runAll("generate li = L.inflation", "generate l2i = L2.inflation",
                "generate lr = L.interest", "generate l2r = L2.interest",
                "regress interest li l2i lr l2r");
        assertNoErrors();
        RegressionResult reg = context().getLastRegressionResult();
        assertEquals(reg.getCoefficients()[0], bvar, 1e-9);
        // The VAR log likelihood is consistent with det(Sigma_ml).
    }

    @Test
    public void varInformationCriteria() {
        run("var inflation interest, lags(1)");
        assertNoErrors();
        double T = e("N"), ll = e("ll");
        double expectedLl = -0.5 * T * (2 * (1 + Math.log(2 * Math.PI)) + Math.log(e("detsig_ml")));
        assertEquals(expectedLl, ll, 1e-8);
        assertEquals(-2 * ll / T + 2 * 6 / T, e("aic"), 1e-10);
    }

    @Test
    public void irfOfVar1() {
        run("var inflation interest, lags(1)");
        run("irf create base, step(6)");
        assertNoErrors();
        double[][] A = new double[2][2];
        A[0][0] = e("b_inflation_l_inflation");
        A[0][1] = e("b_inflation_l_interest");
        A[1][0] = e("b_interest_l_inflation");
        A[1][1] = e("b_interest_l_interest");
        double[][] sig = context().getReturns().getEMatrix("Sigma");
        clearMessages();
        run("irf table irf, impulse(inflation) response(interest)");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("Results from base"));
        // Step-1 simple irf of interest to inflation is A[1][0].
        assertTrue(out, out.contains(String.format(java.util.Locale.US, "%11.6g", A[1][0]).trim()));

        clearMessages();
        run("irf table oirf, impulse(interest) response(interest)");
        assertNoErrors();
        // Step-0 orthogonalized own response of the second variable: sqrt(s22 - s21^2/s11).
        double l22 = Math.sqrt(sig[1][1] - sig[1][0] * sig[1][0] / sig[0][0]);
        assertTrue(allOutput().contains(String.format(java.util.Locale.US, "%11.6g", l22).trim()));

        run("irf graph oirf");
        assertNoErrors();
        assertEquals(4, context().getLastGraphSpec().getLayers().size());
    }

    @Test
    public void fevdSharesSumToOne() {
        TimeSeriesModels.VarResult v = varFromData();
        TimeSeriesModels.Irf irf = TimeSeriesModels.irf(v, 5);
        for (int s = 1; s <= 5; s++) {
            for (int r = 0; r < 2; r++) {
                assertEquals(1.0, irf.fevd[s][r][0] + irf.fevd[s][r][1], 1e-12);
            }
        }
        // First variable in the ordering is not affected by the second at step 1.
        assertEquals(1.0, irf.fevd[1][0][0], 1e-12);
    }

    @Test
    public void irfRequiresVar() {
        run("irf create x");
        assertErrorContains("r(301)");
    }

    @Test
    public void ifRestrictsTheSample() {
        run("dfuller inflation if t > 20");
        assertNoErrors();
        assertEquals(99, r("N"), 0);
    }

    @Test
    public void helpPagesExist() {
        for (String c : new String[]{"dfuller", "pperron", "corrgram", "ac", "pac", "arima", "var", "irf"}) {
            assertTrue(c, AdvancedHelp.has(c));
        }
    }

    // ---------------------------------------------------------------- helpers

    private TimeSeriesModels.VarResult varFromData() {
        int n = df().getRowCount();
        double[][] data = new double[n][2];
        for (int i = 0; i < n; i++) {
            data[i][0] = df().getColumn("inflation").getDouble(i);
            data[i][1] = df().getColumn("interest").getDouble(i);
        }
        return TimeSeriesModels.var(data, java.util.Arrays.asList("inflation", "interest"), new int[]{1, 2}, true);
    }

    private static double[] simulateArma(double phi, double theta, int n, long seed) {
        Random rnd = new Random(seed);
        double[] y = new double[n];
        double prevY = 0, prevE = 0;
        for (int i = 0; i < 200 + n; i++) {
            double e = rnd.nextGaussian();
            double v = phi * prevY + e + theta * prevE;
            prevY = v;
            prevE = e;
            if (i >= 200) y[i - 200] = v;
        }
        return y;
    }
}
