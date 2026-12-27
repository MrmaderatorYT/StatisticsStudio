package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.ui.autocomplete.CommandSignatures;

import org.junit.Test;

/** label variable, define, values, list and drop, and where the value labels show up. */
public class LabelCommandsTest extends CommandTestBase {

    private static final String QUALITY =
            "label define quality 1 \"Poor\" 2 \"Fair\" 3 \"Average\" 4 \"Good\" 5 \"Excellent\"";

    private VariableMeta meta(String var) {
        return df().getColumn(var).getMeta();
    }

    private void labelRep78() {
        run(QUALITY);
        run("label values rep78 quality");
        assertNoErrors();
        clearMessages();
    }

    // ---- definitions ----

    @Test
    public void definedLabelsAreAttachedAndListed() {
        labelRep78();
        assertEquals("quality", meta("rep78").getValueLabelName());
        assertEquals("Good", meta("rep78").getLabelForValue(4));
        run("label list quality");
        assertNoErrors();
        String out = lastOutput();
        assertTrue(out, out.startsWith("quality:"));
        assertTrue(out, out.indexOf("1 Poor") < out.indexOf("5 Excellent") && out.contains("1 Poor"));
    }

    @Test
    public void textIsKeptWhole() {
        run("label define q -1 \"yes, if treated in 5 (or [more])\" 3 \"Так\"");
        assertNoErrors();
        assertEquals("yes, if treated in 5 (or [more])", df().findValueLabelSet("q").get(-1L));
        assertEquals("Так", df().findValueLabelSet("q").get(3L));
    }

    @Test
    public void prefixesAndMacrosReachTheText() throws Exception {
        java.io.File script = folder.newFile("labels.do");
        java.nio.file.Files.write(script.toPath(), java.util.Arrays.asList(
                "capture label drop nosuch",
                "quietly label define q 1 \"one, if any\" 2 \"two\"",
                "foreach v of varlist price mpg {",
                "label variable `v' \"Label of `v'\"",
                "}"), java.nio.charset.StandardCharsets.UTF_8);
        run("do \"" + script.getAbsolutePath() + "\"");
        assertNoErrors();
        assertEquals("one, if any", df().findValueLabelSet("q").get(1L));
        assertEquals("Label of price", meta("price").getLabel());
        assertEquals("Label of mpg", meta("mpg").getLabel());
    }

    @Test
    public void redefiningNeedsAnOption() {
        labelRep78();
        run("label define quality 1 \"Bad\"");
        assertErrorContains("already defined");
        clearMessages();
        run("label define quality 1 \"Bad\", add");
        assertErrorContains("r(180)");
        assertEquals("Poor", meta("rep78").getLabelForValue(1));
        clearMessages();

        run("label define quality 6 \"New\", add");
        run("label define quality 1 \"Bad\" 2 \"\", modify");
        assertNoErrors();
        assertEquals("New", meta("rep78").getLabelForValue(6));
        assertEquals("Bad", meta("rep78").getLabelForValue(1));
        assertNull(meta("rep78").getLabelForValue(2));

        run("label define quality 3 \"Only\", replace");
        assertNoErrors();
        assertEquals("Only", meta("rep78").getLabelForValue(3));
        assertNull(meta("rep78").getLabelForValue(1));
    }

    @Test
    public void severalVariablesShareOneSetAndADotDetaches() {
        run("label define yn 0 \"No\" 1 \"Yes\"");
        run("label values rep78 foreign yn");
        assertNoErrors();
        assertEquals("Yes", meta("foreign").getLabelForValue(1));
        assertEquals("Yes", meta("rep78").getLabelForValue(1));
        run("label values rep78 .");
        assertNoErrors();
        assertNull(meta("rep78").getLabelForValue(1));
        assertEquals("", meta("rep78").getValueLabelName());
        // The set that came with the sample data is still there to go back to.
        run("label values foreign origin");
        assertEquals("Domestic", meta("foreign").getLabelForValue(0));
    }

    @Test
    public void labelsMayBeAttachedBeforeTheyAreDefined() {
        run("label values rep78 quality");
        assertNoErrors();
        assertTrue(allOutput(), allOutput().contains("not defined yet"));
        run(QUALITY);
        assertEquals("Poor", meta("rep78").getLabelForValue(1));
    }

    @Test
    public void dropRemovesTheDefinition() {
        labelRep78();
        run("label drop quality");
        assertNoErrors();
        assertNull(meta("rep78").getLabelForValue(1));
        run("label list quality");
        assertErrorContains("not found");
        clearMessages();
        run("label drop _all");
        run("label list");
        assertNoErrors();
        assertTrue(lastOutput(), lastOutput().contains("no value labels"));
    }

    @Test
    public void wrongInputIsReported() {
        String[] bad = {
                "label", "label frobnicate x", "label define", "label define q 1", "label define q 1 \"a\" 2",
                "label define q 1.5 \"a\"", "label define q . \"a\"", "label define 9q 1 \"a\"",
                "label define q 1 \"a\", often", "label define q 1 \"a", "label values nosuch q",
                "label values make q", "label drop nosuch", "label drop", "label variable nosuch \"a\"",
                "label define q 1 \"a\" 1 \"b\"", "label variable"};
        for (String line : bad) {
            clearMessages();
            run(line);
            assertFalse(line + " was accepted", errors().isEmpty());
            assertNull(line, df().findValueLabelSet("q"));
        }
    }

    @Test
    public void variableLabelIsSetAndRemoved() {
        run("label variable price \"Price, if new\"");
        assertEquals("Price, if new", meta("price").getLabel());
        run("label var price");
        assertNoErrors();
        assertEquals("price", meta("price").getLabel());
    }

    // ---- where the labels show ----

    @Test
    public void outputShowsLabels() {
        labelRep78();
        for (String line : new String[]{"tabulate rep78", "tabulate rep78 foreign", "list make rep78 in 1/5",
                "tabstat price, by(rep78)", "table rep78", "oneway price rep78, tabulate", "codebook rep78"}) {
            clearMessages();
            run(line);
            assertNoErrors();
            assertTrue(line + ": " + allOutput(), allOutput().contains("Average"));
        }
        clearMessages();
        run("list make rep78 in 1/5, nolabel");
        assertNoErrors();
        assertFalse(allOutput(), allOutput().contains("Average"));
    }

    @Test
    public void graphsShowLabels() {
        labelRep78();
        run("graph bar price, over(rep78)");
        assertNoErrors();
        GraphSpec spec = context().getLastGraphSpec();
        assertNotNull(spec);
        assertTrue(com.ccs.statisticstudio.graph.GraphExport.toSvg(spec, new com.ccs.statisticstudio.graph.GraphExportOptions(), false).contains("Average"));
    }

    @Test
    public void codesWithTheSameTextStayApart() {
        run("label define q 1 \"Low\" 2 \"Low\" 3 \"Mid\" 4 \"High\" 5 \"High\"");
        run("tabulate rep78");
        int rows = lastOutput().split("\n").length;
        run("label values rep78 q");
        run("tabulate rep78");
        assertEquals(rows, lastOutput().split("\n").length);
        run("graph bar price, over(rep78)");
        assertNoErrors();
        String svg = com.ccs.statisticstudio.graph.GraphExport.toSvg(context().getLastGraphSpec(),
                new com.ccs.statisticstudio.graph.GraphExportOptions(), false);
        assertTrue(svg.contains("Low (2)"));
    }

    /** The texts appear in this order, each after the one before it. */
    private void assertInOrder(String... texts) {
        int at = -1;
        for (String t : texts) {
            int next = lastOutput().indexOf(t, at + 1);
            assertTrue(t + " is out of order in " + lastOutput(), next > at);
            at = next;
        }
    }

    @Test
    public void tabulateIsOrderedByValue() {
        run("gsort -rep78");
        labelRep78();
        run("tabulate rep78");
        assertInOrder("Poor", "Fair", "Average", "Good", "Excellent");
        run("tabulate foreign rep78");
        assertInOrder("Poor", "Fair", "Average");
        assertInOrder("Domestic", "Foreign");

        run("generate score = 100 - 10 * rep78");
        run("tabulate score");
        assertInOrder("50", "60", "70", "80", "90");
        run("generate word = \"b\"");
        run("replace word = \"a\" if foreign");
        com.ccs.statisticstudio.engine.TabulateResult r =
                new com.ccs.statisticstudio.engine.JavaStatEngine().tabulate(df(), "word", "rep78", false);
        assertEquals(java.util.Arrays.asList("a", "b"), r.getRowLabels());
        long[][] expected = new long[2][5];
        for (int i = 0; i < df().getRowCount(); i++) {
            double rep = df().getColumn("rep78").getDouble(i);
            if (Double.isNaN(rep)) continue;
            expected[df().getColumn("word").getString(i).equals("a") ? 0 : 1][(int) rep - 1]++;
        }
        org.junit.Assert.assertArrayEquals(expected, r.getCounts());
        assertNoErrors();
    }

    @Test
    public void ttestGroupsAreCodesInOrder() {
        run("gsort -foreign");
        run("ttest price, by(foreign)");
        assertInOrder("Domestic", "Foreign");
        double t = context().getReturns().getR("t");
        // The same text for both codes does not merge the groups.
        run("label define same 0 \"Car\" 1 \"Car\"");
        run("label values foreign same");
        run("ttest price, by(foreign)");
        assertNoErrors();
        assertEquals(t, context().getReturns().getR("t"), 1e-12);
    }

    // ---- keeping them ----

    @Test
    public void dtaKeepsAttachedAndUnusedLabels() {
        labelRep78();
        run("label define spare 7 \"Сім\"");
        run("label values mpg later");
        run("save labelled.dta, replace");
        run("clear");
        run("use labelled.dta, clear");
        assertNoErrors();
        assertEquals("quality", meta("rep78").getValueLabelName());
        assertEquals("Excellent", meta("rep78").getLabelForValue(5));
        assertEquals("Сім", df().findValueLabelSet("spare").get(7L));
        assertEquals("later", meta("mpg").getValueLabelName());
        run("label define quality 5 \"Top\", modify");
        assertEquals("Top", meta("rep78").getLabelForValue(5));
    }

    @Test
    public void restoreBringsLabelsBack() {
        labelRep78();
        run("preserve");
        run("label define quality 1 \"Changed\", modify");
        run("label define extra 1 \"x\"");
        run("label variable price \"Changed\"");
        run("restore");
        assertNoErrors();
        assertEquals("Poor", meta("rep78").getLabelForValue(1));
        assertNull(df().findValueLabelSet("extra"));
        assertFalse("Changed".equals(meta("price").getLabel()));
    }

    @Test
    public void encodeFollowsALabelDefinedBeforehand() {
        run("generate size = \"small\"");
        run("replace size = \"large\" in 1/3");
        run("label define s 1 \"small\"");
        run("encode size, generate(s)");
        assertNoErrors();
        assertEquals(2.0, df().getColumn("s").getDouble(0), 0);
        assertEquals(1.0, df().getColumn("s").getDouble(10), 0);
        assertEquals("large", df().getColumn("s").getString(0));
        run("drop s");
        run("label list s");
        assertNoErrors();
    }

    @Test
    public void destringKeepsTheVariableLabel() {
        run("tostring mpg, replace");
        run("label variable mpg \"Miles per gallon\"");
        run("destring mpg, generate(mpg2)");
        run("destring mpg, replace");
        assertNoErrors();
        assertTrue(df().getColumn("mpg").isNumeric());
        assertEquals("Miles per gallon", meta("mpg").getLabel());
        assertEquals("Miles per gallon", meta("mpg2").getLabel());
        run("tostring rep78, replace");
        run("label variable rep78");
        run("destring rep78, replace");
        assertEquals("rep78", meta("rep78").getLabel());
    }

    @Test
    public void tostringKeepsTheVariableLabel() {
        run("label variable mpg \"Miles per gallon\"");
        run("tostring mpg, generate(mpgtext)");
        run("tostring mpg, replace");
        run("label variable rep78");
        run("tostring rep78, replace");
        assertNoErrors();
        assertFalse(df().getColumn("mpg").isNumeric());
        assertEquals("Miles per gallon", meta("mpg").getLabel());
        assertEquals("Miles per gallon", meta("mpgtext").getLabel());
        assertEquals("rep78", meta("rep78").getLabel());
    }

    // ---- help ----

    @Test
    public void helpAndHintsCoverTheSubcommands() {
        assertEquals(5, CommandSignatures.get().find("label").variants().size());
        String[] en = {"add - ", "modify - ", "replace - "};
        assertNotNull(AdvancedHelpUk.options("label", en));
        run("help label");
        assertNoErrors();
        for (String s : new String[]{"label define", "label values", "label list", "label drop"}) {
            assertTrue(s, allOutput().contains(s));
        }
    }
}
