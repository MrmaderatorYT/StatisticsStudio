package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.model.Series;

import org.junit.Test;

/** The time-series operators L., F., D. and S., and the tsset they resolve against. */
public class TimeSeriesOperatorTest extends CommandTestBase {

    /** A four-period series with a deliberate gap at t = 3. */
    private void gappySeries() {
        runAll("clear",
                "set obs 4",
                "generate t = _n",
                "replace t = 5 in 4",
                "generate x = t * 10",
                "tsset t");
    }

    @Test
    public void lagReadsThePreviousPeriod() {
        runAll("clear", "set obs 5", "generate t = _n", "generate x = _n * 2",
                "tsset t", "generate lagged = L.x");
        assertNoErrors();
        Series lagged = df().getColumn("lagged");
        assertTrue("first observation has no predecessor",
                Double.isNaN(lagged.getDouble(0)));
        for (int i = 1; i < 5; i++) {
            assertEquals(i * 2, lagged.getDouble(i), 1e-9);
        }
    }

    @Test
    public void lagSkipsAMissingPeriodRatherThanThePreviousRow() {
        // The whole point of tsset: at t = 5 the previous period is t = 4, which is not
        // in the data. Reading the previous row would quietly return the value at t = 3.
        gappySeries();
        run("generate lagged = L.x");
        assertNoErrors();
        assertTrue("t = 5 has no t = 4 to lag from",
                Double.isNaN(df().getColumn("lagged").getDouble(3)));
    }

    @Test
    public void leadReadsTheNextPeriod() {
        runAll("clear", "set obs 4", "generate t = _n", "generate x = _n",
                "tsset t", "generate ahead = F.x");
        assertNoErrors();
        Series ahead = df().getColumn("ahead");
        assertEquals(2, ahead.getDouble(0), 1e-9);
        assertTrue(Double.isNaN(ahead.getDouble(3)));
    }

    @Test
    public void multiPeriodLagTakesItsCountFromTheDigit() {
        runAll("clear", "set obs 5", "generate t = _n", "generate x = _n * _n",
                "tsset t", "generate lag2 = L2.x");
        assertNoErrors();
        assertEquals(1, df().getColumn("lag2").getDouble(2), 1e-9);
        assertEquals(4, df().getColumn("lag2").getDouble(3), 1e-9);
    }

    @Test
    public void differenceIsTheChangeSinceTheLastPeriod() {
        runAll("clear", "set obs 5", "generate t = _n", "generate x = _n * _n",
                "tsset t", "generate d = D.x");
        assertNoErrors();
        // x = 1, 4, 9, 16, 25 so the first differences are 3, 5, 7, 9.
        double[] expected = {3, 5, 7, 9};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], df().getColumn("d").getDouble(i + 1), 1e-9);
        }
    }

    @Test
    public void secondDifferenceDiffersFromTheTwoPeriodDifference() {
        runAll("clear", "set obs 5", "generate t = _n", "generate x = _n * _n",
                "tsset t", "generate d2 = D2.x", "generate s2 = S2.x");
        assertNoErrors();
        // For x = t^2 the second difference is a constant 2, while S2 keeps growing.
        assertEquals(2, df().getColumn("d2").getDouble(2), 1e-9);
        assertEquals(2, df().getColumn("d2").getDouble(4), 1e-9);
        assertEquals(8, df().getColumn("s2").getDouble(2), 1e-9);
        assertEquals(16, df().getColumn("s2").getDouble(4), 1e-9);
    }

    @Test
    public void operatorsNest() {
        runAll("clear", "set obs 5", "generate t = _n", "generate x = _n * _n",
                "tsset t", "generate nested = L.D.x");
        assertNoErrors();
        // D.x is 3, 5, 7, 9 from the second observation, so its lag starts one later.
        assertEquals(3, df().getColumn("nested").getDouble(2), 1e-9);
        assertEquals(5, df().getColumn("nested").getDouble(3), 1e-9);
    }

    @Test
    public void lagsStayInsideTheirPanel() {
        runAll("clear", "set obs 6",
                "generate id = 1 + (_n > 3)",
                "generate t = _n - 3 * (_n > 3)",
                "generate x = _n",
                "xtset id t",
                "generate lagged = L.x");
        assertNoErrors();
        Series lagged = df().getColumn("lagged");
        // The fourth observation starts the second panel, so it has no predecessor even
        // though the row above it exists.
        assertTrue("panels must not bleed into each other",
                Double.isNaN(lagged.getDouble(3)));
        assertEquals(4, lagged.getDouble(4), 1e-9);
    }

    @Test
    public void operatorsAreMissingWhenTheDataAreNotTsset() {
        runAll("clear", "set obs 3", "generate x = _n", "generate lagged = L.x");
        assertNoErrors();
        for (int i = 0; i < 3; i++) {
            assertTrue(Double.isNaN(df().getColumn("lagged").getDouble(i)));
        }
    }

    @Test
    public void tssetReportsTheRangeAndGaps() {
        gappySeries();
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("time variable"));
        assertTrue(allOutput(), allOutput().contains("gap"));
    }

    @Test
    public void tssetRefusesAStringTimeVariable() {
        runAll("clear", "set obs 2", "generate str label = \"a\"");
        clearMessages();
        run("tsset label");
        assertErrorContains("must be numeric");
    }
}
