package com.ccs.statisticstudio.graph;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * A complete {@code twoway} graph: an ordered stack of {@link GraphLayer}s plus the
 * titles and axis ranges they share.
 *
 * <p>The axis ranges are deliberately computed once, over every point of every layer
 * (fitted curves and confidence bands included), so that no layer can be clipped by
 * another layer's extent.
 */
public class GraphSpec implements Serializable {

    private final List<GraphLayer> layers = new ArrayList<>();

    private String title = "";
    private String subtitle = "";
    private String xTitle = "";
    private String yTitle = "";
    private String note = "";
    private boolean showLegend = true;
    private boolean showXTickLabels = true;

    private double minX = Double.NaN;
    private double maxX = Double.NaN;
    private double minY = Double.NaN;
    private double maxY = Double.NaN;
    private boolean rangesComputed;

    /** Optional custom painter for non-twoway charts (bar, pie, matrix, coefplot). */
    private GraphPainter painter;

    public GraphPainter getPainter() { return painter; }

    public GraphSpec setPainter(GraphPainter painter) {
        this.painter = painter;
        return this;
    }

    public GraphSpec addLayer(GraphLayer layer) {
        if (layer != null && !layer.isEmpty()) {
            layer.setColorIndex(layers.size());
            layers.add(layer);
            rangesComputed = false;
        }
        return this;
    }

    public List<GraphLayer> getLayers() {
        return layers;
    }

    public boolean isEmpty() {
        return layers.isEmpty() && painter == null;
    }

    public String getTitle() { return title; }

    public GraphSpec setTitle(String title) {
        this.title = (title != null) ? title : "";
        return this;
    }

    public String getSubtitle() { return subtitle; }

    public GraphSpec setSubtitle(String subtitle) {
        this.subtitle = (subtitle != null) ? subtitle : "";
        return this;
    }

    public String getXTitle() { return xTitle; }

    public GraphSpec setXTitle(String xTitle) {
        this.xTitle = (xTitle != null) ? xTitle : "";
        return this;
    }

    public String getYTitle() { return yTitle; }

    public GraphSpec setYTitle(String yTitle) {
        this.yTitle = (yTitle != null) ? yTitle : "";
        return this;
    }

    public String getNote() { return note; }

    public GraphSpec setNote(String note) {
        this.note = (note != null) ? note : "";
        return this;
    }

    public boolean isShowLegend() {
        return showLegend && layers.size() > 1;
    }

    /** The {@code nolegend} switch alone, for painters whose series are not layers. */
    public boolean isLegendRequested() {
        return showLegend;
    }

    public GraphSpec setShowLegend(boolean showLegend) {
        this.showLegend = showLegend;
        return this;
    }

    /** False for plots whose x axis carries no scale, such as a single box plot. */
    public boolean isShowXTickLabels() {
        return showXTickLabels;
    }

    public GraphSpec setShowXTickLabels(boolean show) {
        this.showXTickLabels = show;
        return this;
    }

    /** Overrides the automatic ranges, for {@code xscale()} / {@code yscale()} style options. */
    public GraphSpec setRanges(double minX, double maxX, double minY, double maxY) {
        this.minX = minX;
        this.maxX = maxX;
        this.minY = minY;
        this.maxY = maxY;
        this.rangesComputed = true;
        return this;
    }

    public double getMinX() { ensureRanges(); return minX; }
    public double getMaxX() { ensureRanges(); return maxX; }
    public double getMinY() { ensureRanges(); return minY; }
    public double getMaxY() { ensureRanges(); return maxY; }

    /**
     * Computes the union of every layer's extent and pads it by 5% so markers on the
     * boundary are not clipped by the plot frame.
     */
    private void ensureRanges() {
        if (rangesComputed) return;
        rangesComputed = true;

        double loX = Double.MAX_VALUE;
        double hiX = -Double.MAX_VALUE;
        double loY = Double.MAX_VALUE;
        double hiY = -Double.MAX_VALUE;

        for (GraphLayer layer : layers) {
            double[][] xSets = {layer.getXData(), layer.getFitX()};
            double[][] ySets = {layer.getYData(), layer.getFitY(), layer.getCiLow(), layer.getCiHigh()};

            for (double[] xs : xSets) {
                for (double v : xs) {
                    if (Double.isNaN(v) || Double.isInfinite(v)) continue;
                    loX = Math.min(loX, v);
                    hiX = Math.max(hiX, v);
                }
            }
            if (layer.getBoxStats().length > 0) {
                loX = Math.min(loX, layer.getBoxCenter());
                hiX = Math.max(hiX, layer.getBoxCenter());
                for (double v : layer.getBoxStats()) {
                    if (Double.isNaN(v) || Double.isInfinite(v)) continue;
                    loY = Math.min(loY, v);
                    hiY = Math.max(hiY, v);
                }
            }
            for (double[] ys : ySets) {
                for (double v : ys) {
                    if (Double.isNaN(v) || Double.isInfinite(v)) continue;
                    loY = Math.min(loY, v);
                    hiY = Math.max(hiY, v);
                }
            }
        }

        if (loX > hiX) {
            loX = 0;
            hiX = 1;
        }
        if (loY > hiY) {
            loY = 0;
            hiY = 1;
        }
        if (loX == hiX) {
            loX -= 1;
            hiX += 1;
        }
        if (loY == hiY) {
            loY -= 1;
            hiY += 1;
        }

        double padX = (hiX - loX) * 0.05;
        double padY = (hiY - loY) * 0.05;

        minX = loX - padX;
        maxX = hiX + padX;
        minY = loY - padY;
        maxY = hiY + padY;
    }
}
