package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelp;
import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.ui.LineCommenter;
import com.ccs.statisticstudio.ui.autocomplete.AutocompleteEngine;
import com.ccs.statisticstudio.ui.autocomplete.CommandSignatures;
import com.ccs.statisticstudio.ui.autocomplete.CompletionItem;
import com.ccs.statisticstudio.ui.autocomplete.Replacement;
import com.ccs.statisticstudio.ui.autocomplete.UsageTracker;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class UxFeaturesTest extends CommandTestBase {

    private static File asset(String name) {
        File f = new File("src/main/assets/" + name);
        if (!f.exists()) f = new File("app/src/main/assets/" + name);
        return f;
    }

    // ---- Autocomplete ---------------------------------------------------------
    // The engine itself is covered by autocomplete.AutocompleteEngineTest; these check it
    // against a real dataset loaded through the command pipeline.

    private AutocompleteEngine engine() {
        final DataFrame data = df();
        AutocompleteEngine.DataSource src = new AutocompleteEngine.DataSource() {
            @Override
            public List<AutocompleteEngine.VariableInfo> variables() {
                List<AutocompleteEngine.VariableInfo> out = new ArrayList<>();
                for (String n : data.getColumnNames()) out.add(new AutocompleteEngine.VariableInfo(n, "double", null));
                return out;
            }
        };
        return new AutocompleteEngine(CommandSignatures.get(), src, new UsageTracker());
    }

    private static List<String> labels(List<CompletionItem> items) {
        List<String> out = new ArrayList<>();
        for (CompletionItem i : items) out.add(i.label);
        return out;
    }

    private static String apply(String text, CompletionItem item) {
        Replacement r = item.replacement();
        return text.substring(0, r.start) + r.text + text.substring(r.end);
    }

    private static CompletionItem item(List<CompletionItem> items, String label) {
        for (CompletionItem i : items) if (i.label.equals(label)) return i;
        throw new AssertionError("no " + label + " in " + labels(items));
    }

    @Test
    public void completesCommandNamesInCommandPosition() {
        List<CompletionItem> r = engine().complete("reg", 3);
        assertEquals("regress", r.get(0).label);
        assertEquals(CompletionItem.Kind.COMMAND, r.get(0).kind);
    }

    @Test
    public void commandListIncludesHelpTopics() {
        CommandSignatures sigs = CommandSignatures.get();
        for (String t : AdvancedHelp.topics()) assertTrue(t, sigs.find(t) != null || sigs.helpTopics().contains(t));
        assertNotNull(sigs.find("xtreg"));
        assertNotNull(sigs.find("sysuse"));
    }

    @Test
    public void completesVariablesAfterCommand() {
        String text = "regress price we";
        List<CompletionItem> r = engine().complete(text, text.length());
        assertEquals("weight", r.get(0).label);
        assertEquals("regress price weight ", apply(text, r.get(0)));
    }

    @Test
    public void commandPositionAfterPrefixesAndBy() {
        AutocompleteEngine e = engine();
        assertTrue(labels(e.complete("quietly su", 10)).contains("summarize"));
        String t2 = "bysort foreign: su";
        assertTrue(labels(e.complete(t2, t2.length())).contains("summarize"));
        String t4 = "regress price L.mp";
        assertEquals("mpg", e.complete(t4, t4.length()).get(0).label);
    }

    @Test
    public void noSuggestionsInComments() {
        String t = "* reg";
        assertTrue(engine().complete(t, t.length()).isEmpty());
    }

    @Test
    public void midTokenReplacementKeepsTail() {
        String text = "summarize pr mpg";
        List<CompletionItem> r = engine().complete(text, 12);
        assertEquals("summarize price mpg", apply(text, item(r, "price")));
    }

    // ---- Ukrainian help --------------------------------------------------------

    @Test
    public void everyHelpPageHasUkrainianTranslation() {
        for (String topic : AdvancedHelp.topics()) {
            assertTrue("missing uk help for " + topic, AdvancedHelpUk.hasTranslation(topic));
        }
    }

    @Test
    public void helpIsUkrainianUnderUkLocaleAndEnglishOtherwise() {
        final Locale[] app = {Locale.forLanguageTag("uk-UA")};
        AdvancedHelpUk.setLocaleSource(() -> app[0]);
        try {
            clearMessages();
            run("help xtreg");
            assertNoErrors();
            String out = allOutput();
            assertTrue(out, out.contains("Синтаксис"));
            assertTrue(out, out.contains("фіксованими"));
            assertTrue(out, out.contains("xtreg depvar"));

            app[0] = Locale.US;
            clearMessages();
            run("help xtreg");
            assertTrue(allOutput().contains("Syntax"));
            assertFalse(allOutput().contains("Синтаксис"));
        } finally {
            AdvancedHelpUk.setLocaleSource(null);
        }
    }

    @Test
    public void untranslatedPageFallsBackToEnglish() {
        AdvancedHelpUk.setLocaleSource(() -> Locale.forLanguageTag("uk"));
        try {
            assertNotNull(AdvancedHelp.page("egen"));
            assertTrue(AdvancedHelp.page("egen").contains("Назва"));
            assertEquals(null, AdvancedHelp.page("nosuchcommand"));
        } finally {
            AdvancedHelpUk.setLocaleSource(null);
        }
    }

    // ---- Datasets ------------------------------------------------------------------

    private DataFrame load(String name) throws Exception {
        try (InputStream is = new FileInputStream(asset(name))) {
            return CsvManager.loadFromStream(is, name);
        }
    }

    @Test
    public void nlswPanelShapeAndPanelEstimation() throws Exception {
        DataFrame d = load("nlsw_panel.csv");
        assertEquals(2000, d.getRowCount());
        assertEquals(Arrays.asList("idcode", "year", "age", "grade", "ln_wage", "tenure", "union", "south"),
                d.getColumnNames());
        context().setActiveDataFrame(d);
        clearMessages();
        runAll("xtset idcode year", "generate age2 = age^2",
                "xtreg ln_wage age age2 tenure union, fe");
        assertNoErrors();
        // Data generated with tenure effect 0.035 and union premium 0.12; FE is consistent.
        clearMessages();
        run("display _b[tenure]");
        double bTenure = Double.parseDouble(lastOutput().trim());
        assertEquals(0.035, bTenure, 0.01);
        clearMessages();
        run("display _b[union]");
        double bUnion = Double.parseDouble(lastOutput().trim());
        assertEquals(0.12, bUnion, 0.04);
    }

    @Test
    public void tsmacroShapeAndTimeSeriesOperators() throws Exception {
        DataFrame d = load("tsmacro.csv");
        assertEquals(120, d.getRowCount());
        assertTrue(d.getColumnNames().containsAll(Arrays.asList("t", "gdp", "growth", "inflation", "interest")));
        context().setActiveDataFrame(d);
        clearMessages();
        runAll("tsset t", "generate lgdp = ln(gdp)", "regress interest inflation growth");
        assertNoErrors();
    }

    @Test
    public void exampleScriptsExist() {
        File dir = asset("examples");
        String[] files = dir.list((f, n) -> n.endsWith(".do"));
        assertNotNull(files);
        assertTrue(files.length >= 5);
    }

    // ---- Ctrl+/ comment toggle ----------------------------------------------------

    @Test
    public void toggleCommentRoundTrip() {
        String text = "sysuse auto\nregress price mpg\nsummarize";
        LineCommenter.Edit e = LineCommenter.toggle(text, 0, 25);
        String commented = text.substring(0, e.start) + e.replacement + text.substring(e.end);
        assertEquals("* sysuse auto\n* regress price mpg\nsummarize", commented);
        LineCommenter.Edit back = LineCommenter.toggle(commented, 0, 20);
        String restored = commented.substring(0, back.start) + back.replacement + commented.substring(back.end);
        assertEquals(text, restored);
    }
}
