package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** display with gaps in its expressions, tabulate with missing, describe with a list. */
public class OutputCommandsTest extends CommandTestBase {

    private void shows(String expected, String display) {
        clearMessages();
        run("display " + display);
        assertNoErrors();
        assertEquals(display, expected, lastOutput());
    }

    private String table(String command) {
        clearMessages();
        run(command);
        assertNoErrors();
        return lastOutput();
    }

    // ---- display ----

    @Test
    public void gapsDoNotBreakAnExpression() {
        shows("4", "2 + 2");
        shows("1004", "10 * 100 + 4");
        shows("10", "(2 + 3) * 2");
        shows("2", "5 -3");
        shows("-3", "-3");
        shows("1", "2 > 1 & 3 >= 3");
        shows("0", "5 == 4");
        shows("8", "2 ^ 3");
        shows("4100", "price[1] + 1");
        shows("1.001", "1e-3 + 1");
        shows("4", "max(1, 4)");
    }

    @Test
    public void whatIsNotJoinedByAnOperatorStaysApart() {
        run("summarize price");
        shows("23", "2 3");
        shows("n = 75 cars", "\"n = \" r(N) \" cars\"");
        shows("n=75 cars", "\"n=\"r(N)\" cars\"");
        shows("n=75 cars", "\"n=\"_N\" cars\"");
        shows("5x", "5\"x\"");
        shows("a-5", "\"a\" -5");
        shows("sum: 5!", "\"sum: \" 2 + 3 \"!\"");
        shows("2 + 2", "\"2 + 2\"");
        shows("two  gaps", "\"two  gaps\"");
        shows("", "\"\"");
    }

    @Test
    public void textExpressionsWork() {
        shows("ab", "\"a\" + \"b\"");
        shows("0", "\"a\" == \"b\"");
        shows("ABC", "upper(\"abc\")");
        shows("ABC def", "upper(\"abc\") \" def\"");
        shows("AMC Concord", "make");
    }

    @Test
    public void aFormatAppliesToWhatFollowsIt() {
        shows("     3.14", "%9.2f 3.14159");
        shows("pi is 3.1, e is 2.72", "\"pi is \" %3.1f 3.14159 \", e is \" %4.2f 2.71828");
        shows("0.33 0.5", "%4.2f 1 / 3 \" \" 1 / 2");
        shows("price 75", "as text \"price \" as result _N");
        clearMessages();
        run("display %nosuch 5");
        assertErrorContains("r(120)");
    }

    @Test
    public void itStillWorksWithNoData() {
        run("clear");
        shows("4", "2 + 2");
        shows("ab", "\"a\" + \"b\"");
    }

    // ---- tabulate, missing ----

    @Test
    public void missingValuesGetARow() {
        String without = table("tabulate rep78");
        assertTrue(without, without.contains("Total |         70"));
        for (String option : new String[]{"missing", "m", "miss"}) {
            String with = table("tabulate rep78, " + option);
            assertTrue(with, with.contains("          1 |          2        2.67        2.67\n"));
            assertTrue(with, with.contains("          . |          5        6.67      100.00\n"));
            assertTrue(with, with.contains("Total |         75"));
            assertTrue("after the numbers", with.indexOf("  . |") > with.indexOf("  5 |"));
        }
    }

    @Test
    public void theHeaderLinesUpWithTheRows() {
        String[] lines = table("tabulate rep78").trim().split("\n");
        int bar = lines[1].indexOf('+');
        assertEquals("the first line is trimmed", "rep78 |", lines[0].substring(0, 7));
        String[] all = table("tabulate rep78").split("\n");
        assertEquals(bar, all[1].indexOf('|'));
        assertEquals(bar, all[3].indexOf('|'));
    }

    @Test
    public void extendedCodesAreMissingToo() {
        run("replace rep78 = .a in 1/2");
        String without = table("tabulate rep78");
        assertFalse(without, without.contains(".a |"));
        String with = table("tabulate rep78, missing");
        assertTrue(with, with.contains("         .a |          2"));
        assertTrue(with, with.contains("Total |         75"));
    }

    @Test
    public void theTwoWayTableAndItsTestsCountThem() {
        String plain = table("tabulate rep78 foreign, missing");
        assertTrue(plain, plain.contains("           . |         4         1 |         5"));
        assertTrue(plain, plain.contains("Total |        54        21 |        75"));
        String tests = table("tabulate rep78 foreign, missing chi2");
        assertTrue(tests, tests.contains("           . |         4          1 |         5"));
        // The two tables run on separate code and have to agree.
        String chi2 = plain.substring(plain.indexOf("chi2(5) =") + 9, plain.indexOf("Pr =")).trim();
        assertTrue(tests, tests.contains(chi2));
        assertTrue(table("tabulate rep78 foreign, chi2").contains("chi2(4) =   26.7881"));
    }

    @Test
    public void emptyTextIsMissing() {
        run("generate word = \"b\"");
        run("replace word = \"\" in 1/3");
        assertTrue(table("tabulate word").contains("Total |         72"));
        String with = table("tabulate word, missing");
        assertTrue(with, with.contains("            |          3        4.00"));
        assertTrue(with, with.contains("Total |         75"));
        assertTrue(table("tabulate word foreign, missing exact").contains("|        75"));
    }

    // ---- describe ----

    @Test
    public void describeShowsOnlyWhatIsNamed() {
        String two = table("describe price mpg");
        assertTrue(two, two.contains("price  ") && two.contains("mpg  "));
        assertFalse(two, two.contains("weight") || two.contains("Observations"));
        String range = table("describe price-rep78 t*");
        assertTrue(range, range.contains("rep78") && range.contains("trunk") && range.contains("turn"));
        assertFalse(range, range.contains("headroom"));
        String all = table("describe");
        assertTrue(all, all.contains("Observations:            75") && all.contains("weight"));
        clearMessages();
        run("describe price nosuch");
        assertErrorContains("variable nosuch not found");
    }
}
