package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Regressions found by the on-device roadmap smoke script. */
public class RoadmapRegressionFixesTest extends CommandTestBase {

    @Test
    public void bootstrapWithOptionsButNoExpListDefaultsToB() {
        run("bootstrap, reps(5) seed(1): regress price mpg");
        assertNoErrors();
    }

    @Test
    public void exportJsonRoundTrips() throws Exception {
        File f = new File(tempDir(), "rt.json");
        run("export json using " + f.getAbsolutePath());
        assertNoErrors();
        assertTrue(f.exists());
        assertTrue(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).startsWith("["));
        run("import json using " + f.getAbsolutePath() + ", clear");
        assertNoErrors();
        assertEquals(75, df().getRowCount());
    }

    @Test
    public void esttabAcceptsAbsolutePath() {
        File f = new File(tempDir(), "sub_abs.tex");
        run("regress price mpg");
        run("estimates store m1");
        run("esttab using " + f.getAbsolutePath() + ", replace");
        assertNoErrors();
        assertTrue(f.exists());
    }

    @Test
    public void helpRegressHasAPage() {
        run("help regress");
        assertTrue(allOutput().contains("Linear regression"));
    }
}
