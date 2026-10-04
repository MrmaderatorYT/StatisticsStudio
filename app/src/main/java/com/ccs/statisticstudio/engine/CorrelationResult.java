package com.ccs.statisticstudio.engine;

import java.io.Serializable;
import java.util.List;

public class CorrelationResult implements Serializable {
    private final List<String> varNames;
    private final int nObs;
    private final double[][] correlationMatrix;

    public CorrelationResult(List<String> varNames, int nObs, double[][] correlationMatrix) {
        this.varNames = varNames;
        this.nObs = nObs;
        this.correlationMatrix = correlationMatrix;
    }

    public List<String> getVarNames() {
        return varNames;
    }

    public int getNObs() {
        return nObs;
    }

    public double[][] getCorrelationMatrix() {
        return correlationMatrix;
    }

    public double getCorrelation(int i, int j) {
        return correlationMatrix[i][j];
    }
}
