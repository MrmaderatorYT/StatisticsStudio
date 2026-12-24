package com.ccs.statisticstudio.ui.assistant;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.CommandTestBase;
import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.ui.assistant.TestAdvisor.Advice;
import com.ccs.statisticstudio.ui.assistant.TestAdvisor.Check;
import com.ccs.statisticstudio.ui.assistant.TestAdvisor.Option;
import com.ccs.statisticstudio.ui.assistant.TestAdvisor.Question;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** The advice fits the data, and everything the assistant proposes runs and is explained. */
public class TestAdvisorTest extends CommandTestBase {

    @Before
    public void english() {
        AdvancedHelpUk.setLocaleSource(() -> Locale.ENGLISH);
    }

    @After
    public void restoreLanguage() {
        AdvancedHelpUk.setLocaleSource(null);
    }

    private static List<String> initial(Question q) {
        List<String> out = new ArrayList<>();
        for (TestAdvisor.Number n : q.numbers) out.add(n.initial);
        return out;
    }

    private static List<List<String>> pick(String... names) {
        List<List<String>> out = new ArrayList<>();
        for (String n : names) out.add(new ArrayList<>(Arrays.asList(n.split(" "))));
        return out;
    }

    private Advice advise(Question q, String... names) {
        return TestAdvisor.advise(q, df(), pick(names), initial(q));
    }

    private static boolean says(Advice a, int text) {
        for (Check c : a.checks) if (c.text == text) return true;
        return false;
    }

    private void everythingRuns(Question q, Advice advice) {
        assertNotNull(q.name(), advice);
        assertFalse(q + " " + advice.checks.size(), advice.options.isEmpty());
        for (Option o : advice.options) {
            clearMessages();
            context().setLastGraphSpec(null);
            for (String line : o.script(true, true).split("\n")) run(line);
            assertTrue(q + ": " + o.script(true, true) + "\n" + errors(), errors().isEmpty());
            String first = o.script(true, true).split("\n")[0];
            assertTrue(q + ": " + allOutput(), allOutput().contains("Explaining: " + first));
            assertFalse(allOutput(), allOutput().contains("NaN"));
            if (o.canDraw()) assertNotNull(o.script(true, true), context().getLastGraphSpec());
            assertEquals(o.command, o.script(false, false));
        }
    }

    @Test
    public void everySuggestionRunsAndIsExplainedOnThePatients() throws Exception {
        for (Question q : Question.values()) {
            context().setActiveDataFrame(loadSample("clinic"));
            everythingRuns(q, TestAdvisor.advise(q, df(), TestAdvisor.suggest(q, df()), initial(q)));
        }
    }

    @Test
    public void everySuggestionRunsOnTheCars() {
        for (Question q : Question.values()) {
            everythingRuns(q, TestAdvisor.advise(q, df(), TestAdvisor.suggest(q, df()), initial(q)));
        }
    }

    @Test
    public void beforeAfterAndTimeAreRecognisedByName() throws Exception {
        DataFrame clinic = loadSample("clinic");
        assertEquals(pick("bp_before", "bp_after"), TestAdvisor.suggest(Question.BEFORE_AFTER, clinic));
        assertEquals(pick("weeks", "relapse"), TestAdvisor.suggest(Question.TIME_TO_EVENT, clinic).subList(0, 2));
        assertEquals("relapse", TestAdvisor.suggest(Question.RECOGNISE, clinic).get(0).get(0));
    }

    @Test
    public void rowNumbersAreNotOfferedFirst() throws Exception {
        assertEquals("age", TestAdvisor.suggest(Question.TWO_GROUPS, loadSample("clinic")).get(0).get(0));
    }

    @Test
    public void largeEvenGroupsAreComparedByMeans() throws Exception {
        context().setActiveDataFrame(loadSample("clinic"));
        Advice a = advise(Question.TWO_GROUPS, "bp_after", "drug");
        assertEquals("ttest bp_after, by(drug) unequal", a.options.get(0).command);
        assertTrue(says(a, R.string.advisor_check_groups_large));
        assertTrue(says(a, R.string.advisor_check_shape_good));
        assertTrue(says(a, R.string.advisor_check_independent));
    }

    @Test
    public void aSmallSkewedGroupIsComparedByRanks() {
        Advice a = advise(Question.TWO_GROUPS, "price", "foreign");
        assertEquals("ranksum price, by(foreign)", a.options.get(0).command);
        assertEquals("ttest price, by(foreign) unequal", a.options.get(1).command);
        assertTrue(says(a, R.string.advisor_check_shape_small));
    }

    @Test
    public void yesAndNoAreComparedAsShares() throws Exception {
        context().setActiveDataFrame(loadSample("clinic"));
        Advice a = advise(Question.TWO_GROUPS, "relapse", "drug");
        assertEquals("prtest relapse, by(drug)", a.options.get(0).command);
        assertTrue(says(a, R.string.advisor_check_shares));
        a = TestAdvisor.advise(Question.ONE_VALUE, df(), pick("relapse"), Collections.singletonList("0,5"));
        assertEquals("prtest relapse == 0.5", a.options.get(0).command);
        a = TestAdvisor.advise(Question.ONE_VALUE, df(), pick("relapse"), Collections.singletonList("7"));
        assertTrue(a.options.isEmpty());
    }

    @Test
    public void sparseTablesUseTheExactTest() {
        Advice a = advise(Question.TWO_CATEGORIES, "foreign", "rep78");
        assertTrue(says(a, R.string.advisor_check_expected_few));
        assertTrue(says(a, R.string.advisor_check_merge));
        assertEquals(1, a.options.size());
        a = TestAdvisor.advise(Question.TWO_CATEGORIES, table(2, 7, 6, 2), pick("a", "b"), new ArrayList<>());
        assertTrue(a.options.get(0).command.contains("exact"));
        a = TestAdvisor.advise(Question.TWO_CATEGORIES, table(30, 25, 40, 35), pick("a", "b"), new ArrayList<>());
        assertTrue(a.options.get(0).command.contains("chi2"));
    }

    @Test
    public void aCurveIsMeasuredByRanks() {
        Random r = new Random(5);
        double[] x = new double[60];
        double[] y = new double[60];
        for (int i = 0; i < x.length; i++) {
            x[i] = 8 * r.nextDouble();
            y[i] = Math.exp(x[i]);
        }
        DataFrame d = frame("x", x, "y", y);
        Advice a = TestAdvisor.advise(Question.TWO_NUMBERS, d, pick("x", "y"), new ArrayList<>());
        assertEquals("spearman x y", a.options.get(0).command);
        assertTrue(says(a, R.string.advisor_check_curved));
    }

    @Test
    public void codesEnterModelsAsGroups() {
        Advice a = advise(Question.PREDICT_NUMBER, "price", "weight rep78");
        assertEquals("regress price weight i.rep78, robust", a.options.get(0).command);
        assertTrue(says(a, R.string.advisor_check_factor));
        assertTrue(says(a, R.string.advisor_check_dropped));
        assertTrue(advise(Question.PREDICT_NUMBER, "foreign", "weight").options.isEmpty());
        a = advise(Question.PREDICT_EVENT, "foreign", "price weight mpg");
        assertTrue(says(a, R.string.advisor_check_events_few));
        assertEquals("logit foreign price weight mpg", a.options.get(0).command);
    }

    @Test
    public void impossibleInputIsToldInsteadOfRun() {
        double[] same = new double[20];
        DataFrame d = frame("a", same, "b", same);
        assertTrue(TestAdvisor.advise(Question.BEFORE_AFTER, d, pick("a", "b"), new ArrayList<>()).options.isEmpty());
        assertTrue(TestAdvisor.advise(Question.TWO_NUMBERS, d, pick("a", "b"), new ArrayList<>()).options.isEmpty());
        assertTrue(TestAdvisor.advise(Question.SAMPLE_SIZE, null, new ArrayList<>(),
                Arrays.asList("0", "10")).options.isEmpty());
        assertTrue(TestAdvisor.advise(Question.SAMPLE_SIZE, null, new ArrayList<>(),
                Arrays.asList("", "10")).options.isEmpty());
        assertTrue(TestAdvisor.advise(Question.SURVEY, null, new ArrayList<>(),
                Collections.singletonList("60")).options.isEmpty());
        assertNull(TestAdvisor.advise(Question.TWO_GROUPS, df(),
                Arrays.asList(new ArrayList<>(), new ArrayList<>()), new ArrayList<>()));
    }

    @Test
    public void planningNeedsNoData() {
        Advice a = TestAdvisor.advise(Question.SAMPLE_SIZE, null, new ArrayList<>(), Arrays.asList("5", "10"));
        assertEquals("power twomeans 0 5, sd(10)", a.options.get(0).command);
        assertEquals("power twomeans 0 5, sd(10) graph\nexplain", a.options.get(0).script(true, true));
        a = TestAdvisor.advise(Question.SURVEY, null, new ArrayList<>(), Collections.singletonList("3"));
        assertEquals("ciwidth oneproportion 0.5, width(0.06)", a.options.get(0).command);
    }

    private static DataFrame frame(String a, double[] x, String b, double[] y) {
        DataFrame d = new DataFrame("d");
        d.addColumn(new Series(new VariableMeta(a, ColumnType.NUMERIC), x));
        d.addColumn(new Series(new VariableMeta(b, ColumnType.NUMERIC), y));
        return d;
    }

    private static DataFrame table(int... counts) {
        List<Double> x = new ArrayList<>();
        List<Double> y = new ArrayList<>();
        for (int c = 0; c < 4; c++) {
            for (int i = 0; i < counts[c]; i++) {
                x.add((double) (c / 2));
                y.add((double) (c % 2));
            }
        }
        return frame("a", x.stream().mapToDouble(v -> v).toArray(), "b", y.stream().mapToDouble(v -> v).toArray());
    }
}
