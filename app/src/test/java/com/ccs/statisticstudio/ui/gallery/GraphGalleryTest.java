package com.ccs.statisticstudio.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.CommandTestBase;
import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.SvgSurface;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Every picture of the gallery is drawn by its own command, and the command works. */
public class GraphGalleryTest extends CommandTestBase {

    @Test
    public void everyThumbnailDraws() {
        for (GraphGallery.Entry e : GraphGallery.entries()) {
            GraphSpec spec = GraphGallery.example(e);
            SvgSurface s = new SvgSurface(640, 452);
            GraphRenderer.render(spec, s, GraphPalette.light(), 640, 452);
            assertFalse(e.id, s.toSvg().contains("NaN"));
        }
    }

    @Test
    public void suggestedVariablesGiveAWorkingCommand() {
        GraphGallery.Variables v = GraphGallery.Variables.of(df());
        for (GraphGallery.Entry e : GraphGallery.entries()) {
            List<List<String>> chosen = v.suggest(e);
            String command = e.command(chosen);
            assertNotNull(e.id + " has no suggestion for auto: " + chosen, command);
            assertFalse(command, command.contains("{"));
            Set<String> names = new HashSet<>();
            for (int i = 0; i < chosen.size(); i++) {
                assertTrue(e.id, v.matching(e.slots.get(i)).containsAll(chosen.get(i)));
                for (String n : chosen.get(i)) assertTrue(e.id + " uses " + n + " twice", names.add(n));
            }
            clearMessages();
            context().setLastGraphSpec(null);
            run(command);
            assertNoErrors();
            assertNotNull(command, context().getLastGraphSpec());
        }
    }

    @Test
    public void survivalIsSuggestedWithTheTimeAndTheEvent() throws Exception {
        GraphGallery.Entry e = GraphGallery.find("survival");
        assertEquals("sts graph weeks, failure(relapse) by(drug) risktable",
                e.command(GraphGallery.Variables.of(loadSample("clinic")).suggest(e)));
    }

    @Test
    public void optionalAndAbsentGapsNeedNoVariables() {
        GraphGallery.Entry missing = GraphGallery.find("missing");
        List<List<String>> none = Collections.singletonList(Collections.emptyList());
        assertEquals("misstable graph", missing.command(none));
        assertEquals("misstable graph", missing.preview(none));
        assertTrue(missing.needsData());
        GraphGallery.Entry demo = GraphGallery.find("demo_ci");
        assertEquals("demo ci", demo.command(Collections.emptyList()));
        assertFalse(demo.needsData());
    }

    @Test
    public void anIncompleteChoiceIsNotACommand() {
        GraphGallery.Entry e = GraphGallery.find("scatter_over");
        List<List<String>> some = Arrays.asList(Collections.singletonList("price"),
                Collections.emptyList(), Collections.emptyList());
        assertNull(e.command(some));
        assertTrue(e.preview(some).contains("price"));
        assertTrue(e.preview(some).contains("\u2026"));
    }

    @Test
    public void entriesAreDistinct() {
        Set<String> ids = new HashSet<>();
        Set<Integer> titles = new HashSet<>();
        for (GraphGallery.Entry e : GraphGallery.entries()) {
            assertTrue(e.id, ids.add(e.id));
            assertTrue(e.id, titles.add(e.title));
        }
        assertEquals(33, ids.size());
        assertNull(GraphGallery.find("nothing"));
    }
}
