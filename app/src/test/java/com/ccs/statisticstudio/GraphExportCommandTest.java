package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.graph.GraphExport;
import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.LegendPosition;
import com.ccs.statisticstudio.graph.PaletteScheme;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** {@code graph export} with its size, background and scheme options. */
public class GraphExportCommandTest extends CommandTestBase {

    private GraphExport.Host savedHost;

    @Before
    public void rememberHost() {
        savedHost = GraphExport.getHost();
        GraphExport.setHost(null);
    }

    @After
    public void restoreHost() {
        GraphExport.setHost(savedHost);
    }

    private String read(String name) throws IOException {
        return new String(Files.readAllBytes(new File(tempDir(), name).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void transparentSvgHasNoBackgroundRect() throws Exception {
        run("twoway (scatter price weight) (lfit price weight)");
        run("graph export clear.svg, background(none) width(1600) height(1000) replace");
        assertNoErrors();
        String svg = read("clear.svg");
        assertFalse(svg.contains("id=\"background\""));
        assertTrue(svg.contains("width=\"1600\" height=\"1000\""));
        assertTrue(lastOutput().contains("transparent"));
    }

    @Test
    public void defaultConsoleExportIsOnWhite() throws Exception {
        run("twoway (scatter price weight) (lfit price weight)");
        run("graph export white.svg, replace");
        assertNoErrors();
        assertTrue(read("white.svg").contains("id=\"background\" x=\"0\" y=\"0\" width=\"1280\" height=\"800\" fill=\"#FFFFFF\""));
    }

    @Test
    public void hexBackgroundAndSchemeReachTheFile() throws Exception {
        run("twoway (scatter price weight) (lfit price weight)");
        run("graph export navy.svg, background(#1A2B3C) scheme(okabeito) replace");
        assertNoErrors();
        String svg = read("navy.svg");
        assertTrue(svg.contains("fill=\"#1A2B3C\""));
        // Okabe-Ito on a dark surface starts with sky blue.
        assertTrue(svg.contains("#56B4E9"));
    }

    @Test
    public void singlePlotCommandsCanBeExported() throws Exception {
        run("scatter price weight");
        run("graph export s.svg, replace");
        run("histogram price");
        run("graph export h.svg, replace");
        run("box mpg");
        run("graph export b.svg, replace");
        assertNoErrors();
        assertTrue(read("s.svg").contains("<circle"));
        assertTrue(read("h.svg").contains("Frequency"));
        assertTrue(read("b.svg").contains(">mpg</text>"));
    }

    @Test
    public void unknownSchemeIsReported() {
        run("twoway (scatter price weight)");
        run("graph export a.svg, scheme(rainbow)");
        assertErrorContains("scheme rainbow not found");
    }

    @Test
    public void unknownFormatIsReported() {
        run("twoway (scatter price weight)");
        run("graph export a.gif");
        assertErrorContains("png, .svg or .pdf");
    }

    @Test
    public void existingFileNeedsReplace() throws Exception {
        run("twoway (scatter price weight)");
        run("graph export a.svg");
        assertNoErrors();
        run("graph export a.svg");
        assertErrorContains("already exists");
    }

    @Test
    public void pngWithoutTheAppHostSuggestsSvg() {
        run("twoway (scatter price weight)");
        run("graph export a.png, replace");
        assertErrorContains("use a .svg filename");
    }

    @Test
    public void pngGoesThroughTheHostWithTheParsedOptions() throws Exception {
        RecordingHost host = new RecordingHost();
        GraphExport.setHost(host);

        run("twoway (scatter price weight) (lfit price weight)");
        run("graph export fig.png, width(800) height(500) background(none) scheme(mono) dpi(150) legend(right) nogrid replace");
        assertNoErrors();

        assertNotNull(host.options);
        assertSame(GraphExportOptions.Format.PNG, host.options.format);
        assertEquals(800, host.options.width);
        assertEquals(500, host.options.height);
        assertEquals(150, host.options.dpi);
        assertSame(GraphStyle.Background.TRANSPARENT, host.options.style.background);
        assertSame(PaletteScheme.MONOCHROME, host.options.style.scheme);
        assertSame(LegendPosition.RIGHT, host.options.style.legend);
        assertFalse(host.options.style.grid);
        assertEquals(2, host.spec.getLayers().size());
        assertEquals("PNGDATA", read("fig.png"));
    }

    /** As with ggsave() in R, dpi() alone decides how many pixels the picture gets. */
    @Test
    public void dpiAloneSetsThePixelsOfAPng() {
        int[][] cases = {{72, 461, 288}, {300, 1920, 1200}, {500, 3200, 2000}, {1024, 6554, 4096}, {1250, 8000, 5000}};
        for (int[] c : cases) {
            RecordingHost host = new RecordingHost();
            GraphExport.setHost(host);
            run("twoway (scatter price weight)");
            run("graph export fig.png, dpi(" + c[0] + ") replace");
            assertNoErrors();
            assertEquals(c[0], host.options.dpi);
            assertEquals("width at " + c[0], c[1], host.options.width);
            assertEquals("height at " + c[0], c[2], host.options.height);
        }
    }

    @Test
    public void dpiWithASizeLeavesThePixelsAlone() {
        RecordingHost host = new RecordingHost();
        GraphExport.setHost(host);
        run("twoway (scatter price weight)");
        run("graph export fig.png, width(1600) dpi(1024) replace");
        assertNoErrors();
        assertEquals(1024, host.options.dpi);
        assertEquals(1600, host.options.width);
        assertEquals(1000, host.options.height);
    }

    @Test
    public void dpiLeavesVectorFilesAtTheirSize() throws Exception {
        RecordingHost host = new RecordingHost();
        GraphExport.setHost(host);
        run("twoway (scatter price weight)");
        run("graph export fig.pdf, dpi(600) replace");
        assertNoErrors();
        assertEquals(1920, host.options.width);
        assertEquals(600, host.options.dpi);
        run("graph export fig.svg, dpi(600) replace");
        assertNoErrors();
        assertTrue(read("fig.svg").contains("width=\"1920\" height=\"1200\""));
    }

    @Test
    public void impossibleDpiIsExplained() {
        GraphExport.setHost(new RecordingHost());
        run("twoway (scatter price weight)");
        run("graph export fig.png, dpi(2400) replace");
        assertErrorContains("dpi(2400) makes a 15360x9600 PNG");
        clearMessages();
        run("graph export fig.png, dpi(20) replace");
        assertErrorContains("between 36 and 2400");
        clearMessages();
        run("graph export fig.png, width(4000) dpi(2400) replace");
        assertNoErrors();
    }

    @Test
    public void consoleExportStartsFromTheSavedSettings() throws Exception {
        RecordingHost host = new RecordingHost();
        host.defaults.scheme = PaletteScheme.STATA;
        host.defaults.fontScale = 1.5f;
        GraphExport.setHost(host);

        run("twoway (scatter price weight)");
        run("graph export fig.pdf, replace");
        assertNoErrors();
        assertSame(PaletteScheme.STATA, host.options.style.scheme);
        assertEquals(1.5f, host.options.style.fontScale, 1e-6);
        // "Theme" would make a dark-mode user's paper figure dark; exports start on white.
        assertSame(GraphStyle.Background.WHITE, host.options.style.background);
    }

    @Test
    public void transparentPdfIsRefused() {
        GraphExport.setHost(new RecordingHost());
        run("twoway (scatter price weight)");
        run("graph export fig.pdf, background(none) replace");
        assertErrorContains("PDF does not support a transparent background");
    }

    /**
     * graph/gr belongs to GraphCommands; its export must reach the shared options, not a
     * light-palette-only writer, for the roadmap's painter graphs as well.
     */
    @Test
    public void barChartExportHonoursBackgroundSchemeAndGrid() throws Exception {
        run("graph bar price mpg, over(foreign)");
        run("graph export bars.svg, background(none) scheme(okabeito) nogrid replace");
        assertNoErrors();
        String svg = read("bars.svg");
        assertFalse(svg.contains("id=\"background\""));
        assertTrue(svg.contains("#0072B2"));
        assertTrue(svg.contains("#E69F00"));
        assertFalse("nogrid leaves out the dashed grid", svg.contains("stroke-dasharray"));
        assertTrue(lastOutput().contains("transparent"));

        run("gr export bars2.svg, replace");
        assertNoErrors();
        assertTrue(read("bars2.svg").contains("stroke-dasharray"));
    }

    @Test
    public void pngExportOfAPainterGraphGoesThroughTheHost() throws Exception {
        RecordingHost host = new RecordingHost();
        GraphExport.setHost(host);
        run("graph pie, over(rep78)");
        run("graph export pie.png, background(none) scheme(mono) replace");
        assertNoErrors();
        assertNotNull(host.spec.getPainter());
        assertSame(GraphStyle.Background.TRANSPARENT, host.options.style.background);
        assertSame(PaletteScheme.MONOCHROME, host.options.style.scheme);
    }

    /** A transparent figure is pasted on white paper: Auto text must stay dark in a dark theme. */
    @Test
    public void transparentExportInDarkThemeKeepsDarkText() throws Exception {
        GraphExport.setHost(new RecordingHost());
        run("twoway (scatter price weight)");
        run("graph export clear.svg, background(none) replace");
        assertNoErrors();
        String svg = read("clear.svg");
        assertTrue(svg.contains(hex(GraphPalette.light().text)));
        assertFalse(svg.contains(hex(GraphPalette.dark().text)));
    }

    private static String hex(int argb) {
        return String.format("#%06X", argb & 0xFFFFFF);
    }

    /** Stands in for the Android encoder, recording what it was asked to draw. */
    private static final class RecordingHost implements GraphExport.Host {
        final GraphStyle defaults = new GraphStyle();
        GraphSpec spec;
        GraphExportOptions options;

        @Override
        public GraphStyle defaultStyle() {
            return defaults;
        }

        @Override
        public boolean isDarkTheme() {
            return true;
        }

        @Override
        public void writeRaster(GraphSpec spec, GraphExportOptions options, boolean darkTheme,
                                OutputStream out) throws IOException {
            this.spec = spec;
            this.options = options;
            out.write("PNGDATA".getBytes(StandardCharsets.US_ASCII));
        }
    }
}
