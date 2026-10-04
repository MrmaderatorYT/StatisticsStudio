package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.model.Series;

import org.junit.Test;

/** The egen functions added on top of the original set. */
public class EgenExtrasTest extends CommandTestBase {

    @Test
    public void modeIsTheCommonestValue() {
        // Three fives against two ones, so five wins.
        runAll("clear", "set obs 5", "generate x = 1",
                "replace x = 5 in 2", "replace x = 5 in 3", "replace x = 5 in 4",
                "egen m = mode(x)");
        assertNoErrors();
        assertEquals(5, df().getColumn("m").getDouble(0), 0);
    }

    @Test
    public void modeIsMissingWhenEveryValueIsDistinct() {
        runAll("clear", "set obs 5", "generate x = _n", "egen m = mode(x)");
        assertNoErrors();
        assertTrue("no value repeats, so there is no mode",
                Double.isNaN(df().getColumn("m").getDouble(0)));
    }

    @Test
    public void skewnessIsZeroForASymmetricColumn() {
        runAll("clear", "set obs 5",
                "generate x = _n - 3",
                "egen s = skew(x)");
        assertNoErrors();
        assertEquals(0.0, df().getColumn("s").getDouble(0), 1e-9);
    }

    @Test
    public void skewnessIsPositiveForARightTail() {
        runAll("clear", "set obs 6", "generate x = _n",
                "replace x = 100 in 6", "egen s = skew(x)");
        assertNoErrors();
        assertTrue(df().getColumn("s").getDouble(0) > 1);
    }

    @Test
    public void kurtosisOfANormalSampleIsNearThree() {
        runAll("clear", "set obs 4000", "set seed 20240101",
                "generate x = rnormal()", "egen k = kurt(x)");
        assertNoErrors();
        // Stata reports raw kurtosis, not excess, so a normal sample sits near 3.
        assertEquals(3.0, df().getColumn("k").getDouble(0), 0.35);
    }

    @Test
    public void cutAssignsTheLowerEdgeOfEachInterval() {
        runAll("clear", "set obs 5", "generate x = _n * 10",
                "egen band = cut(x), at(0 15 35 100)");
        assertNoErrors();
        Series band = df().getColumn("band");
        assertEquals(0, band.getDouble(0), 0);    // 10 -> [0,15)
        assertEquals(15, band.getDouble(1), 0);   // 20 -> [15,35)
        assertEquals(15, band.getDouble(2), 0);   // 30 -> [15,35)
        assertEquals(35, band.getDouble(3), 0);   // 40 -> [35,100)
        assertEquals(35, band.getDouble(4), 0);   // 50 -> [35,100)
    }

    @Test
    public void cutLeavesValuesOutsideTheEdgesMissing() {
        runAll("clear", "set obs 3", "generate x = _n * 10",
                "egen band = cut(x), at(15 25)");
        assertNoErrors();
        assertTrue("10 is below the first edge", Double.isNaN(df().getColumn("band").getDouble(0)));
        assertEquals(15, df().getColumn("band").getDouble(1), 0);
        assertTrue("30 is above the last edge", Double.isNaN(df().getColumn("band").getDouble(2)));
    }

    @Test
    public void cutWithGroupSplitsIntoQuantiles() {
        runAll("clear", "set obs 100", "generate x = _n",
                "egen quartile = cut(x), group(4)");
        assertNoErrors();
        Series q = df().getColumn("quartile");
        // Every observation lands somewhere, including the largest.
        for (int i = 0; i < 100; i++) {
            assertTrue("observation " + i + " fell outside every group",
                    !Double.isNaN(q.getDouble(i)));
        }
        java.util.Set<Double> levels = new java.util.HashSet<>();
        for (int i = 0; i < 100; i++) levels.add(q.getDouble(i));
        assertEquals(4, levels.size());
    }

    @Test
    public void cutRequiresAtOrGroup() {
        runAll("clear", "set obs 3", "generate x = _n");
        clearMessages();
        run("egen band = cut(x)");
        assertErrorContains("at() or group()");
    }

    @Test
    public void fillRepeatsAThreeValuePattern() {
        runAll("clear", "set obs 7", "egen cycle = fill(1 2 3)");
        assertNoErrors();
        double[] expected = {1, 2, 3, 1, 2, 3, 1};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], df().getColumn("cycle").getDouble(i), 0);
        }
    }

    @Test
    public void fillWithTwoValuesCountsOn() {
        runAll("clear", "set obs 5", "egen step = fill(10 20)");
        assertNoErrors();
        double[] expected = {10, 20, 30, 40, 50};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], df().getColumn("step").getDouble(i), 0);
        }
    }

    @Test
    public void diffFlagsObservationsWhereVariablesDisagree() {
        runAll("clear", "set obs 3",
                "generate a = _n",
                "generate b = _n",
                "replace b = 99 in 2",
                "egen changed = diff(a b)");
        assertNoErrors();
        assertEquals(0, df().getColumn("changed").getDouble(0), 0);
        assertEquals(1, df().getColumn("changed").getDouble(1), 0);
        assertEquals(0, df().getColumn("changed").getDouble(2), 0);
    }

    @Test
    public void concatJoinsVariablesIntoText() {
        runAll("egen label = concat(make foreign), punct(\" / \")");
        assertNoErrors();
        String first = df().getColumn("label").getString(0);
        assertTrue(first, first.contains(" / "));
        assertTrue(first, first.startsWith(df().getColumn("make").getString(0)));
    }

    @Test
    public void endsTakesTheFirstWordByDefault() {
        runAll("egen brand = ends(make)");
        assertNoErrors();
        String make = df().getColumn("make").getString(0);
        assertEquals(make.split(" ")[0], df().getColumn("brand").getString(0));
    }

    @Test
    public void endsCanTakeTheLastWord() {
        runAll("egen model = ends(make), last");
        assertNoErrors();
        String make = df().getColumn("make").getString(0);
        String[] words = make.split(" ");
        assertEquals(words[words.length - 1], df().getColumn("model").getString(0));
    }

    @Test
    public void endsTailTakesEverythingAfterTheFirstWord() {
        runAll("egen rest = ends(make), tail");
        assertNoErrors();
        String make = df().getColumn("make").getString(0);
        int space = make.indexOf(' ');
        String expected = (space < 0) ? "" : make.substring(space + 1);
        assertEquals(expected, df().getColumn("rest").getString(0));
    }
}
