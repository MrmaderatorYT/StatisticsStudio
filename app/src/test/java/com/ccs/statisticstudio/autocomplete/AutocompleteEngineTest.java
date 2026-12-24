package com.ccs.statisticstudio.autocomplete;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.ui.autocomplete.AutocompleteEngine;
import com.ccs.statisticstudio.ui.autocomplete.CommandSignatures;
import com.ccs.statisticstudio.ui.autocomplete.CompletionItem;
import com.ccs.statisticstudio.ui.autocomplete.GhostHint;
import com.ccs.statisticstudio.ui.autocomplete.LineContext;
import com.ccs.statisticstudio.ui.autocomplete.ParamKind;
import com.ccs.statisticstudio.ui.autocomplete.ParameterInfo;
import com.ccs.statisticstudio.ui.autocomplete.UsageTracker;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The completion engine on plain strings: slots, inline hints, ranking and the edits it makes. */
public class AutocompleteEngineTest {

    private AutocompleteEngine engine;

    private static final class FakeSource implements AutocompleteEngine.DataSource {
        @Override
        public List<AutocompleteEngine.VariableInfo> variables() {
            return Arrays.asList(
                    new AutocompleteEngine.VariableInfo("make", "str18", "Make and Model"),
                    new AutocompleteEngine.VariableInfo("price", "int", "Price"),
                    new AutocompleteEngine.VariableInfo("mpg", "int", "Mileage (mpg)"),
                    new AutocompleteEngine.VariableInfo("rep78", "int", "Repair Record 1978"),
                    new AutocompleteEngine.VariableInfo("weight", "int", "Weight (lbs.)"),
                    new AutocompleteEngine.VariableInfo("foreign", "byte", "Car origin"));
        }

        @Override
        public List<AutocompleteEngine.DatasetInfo> datasets() {
            return Arrays.asList(
                    new AutocompleteEngine.DatasetInfo("auto", "1978 Automobile Data"),
                    new AutocompleteEngine.DatasetInfo("census", "1980 Census Data by State"));
        }

        @Override
        public List<AutocompleteEngine.FileInfo> listFiles(String dir) {
            if (dir.equals("")) {
                return Arrays.asList(
                        new AutocompleteEngine.FileInfo("data", true),
                        new AutocompleteEngine.FileInfo("my folder", true),
                        new AutocompleteEngine.FileInfo("auto.dta", false),
                        new AutocompleteEngine.FileInfo("sales 2024.csv", false),
                        new AutocompleteEngine.FileInfo("analysis.do", false),
                        new AutocompleteEngine.FileInfo("notes.txt", false),
                        new AutocompleteEngine.FileInfo("budget.xlsx", false),
                        new AutocompleteEngine.FileInfo("survey.sav", false));
            }
            if (dir.equals("data/")) {
                return Collections.singletonList(new AutocompleteEngine.FileInfo("panel.csv", false));
            }
            return Collections.emptyList();
        }

        @Override
        public List<String> projects() {
            return Collections.singletonList("Thesis Work");
        }

        @Override
        public List<String> estimates() {
            return Arrays.asList("m1", "m2");
        }
    }

    @Before
    public void setUp() {
        engine = new AutocompleteEngine(CommandSignatures.get(), new FakeSource(), new UsageTracker());
    }

    // ---- helpers ----------------------------------------------------------------------

    private LineContext at(String line) {
        return engine.analyze(line, line.length());
    }

    private GhostHint ghost(String line) {
        return engine.ghost(line, line.length());
    }

    private List<CompletionItem> items(String line) {
        return engine.complete(line, line.length());
    }

    private List<String> labels(String line) {
        List<String> out = new ArrayList<>();
        for (CompletionItem i : items(line)) out.add(i.label);
        return out;
    }

    private CompletionItem find(String line, String label) {
        for (CompletionItem i : items(line)) {
            if (i.label.equals(label)) return i;
        }
        throw new AssertionError("no completion " + label + " for <" + line + "> in " + labels(line));
    }

    private String accept(String line, CompletionItem item) {
        return item.replacement().preview(line);
    }

    // ---- which slot is current ------------------------------------------------------

    @Test
    public void currentParameterFollowsTheCaret() {
        assertEquals(LineContext.State.COMMAND_NAME, at("regr").state());
        assertEquals(0, at("regress ").paramIndex());
        assertEquals(0, at("regress pri").paramIndex());
        assertEquals(1, at("regress price ").paramIndex());
        assertEquals(1, at("regress price mpg").paramIndex());
        assertEquals(1, at("regress price mpg weight ").paramIndex());
        assertEquals(ParamKind.VARLIST, at("regress price mpg ").currentParam().kind);

        // Caret in the middle of the line: only what lies before it counts.
        LineContext mid = engine.analyze("regress price mpg, robust", "regress pr".length());
        assertEquals(0, mid.paramIndex());
        assertEquals("pr", mid.partial());
        assertEquals("regress ".length(), mid.replaceStart());
        assertEquals("regress price".length(), mid.replaceEnd());
    }

    @Test
    public void argumentKindsAreRecognised() {
        assertEquals(ParamKind.DATASET, at("sysuse ").slotKind());
        assertEquals(ParamKind.FILE_PATH, at("use ").slotKind());
        assertEquals(ParamKind.FOLDER, at("cd ").slotKind());
        assertEquals(ParamKind.COMMAND, at("help ").slotKind());
        assertEquals(ParamKind.NEWVAR, at("generate ").slotKind());
        assertEquals(ParamKind.EXPRESSION, at("generate lp = ln(pr").slotKind());
        assertEquals("pr", at("generate lp = ln(pr").partial());
        assertEquals(ParamKind.ESTIMATE, at("hausman ").slotKind());
        assertEquals(ParamKind.PLOT, at("twoway (sc").slotKind());
        assertEquals(ParamKind.EXPRESSION, at("twoway (scatter pr").slotKind());
        assertEquals(ParamKind.WEIGHT, at("regress price mpg [fw").slotKind());
        assertEquals(ParamKind.VARNAME, at("regress price mpg [fweight = we").slotKind());

        LineContext quoted = at("use \"au");
        assertEquals(LineContext.State.QUOTED, quoted.state());
        assertEquals(ParamKind.FILE_PATH, quoted.slotKind());
        assertEquals("au", quoted.partial());

        LineContext opt = at("regress price mpg, ro");
        assertEquals(LineContext.State.OPTION_NAME, opt.state());
        assertEquals("ro", opt.partial());

        LineContext vce = at("regress price mpg, vce(");
        assertEquals(LineContext.State.OPTION_ARG, vce.state());
        assertEquals(ParamKind.CHOICE, vce.slotKind());
        assertEquals("vce", vce.option().name);

        LineContext cluster = at("regress price mpg, vce(cluster fo");
        assertEquals(ParamKind.VARNAME, cluster.slotKind());
        assertEquals("fo", cluster.partial());

        LineContext cond = at("summarize price if mp");
        assertEquals(ParamKind.EXPRESSION, cond.slotKind());
        assertEquals("mp", cond.partial());

        LineContext factor = at("regress price i.re");
        assertEquals("re", factor.partial());
        assertEquals("i.", factor.partialPrefix());
    }

    @Test
    public void prefixesAreSkipped() {
        assertEquals(LineContext.State.COMMAND_NAME, at("quietly reg").state());
        assertEquals("reg", at("quietly reg").partial());
        assertEquals(LineContext.State.COMMAND_NAME, at("capture noisily su").state());
        assertEquals(LineContext.State.COMMAND_NAME, at("bysort foreign: summ").state());
        assertEquals("regress", at("by foreign: regress price ").command().name);
        assertEquals(1, at("by foreign: regress price ").paramIndex());
        assertEquals(ParamKind.VARLIST, at("bysort fo").slotKind());
        assertEquals("summarize", at(". summarize pr").command().name);
        assertEquals(LineContext.State.NONE, at("* comment regress").state());
    }

    // ---- inline hints ---------------------------------------------------------------

    @Test
    public void ghostAfterCdShowsQuotedFolderAndInsertsQuotes() {
        GhostHint g = ghost("cd ");
        assertNotNull(g);
        assertEquals("\"folder\"", g.text);
        assertEquals(0, g.highlightStart);
        assertEquals(8, g.highlightEnd);
        assertEquals("cd \"|\"", g.accept.preview("cd "));

        GhostHint bare = ghost("cd");
        assertEquals(" \"folder\"", bare.text);
        assertEquals("cd \"|\"", bare.accept.preview("cd"));

        GhostHint inside = ghost("cd \"");
        assertEquals("folder\"", inside.text);
        assertTrue(inside.openPopup);
    }

    @Test
    public void ghostShrinksAsArgumentsAreTyped() {
        assertEquals("depvar [indepvars] [if] [in] [weight] [, options]", ghost("regress ").text);
        assertEquals("depvar", ghost("regress ").text.substring(0, ghost("regress ").highlightEnd));
        GhostHint second = ghost("regress price ");
        assertEquals("[indepvars] [if] [in] [weight] [, options]", second.text);
        assertEquals("[indepvars]", second.text.substring(second.highlightStart, second.highlightEnd));
        assertEquals("[if] [in] [weight] [, options]", ghost("regress price mpg ").text);
        assertFalse(ghost("regress price mpg ").hasHighlight());
        assertEquals(" [indepvars] [if] [in] [weight] [, options]", ghost("regress pri").text);
        assertNull("no hint while the caret is not at the end", engine.ghost("regress  x", 8));
    }

    @Test
    public void ghostCompletesTheCommandName() {
        GhostHint g = ghost("regr");
        assertEquals("ess depvar [indepvars] [if] [in] [weight] [, options]", g.text);
        assertEquals("regress |", g.accept.preview("regr"));
        assertEquals("dataset [, clear]", ghost("sysuse ").text);
        assertTrue(ghost("sysuse ").openPopup);
        assertNull(ghost("sysuse ").accept);
        assertEquals("import delimited \"|\"", ghost("import").accept.preview("import"));
    }

    @Test
    public void ghostOffersKeywordAlternativesAndOptions() {
        assertEquals("{delimited|excel|spss|json} \"filename\" [, options]", ghost("import ").text);
        assertEquals("import delimited |", ghost("import ").accept.preview("import "));
        assertTrue(ghost("regress price mpg, ").text.startsWith("robust vce(robust|cluster clustvar) cluster(varname)"));
        GhostHint opt = ghost("regress price mpg, vc");
        assertEquals("e(robust|cluster clustvar)", opt.text);
        assertEquals("regress price mpg, vce(|)", opt.accept.preview("regress price mpg, vc"));
        GhostHint assign = ghost("generate x ");
        assertEquals("= exp [if] [in]", assign.text);
        assertEquals("generate x = |", assign.accept.preview("generate x "));
    }

    @Test
    public void acceptingTheOptionsSlotInsertsTheComma() {
        // tabulate's last slots are [if] [in]; summarize ends with options.
        String line = "esttab m1 m2 using \"t.tex\" ";
        GhostHint opts = ghost(line);
        assertEquals("[, options]", opts.text);
        assertEquals("esttab m1 m2 using \"t.tex\", |", opts.accept.preview(line));
    }

    // ---- completion list ------------------------------------------------------------

    @Test
    public void commandsRankPrefixThenFuzzyThenUsage() {
        assertEquals("xtreg", labels("xtr").get(0));
        assertTrue(labels("lfc").contains("lfitci"));
        assertFalse(labels("lfc").contains("regress"));

        List<String> re = labels("re");
        assertEquals("regress", re.get(0));
        engine.recordUse(find("re", "replace"));
        assertEquals("replace", labels("re").get(0));

        // An exact name beats everything else.
        assertEquals("cd", labels("cd").get(0));
        assertEquals("display", labels("di").get(0));
    }

    @Test
    public void commandVariantsAreSeparateRows() {
        List<CompletionItem> cd = new ArrayList<>();
        for (CompletionItem i : items("cd")) {
            if (i.label.equals("cd")) cd.add(i);
        }
        assertEquals(2, cd.size());
        assertEquals("\"folder\"", cd.get(0).tail);
        assertEquals("", cd.get(1).tail);
        assertEquals("cd \"|\"", accept("cd", cd.get(0)));
        assertEquals("cd|", accept("cd", cd.get(1)));
        assertEquals(CommandSignatures.Category.FILES, cd.get(0).category);

        CompletionItem regress = find("regre", "regress");
        assertEquals("depvar [indepvars] [if] [in] [weight] [, options]", regress.tail);
        assertEquals("regress |", accept("regre", regress));
        // A name typed in front of existing arguments is completed without a snippet.
        CompletionItem mid = engine.complete("regre price", 5).get(0);
        assertEquals("regress| price", mid.replacement().preview("regre price"));

        CompletionItem excel = null;
        for (CompletionItem i : items("impo")) {
            if (i.tail.startsWith("excel")) excel = i;
        }
        assertNotNull(excel);
        assertEquals("import excel \"|\"", accept("impo", excel));
    }

    @Test
    public void datasetsVariablesAndOptionsAreOffered() {
        assertEquals(Arrays.asList("auto", "census"), labels("sysuse "));
        assertEquals("1978 Automobile Data", find("sysuse ", "auto").tail);
        assertEquals("sysuse census|", accept("sysuse c", find("sysuse c", "census")));

        assertEquals("price", labels("regress p").get(0));
        CompletionItem price = find("regress p", "price");
        assertEquals("int", price.typeText);
        assertEquals("Price", price.tail);
        assertEquals("regress price |", accept("regress p", price));
        assertEquals("regress price i.rep78 |", accept("regress price i.re", find("regress price i.re", "rep78")));
        assertEquals("summarize price if mpg|", accept("summarize price if m", find("summarize price if m", "mpg")));

        assertEquals("robust", labels("regress price mpg, r").get(0));
        CompletionItem vce = find("regress price mpg, ", "vce");
        assertEquals("(robust|cluster clustvar)", vce.tail);
        assertEquals("regress price mpg, vce(|)", accept("regress price mpg, ", vce));
        assertEquals(Arrays.asList("robust", "cluster"), labels("regress price mpg, vce("));
        assertEquals("regress price mpg, vce(cluster |)",
                engine.complete("regress price mpg, vce()", 23).get(1).replacement().preview("regress price mpg, vce()"));
        assertTrue(labels("regress price mpg, vce(cluster ").contains("foreign"));
        assertFalse("used options are not offered twice",
                labels("regress price mpg, robust ").contains("robust"));

        assertTrue(labels("estat ").containsAll(Arrays.asList("ic", "vce", "hettest", "bgodfrey")));
        assertTrue(labels("estat bgodfrey, ").contains("lags"));
        assertEquals("(numlist)", find("estat bgodfrey, ", "lags").tail);
        assertTrue(labels("help reg").contains("regress"));
        assertTrue(labels("graph ").contains("export"));
        assertTrue(labels("estimates ").containsAll(Arrays.asList("store", "restore", "drop", "dir", "clear")));
        assertEquals(Arrays.asList("m1", "m2"), labels("estimates restore "));
        assertTrue(labels("twoway (sc").contains("scatter"));
        assertTrue(labels("egen avg = me").contains("mean"));
        assertEquals("egen avg = mean(|)", accept("egen avg = me", find("egen avg = me", "mean")));
        assertTrue(labels("collapse (me").contains("(mean)"));
        assertTrue(labels("theme ").contains("amoled"));
    }

    @Test
    public void filesAndFoldersAreQuoted() {
        // cd offers folders and projects, never files, and always quotes.
        List<String> cd = labels("cd ");
        assertTrue(cd.contains("data/"));
        assertTrue(cd.contains("Thesis Work"));
        assertFalse(cd.contains("auto.dta"));
        assertEquals("cd \"data\"|", accept("cd ", find("cd ", "data/")));
        assertEquals("cd \"Thesis Work\"|", accept("cd ", find("cd ", "Thesis Work")));

        // use: only datasets; a folder descends instead of finishing the path.
        List<String> use = labels("use ");
        assertTrue(use.contains("auto.dta"));
        assertTrue(use.contains("sales 2024.csv"));
        assertFalse(use.contains("analysis.do"));
        assertEquals("use \"auto.dta\"|", accept("use ", find("use ", "auto.dta")));
        assertEquals("use \"data/|", accept("use ", find("use ", "data/")));
        assertEquals("use \"auto.dta\"|", accept("use \"au", find("use \"au", "auto.dta")));
        assertEquals("use \"auto.dta\"|, clear",
                engine.complete("use \"au\", clear", 7).get(0).replacement().preview("use \"au\", clear"));
        assertEquals("use \"data/panel.csv\"|", accept("use \"data/p", find("use \"data/p", "panel.csv")));

        assertEquals(Collections.singletonList("analysis.do"), filesOnly(labels("do ")));
        assertTrue(labels("import delimited ").contains("sales 2024.csv"));
        assertFalse(labels("import delimited ").contains("auto.dta"));
    }

    private static List<String> filesOnly(List<String> labels) {
        List<String> out = new ArrayList<>();
        for (String l : labels) {
            if (!l.endsWith("/")) out.add(l);
        }
        return out;
    }

    @Test
    public void autoPopupOpensForClosedListsOnly() {
        assertTrue(engine.shouldAutoPopup("sysuse ", 7));
        assertTrue(engine.shouldAutoPopup("cd ", 3));
        assertTrue(engine.shouldAutoPopup("regress price mpg,", 18));
        assertTrue(engine.shouldAutoPopup("regress price mpg, vce(", 23));
        assertTrue(engine.shouldAutoPopup("reg", 3));
        assertFalse(engine.shouldAutoPopup("regress ", 8));
        assertFalse(engine.shouldAutoPopup("", 0));
        assertFalse(engine.shouldAutoPopup("summarize price if ", 19));
    }

    // ---- parameter info -------------------------------------------------------------

    @Test
    public void parameterInfoMarksTheCurrentSlotInEveryVariant() {
        ParameterInfo info = engine.parameterInfo("regress price mpg", 17);
        assertNotNull(info);
        assertEquals(1, info.lines.size());
        ParameterInfo.Line l = info.lines.get(0);
        assertEquals("regress depvar [indepvars] [if] [in] [weight] [, options]", l.text);
        assertEquals("[indepvars]", l.text.substring(l.highlightStart, l.highlightEnd));
        assertEquals("Linear regression (OLS)", info.description);

        ParameterInfo cd = engine.parameterInfo("cd ", 3);
        assertEquals(2, cd.lines.size());
        assertEquals("\"folder\"", cd.lines.get(0).text.substring(cd.lines.get(0).highlightStart,
                cd.lines.get(0).highlightEnd));

        ParameterInfo opt = engine.parameterInfo("regress price, vce(", 19);
        ParameterInfo.Line ol = opt.lines.get(0);
        assertEquals("[, options]", ol.text.substring(ol.highlightStart, ol.highlightEnd));
        assertEquals("vce(robust|cluster clustvar) \u2014 Alternative variance estimators.", opt.optionNote);

        ParameterInfo est = engine.parameterInfo("estimates store ", 16);
        assertTrue(est.lines.get(0).fits);
        assertFalse(est.lines.get(1).fits);

        engine.setUkrainian(true);
        assertEquals("Лінійна регресія (МНК)", engine.parameterInfo("regress ", 8).description);
    }

    @Test
    public void usageSurvivesSerialisation() {
        UsageTracker t = new UsageTracker();
        t.record("cmd:tabulate");
        t.record("cmd:tabulate");
        t.record("var:price");
        UsageTracker back = UsageTracker.deserialize(t.serialize());
        assertTrue(back.score("cmd:tabulate") > back.score("var:price") - 1);
        assertTrue(back.score("cmd:tabulate") > 0);
        assertEquals(0.0, back.score("cmd:never"), 0.0);
    }

    // ---- review fixes -------------------------------------------------------------------

    @Test
    public void roadmapCommandsGetHintsAndOptions() {
        // Time series, nonparametric, resampling, graphs and reports added after the table.
        assertEquals("depvar [indepvars] [if] [in], arima(#p,#d,#q)", ghost("arima ").text);
        assertEquals("depvarlist [if] [in] [, lags(numlist) noconstant]", ghost("var ").text);
        assertTrue(labels("var price mpg, ").containsAll(Arrays.asList("lags", "noconstant")));
        assertTrue(labels("arima price, ").containsAll(Arrays.asList("arima", "ar", "ma", "noconstant")));
        assertEquals(Arrays.asList("create", "table", "graph", "describe", "drop"), labels("irf "));
        assertEquals(Arrays.asList("compute", "graph"), labels("fcast "));
        assertEquals("add(#)", ghost("tsappend, ").text);
        assertEquals("varname [if] [in] [, options]", ghost("dfuller ").text);
        assertTrue(labels("dfuller price, ").containsAll(Arrays.asList("trend", "drift", "lags")));
        assertEquals("varname [if] [in], by(groupvar) porder", ghost("ranksum ").text);
        assertTrue(labels("tabstat price, statistics(").containsAll(Arrays.asList("mean", "sd", "p50", "iqr")));
        assertTrue(labels("kdensity price, kernel(").contains("gaussian"));
        assertTrue(labels("putdocx ").contains("text"));
        for (String c : new String[]{"qreg", "heckman", "cloglog", "zip", "zinb", "swilk", "spearman", "ktau",
                "kwallis", "ksmirnov", "prtest", "sdtest", "signrank", "pwcorr", "table", "corrgram", "ac", "pac",
                "pperron", "qnorm", "pnorm", "coefplot", "marginsplot", "rvfplot", "xtlogit", "xtprobit", "xtpoisson"}) {
            assertNotNull(c, engine.parameterInfo(c + " ", c.length() + 1));
            assertEquals(c, CompletionItem.Kind.COMMAND, items(c).get(0).kind);
        }
    }

    @Test
    public void resamplingPrefixCompletesTheCommandAfterTheColon() {
        String line = "bootstrap r(mean), reps(50): su";
        assertEquals(LineContext.State.COMMAND_NAME, at(line).state());
        assertTrue(labels(line).contains("summarize"));
        assertEquals("summarize", at("jackknife: summarize ").command().name);
        assertEquals("bootstrap", engine.signatures().resolve("bs"));
    }

    @Test
    public void helpOffersTopicsThatAreNotCommands() {
        assertTrue(labels("help vc").contains("vce"));
        assertFalse(labels("vc").contains("vce"));
    }

    @Test
    public void subcommandBeingTypedPicksItsVariant() {
        // graph tw is graph twoway: its hint, not the first variant's tail.
        GhostHint tw = ghost("graph tw");
        assertTrue(tw.text, tw.text.startsWith("oway (plottype yvar xvar)"));
        assertEquals("graph twoway |", tw.accept.preview("graph tw"));
        ParameterInfo info = engine.parameterInfo("graph tw", 8);
        for (ParameterInfo.Line l : info.lines) {
            assertEquals(l.text, l.text.startsWith("graph twoway"), l.fits);
        }
        assertEquals("graph twoway", at("graph tw").variant().full().substring(0, 12));
        // A word that starts no subcommand gets no hint at all.
        assertNull(ghost("graph zz"));
        assertEquals(Arrays.asList("bar", "hbar", "box", "hbox", "violin", "pyramid", "heatmap", "pie",
                "matrix", "twoway", "export"), labels("graph "));
        assertTrue(ghost("irf t").text.startsWith("able "));
    }

    @Test
    public void fileListFollowsTheVariantsExtensions() {
        assertEquals(Arrays.asList("data/", "my folder/", "budget.xlsx"), labels("import excel "));
        assertEquals(Arrays.asList("data/", "my folder/", "sales 2024.csv", "notes.txt"), labels("import delimited "));
        assertEquals(Arrays.asList("data/", "my folder/", "survey.sav"), labels("import spss \""));
        assertEquals(Arrays.asList("data/", "my folder/", "budget.xlsx"), labels("export excel using "));
    }

    @Test
    public void optionExplanationsFollowTheLanguage() {
        String line = "egen x = mean(price), ";
        assertEquals("Compute the statistic separately within each group.", find(line, "by").documentation);
        engine.setUkrainian(true);
        assertEquals("Обчислити статистику окремо в кожній групі.", find(line, "by").documentation);
        ParameterInfo info = engine.parameterInfo("egen x = mean(price), by(", 25);
        assertEquals("by(varlist) \u2014 Обчислити статистику окремо в кожній групі.", info.optionNote);
        assertEquals("Стандартні похибки Губера/Вайта, стійкі до гетероскедастичності.",
                find("regress price mpg, ", "robust").documentation);
    }

    @Test
    public void editorKeysKeepMovingAndIndenting() {
        // Hints that only add a space or the next keyword: Right and Tab stay the editor's.
        for (String line : new String[]{"summarize", "describe", "list", "regress price mpg ", "sysuse "}) {
            GhostHint g = ghost(line);
            assertNotNull(line, g);
            assertFalse(line, g.acceptedBy(GhostHint.Key.RIGHT, true, true));
            assertFalse(line, g.acceptedBy(GhostHint.Key.TAB, true, true));
        }
        // Hints that finish a word or open the quotes a slot needs still take Tab.
        assertTrue(ghost("summa").acceptedBy(GhostHint.Key.TAB, true, true));
        assertTrue(ghost("cd ").acceptedBy(GhostHint.Key.TAB, true, true));
        assertTrue(ghost("regress price, rob").acceptedBy(GhostHint.Key.TAB, true, true));
        assertFalse(ghost("summa").acceptedBy(GhostHint.Key.RIGHT, true, true));
        // The one-line console keeps both keys.
        assertTrue(ghost("summarize").acceptedBy(GhostHint.Key.RIGHT, false, true));
        assertTrue(ghost("regress price mpg ").acceptedBy(GhostHint.Key.TAB, false, true));
        assertFalse(ghost("summarize").acceptedBy(GhostHint.Key.RIGHT, false, false));
    }
}
