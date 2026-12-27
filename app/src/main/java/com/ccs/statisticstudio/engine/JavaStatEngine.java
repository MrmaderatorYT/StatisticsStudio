package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class JavaStatEngine implements StatEngine {

    @Override
    public boolean isNative() {
        return false;
    }

    @Override
    public SummaryResult summarize(Series series, boolean detail) {
        if (!series.isNumeric()) {
            return new SummaryResult(series.getName(), 0, 0, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, detail);
        }

        double[] raw = series.getRawDoubleArray();
        List<Double> valid = new ArrayList<>();
        double sum = 0.0;
        for (double v : raw) {
            if (!Double.isNaN(v)) {
                valid.add(v);
                sum += v;
            }
        }

        int n = valid.size();
        if (n == 0) {
            return new SummaryResult(series.getName(), 0, 0, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, detail);
        }

        double mean = sum / n;
        double s2Acc = 0.0;
        double m3Acc = 0.0;
        double m4Acc = 0.0;

        for (double v : valid) {
            double d = v - mean;
            double d2 = d * d;
            s2Acc += d2;
            m3Acc += d2 * d;
            m4Acc += d2 * d2;
        }

        double variance = (n > 1) ? (s2Acc / (n - 1)) : 0.0;
        double stdDev = Math.sqrt(variance);

        double skewness = 0.0;
        double kurtosis = 0.0;
        if (n >= 3 && stdDev > 1e-12) {
            double varPop = s2Acc / n;
            double sdPop = Math.sqrt(varPop);
            skewness = (m3Acc / n) / (sdPop * sdPop * sdPop);
            kurtosis = (m4Acc / n) / (sdPop * sdPop * sdPop * sdPop);
        }

        Collections.sort(valid);
        double min = valid.get(0);
        double max = valid.get(n - 1);

        double p1 = getPercentile(valid, 0.01);
        double p5 = getPercentile(valid, 0.05);
        double p10 = getPercentile(valid, 0.10);
        double p25 = getPercentile(valid, 0.25);
        double p50 = getPercentile(valid, 0.50);
        double p75 = getPercentile(valid, 0.75);
        double p90 = getPercentile(valid, 0.90);
        double p95 = getPercentile(valid, 0.95);
        double p99 = getPercentile(valid, 0.99);

        return new SummaryResult(
                series.getName(), n, sum, mean, stdDev, variance, min, max,
                skewness, kurtosis, p1, p5, p10, p25, p50, p75, p90, p95, p99, detail
        );
    }

    private static double getPercentile(List<Double> sorted, double p) {
        int n = sorted.size();
        if (n == 1) return sorted.get(0);
        double rank = p * (n - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);
        if (low == high) return sorted.get(low);
        double weight = rank - low;
        return sorted.get(low) * (1.0 - weight) + sorted.get(high) * weight;
    }

    @Override
    public RegressionResult regress(DataFrame df, String depVar, List<String> indepVars, boolean robust) {
        Series ySeries = df.getColumn(depVar);
        if (ySeries == null) {
            throw new IllegalArgumentException("Variable " + depVar + " not found");
        }

        int k = indepVars.size();
        List<Series> xList = new ArrayList<>(k);
        for (String v : indepVars) {
            Series s = df.getColumn(v);
            if (s == null) {
                throw new IllegalArgumentException("Variable " + v + " not found");
            }
            xList.add(s);
        }

        int nTotal = df.getRowCount();
        List<Integer> validIndices = new ArrayList<>(nTotal);
        for (int i = 0; i < nTotal; i++) {
            if (Double.isNaN(ySeries.getDouble(i))) continue;
            boolean hasNan = false;
            for (int j = 0; j < k; j++) {
                if (Double.isNaN(xList.get(j).getDouble(i))) {
                    hasNan = true;
                    break;
                }
            }
            if (!hasNan) {
                validIndices.add(i);
            }
        }

        int n = validIndices.size();
        int p = k + 1; // Predictors + constant
        if (n <= p) {
            throw new RuntimeException("Insufficient observations (" + n + " obs, " + p + " parameters)");
        }

        double sumY = 0.0;
        for (int idx : validIndices) {
            sumY += ySeries.getDouble(idx);
        }
        double meanY = sumY / n;

        double[][] ZtZ = new double[p][p];
        double[] Zty = new double[p];

        for (int idx : validIndices) {
            double yi = ySeries.getDouble(idx);
            for (int j1 = 0; j1 < p; j1++) {
                double v1 = (j1 < k) ? xList.get(j1).getDouble(idx) : 1.0;
                Zty[j1] += v1 * yi;
                for (int j2 = j1; j2 < p; j2++) {
                    double v2 = (j2 < k) ? xList.get(j2).getDouble(idx) : 1.0;
                    ZtZ[j1][j2] += v1 * v2;
                }
            }
        }
        for (int j1 = 0; j1 < p; j1++) {
            for (int j2 = 0; j2 < j1; j2++) {
                ZtZ[j1][j2] = ZtZ[j2][j1];
            }
        }

        double[][] invZtZ = invertMatrix(ZtZ);
        if (invZtZ == null) {
            throw new RuntimeException("Collinear variables detected: matrix is singular");
        }

        double[] beta = new double[p];
        for (int i = 0; i < p; i++) {
            double b = 0.0;
            for (int j = 0; j < p; j++) {
                b += invZtZ[i][j] * Zty[j];
            }
            beta[i] = b;
        }

        double[] residuals = new double[n];
        double ssRes = 0.0;
        double ssTot = 0.0;
        for (int r = 0; r < n; r++) {
            int idx = validIndices.get(r);
            double yi = ySeries.getDouble(idx);
            double yHat = 0.0;
            for (int j = 0; j < k; j++) {
                yHat += beta[j] * xList.get(j).getDouble(idx);
            }
            yHat += beta[k];
            double e = yi - yHat;
            residuals[r] = e;
            ssRes += e * e;
            double dy = yi - meanY;
            ssTot += dy * dy;
        }

        double ssMod = Math.max(0.0, ssTot - ssRes);
        int dfMod = k;
        int dfRes = n - p;
        int dfTot = n - 1;

        double msMod = (dfMod > 0) ? (ssMod / dfMod) : 0.0;
        double msRes = ssRes / dfRes;
        double rootMse = Math.sqrt(msRes);

        double r2 = (ssTot > 1e-14) ? Math.max(0.0, Math.min(1.0, 1.0 - ssRes / ssTot)) : 0.0;
        double adjR2 = (dfTot > 0 && ssTot > 1e-14) ?
                (1.0 - (ssRes / dfRes) / (ssTot / dfTot)) : 0.0;

        double[][] covMatrix = new double[p][p];
        double fStat;
        double probF;

        if (!robust) {
            for (int i = 0; i < p; i++) {
                for (int j = 0; j < p; j++) {
                    covMatrix[i][j] = msRes * invZtZ[i][j];
                }
            }
            fStat = (msRes > 1e-14 && dfMod > 0) ? (msMod / msRes) : 0.0;
            probF = fDistPval(fStat, dfMod, dfRes);
        } else {
            // Huber-White Robust Sandwich (HC1)
            double[][] middle = new double[p][p];
            for (int r = 0; r < n; r++) {
                int idx = validIndices.get(r);
                double e2 = residuals[r] * residuals[r];
                for (int j1 = 0; j1 < p; j1++) {
                    double v1 = (j1 < k) ? xList.get(j1).getDouble(idx) : 1.0;
                    for (int j2 = j1; j2 < p; j2++) {
                        double v2 = (j2 < k) ? xList.get(j2).getDouble(idx) : 1.0;
                        middle[j1][j2] += e2 * v1 * v2;
                    }
                }
            }
            for (int j1 = 0; j1 < p; j1++) {
                for (int j2 = 0; j2 < j1; j2++) {
                    middle[j1][j2] = middle[j2][j1];
                }
            }

            double[][] temp = matMult(invZtZ, middle);
            covMatrix = matMult(temp, invZtZ);
            double scale = (double) n / (double) (n - p);
            for (int i = 0; i < p; i++) {
                for (int j = 0; j < p; j++) {
                    covMatrix[i][j] *= scale;
                }
            }

            // Robust Wald F-test
            if (k > 0) {
                double[][] Vsub = new double[k][k];
                for (int i = 0; i < k; i++) {
                    for (int j = 0; j < k; j++) {
                        Vsub[i][j] = covMatrix[i][j];
                    }
                }
                double[][] invVsub = invertMatrix(Vsub);
                if (invVsub != null) {
                    double wald = 0.0;
                    for (int i = 0; i < k; i++) {
                        for (int j = 0; j < k; j++) {
                            wald += beta[i] * invVsub[i][j] * beta[j];
                        }
                    }
                    fStat = wald / k;
                    probF = fDistPval(fStat, k, dfRes);
                } else {
                    fStat = 0.0;
                    probF = 1.0;
                }
            } else {
                fStat = 0.0;
                probF = 1.0;
            }
        }

        double tCrit = studentTCrit(0.05, dfRes);

        double[] se = new double[p];
        double[] tStats = new double[p];
        double[] pVals = new double[p];
        double[] ciLow = new double[p];
        double[] ciHigh = new double[p];

        for (int j = 0; j < p; j++) {
            double varB = covMatrix[j][j];
            se[j] = (varB > 0.0) ? Math.sqrt(varB) : 0.0;
            tStats[j] = (se[j] > 1e-14) ? (beta[j] / se[j]) : 0.0;
            pVals[j] = studentTPval(tStats[j], dfRes);
            ciLow[j] = beta[j] - tCrit * se[j];
            ciHigh[j] = beta[j] + tCrit * se[j];
        }

        return new RegressionResult(
                depVar, indepVars, n, k,
                beta, se, tStats, pVals, ciLow, ciHigh, covMatrix,
                ssMod, ssRes, ssTot,
                dfMod, dfRes, dfTot,
                msMod, msRes,
                fStat, probF,
                r2, adjR2, rootMse,
                robust
        );
    }

    private static double[][] matMult(double[][] A, double[][] B) {
        int n = A.length;
        int m = A[0].length;
        int p = B[0].length;
        double[][] C = new double[n][p];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < p; j++) {
                double s = 0.0;
                for (int l = 0; l < m; l++) {
                    s += A[i][l] * B[l][j];
                }
                C[i][j] = s;
            }
        }
        return C;
    }

    private static double[][] invertMatrix(double[][] A) {
        int n = A.length;
        double[][] a = new double[n][n];
        double[][] inv = new double[n][n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(A[i], 0, a[i], 0, n);
            inv[i][i] = 1.0;
        }

        for (int i = 0; i < n; i++) {
            int pivot = i;
            double maxVal = Math.abs(a[i][i]);
            for (int r = i + 1; r < n; r++) {
                double val = Math.abs(a[r][i]);
                if (val > maxVal) {
                    maxVal = val;
                    pivot = r;
                }
            }
            if (maxVal < 1e-14) return null;

            if (pivot != i) {
                double[] tempA = a[i]; a[i] = a[pivot]; a[pivot] = tempA;
                double[] tempInv = inv[i]; inv[i] = inv[pivot]; inv[pivot] = tempInv;
            }

            double diag = a[i][i];
            for (int c = 0; c < n; c++) {
                a[i][c] /= diag;
                inv[i][c] /= diag;
            }

            for (int r = 0; r < n; r++) {
                if (r != i) {
                    double factor = a[r][i];
                    for (int c = 0; c < n; c++) {
                        a[r][c] -= factor * a[i][c];
                        inv[r][c] -= factor * inv[i][c];
                    }
                }
            }
        }
        return inv;
    }

    @Override
    public CorrelationResult correlate(DataFrame df, List<String> varNames) {
        int k = varNames.size();
        int n = df.getRowCount();
        double[][] corr = new double[k][k];

        for (int i = 0; i < k; i++) {
            corr[i][i] = 1.0;
            Series s1 = df.getColumn(varNames.get(i));
            for (int j = i + 1; j < k; j++) {
                Series s2 = df.getColumn(varNames.get(j));
                double sumX = 0, sumY = 0;
                int count = 0;
                for (int r = 0; r < n; r++) {
                    double v1 = s1.getDouble(r);
                    double v2 = s2.getDouble(r);
                    if (!Double.isNaN(v1) && !Double.isNaN(v2)) {
                        sumX += v1;
                        sumY += v2;
                        count++;
                    }
                }
                if (count < 2) {
                    corr[i][j] = 0;
                    corr[j][i] = 0;
                    continue;
                }
                double meanX = sumX / count;
                double meanY = sumY / count;
                double cov = 0, varX = 0, varY = 0;
                for (int r = 0; r < n; r++) {
                    double v1 = s1.getDouble(r);
                    double v2 = s2.getDouble(r);
                    if (!Double.isNaN(v1) && !Double.isNaN(v2)) {
                        double dx = v1 - meanX;
                        double dy = v2 - meanY;
                        cov += dx * dy;
                        varX += dx * dx;
                        varY += dy * dy;
                    }
                }
                double denom = Math.sqrt(varX * varY);
                double rVal = (denom > 1e-14) ? (cov / denom) : 0.0;
                corr[i][j] = rVal;
                corr[j][i] = rVal;
            }
        }
        return new CorrelationResult(varNames, n, corr);
    }

    private static boolean isMissing(Series s, int row) {
        if (s.isNumeric()) return Double.isNaN(s.getDouble(row));
        String text = s.getString(row);
        return text.isEmpty() || text.equals(".");
    }

    /** What a value is counted under: its code when labelled, so equal texts of two codes stay apart. */
    private static String tabulateKey(Series s, int row) {
        if (s.isNumeric() && s.getMeta().getLabelForValue(s.getDouble(row)) != null) {
            return String.valueOf(Math.round(s.getDouble(row)));
        }
        return s.getString(row);
    }

    private static String tabulateLabel(Series s, String key) {
        if (!s.isNumeric()) return key;
        try {
            String label = s.getMeta().getLabelForValue(Double.parseDouble(key));
            return label != null ? label : key;
        } catch (NumberFormatException e) {
            return key; // a missing value
        }
    }

    /** Numbers by value with the missing ones after them, text alphabetically. */
    private static java.util.Comparator<String> tabulateOrder(Series s) {
        if (!s.isNumeric()) return java.util.Comparator.naturalOrder();
        return java.util.Comparator.<String>comparingDouble(k -> {
            try {
                return Double.parseDouble(k);
            } catch (NumberFormatException e) {
                return Double.POSITIVE_INFINITY;
            }
        }).thenComparing(java.util.Comparator.naturalOrder());
    }

    @Override
    public TabulateResult tabulate(DataFrame df, String rowVar, String colVar, boolean missing) {
        Series rSeries = df.getColumn(rowVar);
        if (rSeries == null) {
            throw new IllegalArgumentException("Variable " + rowVar + " not found");
        }

        if (colVar == null || colVar.trim().isEmpty()) {
            Map<String, Long> freqMap = new java.util.TreeMap<>(tabulateOrder(rSeries));
            int n = df.getRowCount();
            long total = 0;
            for (int i = 0; i < n; i++) {
                if (!missing && isMissing(rSeries, i)) continue;
                String val = tabulateKey(rSeries, i);
                freqMap.put(val, freqMap.getOrDefault(val, 0L) + 1L);
                total++;
            }
            List<String> labels = new ArrayList<>(freqMap.keySet());
            long[] counts = new long[labels.size()];
            for (int i = 0; i < labels.size(); i++) {
                counts[i] = freqMap.get(labels.get(i));
            }
            labels.replaceAll(k -> tabulateLabel(rSeries, k));
            return new TabulateResult(rowVar, labels, counts, total);
        } else {
            Series cSeries = df.getColumn(colVar);
            if (cSeries == null) {
                throw new IllegalArgumentException("Variable " + colVar + " not found");
            }

            int n = df.getRowCount();
            Map<String, Integer> rowMap = new java.util.TreeMap<>(tabulateOrder(rSeries));
            Map<String, Integer> colMap = new java.util.TreeMap<>(tabulateOrder(cSeries));

            for (int i = 0; i < n; i++) {
                if (!missing && (isMissing(rSeries, i) || isMissing(cSeries, i))) continue;
                String rv = tabulateKey(rSeries, i);
                String cv = tabulateKey(cSeries, i);
                rowMap.put(rv, 0);
                colMap.put(cv, 0);
            }
            int next = 0;
            for (Map.Entry<String, Integer> e : rowMap.entrySet()) e.setValue(next++);
            next = 0;
            for (Map.Entry<String, Integer> e : colMap.entrySet()) e.setValue(next++);

            int numRows = rowMap.size();
            int numCols = colMap.size();
            long[][] matrix = new long[numRows][numCols];
            long total = 0;

            for (int i = 0; i < n; i++) {
                if (!missing && (isMissing(rSeries, i) || isMissing(cSeries, i))) continue;
                String rv = tabulateKey(rSeries, i);
                String cv = tabulateKey(cSeries, i);
                int rIdx = rowMap.get(rv);
                int cIdx = colMap.get(cv);
                matrix[rIdx][cIdx]++;
                total++;
            }

            List<String> rLabels = new ArrayList<>(rowMap.keySet());
            List<String> cLabels = new ArrayList<>(colMap.keySet());
            rLabels.replaceAll(k -> tabulateLabel(rSeries, k));
            cLabels.replaceAll(k -> tabulateLabel(cSeries, k));

            double chi2 = 0.0;
            int dfChi2 = Math.max(1, (numRows - 1) * (numCols - 1));
            long[] rowSums = new long[numRows];
            long[] colSums = new long[numCols];
            for (int r = 0; r < numRows; r++) {
                for (int c = 0; c < numCols; c++) {
                    rowSums[r] += matrix[r][c];
                    colSums[c] += matrix[r][c];
                }
            }
            if (total > 0) {
                for (int r = 0; r < numRows; r++) {
                    for (int c = 0; c < numCols; c++) {
                        double expected = (double) rowSums[r] * colSums[c] / total;
                        if (expected > 1e-6) {
                            double diff = matrix[r][c] - expected;
                            chi2 += (diff * diff) / expected;
                        }
                    }
                }
            }

            double pVal = chiSquarePVal(chi2, dfChi2);
            return new TabulateResult(rowVar, colVar, rLabels, cLabels, matrix, total, chi2, dfChi2, pVal);
        }
    }

    @Override
    public TTestResult ttestOneSample(DataFrame df, String varName, double mu0) {
        Series s = df.getColumn(varName);
        if (s == null) throw new IllegalArgumentException("Variable " + varName + " not found");

        SummaryResult st = summarize(s, false);
        int n = (int) st.getObs();
        if (n < 2) throw new RuntimeException("Sample size must be at least 2");

        double mean = st.getMean();
        double sd = st.getStdDev();
        double se = sd / Math.sqrt(n);
        double dfT = n - 1;

        double tCrit = studentTCrit(0.05, dfT);
        double ciLow = mean - tCrit * se;
        double ciHigh = mean + tCrit * se;

        double diff = mean - mu0;
        double seDiff = se;
        double diffCiLow = diff - tCrit * seDiff;
        double diffCiHigh = diff + tCrit * seDiff;

        double tStat = (se > 1e-14) ? (diff / se) : 0.0;
        double pLower = studentTCdf(tStat, dfT);
        double pTwo = studentTPval(tStat, dfT);
        double pUpper = 1.0 - pLower;

        return new TTestResult(varName, n, mean, se, sd, ciLow, ciHigh, mu0,
                diff, seDiff, diffCiLow, diffCiHigh, tStat, dfT, pLower, pTwo, pUpper);
    }

    @Override
    public TTestResult ttestTwoSample(DataFrame df, String varName, String groupVar, boolean unequalVar) {
        Series valSeries = df.getColumn(varName);
        Series grpSeries = df.getColumn(groupVar);
        if (valSeries == null) throw new IllegalArgumentException("Variable " + varName + " not found");
        if (grpSeries == null) throw new IllegalArgumentException("Variable " + groupVar + " not found");

        int nTotal = df.getRowCount();
        List<Double> g1List = new ArrayList<>();
        List<Double> g2List = new ArrayList<>();
        String g1Label = null;
        String g2Label = null;

        for (int i = 0; i < nTotal; i++) {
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
            throw new RuntimeException("Both groups must contain at least 2 observations");
        }

        int n1 = g1List.size();
        int n2 = g2List.size();

        double sum1 = 0, sum2 = 0;
        for (double v : g1List) sum1 += v;
        for (double v : g2List) sum2 += v;
        double mean1 = sum1 / n1;
        double mean2 = sum2 / n2;

        double s1Acc = 0, s2Acc = 0;
        for (double v : g1List) s1Acc += (v - mean1) * (v - mean1);
        for (double v : g2List) s2Acc += (v - mean2) * (v - mean2);
        double var1 = s1Acc / (n1 - 1);
        double var2 = s2Acc / (n2 - 1);
        double sd1 = Math.sqrt(var1);
        double sd2 = Math.sqrt(var2);
        double se1 = sd1 / Math.sqrt(n1);
        double se2 = sd2 / Math.sqrt(n2);

        double tc1 = studentTCrit(0.05, n1 - 1);
        double tc2 = studentTCrit(0.05, n2 - 1);
        double ci1Low = mean1 - tc1 * se1;
        double ci1High = mean1 + tc1 * se1;
        double ci2Low = mean2 - tc2 * se2;
        double ci2High = mean2 + tc2 * se2;

        double diff = mean1 - mean2;
        double seDiff;
        double dfT;

        if (!unequalVar) {
            double sp2 = ((n1 - 1) * var1 + (n2 - 1) * var2) / (n1 + n2 - 2);
            seDiff = Math.sqrt(sp2 * (1.0 / n1 + 1.0 / n2));
            dfT = n1 + n2 - 2;
        } else {
            double v1n = var1 / n1;
            double v2n = var2 / n2;
            seDiff = Math.sqrt(v1n + v2n);
            double num = (v1n + v2n) * (v1n + v2n);
            double den = (v1n * v1n) / (n1 - 1) + (v2n * v2n) / (n2 - 1);
            dfT = (den > 1e-14) ? (num / den) : (n1 + n2 - 2);
        }

        double tcDiff = studentTCrit(0.05, dfT);
        double diffCiLow = diff - tcDiff * seDiff;
        double diffCiHigh = diff + tcDiff * seDiff;

        double tStat = (seDiff > 1e-14) ? (diff / seDiff) : 0.0;
        double pLower = studentTCdf(tStat, dfT);
        double pTwo = studentTPval(tStat, dfT);
        double pUpper = 1.0 - pLower;

        return new TTestResult(varName, groupVar, g1Label, g2Label, unequalVar,
                n1, mean1, se1, sd1, ci1Low, ci1High,
                n2, mean2, se2, sd2, ci2Low, ci2High,
                diff, seDiff, diffCiLow, diffCiHigh,
                tStat, dfT, pLower, pTwo, pUpper);
    }

    @Override
    public double[] testHypothesis(RegressionResult reg, double[] R, double r0) {
        double[][] V = reg.getCovMatrix();
        double[] beta = reg.getCoefficients();
        int p = beta.length;
        if (R.length != p) throw new IllegalArgumentException("R length mismatch");

        // R * beta
        double rBeta = 0.0;
        for (int i = 0; i < p; i++) {
            rBeta += R[i] * beta[i];
        }
        double diff = rBeta - r0;

        // R * V * R^T
        double varDiff = 0.0;
        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) {
                varDiff += R[i] * V[i][j] * R[j];
            }
        }

        double f = (varDiff > 1e-14) ? ((diff * diff) / varDiff) : 0.0;
        double df1 = 1.0;
        double df2 = reg.getDfResidual();
        double pVal = fDistPval(f, df1, df2);

        return new double[]{f, df1, df2, pVal};
    }

    // Math helpers
    public static double studentTCdf(double t, double df) {
        if (df <= 0) return 0.5;
        if (Double.isNaN(t)) return 0.5;
        double x = df / (df + t * t);
        double ib = regularizedIncompleteBeta(df / 2.0, 0.5, x);
        return (t >= 0.0) ? (1.0 - 0.5 * ib) : (0.5 * ib);
    }

    public static double studentTPval(double t, double df) {
        if (df <= 0 || Double.isNaN(t)) return 1.0;
        double x = df / (df + t * t);
        return regularizedIncompleteBeta(df / 2.0, 0.5, x);
    }

    public static double fDistPval(double f, double df1, double df2) {
        if (f <= 0.0 || df1 <= 0 || df2 <= 0) return 1.0;
        double x = df2 / (df2 + df1 * f);
        return regularizedIncompleteBeta(df2 / 2.0, df1 / 2.0, x);
    }

    public static double chiSquarePVal(double chi2, double df) {
        if (chi2 <= 0 || df <= 0) return 1.0;
        return gammaQ(df / 2.0, chi2 / 2.0);
    }

    private static double gammaQ(double a, double x) {
        if (x < a + 1.0) {
            return 1.0 - gammaP(a, x);
        }
        return gammaQContinuedFraction(a, x);
    }

    private static double gammaP(double a, double x) {
        if (x <= 0.0) return 0.0;
        double sum = 1.0 / a;
        double term = sum;
        for (int n = 1; n <= 100; n++) {
            term *= x / (a + n);
            sum += term;
            if (Math.abs(term) < Math.abs(sum) * 1e-12) break;
        }
        return sum * Math.exp(-x + a * Math.log(x) - logGamma(a));
    }

    private static double gammaQContinuedFraction(double a, double x) {
        double b = x + 1.0 - a;
        double c = 1.0 / 1e-30;
        double d = 1.0 / b;
        double h = d;
        for (int i = 1; i <= 100; i++) {
            double an = -i * (i - a);
            b += 2.0;
            d = an * d + b;
            if (Math.abs(d) < 1e-30) d = 1e-30;
            c = b + an / c;
            if (Math.abs(c) < 1e-30) c = 1e-30;
            d = 1.0 / d;
            double del = d * c;
            h *= del;
            if (Math.abs(del - 1.0) < 1e-12) break;
        }
        return Math.exp(-x + a * Math.log(x) - logGamma(a)) * h;
    }

    public static double studentTCrit(double alpha, double df) {
        if (df <= 0) return 1.96;
        double p = 1.0 - alpha / 2.0;
        double y = p - 0.5;
        double tNorm;
        if (Math.abs(y) < 0.42) {
            double r = y * y;
            tNorm = y * (((-59.578436142 * r + 120.787408371) * r - 108.012986415) * r + 2.506628277459) /
                    ((((44.839294542 * r - 131.912239410) * r + 138.558661608) * r - 66.801311887) * r + 1.0);
        } else {
            double r = (y > 0) ? (1.0 - p) : p;
            r = Math.log(-Math.log(r));
            tNorm = 0.322232431088 + r * (1.0 + r * (0.342242088547 + r * 0.0204231210245 + r * 0.453642210148e-4)) /
                    (0.0993484626060 + r * (0.588581546827 + r * (0.531103462366 + r * 0.103537752850 + r * 0.38560700634e-2)));
            if (y < 0) tNorm = -tNorm;
        }

        double z = tNorm;
        double z2 = z * z;
        double z3 = z2 * z;
        double z5 = z3 * z2;
        double z7 = z5 * z2;
        double d1 = df;
        double d2 = d1 * d1;
        double d3 = d2 * d1;
        double d4 = d3 * d1;

        return z + (z3 + z) / (4.0 * d1) +
                (5.0 * z5 + 16.0 * z3 + 3.0 * z) / (96.0 * d2) +
                (3.0 * z7 + 19.0 * z5 + 17.0 * z3 - 15.0 * z) / (384.0 * d3) +
                (79.0 * z7 * z2 + 776.0 * z7 + 1482.0 * z5 - 1920.0 * z3 - 945.0 * z) / (92160.0 * d4);
    }

    public static double regularizedIncompleteBeta(double a, double b, double x) {
        if (x <= 0.0) return 0.0;
        if (x >= 1.0) return 1.0;
        double bt = Math.exp(logGamma(a + b) - logGamma(a) - logGamma(b) +
                a * Math.log(x) + b * Math.log(1.0 - x));
        if (x < (a + 1.0) / (a + b + 2.0)) {
            return bt * betaContinuedFraction(a, b, x) / a;
        } else {
            return 1.0 - bt * betaContinuedFraction(b, a, 1.0 - x) / b;
        }
    }

    private static double betaContinuedFraction(double a, double b, double x) {
        double qab = a + b;
        double qap = a + 1.0;
        double qam = a - 1.0;
        double c = 1.0;
        double d = 1.0 - qab * x / qap;
        if (Math.abs(d) < 1e-30) d = 1e-30;
        d = 1.0 / d;
        double h = d;

        for (int m = 1; m <= 200; ++m) {
            int m2 = 2 * m;
            double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < 1e-30) d = 1e-30;
            c = 1.0 + aa / c;
            if (Math.abs(c) < 1e-30) c = 1e-30;
            d = 1.0 / d;
            h *= d * c;

            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < 1e-30) d = 1e-30;
            c = 1.0 + aa / c;
            if (Math.abs(c) < 1e-30) c = 1e-30;
            d = 1.0 / d;

            // One multiplication per half-step. This used to apply d*c twice here, which
            // biased every t and F p-value the Java engine produced by one to two percent
            // — invisible on the device, where the NDK engine answers instead, and wrong
            // everywhere the native library is missing.
            double del = d * c;
            h *= del;
            if (Math.abs(del - 1.0) < 3e-12) break;
        }
        return h;
    }

    public static double logGamma(double x) {
        if (x <= 0.0) return 0.0;
        double[] coef = {
                76.18009172947146,
                -86.50532032941677,
                24.01409824083091,
                -1.231739572450155,
                0.1208650973866179e-2,
                -0.5395239384953e-5
        };
        double y = x;
        double tmp = x + 5.5;
        tmp -= (x + 0.5) * Math.log(tmp);
        double ser = 1.000000000190015;
        for (double c : coef) {
            y += 1.0;
            ser += c / y;
        }
        return -tmp + Math.log(2.5066282746310005 * ser / x);
    }
}
