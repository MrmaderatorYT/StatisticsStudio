package com.ccs.statisticstudio.ui.console;

import com.ccs.statisticstudio.engine.RegressionResult;

import java.util.ArrayList;
import java.util.List;

/**
 * One card in the results list: a command and everything it produced.
 *
 * <p>The console used to be a single {@code TextView} holding the whole session, which
 * meant a result could not be collapsed, copied on its own, re-run, or rendered as
 * anything but fixed-width text. Grouping output by the command that caused it is what
 * makes those affordances possible at all.
 */
public class ConsoleEntry {

    /** One line of output, remembering whether it was an error. */
    public static class Line {
        public final String text;
        public final boolean isError;

        public Line(String text, boolean isError) {
            this.text = text;
            this.isError = isError;
        }
    }

    /** The opening banner is an entry with no command. */
    public final boolean isBanner;
    /** The command as typed, without a leading period. */
    public final String command;
    private final List<Line> lines = new ArrayList<>();

    /**
     * The estimates this command produced, when it produced any. Lets the card show a
     * styled coefficient table instead of fixed-width text.
     */
    private RegressionResult estimation;
    /** What the result means in plain words; null when the command has no such explanation. */
    private com.ccs.statisticstudio.commands.Explain.Words words;
    private boolean hasGraph;
    /** A multi-layer graph, when the command produced one. */
    private com.ccs.statisticstudio.graph.GraphSpec graphSpec;
    /** A single-plot graph: type, variables and the fitted line, when there is one. */
    private String graphType;
    private String graphY;
    private String graphX;
    private double graphSlope;
    private double graphIntercept;

    /** Collapsed cards show only their header; long sessions stay navigable. */
    private boolean collapsed;
    /** True while the user has asked to see the raw text output. */
    private boolean showRawText;

    public ConsoleEntry(String command, boolean isBanner) {
        this.command = command;
        this.isBanner = isBanner;
    }

    public void addLine(String text, boolean isError) {
        lines.add(new Line(text, isError));
    }

    public List<Line> getLines() {
        return lines;
    }

    /** True when the command reported at least one error. */
    public boolean hasError() {
        for (Line line : lines) {
            if (line.isError) return true;
        }
        return false;
    }

    /** True when there is nothing but the command echo. */
    public boolean isEmpty() {
        return lines.isEmpty();
    }

    public RegressionResult getEstimation() {
        return estimation;
    }

    public void setEstimation(RegressionResult estimation) {
        this.estimation = estimation;
    }

    public com.ccs.statisticstudio.commands.Explain.Words getWords() {
        return words;
    }

    public void setWords(com.ccs.statisticstudio.commands.Explain.Words words) {
        this.words = words;
    }

    public boolean hasGraph() {
        return hasGraph;
    }

    public void setHasGraph(boolean hasGraph) {
        this.hasGraph = hasGraph;
    }

    public com.ccs.statisticstudio.graph.GraphSpec getGraphSpec() {
        return graphSpec;
    }

    /** Records a multi-layer graph produced by {@code twoway} and friends. */
    public void setGraphSpec(com.ccs.statisticstudio.graph.GraphSpec graphSpec) {
        this.graphSpec = graphSpec;
        this.hasGraph = graphSpec != null;
    }

    /** Records a single-plot graph: {@code scatter}, {@code histogram}, {@code line}, {@code box}. */
    public void setSimpleGraph(String type, String yVar, String xVar, double slope, double intercept) {
        this.graphType = type;
        this.graphY = yVar;
        this.graphX = xVar;
        this.graphSlope = slope;
        this.graphIntercept = intercept;
        this.hasGraph = type != null;
    }

    public String getGraphType() { return graphType; }

    public String getGraphY() { return graphY; }

    public String getGraphX() { return graphX; }

    public double getGraphSlope() { return graphSlope; }

    public double getGraphIntercept() { return graphIntercept; }

    public boolean isCollapsed() {
        return collapsed;
    }

    public void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
    }

    public boolean isShowRawText() {
        return showRawText;
    }

    public void setShowRawText(boolean showRawText) {
        this.showRawText = showRawText;
    }

    /** True when this card can render a structured table rather than raw text. */
    public boolean hasStructuredResult() {
        return estimation != null;
    }

    /** The whole output as text, for copying and for the raw-text view. */
    public String getRawText() {
        StringBuilder sb = new StringBuilder();
        for (Line line : lines) {
            sb.append(line.text).append('\n');
        }
        return sb.toString();
    }

    /** Command plus output, the form a user would paste into a log or a message. */
    public String getCopyText() {
        if (isBanner) return getRawText();
        return ". " + command + "\n" + getRawText();
    }
}
