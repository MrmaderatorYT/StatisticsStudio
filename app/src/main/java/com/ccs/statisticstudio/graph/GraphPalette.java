package com.ccs.statisticstudio.graph;

/**
 * Colours and drawing parameters a graph is rendered with, supplied by the caller so the
 * chart follows whichever of the app's themes is active (and the user's rendering
 * settings) instead of hard-coding its own look.
 *
 * <p>Build one from a {@link GraphStyle} via {@link GraphStyle#toPalette(boolean)}; the
 * two static factories remain for callers that only need the plain theme colours.
 */
public class GraphPalette {

    /** Fill of the whole canvas; an alpha of 0 leaves the canvas transparent. */
    public int background;
    public int axis;
    public int grid;
    public int text;
    public int title;
    /** Series colours, cycled through as layers are added. */
    public int[] series;
    /**
     * Per-series colours that win over {@link #series} for the layer with that colour
     * index; 0 entries (and indices past the end) fall back to the cycle. Never wrapped,
     * so an override applies to its own layer only. Never null.
     */
    public int[] seriesOverrides = new int[0];
    /** Fill colour of a confidence band, drawn semi-transparent under its fit line. */
    public int band;

    /** Whether the dashed reference grid is drawn. */
    public boolean showGrid = true;
    /** Multiplier for data line widths (lines, fits, bar outlines, legend swatches). */
    public float lineScale = 1f;
    /** Multiplier for every text size, and the margins that make room for the text. */
    public float fontScale = 1f;
    /** Where the legend sits, when the graph has one. */
    public LegendPosition legend = LegendPosition.BOTTOM;
    /** Anti-aliased drawing on raster surfaces; vector surfaces ignore it. */
    public boolean antialias = true;

    public GraphPalette(int background, int axis, int grid, int text, int title, int[] series, int band) {
        this.background = background;
        this.axis = axis;
        this.grid = grid;
        this.text = text;
        this.title = title;
        this.series = series;
        this.band = band;
    }

    public int seriesColor(int index) {
        int i = Math.abs(index);
        if (seriesOverrides != null && i < seriesOverrides.length && seriesOverrides[i] != 0) {
            return seriesOverrides[i];
        }
        if (series == null || series.length == 0) return axis;
        return series[i % series.length];
    }

    /**
     * Colour of group {@code index} on a chart that colours by category. The same as
     * {@link #seriesColor} until the scheme runs out; after that the cycle repeats in a
     * lighter or darker shade, so the seventh group does not look like the first.
     */
    public int groupColor(int index) {
        int i = Math.abs(index);
        int c = seriesColor(i);
        boolean overridden = seriesOverrides != null && i < seriesOverrides.length && seriesOverrides[i] != 0;
        if (series == null || series.length < 2 || i < series.length || overridden) return c;
        float t = Math.min(0.7f, 0.42f * (i / series.length));
        return GraphColors.blend(c, neutral(), t);
    }

    /** The surface colour marks sit on: the background, or white when it is see-through. */
    public int neutral() {
        return isTransparent() ? GraphColors.WHITE : GraphColors.opaque(background);
    }

    /** An independent copy, for a painter that draws part of a chart with other settings. */
    public GraphPalette copy() {
        GraphPalette c = new GraphPalette(background, axis, grid, text, title,
                series == null ? null : series.clone(), band);
        c.seriesOverrides = seriesOverrides == null ? new int[0] : seriesOverrides.clone();
        c.showGrid = showGrid;
        c.lineScale = lineScale;
        c.fontScale = fontScale;
        c.legend = legend;
        c.antialias = antialias;
        return c;
    }

    /** True when the background paints nothing, leaving the canvas see-through. */
    public boolean isTransparent() {
        return GraphColors.isTransparent(background);
    }

    /** Palette for dark surfaces, matching the Dark M3 and AMOLED themes. */
    public static GraphPalette dark() {
        return new GraphPalette(
                0xFF0C0E13, 0xFF8C9199, 0xFF272A2F, 0xFFC4C6D0, 0xFFE2E2E9,
                PaletteScheme.DEFAULT.colors(true),
                0xFF7FCFFF);
    }

    /** Palette for light surfaces, matching the Light M3 and Classic Desktop themes. */
    public static GraphPalette light() {
        return new GraphPalette(
                0xFFFFFFFF, 0xFF718096, 0xFFE2E8F0, 0xFF4A5568, 0xFF1A202C,
                PaletteScheme.DEFAULT.colors(false),
                0xFF0B57D0);
    }
}
