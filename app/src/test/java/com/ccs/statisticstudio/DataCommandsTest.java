package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import org.junit.Test;

import java.io.File;
import java.util.List;

/**
 * Data-management commands: {@code import}/{@code export}, {@code rename},
 * {@code order}, {@code count}, {@code recode}, {@code destring}/{@code tostring},
 * {@code duplicates}, {@code gsort}, {@code format} and the observation-dropping forms
 * of {@code drop}/{@code keep}.
 */
public class DataCommandsTest extends CommandTestBase {

    /** Foreign cars in the bundled {@code auto} dataset. */
    private static final int FOREIGN_CARS = 21;

    // ---- import / export -------------------------------------------------

    @Test
    public void exportThenImportRoundTripsTheData() throws Exception {
        File out = new File(tempDir(), "roundtrip.csv");
        run("export delimited \"" + out.getAbsolutePath() + "\", replace");
        assertNoErrors();
        assertTrue("export must create the file", out.exists());

        int obsBefore = df().getRowCount();
        int varsBefore = df().getColumnCount();

        run("clear");
        run("import delimited \"" + out.getAbsolutePath() + "\", clear");
        assertNoErrors();
        assertEquals(obsBefore, df().getRowCount());
        assertEquals(varsBefore, df().getColumnCount());
        assertEquals(4099.0, df().getColumn("price").getDouble(0), 1e-9);
    }

    @Test
    public void importRefusesToDiscardDataWithoutClear() throws Exception {
        File out = new File(tempDir(), "guard.csv");
        run("export delimited \"" + out.getAbsolutePath() + "\", replace");
        clearMessages();
        run("import delimited \"" + out.getAbsolutePath() + "\"");
        assertErrorContains("r(4)");
    }

    @Test
    public void exportRefusesToOverwriteWithoutReplace() throws Exception {
        File out = new File(tempDir(), "twice.csv");
        run("export delimited \"" + out.getAbsolutePath() + "\", replace");
        clearMessages();
        run("export delimited \"" + out.getAbsolutePath() + "\"");
        assertErrorContains("r(602)");
    }

    @Test
    public void importReadsASemicolonDelimitedFile() throws Exception {
        File out = new File(tempDir(), "semi.csv");
        writeText(out, "id;score\n1;10\n2;20\n");
        run("clear");
        run("import delimited \"" + out.getAbsolutePath() + "\", delimiter(\";\") clear");
        assertNoErrors();
        assertEquals(2, df().getRowCount());
        assertEquals(20.0, df().getColumn("score").getDouble(1), 1e-9);
    }

    // ---- rename / order --------------------------------------------------

    @Test
    public void renameKeepsThePositionOfTheVariable() {
        int position = df().getColumnNames().indexOf("mpg");
        run("rename mpg mileage");
        assertNoErrors();
        assertFalse(df().hasColumn("mpg"));
        assertTrue(df().hasColumn("mileage"));
        assertEquals(position, df().getColumnNames().indexOf("mileage"));
    }

    @Test
    public void renameRejectsAnExistingName() {
        run("rename mpg price");
        assertErrorContains("r(110)");
    }

    @Test
    public void orderMovesVariablesToTheFront() {
        run("order weight price");
        assertNoErrors();
        List<String> names = df().getColumnNames();
        assertEquals("weight", names.get(0));
        assertEquals("price", names.get(1));
    }

    @Test
    public void orderAfterPlacesVariablesBehindTheAnchor() {
        run("order weight, after(make)");
        assertNoErrors();
        List<String> names = df().getColumnNames();
        assertEquals("make", names.get(0));
        assertEquals("weight", names.get(1));
    }

    // ---- count -----------------------------------------------------------

    @Test
    public void countReportsTheWholeDatasetAndTheIfSample() {
        int obs = df().getRowCount();
        run("count");
        assertNoErrors();
        assertEquals(obs, context().getReturns().getR("N"), 1e-9);

        run("count if foreign == 1");
        assertNoErrors();
        assertEquals(FOREIGN_CARS, context().getReturns().getR("N"), 1e-9);
    }

    @Test
    public void countRespectsAnInRange() {
        run("count in 1/10");
        assertNoErrors();
        assertEquals(10.0, context().getReturns().getR("N"), 1e-9);
    }

    // ---- drop / keep on observations -------------------------------------

    @Test
    public void dropIfRemovesObservationsNotVariables() {
        int before = df().getRowCount();
        run("drop if foreign == 1");
        assertNoErrors();
        assertEquals(before - FOREIGN_CARS, df().getRowCount());
        assertTrue("dropping observations must leave the variables alone",
                df().hasColumn("foreign"));
    }

    @Test
    public void keepIfKeepsOnlyTheMatchingObservations() {
        run("keep if foreign == 1");
        assertNoErrors();
        assertEquals(FOREIGN_CARS, df().getRowCount());
    }

    @Test
    public void dropRefusesToMixVariablesAndObservations() {
        run("drop price if foreign == 1");
        assertErrorContains("r(198)");
    }

    @Test
    public void dropAcceptsAWildcardVariableList() {
        run("drop g*");
        assertNoErrors();
        assertFalse(df().hasColumn("gear_ratio"));
        assertTrue(df().hasColumn("price"));
    }

    // ---- recode ----------------------------------------------------------

    @Test
    public void recodeMapsRangesAndMissing() {
        run("recode rep78 (1 2 = 1) (3 = 2) (4 5 = 3) (missing = 9)");
        assertNoErrors();
        Series rep = df().getColumn("rep78");
        for (int i = 0; i < df().getRowCount(); i++) {
            double v = rep.getDouble(i);
            assertTrue("recode must leave only the target values, saw " + v,
                    v == 1.0 || v == 2.0 || v == 3.0 || v == 9.0);
        }
    }

    @Test
    public void recodeGenerateLeavesTheSourceIntact() {
        double original = df().getColumn("rep78").getDouble(0);
        run("recode rep78 (3 = 30), generate(rep_new)");
        assertNoErrors();
        assertEquals(original, df().getColumn("rep78").getDouble(0), 1e-9);
        assertTrue(df().hasColumn("rep_new"));
    }

    // ---- destring / tostring ---------------------------------------------

    @Test
    public void destringConvertsAStringColumnInPlaceAndKeepsItsPosition() {
        run("tostring price, generate(price_s)");
        assertNoErrors();
        assertFalse(df().getColumn("price_s").isNumeric());

        int position = df().getColumnNames().indexOf("price_s");
        run("destring price_s, replace");
        assertNoErrors();
        assertTrue(df().getColumn("price_s").isNumeric());
        assertEquals(position, df().getColumnNames().indexOf("price_s"));
        assertEquals(4099.0, df().getColumn("price_s").getDouble(0), 1e-9);
    }

    @Test
    public void destringRefusesNonNumericTextWithoutForce() {
        run("destring make, replace");
        assertErrorContains("r(109)");
    }

    @Test
    public void destringIgnoreStripsTheNuisanceCharacters() throws Exception {
        File out = new File(tempDir(), "money.csv");
        writeText(out, "label,amount\na,\"$1,200\"\nb,\"$3,400\"\n");
        run("clear");
        run("import delimited \"" + out.getAbsolutePath() + "\", clear");
        run("destring amount, replace ignore(\"$,\")");
        assertNoErrors();
        assertEquals(1200.0, df().getColumn("amount").getDouble(0), 1e-9);
    }

    // ---- duplicates ------------------------------------------------------

    @Test
    public void duplicatesDropRemovesRepeatedRows() {
        run("keep make price");
        run("duplicates report");
        assertNoErrors();

        int before = df().getRowCount();
        run("duplicates drop rep78");
        // rep78 was dropped by the keep above, so this must fail rather than guess.
        assertErrorContains("r(111)");
        assertEquals(before, df().getRowCount());
    }

    @Test
    public void duplicatesDropCollapsesToTheDistinctKeys() {
        run("duplicates drop foreign, force");
        assertNoErrors();
        assertEquals("foreign takes two values, so two observations must remain",
                2, df().getRowCount());
    }

    @Test
    public void duplicatesTagCountsTheSurplusCopies() {
        run("duplicates tag foreign, generate(dup)");
        assertNoErrors();
        Series dup = df().getColumn("dup");
        assertNotNull(dup);
        // Every observation carries the number of other rows sharing its key, so the
        // value must be one of the two group sizes minus one.
        int obs = df().getRowCount();
        double domestic = obs - FOREIGN_CARS - 1.0;
        double foreignSiblings = FOREIGN_CARS - 1.0;
        double first = dup.getDouble(0);
        assertTrue("tag must record the number of other copies, saw " + first,
                first == domestic || first == foreignSiblings);
    }

    // ---- gsort -----------------------------------------------------------

    @Test
    public void gsortSortsDescendingWithALeadingMinus() {
        run("gsort -price");
        assertNoErrors();
        Series price = df().getColumn("price");
        assertTrue(price.getDouble(0) >= price.getDouble(1));
        assertEquals(15906.0, price.getDouble(0), 1e-9);
    }

    @Test
    public void sortIsStableAcrossSeveralKeys() {
        run("sort foreign price");
        assertNoErrors();
        Series foreign = df().getColumn("foreign");
        Series price = df().getColumn("price");
        for (int i = 1; i < df().getRowCount(); i++) {
            if (foreign.getDouble(i) == foreign.getDouble(i - 1)) {
                assertTrue("prices must ascend inside a foreign group",
                        price.getDouble(i) >= price.getDouble(i - 1));
            }
        }
    }

    // ---- format ----------------------------------------------------------

    @Test
    public void formatSetsTheDisplayFormat() {
        run("format price %9.2f");
        assertNoErrors();
        assertEquals("%9.2f", df().getColumn("price").getMeta().getFormat());
    }

    @Test
    public void formatRejectsAStringFormatForANumericVariable() {
        run("format price %-15s");
        assertErrorContains("r(120)");
    }

    // ---- codebook / inspect / notes --------------------------------------

    @Test
    public void codebookDescribesNumericAndStringVariables() {
        run("codebook price make");
        assertNoErrors();
        String out = lastOutput();
        assertTrue(out.contains("price"));
        assertTrue(out.contains("unique values"));
    }

    @Test
    public void inspectReportsTheIntegerBreakdown() {
        run("inspect rep78");
        assertNoErrors();
        assertTrue(lastOutput().contains("Negative"));
        assertTrue(lastOutput().contains("Missing"));
    }

    @Test
    public void notesAreStoredAndListed() {
        run("notes: cleaned on 2026-09-05");
        assertNoErrors();
        run("notes");
        assertTrue(lastOutput().contains("cleaned on 2026-09-05"));
    }

    // ---- preserve / restore ---------------------------------------------

    @Test
    public void restorePutsBackThePreservedData() {
        int before = df().getRowCount();
        run("preserve");
        run("drop if foreign == 1");
        assertEquals(before - FOREIGN_CARS, df().getRowCount());
        run("restore");
        assertNoErrors();
        assertEquals(before, df().getRowCount());
    }

    @Test
    public void restoreWithoutPreserveIsAnError() {
        run("restore");
        assertErrorContains("r(621)");
    }

    // ---- assert ----------------------------------------------------------

    @Test
    public void assertPassesOnATrueConditionAndFailsOnAFalseOne() {
        run("assert price > 0");
        assertNoErrors();
        clearMessages();
        run("assert price > 100000");
        assertErrorContains("r(9)");
    }

    @Test
    public void assertKeepsQualifierWordsInsideAString() {
        // " in " inside the literal is text, not the in qualifier.
        run("assert make != \"Fiat in red\"");
        assertNoErrors();
        run("assert make != \"Fiat in red\" in 1/10");
        assertNoErrors();
    }

    @Test
    public void assertHonoursItsIfQualifier() {
        run("assert foreign == 1 if foreign == 1");
        assertNoErrors();
        clearMessages();
        run("assert foreign == 1 if price > 0");
        assertErrorContains("r(9)");
    }

    @Test
    public void assertTreatsMissingAsLargerThanEveryNumber() {
        // As in Stata: . is above every number, so x < . means "x is not missing".
        run("assert price < . if foreign == 1");
        assertNoErrors();
        clearMessages();
        // rep78 is missing for five cars of the auto data.
        run("assert rep78 < .");
        assertErrorContains("5 contradictions");
    }
}
