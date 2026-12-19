package com.ccs.statisticstudio.graph;

import java.io.Serializable;

/**
 * Custom drawing for graphs that are not a two-axis overlay of {@link GraphLayer}s
 * (bar, pie, scatter-matrix and coefficient charts). When a {@link GraphSpec} carries a
 * painter, {@link GraphRenderer} hands the whole canvas to it, so on-screen display and
 * SVG/PNG/PDF export still share one code path.
 */
public interface GraphPainter extends Serializable {
    void paint(GraphSpec spec, GraphSurface surface, GraphPalette palette, float width, float height);
}
