package com.ccs.statisticstudio.graph;

/**
 * Colours a graph is drawn with, supplied by the caller so the chart follows whichever
 * of the app's five themes is active instead of hard-coding its own palette.
 */
public class GraphPalette {

    public int background;
    public int axis;
    public int grid;
    public int text;
    public int title;
    /** Series colours, cycled through as layers are added. */
    public int[] series;
    /** Fill colour of a confidence band, drawn semi-transparent under its fit line. */
    public int band;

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
        if (series == null || series.length == 0) return axis;
        return series[Math.abs(index) % series.length];
    }

    /** Palette for dark surfaces, matching the Dark M3 and AMOLED themes. */
    public static GraphPalette dark() {
        return new GraphPalette(
                0xFF0C0E13, 0xFF8C9199, 0xFF272A2F, 0xFFC4C6D0, 0xFFE2E2E9,
                new int[]{0xFF7FCFFF, 0xFFF2B8B5, 0xFF6DD58C, 0xFFF8D067, 0xFFC5A3FF, 0xFFFFB77C},
                0xFF7FCFFF);
    }

    /** Palette for light surfaces, matching the Light M3 and Classic Desktop themes. */
    public static GraphPalette light() {
        return new GraphPalette(
                0xFFFFFFFF, 0xFF718096, 0xFFE2E8F0, 0xFF4A5568, 0xFF1A202C,
                new int[]{0xFF0B57D0, 0xFFE53E3E, 0xFF146C2E, 0xFFB26B00, 0xFF6B3FA0, 0xFFC2410C},
                0xFF0B57D0);
    }
}
