package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.model.Series;

import org.junit.Test;

/** Dates, regular expressions and the running sum, exercised through real commands. */
public class ExpressionFunctionsTest extends CommandTestBase {

    @Test
    public void comparisonsWorkInsideArithmetic() {
        // A bracketed comparison used to fall through to the arithmetic parser, which had
        // no idea what ">" meant and returned missing for the whole expression.
        runAll("clear", "set obs 5",
                "generate big = 1 + (_n > 3)",
                "generate flag = (_n == 2) * 10");
        assertNoErrors();
        assertEquals(1, df().getColumn("big").getDouble(0), 0);
        assertEquals(2, df().getColumn("big").getDouble(4), 0);
        assertEquals(10, df().getColumn("flag").getDouble(1), 0);
        assertEquals(0, df().getColumn("flag").getDouble(2), 0);
    }

    @Test
    public void mdyBuildsADailyDate() {
        run("display mdy(7, 4, 1976)");
        // 4 July 1976 is 6029 days after 1 January 1960.
        assertTrue(allOutput(), allOutput().contains("6029"));
        assertNoErrors();
    }

    @Test
    public void dateComponentsRoundTrip() {
        runAll("clear",
                "set obs 1",
                "generate d = mdy(2, 29, 2024)",
                "generate y = year(d)",
                "generate m = month(d)",
                "generate day = day(d)",
                "generate q = quarter(d)",
                "generate w = dow(d)");
        assertNoErrors();
        assertEquals(2024, df().getColumn("y").getDouble(0), 0);
        assertEquals(2, df().getColumn("m").getDouble(0), 0);
        assertEquals(29, df().getColumn("day").getDouble(0), 0);
        assertEquals(1, df().getColumn("q").getDouble(0), 0);
        // 29 February 2024 was a Thursday, which Stata numbers 4 with Sunday as 0.
        assertEquals(4, df().getColumn("w").getDouble(0), 0);
    }

    @Test
    public void dateFormatPrintsACalendarDate() {
        runAll("clear",
                "set obs 1",
                "generate d = mdy(3, 14, 2020)",
                "format d %td");
        clearMessages();
        run("list d");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("14mar2020"));
    }

    @Test
    public void dateParsesTextWithAMask() {
        runAll("clear", "set obs 1", "generate d = date(\"2020-03-14\", \"YMD\")");
        assertNoErrors();
        // 14 March 2020 is 21988 days after 1 January 1960.
        assertEquals(21988, df().getColumn("d").getDouble(0), 0);
    }

    @Test
    public void dateRespectsTheMaskRatherThanGuessing() {
        runAll("clear", "set obs 1",
                "generate a = date(\"03/04/2020\", \"MDY\")",
                "generate b = date(\"03/04/2020\", \"DMY\")");
        assertNoErrors();
        // 4 March against 3 April: the same text, thirty days apart.
        assertEquals(30, df().getColumn("b").getDouble(0)
                - df().getColumn("a").getDouble(0), 0);
    }

    @Test
    public void monthlyDatesConvertBothWays() {
        runAll("clear", "set obs 1",
                "generate d = mdy(5, 17, 1999)",
                "generate m = mofd(d)",
                "generate back = dofm(m)",
                "format m %tm");
        assertNoErrors();
        // The monthly date loses the day, so coming back lands on the first of the month.
        assertEquals(16, df().getColumn("d").getDouble(0)
                - df().getColumn("back").getDouble(0), 0);
        clearMessages();
        run("list m");
        assertTrue(allOutput(), allOutput().contains("1999m5"));
    }

    @Test
    public void regexmMatchesAndRegexsCaptures() {
        runAll("generate byte isAmc = regexm(make, \"^AMC\")",
                "generate str brand = regexs(1) if regexm(make, \"^([A-Za-z]+)\")");
        assertNoErrors();
        Series flag = df().getColumn("isAmc");
        int matched = 0;
        for (int i = 0; i < flag.size(); i++) {
            if (flag.getDouble(i) == 1.0) matched++;
        }
        assertTrue("AMC models should match", matched > 0);

        // regexs reads the capture of the regexm in the same observation's if-condition,
        // which is the documented idiom and used to return the last row's capture.
        Series brand = df().getColumn("brand");
        Series make = df().getColumn("make");
        for (int i = 0; i < brand.size(); i++) {
            String expected = make.getString(i).split("[^A-Za-z]", 2)[0];
            assertEquals("row " + i, expected, brand.getString(i));
        }
    }

    @Test
    public void regexrReplacesTheFirstMatch() {
        runAll("generate str shortened = regexr(make, \" .*$\", \"\")");
        assertNoErrors();
        assertTrue(df().getColumn("shortened").getString(0).indexOf(' ') < 0);
    }

    @Test
    public void runningSumAccumulates() {
        runAll("clear", "set obs 5", "generate x = _n", "generate s = sum(x)");
        assertNoErrors();
        double[] expected = {1, 3, 6, 10, 15};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], df().getColumn("s").getDouble(i), 1e-9);
        }
    }

    @Test
    public void runningSumTreatsMissingAsZero() {
        runAll("clear", "set obs 4", "generate x = _n", "replace x = . in 2",
                "generate s = sum(x)");
        assertNoErrors();
        double[] expected = {1, 1, 4, 8};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], df().getColumn("s").getDouble(i), 1e-9);
        }
    }

    @Test
    public void runningSumRestartsInEachByGroup() {
        runAll("sort foreign", "by foreign: generate running = sum(1)");
        assertNoErrors();
        Series running = df().getColumn("running");
        Series foreign = df().getColumn("foreign");
        // Within a group the counter must return to 1 exactly once per group boundary.
        int restarts = 0;
        for (int i = 0; i < running.size(); i++) {
            if (running.getDouble(i) == 1.0) restarts++;
        }
        assertEquals("one restart per group", 2, restarts);
        assertEquals(foreign.size(), running.size());
    }

    @Test
    public void distributionFunctionsAreAvailableInExpressions() {
        run("display ttail(10, 2)");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains(".0366"));
        clearMessages();
        run("display chi2tail(3, 7.8147)");
        assertTrue(allOutput(), allOutput().contains(".05"));
    }

    /** The result of a text function is compared as text, on either side of the sign. */
    @Test
    public void textFunctionsInComparisons() {
        run("generate s = \" Kyiv\" if foreign == 1");
        run("replace s = \"Lviv\" if foreign == 0");
        run("count if foreign == 1");
        double n = context().getReturns().getR("N");
        for (String c : new String[]{"lower(strtrim(s)) == \"kyiv\"", "\"kyiv\" == lower(strtrim(s))",
                "strtrim(s) == strtrim(\"Kyiv \")", "substr(s, 2, 2) == \"Ky\"", "lower(s) != \"lviv\"",
                "strtrim(s) + \"!\" == \"Kyiv!\""}) {
            run("count if " + c);
            org.junit.Assert.assertEquals(c, n, context().getReturns().getR("N"), 0);
        }
        run("count if length(s) == 4 & lower(s) == \"nobody\"");
        org.junit.Assert.assertEquals(0, context().getReturns().getR("N"), 0);
        assertNoErrors();
    }
}
