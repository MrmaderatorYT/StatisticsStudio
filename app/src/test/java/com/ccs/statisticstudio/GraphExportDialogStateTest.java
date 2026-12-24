package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.LegendPosition;
import com.ccs.statisticstudio.graph.PaletteScheme;

import org.junit.Test;

/** The pure state behind the export dialog: size fields, action gating, preview, restore. */
public class GraphExportDialogStateTest {

    @Test
    public void sizeFieldsOutsideTheRangeAreRejected() {
        assertEquals(1920, GraphExportOptions.parseSideField("1920"));
        assertEquals(192, GraphExportOptions.parseSideField(" 192 "));
        assertEquals(-1, GraphExportOptions.parseSideField("19"));
        assertEquals(-1, GraphExportOptions.parseSideField(""));
        assertEquals(-1, GraphExportOptions.parseSideField("12a"));
        assertEquals(-1, GraphExportOptions.parseSideField("8001"));
        assertEquals(-1, GraphExportOptions.parseSideField(null));
    }

    @Test
    public void anyDpiInTheRangeCanBeTyped() {
        for (int dpi : new int[]{36, 300, 500, 1024, 2400}) {
            assertEquals(dpi, GraphExportOptions.parseDpiField(String.valueOf(dpi)));
        }
        assertEquals(-1, GraphExportOptions.parseDpiField("35"));
        assertEquals(-1, GraphExportOptions.parseDpiField("2401"));
        assertEquals(-1, GraphExportOptions.parseDpiField(""));
        assertEquals(-1, GraphExportOptions.parseDpiField("300.5"));
        assertEquals(-1, GraphExportOptions.parseDpiField(null));
    }

    /** A new DPI keeps the printed size, and going back gives the original pixels. */
    @Test
    public void newDpiKeepsThePrintedSize() {
        assertEquals(3200, GraphExportOptions.sideAtDpi(1920, 300, 500));
        assertEquals(2000, GraphExportOptions.sideAtDpi(1200, 300, 500));
        assertEquals(6554, GraphExportOptions.sideAtDpi(1920, 300, 1024));
        assertEquals(1920, GraphExportOptions.sideAtDpi(1920, 300, 300));
        // Out of range is reported to the caller rather than silently clamped.
        assertEquals(15360, GraphExportOptions.sideAtDpi(1920, 300, 2400));
        assertFalse(GraphExportOptions.isValidSide(15360));
        assertTrue(GraphExportOptions.isValidSide(8000));
    }

    @Test
    public void typedDpiSurvivesSaveAndRestore() {
        GraphExportOptions o = new GraphExportOptions();
        o.dpi = 1024;
        assertEquals(1024, GraphExportOptions.parse(o.serialize(), null).dpi);
    }

    /**
     * Width field 1920 -> 192 -> 19: the options keep 192 (last valid) while the field shows
     * 19. A later preview or layout pass must not re-enable the actions for that stale size.
     */
    @Test
    public void invalidFieldsKeepActionsDisabledWhateverTheStoredSize() {
        GraphExportOptions o = new GraphExportOptions();
        o.width = 192;
        o.height = 1200;
        assertTrue(o.hasValidSize());
        assertFalse(o.canExport(false));
        assertTrue(o.canExport(true));

        o.width = 8000;
        o.height = 8000;
        assertFalse("too large for memory", o.canExport(true));
    }

    /** The preview is laid out on the file's logical canvas, even where scale() would clamp. */
    @Test
    public void previewUsesTheFilesLogicalCanvas() {
        GraphExportOptions o = new GraphExportOptions();
        o.width = 8000;
        o.height = 5000;
        o.scale = 1f;
        assertEquals(8000f, o.logicalWidth(), 1e-3f);
        float px = o.pixelScaleFor(320);
        assertEquals(0.04f, px, 1e-6f);
        // Laid out at logicalWidth and scaled by px, the preview fills exactly its 320 px.
        assertEquals(320f, o.logicalWidth() * px, 1e-3f);

        o.scale = 0f;
        o.width = 1920;
        o.height = 1200;
        assertEquals(320f, o.logicalWidth() * o.pixelScaleFor(320), 1e-3f);
        // At the file's own width it is exactly the export scale.
        assertEquals(o.effectiveScale(), o.pixelScaleFor(o.width), 1e-5f);
    }

    @Test
    public void optionsSurviveSaveAndRestore() {
        GraphExportOptions o = new GraphExportOptions();
        o.format = GraphExportOptions.Format.SVG;
        o.width = 2560;
        o.height = 1440;
        o.scale = 1.5f;
        o.dpi = 600;
        o.style.scheme = PaletteScheme.OKABE_ITO;
        o.style.background = GraphStyle.Background.CUSTOM;
        o.style.customBackground = 0xFF1A2B3C;
        o.style.legend = LegendPosition.RIGHT;
        o.style.grid = false;
        o.style.setSeriesColor(2, 0xFF123456);

        GraphExportOptions back = GraphExportOptions.parse(o.serialize(), null);
        assertSame(GraphExportOptions.Format.SVG, back.format);
        assertEquals(2560, back.width);
        assertEquals(1440, back.height);
        assertEquals(1.5f, back.scale, 1e-6f);
        assertEquals(600, back.dpi);
        assertEquals(o.style, back.style);
        assertEquals(0xFF123456, back.style.getSeriesOverride(2));
    }

    @Test
    public void malformedStateFallsBackPerField() {
        GraphExportOptions fallback = new GraphExportOptions();
        fallback.width = 1280;
        GraphExportOptions back = GraphExportOptions.parse("format=GIF|w=abc|h=900|dpi=150", fallback);
        assertSame(fallback.format, back.format);
        assertEquals(1280, back.width);
        assertEquals(900, back.height);
        assertEquals(150, back.dpi);
    }
}
