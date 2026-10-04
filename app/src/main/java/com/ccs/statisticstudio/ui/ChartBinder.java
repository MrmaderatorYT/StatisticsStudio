package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.ArrayList;
import java.util.List;

/**
 * Feeds a {@link StatChartView} from a dataset.
 *
 * <p>Extracted so the same chart can be drawn twice from one description: small, inside
 * the result card, and full size in the viewer dialog. Before this, the extraction lived
 * only in the dialog, which is why a graph could not appear in the results list at all.
 */
public final class ChartBinder {

    private ChartBinder() {
    }

    /**
     * Draws {@code type} into {@code chart}.
     *
     * @param type one of {@code scatter}, {@code histogram}, {@code line}, {@code box}
     */
    public static void bind(StatChartView chart, DataFrame df, String type,
                            String yVar, String xVar, double slope, double intercept) {
        if (chart == null || df == null || type == null) return;

        switch (type) {
            case "scatter": {
                Series sy = df.getColumn(yVar);
                Series sx = df.getColumn(xVar);
                if (sy == null || sx == null) return;
                List<Double> xs = new ArrayList<>();
                List<Double> ys = new ArrayList<>();
                for (int i = 0; i < df.getRowCount(); i++) {
                    xs.add(sx.getDouble(i));
                    ys.add(sy.getDouble(i));
                }
                chart.setScatterData(xVar, yVar, xs, ys, true, slope, intercept);
                return;
            }
            case "line": {
                Series sy = df.getColumn(yVar);
                Series sx = df.getColumn(xVar);
                if (sy == null || sx == null) return;
                List<Double> xs = new ArrayList<>();
                List<Double> ys = new ArrayList<>();
                for (int i = 0; i < df.getRowCount(); i++) {
                    xs.add(sx.getDouble(i));
                    ys.add(sy.getDouble(i));
                }
                chart.setLineData(xVar, yVar, xs, ys);
                return;
            }
            case "histogram": {
                Series sx = df.getColumn(xVar);
                if (sx == null) return;
                chart.setHistogramData(xVar, values(sx, df.getRowCount()));
                return;
            }
            case "box": {
                Series sx = df.getColumn(xVar);
                if (sx == null) return;
                chart.setBoxData(xVar, values(sx, df.getRowCount()));
                return;
            }
            default:
        }
    }

    private static List<Double> values(Series s, int n) {
        List<Double> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(s.getDouble(i));
        return out;
    }
}
