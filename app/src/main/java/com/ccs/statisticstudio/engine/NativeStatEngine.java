package com.ccs.statisticstudio.engine;

import android.util.Log;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.ArrayList;
import java.util.List;

public class NativeStatEngine implements StatEngine {
    private static final String TAG = "NativeStatEngine";
    private static boolean isLibraryLoaded = false;

    static {
        try {
            System.loadLibrary("statengine");
            isLibraryLoaded = true;
        } catch (Throwable t) {
            try {
                Log.w(TAG, "Native statengine library could not be loaded: " + t.getMessage());
            } catch (Throwable ignored) {}
            isLibraryLoaded = false;
        }
    }

    public static boolean isAvailable() {
        return isLibraryLoaded;
    }

    @Override
    public boolean isNative() {
        return isLibraryLoaded;
    }

    // Native declarations
    private static native boolean nativeComputeSummary(double[] data, double[] outStats);
    private static native boolean nativeComputeOls(
            double[] flatX, double[] y, int n, int k, boolean robust,
            double[] outScalars, double[] outCoeffs, double[] outSe,
            double[] outT, double[] outP, double[] outCiLow, double[] outCiHigh,
            double[] outCov);
    private static native boolean nativeComputeCorrelation(
            double[] flatCols, int n, int k, double[] outMatrix);
    private static native boolean nativeComputeTTestOne(
            double[] data, double mu0, double[] outTTest);
    private static native boolean nativeComputeTTestTwo(
            double[] g1, double[] g2, boolean unequalVar, double[] outTTest);
    private static native double nativeStudentTPval(double t, double df);
    private static native double nativeFDistPval(double f, double df1, double df2);

    @Override
    public SummaryResult summarize(Series series, boolean detail) {
        if (!isLibraryLoaded || !series.isNumeric()) {
            return new JavaStatEngine().summarize(series, detail);
        }

        double[] rawData = series.getRawDoubleArray();
        double[] outStats = new double[18];
        boolean ok = nativeComputeSummary(rawData, outStats);
        if (!ok || outStats[0] <= 0) {
            return new SummaryResult(series.getName(), 0, 0, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, detail);
        }

        return new SummaryResult(
                series.getName(),
                (long) outStats[0],
                outStats[1],  // sum
                outStats[2],  // mean
                outStats[4],  // std_dev
                outStats[3],  // variance
                outStats[5],  // min
                outStats[6],  // max
                outStats[7],  // skewness
                outStats[8],  // kurtosis
                outStats[9],  // p1
                outStats[10], // p5
                outStats[11], // p10
                outStats[12], // p25
                outStats[13], // p50
                outStats[14], // p75
                outStats[15], // p90
                outStats[16], // p95
                outStats[17], // p99
                detail
        );
    }

    @Override
    public RegressionResult regress(DataFrame df, String depVar, List<String> indepVars, boolean robust) {
        if (!isLibraryLoaded) {
            return new JavaStatEngine().regress(df, depVar, indepVars, robust);
        }

        Series ySeries = df.getColumn(depVar);
        if (ySeries == null) {
            throw new IllegalArgumentException("Variable " + depVar + " not found");
        }

        int k = indepVars.size();
        List<Series> xSeriesList = new ArrayList<>(k);
        for (String var : indepVars) {
            Series s = df.getColumn(var);
            if (s == null) {
                throw new IllegalArgumentException("Variable " + var + " not found");
            }
            xSeriesList.add(s);
        }

        int n = df.getRowCount();
        double[] yData = ySeries.getRawDoubleArray();

        double[] flatX = new double[n * k];
        for (int j = 0; j < k; j++) {
            double[] colData = xSeriesList.get(j).getRawDoubleArray();
            System.arraycopy(colData, 0, flatX, j * n, n);
        }

        int p = k + 1;
        double[] outScalars = new double[16];
        double[] outCoeffs = new double[p];
        double[] outSe = new double[p];
        double[] outT = new double[p];
        double[] outP = new double[p];
        double[] outCiLow = new double[p];
        double[] outCiHigh = new double[p];
        double[] outCov = new double[p * p];

        boolean ok = nativeComputeOls(flatX, yData, n, k, robust, outScalars,
                outCoeffs, outSe, outT, outP, outCiLow, outCiHigh, outCov);

        if (!ok) {
            throw new RuntimeException("OLS estimation failed (singular matrix or insufficient observations)");
        }

        double[][] covMatrix = new double[p][p];
        for (int r = 0; r < p; r++) {
            for (int c = 0; c < p; c++) {
                covMatrix[r][c] = outCov[r * p + c];
            }
        }

        return new RegressionResult(
                depVar,
                indepVars,
                (int) outScalars[0], // n_obs
                (int) outScalars[1], // k_vars
                outCoeffs,
                outSe,
                outT,
                outP,
                outCiLow,
                outCiHigh,
                covMatrix,
                outScalars[2],  // ss_model
                outScalars[3],  // ss_residual
                outScalars[4],  // ss_total
                (int) outScalars[5], // df_model
                (int) outScalars[6], // df_residual
                (int) outScalars[7], // df_total
                outScalars[8],  // ms_model
                outScalars[9],  // ms_residual
                outScalars[10], // f_stat
                outScalars[11], // prob_f
                outScalars[12], // r2
                outScalars[13], // adj_r2
                outScalars[14], // root_mse
                outScalars[15] > 0.5 // is_robust
        );
    }

    @Override
    public CorrelationResult correlate(DataFrame df, List<String> varNames) {
        if (!isLibraryLoaded) {
            return new JavaStatEngine().correlate(df, varNames);
        }

        int k = varNames.size();
        int n = df.getRowCount();
        double[] flatCols = new double[n * k];

        for (int j = 0; j < k; j++) {
            Series s = df.getColumn(varNames.get(j));
            if (s == null) {
                throw new IllegalArgumentException("Variable " + varNames.get(j) + " not found");
            }
            double[] raw = s.getRawDoubleArray();
            System.arraycopy(raw, 0, flatCols, j * n, n);
        }

        double[] outMatrix = new double[k * k];
        boolean ok = nativeComputeCorrelation(flatCols, n, k, outMatrix);
        if (!ok) {
            throw new RuntimeException("Failed to compute correlation matrix");
        }

        double[][] corr2D = new double[k][k];
        for (int i = 0; i < k; i++) {
            for (int j = 0; j < k; j++) {
                corr2D[i][j] = outMatrix[i * k + j];
            }
        }

        return new CorrelationResult(varNames, n, corr2D);
    }

    @Override
    public TabulateResult tabulate(DataFrame df, String rowVar, String colVar, boolean missing) {
        return new JavaStatEngine().tabulate(df, rowVar, colVar, missing);
    }

    @Override
    public TTestResult ttestOneSample(DataFrame df, String varName, double mu0) {
        if (!isLibraryLoaded) {
            return new JavaStatEngine().ttestOneSample(df, varName, mu0);
        }
        Series s = df.getColumn(varName);
        if (s == null) throw new IllegalArgumentException("Variable " + varName + " not found");

        double[] raw = s.getRawDoubleArray();
        double[] out = new double[16];
        boolean ok = nativeComputeTTestOne(raw, mu0, out);
        if (!ok) {
            return new JavaStatEngine().ttestOneSample(df, varName, mu0);
        }

        return new TTestResult(
                varName,
                (int) out[0], // n
                out[1],       // mean
                out[2],       // se
                out[3],       // sd
                out[4],       // ci_low
                out[5],       // ci_high
                mu0,
                out[6],       // diff
                out[7],       // se_diff
                out[8],       // diff_ci_low
                out[9],       // diff_ci_high
                out[10],      // t_stat
                out[11],      // df
                out[12],      // p_lower
                out[13],      // p_two
                out[14]       // p_upper
        );
    }

    @Override
    public TTestResult ttestTwoSample(DataFrame df, String varName, String groupVar, boolean unequalVar) {
        if (!isLibraryLoaded) {
            return new JavaStatEngine().ttestTwoSample(df, varName, groupVar, unequalVar);
        }

        Series valSeries = df.getColumn(varName);
        Series grpSeries = df.getColumn(groupVar);
        if (valSeries == null) throw new IllegalArgumentException("Variable " + varName + " not found");
        if (grpSeries == null) throw new IllegalArgumentException("Variable " + groupVar + " not found");

        int n = df.getRowCount();
        List<Double> g1List = new ArrayList<>();
        List<Double> g2List = new ArrayList<>();
        String g1Label = null;
        String g2Label = null;

        for (int i = 0; i < n; i++) {
            double v = valSeries.getDouble(i);
            String g = grpSeries.getString(i);
            if (Double.isNaN(v) || g.equals(".") || g.isEmpty()) continue;

            if (g1Label == null) {
                g1Label = g;
            } else if (g2Label == null && !g.equals(g1Label)) {
                g2Label = g;
            }

            if (g.equals(g1Label)) {
                g1List.add(v);
            } else if (g.equals(g2Label)) {
                g2List.add(v);
            }
        }

        if (g1Label == null || g2Label == null || g1List.size() < 2 || g2List.size() < 2) {
            return new JavaStatEngine().ttestTwoSample(df, varName, groupVar, unequalVar);
        }

        double[] g1 = new double[g1List.size()];
        for (int i = 0; i < g1List.size(); i++) g1[i] = g1List.get(i);
        double[] g2 = new double[g2List.size()];
        for (int i = 0; i < g2List.size(); i++) g2[i] = g2List.get(i);

        double[] out = new double[22];
        boolean ok = nativeComputeTTestTwo(g1, g2, unequalVar, out);
        if (!ok) {
            return new JavaStatEngine().ttestTwoSample(df, varName, groupVar, unequalVar);
        }

        return new TTestResult(
                varName, groupVar, g1Label, g2Label, unequalVar,
                (int) out[0], out[1], out[2], out[3], out[4], out[5],
                (int) out[6], out[7], out[8], out[9], out[10], out[11],
                out[12], out[13], out[14], out[15],
                out[16], out[17], out[18], out[19], out[20]
        );
    }

    @Override
    public double[] testHypothesis(RegressionResult reg, double[] R, double r0) {
        return new JavaStatEngine().testHypothesis(reg, R, r0);
    }
}
