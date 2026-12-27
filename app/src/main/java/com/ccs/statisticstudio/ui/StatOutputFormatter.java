package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.engine.CorrelationResult;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.SummaryResult;
import com.ccs.statisticstudio.engine.TTestResult;
import com.ccs.statisticstudio.engine.TabulateResult;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;

import java.util.List;
import java.util.Locale;

public class StatOutputFormatter {

    public static String formatSummarize(List<SummaryResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "\n    Variable |%11s%12s%13s%10s%11s\n", "Obs", "Mean", "Std. dev.", "Min", "Max"));
        sb.append("-------------+---------------------------------------------------------\n");

        for (SummaryResult r : results) {
            String name = r.getVariableName();
            if (name.length() > 12) name = name.substring(0, 12);

            if (r.getObs() == 0) {
                sb.append(String.format(Locale.US, "%12s |%11d%12s%13s%10s%11s\n",
                        name, 0, ".", ".", ".", "."));
            } else {
                sb.append(String.format(Locale.US, "%12s |%11d%12.4f%13.4f%10.2f%11.2f\n",
                        name, r.getObs(), r.getMean(), r.getStdDev(), r.getMin(), r.getMax()));
            }
        }
        return sb.toString();
    }

    public static String formatSummarizeDetail(SummaryResult r) {
        StringBuilder sb = new StringBuilder();
        String name = r.getVariableName();
        sb.append(String.format(Locale.US, "\n%30s\n", name));
        sb.append("-------------------------------------------------------------\n");
        sb.append("      Percentiles      Smallest\n");
        sb.append(String.format(Locale.US, " 1%%   %10.2f    %10.2f\n", r.getP1(), r.getMin()));
        sb.append(String.format(Locale.US, " 5%%   %10.2f    %10.2f\n", r.getP5(), r.getMin()));
        sb.append(String.format(Locale.US, "10%%   %10.2f    %10.2f       Obs         %10d\n", r.getP10(), r.getP1(), r.getObs()));
        sb.append(String.format(Locale.US, "25%%   %10.2f    %10.2f       Sum of wgt. %10d\n\n", r.getP25(), r.getP5(), r.getObs()));
        sb.append(String.format(Locale.US, "50%%   %10.2f                     Mean        %10.4f\n", r.getP50(), r.getMean()));
        sb.append(String.format(Locale.US, "                        Largest       Std. dev.   %10.4f\n", r.getStdDev()));
        sb.append(String.format(Locale.US, "75%%   %10.2f    %10.2f\n", r.getP75(), r.getP90()));
        sb.append(String.format(Locale.US, "90%%   %10.2f    %10.2f       Variance    %10.2f\n", r.getP90(), r.getP95(), r.getVariance()));
        sb.append(String.format(Locale.US, "95%%   %10.2f    %10.2f       Skewness    %10.4f\n", r.getP95(), r.getMax(), r.getSkewness()));
        sb.append(String.format(Locale.US, "99%%   %10.2f    %10.2f       Kurtosis    %10.4f\n", r.getP99(), r.getMax(), r.getKurtosis()));
        return sb.toString();
    }

    public static String formatRegression(RegressionResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n");

        if (!r.isRobust()) {
            sb.append(String.format(Locale.US, "      Source |       SS           df       MS      Number of obs   = %9d\n", r.getNObs()));
            sb.append(String.format(Locale.US, "-------------+----------------------------------   F(%2d, %5d)    = %9.2f\n",
                    r.getDfModel(), r.getDfResidual(), r.getFStat()));
            sb.append(String.format(Locale.US, "       Model | %12.2f %10d %12.2f   Prob > F        =    %6.4f\n",
                    r.getSsModel(), r.getDfModel(), r.getMsModel(), r.getProbF()));
            sb.append(String.format(Locale.US, "    Residual | %12.2f %10d %12.2f   R-squared       =    %6.4f\n",
                    r.getSsResidual(), r.getDfResidual(), r.getMsResidual(), r.getR2()));
            sb.append("-------------+----------------------------------   Adj R-squared   =    " +
                    String.format(Locale.US, "%6.4f", r.getAdjR2()) + "\n");
            sb.append(String.format(Locale.US, "       Total | %12.2f %10d %12.2f   Root MSE        = %9.4f\n\n",
                    r.getSsTotal(), r.getDfTotal(), (r.getSsTotal() / Math.max(1, r.getDfTotal())), r.getRootMse()));

            sb.append("------------------------------------------------------------------------------\n");
            String depName = r.getDepVarName();
            if (depName.length() > 12) depName = depName.substring(0, 12);
            sb.append(String.format(Locale.US, "%12s | Coefficient  Std. err.      t    P>|t|     [95%% conf. interval]\n", depName));
            sb.append("-------------+----------------------------------------------------------------\n");
        } else {
            // Robust regression formatting
            sb.append(String.format(Locale.US, "Linear regression                               Number of obs     = %9d\n", r.getNObs()));
            sb.append(String.format(Locale.US, "                                                F(%2d, %5d)     = %9.2f\n",
                    r.getDfModel(), r.getDfResidual(), r.getFStat()));
            sb.append(String.format(Locale.US, "                                                Prob > F          =    %6.4f\n", r.getProbF()));
            sb.append(String.format(Locale.US, "                                                R-squared         =    %6.4f\n", r.getR2()));
            sb.append(String.format(Locale.US, "                                                Root MSE          = %9.4f\n\n", r.getRootMse()));

            sb.append("------------------------------------------------------------------------------\n");
            String depName = r.getDepVarName();
            if (depName.length() > 12) depName = depName.substring(0, 12);
            sb.append("             |               Robust\n");
            sb.append(String.format(Locale.US, "%12s | Coefficient  std. err.      t    P>|t|     [95%% conf. interval]\n", depName));
            sb.append("-------------+----------------------------------------------------------------\n");
        }

        List<String> indeps = r.getIndepVarNames();
        double[] b = r.getCoefficients();
        double[] se = r.getStdErrors();
        double[] t = r.getTStats();
        double[] p = r.getPValues();
        double[] low = r.getCiLow();
        double[] high = r.getCiHigh();

        for (int i = 0; i < indeps.size(); i++) {
            String name = indeps.get(i);
            if (name.length() > 12) name = name.substring(0, 12);
            sb.append(String.format(Locale.US, "%12s | %11.4f %10.4f %7.2f   %6.3f    %10.4f  %10.4f\n",
                    name, b[i], se[i], t[i], p[i], low[i], high[i]));
        }
        int consIdx = indeps.size();
        sb.append(String.format(Locale.US, "%12s | %11.4f %10.4f %7.2f   %6.3f    %10.4f  %10.4f\n",
                "_cons", b[consIdx], se[consIdx], t[consIdx], p[consIdx], low[consIdx], high[consIdx]));
        sb.append("------------------------------------------------------------------------------\n");

        return sb.toString();
    }

    public static String formatTTest(TTestResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n");
        String level = String.format(Locale.US, "%.4f", 100 * r.getLevel()).replaceAll("\\.?0+$", "");
        String columns = String.format(Locale.US, "     Obs        Mean    Std. err.   Std. dev.   [%s%% conf. interval]\n",
                level);

        if (!r.isTwoSample()) {
            sb.append("One-sample t test\n");
            sb.append("------------------------------------------------------------------------------\n");
            sb.append("Variable |").append(columns);
            sb.append("---------+--------------------------------------------------------------------\n");
            String vName = (r.getVarName().length() > 8) ? r.getVarName().substring(0, 8) : r.getVarName();
            sb.append(String.format(Locale.US, "%8s |%8d%12.4f%12.4f%12.4f   %10.4f%12.4f\n",
                    vName, r.getN1(), r.getMean1(), r.getSe1(), r.getSd1(), r.getCi1Low(), r.getCi1High()));
            sb.append("------------------------------------------------------------------------------\n");
            sb.append(String.format(Locale.US, "    mean = mean(%s)                                            t = %8.4f\n",
                    r.getVarName(), r.getTStat()));
            sb.append(String.format(Locale.US, "Ho: mean = %-8.2f                                  Degrees of freedom = %8.0f\n\n",
                    r.getHypothesizedMean(), r.getDf()));
            sb.append(String.format(Locale.US, "    Ha: mean < %.2f               Ha: mean != %.2f               Ha: mean > %.2f\n",
                    r.getHypothesizedMean(), r.getHypothesizedMean(), r.getHypothesizedMean()));
            sb.append(String.format(Locale.US, " Pr(T < t) = %6.4f             Pr(|T| > |t|) = %6.4f          Pr(T > t) = %6.4f\n",
                    r.getPLower(), r.getPTwo(), r.getPUpper()));
        } else {
            String typeStr = r.isUnequalVar() ? "with unequal variances" : "with equal variances";
            if (r.isPaired()) sb.append("Paired t test\n");
            else sb.append("Two-sample t test ").append(typeStr).append("\n");
            sb.append("------------------------------------------------------------------------------\n");
            sb.append(r.isPaired() ? "Variable |" : "   Group |").append(columns);
            sb.append("---------+--------------------------------------------------------------------\n");
            String g1 = (r.getGroup1Label().length() > 8) ? r.getGroup1Label().substring(0, 8) : r.getGroup1Label();
            String g2 = (r.getGroup2Label().length() > 8) ? r.getGroup2Label().substring(0, 8) : r.getGroup2Label();

            sb.append(String.format(Locale.US, "%8s |%8d%12.4f%12.4f%12.4f   %10.4f%12.4f\n",
                    g1, r.getN1(), r.getMean1(), r.getSe1(), r.getSd1(), r.getCi1Low(), r.getCi1High()));
            sb.append(String.format(Locale.US, "%8s |%8d%12.4f%12.4f%12.4f   %10.4f%12.4f\n",
                    g2, r.getN2(), r.getMean2(), r.getSe2(), r.getSd2(), r.getCi2Low(), r.getCi2High()));
            sb.append("---------+--------------------------------------------------------------------\n");
            if (r.isPaired()) {
                sb.append(String.format(Locale.US, "    diff |%8d%12.4f%12.4f%12.4f   %10.4f%12.4f\n",
                        r.getN1(), r.getDiff(), r.getSeDiff(), r.getSeDiff() * Math.sqrt(r.getN1()),
                        r.getDiffCiLow(), r.getDiffCiHigh()));
            } else {
                sb.append(String.format(Locale.US, "    diff |           %12.4f%12.4f               %10.4f%12.4f\n",
                        r.getDiff(), r.getSeDiff(), r.getDiffCiLow(), r.getDiffCiHigh()));
            }
            sb.append("------------------------------------------------------------------------------\n");
            String what = r.isPaired() ? "    diff = mean(" + g1 + " - " + g2 + ")"
                    : "    diff = mean(" + g1 + ") - mean(" + g2 + ")";
            sb.append(String.format(Locale.US, "%-52s         t = %8.4f\n", what, r.getTStat()));
            sb.append(String.format(Locale.US, "Ho: diff = 0                                       Degrees of freedom = %8.2f\n\n",
                    r.getDf()));
            sb.append("    Ha: diff < 0                  Ha: diff != 0                  Ha: diff > 0\n");
            sb.append(String.format(Locale.US, " Pr(T < t) = %6.4f             Pr(|T| > |t|) = %6.4f          Pr(T > t) = %6.4f\n",
                    r.getPLower(), r.getPTwo(), r.getPUpper()));
        }
        return sb.toString();
    }

    /** {@code df2} is NaN for models judged by the normal distribution, whose statistic is a chi-squared one. */
    public static String formatWaldTest(String restriction, double fStat, double df1, double df2, double pVal) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "\n ( 1)  %s\n\n", restriction));
        if (Double.isNaN(df2)) {
            sb.append(String.format(Locale.US, "           chi2(%2.0f) = %7.2f\n", df1, fStat));
            sb.append(String.format(Locale.US, "         Prob > chi2 =    %6.4f\n", pVal));
            return sb.toString();
        }
        sb.append(String.format(Locale.US, "       F(%2.0f, %5.0f) = %7.2f\n", df1, df2, fStat));
        sb.append(String.format(Locale.US, "            Prob > F =    %6.4f\n", pVal));
        return sb.toString();
    }

    public static String formatCorrelation(CorrelationResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "\n(obs=%d)\n\n", r.getNObs()));

        List<String> names = r.getVarNames();
        int k = names.size();

        sb.append("             |");
        for (String name : names) {
            String colN = (name.length() > 9) ? name.substring(0, 9) : name;
            sb.append(String.format(Locale.US, "%10s", colN));
        }
        sb.append("\n-------------+");
        for (int i = 0; i < k; i++) sb.append("----------");
        sb.append("\n");

        for (int i = 0; i < k; i++) {
            String rowN = (names.get(i).length() > 12) ? names.get(i).substring(0, 12) : names.get(i);
            sb.append(String.format(Locale.US, "%12s |", rowN));
            for (int j = 0; j <= i; j++) {
                sb.append(String.format(Locale.US, "%10.4f", r.getCorrelation(i, j)));
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    public static String formatTabulate(TabulateResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n");
        if (!r.isTwoWay()) {
            String rowVar = r.getRowVar();
            if (rowVar.length() > 11) rowVar = rowVar.substring(0, 11);
            sb.append(String.format(Locale.US, "%11s |      Freq.     Percent        Cum.\n", rowVar));
            sb.append("------------+-----------------------------------\n");

            List<String> labels = r.getRowLabels();
            long[][] counts = r.getCounts();
            long total = r.getTotal();
            double cumPct = 0.0;

            for (int i = 0; i < labels.size(); i++) {
                String lab = labels.get(i);
                if (lab.length() > 11) lab = lab.substring(0, 11);
                long cnt = counts[i][0];
                double pct = (total > 0) ? (cnt * 100.0 / total) : 0.0;
                cumPct += pct;
                sb.append(String.format(Locale.US, "%11s |%11d%12.2f%12.2f\n", lab, cnt, pct, cumPct));
            }
            sb.append("------------+-----------------------------------\n");
            sb.append(String.format(Locale.US, "      Total |%11d      100.00\n", total));
        } else {
            String rowVar = r.getRowVar();
            String colVar = r.getColVar();
            List<String> rLabels = r.getRowLabels();
            List<String> cLabels = r.getColLabels();
            long[][] counts = r.getCounts();

            sb.append(String.format(Locale.US, "             |      %s\n", colVar));
            sb.append(String.format(Locale.US, "%12s |", rowVar));
            for (String cl : cLabels) {
                String name = (cl.length() > 9) ? cl.substring(0, 9) : cl;
                sb.append(String.format(Locale.US, "%10s", name));
            }
            sb.append(" |     Total\n");

            sb.append("-------------+");
            for (int c = 0; c < cLabels.size(); c++) sb.append("----------");
            sb.append("-+----------\n");

            long[] colTotals = new long[cLabels.size()];
            for (int i = 0; i < rLabels.size(); i++) {
                String rl = rLabels.get(i);
                if (rl.length() > 12) rl = rl.substring(0, 12);
                sb.append(String.format(Locale.US, "%12s |", rl));
                long rowTotal = 0;
                for (int j = 0; j < cLabels.size(); j++) {
                    long cnt = counts[i][j];
                    rowTotal += cnt;
                    colTotals[j] += cnt;
                    sb.append(String.format(Locale.US, "%10d", cnt));
                }
                sb.append(String.format(Locale.US, " |%10d\n", rowTotal));
            }

            sb.append("-------------+");
            for (int c = 0; c < cLabels.size(); c++) sb.append("----------");
            sb.append("-+----------\n");

            sb.append("       Total |");
            long grandTotal = 0;
            for (long ct : colTotals) {
                grandTotal += ct;
                sb.append(String.format(Locale.US, "%10d", ct));
            }
            sb.append(String.format(Locale.US, " |%10d\n\n", grandTotal));

            sb.append(String.format(Locale.US, "          Pearson chi2(%d) = %8.4f   Pr = %5.3f\n",
                    r.getChi2Df(), r.getChi2(), r.getChi2PVal()));
        }
        return sb.toString();
    }

    public static String formatDescribe(DataFrame df) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "\nContains data from %s\n", df.getProperties().getFilename()));
        sb.append(String.format(Locale.US, " Observations:  %12d                  %s\n",
                df.getRowCount(), df.getProperties().getLabel()));
        sb.append(String.format(Locale.US, "    Variables:  %12d                  %d bytes\n",
                df.getColumnCount(), df.getMemorySizeBytes()));
        sb.append("-------------------------------------------------------------------------------");
        sb.append(formatDescribe(df, df.getColumnNames()));
        sb.append("-------------------------------------------------------------------------------\n");
        return sb.toString();
    }

    /** The named variables alone, without the lines about the dataset. */
    public static String formatDescribe(DataFrame df, List<String> varNames) {
        StringBuilder sb = new StringBuilder("\n");
        sb.append("Variable      Storage   Display    Value\n");
        sb.append("    name         type    format    label      Variable label\n");
        sb.append("-------------------------------------------------------------------------------\n");

        for (String varName : varNames) {
            VariableMeta m = df.getColumn(varName).getMeta();
            String name = (m.getName().length() > 12) ? m.getName().substring(0, 12) : m.getName();
            String type = (m.getType() == ColumnType.STRING) ? "str" : (m.getType() == ColumnType.INTEGER ? "int" : "numeric");
            String fmt = (m.getFormat().length() > 9) ? m.getFormat().substring(0, 9) : m.getFormat();
            String valLabel = (m.getValueLabelName().length() > 10) ? m.getValueLabelName().substring(0, 10) : m.getValueLabelName();
            sb.append(String.format(Locale.US, "%-12s %8s %9s %-10s %s\n",
                    name, type, fmt, valLabel, m.getLabel()));
        }
        return sb.toString();
    }

    public static String formatList(DataFrame df, List<String> varNames, int startRow, int endRow) {
        int n = df.getRowCount();
        int s = Math.max(0, startRow - 1);
        int e = Math.min(n, endRow);
        int[] rows = new int[Math.max(0, e - s)];
        for (int r = s; r < e; r++) rows[r - s] = r;
        return formatList(df, varNames, rows, true);
    }

    /** Lists the given 0-based observations, numbered as in the dataset; {@code labels} shows value labels. */
    public static String formatList(DataFrame df, List<String> varNames, int[] rows, boolean labels) {
        StringBuilder sb = new StringBuilder();
        List<String> targetVars = (varNames == null || varNames.isEmpty()) ? df.getColumnNames() : varNames;

        sb.append("\n     +");
        for (int i = 0; i < targetVars.size(); i++) sb.append("-----------");
        sb.append("+\n");

        sb.append("     |");
        for (String v : targetVars) {
            String colN = (v.length() > 9) ? v.substring(0, 9) : v;
            sb.append(String.format(Locale.US, "%10s ", colN));
        }
        sb.append("|\n");

        sb.append("     +");
        for (int i = 0; i < targetVars.size(); i++) sb.append("-----------");
        sb.append("+\n");

        for (int r : rows) {
            sb.append(String.format(Locale.US, "%4d |", (r + 1)));
            for (String v : targetVars) {
                Series col = df.getColumn(v);
                String val = (col != null) ? cellText(col, r, labels) : ".";
                if (val.length() > 10) val = val.substring(0, 10);
                sb.append(String.format(Locale.US, "%10s ", val));
            }
            sb.append("|\n");
        }

        sb.append("     +");
        for (int i = 0; i < targetVars.size(); i++) sb.append("-----------");
        sb.append("+\n");
        return sb.toString();
    }
    /**
     * One cell of {@code list}, rendered through the variable's display format.
     *
     * <p>Without this a date prints as the number of days since 1960, which is what the
     * variable actually holds but never what the user meant by {@code format sold %td}.
     */
    private static String cellText(Series col, int row, boolean labels) {
        if (!col.isNumeric()) {
            return col.getString(row);
        }
        double value = col.getDouble(row);
        if (Double.isNaN(value)) return ".";
        String label = labels ? col.getMeta().getLabelForValue(value) : null;
        if (label != null) return label;
        String fmt = (col.getMeta() != null) ? col.getMeta().getFormat() : null;
        if (fmt == null) return col.getString(row);
        return com.ccs.statisticstudio.parser.StatFormat.apply(fmt, value).trim();
    }
}
