package com.ccs.statisticstudio.help;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelp;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The help browser's model: category filing, localisation, search ranking, links. */
public class HelpCatalogTest {

    private final HelpCatalog en = HelpCatalog.get("en");
    private final HelpCatalog uk = HelpCatalog.get("uk");

    @Test
    public void everyPageIsFiledUnderACategory() {
        List<String> unfiled = new ArrayList<>();
        for (String name : AdvancedHelp.topics()) {
            if (HelpCatalog.categoryOf(name) == null) unfiled.add(name);
        }
        assertTrue("pages without a category: " + unfiled, unfiled.isEmpty());
    }

    @Test
    public void theCategoryMapNamesNoMissingPage() {
        List<String> stale = new ArrayList<>();
        for (String name : HelpCatalog.filedNames()) {
            if (AdvancedHelp.get(name) == null) stale.add(name);
        }
        assertTrue("categories filed for pages that do not exist: " + stale, stale.isEmpty());
    }

    @Test
    public void everyCategoryHasPages() {
        Map<HelpCategory, List<HelpTopic>> index = en.index();
        for (HelpCategory c : HelpCategory.values()) {
            assertTrue("empty category " + c, index.containsKey(c) && !index.get(c).isEmpty());
        }
        int total = 0;
        for (List<HelpTopic> l : index.values()) total += l.size();
        assertEquals(en.size(), total);
    }

    @Test
    public void roadmapPagesAreFiledWhereTheyBelong() {
        assertEquals(HelpCategory.TIME_SERIES, HelpCatalog.categoryOf("arima"));
        assertEquals(HelpCategory.TIME_SERIES, HelpCatalog.categoryOf("var"));
        assertEquals(HelpCategory.TIME_SERIES, HelpCatalog.categoryOf("fcast"));
        assertEquals(HelpCategory.PANEL, HelpCatalog.categoryOf("xtlogit"));
        assertEquals(HelpCategory.TESTS, HelpCatalog.categoryOf("ranksum"));
        assertEquals(HelpCategory.REGRESSION, HelpCatalog.categoryOf("qreg"));
        assertEquals(HelpCategory.GRAPHS, HelpCatalog.categoryOf("kdensity"));
        assertEquals(HelpCategory.DESCRIPTIVE, HelpCatalog.categoryOf("tabstat"));
        assertEquals(HelpCategory.IMPORT_EXPORT, HelpCatalog.categoryOf("putdocx"));
        // The Ukrainian text comes from the one translation layer the console uses too.
        assertEquals(com.ccs.statisticstudio.commands.AdvancedHelpUk.title("arima"),
                uk.find("arima").getTitle());
    }

    @Test
    public void coreCommandsHavePagesNow() {
        for (String name : new String[]{"regress", "summarize", "generate", "tabulate",
                "ttest", "scatter", "sysuse", "tsset", "describe"}) {
            assertNotNull("no page for " + name, en.find(name));
        }
    }

    @Test
    public void ukrainianLayerCoversEveryPage() {
        List<String> missing = new ArrayList<>();
        for (String name : AdvancedHelp.topics()) {
            if (!HelpCatalog.hasUkrainian(name)) missing.add(name);
        }
        assertTrue("pages without Ukrainian text: " + missing, missing.isEmpty());
        assertEquals("Лінійна регресія", uk.find("regress").getTitle());
        assertEquals("Linear regression", uk.find("regress").getEnglishTitle());
        assertEquals("Linear regression", en.find("regress").getTitle());
    }

    @Test
    public void namesAliasesAndAbbreviationsResolve() {
        assertEquals("regress", HelpCatalog.resolveName("reg"));
        assertEquals("summarize", HelpCatalog.resolveName("su"));
        assertEquals("by", HelpCatalog.resolveName("bysort"));
        assertEquals("preserve", HelpCatalog.resolveName("restore"));
        assertEquals("cd", HelpCatalog.resolveName("pwd"));
        assertEquals("return", HelpCatalog.resolveName("ereturn"));
        assertEquals("twoway", HelpCatalog.resolveName("lfit"));
        assertEquals("xtreg", HelpCatalog.resolveName("XTREG"));
        assertNull(HelpCatalog.resolveName("price"));
        assertNull(HelpCatalog.resolveName(""));
    }

    @Test
    public void theCommandUnderTheCaretIsFound() {
        String line = "bysort foreign: regress price mpg";
        assertEquals("regress", HelpCatalog.topicAt(line, line.indexOf("regress") + 2));
        assertEquals("by", HelpCatalog.topicAt(line, 1));
        // On a variable, the command it is an argument of.
        assertEquals("regress", HelpCatalog.topicAt(line, line.indexOf("price") + 1));
        assertEquals("by", HelpCatalog.topicAt(line, line.indexOf("foreign") + 1));
        String script = "sysuse auto\nsummarize price\n";
        assertEquals("summarize", HelpCatalog.topicAt(script, script.indexOf("price")));
        assertEquals("sysuse", HelpCatalog.topicAt(script, 0));
        assertNull(HelpCatalog.topicAt("", 0));
        assertNull(HelpCatalog.topicAt("price mpg", 2));
    }

    @Test
    public void aLongPressOpensHelpOnlyOnACommandInCommandPosition() {
        String line = "summarize price if foreign == 1";
        assertEquals("summarize", HelpCatalog.commandAt(line, 2));
        // `if' is a qualifier here, and a variable is a variable whatever it is called.
        assertNull(HelpCatalog.commandAt(line, line.indexOf("if") + 1));
        assertNull(HelpCatalog.commandAt(line, line.indexOf("price") + 1));
        String predict = "predict d, cooksd";
        assertNull(HelpCatalog.commandAt(predict, predict.indexOf(" d") + 1));
        for (String v : new String[]{"l", "g", "li", "ta", "su"}) {
            String cmd = "regress price " + v;
            assertNull(v, HelpCatalog.commandAt(cmd, cmd.length()));
        }
        // Commands after a prefix or a colon are still commands.
        String by = "bysort foreign: regress price mpg";
        assertEquals("regress", HelpCatalog.commandAt(by, by.indexOf("regress") + 1));
        String quiet = "quietly su price";
        assertEquals("summarize", HelpCatalog.commandAt(quiet, quiet.indexOf("su") + 1));
        String help = "help xtreg";
        assertEquals("xtreg", HelpCatalog.commandAt(help, help.length()));
        // A colon inside quotes starts nothing.
        String disp = "display \"note: su\"";
        assertNull(HelpCatalog.commandAt(disp, disp.indexOf("su") + 1));
        // Ctrl+Q on the variable falls back to its command, not to "describe".
        assertEquals("predict", HelpCatalog.topicAt(predict, predict.indexOf(" d") + 1));
        assertEquals("summarize", HelpCatalog.topicAt(line, line.indexOf("if") + 1));
    }

    @Test
    public void ifAndElseAreNotAliasesOfWhile() {
        assertNull(HelpCatalog.resolveName("if"));
        assertNull(HelpCatalog.resolveName("else"));
    }

    @Test
    public void anExactNameRanksFirst() {
        assertEquals("regress", en.search("regress").get(0).getName());
        assertEquals("regress", en.search("reg").get(0).getName());
        assertEquals("xtreg", en.search("xtreg").get(0).getName());
    }

    @Test
    public void aPrefixRanksAboveADescriptionMatch() {
        List<HelpTopic> r = en.search("xt");
        assertTrue(r.size() >= 3);
        for (int i = 0; i < 3; i++) {
            assertTrue(r.get(i).getName().startsWith("xt"));
        }
    }

    @Test
    public void titlesAreSearchedInBothLanguages() {
        assertEquals("margins", en.search("marginal effects").get(0).getName());
        assertTopContains(uk.search("регресія"), "regress", 5);
        // The English title still finds the page in the Ukrainian catalogue.
        assertTopContains(uk.search("histogram"), "histogram", 1);
    }

    @Test
    public void everyWordOfTheQueryMustMatch() {
        for (HelpTopic t : en.search("panel random")) {
            String all = (t.getName() + t.getEnglishTitle() + t.getEnglishDescription()
                    + t.getSyntax()).toLowerCase();
            assertTrue(t.getName(), all.contains("panel"));
        }
        assertTrue(en.search("zzzz-nothing").isEmpty());
        assertEquals(en.size(), en.search("  ").size());
    }

    @Test
    public void seeAlsoFollowsTheCommandsAPageUses() {
        assertTopContains(en.related(en.find("margins"), 8), "logit", 8);
        assertTopContains(en.related(en.find("hausman"), 8), "xtreg", 8);
        assertTopContains(en.related(en.find("hausman"), 8), "estimates", 8);
        for (HelpTopic t : en.all()) {
            List<HelpTopic> rel = en.related(t, 6);
            assertFalse(t.getName() + " lists itself", rel.contains(t));
            assertTrue(rel.size() <= 6);
        }
    }

    @Test
    public void examplesGroupIntoRunnableBlocks() {
        List<HelpTopic.ExampleBlock> foreach = en.find("foreach").getExamples();
        assertEquals(1, foreach.size());
        assertTrue(foreach.get(0).isMultiLine());

        List<HelpTopic.ExampleBlock> program = en.find("program").getExamples();
        assertEquals(2, program.size());
        assertTrue(program.get(0).text.endsWith("end"));
        assertEquals("quickreg price mpg", program.get(1).text);

        assertEquals(2, en.find("forvalues").getExamples().size());
        assertEquals(5, en.find("hausman").getExamples().size());
    }

    @Test
    public void optionsSplitIntoTermAndExplanation() {
        HelpTopic.Option first = en.find("xtreg").getOptions().get(0);
        assertEquals("fe", first.term);
        assertTrue(first.text.startsWith("Within"));
    }

    @Test
    public void theConsoleIndexListsEveryPage() {
        String index = en.renderConsoleIndex();
        for (HelpTopic t : en.all()) {
            assertTrue("index lacks " + t.getName(), index.matches("(?s).*\\b" + t.getName() + "\\b.*"));
        }
        for (String line : index.split("\n")) {
            assertTrue("index line too wide: " + line, line.length() <= 80);
        }
    }

    @Test
    public void tipsRotateDailyAndWrap() {
        assertEquals(0, GettingStarted.tipIndex(0, 5));
        assertEquals(1, GettingStarted.tipIndex(6, 5));
        assertEquals(4, GettingStarted.tipIndex(-1, 5));
        assertEquals(0, GettingStarted.tipIndex(42, 0));
    }

    @Test
    public void everyTipHasACommandInBothLanguages() throws Exception {
        for (String dir : new String[]{"values", "values-uk"}) {
            java.io.File f = new java.io.File("src/main/res/" + dir + "/strings.xml");
            if (!f.exists()) f = new java.io.File("app/src/main/res/" + dir + "/strings.xml");
            String xml = new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            int start = xml.indexOf("<string-array name=\"gs_tips\">");
            assertTrue(dir + " lacks gs_tips", start >= 0);
            String array = xml.substring(start, xml.indexOf("</string-array>", start));
            int items = array.split("<item>", -1).length - 1;
            assertEquals(dir, GettingStarted.TIPS.length, items);
        }
    }

    @Test
    public void quickStartStepsAreDocumentedCommands() {
        for (GettingStarted.Guide g : GettingStarted.Guide.values()) {
            assertFalse(g.getSteps().isEmpty());
            for (String step : g.getSteps()) {
                String cmd = ExampleRunPlanner.firstCommand(step);
                assertNotNull(g + ": no help page for " + cmd, HelpCatalog.resolveName(cmd));
            }
            assertFalse(g.toScript().isEmpty());
        }
        assertFalse(GettingStarted.Guide.WRITE_SCRIPT.toScript().contains("do analysis.do"));
    }

    private static void assertTopContains(List<HelpTopic> list, String name, int top) {
        for (int i = 0; i < Math.min(top, list.size()); i++) {
            if (list.get(i).getName().equals(name)) return;
        }
        List<String> names = new ArrayList<>();
        for (HelpTopic t : list) names.add(t.getName());
        throw new AssertionError(name + " not in the top " + top + " of " + names);
    }

    @Test
    public void everyOptionListHasAUkrainianTranslationWithTheSameTerms() {
        List<String> problems = new ArrayList<>();
        for (String name : AdvancedHelp.topics()) {
            HelpTopic e = en.find(name);
            HelpTopic u = uk.find(name);
            if (e == null || u == null || e.getOptions().isEmpty()) continue;
            if (e.getOptions().size() != u.getOptions().size()) {
                problems.add(name + ": count");
                continue;
            }
            boolean translated = false;
            for (int i = 0; i < e.getOptions().size(); i++) {
                HelpTopic.Option a = e.getOptions().get(i);
                HelpTopic.Option b = u.getOptions().get(i);
                if (!a.term.equals(b.term)) problems.add(name + ": term " + a.term + " vs " + b.term);
                if (!a.text.equals(b.text)) translated = true;
            }
            if (!translated && e.getOptions().stream().anyMatch(o -> o.text.matches(".*[a-z]{4,} [a-z]{3,}.*"))) {
                problems.add(name + ": untranslated");
            }
        }
        assertTrue("Ukrainian options: " + problems, problems.isEmpty());
    }
}
