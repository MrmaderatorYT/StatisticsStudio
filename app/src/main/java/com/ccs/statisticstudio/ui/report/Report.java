package com.ccs.statisticstudio.ui.report;

import com.ccs.statisticstudio.commands.Explain;
import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.ui.console.ConsoleEntry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * A report as a list of blocks, the same for every file format: for each chosen result its
 * command, its table or text, its graph and what it means.
 */
public final class Report {

    public enum Kind { TITLE, CAPTION, HEADING, SUBHEADING, BULLET, CODE, TABLE, GRAPH }

    /** One piece of a report. Only the field its kind needs is filled. */
    public static final class Block {
        public final Kind kind;
        public final String text;
        public final List<List<String>> table;
        public final GraphSpec graph;

        private Block(Kind kind, String text, List<List<String>> table, GraphSpec graph) {
            this.kind = kind;
            this.text = text;
            this.table = table;
            this.graph = graph;
        }
    }

    /** The words of the report that come from the interface. */
    public static final class Labels {
        public String variable = "Variable";
        public String coefficient = "Coefficient";
        public String stdError = "Std. err.";
        public String pValue = "p";
        /** With the level, as in "95% interval". */
        public String interval = "%s%% interval";
        public String baseLevel = "base level";
        public String observations = "Observations";
        public String graph = "Graph";
    }

    public final List<Block> blocks = new ArrayList<>();
    public final String title;

    private Report(String title) {
        this.title = title;
    }

    /** Whether a card of the console holds something a report can show. */
    public static boolean fits(ConsoleEntry e) {
        if (e.isBanner || e.command == null || e.hasError()) return false;
        String word = firstWord(e.command);
        // The explanation is added to the result it explains; help is not a result.
        if (word.equals("explain") || word.equals("help") || word.equals("h")) return false;
        return e.getEstimation() != null || e.hasGraph() || !e.getRawText().trim().isEmpty();
    }

    /** Whether the card is an analysis rather than a message about the data. */
    public static boolean isAnalysis(ConsoleEntry e) {
        return fits(e) && (e.getEstimation() != null || e.hasGraph() || e.getWords() != null);
    }

    private static String firstWord(String command) {
        return command.trim().split("[\\s,]+", 2)[0].toLowerCase(Locale.ROOT);
    }

    /**
     * @param graphs   finds the graph of a card; null when it cannot be drawn any more
     * @param explain  add the explanation in plain words where there is one
     */
    public static Report build(String title, String caption, List<ConsoleEntry> entries, boolean explain,
                               Labels labels, Function<ConsoleEntry, GraphSpec> graphs) {
        Report r = new Report(title);
        r.add(Kind.TITLE, title);
        if (caption != null && !caption.isEmpty()) r.add(Kind.CAPTION, caption);
        int n = 0;
        for (ConsoleEntry e : entries) {
            r.add(Kind.HEADING, (entries.size() > 1 ? ++n + ". " : "") + e.command);
            if (e.getEstimation() != null && !e.isShowRawText()) r.estimation(e.getEstimation(), labels);
            else r.code(e.getRawText());
            GraphSpec graph = e.hasGraph() ? graphs.apply(e) : null;
            if (graph != null && !graph.isEmpty()) {
                String name = graph.getTitle() == null || graph.getTitle().isEmpty() ? labels.graph : graph.getTitle();
                r.blocks.add(new Block(Kind.GRAPH, name, null, graph));
            }
            if (explain && e.getWords() != null) {
                for (Explain.Section s : e.getWords().sections()) {
                    r.add(Kind.SUBHEADING, s.title);
                    for (String line : s.lines) r.add(Kind.BULLET, line);
                }
            }
        }
        return r;
    }

    private void add(Kind kind, String text) {
        blocks.add(new Block(kind, text, null, null));
    }

    /** Fixed-width output without the blank lines around it. */
    private void code(String raw) {
        List<String> lines = new ArrayList<>(Arrays.asList(raw.split("\n")));
        while (!lines.isEmpty() && lines.get(0).trim().isEmpty()) lines.remove(0);
        while (!lines.isEmpty() && lines.get(lines.size() - 1).trim().isEmpty()) lines.remove(lines.size() - 1);
        for (int i = 0; i < lines.size(); i++) lines.set(i, lines.get(i).replaceAll("\\s+$", ""));
        if (!lines.isEmpty()) add(Kind.CODE, String.join("\n", lines));
    }

    private void estimation(RegressionResult r, Labels labels) {
        List<String> facts = new ArrayList<>();
        facts.add(labels.observations + ": " + r.getNObs());
        boolean likelihood = r.getExtraStats().containsKey("ll");
        if (likelihood) {
            if (r.getExtraStats().containsKey("r2_p")) facts.add("pseudo R² = " + number(r.getExtraStat("r2_p", 0)));
        } else if (!Double.isNaN(r.getR2())) {
            facts.add("R² = " + number(r.getR2()));
        }
        if (r.getExtraStats().containsKey("chi2_p")) {
            facts.add("χ² = " + number(r.getExtraStat("chi2", 0)) + ", p " + equalsP(r.getExtraStat("chi2_p", 1)));
        } else if (!likelihood && r.getFStat() > 0 && !Double.isInfinite(r.getFStat())) {
            facts.add("F(" + r.getDfModel() + ", " + r.getDfResidual() + ") = " + number(r.getFStat())
                    + ", p " + equalsP(r.getProbF()));
        }
        List<List<String>> rows = new ArrayList<>();
        double level = r.getExtraStat("level", 95);
        rows.add(Arrays.asList(labels.variable, labels.coefficient, labels.stdError, labels.pValue,
                String.format(Locale.US, labels.interval, number(level))));
        List<DesignMatrix.CoefRow> layout = r.getLayout();
        if (layout != null && !layout.isEmpty()) {
            for (DesignMatrix.CoefRow row : layout) {
                if (row.isHeader) rows.add(Arrays.asList(row.label, "", "", "", ""));
                else if (row.isBase) rows.add(Arrays.asList(row.label, labels.baseLevel, "", "", ""));
                else if (row.betaIndex < r.getCoefficients().length) rows.add(coefficient(r, row.label, row.betaIndex));
            }
        } else {
            for (int i = 0; i < r.getIndepVarNames().size() && i < r.getCoefficients().length; i++) {
                rows.add(coefficient(r, r.getIndepVarNames().get(i), i));
            }
        }
        int constant = r.getIndepVarNames().size();
        if (r.hasConstant() && constant < r.getCoefficients().length) rows.add(coefficient(r, "_cons", constant));
        blocks.add(new Block(Kind.TABLE, null, rows, null));
        add(Kind.CAPTION, String.join("; ", facts));
    }

    private static List<String> coefficient(RegressionResult r, String name, int i) {
        return Arrays.asList(name.trim(), number(r.getCoefficients()[i]), number(r.getStdErrors()[i]),
                p(r.getPValues()[i]), number(r.getCiLow()[i]) + " … " + number(r.getCiHigh()[i]));
    }

    /** Four significant digits, never in scientific notation for ordinary sizes. */
    static String number(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "–";
        double a = Math.abs(v);
        String s;
        if (a >= 1000) s = String.format(Locale.US, "%.0f", v);
        else if (a == 0 || a >= 0.001) {
            int digits = a == 0 ? 0 : Math.max(0, Math.min(6, 3 - (int) Math.floor(Math.log10(a))));
            s = String.format(Locale.US, "%." + digits + "f", v);
            if (s.indexOf('.') >= 0) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        } else s = String.format(Locale.US, "%.3g", v);
        return s.replace('-', '−').replace("e−", "e-");
    }

    private static String p(double v) {
        if (Double.isNaN(v)) return "–";
        return v < 0.001 ? "< 0.001" : String.format(Locale.US, "%.3f", v);
    }

    private static String equalsP(double v) {
        return (v < 0.001 ? "" : "= ") + p(v);
    }

    /** A file name without an extension made of the title. */
    public String baseName() {
        String s = title.trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (s.length() > 60) s = s.substring(0, 60).trim();
        return s.isEmpty() || s.startsWith(".") ? "report" : s;
    }
}
