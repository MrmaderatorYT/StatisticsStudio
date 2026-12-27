package com.ccs.statisticstudio.graph;

import com.ccs.statisticstudio.engine.JavaStatEngine;
import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.engine.OlsCore;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a {@code twoway} command into a renderable {@link GraphSpec}.
 *
 * <p>Parses the parenthesised plot list, for example
 * <pre>
 *   twoway (scatter price weight) (lfitci price weight) (lfit price weight)
 * </pre>
 * pulling the data for each plot out of the active dataset and, for the fit layers,
 * estimating the regression that the curve represents.
 */
public final class TwowayBuilder {

    /** How many points a fitted curve or confidence band is sampled at. */
    private static final int FIT_SAMPLES = 60;

    private TwowayBuilder() {
    }

    /**
     * Splits the argument of a {@code twoway} command into its parenthesised plots.
     *
     * <p>A command without parentheses, such as {@code twoway scatter price weight}, is
     * treated as a single plot, matching Stata.
     */
    public static List<String> splitPlots(String argument) {
        List<String> plots = new ArrayList<>();
        if (argument == null) return plots;

        String s = argument.trim();
        if (s.isEmpty()) return plots;

        if (!s.startsWith("(")) {
            plots.add(s);
            return plots;
        }

        int depth = 0;
        int start = -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') {
                if (depth == 0) start = i + 1;
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0 && start >= 0) {
                    String piece = s.substring(start, i).trim();
                    if (!piece.isEmpty()) plots.add(piece);
                    start = -1;
                }
            }
        }
        return plots;
    }

    /**
     * Builds the graph.
     *
     * @param plots each element is one plot specification, e.g. {@code "lfit price weight"}
     */
    public static GraphSpec build(DataFrame df, List<String> plots) {
        GraphSpec spec = new GraphSpec();
        String firstY = null;
        String firstX = null;

        for (String plot : plots) {
            String[] tokens = plot.trim().split("\\s+");
            if (tokens.length < 3) {
                throw new IllegalArgumentException("plot \"" + plot
                        + "\" needs a plot type and two variables, e.g. scatter price weight\nr(198);");
            }

            GraphLayer.Kind kind = GraphLayer.Kind.parse(tokens[0]);
            if (kind == null) {
                throw new IllegalArgumentException("plot type " + tokens[0] + " is not supported by twoway\nr(198);");
            }

            String yVar = tokens[1];
            String xVar = tokens[2];
            if (firstY == null) {
                firstY = yVar;
                firstX = xVar;
            }

            spec.addLayer(buildLayer(df, kind, yVar, xVar));
        }

        if (spec.isEmpty()) {
            throw new IllegalArgumentException("twoway produced no plottable data\nr(2000);");
        }

        Series yS = df.getColumn(firstY);
        Series xS = df.getColumn(firstX);
        spec.setYTitle(yS != null ? yS.getMeta().getLabel() : firstY);
        spec.setXTitle(xS != null ? xS.getMeta().getLabel() : firstX);
        spec.setTitle(GraphText.format("%s vs %s", firstY, firstX));
        return spec;
    }

    /** Builds one layer, sorting the data by x where a joined line would otherwise zig-zag. */
    public static GraphLayer buildLayer(DataFrame df, GraphLayer.Kind kind, String yVar, String xVar) {
        Series yS = df.getColumn(yVar);
        Series xS = df.getColumn(xVar);
        if (yS == null) {
            throw new IllegalArgumentException("variable " + yVar + " not found\nr(111);");
        }
        if (xS == null) {
            throw new IllegalArgumentException("variable " + xVar + " not found\nr(111);");
        }

        int n = df.getRowCount();
        List<double[]> pairs = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double x = xS.getDouble(i);
            double y = yS.getDouble(i);
            if (StatMissingValue.isMissing(x) || StatMissingValue.isMissing(y)) continue;
            pairs.add(new double[]{x, y});
        }
        if (pairs.isEmpty()) {
            throw new IllegalArgumentException("no observations with non-missing " + yVar + " and " + xVar + "\nr(2000);");
        }

        // Fitted curves, lines and areas only make sense with x increasing.
        boolean sortByX = kind != GraphLayer.Kind.SCATTER;
        if (sortByX) {
            pairs.sort((a, b) -> Double.compare(a[0], b[0]));
        }

        double[] xs = new double[pairs.size()];
        double[] ys = new double[pairs.size()];
        for (int i = 0; i < pairs.size(); i++) {
            xs[i] = pairs.get(i)[0];
            ys[i] = pairs.get(i)[1];
        }

        GraphLayer layer = new GraphLayer(kind, yVar, xVar);
        layer.setLegendLabel(kind.isFit() ? fitLabel(kind) : yVar);

        if (kind.isFit()) {
            // A fit layer draws only its curve, so the raw points are not carried along;
            // they belong to whichever scatter layer the user stacked underneath.
            fitCurve(layer, kind, xs, ys);
        } else {
            layer.setData(xs, ys);
        }
        return layer;
    }

    private static String fitLabel(GraphLayer.Kind kind) {
        switch (kind) {
            case QFIT:
            case QFITCI:
                return GraphText.of("Quadratic fit");
            default:
                return GraphText.of("Fitted values");
        }
    }

    /**
     * Estimates the regression behind a fit layer and samples the fitted curve.
     *
     * <p>For the {@code ci} variants the band is the 95% confidence interval of the
     * <em>mean</em> prediction, {@code xhat +/- t * sqrt(x0' V x0)} — the interval Stata's
     * {@code lfitci} draws, not the wider prediction interval for a new observation.
     */
    private static void fitCurve(GraphLayer layer, GraphLayer.Kind kind, double[] xs, double[] ys) {
        boolean quadratic = (kind == GraphLayer.Kind.QFIT || kind == GraphLayer.Kind.QFITCI);
        int n = xs.length;
        int k = quadratic ? 2 : 1;

        if (n <= k + 1) {
            throw new IllegalArgumentException("too few observations to fit this curve\nr(2001);");
        }

        double[][] cols = new double[k][n];
        for (int i = 0; i < n; i++) {
            cols[0][i] = xs[i];
            if (quadratic) cols[1][i] = xs[i] * xs[i];
        }

        List<String> names = new ArrayList<>();
        names.add(layer.getXVar());
        if (quadratic) names.add(layer.getXVar() + "_sq");

        RegressionResult reg = OlsCore.fit(layer.getYVar(), names, cols, ys, new OlsCore.Options());
        double[] beta = reg.getCoefficients();
        double[][] v = reg.getCovMatrix();
        int p = beta.length;

        double lo = xs[0];
        double hi = xs[n - 1];
        double step = (hi - lo) / (FIT_SAMPLES - 1);

        double[] fx = new double[FIT_SAMPLES];
        double[] fy = new double[FIT_SAMPLES];
        double[] ciLow = new double[FIT_SAMPLES];
        double[] ciHigh = new double[FIT_SAMPLES];

        double tCrit = JavaStatEngine.studentTCrit(0.05, reg.getDfResidual());

        for (int i = 0; i < FIT_SAMPLES; i++) {
            double x = lo + i * step;
            // Regressor vector at x, with the intercept last to match the coefficient order.
            double[] x0 = new double[p];
            x0[0] = x;
            if (quadratic) x0[1] = x * x;
            x0[p - 1] = 1.0;

            double yHat = 0.0;
            for (int j = 0; j < p; j++) {
                yHat += beta[j] * x0[j];
            }

            fx[i] = x;
            fy[i] = yHat;

            if (kind.hasConfidenceBand()) {
                double varHat = LinAlg.quadraticForm(x0, v);
                double se = (varHat > 0) ? Math.sqrt(varHat) : 0.0;
                ciLow[i] = yHat - tCrit * se;
                ciHigh[i] = yHat + tCrit * se;
            }
        }

        layer.setFit(fx, fy);
        if (kind.hasConfidenceBand()) {
            layer.setConfidenceBand(ciLow, ciHigh);
        }
    }

    /** Renders {@code spec} as a standalone SVG document. */
    public static String toSvg(GraphSpec spec, GraphPalette palette, float width, float height) {
        SvgSurface surface = new SvgSurface(width, height);
        GraphRenderer.render(spec, surface, palette, width, height);
        return surface.toSvg();
    }
}
