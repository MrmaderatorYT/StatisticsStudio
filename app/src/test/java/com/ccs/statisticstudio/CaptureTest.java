package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ScriptRunner;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** capture and _rc, the prefixes before a block, and if and else on one line. */
public class CaptureTest extends CommandTestBase {

    private void script(String... lines) {
        clearMessages();
        ScriptRunner.run(String.join("\n", lines), context());
    }

    private double rc() {
        return context().getReturns().resolveReference("_rc");
    }

    // ---- capture ----

    @Test
    public void aFailureIsSilentAndLeavesItsCode() {
        script("capture drop nosuch", "display _rc");
        assertNoErrors();
        assertEquals("111", lastOutput());
        assertTrue("the command itself stays visible", outputs().contains(". capture drop nosuch"));
        script("capture generate price = 1", "display \"code \" _rc");
        assertEquals("code 110", lastOutput());
    }

    @Test
    public void successIsZeroAndHidesTheOutput() {
        script("capture drop nosuch", "capture summarize price");
        assertNoErrors();
        assertEquals(0, rc(), 0);
        assertEquals(2, outputs().size());
        assertFalse("results are stored all the same",
                Double.isNaN(context().getReturns().getR("mean")));
    }

    @Test
    public void otherCommandsLeaveTheCodeAlone() {
        script("capture drop nosuch", "summarize price", "drop nosuch2", "display _rc");
        assertEquals("111", lastOutput());
    }

    @Test
    public void noisilyShowsBothAndStillKeepsTheCode() {
        script("capture noisily drop nosuch");
        assertErrorContains("nosuch");
        assertEquals(111, rc(), 0);
        assertFalse(context().hasCommandFailed());
        script("capture noisily summarize price");
        assertTrue(allOutput(), allOutput().contains("Variable"));
        assertEquals(0, rc(), 0);
    }

    @Test
    public void typedOnItsOwnItWorksTheSame() {
        run("capture drop nosuch");
        assertNoErrors();
        run("display _rc");
        assertEquals("111", lastOutput());
        run("cap: sysuse nosuch");
        assertNoErrors();
        assertTrue(rc() != 0);
        run("capture nosuchcommand 5");
        assertNoErrors();
        assertEquals(199, rc(), 0);
    }

    @Test
    public void aBlockStopsAtTheFirstFailure() {
        script("capture {", "generate one = 1", "drop nosuch", "generate two = 2", "}",
                "generate three = 3");
        assertNoErrors();
        assertEquals(111, rc(), 0);
        assertTrue(df().hasColumn("one"));
        assertFalse(df().hasColumn("two"));
        assertTrue(df().hasColumn("three"));
    }

    @Test
    public void loopsInsideStopToo() {
        script("capture {", "foreach v in price nosuch mpg {",
                "summarize `v'", "generate seen_`v' = 1", "}", "}");
        assertNoErrors();
        assertTrue(df().hasColumn("seen_price"));
        assertFalse(df().hasColumn("seen_nosuch"));
        assertFalse(df().hasColumn("seen_mpg"));
        script("capture while 1 {", "drop nosuch", "}", "display _rc");
        assertNoErrors();
        assertEquals("111", lastOutput());
    }

    @Test
    public void anInnerCaptureDoesNotFailTheOuterOne() {
        script("capture {", "capture drop nosuch", "generate code = _rc", "}");
        assertNoErrors();
        assertEquals(0, rc(), 0);
        assertEquals(111, df().getColumn("code").getDouble(0), 0);
    }

    @Test
    public void aBrokenConstructIsCaughtAsWell() {
        script("capture foreach v price {", "display 1", "}", "display _rc");
        assertNoErrors();
        assertEquals("198", lastOutput());
    }

    @Test
    public void programsAndDoFilesAreCovered() throws Exception {
        File file = folder.newFile("inner.do");
        Files.write(file.toPath(), "drop nosuch\ngenerate late = 1\n".getBytes(StandardCharsets.UTF_8));
        script("capture do \"" + file.getAbsolutePath() + "\"", "display _rc");
        assertNoErrors();
        assertEquals("111", lastOutput());
        assertFalse(df().hasColumn("late"));
        script("program define bad", "drop nosuch", "generate later = 1", "end",
                "capture bad", "display _rc");
        assertNoErrors();
        assertEquals("111", lastOutput());
        assertFalse(df().hasColumn("later"));
    }

    @Test
    public void theLogKeepsWhatTheConsoleShows() throws Exception {
        File log = new File(tempDir(), "c.log");
        script("log using \"" + log.getAbsolutePath() + "\", replace", "capture drop nosuch", "log close");
        String text = new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8);
        assertTrue(text, text.contains(". capture drop nosuch"));
        assertFalse(text, text.contains("not found"));
    }

    // ---- blocks after a prefix ----

    @Test
    public void quietlyTakesABlock() {
        script("quietly {", "summarize price", "display 5", "noisily display 7", "}", "display 6");
        assertNoErrors();
        assertFalse(allOutput(), allOutput().contains("Variable"));
        assertFalse(outputs().contains("5"));
        assertTrue(outputs().contains("7"));
        assertEquals("6", lastOutput());
        script("quietly drop nosuch");
        assertErrorContains("nosuch");
    }

    // ---- if and else ----

    @Test
    public void ifTakesACommandOnTheSameLine() {
        script("capture drop nosuch", "if _rc display \"failed\"", "else display \"fine\"");
        assertNoErrors();
        assertEquals("failed", lastOutput());
        script("capture summarize price", "if _rc != 0 display \"failed\"", "else display \"fine\"");
        assertEquals("fine", lastOutput());
        script("if (1 == 2) | _rc > 0 display 1", "else if _rc == 0 & \"a b\" == \"a b\" display 2",
                "else display 3");
        assertNoErrors();
        assertEquals("2", lastOutput());
        run("if _N > 5 display \"many\"");
        assertEquals("many", lastOutput());
    }

    @Test
    public void blocksAndOneLinersMix() {
        script("if _N < 5 {", "display 1", "}", "else display 2", "display 3");
        assertNoErrors();
        assertEquals("2", outputs().get(1));
        assertEquals("3", lastOutput());
        script("if _N > 5 display 1", "else {", "display 2", "}", "display 3");
        assertFalse(outputs().contains("2"));
        assertEquals("3", lastOutput());
    }

    @Test
    public void whatCannotRunIsReportedAndDoesNotLoop() {
        for (String line : new String[]{"else display 1", "if", "if 1", "while", "foreach"}) {
            clearMessages();
            CommandDispatcher.execute(line, context());
            assertErrorContains("r(198)");
        }
    }

    @Test
    public void aLineCopiedFromALogRuns() {
        run(". capture drop nosuch");
        assertNoErrors();
        assertEquals(111, rc(), 0);
    }
}
