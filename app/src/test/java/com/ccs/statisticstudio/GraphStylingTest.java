package com.ccs.statisticstudio;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.ccs.statisticstudio.graph.GraphColors;
import com.ccs.statisticstudio.graph.GraphExport;
import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.GraphSurface;
import com.ccs.statisticstudio.graph.LegacyGraphs;
import com.ccs.statisticstudio.graph.LegendPosition;
import com.ccs.statisticstudio.graph.PaletteScheme;
import com.ccs.statisticstudio.graph.PngMetadata;
import com.ccs.statisticstudio.graph.SvgSurface;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * Graph colours, palettes, rendering settings and export options: everything about how a
 * graph looks and is written that does not need Android.
 */
public class GraphStylingTest {

    // =====================================================================
    // Hex colours
    // =====================================================================

    @Test
    public void parsesSixDigitHexWithAndWithoutHash() {
        assertEquals(0xFF0072B2, GraphColors.parseHex("#0072B2"));
        assertEquals(0xFF0072B2, GraphColors.parseHex("0072b2"));
        assertEquals(0xFF0072B2, GraphColors.parseHex("  #0072b2 "));
    }

    @Test
    public void parsesShortAndAlphaHex() {
        assertEquals(0xFFAABBCC, GraphColors.parseHex("#abc"));
        assertEquals(0x800072B2, GraphColors.parseHex("#800072B2"));
        assertEquals(0x00000000, GraphColors.parseHex("#00000000"));
    }

    @Test
    public void rejectsMalformedHex() {
        for (String bad : new String[]{"#12345", "zzzzzz", "", "#", "#GGGGGG", "#1234567"}) {
            try {
                GraphColors.parseHex(bad);
                fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
            assertFalse(GraphColors.isHex(bad));
        }
        try {
            GraphColors.parseHex(null);
            fail("accepted null");
        } catch (IllegalArgumentException expected) {
            // ok
        }
        assertEquals(0xFF123456, GraphColors.parseHexOr("nope", 0xFF123456));
    }

    @Test
    public void formatsHexRoundTrip() {
        assertEquals("#0072B2", GraphColors.toHex(0xFF0072B2));
        assertEquals("#0072B2", GraphColors.toHexWithAlpha(0xFF0072B2));
        assertEquals("#800072B2", GraphColors.toHexWithAlpha(0x800072B2));
        assertEquals(0xFFE69F00, GraphColors.parseHex(GraphColors.toHex(0xFFE69F00)));
    }

    @Test
    public void contrastPicksTheReadableText() {
        assertEquals(21.0, GraphColors.contrast(GraphColors.BLACK, GraphColors.WHITE), 0.01);
        assertTrue(GraphColors.isDark(GraphColors.BLACK));
        assertTrue(GraphColors.isDark(0xFF0C0E13));
        assertTrue(GraphColors.isDark(0xFF1A476F));
        assertFalse(GraphColors.isDark(GraphColors.WHITE));
        assertFalse(GraphColors.isDark(0xFFF8D067));
    }

    // =====================================================================
    // Palette presets
    // =====================================================================

    @Test
    public void schemeNamesAndAliasesResolve() {
        assertSame(PaletteScheme.DEFAULT, PaletteScheme.parse("default"));
        assertSame(PaletteScheme.STATA, PaletteScheme.parse("s2color"));
        assertSame(PaletteScheme.STATA, PaletteScheme.parse("Stata"));
        assertSame(PaletteScheme.OKABE_ITO, PaletteScheme.parse("okabeito"));
        assertSame(PaletteScheme.OKABE_ITO, PaletteScheme.parse("okabe-ito"));
        assertSame(PaletteScheme.OKABE_ITO, PaletteScheme.parse("colorblind"));
        assertSame(PaletteScheme.GRAYSCALE, PaletteScheme.parse("grey"));
        assertSame(PaletteScheme.MONOCHROME, PaletteScheme.parse("publication"));
        assertSame(PaletteScheme.MONOCHROME, PaletteScheme.parse("s1mono"));
        assertNull(PaletteScheme.parse("rainbow"));
        assertNull(PaletteScheme.parse(null));
    }

    @Test
    public void presetsHaveTheirPublishedColours() {
        int[] okabe = PaletteScheme.OKABE_ITO.colors(false);
        assertEquals(0xFF0072B2, okabe[0]);
        assertEquals(0xFFE69F00, okabe[1]);
        assertEquals(0xFF1A476F, PaletteScheme.STATA.colors(false)[0]);
        assertArrayEquals(new int[]{0xFF000000}, PaletteScheme.MONOCHROME.colors(false));
        assertArrayEquals(new int[]{0xFFFFFFFF}, PaletteScheme.MONOCHROME.colors(true));
        // The default scheme is exactly the palette the app has always drawn with.
        assertArrayEquals(GraphPalette.light().series, PaletteScheme.DEFAULT.colors(false));
        assertArrayEquals(GraphPalette.dark().series, PaletteScheme.DEFAULT.colors(true));
    }

    @Test
    public void darkSurfacesLiftColoursThatWouldVanish() {
        int navy = PaletteScheme.STATA.colors(false)[0];
        int lifted = PaletteScheme.STATA.colors(true)[0];
        assertNotEquals(navy, lifted);
        assertTrue(GraphColors.contrast(lifted, 0xFF0C0E13) > GraphColors.contrast(navy, 0xFF0C0E13));
        for (int c : PaletteScheme.GRAYSCALE.colors(false)) {
            int r = (c >> 16) & 0xFF;
            assertEquals("grayscale colours must be grey", r, (c >> 8) & 0xFF);
            assertEquals("grayscale colours must be grey", r, c & 0xFF);
        }
    }

    @Test
    public void colorsReturnsACopy() {
        int[] a = PaletteScheme.OKABE_ITO.colors(false);
        a[0] = 0;
        assertEquals(0xFF0072B2, PaletteScheme.OKABE_ITO.colors(false)[0]);
    }

    // =====================================================================
    // Settings resolution
    // =====================================================================

    @Test
    public void transparentBackgroundHasZeroAlpha() {
        GraphStyle s = new GraphStyle();
        s.background = GraphStyle.Background.TRANSPARENT;
        GraphPalette p = s.toPalette(false);
        assertEquals(0, GraphColors.alpha(p.background));
        assertTrue(p.isTransparent());
    }

    @Test
    public void textContrastsWithTheChosenBackground() {
        GraphStyle white = new GraphStyle();
        white.background = GraphStyle.Background.WHITE;
        // White canvas in a dark theme: the text must be the dark-on-light colours.
        assertEquals(GraphPalette.light().text, white.toPalette(true).text);
        assertEquals(GraphColors.WHITE, white.toPalette(true).background);

        GraphStyle navy = new GraphStyle();
        navy.background = GraphStyle.Background.CUSTOM;
        navy.customBackground = 0xFF1A2B3C;
        GraphPalette p = navy.toPalette(false);
        assertEquals(0xFF1A2B3C, p.background);
        assertEquals(GraphPalette.dark().text, p.text);
        assertEquals(GraphPalette.dark().title, p.title);

        GraphStyle theme = new GraphStyle();
        assertEquals(GraphPalette.dark().background, theme.toPalette(true).background);
        assertEquals(GraphPalette.light().background, theme.toPalette(false).background);
    }

    @Test
    public void textToneOverridesAutoContrast() {
        GraphStyle s = new GraphStyle();
        s.background = GraphStyle.Background.TRANSPARENT;
        s.textTone = GraphStyle.TextTone.DARK;
        assertEquals(GraphPalette.light().text, s.toPalette(true).text);
        s.textTone = GraphStyle.TextTone.LIGHT;
        assertEquals(GraphPalette.dark().text, s.toPalette(false).text);
        s.textTone = GraphStyle.TextTone.AUTO;
        assertEquals("transparent follows the theme", GraphPalette.dark().text, s.toPalette(true).text);
    }

    @Test
    public void seriesOverridesReplaceSchemeColours() {
        GraphStyle s = new GraphStyle();
        s.scheme = PaletteScheme.OKABE_ITO;
        s.setSeriesColor(1, 0xFF123456);
        GraphPalette p = s.toPalette(false);
        assertEquals(0xFF0072B2, p.seriesColor(0));
        assertEquals(0xFF123456, p.seriesColor(1));
        assertEquals(0xFF009E73, p.seriesColor(2));

        s.setSeriesColor(1, 0);
        assertFalse(s.hasSeriesOverrides());
        assertEquals(0xFFE69F00, s.toPalette(false).seriesColor(1));
    }

    /** An override colours its own layer only, on screen exactly as in the file and swatches. */
    @Test
    public void seriesOverrideDoesNotLeakIntoOtherLayers() {
        GraphStyle mono = new GraphStyle();
        mono.scheme = PaletteScheme.MONOCHROME;
        mono.background = GraphStyle.Background.WHITE;
        mono.setSeriesColor(0, 0xFFFF0000);
        GraphPalette screen = mono.toPalette(false);
        GraphPalette file = GraphExport.palette(twoLayerSpec(), optionsFor(mono), false);
        int[] swatches = mono.resolveSeries(false, 3, true);
        assertEquals(0xFFFF0000, screen.seriesColor(0));
        for (int layer = 1; layer < 3; layer++) {
            assertEquals(GraphColors.BLACK, screen.seriesColor(layer));
            assertEquals(screen.seriesColor(layer), file.seriesColor(layer));
            assertEquals(swatches[layer], screen.seriesColor(layer));
        }

        GraphStyle def = new GraphStyle();
        def.background = GraphStyle.Background.WHITE;
        def.setSeriesColor(0, 0xFF00AA00);
        int[] cycle = PaletteScheme.DEFAULT.colors(false);
        GraphPalette onScreen = def.toPalette(false);
        GraphPalette inFile = GraphExport.palette(twoLayerSpec(), optionsFor(def), false);
        for (int layer = 1; layer < 3 * cycle.length; layer++) {
            assertEquals("layer " + layer, cycle[layer % cycle.length], onScreen.seriesColor(layer));
            assertEquals("layer " + layer, onScreen.seriesColor(layer), inFile.seriesColor(layer));
        }
        assertEquals(0xFF00AA00, onScreen.seriesColor(0));
        assertEquals(cycle[0], onScreen.seriesColor(cycle.length));
    }

    /** A transparent file goes on a white page, so Auto text stays dark in a dark theme. */
    @Test
    public void transparentFileUsesDarkTextInDarkTheme() {
        GraphStyle s = new GraphStyle();
        s.background = GraphStyle.Background.TRANSPARENT;
        GraphPalette file = s.toFilePalette(true);
        assertEquals(GraphPalette.light().text, file.text);
        assertEquals(GraphPalette.light().title, file.title);
        assertEquals(PaletteScheme.DEFAULT.colors(false)[0], file.seriesColor(0));
        assertEquals(0, GraphColors.alpha(file.background));
        GraphPalette exported = GraphExport.palette(twoLayerSpec(), optionsFor(s), true);
        assertEquals(GraphPalette.light().text, exported.text);
        // Explicit tones still win.
        s.textTone = GraphStyle.TextTone.LIGHT;
        assertEquals(GraphPalette.dark().text, s.toFilePalette(false).text);
    }

    private static GraphExportOptions optionsFor(GraphStyle style) {
        GraphExportOptions o = new GraphExportOptions();
        o.format = GraphExportOptions.Format.SVG;
        o.style = style.copy();
        return o;
    }

    @Test
    public void monochromeCoversEveryLayer() {
        GraphStyle s = new GraphStyle();
        s.scheme = PaletteScheme.MONOCHROME;
        int[] series = s.resolveSeries(false, 4);
        assertEquals(4, series.length);
        for (int c : series) assertEquals(GraphColors.BLACK, c);
    }

    @Test
    public void paletteCarriesRenderingSettings() {
        GraphStyle s = new GraphStyle();
        s.grid = false;
        s.lineScale = 2f;
        s.fontScale = 1.5f;
        s.legend = LegendPosition.RIGHT;
        s.antialias = false;
        GraphPalette p = s.toPalette(false);
        assertFalse(p.showGrid);
        assertEquals(2f, p.lineScale, 1e-6);
        assertEquals(1.5f, p.fontScale, 1e-6);
        assertSame(LegendPosition.RIGHT, p.legend);
        assertFalse(p.antialias);

        s.fontScale = 99f;
        assertEquals(GraphStyle.MAX_FONT_SCALE, s.toPalette(false).fontScale, 1e-6);
    }

    // =====================================================================
    // Settings serialisation
    // =====================================================================

    @Test
    public void settingsSurviveARoundTrip() {
        GraphStyle s = new GraphStyle();
        s.scheme = PaletteScheme.STATA;
        s.background = GraphStyle.Background.CUSTOM;
        s.customBackground = 0xFFFAF0E6;
        s.grid = false;
        s.lineScale = 1.75f;
        s.fontScale = 1.2f;
        s.legend = LegendPosition.TOP;
        s.antialias = false;
        s.textTone = GraphStyle.TextTone.DARK;
        s.setSeriesColor(0, 0xFFAA0000);
        s.setSeriesColor(2, 0xFF00AA00);

        GraphStyle back = GraphStyle.parse(s.serialize());
        assertEquals(s, back);
        assertSame(PaletteScheme.STATA, back.scheme);
        assertSame(GraphStyle.Background.CUSTOM, back.background);
        assertEquals(0xFFFAF0E6, back.customBackground);
        assertFalse(back.grid);
        assertEquals(1.75f, back.lineScale, 1e-6);
        assertEquals(1.2f, back.fontScale, 1e-6);
        assertSame(LegendPosition.TOP, back.legend);
        assertFalse(back.antialias);
        assertSame(GraphStyle.TextTone.DARK, back.textTone);
        assertEquals(0xFFAA0000, back.getSeriesOverride(0));
        assertEquals(0, back.getSeriesOverride(1));
        assertEquals(0xFF00AA00, back.getSeriesOverride(2));
    }

    @Test
    public void missingOrBrokenSettingsFallBackToDefaults() {
        assertEquals(new GraphStyle(), GraphStyle.parse(null));
        assertEquals(new GraphStyle(), GraphStyle.parse(""));
        assertEquals(new GraphStyle(), GraphStyle.parse("garbage;;=;x"));

        GraphStyle s = GraphStyle.parse("scheme=nonsense;bg=what;line=abc;font=-3;bgColor=#zz;future=1;series=,#oops");
        assertSame(PaletteScheme.DEFAULT, s.scheme);
        assertSame(GraphStyle.Background.THEME, s.background);
        assertEquals(1f, s.lineScale, 1e-6);
        assertEquals(GraphStyle.MIN_FONT_SCALE, s.fontScale, 1e-6);
        assertEquals(GraphColors.WHITE, s.customBackground);
        assertFalse(s.hasSeriesOverrides());
    }

    @Test
    public void copyIsIndependent() {
        GraphStyle a = new GraphStyle();
        a.setSeriesColor(0, 0xFF010203);
        GraphStyle b = a.copy();
        b.setSeriesColor(0, 0xFF040506);
        b.grid = false;
        assertEquals(0xFF010203, a.getSeriesOverride(0));
        assertTrue(a.grid);
    }

    // =====================================================================
    // Renderer background, grid, font scale and legend
    // =====================================================================

    @Test
    public void rendererPaintsNoFillForATransparentBackground() {
        GraphStyle s = new GraphStyle();
        s.background = GraphStyle.Background.TRANSPARENT;
        RecordingSurface surface = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), surface, s.toPalette(false), 900, 600);

        assertEquals(1, surface.backgrounds.size());
        assertEquals(0, GraphColors.alpha(surface.backgrounds.get(0)));
        assertFalse("no filled rectangle may cover the canvas", surface.filledFullCanvasRect(900, 600));
    }

    @Test
    public void gridCanBeSwitchedOff() {
        GraphStyle s = new GraphStyle();
        RecordingSurface on = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), on, s.toPalette(false), 900, 600);
        assertTrue(on.dashedLines > 0);

        s.grid = false;
        RecordingSurface off = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), off, s.toPalette(false), 900, 600);
        assertEquals(0, off.dashedLines);
    }

    @Test
    public void fontScaleEnlargesText() {
        GraphStyle s = new GraphStyle();
        RecordingSurface normal = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), normal, s.toPalette(false), 900, 600);
        s.fontScale = 2f;
        RecordingSurface big = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), big, s.toPalette(false), 900, 600);
        assertEquals(normal.maxTextSize * 2f, big.maxTextSize, 0.01f);
    }

    @Test
    public void lineWidthScalesDataLines() {
        GraphStyle s = new GraphStyle();
        RecordingSurface normal = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), normal, s.toPalette(false), 900, 600);
        s.lineScale = 3f;
        RecordingSurface thick = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), thick, s.toPalette(false), 900, 600);
        assertEquals(normal.maxPolylineWidth * 3f, thick.maxPolylineWidth, 0.01f);
    }

    @Test
    public void rightLegendNarrowsThePlot() {
        GraphSpec spec = twoLayerSpec();
        GraphPalette bottom = new GraphStyle().toPalette(false);
        GraphStyle right = new GraphStyle();
        right.legend = LegendPosition.RIGHT;
        GraphRenderer.Frame fb = GraphRenderer.layout(spec, bottom, new RecordingSurface(), 900, 600);
        GraphRenderer.Frame fr = GraphRenderer.layout(spec, right.toPalette(false), new RecordingSurface(), 900, 600);
        assertTrue(fr.width < fb.width);
        assertTrue("a right legend frees the bottom band", fr.height > fb.height);
    }

    @Test
    public void hiddenLegendDrawsNoLabels() {
        GraphStyle s = new GraphStyle();
        s.legend = LegendPosition.HIDDEN;
        RecordingSurface surface = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), surface, s.toPalette(false), 900, 600);
        assertFalse(surface.texts.contains("Fitted values"));

        RecordingSurface shown = new RecordingSurface();
        GraphRenderer.render(twoLayerSpec(), shown, new GraphStyle().toPalette(false), 900, 600);
        assertTrue(shown.texts.contains("Fitted values"));
    }

    // =====================================================================
    // SVG background handling
    // =====================================================================

    @Test
    public void svgWithoutBackgroundOmitsTheRect() {
        GraphExportOptions o = new GraphExportOptions();
        o.format = GraphExportOptions.Format.SVG;
        o.style.background = GraphStyle.Background.TRANSPARENT;
        String svg = GraphExport.toSvg(twoLayerSpec(), o, false);
        assertFalse(svg.contains("id=\"background\""));
        assertTrue(svg.contains("<polyline"));
    }

    @Test
    public void svgWithBackgroundHasTheRect() {
        GraphExportOptions o = new GraphExportOptions();
        o.format = GraphExportOptions.Format.SVG;
        o.style.background = GraphStyle.Background.WHITE;
        assertTrue(GraphExport.toSvg(twoLayerSpec(), o, true)
                .contains("<rect id=\"background\" x=\"0\" y=\"0\" width=\"1280\" height=\"800\" fill=\"#FFFFFF\"/>"));

        o.style.background = GraphStyle.Background.CUSTOM;
        o.style.customBackground = 0xFF1A2B3C;
        String svg = GraphExport.toSvg(twoLayerSpec(), o, false);
        assertTrue(svg.contains("fill=\"#1A2B3C\""));
        // Light text on the dark custom colour.
        assertTrue(svg.contains(GraphColors.toHex(GraphPalette.dark().title)));
    }

    @Test
    public void svgSurfaceDirectlyHonoursAlpha() {
        SvgSurface clear = new SvgSurface(100, 50);
        clear.background(0x00FFFFFF);
        assertFalse(clear.hasBackground());
        assertFalse(clear.toSvg().contains("<rect"));

        SvgSurface half = new SvgSurface(100, 50);
        half.background(0x80FF0000);
        assertTrue(half.toSvg().contains("fill-opacity=\"0.502\""));
    }

    @Test
    public void svgDeclaresPixelSizeOverTheLayoutViewBox() {
        GraphExportOptions o = new GraphExportOptions();
        o.format = GraphExportOptions.Format.SVG;
        o.width = 2560;
        o.height = 1600;
        String svg = GraphExport.toSvg(twoLayerSpec(), o, false);
        assertTrue(svg.contains("width=\"2560\" height=\"1600\" viewBox=\"0 0 1280 800\""));
    }

    @Test
    public void svgUsesTheChosenSchemeAndOverrides() {
        GraphExportOptions o = new GraphExportOptions();
        o.format = GraphExportOptions.Format.SVG;
        o.style.scheme = PaletteScheme.OKABE_ITO;
        String svg = GraphExport.toSvg(twoLayerSpec(), o, false);
        assertTrue(svg.contains("#0072B2"));
        assertTrue(svg.contains("#E69F00"));

        o.style.setSeriesColor(1, 0xFFABCDEF);
        svg = GraphExport.toSvg(twoLayerSpec(), o, false);
        assertTrue(svg.contains("#ABCDEF"));
        assertFalse(svg.contains("#E69F00"));
    }

    @Test
    public void rasterFormatsNeedTheAppHost() throws Exception {
        GraphExport.Host saved = GraphExport.getHost();
        GraphExport.setHost(null);
        try {
            GraphExportOptions o = new GraphExportOptions();
            o.format = GraphExportOptions.Format.PNG;
            GraphExport.write(twoLayerSpec(), o, false, new ByteArrayOutputStream());
            fail("PNG without a host must fail");
        } catch (UnsupportedOperationException expected) {
            assertTrue(expected.getMessage().contains("svg"));
        } finally {
            GraphExport.setHost(saved);
        }
    }

    // =====================================================================
    // Export options
    // =====================================================================

    @Test
    public void commandOptionsAreParsed() {
        Map<String, String> opts = new HashMap<>();
        opts.put("width", "1600");
        opts.put("height", "900");
        opts.put("background", "#1A2B3C");
        opts.put("scheme", "okabeito");
        opts.put("dpi", "600");
        opts.put("linewidth", "2");
        opts.put("fontscale", "1.5");
        opts.put("legend", "right");
        GraphExportOptions o = GraphExportOptions.fromCommand("fig.png", opts::get,
                name -> name.equals("nogrid"), new GraphStyle());

        assertSame(GraphExportOptions.Format.PNG, o.format);
        assertEquals(1600, o.width);
        assertEquals(900, o.height);
        assertEquals(600, o.dpi);
        assertSame(GraphStyle.Background.CUSTOM, o.style.background);
        assertEquals(0xFF1A2B3C, o.style.customBackground);
        assertSame(PaletteScheme.OKABE_ITO, o.style.scheme);
        assertEquals(2f, o.style.lineScale, 1e-6);
        assertEquals(1.5f, o.style.fontScale, 1e-6);
        assertSame(LegendPosition.RIGHT, o.style.legend);
        assertFalse(o.style.grid);
    }

    @Test
    public void backgroundKeywordsAreParsed() {
        GraphStyle s = new GraphStyle();
        GraphExportOptions.applyBackground(s, "none");
        assertSame(GraphStyle.Background.TRANSPARENT, s.background);
        GraphExportOptions.applyBackground(s, "white");
        assertSame(GraphStyle.Background.WHITE, s.background);
        GraphExportOptions.applyBackground(s, "theme");
        assertSame(GraphStyle.Background.THEME, s.background);
        GraphExportOptions.applyBackground(s, "transparent");
        assertSame(GraphStyle.Background.TRANSPARENT, s.background);
        GraphExportOptions.applyBackground(s, "#00000000");
        assertSame(GraphStyle.Background.TRANSPARENT, s.background);
        GraphExportOptions.applyBackground(s, "black");
        assertSame(GraphStyle.Background.CUSTOM, s.background);
        assertEquals(GraphColors.BLACK, s.customBackground);
        try {
            GraphExportOptions.applyBackground(s, "plaid");
            fail();
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void oneSideKeepsTheAspectRatio() {
        Map<String, String> opts = new HashMap<>();
        opts.put("width", "1600");
        GraphExportOptions o = GraphExportOptions.fromCommand("a.svg", opts::get, n -> false, null);
        assertEquals(1000, o.height);
    }

    @Test
    public void badCommandOptionsAreRejected() {
        String[][] cases = {
                {"fig.gif", "", ""},
                {"fig.png", "scheme", "rainbow"},
                {"fig.png", "width", "50"},
                {"fig.png", "width", "wide"},
                {"fig.pdf", "background", "none"},
                {"fig.png", "legend", "middle"},
                {"fig.png", "dpi", "5"},
        };
        for (String[] c : cases) {
            Map<String, String> opts = new HashMap<>();
            if (!c[1].isEmpty()) opts.put(c[1], c[2]);
            try {
                GraphExportOptions.fromCommand(c[0], opts::get, n -> false, null);
                fail("accepted " + String.join(" ", c));
            } catch (IllegalArgumentException expected) {
                assertFalse(expected.getMessage().isEmpty());
            }
        }
    }

    @Test
    public void hugePngIsRefusedBeforeAllocating() {
        Map<String, String> opts = new HashMap<>();
        opts.put("width", "8000");
        opts.put("height", "8000");
        try {
            GraphExportOptions.fromCommand("big.png", opts::get, n -> false, null);
            fail();
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("too large"));
        }
        // The same size as a vector is fine: nothing is rasterised.
        GraphExportOptions.fromCommand("big.svg", opts::get, n -> false, null);
    }

    @Test
    public void autoScaleKeepsTheReferenceLayout() {
        GraphExportOptions o = new GraphExportOptions();
        o.width = 1280;
        o.height = 800;
        assertEquals(1f, o.effectiveScale(), 1e-4);
        o.width = 3840;
        o.height = 2400;
        assertEquals(3f, o.effectiveScale(), 1e-4);
        assertEquals(1280f, o.logicalWidth(), 0.01f);
        o.scale = 1f;
        assertEquals(3840f, o.logicalWidth(), 0.01f);
    }

    @Test
    public void pdfPageSizeFollowsDpi() {
        GraphExportOptions o = new GraphExportOptions();
        o.width = 3000;
        o.height = 1500;
        o.dpi = 300;
        assertEquals(720, o.pdfPageWidth());
        assertEquals(360, o.pdfPageHeight());
    }

    @Test
    public void pdfFallsBackToWhiteInsteadOfTransparent() {
        GraphExportOptions o = new GraphExportOptions();
        o.style.background = GraphStyle.Background.TRANSPARENT;
        o.format = GraphExportOptions.Format.PDF;
        assertSame(GraphStyle.Background.WHITE, o.effectiveStyle().background);
        o.format = GraphExportOptions.Format.PNG;
        assertSame(GraphStyle.Background.TRANSPARENT, o.effectiveStyle().background);
    }

    @Test
    public void fileNamesFollowTheFormat() {
        GraphExportOptions o = new GraphExportOptions();
        o.format = GraphExportOptions.Format.PDF;
        assertEquals("figure.pdf", o.fileName("figure.png"));
        assertEquals("graph.pdf", o.fileName(""));
        assertEquals("price_vs_weight", GraphExportOptions.baseNameFor("price vs weight"));
        assertEquals("ціна_та_вага", GraphExportOptions.baseNameFor("ціна та вага"));
        assertEquals("graph", GraphExportOptions.baseNameFor("  /// "));
    }

    // =====================================================================
    // PNG metadata
    // =====================================================================

    @Test
    public void dpiChunkIsInsertedWithAValidCrc() throws Exception {
        byte[] png = minimalPng(PngMetadata.COLOR_TYPE_RGBA);
        assertEquals(-1, PngMetadata.dpi(png));

        byte[] withDpi = PngMetadata.withDpi(png, 300);
        assertEquals(300, PngMetadata.dpi(withDpi));
        assertEquals(PngMetadata.COLOR_TYPE_RGBA, PngMetadata.colorType(withDpi));
        assertEquals(3, PngMetadata.width(withDpi));
        assertEquals(2, PngMetadata.height(withDpi));
        assertEquals(png.length + 21, withDpi.length);
        assertChunkCrcsValid(withDpi);

        // Applying again replaces rather than duplicates.
        byte[] again = PngMetadata.withDpi(withDpi, 600);
        assertEquals(600, PngMetadata.dpi(again));
        assertEquals(withDpi.length, again.length);
        assertChunkCrcsValid(again);
    }

    @Test
    public void nonPngIsLeftAlone() {
        byte[] junk = "not a png at all, really not".getBytes(StandardCharsets.US_ASCII);
        assertSame(junk, PngMetadata.withDpi(junk, 300));
        assertEquals(-1, PngMetadata.colorType(junk));
    }

    // =====================================================================
    // Legacy single-plot graphs
    // =====================================================================

    @Test
    public void histogramBinsEveryObservation() {
        double[] data = {1, 2, 2, 3, 3, 3, 4, 4, 5, Double.NaN};
        GraphSpec spec = LegacyGraphs.histogram("x", data);
        GraphLayer bars = spec.getLayers().get(0);
        assertSame(GraphLayer.Kind.BAR, bars.getKind());
        double total = 0;
        for (double c : bars.getYData()) total += c;
        assertEquals(9, total, 0);
        assertEquals(LegacyGraphs.HISTOGRAM_BINS, bars.getXData().length);
        assertEquals(1.0, spec.getMinX(), 1e-9);
        assertEquals(5.0, spec.getMaxX(), 1e-9);
    }

    @Test
    public void boxPlotHasFiveNumbersAndOutliers() {
        double[] data = {1, 2, 3, 4, 5, 6, 7, 8, 9, 100};
        GraphSpec spec = LegacyGraphs.box("x", data);
        GraphLayer box = spec.getLayers().get(0);
        assertSame(GraphLayer.Kind.BOX, box.getKind());
        double[] st = box.getBoxStats();
        assertEquals(5, st.length);
        assertTrue(st[0] <= st[1] && st[1] <= st[2] && st[2] <= st[3] && st[3] <= st[4]);
        assertEquals(1, box.getYData().length);
        assertEquals(100, box.getYData()[0], 0);
        assertFalse(spec.isShowXTickLabels());

        RecordingSurface s = new RecordingSurface();
        GraphRenderer.render(spec, s, new GraphStyle().toPalette(false), 600, 600);
        assertTrue("the outlier is drawn", s.circles > 0);
    }

    @Test
    public void scatterGetsAFitLayer() {
        GraphSpec spec = LegacyGraphs.scatter("y", "x", new double[]{1, 2, 3}, new double[]{2, 4, 6},
                true, 2, 0);
        assertEquals(2, spec.getLayers().size());
        assertSame(GraphLayer.Kind.LFIT, spec.getLayers().get(1).getKind());
        assertEquals(6, spec.getLayers().get(1).getFitY()[1], 1e-9);
    }

    @Test
    public void boxIsNotATwowayPlotType() {
        assertNull(GraphLayer.Kind.parse("box"));
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    // =====================================================================
    // Painter graphs (graph bar/pie/matrix, coefplot, marginsplot)
    // =====================================================================

    private static GraphSpec barSpec() {
        return new GraphSpec().setTitle("bars").setPainter(new com.ccs.statisticstudio.graph.ChartPainters.Bar(
                new String[]{"Domestic", "Foreign"}, new String[]{"mean of price", "mean of mpg"},
                new double[][]{{6000, 6400}, {20, 25}}, false, "mean"));
    }

    @Test
    public void painterGraphsFollowGridFontAndLegendSettings() {
        GraphStyle s = new GraphStyle();
        RecordingSurface normal = new RecordingSurface();
        GraphRenderer.render(barSpec(), normal, s.toPalette(false), 900, 600);
        assertTrue(normal.dashedLines > 0);
        assertTrue(normal.texts.contains("mean of price"));

        s.grid = false;
        s.fontScale = 2f;
        s.legend = LegendPosition.HIDDEN;
        RecordingSurface styled = new RecordingSurface();
        GraphRenderer.render(barSpec(), styled, s.toPalette(false), 900, 600);
        assertEquals(0, styled.dashedLines);
        assertTrue(styled.maxTextSize > normal.maxTextSize * 1.5f);
        assertFalse(styled.texts.contains("mean of price"));

        s.legend = LegendPosition.RIGHT;
        RecordingSurface right = new RecordingSurface();
        GraphRenderer.render(barSpec(), right, s.toPalette(false), 900, 600);
        assertTrue(right.texts.contains("mean of price"));
    }

    @Test
    public void painterGraphsUseSchemeAndOverrides() {
        GraphStyle s = new GraphStyle();
        s.scheme = PaletteScheme.OKABE_ITO;
        s.setSeriesColor(1, 0xFF123456);
        String svg = renderSvg(barSpec(), s.toFilePalette(false));
        assertTrue(svg.contains("#0072B2"));
        assertTrue(svg.contains("#123456"));
    }

    private static String renderSvg(GraphSpec spec, GraphPalette p) {
        SvgSurface surface = new SvgSurface(900, 600);
        GraphRenderer.render(spec, surface, p, 900, 600);
        return surface.toSvg();
    }

    private static GraphSpec twoLayerSpec() {
        GraphLayer points = new GraphLayer(GraphLayer.Kind.SCATTER, "y", "x");
        points.setData(new double[]{1, 2, 3, 4}, new double[]{2, 3, 5, 4});
        GraphLayer fit = new GraphLayer(GraphLayer.Kind.LFIT, "y", "x");
        fit.setFit(new double[]{1, 4}, new double[]{2, 5});
        return new GraphSpec().setTitle("t").setXTitle("x").setYTitle("y").addLayer(points).addLayer(fit);
    }

    /** A 3x2 PNG with an empty image body; enough structure for chunk editing. */
    private static byte[] minimalPng(int colorType) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        byte[] ihdr = {0, 0, 0, 3, 0, 0, 0, 2, 8, (byte) colorType, 0, 0, 0};
        chunk(out, "IHDR", ihdr);
        chunk(out, "IDAT", new byte[]{0x78, (byte) 0x9C, 0x03, 0x00, 0x00, 0x00, 0x00, 0x01});
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws Exception {
        out.write(new byte[]{(byte) (data.length >>> 24), (byte) (data.length >>> 16),
                (byte) (data.length >>> 8), (byte) data.length});
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        out.write(t);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        long v = crc.getValue();
        out.write(new byte[]{(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v});
    }

    private static void assertChunkCrcsValid(byte[] png) {
        int pos = 8;
        while (pos < png.length) {
            int len = ((png[pos] & 0xFF) << 24) | ((png[pos + 1] & 0xFF) << 16)
                    | ((png[pos + 2] & 0xFF) << 8) | (png[pos + 3] & 0xFF);
            CRC32 crc = new CRC32();
            crc.update(png, pos + 4, 4 + len);
            int at = pos + 8 + len;
            long stored = ((long) (png[at] & 0xFF) << 24) | ((png[at + 1] & 0xFF) << 16)
                    | ((png[at + 2] & 0xFF) << 8) | (png[at + 3] & 0xFF);
            assertEquals("CRC of chunk at " + pos, crc.getValue(), stored);
            pos += 12 + len;
        }
    }

    /** Records what the renderer draws, for assertions on background, grid and text. */
    private static final class RecordingSurface implements GraphSurface {
        final List<Integer> backgrounds = new ArrayList<>();
        final List<float[]> filledRects = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        int dashedLines;
        int circles;
        float maxTextSize;
        float maxPolylineWidth;

        @Override
        public void background(int color) {
            backgrounds.add(color);
        }

        @Override
        public void line(float x1, float y1, float x2, float y2, int color, float width, boolean dashed) {
            if (dashed) dashedLines++;
        }

        @Override
        public void polyline(float[] xs, float[] ys, int color, float width) {
            maxPolylineWidth = Math.max(maxPolylineWidth, width);
        }

        @Override
        public void polygon(float[] xs, float[] ys, int color, float alpha) {
        }

        @Override
        public void circle(float cx, float cy, float radius, int color, boolean filled) {
            circles++;
        }

        @Override
        public void rect(float left, float top, float right, float bottom, int fillColor,
                         int strokeColor, float strokeWidth) {
            if (fillColor != 0) filledRects.add(new float[]{left, top, right, bottom});
        }

        @Override
        public void text(String value, float x, float y, int color, float size, Align align,
                         boolean bold, float rotationDegrees) {
            texts.add(value);
            maxTextSize = Math.max(maxTextSize, size);
        }

        @Override
        public float measureText(String value, float size) {
            return value == null ? 0 : value.length() * size * 0.5f;
        }

        boolean filledFullCanvasRect(float w, float h) {
            for (float[] r : filledRects) {
                if (r[0] <= 0 && r[1] <= 0 && r[2] >= w && r[3] >= h) return true;
            }
            return false;
        }
    }
}
