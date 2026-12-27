package com.ccs.statisticstudio.ui.report;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.CommandTestBase;
import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.commands.Explain;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.ui.console.ConsoleEntry;
import com.ccs.statisticstudio.ui.console.ConsoleLog;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;

import javax.xml.parsers.DocumentBuilderFactory;

/** Turning results of a session into a report. */
public class ReportTest extends CommandTestBase {

    private final ConsoleLog log = new ConsoleLog();

    @Before
    public void listen() {
        context().setOutputListener(new ExecutionContext.OutputListener() {
            @Override
            public void onOutput(String text, boolean isError) {
                log.append(text, isError);
            }

            @Override
            public void onGraphRequested(String type, String yVar, String xVar, double slope, double intercept) {
                log.attachGraph(type, yVar, xVar, slope, intercept);
            }

            @Override
            public void onGraphSpecRequested(GraphSpec spec) {
                log.attachGraph(spec);
            }

            @Override
            public void onEstimationResult(RegressionResult result) {
                log.attachEstimation(result);
            }

            @Override
            public void onExplanationReady(Explain.Words words) {
                log.attachWords(words);
            }

            @Override
            public void onBrowseRequested() {
            }

            @Override
            public void onDatasetChanged(DataFrame df) {
            }

            @Override
            public void onClearConsole() {
            }

            @Override
            public void onProjectChanged(Project project) {
            }
        });
        run("generate lnp = ln(price)");
        run("regress price mpg i.foreign");
        run("explain");
        run("pwmean mpg, over(rep78) graph");
        run("regress price nosuch");
        run("help regress");
    }

    @After
    public void resetLanguage() {
        AdvancedHelpUk.setLocaleSource(null);
    }

    private List<ConsoleEntry> analyses() {
        List<ConsoleEntry> out = new ArrayList<>();
        for (ConsoleEntry e : log.getEntries()) if (Report.isAnalysis(e)) out.add(e);
        return out;
    }

    private Report report(boolean explain) {
        return Report.build("A & B: <report>", "today", analyses(), explain, new Report.Labels(), ConsoleEntry::getGraphSpec);
    }

    private static long count(Report r, Report.Kind kind) {
        return r.blocks.stream().filter(b -> b.kind == kind).count();
    }

    @Test
    public void offersResultsOnly() {
        assertEquals(2, analyses().size());
        for (ConsoleEntry e : log.getEntries()) {
            if (e.command != null && (e.command.startsWith("help") || e.command.startsWith("explain")
                    || e.command.contains("nosuch"))) assertFalse(e.command, Report.fits(e));
        }
    }

    @Test
    public void collectsTableGraphAndExplanation() {
        Report r = report(true);
        assertEquals(1, count(r, Report.Kind.TABLE));
        assertEquals(1, count(r, Report.Kind.GRAPH));
        assertEquals(1, count(r, Report.Kind.CODE));
        assertTrue(count(r, Report.Kind.SUBHEADING) >= 4);
        List<List<String>> table = r.blocks.stream().filter(b -> b.kind == Report.Kind.TABLE).findFirst().get().table;
        for (List<String> row : table) assertEquals(5, row.size());
        assertEquals("_cons", table.get(table.size() - 1).get(0));
        assertEquals("95% interval", table.get(0).get(4));
        assertEquals(0, count(report(false), Report.Kind.SUBHEADING));
        AdvancedHelpUk.setLocaleSource(() -> new Locale("uk"));
        assertTrue(report(true).blocks.stream().anyMatch(b -> "Що вийшло".equals(b.text)));
    }

    /** Every part of the Word file is well-formed and the picture is where the text points. */
    @Test
    public void writesWord() throws Exception {
        File file = folder.newFile("r.docx");
        byte[] png = {1, 2, 3};
        WordReport.write(report(true), file, (spec, w, h) -> png);
        try (ZipFile zip = new ZipFile(file)) {
            for (String part : new String[]{"[Content_Types].xml", "word/document.xml", "word/_rels/document.xml.rels", "word/styles.xml"}) {
                DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
                f.setNamespaceAware(true);
                try (InputStream in = zip.getInputStream(zip.getEntry(part))) {
                    assertNotNull(f.newDocumentBuilder().parse(in));
                }
            }
            assertNotNull(zip.getEntry("word/media/image1.png"));
            String text = new String(zip.getInputStream(zip.getEntry("word/document.xml")).readAllBytes(), "UTF-8");
            assertTrue(text.contains("r:embed=\"rIdImage1\"") && text.contains("A &amp; B: &lt;report&gt;"));
            assertTrue(text.contains("Pairwise comparisons of means"));
        }
    }

    @Test
    public void formatsNumbers() {
        assertEquals("1.235", Report.number(1.23456));
        assertEquals("−0.05", Report.number(-0.05));
        assertEquals("12346", Report.number(12345.6));
        assertEquals("0", Report.number(0));
        assertEquals("2", Report.number(2));
        assertEquals("–", Report.number(Double.NaN));
        assertEquals("100", Report.number(100));
    }

    @Test
    public void nameIsSafeForAFile() {
        assertEquals("A & B_ _report_", report(false).baseName());
        assertEquals("report", Report.build("  ", "", new ArrayList<>(), false, new Report.Labels(), e -> null).baseName());
    }

    @Test
    public void longLinesGetSmallerType() {
        assertEquals(9, WordReport.codeSize("short", 451, 9), 0);
        String wide = new String(new char[120]).replace('\0', 'x');
        assertTrue(WordReport.codeSize(wide, 451, 9) * 0.602 * 120 <= 451);
    }
}
