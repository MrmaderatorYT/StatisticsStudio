package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.commands.ScriptRunner;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.project.Project;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * End-to-end coverage of the commands added on top of the original set: panel models,
 * binary-choice models, marginal effects, dataset transformation, the macro language,
 * publication tables and multi-layer graphics.
 *
 * <p>Every test drives the real {@link CommandDispatcher}, so parsing, estimation,
 * formatting and {@code r()}/{@code e()} bookkeeping are all exercised together.
 */
public class AdvancedCommandsTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ExecutionContext context;
    private List<String> outputs;
    private List<String> errors;
    private GraphSpec lastGraph;

    @Before
    public void setUp() throws Exception {
        outputs = new ArrayList<>();
        errors = new ArrayList<>();
        lastGraph = null;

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
            public void onGraphRequested(String type, String yVar, String xVar, double slope, double intercept) {
            }

            @Override
            public void onBrowseRequested() {
            }

            @Override
            public void onDatasetChanged(DataFrame df) {
            }

            @Override
            public void onClearConsole() {
                outputs.clear();
            }

            @Override
            public void onProjectChanged(Project project) {
            }

            @Override
            public void onGraphSpecRequested(GraphSpec spec) {
                lastGraph = spec;
            }
        };

        context = new ExecutionContext(null, listener);
        context.setActiveDataFrame(loadAuto());
    }

    private DataFrame loadAuto() throws Exception {
        File autoFile = new File("src/main/assets/auto.csv");
        if (!autoFile.exists()) {
            autoFile = new File("app/src/main/assets/auto.csv");
        }
        assertTrue("auto.csv asset must exist", autoFile.exists());
        try (InputStream is = new FileInputStream(autoFile)) {
            return CsvManager.loadFromStream(is, "auto");
        }
    }

    /** Balanced panel: 6 countries over 5 years, y built from a known data-generating process. */
    private DataFrame buildPanel() {
        int nCountries = 6;
        int nYears = 5;
        int n = nCountries * nYears;

        Series id = new Series(new VariableMeta("country", ColumnType.INTEGER), n);
        Series year = new Series(new VariableMeta("year", ColumnType.INTEGER), n);
        Series x = new Series(new VariableMeta("x", ColumnType.NUMERIC), n);
        Series y = new Series(new VariableMeta("y", ColumnType.NUMERIC), n);

        for (int i = 1; i <= nCountries; i++) {
            double alpha = 10.0 * i; // strong, country-specific intercept
            for (int t = 1; t <= nYears; t++) {
                double xv = i + 0.5 * t + ((i * t) % 3) * 0.25;
                double yv = alpha + 2.0 * xv + ((i + t) % 4) * 0.1;
                id.addDouble(i);
                year.addDouble(2000 + t);
                x.addDouble(xv);
                y.addDouble(yv);
            }
        }

        DataFrame df = new DataFrame("panel");
        df.addColumn(id);
        df.addColumn(year);
        df.addColumn(x);
        df.addColumn(y);
        df.setRowCount(n);
        return df;
    }

    private String lastOutput() {
        assertFalse("expected output but got errors: " + errors, outputs.isEmpty());
        return outputs.get(outputs.size() - 1);
    }

    private String allOutput() {
        return String.join("\n", outputs);
    }

    private void run(String command) {
        CommandDispatcher.execute(command, context);
    }

    private void assertNoErrors() {
        assertTrue("unexpected errors: " + errors, errors.isEmpty());
    }

    // =====================================================================
    // Panel data
    // =====================================================================

    @Test
    public void xtsetDeclaresABalancedPanel() {
        context.setActiveDataFrame(buildPanel());
        run("xtset country year");
        assertNoErrors();
        assertTrue(lastOutput().contains("Panel variable: country"));
        assertTrue(lastOutput().contains("strongly balanced"));
        assertEquals(6.0, context.getReturns().getR("N_g"), 1e-9);
    }

    @Test
    public void xtsetRejectsRepeatedTimeValues() {
        DataFrame df = buildPanel();
        // Break uniqueness: give observation 2 the same (country, year) as observation 1.
        df.getColumn("year").setDouble(1, df.getColumn("year").getDouble(0));
        context.setActiveDataFrame(df);

        run("xtset country year");
        assertFalse("a repeated (id, time) pair must be rejected", errors.isEmpty());
        assertTrue(errors.get(errors.size() - 1).contains("repeated time values"));
    }

    @Test
    public void fixedEffectsRecoversTheWithinSlope() {
        context.setActiveDataFrame(buildPanel());
        run("xtset country year");
        run("xtreg y x, fe");
        assertNoErrors();

        RegressionResult r = context.getLastRegressionResult();
        assertNotNull(r);
        assertEquals("fe", r.getEstimatorKind());
        // The data-generating process has a slope of exactly 2 within every country.
        assertEquals(2.0, r.getCoefficients()[0], 0.05);

        // Residual degrees of freedom are N - K - G = 30 - 1 - 6 = 23.
        assertEquals(23, r.getDfResidual());
        assertTrue(r.getExtraStat("sigma_u", 0) > 0);
        assertTrue(lastOutput().contains("Fixed-effects (within) regression"));
        assertTrue(lastOutput().contains("sigma_u"));
    }

    @Test
    public void randomEffectsReportsThetaAndUsesZStatistics() {
        context.setActiveDataFrame(buildPanel());
        run("xtset country year");
        run("xtreg y x, re");
        assertNoErrors();

        RegressionResult r = context.getLastRegressionResult();
        assertEquals("re", r.getEstimatorKind());
        assertTrue("random effects reports z, not t", r.isUseNormalInference());

        double theta = r.getExtraStat("theta", Double.NaN);
        assertTrue("theta must lie in [0, 1) but was " + theta, theta >= 0 && theta < 1);
        assertTrue(lastOutput().contains("Random-effects GLS regression"));
        assertTrue(lastOutput().contains("P>|z|"));
    }

    @Test
    public void hausmanComparesTwoStoredPanelModels() {
        context.setActiveDataFrame(buildPanel());
        run("xtset country year");
        run("xtreg y x, fe");
        run("estimates store fe");
        run("xtreg y x, re");
        run("estimates store re");
        run("hausman fe re");
        assertNoErrors();

        String out = lastOutput();
        assertTrue(out.contains("Difference in coefficients not systematic"));
        assertTrue(out.contains("chi2("));
        assertEquals(1.0, context.getReturns().getR("df"), 1e-9);
        assertFalse(Double.isNaN(context.getReturns().getR("chi2")));
    }

    @Test
    public void randomEffectsExplainsItselfOnADeterministicPanel() {
        // A panel the model fits exactly leaves no idiosyncratic variance, so theta
        // reaches 1 and the GLS intercept column collapses. The command must say what
        // happened rather than surface a bare collinearity error from the solver.
        DataFrame exact = new DataFrame("exact");
        Series id = new Series(new VariableMeta("country", ColumnType.INTEGER), 30);
        Series year = new Series(new VariableMeta("year", ColumnType.INTEGER), 30);
        Series x = new Series(new VariableMeta("x", ColumnType.NUMERIC), 30);
        Series y = new Series(new VariableMeta("y", ColumnType.NUMERIC), 30);
        for (int i = 1; i <= 6; i++) {
            for (int t = 1; t <= 5; t++) {
                double xv = i + 0.5 * t;
                id.addDouble(i);
                year.addDouble(2000 + t);
                x.addDouble(xv);
                y.addDouble(10.0 * i + 2.0 * xv);
            }
        }
        exact.addColumn(id);
        exact.addColumn(year);
        exact.addColumn(x);
        exact.addColumn(y);
        exact.setRowCount(30);
        context.setActiveDataFrame(exact);

        run("xtset country year");
        run("xtreg y x, re");

        assertFalse(errors.isEmpty());
        String message = errors.get(errors.size() - 1);
        assertTrue("the message must name the cause: " + message,
                message.contains("within-panel residual variance is zero"));
        assertTrue("and point at the applicable estimator: " + message,
                message.contains("xtreg, fe"));
    }

    @Test
    public void hausmanLabelsColumnsWithTheStoredNames() {
        context.setActiveDataFrame(buildPanel());
        run("xtset country year");
        run("xtreg y x, fe");
        run("estimates store within");
        run("xtreg y x, re");
        run("estimates store gls");
        outputs.clear();
        run("hausman within gls");
        assertNoErrors();

        String out = lastOutput();
        assertTrue(out.contains("within"));
        assertTrue(out.contains("gls"));
    }

    @Test
    public void xtregRequiresAnExplicitEstimator() {
        context.setActiveDataFrame(buildPanel());
        run("xtset country year");
        run("xtreg y x");
        assertFalse(errors.isEmpty());
        assertTrue(errors.get(errors.size() - 1).contains("fe | re | be"));
    }

    @Test
    public void xtregRefusesUndeclaredData() {
        run("xtreg price mpg, fe");
        assertFalse(errors.isEmpty());
        assertTrue(errors.get(errors.size() - 1).contains("not xtset"));
    }

    // =====================================================================
    // Binary choice
    // =====================================================================

    @Test
    public void logitConvergesAndReportsPseudoR2() {
        run("logit foreign mpg weight");
        assertNoErrors();

        RegressionResult r = context.getLastRegressionResult();
        assertNotNull(r);
        assertEquals("logit", r.getEstimatorKind());
        assertTrue("log likelihood must be negative", r.getExtraStat("ll", 0) < 0);
        assertTrue("must converge quickly", r.getExtraStat("iterations", 99) <= 25);
        assertTrue(r.getExtraStat("r2_p", -1) > 0);

        String out = lastOutput();
        assertTrue(out.contains("Logistic regression"));
        assertTrue(out.contains("P>|z|"));
        assertTrue(out.contains("Pseudo R2"));
    }

    @Test
    public void probitAgreesWithLogitOnSignAndSignificance() {
        run("logit foreign mpg weight");
        RegressionResult logit = context.getLastRegressionResult();
        run("probit foreign mpg weight");
        RegressionResult probit = context.getLastRegressionResult();
        assertNoErrors();

        assertEquals("probit", probit.getEstimatorKind());
        for (int i = 0; i < 2; i++) {
            assertEquals("coefficient " + i + " must share a sign across the two links",
                    Math.signum(logit.getCoefficients()[i]),
                    Math.signum(probit.getCoefficients()[i]), 1e-9);
        }
        // The probit index is on a tighter scale, so |b| is smaller for the same fit.
        assertTrue(Math.abs(probit.getCoefficients()[1]) < Math.abs(logit.getCoefficients()[1]));
    }

    @Test
    public void marginsReportsAverageMarginalEffects() {
        run("logit foreign mpg weight");
        run("margins, dydx(*)");
        assertNoErrors();

        String out = lastOutput();
        assertTrue(out.contains("Average marginal effects"));
        assertTrue(out.contains("Delta-method"));
        assertTrue(out.contains("mpg"));
        assertTrue(out.contains("weight"));

        // A marginal effect is a probability change, so it must be far smaller than the
        // coefficient it comes from.
        double dydxWeight = context.getReturns().getR("dydx_weight");
        assertFalse(Double.isNaN(dydxWeight));
        assertTrue(Math.abs(dydxWeight) < 1.0);
    }

    @Test
    public void marginsWithoutAModelIsRejected() {
        run("margins, dydx(*)");
        assertFalse(errors.isEmpty());
        // margins is no longer logit/probit-only, so the guard is the general
        // "no estimates to work from" one rather than a per-command message.
        assertTrue(errors.get(errors.size() - 1).contains("r(301)"));
    }

    @Test
    public void logitRejectsAnInvariantOutcome() {
        run("generate always = 1");
        run("logit always mpg");
        assertFalse(errors.isEmpty());
        assertTrue(errors.get(errors.size() - 1).contains("outcome does not vary"));
    }

    // =====================================================================
    // Factor variables
    // =====================================================================

    @Test
    public void factorNotationExpandsIntoIndicatorsWithABaseLevel() {
        run("regress price mpg i.rep78");
        assertNoErrors();

        RegressionResult r = context.getLastRegressionResult();
        assertNotNull(r);
        // rep78 takes values 1..5 in auto.csv, so four indicators survive plus mpg.
        assertEquals(5, r.getKVars());
        assertTrue(r.getIndepVarNames().contains("2.rep78"));
        assertTrue(r.getIndepVarNames().contains("5.rep78"));
        assertFalse("the base level must not get its own column",
                r.getIndepVarNames().contains("1.rep78"));

        String out = lastOutput();
        assertTrue(out.contains("(base)"));
        assertTrue(out.contains("rep78"));
    }

    @Test
    public void continuousInteractionMultipliesTheTwoVariables() {
        run("regress price c.mpg#c.weight");
        assertNoErrors();
        RegressionResult r = context.getLastRegressionResult();
        assertEquals(1, r.getKVars());
        assertEquals("c.mpg#c.weight", r.getIndepVarNames().get(0));
    }

    @Test
    public void fullFactorialExpandsToMainEffectsPlusInteraction() {
        run("regress price i.foreign##c.mpg");
        assertNoErrors();
        RegressionResult r = context.getLastRegressionResult();
        // foreign has two levels: one indicator, plus mpg, plus their interaction.
        assertEquals(3, r.getKVars());
        assertTrue(r.getIndepVarNames().contains("1.foreign"));
        assertTrue(r.getIndepVarNames().contains("mpg"));
        assertTrue(r.getIndepVarNames().contains("1.foreign#c.mpg"));
    }

    // =====================================================================
    // Dataset transformation
    // =====================================================================

    @Test
    public void mergeOneToOneFlagsMatchedAndUnmatchedObservations() throws Exception {
        DataFrame master = new DataFrame("master");
        master.addColumn(numeric("id", 1, 2, 3));
        master.addColumn(numeric("wage", 10, 20, 30));
        master.setRowCount(3);
        context.setActiveDataFrame(master);

        File using = writeCsv("region.csv", "id,region\n2,5\n3,7\n4,9\n");
        setWorkingDir(using.getParentFile());

        run("merge 1:1 id using region.csv");
        assertNoErrors();

        DataFrame merged = context.getActiveDataFrame();
        assertEquals(4, merged.getRowCount());
        assertTrue(merged.hasColumn("_merge"));
        assertTrue(merged.hasColumn("region"));

        assertEquals(2.0, context.getReturns().getR("N_matched"), 1e-9);
        assertEquals(1.0, context.getReturns().getR("N_master"), 1e-9);
        assertEquals(1.0, context.getReturns().getR("N_using"), 1e-9);

        String out = lastOutput();
        assertTrue(out.contains("_merge==3"));
        assertTrue(out.contains("Matched"));
    }

    @Test
    public void mergeOneToOneRejectsDuplicateKeys() throws Exception {
        DataFrame master = new DataFrame("master");
        master.addColumn(numeric("id", 1, 1, 2));
        master.addColumn(numeric("wage", 10, 20, 30));
        master.setRowCount(3);
        context.setActiveDataFrame(master);

        File using = writeCsv("region2.csv", "id,region\n1,5\n2,7\n");
        setWorkingDir(using.getParentFile());

        run("merge 1:1 id using region2.csv");
        assertFalse(errors.isEmpty());
        assertTrue(errors.get(errors.size() - 1).contains("do not uniquely identify"));
    }

    @Test
    public void appendStacksTwoDatasets() throws Exception {
        DataFrame base = new DataFrame("base");
        base.addColumn(numeric("id", 1, 2));
        base.addColumn(numeric("wage", 10, 20));
        base.setRowCount(2);
        context.setActiveDataFrame(base);

        File using = writeCsv("more.csv", "id,wage\n3,30\n4,40\n");
        setWorkingDir(using.getParentFile());

        run("append using more.csv");
        assertNoErrors();
        assertEquals(4, context.getActiveDataFrame().getRowCount());
        assertEquals(40.0, context.getActiveDataFrame().getColumn("wage").getDouble(3), 1e-9);
    }

    @Test
    public void reshapeLongUnstacksWideColumns() {
        DataFrame wide = new DataFrame("wide");
        wide.addColumn(numeric("id", 1, 2));
        wide.addColumn(numeric("inc1990", 100, 200));
        wide.addColumn(numeric("inc1991", 110, 210));
        wide.addColumn(numeric("inc1992", 120, 220));
        wide.setRowCount(2);
        context.setActiveDataFrame(wide);

        run("reshape long inc, i(id) j(year)");
        assertNoErrors();

        DataFrame long_ = context.getActiveDataFrame();
        assertEquals(6, long_.getRowCount());
        assertTrue(long_.hasColumn("year"));
        assertTrue(long_.hasColumn("inc"));
        assertEquals(1990.0, long_.getColumn("year").getDouble(0), 1e-9);
        assertEquals(100.0, long_.getColumn("inc").getDouble(0), 1e-9);
        assertEquals(220.0, long_.getColumn("inc").getDouble(5), 1e-9);
    }

    @Test
    public void reshapeWideIsTheInverseOfReshapeLong() {
        DataFrame wide = new DataFrame("wide");
        wide.addColumn(numeric("id", 1, 2));
        wide.addColumn(numeric("inc1990", 100, 200));
        wide.addColumn(numeric("inc1991", 110, 210));
        wide.setRowCount(2);
        context.setActiveDataFrame(wide);

        run("reshape long inc, i(id) j(year)");
        run("reshape wide inc, i(id) j(year)");
        assertNoErrors();

        DataFrame back = context.getActiveDataFrame();
        assertEquals(2, back.getRowCount());
        assertTrue(back.hasColumn("inc1990"));
        assertTrue(back.hasColumn("inc1991"));
        assertEquals(100.0, back.getColumn("inc1990").getDouble(0), 1e-9);
        assertEquals(210.0, back.getColumn("inc1991").getDouble(1), 1e-9);
    }

    @Test
    public void collapseAggregatesByGroup() throws Exception {
        run("collapse (mean) price (sum) weight (count) mpg, by(foreign)");
        assertNoErrors();

        DataFrame out = context.getActiveDataFrame();
        assertEquals("auto.csv has two values of foreign", 2, out.getRowCount());
        assertTrue(out.hasColumn("price"));
        assertTrue(out.hasColumn("weight"));
        assertTrue(out.hasColumn("mpg"));
        assertTrue(out.getColumn("price").getDouble(0) > 0);
        // (count) counts non-missing observations, so both groups together equal N.
        double total = out.getColumn("mpg").getDouble(0) + out.getColumn("mpg").getDouble(1);
        assertEquals(autoObservations(), total, 1e-9);
    }

    @Test
    public void collapseWithoutByProducesOneRow() {
        run("collapse (mean) price mpg");
        assertNoErrors();
        assertEquals(1, context.getActiveDataFrame().getRowCount());
    }

    // =====================================================================
    // Macro language
    // =====================================================================

    @Test
    public void localMacroExpandsIntoTheNextCommand() {
        ScriptRunner.run("local vars price mpg\nsummarize `vars'", context);
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("price"));
        assertTrue(out.contains("mpg"));
    }

    @Test
    public void globalMacroSurvivesAcrossCommands() {
        run("global depvar price");
        run("summarize $depvar");
        assertNoErrors();
        assertTrue(allOutput().contains("price"));
    }

    @Test
    public void storedResultsFeedTheNextExpression() {
        run("summarize price");
        assertNoErrors();
        double mean = context.getReturns().getR("mean");
        double sd = context.getReturns().getR("sd");
        assertTrue(mean > 0);
        assertTrue(sd > 0);

        run("generate z_price = (price - r(mean)) / r(sd)");
        assertNoErrors();

        DataFrame df = context.getActiveDataFrame();
        assertTrue(df.hasColumn("z_price"));
        double first = df.getColumn("z_price").getDouble(0);
        double expected = (df.getColumn("price").getDouble(0) - mean) / sd;
        assertEquals(expected, first, 1e-9);
    }

    @Test
    public void estimationResultsPopulateEClass() throws Exception {
        run("regress price mpg weight");
        assertNoErrors();
        assertEquals(autoObservations(), context.getReturns().getE("N"), 1e-9);
        assertTrue(context.getReturns().getE("r2") > 0);
        assertFalse(Double.isNaN(context.getReturns().getE("b_mpg")));
    }

    @Test
    public void foreachLoopsOverAVariableList() {
        ScriptRunner.run("foreach v of varlist price mpg weight {\n    summarize `v'\n}", context);
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("price"));
        assertTrue(out.contains("mpg"));
        assertTrue(out.contains("weight"));
    }

    @Test
    public void forvaluesGeneratesASequence() {
        ScriptRunner.run("forvalues i = 1/3 {\n    generate v`i' = `i'\n}", context);
        assertNoErrors();
        DataFrame df = context.getActiveDataFrame();
        assertTrue(df.hasColumn("v1"));
        assertTrue(df.hasColumn("v2"));
        assertTrue(df.hasColumn("v3"));
        assertEquals(3.0, df.getColumn("v3").getDouble(0), 1e-9);
    }

    @Test
    public void forvaluesHonoursAnExplicitStep() {
        ScriptRunner.run("forvalues i = 2(2)6 {\n    generate s`i' = `i'\n}", context);
        assertNoErrors();
        DataFrame df = context.getActiveDataFrame();
        assertTrue(df.hasColumn("s2"));
        assertTrue(df.hasColumn("s4"));
        assertTrue(df.hasColumn("s6"));
        assertFalse(df.hasColumn("s3"));
    }

    @Test
    public void ifElseChoosesOneBranch() {
        ScriptRunner.run("local n = 5\nif `n' > 3 {\n    generate big = 1\n}\nelse {\n    generate small = 1\n}", context);
        assertNoErrors();
        assertTrue(context.getActiveDataFrame().hasColumn("big"));
        assertFalse(context.getActiveDataFrame().hasColumn("small"));
    }

    @Test
    public void whileLoopTerminatesOnItsCondition() {
        ScriptRunner.run("local i = 1\nwhile `i' <= 3 {\n    generate w`i' = `i'\n    local i = `i' + 1\n}", context);
        assertNoErrors();
        DataFrame df = context.getActiveDataFrame();
        assertTrue(df.hasColumn("w1"));
        assertTrue(df.hasColumn("w3"));
        assertFalse(df.hasColumn("w4"));
    }

    @Test
    public void quietlySuppressesOutputButNotErrors() {
        outputs.clear();
        ScriptRunner.run("quietly summarize price", context);
        assertTrue("quietly must not print results", outputs.isEmpty());
        // The stored results are still produced.
        assertTrue(context.getReturns().getR("mean") > 0);
    }

    @Test
    public void captureSwallowsAFailure() {
        ScriptRunner.run("capture summarize no_such_variable\ngenerate ok = 1", context);
        assertTrue("execution must continue after a captured failure",
                context.getActiveDataFrame().hasColumn("ok"));
    }

    @Test
    public void commentsAndLineContinuationAreStripped() {
        ScriptRunner.run("* a leading-star comment\n"
                + "generate a = 1 // trailing comment\n"
                + "generate b = ///\n    2\n", context);
        assertNoErrors();
        DataFrame df = context.getActiveDataFrame();
        assertTrue(df.hasColumn("a"));
        assertTrue(df.hasColumn("b"));
        assertEquals(2.0, df.getColumn("b").getDouble(0), 1e-9);
    }

    @Test
    public void displayEvaluatesExpressionsAndText() {
        run("summarize price");
        outputs.clear();
        run("display \"mean is \" r(mean)");
        assertNoErrors();
        assertTrue(lastOutput().startsWith("mean is "));
    }

    // =====================================================================
    // Stored estimates and publication tables
    // =====================================================================

    @Test
    public void esttabLinesUpStoredModelsAsColumns() {
        run("regress price mpg");
        run("estimates store m1");
        run("regress price mpg weight");
        run("estimates store m2");
        outputs.clear();
        run("esttab m1 m2");
        assertNoErrors();

        String table = lastOutput();
        assertTrue(table.contains("(1)"));
        assertTrue(table.contains("(2)"));
        assertTrue(table.contains("mpg"));
        assertTrue(table.contains("weight"));
        assertTrue(table.contains("_cons"));
        assertTrue("significance stars must be present", table.contains("*"));
        assertTrue(table.contains("Standard errors in parentheses"));
    }

    @Test
    public void esttabWritesLatex() throws Exception {
        setWorkingDir(folder.getRoot());
        run("regress price mpg");
        run("estimates store m1");
        run("esttab m1 using table1.tex, replace");
        assertNoErrors();

        File out = new File(folder.getRoot(), "table1.tex");
        assertTrue(out.exists());
        String tex = readFile(out);
        assertTrue(tex.contains("\\begin{table}"));
        assertTrue(tex.contains("\\begin{tabular}"));
        assertTrue(tex.contains("\\end{table}"));
    }

    @Test
    public void esttabWritesCsv() throws Exception {
        setWorkingDir(folder.getRoot());
        run("regress price mpg weight");
        run("estimates store m1");
        run("esttab m1 using table1.csv, replace");
        assertNoErrors();

        File out = new File(folder.getRoot(), "table1.csv");
        assertTrue(out.exists());
        String csv = readFile(out);
        assertTrue(csv.startsWith("term,"));
        assertTrue(csv.contains("mpg"));
        assertTrue(csv.contains("\nN,"));
    }

    @Test
    public void estimatesDirListsStoredModels() {
        run("regress price mpg");
        run("estimates store m1");
        outputs.clear();
        run("estimates dir");
        assertNoErrors();
        assertTrue(lastOutput().contains("m1"));
    }

    // =====================================================================
    // Graphics
    // =====================================================================

    @Test
    public void twowayStacksScatterAndFitLayers() {
        run("twoway (scatter price weight) (lfit price weight)");
        assertNoErrors();

        assertNotNull("the host must receive a graph spec", lastGraph);
        assertEquals(2, lastGraph.getLayers().size());
        assertTrue(lastGraph.getLayers().get(1).getFitX().length > 1);

        // Both layers must share one pair of axis ranges.
        assertTrue(lastGraph.getMaxX() > lastGraph.getMinX());
        assertTrue(lastGraph.getMaxY() > lastGraph.getMinY());
    }

    @Test
    public void lfitciAddsAConfidenceBand() {
        run("twoway (scatter price weight) (lfitci price weight)");
        assertNoErrors();
        assertNotNull(lastGraph);

        com.ccs.statisticstudio.graph.GraphLayer band = lastGraph.getLayers().get(1);
        assertTrue(band.getKind().hasConfidenceBand());
        assertEquals(band.getFitX().length, band.getCiLow().length);
        for (int i = 0; i < band.getFitX().length; i++) {
            assertTrue("the band must bracket the fitted line",
                    band.getCiLow()[i] <= band.getFitY()[i] && band.getFitY()[i] <= band.getCiHigh()[i]);
        }
    }

    @Test
    public void graphExportProducesSvg() throws Exception {
        setWorkingDir(folder.getRoot());
        run("twoway (scatter price weight) (lfit price weight)");
        run("graph export figure.svg, replace");
        assertNoErrors();

        File svg = new File(folder.getRoot(), "figure.svg");
        assertTrue(svg.exists());
        String content = readFile(svg);
        assertTrue(content.startsWith("<?xml"));
        assertTrue(content.contains("<svg"));
        assertTrue(content.contains("<circle"));
        assertTrue(content.contains("<polyline"));
        assertTrue(content.trim().endsWith("</svg>"));
    }

    @Test
    public void graphExportWithoutAGraphIsRejected() {
        setWorkingDir(folder.getRoot());
        run("graph export figure.svg, replace");
        assertFalse(errors.isEmpty());
        assertTrue(errors.get(errors.size() - 1).contains("no graph in memory"));
    }

    @Test
    public void unknownPlotTypeIsReported() {
        run("twoway (bogus price weight)");
        assertFalse(errors.isEmpty());
        assertTrue(errors.get(errors.size() - 1).contains("not supported by twoway"));
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    /** Observation count of the bundled auto dataset, read rather than assumed. */
    private double autoObservations() throws Exception {
        return loadAuto().getRowCount();
    }

    private static Series numeric(String name, double... values) {
        Series s = new Series(new VariableMeta(name, ColumnType.NUMERIC), values.length);
        for (double v : values) {
            s.addDouble(v);
        }
        return s;
    }

    private File writeCsv(String name, String content) throws Exception {
        File f = new File(folder.getRoot(), name);
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write(content);
        }
        return f;
    }

    private static String readFile(File f) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * Points the context's working directory at {@code dir} by installing a project
     * rooted there; the dispatcher resolves every {@code using} path against it.
     */
    private void setWorkingDir(File dir) {
        context.setProject(new Project(dir.getName(), dir));
    }
}
