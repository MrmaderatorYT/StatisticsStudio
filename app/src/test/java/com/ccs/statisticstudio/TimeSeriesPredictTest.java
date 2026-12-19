package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

/** predict after arima and var, tsappend and fcast. */
public class TimeSeriesPredictTest extends CommandTestBase {

    private static final int N = 120;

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

    private double v(String var, int row) {
        Series s = df().getColumn(var);
        assertNotNull("missing variable " + var, s);
        return s.getDouble(row);
    }

    private double[] arCoefs() {
        // Order in e(b): ar_L1, sigma, _cons.
        double[] b = context().getLastRegressionResult().getCoefficients();
        return new double[]{b[0], b[b.length - 1]};
    }

    @Test
    public void ar1OneStepPredictionsFollowTheArRecursion() {
        runAll("arima interest, ar(1)", "predict xb", "predict e, residuals", "predict m, mse");
        assertNoErrors();
        double phi = arCoefs()[0], c = arCoefs()[1];
        double sigma = context().getReturns().getE("sigma");
        // First observation: the unconditional mean and variance.
        assertEquals(c, v("xb", 0), 1e-10);
        assertEquals(sigma * sigma / (1 - phi * phi), v("m", 0), 1e-8);
        for (int t = 1; t < N; t++) {
            assertEquals(c + phi * (v("interest", t - 1) - c), v("xb", t), 1e-9);
            assertEquals(v("interest", t) - v("xb", t), v("e", t), 1e-12);
            assertEquals(sigma * sigma, v("m", t), 1e-8);
        }
    }

    @Test
    public void arima110LevelPredictionAddsTheLaggedLevel() {
        runAll("arima gdp, arima(1,1,0)", "predict xb", "predict yh, y", "predict r, residuals",
                "predict yr, yresiduals");
        assertNoErrors();
        assertTrue(Double.isNaN(v("xb", 0)));
        for (int t = 1; t < N; t++) {
            assertEquals(v("gdp", t - 1) + v("xb", t), v("yh", t), 1e-9);
            assertEquals(v("gdp", t) - v("gdp", t - 1) - v("xb", t), v("r", t), 1e-9);
            assertEquals(v("gdp", t) - v("yh", t), v("yr", t), 1e-9);
        }
    }

    @Test
    public void tsappendAddsPeriods() {
        run("tsappend, add(5)");
        assertNoErrors();
        assertEquals(N + 5, df().getRowCount());
        for (int i = N; i < N + 5; i++) {
            assertEquals(i + 1, v("t", i), 0);
            assertTrue(Double.isNaN(v("gdp", i)));
        }
    }

    @Test
    public void dynamicForecastsConvergeToTheMean() {
        runAll("arima interest, ar(1)", "tsappend, add(60)", "predict f, dynamic(121)",
                "predict fm, mse dynamic(121)");
        assertNoErrors();
        double phi = arCoefs()[0], c = arCoefs()[1];
        // Before dynamic(): one-step predictions; after: the AR recursion on predictions.
        assertEquals(c + phi * (v("interest", N - 1) - c), v("f", N), 1e-9);
        for (int i = N + 1; i < N + 60; i++) {
            assertEquals(c + phi * (v("f", i - 1) - c), v("f", i), 1e-9);
            assertTrue(v("fm", i) > v("fm", i - 1));
        }
        assertEquals(c, v("f", N + 59), 1e-4);
        double sigma = context().getReturns().getE("sigma");
        assertEquals(sigma * sigma / (1 - phi * phi), v("fm", N + 59), 1e-4);
    }

    @Test
    public void varFittedValuesMatchEquationByEquationRegress() {
        runAll("var gdp inflation, lags(1/2)", "predict v1", "predict v2, equation(inflation)",
                "predict e2, equation(2) residuals", "predict s1, stdp");
        assertNoErrors();
        double sum = 0;
        int cnt = 0;
        for (int t = 2; t < N; t++) {
            sum += v("e2", t);
            cnt++;
            assertEquals(v("inflation", t) - v("v2", t), v("e2", t), 1e-10);
            assertTrue(v("s1", t) > 0);
        }
        assertEquals(118, cnt);
        assertEquals(0, sum, 1e-6);
        assertTrue(Double.isNaN(v("v1", 1)));
        runAll("generate g1 = L.gdp", "generate g2 = L2.gdp", "generate i1 = L.inflation",
                "generate i2 = L2.inflation",
                "regress gdp g1 g2 i1 i2", "predict r1, xb",
                "regress inflation g1 g2 i1 i2", "predict r2, xb");
        assertNoErrors();
        for (int t = 2; t < N; t++) {
            assertEquals(v("r1", t), v("v1", t), 1e-8);
            assertEquals(v("r2", t), v("v2", t), 1e-8);
        }
    }

    @Test
    public void fcastOneStepIsTheVarRecursion() {
        runAll("var gdp inflation, lags(1/2)", "fcast compute f_, step(4)");
        assertNoErrors();
        assertEquals(N + 4, df().getRowCount());
        double[][] sigma = context().getReturns().getEMatrix("Sigma");
        // predict xb at the first new period uses only observed lags: the one-step forecast.
        runAll("predict p1", "predict p2, equation(inflation)");
        assertNoErrors();
        assertEquals(v("p1", N), v("f_gdp", N), 1e-9);
        assertEquals(v("p2", N), v("f_inflation", N), 1e-9);
        assertEquals(Math.sqrt(sigma[0][0]), v("f_gdp_SE", N), 1e-10);
        assertEquals(Math.sqrt(sigma[1][1]), v("f_inflation_SE", N), 1e-10);
        assertEquals(v("f_gdp", N) - 1.959963985 * v("f_gdp_SE", N), v("f_gdp_LB", N), 1e-6);
        for (int i = N + 1; i < N + 4; i++) {
            assertFalse(Double.isNaN(v("f_gdp", i)));
            assertTrue(v("f_gdp_SE", i) >= v("f_gdp_SE", i - 1));
        }
        assertTrue(Double.isNaN(v("f_gdp", N - 1)));
        run("fcast compute f_, step(2)");
        assertErrorContains("already defined");
        clearMessages();
        run("fcast graph f_gdp f_inflation, observed");
        assertNoErrors();
    }

    @Test
    public void otherModelsKeepTheGenericPredict() {
        runAll("arima interest, ar(1)", "regress gdp inflation", "predict yhat");
        assertNoErrors();
        double[] b = context().getLastRegressionResult().getCoefficients();
        assertEquals(b[0] * v("inflation", 5) + b[1], v("yhat", 5), 1e-9);
    }

    @Test
    public void differencedDepVarYPredictsLevels() {
        runAll("arima D.gdp, ar(1)", "predict xb", "predict yh, y", "predict yr, yresiduals");
        assertNoErrors();
        for (int t = 2; t < N; t++) {
            assertEquals(v("gdp", t - 1) + v("xb", t), v("yh", t), 1e-9);
            assertEquals(v("gdp", t) - v("yh", t), v("yr", t), 1e-9);
        }
        runAll("arima gdp, arima(1,1,0)", "predict yh2, y");
        assertEquals(v("yh2", 6), v("yh", 6), 1e-4);
    }

    @Test
    public void dynamicOutsideDataIsAnError() {
        run("arima interest, ar(1)");
        clearMessages();
        run("predict p4, dynamic(-5)");
        assertNull(df().getColumn("p4"));
        run("predict p3, dynamic(500)");
        assertNull(df().getColumn("p3"));
    }
}
