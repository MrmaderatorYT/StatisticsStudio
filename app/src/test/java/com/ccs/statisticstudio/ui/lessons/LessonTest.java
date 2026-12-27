package com.ccs.statisticstudio.ui.lessons;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.CommandTestBase;
import com.ccs.statisticstudio.commands.ReturnContext;

import org.junit.Test;

/** The answers the lessons expect are the ones the commands give. */
public class LessonTest extends CommandTestBase {

    private ReturnContext solve(Lesson lesson) throws Exception {
        if (lesson.dataset != null) context().setActiveDataFrame(loadSample(lesson.dataset));
        clearMessages();
        for (String line : lesson.command.split("\n")) run(line);
        assertNoErrors();
        return context().getReturns();
    }

    private static void near(Lesson lesson, double value) {
        assertEquals(lesson.name(), value, lesson.answer, lesson.tolerance / 4);
        assertTrue(lesson.isRight(String.valueOf(value)));
    }

    @Test
    public void numbersMatchTheCommands() throws Exception {
        near(Lesson.AVERAGE, solve(Lesson.AVERAGE).getR("mean"));
        near(Lesson.MEDIAN, solve(Lesson.MEDIAN).getR("p50"));
        solve(Lesson.CORRELATION);
        assertTrue(allOutput().contains("0.5477"));
        run("regress price weight");
        near(Lesson.CORRELATION, Math.sqrt(context().getReturns().getE("r2")));
        near(Lesson.SLOPE, -1000 * solve(Lesson.SLOPE).getE("b_weight"));
        ReturnContext r = solve(Lesson.BEFORE_AFTER);
        near(Lesson.BEFORE_AFTER, r.getR("mu_1") - r.getR("mu_2"));
        solve(Lesson.SHARE);
        run("count if drug == 1 & relapse == 1");
        double relapsed = context().getReturns().getR("N");
        run("count if drug == 1");
        near(Lesson.SHARE, 100 * relapsed / context().getReturns().getR("N"));
        solve(Lesson.LUCKY_FINDS);
        near(Lesson.LUCKY_FINDS, 20 * 0.05);
    }

    @Test
    public void choicesMatchTheCommands() throws Exception {
        solve(Lesson.COMPARE);
        run("summarize mpg if foreign == 1");
        double foreign = context().getReturns().getR("mean");
        run("summarize mpg if foreign == 0");
        assertTrue(foreign > context().getReturns().getR("mean") + 5 && Lesson.COMPARE.isRight(1));

        assertTrue(solve(Lesson.CHANCE).getR("p") < 0.001 && Lesson.CHANCE.isRight(0));

        solve(Lesson.HIDDEN_CAUSE);
        assertEquals(3500, context().getReturns().getE("b_foreign"), 20);
        run("regress price foreign");
        assertEquals(0, context().getReturns().getE("b_foreign"), 50);
        assertTrue(Lesson.HIDDEN_CAUSE.isRight(1));

        solve(Lesson.GAPS);
        double[] missing = new double[3];
        String[] names = {"bp_after", "smoker", "marker"};
        for (int i = 0; i < 3; i++) {
            run("count if missing(" + names[i] + ")");
            missing[i] = context().getReturns().getR("N");
        }
        assertTrue(missing[2] > missing[1] && missing[2] > missing[0] && Lesson.GAPS.isRight(2));

        double[][] pairs = solve(Lesson.PAIRS).getRMatrix("table");
        assertTrue(pairs[0][3] < 0.05 && pairs[1][3] < 0.05 && pairs[2][3] > 0.05 && Lesson.PAIRS.isRight(2));
        run("pwmean marker, over(severity) mcompare(noadjust)");
        assertTrue(context().getReturns().getRMatrix("table")[2][3] < 0.05);
    }

    @Test
    public void readsNumbersAsPeopleTypeThem() {
        assertEquals(6072.76, Lesson.parse("6,072.76"), 0);
        assertEquals(6072.76, Lesson.parse(" 6072,76 "), 0);
        assertEquals(60, Lesson.parse("60 %"), 0);
        assertEquals(-5.9, Lesson.parse("−5.9"), 0);
        assertTrue(Double.isNaN(Lesson.parse("many")));
        assertTrue(Lesson.SLOPE.isRight("-5,9") && Lesson.SLOPE.isRight("6"));
        assertFalse(Lesson.SLOPE.isRight("0.0059"));
        assertFalse(Lesson.CORRELATION.isRight("-0.55"));
        assertFalse(Lesson.AVERAGE.isRight(""));
    }

    @Test
    public void lessonsAreWellFormed() {
        for (Lesson l : Lesson.values()) {
            assertTrue(l.name(), l.choices.length == 0 ? !Double.isNaN(l.answer) && l.tolerance > 0
                    : l.rightChoice >= 0 && l.rightChoice < l.choices.length);
        }
        assertEquals(null, Lesson.LUCKY_FINDS.next());
        assertEquals(Lesson.MEDIAN, Lesson.AVERAGE.next());
    }
}
