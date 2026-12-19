package com.ccs.statisticstudio.help;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Help and the welcome screen must not replace the user's data without asking. */
public class DataReplacementTest {

    private static final Set<String> MINE = new HashSet<>(Arrays.asList("wage", "age", "educ"));
    private final HelpCatalog en = HelpCatalog.get("en");

    @Test
    public void theDatasetAScriptLoadsIsFound() {
        assertEquals("auto", DataReplacement.datasetLoadedBy("sysuse auto\nregress price mpg weight"));
        assertEquals("tsmacro", DataReplacement.datasetLoadedBy("sysuse tsmacro, clear"));
        assertEquals("auto", DataReplacement.datasetLoadedBy("capture quietly sysuse auto"));
        assertEquals("", DataReplacement.datasetLoadedBy("clear"));
        assertNull(DataReplacement.datasetLoadedBy("regress price mpg"));
        assertNull(DataReplacement.datasetLoadedBy("help regress"));
        assertNull(DataReplacement.datasetLoadedBy(null));
    }

    @Test
    public void anExampleThatSwapsTheUsersDataAsksFirst() {
        // The reviewer's case: imported data with wage, age, educ; Run on a regress example.
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(en.find("regress"), 0, MINE);
        assertEquals(SampleDatasets.AUTO, p.dataset);
        assertTrue(DataReplacement.needsConfirmation(p.toScript(), MINE.size()));
        // Nothing in memory: nothing to lose, nothing to ask.
        assertFalse(DataReplacement.needsConfirmation(p.toScript(), 0));
        // The data already fits: no load, no question.
        ExampleRunPlanner.Plan kept = ExampleRunPlanner.plan(en.find("regress"), 0,
                SampleDatasets.AUTO.getVariables());
        assertFalse(DataReplacement.needsConfirmation(kept.toScript(), 12));
    }

    @Test
    public void guidesAndSampleChipsAskToo() {
        for (GettingStarted.Guide g : GettingStarted.Guide.values()) {
            assertTrue(g.name(), DataReplacement.needsConfirmation(g.scriptFor(MINE), MINE.size()));
        }
        assertTrue(DataReplacement.needsConfirmation(SampleDatasets.NLSW_PANEL.loadCommand(), 3));
    }

    @Test
    public void theScriptGuideLoadsTheDataItsLoopNeeds() {
        String script = GettingStarted.Guide.WRITE_SCRIPT.scriptFor(MINE);
        assertTrue(script, script.startsWith("sysuse auto\n"));
        assertFalse(GettingStarted.Guide.WRITE_SCRIPT
                .scriptFor(SampleDatasets.AUTO.getVariables()).contains("sysuse"));
    }

    @Test
    public void tipsLoadTheSampleTheirCommandNeeds() {
        GettingStarted.Tip su = GettingStarted.TIPS[1];
        GettingStarted.TryIt t = GettingStarted.tryIt(su, MINE);
        assertTrue(t.run, t.run.startsWith("sysuse auto\n"));
        assertTrue(t.run.endsWith(su.command));
        assertNull(t.type);
        // With auto in memory the tip runs as written.
        assertEquals(su.command, GettingStarted.tryIt(su, SampleDatasets.AUTO.getVariables()).run);
        // help needs no data at all.
        assertEquals("help regress", GettingStarted.tryIt(GettingStarted.TIPS[0], MINE).run);
    }

    @Test
    public void theLongPressTipTypesItsCommandInstead() {
        GettingStarted.Tip longPress = GettingStarted.TIPS[2];
        assertTrue(longPress.typeOnly);
        GettingStarted.TryIt t = GettingStarted.tryIt(longPress, MINE);
        assertEquals("sysuse auto", t.run);
        assertEquals(longPress.command, t.type);
        GettingStarted.TryIt onAuto = GettingStarted.tryIt(longPress, SampleDatasets.AUTO.getVariables());
        assertNull(onAuto.run);
        assertEquals(longPress.command, onAuto.type);
        // Nothing loaded yet: the sample is opened, then the line typed in.
        assertEquals("sysuse auto", GettingStarted.tryIt(longPress, Collections.<String>emptySet()).run);
    }
}
