package com.ccs.statisticstudio;

import static org.junit.Assert.*;

import com.ccs.statisticstudio.engine.CorrelationResult;
import com.ccs.statisticstudio.engine.JavaStatEngine;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.StatEngine;
import com.ccs.statisticstudio.engine.SummaryResult;
import com.ccs.statisticstudio.engine.TabulateResult;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class StatEngineTest {
    private StatEngine engine;
    private DataFrame df;

    @Before
    public void setUp() {
        engine = new JavaStatEngine();
        df = new DataFrame("test_data");

        // Small benchmark dataset
        // x1: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]
        // x2: [2, 1, 4, 3, 5, 7, 6, 8, 10, 9]
        // y:  2*x1 + 3*x2 + 5 + noise
        // Let's use exact numbers:
        double[] x1 = {1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 10.0};
        double[] x2 = {2.0, 1.0, 4.0, 3.0, 5.0, 7.0, 6.0, 8.0, 10.0, 9.0};
        double[] y = new double[10];
        for (int i = 0; i < 10; i++) {
            y[i] = 2.0 * x1[i] + 3.0 * x2[i] + 5.0; // exact fit: beta1=2, beta2=3, _cons=5
        }

        Series sX1 = new Series(new VariableMeta("x1", ColumnType.NUMERIC), x1);
        Series sX2 = new Series(new VariableMeta("x2", ColumnType.NUMERIC), x2);
        Series sY  = new Series(new VariableMeta("y", ColumnType.NUMERIC), y);

        df.addColumn(sX1);
        df.addColumn(sX2);
        df.addColumn(sY);
    }

    @Test
    public void testSummarize() {
        Series sX1 = df.getColumn("x1");
        SummaryResult res = engine.summarize(sX1, true);

        assertEquals("x1", res.getVariableName());
        assertEquals(10, res.getObs());
        assertEquals(5.5, res.getMean(), 1e-6);
        assertEquals(55.0, res.getSum(), 1e-6);
        assertEquals(1.0, res.getMin(), 1e-6);
        assertEquals(10.0, res.getMax(), 1e-6);

        // Variance of 1..10 is 9.166667, std dev is ~3.02765
        assertEquals(9.166667, res.getVariance(), 1e-4);
        assertEquals(3.027650, res.getStdDev(), 1e-4);

        // Percentiles
        assertEquals(5.5, res.getP50(), 1e-6); // median
    }

    @Test
    public void testRegressionExactFit() {
        List<String> indeps = Arrays.asList("x1", "x2");
        RegressionResult res = engine.regress(df, "y", indeps);

        assertEquals(10, res.getNObs());
        assertEquals(2, res.getKVars());

        double[] b = res.getCoefficients();
        assertEquals(3, b.length); // [x1, x2, _cons]
        assertEquals(2.0, b[0], 1e-5); // x1 coefficient
        assertEquals(3.0, b[1], 1e-5); // x2 coefficient
        assertEquals(5.0, b[2], 1e-5); // constant

        assertEquals(1.0, res.getR2(), 1e-6);
        assertEquals(0.0, res.getRootMse(), 1e-6);
    }

    @Test
    public void testCorrelate() {
        List<String> vars = Arrays.asList("x1", "x2", "y");
        CorrelationResult res = engine.correlate(df, vars);

        assertEquals(3, res.getVarNames().size());
        assertEquals(10, res.getNObs());

        double[][] mat = res.getCorrelationMatrix();
        assertEquals(1.0, mat[0][0], 1e-6);
        assertEquals(1.0, mat[1][1], 1e-6);
        assertEquals(1.0, mat[2][2], 1e-6);

        // Symmetry
        assertEquals(mat[0][1], mat[1][0], 1e-6);
        assertEquals(mat[0][2], mat[2][0], 1e-6);

        // x1 and y have strong positive correlation
        assertTrue(mat[0][2] > 0.9);
    }

    @Test
    public void testTabulate() {
        DataFrame tabDf = new DataFrame("tab_test");
        Series cat1 = new Series(new VariableMeta("cat1", ColumnType.STRING), 6);
        cat1.addString("A");
        cat1.addString("A");
        cat1.addString("B");
        cat1.addString("B");
        cat1.addString("B");
        cat1.addString("C");
        tabDf.addColumn(cat1);

        TabulateResult res = engine.tabulate(tabDf, "cat1", null, false);
        assertFalse(res.isTwoWay());
        assertEquals(6, res.getTotal());
        assertEquals(3, res.getRowLabels().size());
        assertEquals(2, res.getCounts()[0][0]); // A
        assertEquals(3, res.getCounts()[1][0]); // B
        assertEquals(1, res.getCounts()[2][0]); // C
    }

    @Test
    public void testStudentTPval() {
        // Standard t-distribution: t=0 should give p=1.0
        double p0 = JavaStatEngine.studentTPval(0.0, 10);
        assertEquals(1.0, p0, 1e-5);

        // t=2.228 with df=10 gives two-tailed p ≈ 0.05
        double p5 = JavaStatEngine.studentTPval(2.228139, 10);
        assertEquals(0.05, p5, 1e-3);
    }

    @Test
    public void testRobustRegression() {
        List<String> indeps = Arrays.asList("x1", "x2");
        RegressionResult res = engine.regress(df, "y", indeps, true);

        assertTrue(res.isRobust());
        assertEquals(10, res.getNObs());
        assertEquals(2.0, res.getCoefficients()[0], 1e-5);
        assertEquals(3.0, res.getCoefficients()[1], 1e-5);
        assertEquals(5.0, res.getCoefficients()[2], 1e-5);
        assertNotNull(res.getCovMatrix());
        assertEquals(3, res.getCovMatrix().length);
    }

    @Test
    public void testTTestOneSample() {
        // Mean of 1..10 is 5.5
        com.ccs.statisticstudio.engine.TTestResult res = engine.ttestOneSample(df, "x1", 5.5);

        assertNotNull(res);
        assertFalse(res.isTwoSample());
        assertEquals(10, res.getN1());
        assertEquals(5.5, res.getMean1(), 1e-5);
        assertEquals(0.0, res.getTStat(), 1e-5);
        assertEquals(1.0, res.getPTwo(), 1e-5);
    }

    @Test
    public void testTTestTwoSample() {
        DataFrame groupDf = new DataFrame("group_test");
        Series vals = new Series(new VariableMeta("score", ColumnType.NUMERIC), 6);
        vals.addDouble(10.0);
        vals.addDouble(12.0);
        vals.addDouble(14.0);
        vals.addDouble(20.0);
        vals.addDouble(22.0);
        vals.addDouble(24.0);

        Series grp = new Series(new VariableMeta("grp", ColumnType.INTEGER), 6);
        grp.addDouble(0.0);
        grp.addDouble(0.0);
        grp.addDouble(0.0);
        grp.addDouble(1.0);
        grp.addDouble(1.0);
        grp.addDouble(1.0);

        groupDf.addColumn(vals);
        groupDf.addColumn(grp);

        // Pooled t-test
        com.ccs.statisticstudio.engine.TTestResult resPooled =
                engine.ttestTwoSample(groupDf, "score", "grp", false);
        assertEquals(12.0, resPooled.getMean1(), 1e-5);
        assertEquals(22.0, resPooled.getMean2(), 1e-5);
        assertEquals(-10.0, resPooled.getDiff(), 1e-5);
        assertTrue(resPooled.getPTwo() < 0.01);

        // Welch unequal variance t-test
        com.ccs.statisticstudio.engine.TTestResult resWelch =
                engine.ttestTwoSample(groupDf, "score", "grp", true);
        assertTrue(resWelch.isUnequalVar());
        assertEquals(-10.0, resWelch.getDiff(), 1e-5);
        assertTrue(resWelch.getPTwo() < 0.01);
    }

    @Test
    public void testWaldHypothesisTesting() {
        List<String> indeps = Arrays.asList("x1", "x2");
        RegressionResult res = engine.regress(df, "y", indeps);

        // Test beta1 (x1) = 2.0 (true value)
        double[] R1 = new double[]{1.0, 0.0, 0.0};
        double[] testTrue = engine.testHypothesis(res, R1, 2.0);
        assertEquals(0.0, testTrue[0], 1e-5); // F-stat should be 0
        assertEquals(1.0, testTrue[3], 1e-5); // p-val should be 1.0

        // Test beta1 - beta2 = -1.0 (2 - 3 = -1)
        double[] R2 = new double[]{1.0, -1.0, 0.0};
        double[] testDiff = engine.testHypothesis(res, R2, -1.0);
        assertEquals(0.0, testDiff[0], 1e-5); // F-stat should be 0
    }
}
