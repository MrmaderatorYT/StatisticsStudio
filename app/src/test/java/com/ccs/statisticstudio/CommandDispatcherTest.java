package com.ccs.statisticstudio;

import static org.junit.Assert.*;

import android.content.Context;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class CommandDispatcherTest {

    private ExecutionContext context;
    private List<String> outputs;
    private List<String> errors;

    @Before
    public void setUp() throws Exception {
        outputs = new ArrayList<>();
        errors = new ArrayList<>();

        ExecutionContext.OutputListener listener = new ExecutionContext.OutputListener() {
            @Override
            public void onOutput(String text, boolean isError) {
                if (isError) {
                    errors.add(text);
                } else {
                    outputs.add(text);
                }
            }

            @Override
            public void onGraphRequested(String type, String yVar, String xVar, double slope, double intercept) {}

            @Override
            public void onBrowseRequested() {}

            @Override
            public void onDatasetChanged(DataFrame df) {}

            @Override
            public void onClearConsole() {
                outputs.clear();
            }

            @Override
            public void onProjectChanged(com.ccs.statisticstudio.project.Project project) {}
        };

        // ExecutionContext without android.content.Context for pure unit testing
        context = new ExecutionContext(null, listener);

        // Load auto.csv from app/src/main/assets/auto.csv
        File autoFile = new File("src/main/assets/auto.csv");
        if (!autoFile.exists()) {
            autoFile = new File("app/src/main/assets/auto.csv");
        }
        assertTrue("auto.csv asset file must exist for testing", autoFile.exists());

        try (InputStream is = new FileInputStream(autoFile)) {
            DataFrame df = CsvManager.loadFromStream(is, "auto");
            context.setActiveDataFrame(df);
        }
    }

    @Test
    public void testDatasetLoaded() {
        DataFrame df = context.getActiveDataFrame();
        assertNotNull(df);
        assertTrue(df.getRowCount() >= 70);
        assertEquals(12, df.getColumnCount());
        assertTrue(df.hasColumn("price"));
        assertTrue(df.hasColumn("mpg"));
        assertTrue(df.hasColumn("weight"));
        assertTrue(df.hasColumn("foreign"));
    }

    @Test
    public void testSummarizeBasicAndDetail() {
        CommandDispatcher.execute("summarize price mpg weight", context);
        assertFalse(outputs.isEmpty());
        String lastOut = outputs.get(outputs.size() - 1);
        assertTrue(lastOut.contains("price"));
        assertTrue(lastOut.contains("mpg"));
        assertTrue(lastOut.contains("weight"));

        CommandDispatcher.execute("summarize price, detail", context);
        String detailOut = outputs.get(outputs.size() - 1);
        assertTrue(detailOut.contains("Percentiles"));
        assertTrue(detailOut.contains("Variance"));
        assertTrue(detailOut.contains("Skewness"));
        assertTrue(detailOut.contains("Kurtosis"));
    }

    @Test
    public void testRegressAndPredict() {
        DataFrame df = context.getActiveDataFrame();
        int n = df.getRowCount();
        CommandDispatcher.execute("regress price mpg weight", context);
        assertNotNull(context.getLastRegressionResult());
        assertEquals(n, context.getLastRegressionResult().getNObs());
        assertFalse(context.getLastRegressionResult().isRobust());

        // Test predict xb
        CommandDispatcher.execute("predict yhat, xb", context);
        assertTrue(df.hasColumn("yhat"));
        Series yhat = df.getColumn("yhat");
        assertEquals(n, yhat.size());
        assertFalse(Double.isNaN(yhat.getDouble(0)));

        // Test predict residuals
        CommandDispatcher.execute("predict e, residuals", context);
        assertTrue(df.hasColumn("e"));
        Series e = df.getColumn("e");
        assertEquals(n, e.size());
        assertFalse(Double.isNaN(e.getDouble(0)));

        // Residual e + Fitted yhat should equal original price (for non-missing observations)
        Series price = df.getColumn("price");
        for (int i = 0; i < n; i++) {
            double expected = price.getDouble(i);
            double actual = yhat.getDouble(i) + e.getDouble(i);
            assertEquals(expected, actual, 1e-3);
        }
    }

    @Test
    public void testRegressRobust() {
        CommandDispatcher.execute("regress price mpg weight, robust", context);
        assertNotNull(context.getLastRegressionResult());
        assertTrue(context.getLastRegressionResult().isRobust());
        String lastOut = outputs.get(outputs.size() - 1);
        assertTrue(lastOut.contains("Linear regression"));
        assertTrue(lastOut.contains("Robust"));
        assertTrue(lastOut.contains("std. err."));
    }

    @Test
    public void testWaldLinearHypothesis() {
        CommandDispatcher.execute("regress price mpg weight, robust", context);

        // Test mpg = 0
        CommandDispatcher.execute("test mpg = 0", context);
        String testOut = outputs.get(outputs.size() - 1);
        assertTrue(testOut.contains("mpg = 0"));
        assertTrue(testOut.contains("F("));

        // Test mpg = weight
        CommandDispatcher.execute("test mpg = weight", context);
        String testOut2 = outputs.get(outputs.size() - 1);
        assertTrue(testOut2.contains("mpg = weight"));
        assertTrue(testOut2.contains("F("));
    }

    @Test
    public void testTTestOneSampleAndTwoSample() {
        // One-sample
        CommandDispatcher.execute("ttest mpg == 20", context);
        String tOut1 = outputs.get(outputs.size() - 1);
        assertTrue(tOut1.contains("One-sample t test"));
        assertTrue(tOut1.contains("mean = mean(mpg)"));

        // Two-sample pooled
        CommandDispatcher.execute("ttest price, by(foreign)", context);
        String tOut2 = outputs.get(outputs.size() - 1);
        assertTrue(tOut2.contains("Two-sample t test with equal variances"));
        assertTrue(tOut2.contains("Domestic"));
        assertTrue(tOut2.contains("Foreign"));

        // Two-sample unequal (Welch)
        CommandDispatcher.execute("ttest price, by(foreign) unequal", context);
        String tOut3 = outputs.get(outputs.size() - 1);
        assertTrue(tOut3.contains("Two-sample t test with unequal variances"));
        assertTrue(tOut3.contains("Degrees of freedom"));
    }

    @Test
    public void testMathFunctionsInGenerate() {
        // Test log()
        CommandDispatcher.execute("gen ln_price = log(price)", context);
        DataFrame df = context.getActiveDataFrame();
        assertTrue(df.hasColumn("ln_price"));
        Series lnPrice = df.getColumn("ln_price");
        double originalPrice0 = df.getColumn("price").getDouble(0);
        assertEquals(Math.log(originalPrice0), lnPrice.getDouble(0), 1e-6);

        // Test sqrt()
        CommandDispatcher.execute("gen sqrt_mpg = sqrt(mpg)", context);
        assertTrue(df.hasColumn("sqrt_mpg"));
        double origMpg0 = df.getColumn("mpg").getDouble(0);
        assertEquals(Math.sqrt(origMpg0), df.getColumn("sqrt_mpg").getDouble(0), 1e-6);

        // Test replace with condition
        CommandDispatcher.execute("replace ln_price = 0 if foreign == 1", context);
        Series foreign = df.getColumn("foreign");
        for (int i = 0; i < df.getRowCount(); i++) {
            if (foreign.getDouble(i) == 1.0) {
                assertEquals(0.0, lnPrice.getDouble(i), 1e-6);
            }
        }
    }

    @Test
    public void testEncode() {
        CommandDispatcher.execute("encode make, gen(make_code)", context);
        DataFrame df = context.getActiveDataFrame();
        assertTrue(df.hasColumn("make_code"));
        Series makeCode = df.getColumn("make_code");
        assertTrue(makeCode.isNumeric());
        assertEquals(df.getRowCount(), makeCode.size());

        // Check value label
        String lbl = makeCode.getMeta().getLabelForValue(makeCode.getDouble(0));
        assertNotNull(lbl);
        assertEquals(df.getColumn("make").getString(0), lbl);
    }

    @Test
    public void testTabulateAndCorrelate() {
        CommandDispatcher.execute("tabulate foreign", context);
        String tab1 = outputs.get(outputs.size() - 1);
        assertTrue(tab1.contains("Domestic"));
        assertTrue(tab1.contains("Foreign"));
        assertTrue(tab1.contains("Total"));

        CommandDispatcher.execute("correlate price mpg weight", context);
        String corr = outputs.get(outputs.size() - 1);
        assertTrue(corr.contains("price"));
        assertTrue(corr.contains("mpg"));
        assertTrue(corr.contains("weight"));
        assertTrue(corr.contains("1.0000"));
    }

    @Test
    public void testDropKeepSort() {
        DataFrame df = context.getActiveDataFrame();
        int initialCols = df.getColumnCount();

        CommandDispatcher.execute("drop rep78", context);
        assertFalse(df.hasColumn("rep78"));
        assertEquals(initialCols - 1, df.getColumnCount());

        CommandDispatcher.execute("sort price", context);
        Series price = df.getColumn("price");
        for (int i = 0; i < price.size() - 1; i++) {
            double p1 = price.getDouble(i);
            double p2 = price.getDouble(i + 1);
            if (!Double.isNaN(p1) && !Double.isNaN(p2)) {
                assertTrue("Must be sorted ascending: " + p1 + " <= " + p2, p1 <= p2);
            }
        }

        CommandDispatcher.execute("keep price mpg weight", context);
        assertEquals(3, df.getColumnCount());
        assertTrue(df.hasColumn("price"));
        assertTrue(df.hasColumn("mpg"));
        assertTrue(df.hasColumn("weight"));
        assertFalse(df.hasColumn("make"));
    }

    @Test
    public void testEdgeCasesAndErrorHandling() {
        // Unknown command
        CommandDispatcher.execute("foobar_command", context);
        assertTrue(!errors.isEmpty() || outputs.get(outputs.size() - 1).contains("Unrecognized command"));

        // Predict without regression
        context.setLastRegressionResult(null);
        CommandDispatcher.execute("predict bad, xb", context);
        assertTrue(errors.get(errors.size() - 1).contains("last estimates not found") ||
                   outputs.get(outputs.size() - 1).contains("last estimates not found"));

        // Test without regression
        CommandDispatcher.execute("test x = 0", context);
        assertTrue(errors.get(errors.size() - 1).contains("last estimates not found") ||
                   outputs.get(outputs.size() - 1).contains("last estimates not found"));

        // Empty command
        CommandDispatcher.execute("   ", context); // Should not crash
    }
}
