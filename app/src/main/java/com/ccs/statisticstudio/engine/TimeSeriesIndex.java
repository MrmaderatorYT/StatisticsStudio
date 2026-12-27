package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.HashMap;
import java.util.Map;

/**
 * Finds the observation that sits a given number of periods away from another one.
 *
 * <p>This is what makes {@code L.price} mean the previous period rather than the previous
 * row. The two differ whenever the data have a gap, are sorted some other way, or hold
 * several panels end to end — and reading the previous row in those cases produces a
 * number that looks plausible and is wrong, which is the worst kind of answer.
 *
 * <p>A pure time series is the degenerate panel with one group, so the same index serves
 * both {@code tsset} and {@code xtset}.
 */
public final class TimeSeriesIndex {

    private final Map<String, Integer> rowByKey = new HashMap<>();
    private final double[] time;
    private final String[] panel;
    private final double delta;

    private TimeSeriesIndex(double[] time, String[] panel, double delta) {
        this.time = time;
        this.panel = panel;
        this.delta = (delta == 0) ? 1 : delta;
        for (int row = 0; row < time.length; row++) {
            if (Double.isNaN(time[row])) continue;
            rowByKey.put(key(panel[row], time[row]), row);
        }
    }

    /**
     * Builds an index for the current settings.
     *
     * @return null when the data are not {@code tsset}, when the setting names no time
     *         variable, or when the named variables are not in the dataset
     */
    public static TimeSeriesIndex build(DataFrame df, PanelSettings settings) {
        if (df == null || settings == null || !settings.hasTimeVar()) return null;

        Series timeCol = df.getColumn(settings.getTimeVar());
        if (timeCol == null || !timeCol.isNumeric()) return null;

        int n = df.getRowCount();
        double[] time = new double[n];
        for (int i = 0; i < n; i++) {
            time[i] = timeCol.getDouble(i);
        }

        String[] panel = new String[n];
        String panelVar = settings.getPanelVar();
        Series panelCol = (panelVar == null) ? null : df.getColumn(panelVar);
        for (int i = 0; i < n; i++) {
            panel[i] = (panelCol == null) ? ""
                    // By value: two panels may carry the same value label.
                    : panelCol.isNumeric() ? String.valueOf(panelCol.getDouble(i)) : panelCol.getString(i);
        }

        return new TimeSeriesIndex(time, panel, settings.getDelta());
    }

    /**
     * The row {@code periods} away from {@code row} in the same panel.
     *
     * @param periods negative for a lag, positive for a lead
     * @return the row, or {@code -1} when that period is not in the data
     */
    public int rowAt(int row, int periods) {
        if (row < 0 || row >= time.length || Double.isNaN(time[row])) return -1;
        Integer found = rowByKey.get(key(panel[row], time[row] + periods * delta));
        return (found == null) ? -1 : found;
    }

    /**
     * Keys on the period number rather than the raw time value, so that a delta of 0.25
     * or of 7 lines up exactly instead of depending on floating point equality.
     */
    private String key(String panelId, double timeValue) {
        long period = Math.round(timeValue / delta);
        return panelId + "|" + period;
    }
}
