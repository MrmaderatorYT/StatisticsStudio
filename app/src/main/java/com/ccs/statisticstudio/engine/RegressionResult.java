package com.ccs.statisticstudio.engine;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class RegressionResult implements Serializable {
    private final String depVarName;
    private final List<String> indepVarNames; // without _cons
    private final int nObs;
    private final int kVars;

    private final double[] coefficients; // size kVars + 1 (last is _cons)
    private final double[] stdErrors;
    private final double[] tStats;
    private final double[] pValues;
    private final double[] ciLow;
    private final double[] ciHigh;
    private final double[][] covMatrix; // size (k+1) x (k+1)

    private final double ssModel;
    private final double ssResidual;
    private final double ssTotal;

    private final int dfModel;
    private final int dfResidual;
    private final int dfTotal;

    private final double msModel;
    private final double msResidual;

    private final double fStat;
    private final double probF;

    private final double r2;
    private final double adjR2;
    private final double rootMse;
    private final boolean isRobust;

    // ---- Optional presentation / model metadata -------------------------------
    // Populated by the richer estimators (factor variables, panel models, MLE) so the
    // formatter can reproduce Stata's headers and base-level rows without knowing
    // which command produced the result.
    private String modelTitle = "Linear regression";
    private String estimatorKind = "ols";
    private List<DesignMatrix.CoefRow> layout;
    private final Map<String, Double> extraStats = new LinkedHashMap<>();
    private final Map<String, String> extraLabels = new LinkedHashMap<>();
    private boolean useNormalInference;
    private boolean hasConstant = true;

    public RegressionResult(String depVarName, List<String> indepVarNames,
                            int nObs, int kVars,
                            double[] coefficients, double[] stdErrors,
                            double[] tStats, double[] pValues,
                            double[] ciLow, double[] ciHigh,
                            double[][] covMatrix,
                            double ssModel, double ssResidual, double ssTotal,
                            int dfModel, int dfResidual, int dfTotal,
                            double msModel, double msResidual,
                            double fStat, double probF,
                            double r2, double adjR2, double rootMse,
                            boolean isRobust) {
        this.depVarName = depVarName;
        this.indepVarNames = indepVarNames;
        this.nObs = nObs;
        this.kVars = kVars;
        this.coefficients = coefficients;
        this.stdErrors = stdErrors;
        this.tStats = tStats;
        this.pValues = pValues;
        this.ciLow = ciLow;
        this.ciHigh = ciHigh;
        this.covMatrix = covMatrix;
        this.ssModel = ssModel;
        this.ssResidual = ssResidual;
        this.ssTotal = ssTotal;
        this.dfModel = dfModel;
        this.dfResidual = dfResidual;
        this.dfTotal = dfTotal;
        this.msModel = msModel;
        this.msResidual = msResidual;
        this.fStat = fStat;
        this.probF = probF;
        this.r2 = r2;
        this.adjR2 = adjR2;
        this.rootMse = rootMse;
        this.isRobust = isRobust;
    }

    public String getDepVarName() { return depVarName; }
    public List<String> getIndepVarNames() { return indepVarNames; }
    public int getNObs() { return nObs; }
    public int getKVars() { return kVars; }
    public double[] getCoefficients() { return coefficients; }
    public double[] getStdErrors() { return stdErrors; }
    public double[] getTStats() { return tStats; }
    public double[] getPValues() { return pValues; }
    public double[] getCiLow() { return ciLow; }
    public double[] getCiHigh() { return ciHigh; }
    public double[][] getCovMatrix() { return covMatrix; }
    public double getSsModel() { return ssModel; }
    public double getSsResidual() { return ssResidual; }
    public double getSsTotal() { return ssTotal; }
    public int getDfModel() { return dfModel; }
    public int getDfResidual() { return dfResidual; }
    public int getDfTotal() { return dfTotal; }
    public double getMsModel() { return msModel; }
    public double getMsResidual() { return msResidual; }
    public double getFStat() { return fStat; }
    public double getProbF() { return probF; }
    public double getR2() { return r2; }
    public double getAdjR2() { return adjR2; }
    public double getRootMse() { return rootMse; }
    public boolean isRobust() { return isRobust; }

    /** Human-readable model name printed above the coefficient table. */
    public String getModelTitle() { return modelTitle; }

    public void setModelTitle(String modelTitle) { this.modelTitle = modelTitle; }

    /** Estimator family: {@code ols}, {@code fe}, {@code re}, {@code logit}, {@code probit}. */
    public String getEstimatorKind() { return estimatorKind; }

    public void setEstimatorKind(String estimatorKind) { this.estimatorKind = estimatorKind; }

    /**
     * Row-by-row print layout including factor-variable headers and {@code (base)} rows.
     * When {@code null}, the formatter falls back to one row per independent variable.
     */
    public List<DesignMatrix.CoefRow> getLayout() { return layout; }

    public void setLayout(List<DesignMatrix.CoefRow> layout) {
        this.layout = (layout == null) ? null : new ArrayList<>(layout);
    }

    /** Extra scalars for the header block and for {@code e()} — sigma_u, rho, chi2, ll, … */
    public Map<String, Double> getExtraStats() { return extraStats; }

    public void putExtraStat(String name, double value) { extraStats.put(name, value); }

    public double getExtraStat(String name, double fallback) {
        Double v = extraStats.get(name);
        return (v != null) ? v : fallback;
    }

    /** Extra text for the header block — panel variable, time variable, group counts. */
    public Map<String, String> getExtraLabels() { return extraLabels; }

    public void putExtraLabel(String name, String value) { extraLabels.put(name, value); }

    public String getExtraLabel(String name) {
        String v = extraLabels.get(name);
        return (v != null) ? v : "";
    }

    /** True when the table reports z statistics (MLE, GLS) rather than t statistics. */
    public boolean isUseNormalInference() { return useNormalInference; }

    public void setUseNormalInference(boolean useNormalInference) {
        this.useNormalInference = useNormalInference;
    }

    /** False for within (fixed-effects) estimation run without an intercept. */
    public boolean hasConstant() { return hasConstant; }

    public void setHasConstant(boolean hasConstant) { this.hasConstant = hasConstant; }
}
