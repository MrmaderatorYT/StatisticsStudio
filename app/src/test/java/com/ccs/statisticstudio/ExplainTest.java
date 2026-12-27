package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Locale;

/** {@code explain} says what the numbers say: the same direction, the same size, both languages. */
public class ExplainTest extends CommandTestBase {

    @Before
    public void patients() throws Exception {
        language("en");
        context().setActiveDataFrame(loadSample("clinic"));
        clearMessages();
    }

    @After
    public void restoreLanguage() {
        AdvancedHelpUk.setLocaleSource(null);
    }

    private static void language(String code) {
        AdvancedHelpUk.setLocaleSource(() -> new Locale(code));
    }

    /** The explanation of {@code line} on one line, without the wrapping. */
    private String explain(String line) {
        clearMessages();
        run(line);
        assertTrue(line + errors(), errors().isEmpty());
        clearMessages();
        run("explain");
        assertTrue(line + errors(), errors().isEmpty());
        return allOutput().replace('\u00a0', ' ').replaceAll("\\s+", " ");
    }

    private static void has(String text, String fragment) {
        assertTrue("\"" + fragment + "\" is not in: " + text, text.contains(fragment));
    }

    private static final String[] EVERY_KIND = {
            "ttest age == 50", "ttest bp_after, by(drug) unequal", "ttest bp_before == bp_after",
            "ranksum bp_after, by(drug)", "signrank bp_before = bp_after", "oneway bp_after severity",
            "kwallis bp_after, by(severity)", "tabulate drug relapse, chi2 V", "tabulate smoker relapse, exact",
            "correlate bp_before bp_after", "spearman age marker", "ktau age severity", "pwcorr age bp_before, sig",
            "prtest relapse, by(drug)", "prtest relapse == 0.5", "swilk marker",
            "regress bp_after bp_before i.drug", "logit relapse i.drug severity", "probit relapse age",
            "ologit severity age", "sts test drug", "stcox i.drug severity", "roctab relapse marker",
            "roccomp relapse marker severity", "misstable summarize", "power twomeans 0 5, sd(10)",
            "power twomeans 0 5, sd(10) n(50)", "ciwidth oneproportion, width(0.06)", "ciwidth onemean, width(4) sd(15)"};

    @Test
    public void everyKindIsExplainedInBothLanguages() {
        run("stset weeks, failure(relapse)");
        for (String code : new String[]{"en", "uk"}) {
            language(code);
            for (String line : EVERY_KIND) {
                String text = explain(line);
                has(text, line);
                for (String part : code.equals("en")
                        ? new String[]{"What came out", "What does not follow"}
                        : new String[]{"Що вийшло", "Чого з цього не випливає"}) has(text, part);
                for (String wrong : new String[]{"NaN", "null", "Infinity", "{", "  "}) {
                    assertFalse(line + ": " + text, text.contains(wrong));
                }
                boolean cyrillic = text.matches(".*[а-яіїєґ].*");
                assertEquals(line + ": " + text, code.equals("uk"), cyrillic);
            }
        }
    }

    @Test
    public void theLargerGroupIsNamedAndTheIntervalFollowsIt() {
        String text = explain("ttest bp_after, by(drug) unequal");
        has(text, "higher in drug = 0");
        assertFalse(text, text.contains("run from -"));
        has(text, "Chance alone explains it poorly");
        has(text, "Significant does not mean important");
        text = explain("ttest bp_before, by(drug)");
        has(text, "does not prove that there is no effect");
    }

    @Test
    public void levelsOfACodeAreToldAsGroups() {
        has(explain("logit relapse i.drug severity"), "drug = 1 instead of drug = 0");
    }

    @Test
    public void onlyTheLastResultIsExplained() {
        run("explain");
        assertErrorContains("r(301)");
        explain("ttest age == 50");
        clearMessages();
        run("ttest nosuch == 5");
        run("explain");
        assertErrorContains("the last command failed");
        clearMessages();
        // Asking again does not turn the failure into a success.
        run("explain");
        assertErrorContains("the last command failed");
        clearMessages();
        run("summarize age");
        run("explain");
        assertNoErrors();
        run("explain age");
        assertErrorContains("r(198)");
    }

    @Test
    public void runningTextFitsANarrowConsole() {
        for (String lang : new String[]{"en", "uk"}) {
            language(lang);
            for (int columns : new int[]{46, 200}) {
                context().setTextColumns(columns);
                int limit = Math.min(columns, ExecutionContext.WIDEST_TEXT);
                run("ttest bp_after, by(drug)");
                clearMessages();
                run("explain");
                assertNoErrors();
                int longest = 0;
                for (String line : allOutput().split("\n")) longest = Math.max(longest, line.length());
                assertTrue(lang + " " + longest, longest <= limit && longest > limit - 14);
            }
        }
        language("en");
        context().setTextColumns(40);
        clearMessages();
        run("demo ci");
        has(allOutput(), "Each sample gives its own interval. A\nsingle one either contains the\npopulation mean");
    }

    @Test
    public void helpExistsInBothLanguages() {
        for (String c : new String[]{"esize", "power", "ciwidth", "misstable", "roctab", "roccomp", "lroc", "lsens",
                "stset", "sts", "stsum", "stcox", "demo", "explain", "ttest", "estat", "pwmean", "dunntest", "mixed", "mi",
                "oneway", "predict", "set"}) {
            language("en");
            clearMessages();
            CommandDispatcher.execute("help " + c, context());
            assertNoErrors();
            has(allOutput(), "Syntax");
            String title = AdvancedHelpUk.title(c);
            assertTrue(c, title != null && title.matches(".*[а-яіїєґ].*"));
            language("uk");
            clearMessages();
            run("help " + c);
            has(allOutput(), title);
            // Every option is translated: a page whose lists differ in length shows English ones.
            for (String line : allOutput().split("\n")) {
                assertFalse(c + ": " + line, line.matches(".*\\) +[A-Z][a-z]+ [a-z]+ [a-z]+.*"));
            }
        }
    }
}
