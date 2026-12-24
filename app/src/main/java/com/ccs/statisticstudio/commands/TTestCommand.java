package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.engine.TTestResult;
import com.ccs.statisticstudio.engine.TTests;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.StatOutputFormatter;

import java.util.ArrayList;
import java.util.List;

/** {@code ttest}: one mean, two groups, two variables, or the same subjects twice. */
final class TTestCommand {

    private static final String SYNTAX = "syntax: ttest varname == #\n        ttest var1 == var2 [, unpaired]\n"
            + "        ttest varname, by(groupvar) [unequal]\nr(198);";

    private TTestCommand() {
    }

    static void execute(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = GraphCommands.requireData(context);
        double level = NonparamCommands.level(cmd) / 100;
        TTests.Variance variance = cmd.hasOption("welch") ? TTests.Variance.WELCH
                : cmd.hasOption("unequal") ? TTests.Variance.SATTERTHWAITE : TTests.Variance.EQUAL;
        String by = cmd.getOptionValue("by");
        TTestResult r;
        Finding.Kind kind;
        if (by != null) {
            if (cmd.getVarList().isEmpty()) throw new IllegalArgumentException(SYNTAX);
            String var = cmd.getVarList().get(0);
            Series s = NonparamCommands.numeric(df, var);
            NonparamCommands.Groups g = NonparamCommands.twoGroups(df, by, var);
            r = TTests.twoSample(s.getName(), by, g.labels.get(0), g.labels.get(1),
                    NonparamCommands.values(s, g.rows.get(0)), NonparamCommands.values(s, g.rows.get(1)),
                    variance, level);
            kind = Finding.Kind.MEANS_TWO;
        } else {
            String[] eq = NonparamCommands.equation(cmd);
            if (eq == null || eq[0].isEmpty() || eq[1].isEmpty()) throw new IllegalArgumentException(SYNTAX);
            String var = eq[0];
            Series s = NonparamCommands.numeric(df, var);
            if (!df.hasColumn(eq[1])) {
                r = TTests.oneSample(var, NonparamCommands.values(s, NonparamCommands.allRows(df)),
                        NonparamCommands.parseNumber(eq[1], context), level);
                kind = Finding.Kind.MEAN_ONE;
            } else if (cmd.hasOption("unpaired") || cmd.hasOption("unp")) {
                Series t = NonparamCommands.numeric(df, eq[1]);
                r = TTests.twoSample(var, "", var, eq[1], NonparamCommands.values(s, NonparamCommands.allRows(df)),
                        NonparamCommands.values(t, NonparamCommands.allRows(df)), variance, level);
                kind = Finding.Kind.MEANS_TWO;
            } else {
                double[][] pairs = pairs(s, NonparamCommands.numeric(df, eq[1]));
                r = TTests.paired(var, eq[1], pairs[0], pairs[1], level);
                kind = Finding.Kind.MEANS_PAIRED;
            }
        }
        context.log(StatOutputFormatter.formatTTest(r));
        publish(r, context.getReturns());
        Explain.remember(context, finding(kind, cmd, by, r));
    }

    /** Both values of the rows that have both. */
    static double[][] pairs(Series a, Series b) {
        List<double[]> rows = new ArrayList<>();
        for (int i = 0; i < a.size(); i++) {
            double x = a.getDouble(i);
            double y = b.getDouble(i);
            if (!NonparamCommands.miss(x) && !NonparamCommands.miss(y)) rows.add(new double[]{x, y});
        }
        double[][] out = new double[2][rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            out[0][i] = rows.get(i)[0];
            out[1][i] = rows.get(i)[1];
        }
        return out;
    }

    private static void publish(TTestResult r, ReturnContext ret) {
        ret.clearR();
        ret.setR("N_1", r.getN1());
        ret.setR("mu_1", r.getMean1());
        ret.setR("sd_1", r.getSd1());
        if (r.isTwoSample()) {
            ret.setR("N_2", r.getN2());
            ret.setR("mu_2", r.getMean2());
            ret.setR("sd_2", r.getSd2());
        }
        ret.setR("se", r.getSeDiff());
        ret.setR("t", r.getTStat());
        ret.setR("df_t", r.getDf());
        ret.setR("p", r.getPTwo());
        ret.setR("p_l", r.getPLower());
        ret.setR("p_u", r.getPUpper());
        ret.setR("level", 100 * r.getLevel());
    }

    private static Finding finding(Finding.Kind kind, ParsedCommand cmd, String by, TTestResult r) {
        return new Finding(kind, cmd.getRawCommand())
                .with("var", r.getVarName()).with("by", by == null ? "" : by)
                .with("group1", r.getGroup1Label()).with("group2", r.isTwoSample() ? r.getGroup2Label() : "")
                .with("n1", r.getN1()).with("n2", r.getN2())
                .with("mean1", r.getMean1()).with("mean2", r.getMean2())
                .with("sd1", r.getSd1()).with("sd2", r.getSd2())
                .with("hypothesis", r.getHypothesizedMean())
                .with("diff", r.getDiff()).with("low", r.getDiffCiLow()).with("high", r.getDiffCiHigh())
                .with("sdDiff", r.getSeDiff() * Math.sqrt(r.getN1()))
                .with("level", r.getLevel()).with("p", r.getPTwo());
    }
}
