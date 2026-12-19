package com.ccs.statisticstudio.ui;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.Nullable;

import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.LegacyGraphs;

import java.util.List;

/**
 * Single-plot chart for the {@code scatter}, {@code histogram}, {@code line} and
 * {@code graph box} commands.
 *
 * <p>The plot is expressed as a {@link GraphSpec} by {@link LegacyGraphs} and drawn by
 * the shared renderer, so these charts follow the graph rendering settings and can be
 * exported and recoloured exactly like a {@code twoway} graph.
 */
public class StatChartView extends MultiLayerChartView {

    public StatChartView(Context context) {
        super(context);
    }

    public StatChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public void setScatterData(String xVar, String yVar, List<Double> x, List<Double> y,
                               boolean withFit, double slope, double intercept) {
        setSpec(LegacyGraphs.scatter(yVar, xVar, toArray(x), toArray(y), withFit, slope, intercept));
    }

    public void setHistogramData(String varName, List<Double> data) {
        setSpec(LegacyGraphs.histogram(varName, toArray(data)));
    }

    public void setLineData(String xVar, String yVar, List<Double> x, List<Double> y) {
        setSpec(LegacyGraphs.line(yVar, xVar, toArray(x), toArray(y)));
    }

    public void setBoxData(String varName, List<Double> data) {
        setSpec(LegacyGraphs.box(varName, toArray(data)));
    }

    private static double[] toArray(List<Double> values) {
        if (values == null) return new double[0];
        double[] out = new double[values.size()];
        for (int i = 0; i < out.length; i++) {
            Double v = values.get(i);
            out[i] = (v == null) ? Double.NaN : v;
        }
        return out;
    }
}
