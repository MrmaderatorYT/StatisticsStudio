package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.ScriptRunner;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

/** confirm, and the macros a loop leaves behind. */
public class ConfirmTest extends CommandTestBase {

    private void script(String... lines) {
        clearMessages();
        ScriptRunner.run(String.join("\n", lines), context());
    }

    private void check(int code, String what) {
        clearMessages();
        run("capture confirm " + what);
        assertNoErrors();
        assertEquals("confirm " + what, code, context().getReturns().resolveReference("_rc"), 0);
        clearMessages();
        run("confirm " + what);
        if (code == 0) {
            assertNoErrors();
            assertEquals("prints nothing but the command", 1, outputs().size());
        } else {
            assertErrorContains("r(" + code + ");");
        }
    }

    // ---- confirm ----

    @Test
    public void variables() {
        check(0, "variable price");
        check(0, "var price mpg");
        check(0, "v pr* mpg-weight");
        check(111, "variable nosuch");
        check(111, "variable price nosuch");
        check(111, "variable zz*");
        check(100, "variable");
        check(0, "variable PRICE");
        check(111, "variable PRICE, exact");
        check(0, "variable price, exact");
        check(198, "variable price, nosuch");
    }

    @Test
    public void typesAndNewNames() {
        check(0, "numeric variable price mpg");
        check(7, "numeric variable make");
        check(0, "string variable make");
        check(7, "str var price");
        check(111, "numeric variable nosuch");
        check(0, "new variable yhat");
        check(110, "new variable yhat price");
        check(198, "new variable 1x");
        check(0, "names a b_2");
        check(7, "names a 2b");
    }

    @Test
    public void files() throws Exception {
        File there = new File(tempDir(), "my data.csv");
        Files.write(there.toPath(), new byte[]{'x'});
        check(0, "file \"my data.csv\"");
        check(0, "file \"" + there.getAbsolutePath() + "\"");
        check(601, "file \"my data\"");
        check(601, "file nosuch.dta");
        check(602, "new file \"my data.csv\"");
        check(0, "new file fresh.csv");
        check(603, "new file nofolder/fresh.csv");
    }

    @Test
    public void numbersMatricesAndText() {
        check(0, "number -5.2e+11");
        check(7, "number 5x");
        check(7, "number");
        check(0, "integer number 1e3");
        check(7, "integer number 5.2");
        run("matrix A = 5");
        check(0, "matrix A");
        check(111, "matrix B");
        check(0, "existence something");
        check(6, "existence");
        check(198, "nosuch thing");
        check(198, "");
    }

    @Test
    public void theUsualIdiomWorks() {
        script("foreach v in price yhat mpg {",
                "capture confirm variable `v'",
                "if _rc generate `v' = 1",
                "else display \"`v' is there\"", "}");
        assertNoErrors();
        assertTrue(df().hasColumn("yhat"));
        assertTrue(outputs().contains("price is there"));
        assertTrue(outputs().contains("mpg is there"));
        script("capture confirm variable price", "if !_rc {", "display \"ok\"", "}");
        assertEquals("ok", lastOutput());
    }

    // ---- macros after a loop ----

    @Test
    public void aLocalSetInALoopSurvivesIt() {
        script("local n = 0", "foreach v in price mpg weight {", "local n = `n' + 1", "}",
                "display `n'");
        assertNoErrors();
        assertEquals("3", lastOutput());
        script("local n = 0", "forvalues i = 1/4 {", "local n = `n' + `i'", "local last `i'", "}",
                "display \"`n' `last'\"");
        assertEquals("10 4", lastOutput());
        script("local all", "foreach v in a b {", "forvalues i = 1/2 {", "local all `all' `v'`i'",
                "}", "}", "display \"`all'\"");
        assertEquals("a1 a2 b1 b2", lastOutput());
    }

    @Test
    public void onlyTheLoopMacroGoesAway() {
        script("foreach v in a b {", "display \"`v'\"", "}", "display \"[`v']\"");
        assertEquals("[]", lastOutput());
        script("local i kept", "forvalues i = 1/2 {", "display `i'", "}", "display \"`i'\"");
        assertEquals("kept", lastOutput());
    }

    @Test
    public void aProgramStillHasLocalsOfItsOwn() {
        script("program define count2", "forvalues i = 1/2 {", "local n = `i'", "}", "end",
                "local n = 7", "count2", "display `n'");
        assertNoErrors();
        assertEquals("7", lastOutput());
    }
}
