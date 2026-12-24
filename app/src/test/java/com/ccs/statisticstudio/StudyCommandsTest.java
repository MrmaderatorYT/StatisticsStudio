package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.SvgSurface;

import org.junit.Before;
import org.junit.Test;

/** Effect sizes, planning, missing values, ROC, survival and demos through the command line. */
public class StudyCommandsTest extends CommandTestBase {

    @Before
    public void patients() throws Exception {
        context().setActiveDataFrame(loadSample("clinic"));
        clearMessages();
    }

    private double r(String name) {
        Double v = context().getReturns().getR(name);
        assertNotNull("r(" + name + ") is not stored", v);
        return v;
    }

    private void ok(String line) {
        clearMessages();
        run(line);
        assertTrue(line + "\n" + errors(), errors().isEmpty());
    }

    private void fails(String line, String fragment) {
        clearMessages();
        run(line);
        assertErrorContains(fragment);
    }

    /** The command draws a picture that renders at tablet and phone sizes. */
    private void draws(String line) {
        context().setLastGraphSpec(null);
        ok(line);
        assertNotNull(line, context().getLastGraphSpec());
        for (int[] size : new int[][]{{1200, 800}, {360, 260}}) {
            SvgSurface s = new SvgSurface(size[0], size[1]);
            GraphRenderer.render(context().getLastGraphSpec(), s, GraphPalette.light(), size[0], size[1]);
            assertFalse(line, s.toSvg().contains("NaN"));
        }
    }

    // ------------------------------------------------------------------ t tests and effect sizes

    @Test
    public void twoVariablesArePairedUnlessSaidOtherwise() {
        ok("ttest bp_before == bp_after");
        assertEquals(15.7416, r("t"), 1e-4);
        assertEquals(230, r("df_t"), 0);
        ok("ttest bp_before == bp_after, unpaired");
        assertEquals(240, r("N_1"), 0);
        assertEquals(231, r("N_2"), 0);
        ok("ttest bp_after, by(drug) unequal level(90)");
        assertEquals(90, r("level"), 0);
    }

    @Test
    public void effectSizesAgreeWithTheTestsTheyBelongTo() {
        ok("esize twosample bp_after, by(drug)");
        double d = r("d");
        ok("ttest bp_after, by(drug)");
        assertEquals(d, r("t") * Math.sqrt(1 / r("N_1") + 1 / r("N_2")), 1e-9);
        ok("esize paired bp_before == bp_after");
        assertEquals(15.74163403 / Math.sqrt(231), r("d"), 1e-8);
        ok("esize table drug relapse");
        assertEquals(6.0 / 11, r("or"), 1e-9);
        assertEquals(9.0 / 11, r("rr"), 1e-9);
        ok("esize anova bp_after, by(severity)");
        assertEquals(0.0073945, r("eta2"), 1e-6);
        fails("esize twosample bp_after", "option by() required");
        fails("esize", "r(198)");
    }

    // ------------------------------------------------------------------ planning

    @Test
    public void powerFindsWhicheverNumberIsMissing() {
        context().setActiveDataFrame(null);
        ok("power twomeans 0 5, sd(10)");
        assertEquals(128, r("N"), 0);
        ok("power twomeans 0 5, sd(10) n(128)");
        assertEquals(0.8015, r("power"), 1e-4);
        ok("power twomeans 0, sd(10) n(128) power(0.8015)");
        assertEquals(5, r("effect"), 1e-3);
        draws("power twomeans 0 5, sd(10) power(0.7 0.8 0.9) graph");
        fails("power twomeans 5 5", "no effect");
        fails("power something 1 2", "r(198)");
    }

    @Test
    public void aSurveyOfAThousandHasAMarginOfThreePoints() {
        ok("ciwidth oneproportion, width(0.06)");
        assertEquals(1068, r("N"), 0);
        ok("ciwidth oneproportion, width(0.1) population(400)");
        assertEquals(197, r("N"), 1);
        draws("ciwidth oneproportion, n(100 500 1000) graph");
        fails("ciwidth oneproportion", "width() and n()");
    }

    // ------------------------------------------------------------------ missing values

    @Test
    public void missingValuesAreCountedAloneAndTogether() {
        ok("misstable summarize");
        assertEquals(240, r("N"), 0);
        assertEquals(207, r("N_complete"), 0);
        assertEquals(3, r("K_incomplete"), 0);
        ok("misstable patterns, frequency");
        assertTrue(allOutput(), allOutput().contains("207 | 1  1  1"));
        draws("misstable graph");
        ok("misstable summarize if drug == 1");
        assertEquals(120, r("N"), 0);
        ok("misstable summarize age");
        assertTrue(allOutput().contains("no missing values"));
        context().setLastGraphSpec(null);
        ok("misstable graph age");
        assertNull(context().getLastGraphSpec());
    }

    // ------------------------------------------------------------------ diagnosis

    @Test
    public void theAreaIsTheShareOfRightlyOrderedPairs() {
        ok("roctab relapse severity");
        double area = r("area");
        assertEquals(0.687148, area, 1e-6);
        // Ranks say the same: the area is the Mann-Whitney statistic as a share.
        ok("esize twosample severity, by(relapse)");
        assertEquals(area, 1 - r("porder"), 1e-9);
        draws("roctab relapse severity, graph detail");
        draws("roccomp relapse severity age marker, graph");
        fails("roctab age severity", "r(");
    }

    @Test
    public void modelsAreJudgedByTheirPredictions() {
        fails("lroc", "last estimates not found");
        ok("logit relapse drug severity");
        draws("lroc");
        assertEquals(0.710781, r("area"), 1e-6);
        draws("lsens");
        ok("estat classification, cutoff(0.6)");
        assertEquals(73.125, r("P_p1"), 1e-9);
        assertEquals(58.75, r("P_n0"), 1e-9);
        fails("estat classification, cutoff(1.2)", "between 0 and 1");
        ok("regress bp_after drug");
        fails("lroc", "r(");
    }

    // ------------------------------------------------------------------ survival

    @Test
    public void survivalNeedsADeclarationOrAFullLine() {
        fails("sts graph", "stset");
        draws("sts graph weeks, failure(relapse) by(drug) ci risktable");
        ok("stset weeks, failure(relapse)");
        draws("sts graph, failure");
        ok("sts test drug");
        assertEquals(12.9607, r("chi2"), 1e-4);
        ok("stsum");
        assertEquals(39, r("p50"), 0);
        ok("sts list, at(12 26)");
        fails("stset weeks, failure(nosuch)", "not found");
    }

    @Test
    public void coxAndTheLogRankTestAgree() {
        ok("stset weeks, failure(relapse)");
        ok("stcox drug");
        assertTrue(allOutput(), allOutput().contains("Haz. ratio"));
        ok("test drug");
        assertEquals(12.96, r("chi2"), 0.8);
        ok("estat phtest");
        ok("estat concordance");
        assertTrue(r("C") > 0.5);
        ok("predict h");
        assertTrue(df().hasColumn("h"));
        ok("stcox i.severity drug if female == 1, efron nohr");
    }

    @Test
    public void newDataForgetTheSurvivalDeclaration() throws Exception {
        ok("stset weeks, failure(relapse)");
        ok("stset, clear");
        fails("stcox drug", "stset");
        ok("stset weeks, failure(relapse)");
        context().setActiveDataFrame(loadSample("auto"));
        fails("stcox price", "r(");
    }

    // ------------------------------------------------------------------ demos

    @Test
    public void demosRepeatWithTheirSeedAndKeepTheirPromise() {
        for (String line : new String[]{"demo ci", "demo ci age, n(10)", "demo size", "demo size age", "demo clt",
                "demo clt marker", "demo lln, p(0.3)", "demo pvalue", "demo pvalue, effect(0.5) n(30)"}) {
            draws(line);
        }
        double share = r("share");
        ok("demo pvalue, effect(0.5) n(30)");
        assertEquals(share, r("share"), 0);
        assertEquals(0.478, share, 0.04);
        ok("demo ci, reps(200) seed(3)");
        assertEquals(0.95, r("coverage"), 0.05);
        fails("demo", "r(198)");
        fails("demo ci age drug", "r(198)");
        assertEquals("the data stay as they were", 11, df().getColumns().size());
    }
}
