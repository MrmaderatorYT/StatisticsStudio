package com.ccs.statisticstudio.help;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.CommandTestBase;
import com.ccs.statisticstudio.commands.ScriptRunner;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Matching help examples to sample data, and running them the way the browser does. */
public class ExampleRunPlannerTest extends CommandTestBase {

    private final HelpCatalog en = HelpCatalog.get("en");
    private static final Set<String> NONE = Collections.emptySet();

    @Test
    public void sampleDatasetVariablesMatchTheAssets() throws Exception {
        for (SampleDatasets d : SampleDatasets.values()) {
            File f = asset(d.assetName());
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), StandardCharsets.UTF_8))) {
                Set<String> header = new LinkedHashSet<>(Arrays.asList(r.readLine().trim().split(",")));
                assertEquals(d.sysuseName, header, d.getVariables());
            }
        }
    }

    @Test
    public void examplesPickTheDatasetWhoseVariablesTheyName() {
        assertEquals(SampleDatasets.AUTO, ExampleRunPlanner.chooseDataset("regress price mpg weight", null));
        assertEquals(SampleDatasets.CENSUS, ExampleRunPlanner.chooseDataset("summarize pop medage", null));
        assertEquals(SampleDatasets.NLSW_PANEL,
                ExampleRunPlanner.chooseDataset("xtreg ln_wage grade age tenure, fe", HelpCategory.PANEL));
        assertEquals(SampleDatasets.TSMACRO,
                ExampleRunPlanner.chooseDataset("arima inflation, arima(1,0,1)", HelpCategory.TIME_SERIES));
        assertEquals(SampleDatasets.TSMACRO,
                ExampleRunPlanner.chooseDataset("var gdp inflation interest, lags(1/2)", HelpCategory.TIME_SERIES));
        assertEquals(SampleDatasets.AUTO,
                ExampleRunPlanner.chooseDataset("egen avgprice = mean(price), by(rep78)", HelpCategory.DATA));
        assertEquals(SampleDatasets.AUTO,
                ExampleRunPlanner.chooseDataset("regress price i.rep78 mpg", HelpCategory.REGRESSION));
    }

    @Test
    public void panelCommandsWithoutVariablesGetThePanelData() {
        assertEquals(SampleDatasets.NLSW_PANEL, ExampleRunPlanner.chooseDataset("xtdescribe", HelpCategory.PANEL));
        assertEquals(SampleDatasets.TSMACRO, ExampleRunPlanner.chooseDataset("tsappend, add(8)", HelpCategory.TIME_SERIES));
    }

    @Test
    public void commandsThatNeedNoDataLoadNothing() {
        assertNull(ExampleRunPlanner.chooseDataset("display 2 + 2", HelpCategory.PROGRAMMING));
        assertNull(ExampleRunPlanner.chooseDataset("set seed 12345", HelpCategory.PROGRAMMING));
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(en.find("display"), 2, NONE);
        assertNull(p.dataset);
        assertFalse(p.illustrative);
    }

    @Test
    public void postestimationReplaysTheModelAboveIt() {
        HelpTopic margins = en.find("margins");
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(margins, 1, NONE);
        assertEquals(SampleDatasets.AUTO, p.dataset);
        assertEquals(Collections.singletonList("logit foreign mpg weight"), p.setup);
        String script = p.toScript();
        assertTrue(script.startsWith("sysuse auto\n"));
        assertTrue(script.contains("capture quietly logit foreign mpg weight\n"));
        assertTrue(script.endsWith("margins, dydx(*)"));
    }

    @Test
    public void hausmanReplaysBothStoredModels() {
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(en.find("hausman"), 4, NONE);
        assertEquals(SampleDatasets.NLSW_PANEL, p.dataset);
        // The page never declares the panel; the plan does it for the sample data.
        assertEquals("xtset idcode year", p.setup.get(0));
        assertEquals(5, p.setup.size());
    }

    @Test
    public void anIndependentExampleRunsAlone() {
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(en.find("summarize"), 2, NONE);
        assertTrue(p.setup.isEmpty());
        assertEquals(SampleDatasets.AUTO, p.dataset);
    }

    @Test
    public void dataAlreadyInMemoryIsKeptWhenItHasTheVariables() {
        Set<String> autoVars = SampleDatasets.AUTO.getVariables();
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(en.find("regress"), 0, autoVars);
        assertNull("auto is already loaded", p.dataset);

        ExampleRunPlanner.Plan panel = ExampleRunPlanner.plan(en.find("xtreg"), 1, autoVars);
        assertEquals(SampleDatasets.NLSW_PANEL, panel.dataset);

        // A bare command runs on whatever the user has loaded.
        Set<String> mine = new HashSet<>(Arrays.asList("wage", "age"));
        assertNull(ExampleRunPlanner.plan(en.find("describe"), 0, mine).dataset);
    }

    @Test
    public void exampleNamesNoSampleHasAreMarkedIllustrative() {
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(en.find("poisson"), 0, NONE);
        assertTrue(p.illustrative);
        assertNull(p.dataset);

        // The user's own data can make it real.
        Set<String> mine = new HashSet<>(Arrays.asList("accidents", "traffic", "vehicleMiles"));
        assertFalse(ExampleRunPlanner.plan(en.find("poisson"), 0, mine).illustrative);
    }

    @Test
    public void aVariableGeneratedByAnEarlierRunIsNotGeneratedAgain() {
        Set<String> vars = new HashSet<>(SampleDatasets.AUTO.getVariables());
        HelpTopic replace = en.find("replace");
        assertEquals(1, ExampleRunPlanner.plan(replace, 1, vars).setup.size());
        vars.add("priceK");
        assertTrue(ExampleRunPlanner.plan(replace, 1, vars).setup.isEmpty());
    }

    @Test
    public void namesAnExampleCreatesAreNotMistakenForMissingVariables() {
        assertFalse(ExampleRunPlanner.plan(en.find("rename"), 0, NONE).illustrative);
        assertFalse(ExampleRunPlanner.plan(en.find("rename"), 1, NONE).illustrative);
        assertFalse(ExampleRunPlanner.plan(en.find("encode"), 0, NONE).illustrative);
        assertFalse(ExampleRunPlanner.plan(en.find("program"), 1, NONE).illustrative);
        assertFalse(ExampleRunPlanner.plan(en.find("regress"), 2, NONE).illustrative);
        assertFalse(ExampleRunPlanner.plan(en.find("graph"), 1, NONE).illustrative);
    }

    @Test
    public void runAllPlansTheWholePage() {
        ExampleRunPlanner.Plan p = ExampleRunPlanner.planAll(en.find("xtreg"), NONE);
        assertEquals(SampleDatasets.NLSW_PANEL, p.dataset);
        assertTrue(p.toScript().contains("xtset idcode year\nxtreg"));
    }

    @Test
    public void timeSeriesPagesLoadTheMacroSeriesAndDeclareTheTime() {
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(en.find("arima"), 0, NONE);
        assertEquals(SampleDatasets.TSMACRO, p.dataset);
        assertEquals("tsset t", p.setup.get(0));
        assertTrue(p.toScript().startsWith("sysuse tsmacro\n"));

        ExampleRunPlanner.Plan v = ExampleRunPlanner.plan(en.find("var"), 0, NONE);
        assertEquals(SampleDatasets.TSMACRO, v.dataset);
        assertFalse(v.illustrative);
    }

    /**
     * The point of the planner: every example the browser offers to run — the ones not
     * marked illustrative — runs cleanly on the data it picks, in the categories whose
     * examples do not touch files.
     */
    /** Subcommands such as "bar" or "wardslinkage" are not variables the samples lack. */
    @Test
    public void graphAndPatternExamplesLoadTheirSample() {
        for (HelpTopic t : en.all()) {
            boolean graph = t.getName().equals("graph") || t.getName().equals("box") || t.getName().equals("scatter")
                    || t.getName().equals("kdensity");
            if (!graph && t.getCategory() != HelpCategory.PATTERNS) continue;
            for (int i = 0; i < t.getExamples().size(); i++) {
                ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(t, i, NONE);
                if (p.example.startsWith("graph export")) continue;   // uses the graph already drawn
                assertFalse(t.getName() + " #" + i, p.illustrative);
            }
        }
        ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(en.find("cluster"), 3, NONE);
        assertTrue(p.toScript(), p.toScript().contains("cluster wardslinkage"));
    }

    @Test
    public void runnableExamplesRunWithoutErrors() throws Exception {
        Set<HelpCategory> categories = EnumSet.allOf(HelpCategory.class);
        Set<String> skip = new HashSet<>(Arrays.asList(
                "import", "use", "do", "append", // read files the test folder lacks
                "cd", "project", "theme", "sysuse", // need the Android context
                "tempfile",                         // temp paths are platform-specific
                "quietly",                          // shows capture swallowing an error
                "putdocx"));                        // writes a Word file
        List<String> failures = new ArrayList<>();
        for (HelpTopic t : en.all()) {
            if (!categories.contains(t.getCategory()) || skip.contains(t.getName())) continue;
            for (int i = 0; i < t.getExamples().size(); i++) {
                ExampleRunPlanner.Plan p = ExampleRunPlanner.plan(t, i, NONE);
                if (p.illustrative) continue;
                // sysuse needs the Android asset manager; exporting a graph needs Bitmap.
                String first = ExampleRunPlanner.firstCommand(p.example);
                if (first.equals("sysuse") || p.example.startsWith("graph export")) continue;
                loadSample(p.dataset != null ? p.dataset : SampleDatasets.AUTO);
                context().setPanelSettings(null);
                clearMessages();
                String script = p.toScript();
                if (p.dataset != null) script = script.substring(script.indexOf('\n') + 1);
                try {
                    ScriptRunner.run(script, context());
                } catch (RuntimeException e) {
                    failures.add(t.getName() + " #" + i + ": " + e);
                    continue;
                }
                if (!errors().isEmpty()) {
                    failures.add(t.getName() + " #" + i + " [" + p.example + "]: " + errors());
                }
            }
        }
        assertTrue(failures.size() + " example(s) failed:\n" + String.join("\n", failures),
                failures.isEmpty());
    }

    private void loadSample(SampleDatasets d) throws Exception {
        try (InputStream is = new FileInputStream(asset(d.assetName()))) {
            DataFrame df = CsvManager.loadFromStream(is, d.sysuseName);
            context().setActiveDataFrame(df);
        }
    }

    private static File asset(String name) {
        File f = new File("src/main/assets/" + name);
        if (!f.exists()) f = new File("app/src/main/assets/" + name);
        assertTrue(name + " must exist", f.exists());
        return f;
    }
}
