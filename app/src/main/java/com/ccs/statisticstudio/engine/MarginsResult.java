package com.ccs.statisticstudio.engine;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Average marginal effects produced by {@code margins, dydx(*)}. */
public class MarginsResult implements Serializable {

    private final String depVarName;
    private final List<String> varNames;
    private final double[] effects;
    private final double[] stdErrors;
    private final double[] zStats;
    private final double[] pValues;
    private final double[] ciLow;
    private final double[] ciHigh;
    /** True for effects reported as a discrete change from the base level. */
    private final boolean[] discrete;
    private final int nObs;
    private final String modelKind;
    private final transient List<DesignMatrix.CoefRow> layout;

    public MarginsResult(String depVarName, List<String> varNames, double[] effects,
                         double[] stdErrors, double[] zStats, double[] pValues,
                         double[] ciLow, double[] ciHigh, boolean[] discrete,
                         int nObs, String modelKind, List<DesignMatrix.CoefRow> layout) {
        this.depVarName = depVarName;
        this.varNames = new ArrayList<>(varNames);
        this.effects = effects;
        this.stdErrors = stdErrors;
        this.zStats = zStats;
        this.pValues = pValues;
        this.ciLow = ciLow;
        this.ciHigh = ciHigh;
        this.discrete = discrete;
        this.nObs = nObs;
        this.modelKind = modelKind;
        this.layout = layout;
    }

    public String getDepVarName() { return depVarName; }
    public List<String> getVarNames() { return varNames; }
    public double[] getEffects() { return effects; }
    public double[] getStdErrors() { return stdErrors; }
    public double[] getZStats() { return zStats; }
    public double[] getPValues() { return pValues; }
    public double[] getCiLow() { return ciLow; }
    public double[] getCiHigh() { return ciHigh; }
    public boolean[] getDiscrete() { return discrete; }
    public int getNObs() { return nObs; }
    public String getModelKind() { return modelKind; }

    /** Print layout inherited from the design matrix, so factor blocks keep their headers. */
    public List<DesignMatrix.CoefRow> getLayout() { return layout; }

    /** True when at least one effect is a discrete change, which needs a table footnote. */
    public boolean hasDiscreteEffects() {
        for (boolean d : discrete) {
            if (d) return true;
        }
        return false;
    }
}
