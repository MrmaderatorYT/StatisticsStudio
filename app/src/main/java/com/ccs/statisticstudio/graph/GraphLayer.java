package com.ccs.statisticstudio.graph;

import java.io.Serializable;

/**
 * One plot layer of a {@code twoway} graph.
 *
 * <p>A layer owns its own data and its own style, but not its own axes: the enclosing
 * {@link GraphSpec} computes one pair of axis ranges spanning every layer, which is what
 * makes overlaid plots line up instead of each one rescaling to itself.
 */
public class GraphLayer implements Serializable {

    /** The kinds of layer {@code twoway} accepts in this build. */
    public enum Kind {
        /** Marker cloud. */
        SCATTER("scatter"),
        /** Points joined in dataset order. */
        LINE("line"),
        /** Markers plus a joining line. */
        CONNECTED("connected"),
        /** Fitted straight line from a linear regression of y on x. */
        LFIT("lfit"),
        /** Fitted straight line with a 95% confidence band for the mean prediction. */
        LFITCI("lfitci"),
        /** Fitted quadratic curve from a regression of y on x and x squared. */
        QFIT("qfit"),
        /** Fitted quadratic curve with a 95% confidence band. */
        QFITCI("qfitci"),
        /** Line with the area beneath it filled. */
        AREA("area"),
        /** Vertical bars from the axis to each y value. */
        BAR("bar"),
        /**
         * Box-and-whisker summary of one variable. Built by {@link LegacyGraphs} for the
         * {@code graph box} command; not a {@code twoway} plot type.
         */
        BOX("box");

        private final String token;

        Kind(String token) {
            this.token = token;
        }

        public String getToken() {
            return token;
        }

        public static Kind parse(String s) {
            if (s == null) return null;
            String t = s.trim().toLowerCase(java.util.Locale.US);
            for (Kind k : values()) {
                if (k == BOX) continue;
                if (k.token.equals(t)) return k;
            }
            // Common abbreviations accepted by Stata.
            if (t.equals("sc") || t.equals("scat")) return SCATTER;
            if (t.equals("conn")) return CONNECTED;
            return null;
        }

        /** True when the layer draws a fitted curve rather than raw data. */
        public boolean isFit() {
            return this == LFIT || this == LFITCI || this == QFIT || this == QFITCI;
        }

        /** True when the layer also draws a confidence band. */
        public boolean hasConfidenceBand() {
            return this == LFITCI || this == QFITCI;
        }
    }

    private final Kind kind;
    private final String yVar;
    private final String xVar;

    /** Raw observations, already filtered to complete cases. */
    private double[] xData = new double[0];
    private double[] yData = new double[0];

    /** Fitted curve, sampled across the x range; empty for non-fit layers. */
    private double[] fitX = new double[0];
    private double[] fitY = new double[0];
    private double[] ciLow = new double[0];
    private double[] ciHigh = new double[0];

    /** Index into the palette; layers added later cycle through the colours. */
    private int colorIndex;
    private float markerSize = 5f;
    private float lineWidth = 2.5f;
    private String legendLabel = "";

    /** Bar width in data units; NaN lets the renderer pick one from the bar count. */
    private double barWidth = Double.NaN;
    /** Opacity of bar fills, 0..1; below 1 the bar also gets a solid outline. */
    private float fillAlpha = 1f;
    /** Prints each bar's value above it, as a histogram's frequency. */
    private boolean valueLabels;

    /** One category of an {@code over()} graph; see {@link GraphPalette#groupColor}. */
    private boolean grouped;

    /** Lower whisker, Q1, median, Q3, upper whisker; empty unless {@link Kind#BOX}. */
    private double[] boxStats = new double[0];
    /** Horizontal position of the box, in data units. */
    private double boxCenter = 0.5;

    public GraphLayer(Kind kind, String yVar, String xVar) {
        this.kind = kind;
        this.yVar = yVar;
        this.xVar = xVar;
        this.legendLabel = defaultLegendLabel();
    }

    private String defaultLegendLabel() {
        switch (kind) {
            case LFIT:
            case LFITCI:
                return GraphText.of("Fitted values");
            case QFIT:
            case QFITCI:
                return GraphText.of("Quadratic fit");
            default:
                return yVar != null ? yVar : "";
        }
    }

    public Kind getKind() { return kind; }
    public String getYVar() { return yVar; }
    public String getXVar() { return xVar; }

    public double[] getXData() { return xData; }
    public double[] getYData() { return yData; }

    public void setData(double[] x, double[] y) {
        this.xData = x;
        this.yData = y;
    }

    public double[] getFitX() { return fitX; }
    public double[] getFitY() { return fitY; }
    public double[] getCiLow() { return ciLow; }
    public double[] getCiHigh() { return ciHigh; }

    public void setFit(double[] fitX, double[] fitY) {
        this.fitX = fitX;
        this.fitY = fitY;
    }

    public void setConfidenceBand(double[] low, double[] high) {
        this.ciLow = low;
        this.ciHigh = high;
    }

    public int getColorIndex() { return colorIndex; }

    public void setColorIndex(int colorIndex) { this.colorIndex = colorIndex; }

    public float getMarkerSize() { return markerSize; }

    public void setMarkerSize(float markerSize) { this.markerSize = markerSize; }

    public float getLineWidth() { return lineWidth; }

    public void setLineWidth(float lineWidth) { this.lineWidth = lineWidth; }

    public String getLegendLabel() { return legendLabel; }

    public void setLegendLabel(String legendLabel) {
        this.legendLabel = (legendLabel != null) ? legendLabel : "";
    }

    public double getBarWidth() { return barWidth; }

    public void setBarWidth(double barWidth) { this.barWidth = barWidth; }

    public float getFillAlpha() { return fillAlpha; }

    public void setFillAlpha(float fillAlpha) { this.fillAlpha = Math.max(0f, Math.min(1f, fillAlpha)); }

    public boolean isValueLabels() { return valueLabels; }

    public void setValueLabels(boolean valueLabels) { this.valueLabels = valueLabels; }

    public boolean isGrouped() { return grouped; }

    public void setGrouped(boolean grouped) { this.grouped = grouped; }

    public double[] getBoxStats() { return boxStats; }

    public double getBoxCenter() { return boxCenter; }

    /**
     * Sets the five-number summary of a box layer.
     *
     * @param stats lower whisker, first quartile, median, third quartile, upper whisker
     */
    public void setBox(double center, double[] stats) {
        this.boxCenter = center;
        this.boxStats = (stats != null) ? stats : new double[0];
    }

    /** True when the layer contributes nothing to draw. */
    public boolean isEmpty() {
        return xData.length == 0 && fitX.length == 0 && boxStats.length == 0;
    }
}
