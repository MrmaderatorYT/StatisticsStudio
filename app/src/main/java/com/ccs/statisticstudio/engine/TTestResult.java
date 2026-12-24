package com.ccs.statisticstudio.engine;

import java.io.Serializable;

public class TTestResult implements Serializable {
    private final String varName;
    private final String groupVar;
    private final String group1Label;
    private final String group2Label;
    private final boolean isTwoSample;
    private final boolean unequalVar;

    private final int n1;
    private final double mean1;
    private final double se1;
    private final double sd1;
    private final double ci1Low;
    private final double ci1High;

    private final int n2;
    private final double mean2;
    private final double se2;
    private final double sd2;
    private final double ci2Low;
    private final double ci2High;

    private final double diff;
    private final double seDiff;
    private final double diffCiLow;
    private final double diffCiHigh;

    private final double tStat;
    private final double df;
    private final double pLower; // Ha: mean < mu0 or diff < 0
    private final double pTwo;   // Ha: mean != mu0 or diff != 0
    private final double pUpper; // Ha: mean > mu0 or diff > 0
    private final double hypothesizedMean;

    public TTestResult(String varName, int n, double mean, double se, double sd,
                       double ciLow, double ciHigh, double mu0,
                       double diff, double seDiff, double diffCiLow, double diffCiHigh,
                       double tStat, double df, double pLower, double pTwo, double pUpper) {
        this.varName = varName;
        this.groupVar = null;
        this.group1Label = varName;
        this.group2Label = null;
        this.isTwoSample = false;
        this.unequalVar = false;
        this.n1 = n;
        this.mean1 = mean;
        this.se1 = se;
        this.sd1 = sd;
        this.ci1Low = ciLow;
        this.ci1High = ciHigh;
        this.n2 = 0;
        this.mean2 = 0;
        this.se2 = 0;
        this.sd2 = 0;
        this.ci2Low = 0;
        this.ci2High = 0;
        this.hypothesizedMean = mu0;
        this.diff = diff;
        this.seDiff = seDiff;
        this.diffCiLow = diffCiLow;
        this.diffCiHigh = diffCiHigh;
        this.tStat = tStat;
        this.df = df;
        this.pLower = pLower;
        this.pTwo = pTwo;
        this.pUpper = pUpper;
    }

    public TTestResult(String varName, String groupVar, String group1Label, String group2Label,
                       boolean unequalVar,
                       int n1, double mean1, double se1, double sd1, double ci1Low, double ci1High,
                       int n2, double mean2, double se2, double sd2, double ci2Low, double ci2High,
                       double diff, double seDiff, double diffCiLow, double diffCiHigh,
                       double tStat, double df, double pLower, double pTwo, double pUpper) {
        this.varName = varName;
        this.groupVar = groupVar;
        this.group1Label = group1Label;
        this.group2Label = group2Label;
        this.isTwoSample = true;
        this.unequalVar = unequalVar;
        this.n1 = n1;
        this.mean1 = mean1;
        this.se1 = se1;
        this.sd1 = sd1;
        this.ci1Low = ci1Low;
        this.ci1High = ci1High;
        this.n2 = n2;
        this.mean2 = mean2;
        this.se2 = se2;
        this.sd2 = sd2;
        this.ci2Low = ci2Low;
        this.ci2High = ci2High;
        this.hypothesizedMean = 0;
        this.diff = diff;
        this.seDiff = seDiff;
        this.diffCiLow = diffCiLow;
        this.diffCiHigh = diffCiHigh;
        this.tStat = tStat;
        this.df = df;
        this.pLower = pLower;
        this.pTwo = pTwo;
        this.pUpper = pUpper;
    }

    public String getVarName() { return varName; }
    public String getGroupVar() { return groupVar; }
    public String getGroup1Label() { return group1Label; }
    public String getGroup2Label() { return group2Label; }
    public boolean isTwoSample() { return isTwoSample; }
    public boolean isUnequalVar() { return unequalVar; }
    public int getN1() { return n1; }
    public double getMean1() { return mean1; }
    public double getSe1() { return se1; }
    public double getSd1() { return sd1; }
    public double getCi1Low() { return ci1Low; }
    public double getCi1High() { return ci1High; }
    public int getN2() { return n2; }
    public double getMean2() { return mean2; }
    public double getSe2() { return se2; }
    public double getSd2() { return sd2; }
    public double getCi2Low() { return ci2Low; }
    public double getCi2High() { return ci2High; }
    public double getDiff() { return diff; }
    public double getSeDiff() { return seDiff; }
    public double getDiffCiLow() { return diffCiLow; }
    public double getDiffCiHigh() { return diffCiHigh; }
    public double getTStat() { return tStat; }
    public double getDf() { return df; }
    public double getPLower() { return pLower; }
    public double getPTwo() { return pTwo; }
    public double getPUpper() { return pUpper; }
    public double getHypothesizedMean() { return hypothesizedMean; }

    private double level = 0.95;
    private boolean paired;

    TTestResult withLevel(double level) {
        this.level = level;
        return this;
    }

    TTestResult asPaired() {
        paired = true;
        return this;
    }

    /** Confidence level of the intervals, e.g. 0.95. */
    public double getLevel() { return level; }

    /** Whether the two samples are the same subjects measured twice. */
    public boolean isPaired() { return paired; }
}
