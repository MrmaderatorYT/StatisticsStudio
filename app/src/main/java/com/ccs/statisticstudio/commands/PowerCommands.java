package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.general;
import static com.ccs.statisticstudio.commands.CommandTools.number;
import static com.ccs.statisticstudio.commands.CommandTools.numlist;
import static com.ccs.statisticstudio.commands.CommandTools.paragraph;
import static com.ccs.statisticstudio.commands.CommandTools.table;

import com.ccs.statisticstudio.engine.PowerAnalysis;
import com.ccs.statisticstudio.engine.PowerAnalysis.Design;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code power} and {@code ciwidth}: how many observations a study needs, before it is run.
 *
 * <p>{@code power} answers whichever of three questions is left open: the sample for a given
 * power, the power of a given sample, or the smallest effect a given sample can detect.
 */
public final class PowerCommands {

    private static final String POWER_TITLE = "Estimated power";
    private static final String MARGIN_TITLE = "Margin of error";

    private static final String POWER_SYNTAX = "syntax: power method values [, power(numlist) n(numlist) options]\n"
            + "        methods: onemean twomeans pairedmeans oneproportion twoproportions\n"
            + "                 onecorrelation oneway logrank\nr(198);";
    private static final String WIDTH_SYNTAX = "syntax: ciwidth onemean, width(numlist) [sd(#)]\n"
            + "        ciwidth oneproportion [#], width(numlist) [population(#)]\nr(198);";

    private PowerCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "power":
                new Study(cmd).run(context);
                return true;
            case "ciwidth":
                handleWidth(cmd, context);
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ power

    /** One {@code power} command: its method, the numbers given and what is left to find. */
    private static final class Study {
        final ParsedCommand cmd;
        final String method;
        final double[] values;
        final double[] alphas;
        final double[] powers;
        final boolean oneSided;
        final double ratio;
        /** Total sample sizes, or null when they are to be found. */
        final double[] totals;
        /** Whether the first group's size was given rather than the total. */
        final boolean firstGroup;
        /** The effect is unknown: n() and power() are both given and one value is missing. */
        final boolean findEffect;
        final Map<String, Double> parameters = new LinkedHashMap<>();

        Study(ParsedCommand cmd) {
            this.cmd = cmd;
            List<String> tokens = new ArrayList<>(cmd.getVarList());
            if (tokens.isEmpty()) throw new IllegalArgumentException(POWER_SYNTAX);
            method = tokens.remove(0).toLowerCase(Locale.ROOT);
            values = new double[tokens.size()];
            for (int i = 0; i < values.length; i++) values[i] = parse(tokens.get(i));
            alphas = option("alpha", 0.05);
            powers = option("power", 0.8);
            for (double a : alphas) requireShare("alpha", a);
            for (double p : powers) requireShare("power", p);
            oneSided = cmd.hasOption("onesided");
            double n1 = number(cmd, "n1", Double.NaN);
            double n2 = number(cmd, "n2", Double.NaN);
            boolean both = !Double.isNaN(n1) && !Double.isNaN(n2);
            ratio = both ? n2 / n1 : number(cmd, "nratio", 1);
            if (!(ratio > 0)) throw new IllegalArgumentException("nratio() must be positive\nr(198);");
            firstGroup = !Double.isNaN(n1);
            if (firstGroup) totals = new double[]{n1};
            else if (!Double.isNaN(n2)) totals = new double[]{n2 / ratio};
            else if (cmd.getOptionValue("n") != null) totals = numlist(cmd.getOptionValue("n"), "n");
            else totals = null;
            findEffect = totals != null && cmd.getOptionValue("power") != null;
        }

        private double[] option(String name, double fallback) {
            String v = cmd.getOptionValue(name);
            return v == null ? new double[]{fallback} : numlist(v, name);
        }

        /** Checks the count of values on the command line; the last one may be left to find. */
        private void expect(int count, String names) {
            int want = findEffect ? count - 1 : count;
            if (values.length == want) return;
            throw new IllegalArgumentException(findEffect
                    ? "with both n() and power() the effect is computed; leave out the last of: " + names + "\nr(198);"
                    : "power " + method + " requires " + names + "\nr(198);");
        }

        /** The design with this effect, which is the last value or, for f, the option. */
        private Design design(double effect, double alpha) {
            switch (method) {
                case "onemean":
                    return PowerAnalysis.oneMean((effect - values[0]) / sd("sd"), alpha, oneSided);
                case "twomeans": {
                    double sd = sd("sd");
                    return PowerAnalysis.twoMeans(effect - values[0], number(cmd, "sd1", sd), number(cmd, "sd2", sd),
                            alpha, oneSided);
                }
                case "pairedmeans":
                    return PowerAnalysis.oneMean((effect - values[0]) / sdOfChanges(), alpha, oneSided);
                case "oneproportion":
                    return PowerAnalysis.oneProportion(values[0], effect, alpha, oneSided);
                case "twoproportions":
                    return PowerAnalysis.twoProportions(values[0], effect, alpha, oneSided);
                case "onecorrelation":
                    return PowerAnalysis.correlation(values[0], effect, alpha, oneSided);
                case "logrank":
                    return PowerAnalysis.logrank(values[0], effect, alpha, oneSided);
                case "oneway":
                    return PowerAnalysis.means(means(effect), values.length > 0 ? number(cmd, "varerror", 1) : 1, alpha);
                default:
                    throw new IllegalArgumentException(POWER_SYNTAX);
            }
        }

        private double sd(String name) {
            double sd = number(cmd, name, 1);
            if (!(sd > 0)) throw new IllegalArgumentException(name + "() must be positive\nr(198);");
            return sd;
        }

        private double sdOfChanges() {
            if (cmd.getOptionValue("sddiff") != null) return sd("sddiff");
            String corr = cmd.getOptionValue("corr");
            if (corr == null) {
                throw new IllegalArgumentException("sddiff(), the standard deviation of the changes, or corr(), "
                        + "the correlation of the two measurements, is required\nr(198);");
            }
            double r = number(cmd, "corr", 0);
            if (!(r > -1 && r < 1)) throw new IllegalArgumentException("corr() must be between -1 and 1\nr(198);");
            double sd = sd("sd");
            double sd1 = number(cmd, "sd1", sd);
            double sd2 = number(cmd, "sd2", sd);
            return Math.sqrt(sd1 * sd1 + sd2 * sd2 - 2 * r * sd1 * sd2);
        }

        /** Group means as given, or two opposite ones among zeros that amount to Cohen's f. */
        private double[] means(double f) {
            if (values.length > 0) return values;
            int k = CommandTools.bounded(cmd, "ngroups", 3, 2, 100);
            double[] m = new double[k];
            m[0] = -f * Math.sqrt(k / 2.0);
            m[k - 1] = -m[0];
            return m;
        }

        /** The given effect: the last value, or f for oneway. */
        private double effect() {
            if (method.equals("oneway")) return number(cmd, "f", Double.NaN);
            return values[values.length - 1];
        }

        private void check() {
            switch (method) {
                case "onemean":
                    expect(2, "m0 and ma");
                    parameters.put("sd", sd("sd"));
                    break;
                case "twomeans":
                    expect(2, "m1 and m2");
                    parameters.put("sd1", number(cmd, "sd1", sd("sd")));
                    parameters.put("sd2", number(cmd, "sd2", sd("sd")));
                    break;
                case "pairedmeans":
                    expect(2, "the mean before and the mean after");
                    parameters.put("sd of changes", sdOfChanges());
                    break;
                case "oneproportion":
                    expect(2, "p0 and pa");
                    for (double v : values) requireShare("a proportion", v);
                    break;
                case "twoproportions":
                    expect(2, "p1 and p2");
                    for (double v : values) requireShare("a proportion", v);
                    break;
                case "logrank":
                    expect(2, "the shares surviving to the end in the two groups");
                    for (double v : values) requireShare("a share", v);
                    break;
                case "onecorrelation":
                    expect(2, "r0 and ra");
                    for (double v : values) {
                        if (!(v > -1 && v < 1)) {
                            throw new IllegalArgumentException("a correlation must be between -1 and 1\nr(198);");
                        }
                    }
                    break;
                case "oneway":
                    if (oneSided) throw new IllegalArgumentException("onesided makes no sense for oneway\nr(198);");
                    boolean f = cmd.getOptionValue("f") != null;
                    if (values.length == 1 || values.length > 0 && (f || findEffect)
                            || values.length == 0 && f == findEffect) {
                        throw new IllegalArgumentException(findEffect
                                ? "with both n() and power() the effect is computed; give only ngroups()\nr(198);"
                                : "power oneway requires the group means with varerror(), or ngroups() and f()\nr(198);");
                    }
                    if (values.length > 0) parameters.put("error variance", number(cmd, "varerror", 1));
                    break;
                default:
                    throw new IllegalArgumentException(POWER_SYNTAX);
            }
            if (!findEffect && design(effect(), 0.05).groups() > 0 && noEffect()) {
                throw new IllegalArgumentException("the values are equal, so there is no effect to detect\nr(198);");
            }
        }

        private boolean noEffect() {
            if (method.equals("oneway")) {
                double[] m = means(effect());
                for (double v : m) if (v != m[0]) return false;
                return true;
            }
            return values[0] == values[1];
        }

        void run(ExecutionContext context) {
            check();
            List<Row> rows = new ArrayList<>();
            for (double alpha : alphas) {
                if (findEffect) {
                    for (double n : totals) for (double p : powers) rows.add(detect(alpha, p, n));
                } else if (totals != null) {
                    for (double n : totals) rows.add(ofSample(alpha, n));
                } else {
                    for (double p : powers) rows.add(forPower(alpha, p));
                }
            }
            context.log(describe(context, rows));
            publish(context, rows.get(0));
            if (cmd.hasOption("graph")) GraphCommands.show(context, graph(rows));
        }

        private int first(double given, Design d) {
            double n1 = firstGroup || d.groups() == 1 ? given
                    : method.equals("oneway") ? given / d.groups() : given / (1 + ratio);
            int n = (int) Math.floor(n1 + 1e-9);
            if (n < d.minimum() || n > PowerAnalysis.MAX_N) {
                throw new IllegalArgumentException("the sample size " + general(given) + " is out of range\nr(198);");
            }
            return n;
        }

        private Row ofSample(double alpha, double n) {
            Row r = new Row(alpha);
            r.effect = effect();
            Design d = design(r.effect, alpha);
            // A total that does not divide evenly gives the remainder to the second group.
            int n1 = first(n, d);
            r.sizes = PowerAnalysis.sizes(d.groups(), n1, ratio);
            if (!firstGroup && d.groups() == 2) r.sizes[1] = (int) Math.max(d.minimum(), Math.round(n) - n1);
            r.power = d.power(r.sizes);
            return r;
        }

        private Row forPower(double alpha, double power) {
            Row r = new Row(alpha);
            r.effect = effect();
            Design d = design(r.effect, alpha);
            int n1 = PowerAnalysis.sampleSize(d, power, ratio);
            if (n1 < 0) {
                throw new IllegalArgumentException("the effect is too small: more than "
                        + String.format(Locale.US, "%,d", PowerAnalysis.MAX_N) + " observations would be needed\nr(498);");
            }
            r.sizes = PowerAnalysis.sizes(d.groups(), n1, ratio);
            r.power = d.power(r.sizes);
            return r;
        }

        private Row detect(double alpha, double power, double n) {
            Row r = new Row(alpha);
            int n1 = first(n, design(method.equals("oneway") ? 1 : values[0], alpha));
            double from = method.equals("oneway") ? 0 : values[0];
            double to = Double.POSITIVE_INFINITY;
            if (method.endsWith("proportion") || method.endsWith("proportions") || method.equals("logrank")
                    || method.equals("onecorrelation")) {
                to = 1 - 1e-9;
            }
            r.effect = PowerAnalysis.detectable(e -> PowerAnalysis.power(design(e, alpha), n1, ratio), power, from, to);
            if (Double.isNaN(r.effect)) {
                throw new IllegalArgumentException("no effect in the possible range reaches this power with "
                        + general(n) + " observations\nr(498);");
            }
            Design d = design(r.effect, alpha);
            r.sizes = PowerAnalysis.sizes(d.groups(), n1, ratio);
            r.power = d.power(r.sizes);
            return r;
        }

        // -------------------------------------------------------------- output

        private String title() {
            switch (method) {
                case "onemean": return "a one-sample mean test (t test)";
                case "twomeans": return "a two-sample means test (t test)";
                case "pairedmeans": return "a paired-means test (t test)";
                case "oneproportion": return "a one-sample proportion test (score z test)";
                case "twoproportions": return "a two-sample proportions test (chi-squared)";
                case "onecorrelation": return "a one-sample correlation test (Fisher's z)";
                case "logrank": return "two survivor functions (log-rank test, Freedman)";
                default: return "one-way analysis of variance (F test)";
            }
        }

        private String[] names() {
            switch (method) {
                case "onemean": return new String[]{"m0", "ma"};
                case "oneproportion": return new String[]{"p0", "pa"};
                case "twoproportions": return new String[]{"p1", "p2"};
                case "onecorrelation": return new String[]{"r0", "ra"};
                case "logrank": return new String[]{"s1", "s2"};
                default: return new String[]{"m1", "m2"};
            }
        }

        /** The effect as a difference, and standardized where there is a standard deviation. */
        private Map<String, Double> effectSizes(double effect) {
            Map<String, Double> out = new LinkedHashMap<>();
            switch (method) {
                case "onemean":
                    out.put("Cohen's d", (effect - values[0]) / sd("sd"));
                    break;
                case "pairedmeans":
                    out.put("d of the changes", (effect - values[0]) / sdOfChanges());
                    break;
                case "twomeans": {
                    double s1 = parameters.get("sd1");
                    double s2 = parameters.get("sd2");
                    out.put("Cohen's d", (effect - values[0]) / Math.sqrt((s1 * s1 + s2 * s2) / 2));
                    break;
                }
                case "logrank":
                    out.put("hazard ratio", Math.log(effect) / Math.log(values[0]));
                    break;
                case "oneway":
                    out.put("Cohen's f", cohensF(effect));
                    break;
                default:
                    out.put("difference", effect - values[0]);
            }
            return out;
        }

        private double cohensF(double effect) {
            double[] m = means(effect);
            double mean = Arrays.stream(m).average().orElse(0);
            double ss = 0;
            for (double v : m) ss += (v - mean) * (v - mean);
            return Math.sqrt(ss / m.length / (values.length > 0 ? number(cmd, "varerror", 1) : 1));
        }

        private String describe(ExecutionContext context, List<Row> rows) {
            String found = findEffect ? "Smallest detectable effect" : totals != null ? "Estimated power"
                    : "Estimated sample size";
            StringBuilder sb = new StringBuilder("\n" + paragraph(context, found + " for " + title()));
            sb.append(oneSided ? "One-sided test\n\n" : "\n");
            Row r = rows.get(0);
            boolean single = rows.size() == 1;
            if (single) {
                sb.append(line("alpha", r.alpha));
                if (totals == null) sb.append(line("power wanted", powers[0]));
            }
            if (!method.equals("oneway")) {
                sb.append(line(names()[0], values[0]));
                if (!findEffect) sb.append(line(names()[1], effect()));
            } else if (values.length > 0) {
                for (int i = 0; i < values.length; i++) sb.append(line("m" + (i + 1), values[i]));
            } else {
                sb.append(line("groups", means(1).length));
            }
            parameters.forEach((name, v) -> sb.append(line(name, v)));
            if (!findEffect) effectSizes(r.effect).forEach((name, v) -> sb.append(line(name, v)));
            sb.append('\n');
            if (single) {
                if (findEffect) {
                    if (!method.equals("oneway")) sb.append(line(names()[1], r.effect));
                    effectSizes(r.effect).forEach((name, v) -> sb.append(line(name, v)));
                }
                sb.append(line("N", r.total()));
                if (r.sizes.length == 2) {
                    sb.append(line("N1", r.sizes[0])).append(line("N2", r.sizes[1]));
                } else if (r.sizes.length > 2) {
                    sb.append(line("N per group", r.sizes[0]));
                }
                sb.append(line("power", r.power));
            } else {
                sb.append(rowTable(rows));
            }
            if (method.equals("logrank")) {
                double events = 0;
                double[] s = {values[0], r.effect};
                for (int g = 0; g < 2; g++) events += r.sizes[g] * (1 - s[g]);
                sb.append(line("events expected", Math.ceil(events)));
            }
            return sb.toString();
        }

        private String rowTable(List<Row> rows) {
            boolean groups = rows.get(0).sizes.length > 1;
            List<String> head = new ArrayList<>(Arrays.asList("alpha", "power", "N"));
            if (groups) head.add("N1");
            if (groups && rows.get(0).sizes.length == 2) head.add("N2");
            String effect = effectSizes(rows.get(0).effect).keySet().iterator().next();
            if (findEffect && !method.equals("oneway")) head.add(names()[1]);
            head.add(effect);
            List<String[]> cells = new ArrayList<>();
            for (Row r : rows) {
                List<String> c = new ArrayList<>(Arrays.asList(general(r.alpha),
                        String.format(Locale.US, "%.4f", r.power), String.valueOf((long) r.total())));
                if (groups) c.add(String.valueOf(r.sizes[0]));
                if (groups && r.sizes.length == 2) c.add(String.valueOf(r.sizes[1]));
                if (findEffect && !method.equals("oneway")) c.add(general(r.effect));
                c.add(String.format(Locale.US, "%.4f", effectSizes(r.effect).get(effect)));
                cells.add(c.toArray(new String[0]));
            }
            return table(head, cells, false);
        }

        private void publish(ExecutionContext context, Row r) {
            ReturnContext ret = context.getReturns();
            ret.clearR();
            ret.setR("alpha", r.alpha);
            ret.setR("power", r.power);
            ret.setR("N", r.total());
            if (r.sizes.length > 1) {
                ret.setR("N1", r.sizes[0]);
                ret.setR("N2", r.sizes[1]);
            }
            double delta = effectSizes(r.effect).values().iterator().next();
            ret.setR("delta", delta);
            if (findEffect) ret.setR("effect", r.effect);
            Explain.remember(context, new Finding(Finding.Kind.SAMPLE_SIZE, cmd.getRawCommand())
                    .with("mode", findEffect ? "effect" : totals != null ? "power" : "n")
                    .with("method", method).with("alpha", r.alpha).with("power", r.power)
                    .with("wanted", powers[0]).with("n", r.total()).with("groups", r.sizes.length)
                    .with("n1", r.sizes[0]).with("delta", delta).with("effect", r.effect)
                    .with("first", values.length > 0 ? values[0] : Double.NaN));
        }

        /** Power against the sample size, one line per significance level. */
        private GraphSpec graph(List<Row> rows) {
            Row last = rows.get(0);
            for (Row r : rows) if (r.total() > last.total()) last = r;
            GraphSpec spec = new GraphSpec().setTitle(GraphText.of(POWER_TITLE)).setSubtitle(GraphText.of(title()))
                    .setXTitle(GraphText.of("Total sample size")).setYTitle(GraphText.of("Power"));
            double target = findEffect || totals == null ? powers[powers.length - 1] : 0.8;
            double maxN = last.total() * 1.6;
            double minN = Double.MAX_VALUE;
            int series = 0;
            for (double alpha : alphas) {
                Design d = design(last.effect, alpha);
                int per = d.groups();
                double share = per == 2 ? 1 + ratio : per;
                int from = Math.max(d.minimum(), 2);
                int to = Math.max(from + 5, (int) Math.ceil(maxN / share));
                int points = Math.min(80, to - from + 1);
                double[] x = new double[points];
                double[] y = new double[points];
                for (int i = 0; i < points; i++) {
                    int[] n = PowerAnalysis.sizes(per, from + (int) Math.round((to - from) * (double) i / (points - 1)), ratio);
                    for (int v : n) x[i] += v;
                    y[i] = d.power(n);
                }
                minN = Math.min(minN, x[0]);
                maxN = Math.max(maxN, x[points - 1]);
                GraphLayer line = new GraphLayer(GraphLayer.Kind.LINE, "alpha = " + general(alpha), "");
                line.setData(x, y);
                line.setColorIndex(series++);
                spec.addLayer(line);
                line.setLegendLabel(GraphText.format("alpha = %s", general(alpha)));
            }
            GraphLayer goal = new GraphLayer(GraphLayer.Kind.LINE, "target", "");
            goal.setData(new double[]{minN, maxN}, new double[]{target, target});
            goal.setColorIndex(series++);
            goal.setLineWidth(goal.getLineWidth() * 0.6f);
            spec.addLayer(goal);
            goal.setLegendLabel(GraphText.format("power = %s", general(target)));
            GraphLayer marks = new GraphLayer(GraphLayer.Kind.SCATTER, "solutions", "");
            double[] mx = new double[rows.size()];
            double[] my = new double[rows.size()];
            for (int i = 0; i < mx.length; i++) {
                mx[i] = rows.get(i).total();
                my[i] = rows.get(i).power;
            }
            marks.setData(mx, my);
            marks.setColorIndex(series);
            spec.addLayer(marks);
            marks.setLegendLabel(rows.size() == 1 ? "N = " + (long) rows.get(0).total() : GraphText.of("requested"));
            spec.setRanges(minN, maxN, 0, 1.02);
            GraphCommands.applyOptions(cmd, spec);
            return spec;
        }
    }

    /** One line of results. */
    private static final class Row {
        final double alpha;
        double power;
        double effect;
        int[] sizes;

        Row(double alpha) {
            this.alpha = alpha;
        }

        double total() {
            double n = 0;
            for (int v : sizes) n += v;
            return n;
        }
    }

    private static String line(String name, double v) {
        String s = v == Math.rint(v) && Math.abs(v) >= 1 && !name.equals("power")
                ? String.format(Locale.US, "%.0f", v) : String.format(Locale.US, "%.4f", v);
        return String.format(Locale.US, "%18s = %12s\n", name, s);
    }

    private static void requireShare(String name, double v) {
        if (!(v > 0 && v < 1)) throw new IllegalArgumentException(name + " must be between 0 and 1\nr(198);");
    }

    private static double parse(String s) {
        try {
            double v = Double.parseDouble(s);
            if (!Double.isNaN(v) && !Double.isInfinite(v)) return v;
        } catch (NumberFormatException notANumber) {
            // Reported below.
        }
        throw new IllegalArgumentException("'" + s + "' found where number expected\nr(198);");
    }

    // ------------------------------------------------------------------ ciwidth

    private static void handleWidth(ParsedCommand cmd, ExecutionContext context) {
        List<String> tokens = cmd.getVarList();
        String method = tokens.isEmpty() ? "" : tokens.get(0).toLowerCase(Locale.ROOT);
        boolean share = method.equals("oneproportion");
        if (!share && !method.equals("onemean") || tokens.size() > (share ? 2 : 1)) {
            throw new IllegalArgumentException(WIDTH_SYNTAX);
        }
        String widthText = cmd.getOptionValue("width");
        String nText = cmd.getOptionValue("n");
        if (widthText == null == (nText == null)) {
            throw new IllegalArgumentException("one of width() and n() is required\nr(198);");
        }
        double level = NonparamCommands.level(cmd) / 100;
        // Half is the share about which a sample says least, so it is the safe assumption.
        double p = tokens.size() == 2 ? parse(tokens.get(1)) : 0.5;
        requireShare("a proportion", p);
        double sd = number(cmd, "sd", 1);
        if (!(sd > 0)) throw new IllegalArgumentException("sd() must be positive\nr(198);");
        double population = number(cmd, "population", Double.NaN);
        if (!Double.isNaN(population) && (!share || population < 2)) {
            throw new IllegalArgumentException(share ? "population() must be at least 2\nr(198);"
                    : "population() is allowed only with oneproportion\nr(198);");
        }
        double[] given = numlist(widthText != null ? widthText : nText, widthText != null ? "width" : "n");
        double[] n = new double[given.length];
        double[] margin = new double[given.length];
        for (int i = 0; i < given.length; i++) {
            if (widthText != null) {
                margin[i] = given[i] / 2;
                if (!(margin[i] > 0) || share && margin[i] >= 0.5) {
                    throw new IllegalArgumentException("width() must be positive"
                            + (share ? " and below 1" : "") + "\nr(198);");
                }
                n[i] = share ? PowerAnalysis.sampleForShare(p, margin[i], level, population)
                        : PowerAnalysis.sampleForMean(sd, margin[i], level);
                if (n[i] < 0) throw new IllegalArgumentException("the interval is too narrow to reach\nr(498);");
            } else {
                n[i] = Math.floor(given[i]);
                if (n[i] < 2 || n[i] > population) {
                    throw new IllegalArgumentException("n() is out of range\nr(198);");
                }
            }
            margin[i] = marginOf(share, p, sd, n[i], level, population);
        }

        String percent = NonparamCommands.fmtLevel(Math.round(1e6 * level) / 1e4);
        StringBuilder sb = new StringBuilder("\n" + paragraph(context, "Precision of a " + percent
                + "% confidence interval for " + (share ? "a proportion" : "a mean")) + "\n");
        sb.append(share ? line("proportion", p) : line("sd", sd));
        if (!Double.isNaN(population)) sb.append(line("population", population));
        sb.append('\n');
        List<String[]> rows = new ArrayList<>();
        for (int i = 0; i < n.length; i++) {
            rows.add(new String[]{String.valueOf((long) n[i]), String.format(Locale.US, "%.4f", 2 * margin[i]),
                    share ? String.format(Locale.US, "+/- %.2f points", 100 * margin[i])
                            : "+/- " + general(margin[i])});
        }
        sb.append(table(Arrays.asList("N", "Width", "Margin of error"), rows, false));
        context.log(sb.toString());

        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("N", n[0]);
        ret.setR("width", 2 * margin[0]);
        ret.setR("level", 100 * level);
        Explain.remember(context, new Finding(Finding.Kind.SAMPLE_SIZE, cmd.getRawCommand())
                .with("mode", "width").with("method", method).with("n", n[0]).with("margin", margin[0])
                .with("level", level).with("population", population).with("p", p));
        if (cmd.hasOption("graph")) GraphCommands.show(context, marginGraph(cmd, share, p, sd, level, population, n, margin));
    }

    private static double marginOf(boolean share, double p, double sd, double n, double level, double population) {
        return share ? PowerAnalysis.shareMargin(p, n, level, population)
                : PowerAnalysis.meanMargin(sd, (int) n, level);
    }

    private static GraphSpec marginGraph(ParsedCommand cmd, boolean share, double p, double sd, double level,
                                         double population, double[] n, double[] margin) {
        double last = 0;
        double first = Double.MAX_VALUE;
        for (double v : n) {
            last = Math.max(last, v);
            first = Math.min(first, v);
        }
        double to = Double.isNaN(population) ? last * 2 : Math.min(population, last * 2);
        double from = Math.max(share ? 5 : 3, Math.min(first, to / 25));
        if (to <= from) to = from + 1;
        double scale = share ? 100 : 1;
        double[] x = new double[80];
        double[] y = new double[80];
        for (int i = 0; i < x.length; i++) {
            x[i] = Math.rint(from + (to - from) * i / (x.length - 1.0));
            y[i] = scale * marginOf(share, p, sd, x[i], level, population);
        }
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(MARGIN_TITLE)).setXTitle(GraphText.of("Sample size"))
                .setYTitle(GraphText.of(share ? "Percentage points either way" : "Units either way"));
        GraphLayer line = new GraphLayer(GraphLayer.Kind.LINE, "margin", "");
        line.setData(x, y);
        line.setColorIndex(0);
        spec.addLayer(line);
        line.setLegendLabel(GraphText.of("margin of error"));
        GraphLayer marks = new GraphLayer(GraphLayer.Kind.SCATTER, "requested", "");
        double[] my = new double[margin.length];
        for (int i = 0; i < my.length; i++) my[i] = scale * margin[i];
        marks.setData(n.clone(), my);
        marks.setColorIndex(1);
        spec.addLayer(marks);
        marks.setLegendLabel(n.length == 1 ? "N = " + (long) n[0] : GraphText.of("requested"));
        spec.setRanges(0, to * 1.02, 0, 1.06 * Math.max(y[0], my[0]));
        GraphCommands.applyOptions(cmd, spec);
        return spec;
    }
}
