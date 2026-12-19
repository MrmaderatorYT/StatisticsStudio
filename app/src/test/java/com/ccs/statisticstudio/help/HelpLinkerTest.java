package com.ccs.statisticstudio.help;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.CommandTestBase;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Tappable examples and page names in the console's help output. */
public class HelpLinkerTest extends CommandTestBase {

    @Test
    public void aPageLinksItsExamplesAndRelatedPages() {
        run("help margins");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("See also:"));

        List<HelpLinker.Link> links = HelpLinker.findLinks(out);
        List<String> examples = values(links, HelpLinker.Kind.EXAMPLE);
        List<String> topics = values(links, HelpLinker.Kind.TOPIC);
        assertTrue(examples.contains("margins, dydx(*)"));
        assertTrue(examples.contains("logit foreign mpg weight"));
        assertTrue(topics.contains("logit"));

        for (HelpLinker.Link l : links) {
            String shown = out.substring(l.start, l.end);
            if (l.kind == HelpLinker.Kind.TOPIC) assertEquals(l.value, shown);
            else assertTrue(l.value.contains(shown.trim()));
        }
    }

    @Test
    public void aLoopIsOneExampleAcrossItsLines() {
        run("help foreach");
        List<HelpLinker.Link> links = HelpLinker.findLinks(allOutput());
        List<String> examples = values(links, HelpLinker.Kind.EXAMPLE);
        assertEquals(3, examples.size());
        for (String e : examples) {
            assertTrue(e.startsWith("foreach v of varlist"));
            assertTrue(e.endsWith("}"));
        }
    }

    @Test
    public void theIndexLinksEveryPageName() {
        run("help");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("Help topics by category"));
        List<String> topics = values(HelpLinker.findLinks(out), HelpLinker.Kind.TOPIC);
        for (HelpTopic t : HelpCatalog.get("en").all()) {
            assertTrue("no link to " + t.getName(), topics.contains(t.getName()));
        }
        // Summary rows link by their first word.
        assertTrue(topics.contains("ivregress"));
    }

    @Test
    public void aliasesOpenTheirFamilyPage() {
        run("help bysort");
        assertNoErrors();
        assertTrue(allOutput().contains("Repeat a command on subsets"));
        clearMessages();
        run("help reg");
        assertTrue(allOutput().contains("Linear regression"));
    }

    @Test
    public void ordinaryOutputHasNoLinks() {
        assertTrue(HelpLinker.findLinks("Number of obs = 74\n. regress price mpg").isEmpty());
        assertTrue(HelpLinker.isHelpCommand("help regress"));
        assertTrue(HelpLinker.isHelpCommand("h"));
        assertFalse(HelpLinker.isHelpCommand("helpful"));
    }

    private static List<String> values(List<HelpLinker.Link> links, HelpLinker.Kind kind) {
        List<String> out = new ArrayList<>();
        for (HelpLinker.Link l : links) {
            if (l.kind == kind) out.add(l.value);
        }
        return out;
    }
}
