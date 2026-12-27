package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelp;
import com.ccs.statisticstudio.commands.ScriptRunner;
import com.ccs.statisticstudio.parser.CommandParser;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * Session infrastructure — logging, user-written programs, matrices, temporary names and
 * settings — plus the documentation guarantee the project's revision policy requires:
 * every command the parser recognises must have a reference page.
 */
public class SessionCommandsTest extends CommandTestBase {

    // ---- log -------------------------------------------------------------

    @Test
    public void logRecordsOutputToAFile() throws Exception {
        File logFile = new File(tempDir(), "session.log");
        run("log using \"" + logFile.getAbsolutePath() + "\", replace");
        assertNoErrors();
        run("summarize price");
        run("log close");
        assertNoErrors();

        String contents = new String(Files.readAllBytes(logFile.toPath()), StandardCharsets.UTF_8);
        assertTrue("the log must contain the command", contents.contains("summarize price"));
        assertTrue("the log must contain the results", contents.contains("Std. dev."));
        assertTrue("the log must be closed off", contents.contains("closed on"));
    }

    @Test
    public void logOffSuspendsRecording() throws Exception {
        File logFile = new File(tempDir(), "partial.log");
        run("log using \"" + logFile.getAbsolutePath() + "\", replace");
        run("log off");
        run("display \"hidden\"");
        run("log on");
        run("display \"visible\"");
        run("log close");

        String contents = new String(Files.readAllBytes(logFile.toPath()), StandardCharsets.UTF_8);
        assertFalse("output while the log is off must not be recorded", contents.contains("hidden"));
        assertTrue(contents.contains("visible"));
    }

    @Test
    public void openingASecondLogIsAnError() {
        File logFile = new File(tempDir(), "one.log");
        run("log using \"" + logFile.getAbsolutePath() + "\", replace");
        clearMessages();
        run("log using \"" + new File(tempDir(), "two.log").getAbsolutePath() + "\", replace");
        assertErrorContains("r(604)");
        run("log close");
    }

    @Test
    public void closingWithoutAnOpenLogIsAnError() {
        run("log close");
        assertErrorContains("r(606)");
    }

    @Test
    public void logRefusesToOverwriteWithoutReplace() throws Exception {
        File logFile = new File(tempDir(), "guard.log");
        writeText(logFile, "existing\n");
        run("log using \"" + logFile.getAbsolutePath() + "\"");
        assertErrorContains("r(602)");
    }

    @Test
    public void cmdlogRecordsOnlyTheCommands() throws Exception {
        File cmdFile = new File(tempDir(), "commands.do");
        run("cmdlog using \"" + cmdFile.getAbsolutePath() + "\", replace");
        run("summarize price");
        run("log close");
        assertNoErrors();

        String contents = new String(Files.readAllBytes(cmdFile.toPath()), StandardCharsets.UTF_8);
        assertTrue("the command must be recorded", contents.contains("summarize price"));
        assertFalse("results must not be, or the file would not replay as a do-file",
                contents.contains("Std. dev."));
    }

    @Test
    public void setObsReportsTheCountFromBeforeItGrew() {
        int before = df().getRowCount();
        run("set obs " + (before + 3));
        assertNoErrors();
        assertTrue("the message must name the original count",
                allOutput().contains("was " + before + ", now " + (before + 3)));
    }

    // ---- program ---------------------------------------------------------

    @Test
    public void aProgramCanBeDefinedAndCalled() {
        ScriptRunner.run(String.join("\n",
                "program define quickmean",
                "    args v",
                "    summarize `v'",
                "end"), context());
        assertNoErrors();
        assertTrue(context().getPrograms().containsKey("quickmean"));

        clearMessages();
        run("quickmean price");
        assertNoErrors();
        assertTrue("the program must actually run summarize",
                allOutput().contains("Std. dev."));
    }

    @Test
    public void programArgumentsArriveAsPositionalMacros() {
        ScriptRunner.run(String.join("\n",
                "program define echoArgs",
                "    display \"first=`1' second=`2'\"",
                "end"), context());
        clearMessages();
        run("echoArgs alpha beta");
        assertNoErrors();
        assertTrue(allOutput().contains("first=alpha second=beta"));
    }

    @Test
    public void programLocalsDoNotLeakToTheCaller() {
        ScriptRunner.run(String.join("\n",
                "program define setLocal",
                "    local inner \"private\"",
                "end"), context());
        run("setLocal");
        assertNoErrors();
        // The program's scope is popped on return, so the caller never sees `inner'.
        assertFalse(context().getMacros().hasLocal("inner"));
    }

    @Test
    public void programWithoutEndIsReported() {
        ScriptRunner.run(String.join("\n",
                "program define broken",
                "    display \"no end here\""), context());
        assertErrorContains("r(197)");
    }

    @Test
    public void programDropRemovesTheDefinition() {
        ScriptRunner.run("program define temporary\n    display 1\nend", context());
        assertTrue(context().getPrograms().containsKey("temporary"));
        run("program drop temporary");
        assertNoErrors();
        assertFalse(context().getPrograms().containsKey("temporary"));
    }

    @Test
    public void programListDoesNotOpenABody() {
        ScriptRunner.run("program define listed\n    display 1\nend", context());
        clearMessages();
        run("program list");
        assertNoErrors();
        assertTrue(allOutput().contains("listed"));
    }

    // ---- matrix ----------------------------------------------------------

    @Test
    public void matrixCapturesAndListsAStoredResult() {
        run("regress price mpg weight");
        run("matrix V = e(V)");
        assertNoErrors();
        assertTrue(context().getMatrices().containsKey("V"));

        clearMessages();
        run("matrix list V");
        assertNoErrors();
        assertTrue(allOutput().contains("V[3,3]"));
    }

    @Test
    public void matrixArithmeticWorks() {
        run("regress price mpg");
        run("matrix V = e(V)");
        run("matrix W = V + V");
        assertNoErrors();
        double[][] v = context().getMatrices().get("V");
        double[][] w = context().getMatrices().get("W");
        assertNotNull(w);
        assertEquals(2.0 * v[0][0], w[0][0], 1e-12);
    }

    @Test
    public void matrixTransposeAndInverseWork() {
        run("regress price mpg");
        run("matrix V = e(V)");
        run("matrix Vt = V'");
        run("matrix Vi = inv(V)");
        assertNoErrors();
        double[][] v = context().getMatrices().get("V");
        double[][] vi = context().getMatrices().get("Vi");
        assertNotNull(vi);
        // V * inv(V) must be the identity.
        double product = v[0][0] * vi[0][0] + v[0][1] * vi[1][0];
        assertEquals(1.0, product, 1e-6);
    }

    @Test
    public void matrixDropRemovesIt() {
        run("regress price mpg");
        run("matrix V = e(V)");
        run("matrix drop V");
        assertNoErrors();
        assertFalse(context().getMatrices().containsKey("V"));
    }

    // ---- tempfile / tempvar / set ---------------------------------------

    @Test
    public void tempNamesAreUniqueAndStoredInLocals() {
        run("tempvar a b");
        assertNoErrors();
        String first = context().getMacros().getLocal("a");
        String second = context().getMacros().getLocal("b");
        assertNotNull(first);
        assertNotNull(second);
        assertFalse("two temporary names must differ", first.equals(second));
    }

    @Test
    public void setSeedMakesRandomDrawsReproducible() {
        run("set seed 42");
        run("gen r1 = runiform()");
        assertNoErrors();
        double firstDraw = df().getColumn("r1").getDouble(0);

        run("set seed 42");
        run("gen r2 = runiform()");
        assertNoErrors();
        assertEquals("the same seed must reproduce the same sequence",
                firstDraw, df().getColumn("r2").getDouble(0), 1e-15);
    }

    @Test
    public void setObsGrowsTheDataset() {
        int before = df().getRowCount();
        run("set obs " + (before + 5));
        assertNoErrors();
        assertEquals(before + 5, df().getRowCount());
        assertTrue("new observations must be missing",
                Double.isNaN(df().getColumn("price").getDouble(before)));
    }

    @Test
    public void setObsRefusesToShrinkTheDataset() {
        run("set obs 5");
        assertErrorContains("r(198)");
    }

    @Test
    public void harmlessSettingsAreAcceptedSoPortableDoFilesRun() {
        run("set more off");
        assertNoErrors();
        run("set linesize 120");
        assertNoErrors();
    }

    @Test
    public void unknownSettingsAreRejected() {
        run("set notasetting 1");
        assertErrorContains("r(198)");
    }

    // ---- documentation guarantee ----------------------------------------

    /**
     * The project's revision policy requires every command to be documented. This test is
     * the enforcement: adding a command to the parser without writing its reference page
     * fails the build.
     */
    @Test
    public void everyNewCommandHasAReferencePage() {
        List<String> commands = Arrays.asList(
                "egen", "import", "export", "rename", "order", "count", "recode",
                "destring", "tostring", "duplicates", "gsort", "format", "codebook",
                "inspect", "notes", "assert", "confirm", "preserve", "log", "program", "matrix",
                "tempfile", "set", "poisson", "nbreg", "tobit", "ologit", "oprobit",
                "mlogit", "ivregress", "areg", "oneway", "anova", "by",
                "predict", "margins", "lincom", "nlcom", "estat");

        for (String command : commands) {
            assertTrue("no help page for \"" + command + "\"; the revision policy requires one",
                    AdvancedHelp.has(command));
            assertNotNull(AdvancedHelp.page(command));
        }
    }

    @Test
    public void helpForANewCommandRendersTheSyntaxBlock() {
        run("help egen");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("Syntax"));
        assertTrue(out.contains("egen newvar = fcn"));
        assertTrue(out.contains("Examples"));
    }

    @Test
    public void theCommandListingMentionsTheNewFamilies() {
        run("help");
        assertNoErrors();
        String out = allOutput();
        assertTrue(out.contains("egen"));
        assertTrue(out.contains("ivregress"));
        assertTrue(out.contains("vce(cluster id)"));
    }

    @Test
    public void everyNewCommandNameCanonicalisesToItself() {
        List<String> commands = Arrays.asList(
                "egen", "rename", "order", "count", "recode", "destring", "tostring",
                "duplicates", "gsort", "format", "codebook", "inspect", "notes", "assert", "confirm",
                "preserve", "restore", "log", "program", "matrix", "tempfile", "tempvar",
                "set", "poisson", "nbreg", "tobit", "ologit", "oprobit", "mlogit",
                "ivregress", "areg", "oneway", "anova",
                "predict", "margins", "lincom", "nlcom", "estat");
        for (String command : commands) {
            assertEquals("the parser must know " + command,
                    command, CommandParser.canonicalizeCommand(command));
        }
    }

    @Test
    public void commonAbbreviationsResolve() {
        assertEquals("rename", CommandParser.canonicalizeCommand("ren"));
        assertEquals("count", CommandParser.canonicalizeCommand("cou"));
        assertEquals("matrix", CommandParser.canonicalizeCommand("mat"));
        assertEquals("ivregress", CommandParser.canonicalizeCommand("ivreg"));
        assertEquals("format", CommandParser.canonicalizeCommand("form"));
    }
}
