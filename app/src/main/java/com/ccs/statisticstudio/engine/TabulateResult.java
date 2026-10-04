package com.ccs.statisticstudio.engine;

import java.io.Serializable;
import java.util.List;

public class TabulateResult implements Serializable {
    private final String rowVar;
    private final String colVar; // null if 1-way
    private final List<String> rowLabels;
    private final List<String> colLabels; // empty if 1-way
    private final long[][] counts; // [row][col] or [row][0]
    private final long total;

    // Chi2 for 2-way
    private final double chi2;
    private final int chi2Df;
    private final double chi2PVal;

    public TabulateResult(String rowVar, List<String> rowLabels, long[] rowCounts, long total) {
        this.rowVar = rowVar;
        this.colVar = null;
        this.rowLabels = rowLabels;
        this.colLabels = null;
        this.counts = new long[rowLabels.size()][1];
        for (int i = 0; i < rowLabels.size(); i++) {
            this.counts[i][0] = rowCounts[i];
        }
        this.total = total;
        this.chi2 = 0.0;
        this.chi2Df = 0;
        this.chi2PVal = 1.0;
    }

    public TabulateResult(String rowVar, String colVar,
                          List<String> rowLabels, List<String> colLabels,
                          long[][] counts, long total,
                          double chi2, int chi2Df, double chi2PVal) {
        this.rowVar = rowVar;
        this.colVar = colVar;
        this.rowLabels = rowLabels;
        this.colLabels = colLabels;
        this.counts = counts;
        this.total = total;
        this.chi2 = chi2;
        this.chi2Df = chi2Df;
        this.chi2PVal = chi2PVal;
    }

    public boolean isTwoWay() {
        return colVar != null && colLabels != null && !colLabels.isEmpty();
    }

    public String getRowVar() { return rowVar; }
    public String getColVar() { return colVar; }
    public List<String> getRowLabels() { return rowLabels; }
    public List<String> getColLabels() { return colLabels; }
    public long[][] getCounts() { return counts; }
    public long getTotal() { return total; }
    public double getChi2() { return chi2; }
    public int getChi2Df() { return chi2Df; }
    public double getChi2PVal() { return chi2PVal; }
}
