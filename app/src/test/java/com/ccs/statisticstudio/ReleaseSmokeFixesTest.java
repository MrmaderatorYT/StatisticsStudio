package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.engine.PanelSettings;
import com.ccs.statisticstudio.parser.CommandParser;
import com.ccs.statisticstudio.parser.ParsedCommand;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

/** Fixes for problems found while smoke-testing the 1.1.0 release build. */
public class ReleaseSmokeFixesTest extends CommandTestBase {

    // ---- in ranges -------------------------------------------------------------------

    @Test
    public void inRangeAcceptsFirstLastAndCountsFromTheEnd() {
        assertEquals("-6/l", CommandParser.parse("list price in -6/l").getInRange());
        assertEquals("f/10", CommandParser.parse("list price in f/10").getInRange());
        assertEquals("l", CommandParser.parse("list price in l").getInRange());
        assertEquals("-5/-1", CommandParser.parse("list price in -5 / -1").getInRange());
        assertEquals("1/5", CommandParser.parse("list price in 1/5").getInRange());
    }

    @Test
    public void inRangeIsNotLeftInTheVarlist() {
        ParsedCommand cmd = CommandParser.parse("list make price in -6/l");
        assertEquals(2, cmd.getVarList().size());
        assertEquals("price", cmd.getVarList().get(1));
    }

    @Test
    public void inRangeAfterTheIfConditionIsSeparated() {
        ParsedCommand cmd = CommandParser.parse("list make if foreign == 1 in 1/60");
        assertEquals("foreign == 1", cmd.getIfCondition());
        assertEquals("1/60", cmd.getInRange());
    }

    @Test
    public void wordsStartingWithFOrLAndQuotedTextAreNotRanges() {
        assertNull(CommandParser.parse("display \"made in l\"").getInRange());
        assertNull(CommandParser.parse("list make if make == \"in 5\"").getInRange());
        assertNull(CommandParser.parse("list length in_house").getInRange());
    }

    // ---- list ------------------------------------------------------------------------

    @Test
    public void listLastObservationsKeepsDatasetNumbers() {
        int n = df().getRowCount();
        run("list make price in -3/l");
        assertTrue(errors().toString(), errors().isEmpty());
        String out = allOutput();
        assertTrue(out, out.contains(String.format("%4d |", n)));
        assertTrue(out, out.contains(String.format("%4d |", n - 2)));
        assertFalse(out, out.contains(String.format("%4d |", n - 3)));
    }

    @Test
    public void listWithARangeInTheMiddleNumbersFromTheRangeStart() {
        run("list price in 20/22");
        String out = allOutput();
        assertTrue(out, out.contains("  20 |"));
        assertTrue(out, out.contains("  22 |"));
        assertFalse(out, out.contains("   1 |"));
    }

    @Test
    public void listHonoursIfAndKeepsOriginalNumbers() {
        run("list make if foreign == 1");
        assertTrue(errors().toString(), errors().isEmpty());
        String out = allOutput();
        // The first foreign car is not the first observation.
        assertFalse(out, out.contains("   1 |"));
        int lines = 0;
        for (String line : out.split("\n")) if (line.matches("\\s*\\d+ \\|.*")) lines++;
        int foreign = 0;
        for (int i = 0; i < df().getRowCount(); i++) {
            if (df().getColumn("foreign").getDouble(i) == 1.0) foreign++;
        }
        assertEquals(foreign, lines);
    }

    @Test
    public void listOfAnUnknownVariableIsAnError() {
        run("list price nosuchvar");
        assertEquals(1, errors().size());
        assertTrue(errors().get(0), errors().get(0).contains("variable nosuchvar not found"));
    }

    @Test
    public void listWithoutQualifiersStillShowsTheFirstTen() {
        run("list price");
        int lines = 0;
        for (String line : allOutput().split("\n")) if (line.matches("\\s*\\d+ \\|.*")) lines++;
        assertEquals(10, lines);
    }

    @Test
    public void listUnderByCountsTheRangeWithinEachGroup() {
        run("sort foreign");
        int firstForeign = -1;
        for (int i = 0; i < df().getRowCount(); i++) {
            if (df().getColumn("foreign").getDouble(i) == 1.0) { firstForeign = i; break; }
        }
        clearMessages();
        run("by foreign: list price in 1/2");
        assertTrue(errors().toString(), errors().isEmpty());
        String out = allOutput();
        assertTrue(out, out.contains("   1 |"));
        assertTrue(out, out.contains("   2 |"));
        assertTrue(out, out.contains(String.format("%4d |", firstForeign + 1)));
        assertTrue(out, out.contains(String.format("%4d |", firstForeign + 2)));
        assertFalse(out, out.contains("   3 |"));
    }

    @Test
    public void underByUnderscoreNInTheConditionCountsWithinTheGroup() {
        run("sort foreign");
        int firstForeign = -1;
        for (int i = 0; i < df().getRowCount(); i++) {
            if (df().getColumn("foreign").getDouble(i) == 1.0) { firstForeign = i; break; }
        }
        clearMessages();
        run("by foreign: list make if _n == 1");
        String out = allOutput();
        assertTrue(out, out.contains("   1 |"));
        assertTrue(out, out.contains(String.format("%4d |", firstForeign + 1)));
    }

    @Test
    public void aRangeReachingPastTheDataIsAnError() {
        int n = df().getRowCount();
        run("list price in " + (n - 3) + "/" + (n + 20));
        assertEquals(1, errors().size());
        assertTrue(errors().get(0), errors().get(0).contains("r(198)"));
    }

    @Test
    public void strippingKeepsTheSpacingOfTheRest() {
        assertEquals("twoway (scatter mpg weight, title(\"A  B\"))",
                CommandParser.stripSampleQualifiers("twoway (scatter mpg weight, title(\"A  B\")) in 1/20"));
    }

    @Test
    public void listWithNoQualifyingObservationsPrintsNothing() {
        run("list price if foreign == 5");
        assertTrue(errors().toString(), errors().isEmpty());
        assertFalse(allOutput(), allOutput().contains("|"));
    }

    @Test
    public void outOfRangeObservationNumbersAreAnError() {
        int n = df().getRowCount();
        for (String q : new String[]{"in 0", "in " + (n + 1), "in -" + (n + 5), "in -" + (n + 5) + "/-" + (n + 1)}) {
            clearMessages();
            run("list price " + q);
            assertEquals(q, 1, errors().size());
            assertTrue(q + ": " + errors().get(0), errors().get(0).contains("r(198)"));
        }
        clearMessages();
        run("list price in -" + n + "/-" + n);
        assertTrue(errors().toString(), errors().isEmpty());
        assertTrue(allOutput(), allOutput().contains("   1 |"));
    }

    @Test
    public void inInsideASubplotsOptionsIsTitleText() {
        assertNull(CommandParser.parse("twoway (line mpg weight, ytitle(Fuel use in l))").getInRange());
        assertNull(CommandParser.parse("twoway (scatter mpg weight, title(Change in -5 to 5))").getInRange());
        assertEquals("1/10", CommandParser.parse("twoway (scatter mpg weight in 1/10, title(x))").getInRange());
    }

    @Test
    public void strippingQualifiersFollowsTheParser() {
        assertEquals("summarize price", CommandParser.stripSampleQualifiers("summarize price in 1 / 40"));
        assertEquals("summarize price", CommandParser.stripSampleQualifiers("summarize price in f/-5"));
        assertEquals("summarize price, detail",
                CommandParser.stripSampleQualifiers("summarize price if foreign in -5/l, detail"));
        assertEquals("twoway (line mpg weight, ytitle(Fuel use in l))",
                CommandParser.stripSampleQualifiers("twoway (line mpg weight, ytitle(Fuel use in l)) in 1/20"));
    }

    @Test
    public void graphTwowayAppliesTheRangeOnce() {
        int n = df().getRowCount();
        run("graph twoway scatter mpg weight in 60/l");
        assertTrue(errors().toString(), errors().isEmpty());
        clearMessages();
        run("graph twoway scatter mpg weight in -10/-5");
        assertTrue(errors().toString(), errors().isEmpty());
        assertTrue(n > 60);
    }

    // ---- tsset / xtset ---------------------------------------------------------------

    @Test
    public void xtsetAfterTssetSaysTheDataAreNotAPanel() {
        run("generate t = _n");
        run("tsset t");
        clearMessages();
        run("xtset");
        assertEquals(1, errors().size());
        assertTrue(errors().get(0), errors().get(0).contains("data are not xtset"));
        assertFalse(errors().get(0), errors().get(0).contains("null"));
    }

    @Test
    public void xtregAfterTssetDoesNotMentionNull() {
        run("generate t = _n");
        run("tsset t");
        clearMessages();
        run("xtreg price mpg, fe");
        assertEquals(1, errors().size());
        assertFalse(errors().get(0), errors().get(0).contains("null"));
    }

    @Test
    public void clearForgetsTheTimeSeriesDeclaration() {
        run("generate t = _n");
        run("tsset t");
        run("clear");
        assertNull(context().getPanelSettings());
    }

    @Test
    public void bundledTimeSeriesAndPanelDataArriveDeclared() {
        CommandDispatcher.declareSampleStructure("tsmacro", context());
        PanelSettings ts = context().getPanelSettings();
        assertNull(ts.getPanelVar());
        assertEquals("t", ts.getTimeVar());

        CommandDispatcher.declareSampleStructure("nlsw_panel", context());
        PanelSettings xt = context().getPanelSettings();
        assertEquals("idcode", xt.getPanelVar());
        assertEquals("year", xt.getTimeVar());
    }

    @Test
    public void arimaRunsOnTsmacroWithoutAnExplicitTsset() throws Exception {
        File f = new File("src/main/assets/tsmacro.csv");
        if (!f.exists()) f = new File("app/src/main/assets/tsmacro.csv");
        try (InputStream is = new FileInputStream(f)) {
            DataFrame df = CsvManager.loadFromStream(is, "tsmacro");
            context().loadDataFrame(df);
        }
        CommandDispatcher.declareSampleStructure("tsmacro", context());
        clearMessages();
        run("arima growth, ar(1)");
        assertTrue(errors().toString(), errors().isEmpty());
    }

    @Test
    public void restoreBringsBackTheDeclarationWithTheData() {
        run("generate t = _n");
        run("tsset t");
        run("preserve");
        run("clear");
        assertNull(context().getPanelSettings());
        run("restore");
        assertEquals("t", context().getPanelSettings().getTimeVar());
    }

    @Test
    public void importDelimitedForgetsTheOldDeclaration() throws Exception {
        File csv = new File(tempDir(), "small.csv");
        java.nio.file.Files.write(csv.toPath(), "y,x\n1,2\n3,4\n".getBytes("UTF-8"));
        run("generate t = _n");
        run("tsset t");
        clearMessages();
        run("import delimited \"" + csv.getAbsolutePath() + "\", clear");
        assertTrue(errors().toString(), errors().isEmpty());
        assertNull(context().getPanelSettings());
    }

    // ---- margins ---------------------------------------------------------------------

    @Test
    public void marginsAfterLogitReportsOimNotOls() {
        run("logit foreign price mpg");
        clearMessages();
        run("margins, dydx(*)");
        String out = allOutput();
        assertTrue(out, out.contains("Model VCE: OIM"));
    }

    @Test
    public void marginsAfterRegressStillReportsOls() {
        run("regress price mpg weight");
        clearMessages();
        run("margins, dydx(*)");
        assertTrue(allOutput(), allOutput().contains("Model VCE: OLS"));
    }

    @Test
    public void marginsAfterBootstrapReportsBootstrap() {
        run("set seed 1");
        run("bootstrap, reps(5) nodots: regress price mpg weight");
        clearMessages();
        run("margins, dydx(*)");
        assertTrue(allOutput(), allOutput().contains("Model VCE: Bootstrap"));
    }

    @Test
    public void marginsAfterRobustRegressReportsRobust() {
        run("regress price mpg weight, robust");
        clearMessages();
        run("margins, dydx(*)");
        assertTrue(allOutput(), allOutput().contains("Model VCE: Robust"));
    }
}
