package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.List;

public interface StatEngine {
    SummaryResult summarize(Series series, boolean detail);
    RegressionResult regress(DataFrame df, String depVar, List<String> indepVars, boolean robust);
    default RegressionResult regress(DataFrame df, String depVar, List<String> indepVars) {
        return regress(df, depVar, indepVars, false);
    }
    CorrelationResult correlate(DataFrame df, List<String> varNames);
    /** @param missing count missing values as values of their own instead of leaving them out */
    TabulateResult tabulate(DataFrame df, String rowVar, String colVar, boolean missing);
    TTestResult ttestOneSample(DataFrame df, String varName, double mu0);
    TTestResult ttestTwoSample(DataFrame df, String varName, String groupVar, boolean unequalVar);
    double[] testHypothesis(RegressionResult reg, double[] R, double r0);
    boolean isNative();
}
