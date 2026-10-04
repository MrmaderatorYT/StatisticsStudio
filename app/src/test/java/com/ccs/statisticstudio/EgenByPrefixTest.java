package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.model.Series;

import org.junit.Test;

/**
 * The {@code by}/{@code bysort} prefix, {@code egen}, and the expression features they
 * depend on: observation subscripting, group-relative {@code _n}/{@code _N}, and the
 * string functions.
 */
public class EgenByPrefixTest extends CommandTestBase {

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int hit = haystack.indexOf(needle, from);
            if (hit < 0) return count;
            count++;
            from = hit + needle.length();
        }
    }

    // ---- egen: column statistics -----------------------------------------

    @Test
    public void egenMeanWritesTheOverallMeanOnEveryRow() {
        run("egen avg = mean(price)");
        assertNoErrors();
        Series avg = df().getColumn("avg");
        assertNotNull(avg);

        double expected = 0.0;
        Series price = df().getColumn("price");
        for (int i = 0; i < df().getRowCount(); i++) expected += price.getDouble(i);
        expected /= df().getRowCount();

        for (int i = 0; i < df().getRowCount(); i++) {
            assertEquals(expected, avg.getDouble(i), 1e-6);
        }
    }

    @Test
    public void egenMeanByGroupWritesTheGroupMean() {
        run("egen groupavg = mean(price), by(foreign)");
        assertNoErrors();

        Series price = df().getColumn("price");
        Series foreign = df().getColumn("foreign");
        Series avg = df().getColumn("groupavg");

        double sumForeign = 0.0;
        int nForeign = 0;
        for (int i = 0; i < df().getRowCount(); i++) {
            if (foreign.getDouble(i) == 1.0) {
                sumForeign += price.getDouble(i);
                nForeign++;
            }
        }
        double expected = sumForeign / nForeign;

        for (int i = 0; i < df().getRowCount(); i++) {
            if (foreign.getDouble(i) == 1.0) {
                assertEquals(expected, avg.getDouble(i), 1e-6);
            }
        }
    }

    @Test
    public void egenGroupNumbersTheDistinctKeys() {
        run("egen g = group(foreign)");
        assertNoErrors();
        Series g = df().getColumn("g");
        Series foreign = df().getColumn("foreign");
        for (int i = 0; i < df().getRowCount(); i++) {
            // Group numbers follow the sorted key, so foreign==0 is group 1.
            assertEquals(foreign.getDouble(i) + 1.0, g.getDouble(i), 1e-9);
        }
    }

    @Test
    public void egenTagMarksExactlyOneRowPerGroup() {
        run("egen t = tag(foreign)");
        assertNoErrors();
        Series t = df().getColumn("t");
        int tagged = 0;
        for (int i = 0; i < df().getRowCount(); i++) {
            if (t.getDouble(i) == 1.0) tagged++;
        }
        assertEquals("one tag per distinct value of foreign", 2, tagged);
    }

    @Test
    public void egenRowTotalTreatsMissingAsZero() {
        run("egen total = rowtotal(price weight)");
        assertNoErrors();
        Series total = df().getColumn("total");
        assertEquals(4099.0 + 2930.0, total.getDouble(0), 1e-6);
    }

    @Test
    public void egenRowMeanIgnoresMissing() {
        run("egen rm = rowmean(mpg rep78)");
        assertNoErrors();
        Series rm = df().getColumn("rm");
        Series mpg = df().getColumn("mpg");
        Series rep = df().getColumn("rep78");
        for (int i = 0; i < df().getRowCount(); i++) {
            if (Double.isNaN(rep.getDouble(i))) {
                // With rep78 missing the mean is over mpg alone, not missing.
                assertEquals(mpg.getDouble(i), rm.getDouble(i), 1e-9);
            }
        }
    }

    @Test
    public void egenStdProducesAZeroMeanUnitVariance() {
        run("egen z = std(price)");
        assertNoErrors();
        Series z = df().getColumn("z");
        int n = df().getRowCount();
        double mean = 0.0;
        for (int i = 0; i < n; i++) mean += z.getDouble(i);
        mean /= n;
        double ss = 0.0;
        for (int i = 0; i < n; i++) ss += (z.getDouble(i) - mean) * (z.getDouble(i) - mean);
        assertEquals(0.0, mean, 1e-9);
        assertEquals(1.0, Math.sqrt(ss / (n - 1)), 1e-9);
    }

    @Test
    public void egenRankAveragesTies() {
        run("egen r = rank(foreign)");
        assertNoErrors();
        Series r = df().getColumn("r");
        Series foreign = df().getColumn("foreign");
        int domestic = 0;
        for (int i = 0; i < df().getRowCount(); i++) {
            if (foreign.getDouble(i) == 0.0) domestic++;
        }
        double expectedDomesticRank = (0 + domestic - 1) / 2.0 + 1.0;
        for (int i = 0; i < df().getRowCount(); i++) {
            if (foreign.getDouble(i) == 0.0) {
                assertEquals(expectedDomesticRank, r.getDouble(i), 1e-9);
            }
        }
    }

    @Test
    public void egenRejectsAnUnknownFunction() {
        run("egen bogus = notafunction(price)");
        assertErrorContains("r(133)");
    }

    @Test
    public void egenRefusesToOverwriteAnExistingVariable() {
        run("egen price = mean(mpg)");
        assertErrorContains("r(110)");
    }

    @Test
    public void egenRespectsAnIfQualifier() {
        run("egen fmean = mean(price) if foreign == 1");
        assertNoErrors();
        Series fmean = df().getColumn("fmean");
        Series foreign = df().getColumn("foreign");
        for (int i = 0; i < df().getRowCount(); i++) {
            if (foreign.getDouble(i) == 0.0) {
                assertTrue("observations outside the if sample must be missing",
                        Double.isNaN(fmean.getDouble(i)));
            }
        }
    }

    // ---- by: prefix ------------------------------------------------------

    @Test
    public void bysortGenNumbersObservationsWithinTheGroup() {
        run("bysort foreign: gen seq = _n");
        assertNoErrors();
        Series seq = df().getColumn("seq");
        Series foreign = df().getColumn("foreign");

        // The first observation of each group restarts the count at 1.
        assertEquals(1.0, seq.getDouble(0), 1e-9);
        int restarts = 0;
        for (int i = 0; i < df().getRowCount(); i++) {
            if (seq.getDouble(i) == 1.0) restarts++;
        }
        assertEquals("one restart per group", 2, restarts);

        for (int i = 1; i < df().getRowCount(); i++) {
            if (foreign.getDouble(i) == foreign.getDouble(i - 1)) {
                assertEquals(seq.getDouble(i - 1) + 1.0, seq.getDouble(i), 1e-9);
            }
        }
    }

    @Test
    public void bysortGenGivesGroupRelativeCapitalN() {
        run("bysort foreign: gen groupSize = _N");
        assertNoErrors();
        Series size = df().getColumn("groupSize");
        Series foreign = df().getColumn("foreign");
        for (int i = 0; i < df().getRowCount(); i++) {
            double expected = (foreign.getDouble(i) == 1.0) ? 21 : df().getRowCount() - 21;
            assertEquals(expected, size.getDouble(i), 1e-9);
        }
    }

    @Test
    public void byOnUnsortedDataIsAnError() {
        run("gsort -price");
        clearMessages();
        run("by foreign: summarize price");
        assertErrorContains("r(5)");
    }

    @Test
    public void bySummarizeRunsOncePerGroupWithHeaders() {
        run("bysort foreign: summarize price");
        assertNoErrors();
        String out = allOutput();
        // The header shows the value label when one exists, as Stata's does.
        assertEquals("one header per distinct value of foreign",
                2, countOccurrences(out, "-> foreign = "));
    }

    // ---- expression features ---------------------------------------------

    @Test
    public void subscriptingReadsAnotherObservation() {
        run("sort price");
        run("gen lagPrice = price[_n-1]");
        assertNoErrors();
        Series price = df().getColumn("price");
        Series lag = df().getColumn("lagPrice");
        assertTrue("the first observation has no predecessor", Double.isNaN(lag.getDouble(0)));
        for (int i = 1; i < df().getRowCount(); i++) {
            assertEquals(price.getDouble(i - 1), lag.getDouble(i), 1e-9);
        }
    }

    @Test
    public void subscriptingBeyondTheEndYieldsMissing() {
        run("gen leadPrice = price[_n+1]");
        assertNoErrors();
        Series lead = df().getColumn("leadPrice");
        assertTrue(Double.isNaN(lead.getDouble(df().getRowCount() - 1)));
    }

    @Test
    public void bysortAndSubscriptingCombineForAWithinGroupLag() {
        run("bysort foreign (price): gen d = price - price[_n-1]");
        assertNoErrors();
        Series d = df().getColumn("d");
        Series price = df().getColumn("price");
        Series foreign = df().getColumn("foreign");

        int missing = 0;
        for (int i = 0; i < df().getRowCount(); i++) {
            boolean firstOfGroup = (i == 0) || foreign.getDouble(i) != foreign.getDouble(i - 1);
            if (firstOfGroup) {
                // Under by:, a subscript counts within the group, so the first
                // observation of each group has no predecessor at all.
                assertTrue("group's first observation must have a missing lag",
                        Double.isNaN(d.getDouble(i)));
                missing++;
            } else {
                assertEquals(price.getDouble(i) - price.getDouble(i - 1), d.getDouble(i), 1e-9);
            }
        }
        assertEquals("one missing lag per group", 2, missing);
    }

    @Test
    public void generateProducesAStringVariableFromAStringExpression() {
        run("gen upperMake = upper(make)");
        assertNoErrors();
        Series upper = df().getColumn("upperMake");
        assertFalse("a string expression must produce a string variable", upper.isNumeric());
        assertEquals("AMC CONCORD", upper.getString(0));
    }

    @Test
    public void stringFunctionsReturningNumbersWork() {
        run("gen n = strlen(make)");
        assertNoErrors();
        assertEquals("AMC Concord".length(), df().getColumn("n").getDouble(0), 1e-9);

        run("gen pos = strpos(make, \"Concord\")");
        assertNoErrors();
        assertEquals(5.0, df().getColumn("pos").getDouble(0), 1e-9);
    }

    @Test
    public void substrAndConcatenationBuildText() {
        run("gen tag = substr(make, 1, 3) + \"-\" + string(price)");
        assertNoErrors();
        assertEquals("AMC-4099", df().getColumn("tag").getString(0));
    }

    @Test
    public void subinstrReplacesText() {
        run("gen fixed = subinstr(make, \"AMC\", \"American\", .)");
        assertNoErrors();
        assertEquals("American Concord", df().getColumn("fixed").getString(0));
    }

    @Test
    public void replaceWorksOnAStringVariable() {
        run("replace make = \"Renamed\" if _n == 1");
        assertNoErrors();
        assertEquals("Renamed", df().getColumn("make").getString(0));
    }

    @Test
    public void summarizeHonoursAnIfQualifier() {
        run("summarize price if foreign == 1");
        assertNoErrors();
        assertEquals("summarize must see only the restricted sample",
                21.0, context().getReturns().getR("N"), 1e-9);
    }

    @Test
    public void summarizeHonoursAnInRange() {
        run("summarize price in 1/10");
        assertNoErrors();
        assertEquals(10.0, context().getReturns().getR("N"), 1e-9);
    }
}
