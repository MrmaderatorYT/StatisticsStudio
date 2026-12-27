package com.ccs.statisticstudio.ui.console;

import com.ccs.statisticstudio.engine.RegressionResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the flat stream of output lines into a list of cards.
 *
 * <p>The dispatcher echoes every command as {@code ". regress price mpg"} before running
 * it, so that echo is a reliable card boundary — no command-aware plumbing is needed in
 * the dozens of handlers that only ever call {@code context.log(...)}.
 */
public class ConsoleLog {

    /** Beyond this the oldest cards are dropped, so a long session cannot exhaust memory. */
    private static final int MAX_ENTRIES = 400;

    private final List<ConsoleEntry> entries = new ArrayList<>();

    public List<ConsoleEntry> getEntries() {
        return entries;
    }

    public int size() {
        return entries.size();
    }

    public void clear() {
        entries.clear();
    }

    public ConsoleEntry last() {
        return entries.isEmpty() ? null : entries.get(entries.size() - 1);
    }

    /** Adds the opening banner as an entry of its own. */
    public ConsoleEntry appendBanner(String text) {
        ConsoleEntry entry = new ConsoleEntry(null, true);
        for (String line : text.split("\n", -1)) {
            entry.addLine(line, false);
        }
        entries.add(entry);
        trim();
        return entry;
    }

    /**
     * Consumes one output callback.
     *
     * @return the entry the text landed in, so the caller can refresh just that card
     */
    public ConsoleEntry append(String text, boolean isError) {
        if (text == null) return last();

        ConsoleEntry current = null;
        for (String line : text.split("\n", -1)) {
            String commandName = commandEcho(line);
            if (commandName != null) {
                current = new ConsoleEntry(commandName, false);
                entries.add(current);
                continue;
            }
            // Output that arrives before any command — a startup message — gets a card
            // rather than being dropped.
            if (entries.isEmpty()) {
                current = new ConsoleEntry(null, false);
                entries.add(current);
            }
            ConsoleEntry target = (current != null) ? current : entries.get(entries.size() - 1);
            // A trailing blank line from a split is not content.
            if (!line.isEmpty() || !target.isEmpty()) {
                target.addLine(line, isError);
            }
            current = target;
        }
        trim();
        return (current != null) ? current : last();
    }

    /**
     * The command name when {@code line} is the dispatcher's echo.
     *
     * <p>Only a period followed by a space starts a command; Stata's own output contains
     * plenty of lines that begin with a period, such as a lone missing value.
     */
    private static String commandEcho(String line) {
        if (line.length() < 3) return null;
        if (line.charAt(0) != '.' || line.charAt(1) != ' ') return null;
        String rest = line.substring(2).trim();
        return rest.isEmpty() ? null : rest;
    }

    /** Attaches estimates to the card currently being filled. */
    public void attachEstimation(RegressionResult result) {
        ConsoleEntry entry = last();
        if (entry != null && !entry.isBanner) {
            entry.setEstimation(result);
            // Variance components and imputation notes exist only in the text.
            entry.setShowRawText("mixed".equals(result.getEstimatorKind()) || result.getExtraStats().containsKey("M_mi"));
        }
    }

    /** Remembers how the result of the card being filled reads in plain words. */
    public void attachWords(com.ccs.statisticstudio.commands.Explain.Words words) {
        ConsoleEntry entry = last();
        if (entry != null && !entry.isBanner) entry.setWords(words);
    }

    /** Marks the current card as having produced a graph. */
    public void attachGraph() {
        ConsoleEntry entry = last();
        if (entry != null && !entry.isBanner) {
            entry.setHasGraph(true);
        }
    }

    /** Attaches a multi-layer graph to the card being filled. */
    public void attachGraph(com.ccs.statisticstudio.graph.GraphSpec spec) {
        ConsoleEntry entry = last();
        if (entry != null && !entry.isBanner) {
            entry.setGraphSpec(spec);
        }
    }

    /** Attaches a single-plot graph to the card being filled. */
    public void attachGraph(String type, String yVar, String xVar, double slope, double intercept) {
        ConsoleEntry entry = last();
        if (entry != null && !entry.isBanner) {
            entry.setSimpleGraph(type, yVar, xVar, slope, intercept);
        }
    }

    private void trim() {
        while (entries.size() > MAX_ENTRIES) {
            entries.remove(0);
        }
    }
}
