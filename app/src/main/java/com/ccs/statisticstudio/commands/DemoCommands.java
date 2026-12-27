package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.bounded;
import static com.ccs.statisticstudio.commands.CommandTools.general;
import static com.ccs.statisticstudio.commands.CommandTools.number;
import static com.ccs.statisticstudio.commands.CommandTools.numlist;
import static com.ccs.statisticstudio.commands.CommandTools.paragraph;
import static com.ccs.statisticstudio.commands.CommandTools.seed;
import static com.ccs.statisticstudio.commands.CommandTools.table;

import com.ccs.statisticstudio.engine.Distributions;
import com.ccs.statisticstudio.engine.JavaStatEngine;
import com.ccs.statisticstudio.engine.PowerAnalysis;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.graph.StudyPainters;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * {@code demo}: ideas of statistics shown by drawing many samples, from a made-up population
 * or from the values of a variable taken as one.
 */
public final class DemoCommands {

    private static final String CI_TITLE = "Confidence intervals of repeated samples";
    private static final String SIZE_TITLE = "Larger samples, narrower intervals";
    private static final String CLT_TITLE = "Averages of samples";
    private static final String LLN_TITLE = "Share of successes as trials accumulate";
    private static final String P_TITLE = "P-values of repeated studies";
    private static final String SAMPLE_SIZE = "Sample size";

    private static final String SYNTAX = "syntax: demo ci [varname] [, n(#) reps(#) level(#)]\n"
            + "        demo size [varname] [, n(numlist) level(#)]\n"
            + "        demo clt [varname] [, n(numlist) reps(#)]\n"
            + "        demo lln [, p(#) n(#)]\n"
            + "        demo pvalue [, effect(#) n(#) reps(#)]\nr(198);";

    private DemoCommands() {
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "demo":
                handleDemo(cmd, context);
                return true;
            default:
                return false;
        }
    }

    private static void handleDemo(ParsedCommand cmd, ExecutionContext context) {
        List<String> vars = cmd.getVarList();
        String what = vars.isEmpty() ? "" : vars.get(0).toLowerCase(Locale.ROOT);
        boolean takesVariable = what.equals("ci") || what.equals("size") || what.equals("clt");
        if (vars.size() > (takesVariable ? 2 : 1)) throw new IllegalArgumentException(SYNTAX);
        String var = vars.size() == 2 ? vars.get(1) : null;
        Random random = new Random(seed(cmd));
        switch (what) {
            case "ci":
                intervals(cmd, context, population(context, var, false), random);
                return;
            case "size":
                size(cmd, context, population(context, var, false), random);
                return;
            case "clt":
                averages(cmd, context, population(context, var, true), random);
                return;
            case "lln":
                trials(cmd, context, random);
                return;
            case "pvalue":
            case "p":
                pValues(cmd, context, random);
                return;
            default:
                throw new IllegalArgumentException(SYNTAX);
        }
    }

    // ------------------------------------------------------------------ populations

    /** What samples are drawn from. */
    private abstract static class Population {
        String name;
        /** The same, as the subtitle of a graph. */
        String drawnName;
        double mean;
        double sd;

        abstract double draw(Random random);
    }

    private static Population population(ExecutionContext context, String var, boolean skewed) {
        if (var != null) {
            double[] v = NonparamCommands.values(NonparamCommands.numeric(GraphCommands.requireData(context), var),
                    NonparamCommands.allRows(context.getActiveDataFrame()));
            if (v.length < 2) throw new IllegalArgumentException("insufficient observations\nr(2001);");
            Population p = new Population() {
                @Override
                double draw(Random random) {
                    return v[random.nextInt(v.length)];
                }
            };
            p.name = "the " + v.length + " values of " + var;
            p.drawnName = GraphText.format("from the %d values of %s", v.length, var);
            for (double x : v) p.mean += x / v.length;
            for (double x : v) p.sd += (x - p.mean) * (x - p.mean) / v.length;
            p.sd = Math.sqrt(p.sd);
            if (!(p.sd > 0)) throw new IllegalArgumentException(var + " does not vary\nr(459);");
            return p;
        }
        Population p = new Population() {
            @Override
            double draw(Random random) {
                return skewed ? -Math.log(1 - random.nextDouble()) : random.nextGaussian();
            }
        };
        p.name = skewed ? "a skewed population (exponential, mean 1)" : "a normal population (mean 0, SD 1)";
        p.drawnName = GraphText.of(skewed ? "from a skewed population (exponential, mean 1)"
                : "from a normal population (mean 0, SD 1)");
        p.mean = skewed ? 1 : 0;
        p.sd = 1;
        return p;
    }

    /** Mean and standard deviation of a sample. */
    private static double[] sample(Population p, int n, Random random) {
        double mean = 0;
        double m2 = 0;
        for (int i = 1; i <= n; i++) {
            double v = p.draw(random);
            double d = v - mean;
            mean += d / i;
            m2 += d * (v - mean);
        }
        return new double[]{mean, Math.sqrt(m2 / (n - 1))};
    }

    // ------------------------------------------------------------------ demo ci

    private static void intervals(ParsedCommand cmd, ExecutionContext context, Population p, Random random) {
        int n = bounded(cmd, "n", 20, 2, 100_000);
        int reps = bounded(cmd, "reps", 50, 5, 200);
        double level = NonparamCommands.level(cmd) / 100;
        double t = Distributions.invt(n - 1.0, 0.5 + level / 2);
        double[] mean = new double[reps];
        double[] low = new double[reps];
        double[] high = new double[reps];
        int hits = 0;
        double width = 0;
        for (int i = 0; i < reps; i++) {
            context.getInterrupt().check();
            double[] m = sample(p, n, random);
            double half = t * m[1] / Math.sqrt(n);
            mean[i] = m[0];
            low[i] = m[0] - half;
            high[i] = m[0] + half;
            width += 2 * half / reps;
            if (low[i] <= p.mean && p.mean <= high[i]) hits++;
        }
        String percent = NonparamCommands.fmtLevel(Math.round(1e6 * level) / 1e4);
        context.log("\n" + paragraph(context, reps + " samples of " + n + " from " + p.name)
                + String.format(Locale.US, "%nPopulation mean                      %s%n"
                        + "Intervals that contain it            %d of %d (%s)%n"
                        + "Promised in the long run             %s%%%n"
                        + "Average width of an interval         %s%n%n",
                general(p.mean), hits, reps, StudyPainters.share(hits, reps), percent,
                general(width))
                + paragraph(context, "Each sample gives its own interval. A single one either contains the population "
                + "mean or does not; " + percent + "% describes the method over many samples."));
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("reps", reps);
        ret.setR("covered", hits);
        ret.setR("coverage", (double) hits / reps);
        ret.setR("width", width);
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(CI_TITLE)).setXTitle(GraphText.format("Mean, with its %s%% interval", percent))
                .setYTitle(GraphText.of("Sample")).setSubtitle(GraphText.format("%d samples of %d", reps, n));
        spec.setPainter(new StudyPainters.Intervals(mean, low, high, p.mean,
                new String[]{GraphText.format("contains the population mean: %d", hits),
                        GraphText.format("misses it: %d", reps - hits)}));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    // ------------------------------------------------------------------ demo size

    private static void size(ParsedCommand cmd, ExecutionContext context, Population p, Random random) {
        String given = cmd.getOptionValue("n");
        double[] sizes = given == null ? new double[]{5, 10, 20, 40, 80, 160, 320, 640} : numlist(given, "n");
        double level = NonparamCommands.level(cmd) / 100;
        Arrays.sort(sizes);
        double largest = sizes[sizes.length - 1];
        if (sizes[0] < 2 || largest > 1_000_000) {
            throw new IllegalArgumentException("n() must be between 2 and 1000000\nr(198);");
        }
        List<String[]> rows = new ArrayList<>();
        double[] at = new double[sizes.length];
        double[] mean = new double[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            context.getInterrupt().check();
            int n = (int) sizes[i];
            double[] m = sample(p, n, random);
            at[i] = n;
            mean[i] = m[0];
            double half = PowerAnalysis.meanMargin(m[1], n, level);
            rows.add(new String[]{String.valueOf(n), general(m[0]), general(m[0] - half), general(m[0] + half),
                    general(PowerAnalysis.meanMargin(p.sd, n, level))});
        }
        context.log("\n" + paragraph(context, "One sample of each size from " + p.name) + "Population mean " + general(p.mean) + "\n\n"
                + table(Arrays.asList("n", "Sample mean", "From", "To", "Expected margin"), rows, false)
                + "\n" + paragraph(context, "Four times the sample makes the interval about half as wide."));
        double from = Math.max(2, sizes[0]);
        int points = 120;
        double[] x = new double[points];
        double[] y = new double[points];
        double[] low = new double[points];
        double[] high = new double[points];
        for (int i = 0; i < points; i++) {
            // Closer together where the band bends.
            double u = (double) i / (points - 1);
            x[i] = from + (largest - from) * u * u;
            double half = Distributions.invt(x[i] - 1, 0.5 + level / 2) * p.sd / Math.sqrt(x[i]);
            y[i] = p.mean;
            low[i] = p.mean - half;
            high[i] = p.mean + half;
        }
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(SIZE_TITLE)).setXTitle(GraphText.of(SAMPLE_SIZE)).setYTitle(GraphText.of("Mean"));
        GraphLayer band = new GraphLayer(GraphLayer.Kind.LFITCI, "mean", "");
        band.setData(new double[0], new double[0]);
        band.setFit(x, y);
        band.setConfidenceBand(low, high);
        band.setColorIndex(0);
        spec.addLayer(band);
        String percent = NonparamCommands.fmtLevel(Math.round(1e6 * level) / 1e4);
        band.setLegendLabel(GraphText.format("population mean and expected %s%% margin", percent));
        GraphLayer dots = new GraphLayer(GraphLayer.Kind.SCATTER, "means", "");
        dots.setData(at, mean);
        dots.setColorIndex(1);
        spec.addLayer(dots);
        dots.setLegendLabel(GraphText.of("means of samples"));
        double lo = low[0];
        double hi = high[0];
        for (double m : mean) {
            lo = Math.min(lo, m);
            hi = Math.max(hi, m);
        }
        double pad = 0.04 * (hi - lo);
        spec.setRanges(0, largest * 1.03, lo - pad, hi + pad);
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    // ------------------------------------------------------------------ demo clt

    private static void averages(ParsedCommand cmd, ExecutionContext context, Population p, Random random) {
        String given = cmd.getOptionValue("n");
        double[] sizes = given == null ? new double[]{1, 2, 10, 50} : numlist(given, "n");
        int reps = bounded(cmd, "reps", 2000, 100, 20_000);
        if (sizes.length > 6) throw new IllegalArgumentException("n() takes at most 6 sizes\nr(198);");
        double[][] means = new double[sizes.length][reps];
        String[] names = new String[sizes.length];
        List<String[]> rows = new ArrayList<>();
        double lo = Double.MAX_VALUE;
        double hi = -Double.MAX_VALUE;
        for (int k = 0; k < sizes.length; k++) {
            int n = (int) sizes[k];
            if (n < 1 || n > 10_000) throw new IllegalArgumentException("n() must be between 1 and 10000\nr(198);");
            double sum = 0;
            for (int i = 0; i < reps; i++) {
                context.getInterrupt().check();
                for (int j = 0; j < n; j++) means[k][i] += p.draw(random) / n;
                sum += means[k][i];
                lo = Math.min(lo, means[k][i]);
                hi = Math.max(hi, means[k][i]);
            }
            double ss = 0;
            for (double m : means[k]) ss += (m - sum / reps) * (m - sum / reps);
            double sd = Math.sqrt(ss / (reps - 1));
            names[k] = n == 1 ? GraphText.of("single values") : GraphText.format("means of %d", n);
            rows.add(new String[]{String.valueOf(n), general(sum / reps), general(sd), general(p.sd / Math.sqrt(n))});
        }
        context.log("\n" + paragraph(context, reps + " samples of each size from " + p.name) + "\n"
                + table(Arrays.asList("n", "Mean of means", "SD of means", "SD / sqrt(n)"), rows, false)
                + "\n" + paragraph(context, "Whatever the shape of single values, averages of more of them lie closer "
                + "to the population mean and look more and more like the normal curve."));
        // Rare extremes of single values would squeeze everything else into a corner.
        double[] first = means[0].clone();
        Arrays.sort(first);
        double low = Math.max(lo, first[(int) (0.002 * reps)] - 0.2 * p.sd);
        double high = Math.min(hi, first[(int) (0.998 * reps) - 1] + 0.2 * p.sd);
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(CLT_TITLE)).setSubtitle(p.drawnName).setXTitle(GraphText.of("Average"));
        spec.setPainter(new StudyPainters.Stacked(names, means, new double[]{low, high}));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    // ------------------------------------------------------------------ demo lln

    private static void trials(ParsedCommand cmd, ExecutionContext context, Random random) {
        int n = bounded(cmd, "n", 1000, 10, 1_000_000);
        double p = number(cmd, "p", 0.5);
        if (!(p > 0 && p < 1)) throw new IllegalArgumentException("p() must be between 0 and 1\nr(198);");
        int paths = 3;
        int points = Math.min(n, 400);
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(LLN_TITLE)).setXTitle(GraphText.of("Trials")).setYTitle(GraphText.of("Share of successes"));
        List<Integer> marks = new ArrayList<>();
        for (int m = 10; m < n; m *= 10) marks.add(m);
        marks.add(n);
        String[][] cells = new String[marks.size()][paths + 1];
        for (int r = 0; r < cells.length; r++) cells[r][0] = String.valueOf(marks.get(r));
        for (int k = 0; k < paths; k++) {
            double[] x = new double[points];
            double[] y = new double[points];
            int hits = 0;
            int at = 0;
            for (int i = 1; i <= n; i++) {
                context.getInterrupt().checkEvery(i);
                if (random.nextDouble() < p) hits++;
                double u = (double) (at + 1) / points;
                // Early trials move the share most, so they are drawn more densely.
                if (at < points && i >= Math.max(at + 1, Math.round(n * u * u))) {
                    x[at] = i;
                    y[at++] = (double) hits / i;
                }
                int row = marks.indexOf(i);
                if (row >= 0) cells[row][k + 1] = String.format(Locale.US, "%.4f", (double) hits / i);
            }
            GraphLayer line = new GraphLayer(GraphLayer.Kind.LINE, "series " + (k + 1), "");
            line.setData(Arrays.copyOf(x, at), Arrays.copyOf(y, at));
            line.setColorIndex(k);
            spec.addLayer(line);
            line.setLegendLabel(GraphText.format("series %d", k + 1));
        }
        GraphLayer truth = new GraphLayer(GraphLayer.Kind.LINE, "truth", "");
        truth.setData(new double[]{0, n}, new double[]{p, p});
        truth.setColorIndex(paths);
        truth.setLineWidth(truth.getLineWidth() * 0.6f);
        spec.addLayer(truth);
        truth.setLegendLabel(GraphText.format("probability %s", general(p)));
        spec.setRanges(0, n, 0, 1);
        context.log("\n" + paragraph(context, "Share of successes when each trial succeeds with probability "
                + general(p)) + "\n"
                + table(Arrays.asList("Trials", "Series 1", "Series 2", "Series 3"), Arrays.asList(cells), false)
                + "\n" + paragraph(context, "The share settles near the probability. Early luck is not paid back; "
                + "it is outnumbered by the trials that follow."));
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    // ------------------------------------------------------------------ demo pvalue

    private static void pValues(ParsedCommand cmd, ExecutionContext context, Random random) {
        int n = bounded(cmd, "n", 20, 2, 10_000);
        int reps = bounded(cmd, "reps", 2000, 100, 20_000);
        double effect = number(cmd, "effect", 0);
        int[] bins = new int[20];
        int below = 0;
        double df = 2.0 * n - 2;
        for (int i = 0; i < reps; i++) {
            context.getInterrupt().check();
            double[] a = normal(n, effect, random);
            double[] b = normal(n, 0, random);
            double se = Math.sqrt((a[1] * a[1] + b[1] * b[1]) / n);
            double p = JavaStatEngine.studentTPval((a[0] - b[0]) / se, df);
            bins[(int) Math.min(19, p * 20)]++;
            if (p < 0.05) below++;
        }
        double share = (double) below / reps;
        StringBuilder sb = new StringBuilder("\n").append(paragraph(context, reps
                + " studies, each comparing two groups of " + n + " with a t test")).append('\n');
        if (effect == 0) {
            sb.append("True difference between the groups       none\n");
            sb.append(String.format(Locale.US, "Studies with p < 0.05                    %d (%s)%n%n", below,
                    StudyPainters.share(below, reps)));
            sb.append(paragraph(context, "With nothing to find every p-value is equally likely, so about one study "
                    + "in twenty still looks significant. That is what the 5% level means."));
        } else {
            double power = PowerAnalysis.power(PowerAnalysis.twoMeans(effect, 1, 1, 0.05, false), n, 1);
            sb.append(String.format(Locale.US, "True difference between the groups       %s SD%n", general(effect)));
            sb.append(String.format(Locale.US, "Studies with p < 0.05                    %d (%s)%n", below,
                    StudyPainters.share(below, reps)));
            sb.append(String.format(Locale.US, "Power computed in advance                %.1f%%%n%n", 100 * power));
            sb.append(paragraph(context, "The difference is real in every study, yet "
                    + StudyPainters.share(reps - below, reps) + " of them miss it."));
        }
        context.log(sb.toString());
        ReturnContext ret = context.getReturns();
        ret.clearR();
        ret.setR("reps", reps);
        ret.setR("share", share);
        GraphSpec spec = new GraphSpec().setTitle(GraphText.of(P_TITLE)).setXTitle(GraphText.of("p-value")).setYTitle(GraphText.of("Percent of studies"))
                .setSubtitle(effect == 0 ? GraphText.of("no true difference")
                        : GraphText.format("true difference %s SD", general(effect)));
        double[] x = new double[19];
        double[] y = new double[19];
        double most = 0;
        for (int k = 0; k < 20; k++) {
            double v = 100.0 * bins[k] / reps;
            most = Math.max(most, v);
            if (k > 0) {
                x[k - 1] = 0.05 * k + 0.025;
                y[k - 1] = v;
            }
        }
        addBars(spec, new double[]{0.025}, new double[]{100.0 * bins[0] / reps}, 1, GraphText.of("p < 0.05"));
        addBars(spec, x, y, 0, GraphText.of("p of 0.05 or more"));
        spec.setRanges(0, 1, 0, most * 1.08);
        GraphCommands.applyOptions(cmd, spec);
        GraphCommands.show(context, spec);
    }

    private static void addBars(GraphSpec spec, double[] x, double[] y, int color, String name) {
        GraphLayer bars = new GraphLayer(GraphLayer.Kind.BAR, name, "");
        bars.setData(x, y);
        bars.setBarWidth(0.05);
        bars.setColorIndex(color);
        spec.addLayer(bars);
        bars.setLegendLabel(name);
    }

    private static double[] normal(int n, double mean, Random random) {
        double m = 0;
        double m2 = 0;
        for (int i = 1; i <= n; i++) {
            double v = mean + random.nextGaussian();
            double d = v - m;
            m += d / i;
            m2 += d * (v - m);
        }
        return new double[]{m, Math.sqrt(m2 / (n - 1))};
    }
}
