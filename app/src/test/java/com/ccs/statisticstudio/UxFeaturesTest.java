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

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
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

    @Test
    public void completesCommandNamesInCommandPosition() {
        AutocompleteEngine.Result r = AutocompleteEngine.complete("reg", 3, df().getColumnNames(), 1, 8);
        assertTrue(r.commandPosition);
        assertTrue(r.suggestions.contains("regress"));
        assertEquals("regress ", r.apply("reg", "regress"));
        assertEquals(8, r.cursorAfter("reg", "regress"));
    }

    @Test
    public void commandListIncludesHelpTopics() {
        List<String> all = AutocompleteEngine.allCommands();
        for (String t : AdvancedHelp.topics()) assertTrue(t, all.contains(t));
        assertTrue(all.contains("xtreg"));
        assertTrue(all.contains("sysuse"));
    }

    @Test
    public void completesVariablesAfterCommand() {
        String text = "regress price we";
        AutocompleteEngine.Result r = AutocompleteEngine.complete(text, text.length(), df().getColumnNames(), 1, 8);
        assertFalse(r.commandPosition);
        assertEquals(Arrays.asList("weight"), r.suggestions);
        assertEquals("regress price weight ", r.apply(text, "weight"));
    }

    @Test
    public void commandPositionAfterPrefixesAndByAndNewLine() {
        String t1 = "quietly su";
        assertTrue(AutocompleteEngine.complete(t1, t1.length(), df().getColumnNames(), 1, 8)
                .suggestions.contains("summarize"));
        String t2 = "bysort foreign: su";
        assertTrue(AutocompleteEngine.complete(t2, t2.length(), df().getColumnNames(), 1, 8)
                .suggestions.contains("summarize"));
        String t3 = "sysuse auto\nlis";
        assertTrue(AutocompleteEngine.complete(t3, t3.length(), df().getColumnNames(), 1, 8)
                .suggestions.contains("list"));
        String t4 = "regress price L.mp";
        AutocompleteEngine.Result r4 = AutocompleteEngine.complete(t4, t4.length(), df().getColumnNames(), 1, 8);
        assertEquals(Arrays.asList("mpg"), r4.suggestions);
    }

    @Test
    public void noSuggestionsInCommentsOrStrings() {
        String t = "* reg";
        assertTrue(AutocompleteEngine.complete(t, t.length(), df().getColumnNames(), 1, 8).suggestions.isEmpty());
        String s = "display \"pri";
        assertTrue(AutocompleteEngine.complete(s, s.length(), df().getColumnNames(), 1, 8).suggestions.isEmpty());
    }

    @Test
    public void midTokenReplacementKeepsTail() {
        String text = "summarize pr mpg";
        AutocompleteEngine.Result r = AutocompleteEngine.complete(text, 12, df().getColumnNames(), 1, 8);
        assertEquals("pr", r.prefix);
        assertEquals("summarize price mpg", r.apply(text, "price"));
    }

    @Test
    public void registeredCommandsAppear() {
        AutocompleteEngine.registerCommands(Arrays.asList("zzzuxtest"));
        String t = "zzzux";
        assertTrue(AutocompleteEngine.complete(t, t.length(), null, 1, 8).suggestions.contains("zzzuxtest"));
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
        assertTrue(d.getColumnNames().containsAll(Arrays.asList("date", "gdp", "inflation", "unemp", "interest")));
        context().setActiveDataFrame(d);
        clearMessages();
        runAll("tsset t", "generate lgdp = ln(gdp)", "regress interest inflation unemp");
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
