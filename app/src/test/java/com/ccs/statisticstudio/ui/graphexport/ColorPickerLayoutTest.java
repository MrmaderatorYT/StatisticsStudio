package com.ccs.statisticstudio.ui.graphexport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The colour picker's swatch grid must fit a full row inside the dialog on small phones. */
public class ColorPickerLayoutTest {

    /** Width the grid takes: columns x (cell + both margins). */
    private static int gridWidthDp(int screenWidthDp) {
        return ColorPickerDialog.GRID_COLUMNS
                * (ColorPickerDialog.swatchCellDp(screenWidthDp) + 2 * ColorPickerDialog.CELL_MARGIN_DP);
    }

    /** Room inside the dialog: window (24dp inset per side) minus the content padding. */
    private static int availableDp(int screenWidthDp) {
        int window = Math.min(560, screenWidthDp - 48);
        return window - 2 * ColorPickerDialog.CONTENT_PADDING_DP;
    }

    @Test
    public void gridFitsOnA360dpPhone() {
        assertTrue(gridWidthDp(360) + " > " + availableDp(360), gridWidthDp(360) <= availableDp(360));
    }

    @Test
    public void gridFitsOnCommonWidths() {
        for (int w : new int[]{320, 360, 384, 393, 411, 600, 800, 1280}) {
            assertTrue("width " + w, gridWidthDp(w) <= availableDp(w));
        }
    }

    @Test
    public void swatchesKeepFullSizeWhereThereIsRoom() {
        assertEquals(32, ColorPickerDialog.swatchCellDp(411));
        assertEquals(32, ColorPickerDialog.swatchCellDp(800));
    }
}
