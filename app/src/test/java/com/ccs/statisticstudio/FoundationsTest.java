package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.MacroManager;
import com.ccs.statisticstudio.ui.CellEditHistory;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;

/**
 * Unit coverage of the building blocks the new commands rest on: the missing-value
 * encoding, macro expansion, expression evaluation, factor-variable expansion, the
 * numerical helpers, and the Data Browser's undo stack.
 */
public class FoundationsTest {

    private DataFrame df;

    @Before
    public void setUp() {
        df = new DataFrame("fixture");

        Series price = new Series(new VariableMeta("price", ColumnType.NUMERIC), 4);
        price.addDouble(100);
        price.addDouble(200);
        price.addDouble(StatMissingValue.SYSTEM);
        price.addDouble(400);
        df.addColumn(price);

        Series group = new Series(new VariableMeta("group", ColumnType.INTEGER), 4);
        group.addDouble(1);
        group.addDouble(2);
        group.addDouble(1);
        group.addDouble(3);
        df.addColumn(group);

        Series make = new Series(new VariableMeta("make", ColumnType.STRING), 4);
        make.addString("Volvo");
        make.addString("Ford");
        make.addString("Volvo");
        make.addString("BMW");
        df.addColumn(make);

        df.setRowCount(4);
    }

    // =====================================================================
    // Missing values
    // =====================================================================

    @Test
    public void systemMissingIsIndistinguishableFromCanonicalNaN() {
        assertTrue(StatMissingValue.isMissing(StatMissingValue.SYSTEM));
        assertTrue(StatMissingValue.isMissing(Double.NaN));
        assertEquals(".", StatMissingValue.format(Double.NaN));
        assertEquals(-1, StatMissingValue.letterIndexOf(Double.NaN));
    }

    @Test
    public void extendedMissingValuesCarryTheirLetter() {
        for (int i = 0; i < 26; i++) {
            double v = StatMissingValue.of(i);
            assertTrue("extended missing must still be NaN", StatMissingValue.isMissing(v));
            assertEquals(i, StatMissingValue.letterIndexOf(v));
            assertEquals("." + (char) ('a' + i), StatMissingValue.format(v));
        }
    }

    @Test
    public void arithmeticOnAnExtendedMissingCollapsesToSystemMissing() {
        // Stata's semantics: an operation involving any missing value yields plain
        // missing, losing the extended letter. The evaluator enforces this explicitly
        // rather than relying on how a particular JVM propagates NaN payloads.
        Series ext = new Series(new VariableMeta("ext", ColumnType.NUMERIC), 1);
        ext.addDouble(StatMissingValue.of(3)); // .d
        DataFrame frame = new DataFrame("one");
        frame.addColumn(ext);
        frame.setRowCount(1);

        double result = ExpressionEvaluator.evaluateForRow("ext + 1", frame, 0);
        assertTrue(StatMissingValue.isMissing(result));
        assertEquals(".", StatMissingValue.format(result));
    }

    @Test
    public void missingValuesParseFromTheirTextForm() {
        assertEquals(-1, StatMissingValue.letterIndexOf(StatMissingValue.parse(".")));
        assertEquals(0, StatMissingValue.letterIndexOf(StatMissingValue.parse(".a")));
        assertEquals(25, StatMissingValue.letterIndexOf(StatMissingValue.parse(".z")));
        assertNull(StatMissingValue.parse("12"));
        assertNull(StatMissingValue.parse("abc"));
    }

    @Test
    public void integerStorageRangesDecodeToTheRightCodes() {
        assertEquals(100.0, StatMissingValue.decodeByte(100), 1e-9);
        assertEquals(".", StatMissingValue.format(StatMissingValue.decodeByte(101)));
        assertEquals(".a", StatMissingValue.format(StatMissingValue.decodeByte(102)));
        assertEquals(".z", StatMissingValue.format(StatMissingValue.decodeByte(127)));

        assertEquals(32740.0, StatMissingValue.decodeInt(32740), 1e-9);
        assertEquals(".", StatMissingValue.format(StatMissingValue.decodeInt(32741)));
        assertEquals(2147483620.0, StatMissingValue.decodeLong(2147483620L), 1e-9);
        assertEquals(".", StatMissingValue.format(StatMissingValue.decodeLong(2147483621L)));
    }

    @Test
    public void seriesRendersMissingValuesTheWayStataPrintsThem() {
        Series s = new Series(new VariableMeta("x", ColumnType.NUMERIC), 3);
        s.addDouble(1.5);
        s.addDouble(StatMissingValue.SYSTEM);
        s.addDouble(StatMissingValue.of(1));
        assertEquals(".", s.getString(1));
        assertEquals(".b", s.getString(2));
    }

    // =====================================================================
    // Macros
    // =====================================================================

    @Test
    public void localMacrosExpandAndRespectScope() {
        MacroManager macros = new MacroManager();
        macros.setLocal("vars", "price mpg");
        assertEquals("summarize price mpg", macros.expand("summarize `vars'"));

        macros.pushScope();
        macros.setLocal("vars", "weight");
        assertEquals("summarize weight", macros.expand("summarize `vars'"));
        macros.popScope();
        assertEquals("summarize price mpg", macros.expand("summarize `vars'"));
    }

    @Test
    public void undefinedMacrosExpandToNothing() {
        MacroManager macros = new MacroManager();
        assertEquals("summarize ", macros.expand("summarize `nosuch'"));
        assertEquals("use ", macros.expand("use $nosuch"));
    }

    @Test
    public void globalMacrosUseBothDollarForms() {
        MacroManager macros = new MacroManager();
        macros.setGlobal("path", "/sdcard/data");
        assertEquals("cd /sdcard/data", macros.expand("cd $path"));
        assertEquals("cd /sdcard/data/raw", macros.expand("cd ${path}/raw"));
    }

    @Test
    public void nestedMacroReferencesResolve() {
        MacroManager macros = new MacroManager();
        macros.setLocal("i", "2");
        macros.setLocal("var2", "weight");
        assertEquals("summarize weight", macros.expand("summarize `var`i''"));
    }

    @Test
    public void equalsFormEvaluatesAnExpression() {
        MacroManager macros = new MacroManager();
        macros.setExpressionResolver(exp -> ExpressionEvaluator.evaluateScalar(exp, df, null));
        assertEquals("4", macros.expand("`=2+2'"));
    }

    @Test
    public void macroNumbersDropTrailingZeros() {
        assertEquals("3", MacroManager.formatMacroNumber(3.0));
        assertEquals("-7", MacroManager.formatMacroNumber(-7.0));
        assertEquals("2.5", MacroManager.formatMacroNumber(2.5));
        assertEquals(".", MacroManager.formatMacroNumber(Double.NaN));
    }

    // =====================================================================
    // Expressions
    // =====================================================================

    @Test
    public void arithmeticRespectsPrecedenceAndParentheses() {
        assertEquals(14.0, ExpressionEvaluator.evaluateForRow("2 + 3 * 4", df, 0), 1e-9);
        assertEquals(20.0, ExpressionEvaluator.evaluateForRow("(2 + 3) * 4", df, 0), 1e-9);
        assertEquals(-5.0, ExpressionEvaluator.evaluateForRow("-5", df, 0), 1e-9);
        assertEquals(8.0, ExpressionEvaluator.evaluateForRow("2^3", df, 0), 1e-9);
    }

    @Test
    public void scientificNotationIsNotSplitAtItsExponentSign() {
        assertEquals(1e-5, ExpressionEvaluator.evaluateForRow("1e-5", df, 0), 1e-15);
        assertEquals(150.0, ExpressionEvaluator.evaluateForRow("2e2 - 50", df, 0), 1e-9);
    }

    @Test
    public void arithmeticOnMissingYieldsMissing() {
        double v = ExpressionEvaluator.evaluateForRow("price + 1", df, 2);
        assertTrue(StatMissingValue.isMissing(v));
    }

    @Test
    public void missingSortsAboveEveryNumberInComparisons() {
        // Stata's documented behaviour, and the classic trap in "keep if x > 1000".
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("price > 1000", df, 2), 1e-9);
        assertEquals(0.0, ExpressionEvaluator.evaluateForRow("price < 1000", df, 2), 1e-9);
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("price == .", df, 2), 1e-9);
        assertEquals(0.0, ExpressionEvaluator.evaluateForRow("price == .", df, 0), 1e-9);
    }

    @Test
    public void stringComparisonsWork() {
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("make == \"Volvo\"", df, 0), 1e-9);
        assertEquals(0.0, ExpressionEvaluator.evaluateForRow("make == \"Volvo\"", df, 1), 1e-9);
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("make != \"Volvo\"", df, 1), 1e-9);
    }

    @Test
    public void logicalConnectivesAndNegationWork() {
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("group == 1 & make == \"Volvo\"", df, 0), 1e-9);
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("group == 9 | make == \"Ford\"", df, 1), 1e-9);
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("!(group == 2)", df, 0), 1e-9);
    }

    @Test
    public void statisticalFunctionsAreAvailable() {
        assertEquals(0.5, ExpressionEvaluator.evaluateForRow("normal(0)", df, 0), 1e-9);
        assertEquals(0.0, ExpressionEvaluator.evaluateForRow("invnormal(0.5)", df, 0), 1e-7);
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("inrange(5, 1, 10)", df, 0), 1e-9);
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("inlist(2, 1, 2, 3)", df, 0), 1e-9);
        assertEquals(2.0, ExpressionEvaluator.evaluateForRow("mod(7, 5)", df, 0), 1e-9);
        assertEquals(7.0, ExpressionEvaluator.evaluateForRow("max(3, 7, 5)", df, 0), 1e-9);
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("missing(price)", df, 2), 1e-9);
    }

    @Test
    public void observationCountersResolve() {
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("_n", df, 0), 1e-9);
        assertEquals(3.0, ExpressionEvaluator.evaluateForRow("_n", df, 2), 1e-9);
        assertEquals(4.0, ExpressionEvaluator.evaluateForRow("_N", df, 0), 1e-9);
    }

    // =====================================================================
    // Factor variables
    // =====================================================================

    @Test
    public void factorNotationIsRecognised() {
        assertTrue(DesignMatrix.isFactorNotation("i.group"));
        assertTrue(DesignMatrix.isFactorNotation("c.age"));
        assertTrue(DesignMatrix.isFactorNotation("2b.group"));
        assertTrue(DesignMatrix.isFactorNotation("c.a#c.b"));
        assertFalse(DesignMatrix.isFactorNotation("price"));
        assertFalse(DesignMatrix.isFactorNotation("gear_ratio"));
    }

    @Test
    public void indicatorsOmitTheBaseLevel() {
        DesignMatrix dm = DesignMatrix.build(df, Arrays.asList("i.group"), null);
        // group takes 1, 2, 3; level 1 is the base, so two indicators remain.
        assertEquals(2, dm.getColumnCount());
        assertEquals(Arrays.asList("2.group", "3.group"), dm.getColumnNames());

        // Rows 0 and 2 hold group == 1, so both indicators are 0 there.
        assertEquals(0.0, dm.getColumns().get(0)[0], 1e-9);
        assertEquals(1.0, dm.getColumns().get(0)[1], 1e-9);
        assertEquals(0.0, dm.getColumns().get(1)[1], 1e-9);
        assertEquals(1.0, dm.getColumns().get(1)[3], 1e-9);
    }

    @Test
    public void anExplicitBaseLevelIsHonoured() {
        DesignMatrix dm = DesignMatrix.build(df, Arrays.asList("2b.group"), null);
        assertEquals(Arrays.asList("1.group", "3.group"), dm.getColumnNames());
    }

    @Test
    public void theLayoutCarriesHeaderAndBaseRows() {
        DesignMatrix dm = DesignMatrix.build(df, Arrays.asList("i.group"), null);
        boolean sawHeader = false;
        boolean sawBase = false;
        for (DesignMatrix.CoefRow row : dm.getLayout()) {
            if (row.isHeader) sawHeader = true;
            if (row.isBase) sawBase = true;
        }
        assertTrue("a factor block needs a header row", sawHeader);
        assertTrue("the omitted level needs a (base) row", sawBase);
    }

    @Test
    public void listwiseDeletionDropsIncompleteObservations() {
        DesignMatrix dm = DesignMatrix.build(df, Arrays.asList("group"), "price");
        // Observation 3 has a missing price and is dropped.
        assertEquals(3, dm.getRowCount());
        assertEquals(0, dm.getRowIndices()[0]);
        assertEquals(1, dm.getRowIndices()[1]);
        assertEquals(3, dm.getRowIndices()[2]);
    }

    // =====================================================================
    // Numerical helpers
    // =====================================================================

    @Test
    public void normalDistributionHelpersAreAccurate() {
        assertEquals(0.5, LinAlg.normalCdf(0.0), 1e-12);
        assertEquals(0.9772498680518208, LinAlg.normalCdf(2.0), 1e-10);
        assertEquals(0.3989422804014327, LinAlg.normalPdf(0.0), 1e-12);
        assertEquals(1.959963984540054, LinAlg.normalInverseCdf(0.975), 1e-8);
        assertEquals(0.05, LinAlg.normalTwoSidedPval(1.959963984540054), 1e-8);
    }

    @Test
    public void inverseNormalRoundTripsThroughTheCdf() {
        for (double p : new double[]{0.001, 0.01, 0.1, 0.25, 0.5, 0.75, 0.9, 0.99, 0.999}) {
            double z = LinAlg.normalInverseCdf(p);
            assertEquals("round trip at p=" + p, p, LinAlg.normalCdf(z), 1e-9);
        }
    }

    @Test
    public void matrixInversionRecoversTheIdentity() {
        double[][] a = {{4, 7, 2}, {3, 6, 1}, {2, 5, 3}};
        double[][] inv = LinAlg.invert(a);
        assertNotNull(inv);
        double[][] product = LinAlg.multiply(a, inv);
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                assertEquals((i == j) ? 1.0 : 0.0, product[i][j], 1e-9);
            }
        }
    }

    @Test
    public void singularMatricesAreReportedRatherThanGuessed() {
        double[][] singular = {{1, 2}, {2, 4}};
        assertNull(LinAlg.invert(singular));
        // The pseudo-inverse still produces something usable for the Hausman statistic.
        assertNotNull(LinAlg.pseudoInvertSymmetric(singular));
    }

    // =====================================================================
    // Data Browser undo/redo
    // =====================================================================

    @Test
    public void cellEditsCanBeUndoneAndRedone() {
        CellEditHistory history = new CellEditHistory();
        Series price = df.getColumn("price");

        assertFalse(history.canUndo());
        assertNotNull(history.setNumeric(price, 0, 999.0));
        assertEquals(999.0, price.getDouble(0), 1e-9);
        assertTrue(history.canUndo());

        history.undo();
        assertEquals(100.0, price.getDouble(0), 1e-9);
        assertTrue(history.canRedo());

        history.redo();
        assertEquals(999.0, price.getDouble(0), 1e-9);
    }

    @Test
    public void aNoOpEditIsNotRecorded() {
        CellEditHistory history = new CellEditHistory();
        Series price = df.getColumn("price");
        assertNull(history.setNumeric(price, 0, 100.0));
        assertFalse(history.canUndo());
    }

    @Test
    public void aFreshEditDiscardsTheRedoStack() {
        CellEditHistory history = new CellEditHistory();
        Series price = df.getColumn("price");

        history.setNumeric(price, 0, 111.0);
        history.undo();
        assertTrue(history.canRedo());

        history.setNumeric(price, 1, 222.0);
        assertFalse("a new edit invalidates what was undone", history.canRedo());
        assertEquals(100.0, price.getDouble(0), 1e-9);
        assertEquals(222.0, price.getDouble(1), 1e-9);
    }

    @Test
    public void stringCellsUndoToo() {
        CellEditHistory history = new CellEditHistory();
        Series make = df.getColumn("make");
        history.setText(make, 0, "Saab");
        assertEquals("Saab", make.getString(0));
        history.undo();
        assertEquals("Volvo", make.getString(0));
    }

    @Test
    public void missingValuesSurviveTheUndoStack() {
        CellEditHistory history = new CellEditHistory();
        Series price = df.getColumn("price");

        history.setNumeric(price, 0, StatMissingValue.SYSTEM);
        assertTrue(StatMissingValue.isMissing(price.getDouble(0)));
        history.undo();
        assertEquals(100.0, price.getDouble(0), 1e-9);
    }
}
