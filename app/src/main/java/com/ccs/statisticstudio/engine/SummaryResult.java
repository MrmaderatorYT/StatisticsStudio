package com.ccs.statisticstudio.engine;

import java.io.Serializable;

public class SummaryResult implements Serializable {
    private final String variableName;
    private final long obs;
    private final double sum;
    private final double mean;
    private final double stdDev;
    private final double variance;
    private final double min;
    private final double max;
    private final double skewness;
    private final double kurtosis;
    private final double p1, p5, p10, p25, p50, p75, p90, p95, p99;
    private final boolean detail;

    public SummaryResult(String variableName, long obs, double sum, double mean,
                         double stdDev, double variance, double min, double max,
                         double skewness, double kurtosis,
                         double p1, double p5, double p10, double p25,
                         double p50, double p75, double p90, double p95, double p99,
                         boolean detail) {
        this.variableName = variableName;
        this.obs = obs;
        this.sum = sum;
        this.mean = mean;
        this.stdDev = stdDev;
        this.variance = variance;
        this.min = min;
        this.max = max;
        this.skewness = skewness;
        this.kurtosis = kurtosis;
        this.p1 = p1;
        this.p5 = p5;
        this.p10 = p10;
        this.p25 = p25;
        this.p50 = p50;
        this.p75 = p75;
        this.p90 = p90;
        this.p95 = p95;
        this.p99 = p99;
        this.detail = detail;
    }

    public String getVariableName() { return variableName; }
    public long getObs() { return obs; }
    public double getSum() { return sum; }
    public double getMean() { return mean; }
    public double getStdDev() { return stdDev; }
    public double getVariance() { return variance; }
    public double getMin() { return min; }
    public double getMax() { return max; }
    public double getSkewness() { return skewness; }
    public double getKurtosis() { return kurtosis; }
    public double getP1() { return p1; }
    public double getP5() { return p5; }
    public double getP10() { return p10; }
    public double getP25() { return p25; }
    public double getP50() { return p50; }
    public double getP75() { return p75; }
    public double getP90() { return p90; }
    public double getP95() { return p95; }
    public double getP99() { return p99; }
    public boolean isDetail() { return detail; }
}
