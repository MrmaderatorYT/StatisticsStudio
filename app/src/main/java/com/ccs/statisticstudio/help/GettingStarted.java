package com.ccs.statisticstudio.help;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The quick-start guides on the welcome screen.
 *
 * <p>Each guide is a short sequence of commands; the screen pairs every step with a
 * localised explanation from string resources, indexed in the same order, and can open
 * the console with the steps run or just typed in.
 */
public final class GettingStarted {

    /** One guide: a stable key and its steps, in order. */
    public enum Guide {
        LOAD_DATA("load_data", "sysuse auto", "describe", "browse"),
        FIRST_REGRESSION("first_regression", "sysuse auto", "summarize price mpg weight",
                "regress price mpg weight", "predict yhat, xb"),
        MAKE_GRAPH("make_graph", "sysuse auto", "scatter price weight",
                "twoway (scatter price weight) (lfitci price weight), title(\"Price and weight\")"),
        PANEL_DATA("panel_data", "sysuse nlsw_panel", "xtset idcode year",
                "xtreg ln_wage grade age tenure union, fe"),
        WRITE_SCRIPT("write_script", "foreach v of varlist price mpg weight {\n    summarize `v'\n}",
                "do analysis.do");

        public final String key;
        private final List<String> steps;

        Guide(String key, String... steps) {
            this.key = key;
            this.steps = Collections.unmodifiableList(Arrays.asList(steps));
        }

        public List<String> getSteps() {
            return steps;
        }

        /**
         * The steps that can be run straight away. The script guide ends with
         * {@code do}, which needs a file the user writes in the editor first.
         */
        public List<String> getRunnableSteps() {
            if (this == WRITE_SCRIPT) return steps.subList(0, 1);
            return steps;
        }

        /**
         * The runnable steps as the console should run them: with the sample data loaded
         * first when a guide that does not load its own (the script guide) needs it.
         */
        public String scriptFor(java.util.Set<String> currentVariables) {
            return ExampleRunPlanner.planCommands(toScript(), currentVariables).toScript();
        }

        /** The runnable steps as one script. */
        public String toScript() {
            StringBuilder sb = new StringBuilder();
            for (String s : getRunnableSteps()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(s);
            }
            return sb.toString();
        }
    }

    /** What a tip's "Try it" does: run its command, or type it in for the user to act on. */
    public static final class Tip {
        public final String command;
        /** Typed into the command line rather than run: the tip is about the line itself. */
        public final boolean typeOnly;

        Tip(String command, boolean typeOnly) {
            this.command = command;
            this.typeOnly = typeOnly;
        }
    }

    /**
     * The tips of the day, in the order of the {@code gs_tips} string array; a test keeps
     * the two the same length.
     */
    public static final Tip[] TIPS = {
            new Tip("help regress", false),
            new Tip("su price", false),
            // "Long-press a command name in the command line": put one there to press.
            new Tip("regress price mpg", true),
            new Tip("regress price mpg weight, robust", false),
            new Tip("regress price i.rep78 mpg", false),
            new Tip("bysort foreign: summarize price", false),
            new Tip("regress price mpg\nestimates store m1\nregress price mpg weight\nestimates store m2\nesttab m1 m2", false),
            new Tip("scatter price weight", false),
            new Tip("help shortcuts", false)
    };

    /** What to send to the console for "Try it": a script to run first, then a line to type. */
    public static final class TryIt {
        /** Run first, or {@code null}: the sample data the tip needs, and the tip itself. */
        public final String run;
        /** Typed into the command line afterwards, or {@code null}. */
        public final String type;

        TryIt(String run, String type) {
            this.run = run;
            this.type = type;
        }
    }

    /**
     * The tip's command, planned like a help example: the sample data its variables come
     * from is loaded first when the data in memory lacks them.
     */
    public static TryIt tryIt(Tip tip, java.util.Set<String> currentVariables) {
        ExampleRunPlanner.Plan plan = ExampleRunPlanner.planCommands(tip.command, currentVariables);
        if (tip.typeOnly) return new TryIt(plan.preparationScript(), tip.command);
        return new TryIt(plan.toScript(), null);
    }

    private GettingStarted() {
    }

    /**
     * Which of {@code count} tips to show on a given day. Moves on once a day and wraps,
     * so every tip comes round in turn rather than at random.
     */
    public static int tipIndex(long epochDay, int count) {
        if (count <= 0) return 0;
        long r = epochDay % count;
        return (int) (r < 0 ? r + count : r);
    }
}
