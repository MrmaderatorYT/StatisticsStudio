package com.ccs.statisticstudio.commands;

import android.content.Context;

import com.ccs.statisticstudio.engine.EstimatesStore;
import com.ccs.statisticstudio.engine.MleEstimator;
import com.ccs.statisticstudio.engine.PanelSettings;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.engine.StatEngine;
import com.ccs.statisticstudio.engine.StatEngineFactory;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.MacroManager;
import com.ccs.statisticstudio.project.Project;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ExecutionContext {
    private DataFrame activeDataFrame;
    private StatEngine statEngine;
    private Context androidContext;
    private OutputListener outputListener;
    private RegressionResult lastRegressionResult;
    private Project project;

    // ---- Session state introduced by the macro language and the richer estimators ----
    private final MacroManager macros = new MacroManager();
    private final ReturnContext returns = new ReturnContext();
    private final EstimatesStore estimates = new EstimatesStore();
    private PanelSettings panelSettings;
    private MleEstimator.Fit lastMleFit;
    /** Unified record of the last estimation, for {@code predict} and {@code margins}. */
    private String currentCommand = "";
    private boolean commandFailed;
    /** Set from the main thread when the console changes its width, read by the worker. */
    private volatile int textColumns = WIDEST_TEXT;
    private com.ccs.statisticstudio.engine.ModelFit lastModelFit;
    private GraphSpec lastGraphSpec;
    /** Suppresses console output while a {@code quietly} prefix is in force. */
    private int quietDepth;
    /** The innermost running {@code capture}, or null. */
    private Capture capture;
    /** Lets a long-running command be stopped from the user interface. */
    private final Interrupt interrupt = new Interrupt();
    /** Observations left in the sample by an enclosing {@code by:} group, or null. */
    private boolean[] byRestriction;
    /** Group-relative {@code _n}/{@code _N} installed by a {@code by:} prefix, or null. */
    private com.ccs.statisticstudio.parser.ExpressionEvaluator.ObsContext obsContext;
    /** Open {@code log using} destination, or null when no log is running. */
    private LogWriter logWriter;
    /** User-defined programs created by {@code program define}. */
    private final java.util.Map<String, java.util.List<String>> programs = new java.util.LinkedHashMap<>();
    /** Named matrices created by {@code matrix} and by {@code estimates}. */
    private final java.util.Map<String, double[][]> matrices = new java.util.LinkedHashMap<>();
    /** Temporary files and variables created by {@code tempfile}/{@code tempvar}. */
    private int tempCounter;

    public interface OutputListener {
        void onOutput(String text, boolean isError);
        void onGraphRequested(String type, String yVar, String xVar, double slope, double intercept);
        void onBrowseRequested();
        void onDatasetChanged(DataFrame df);
        void onClearConsole();
        void onProjectChanged(Project project);

        /**
         * A multi-layer {@code twoway} graph is ready to display. Implemented as a default
         * method so that a host which only knows the single-plot graph API keeps working.
         */
        default void onGraphSpecRequested(GraphSpec spec) {
        }

        /**
         * An estimation command produced results. The console uses this to render a real
         * coefficient table instead of Stata's fixed-width text, which does not fit a
         * phone. Default no-op so a host that only wants text keeps working.
         */
        default void onEstimationResult(RegressionResult result) {
        }

        /** The running command left a result that can be told in plain words. */
        default void onExplanationReady(Explain.Words words) {
        }
    }

    public ExecutionContext(Context androidContext, OutputListener outputListener) {
        this.androidContext = androidContext;
        this.outputListener = outputListener;
        this.activeDataFrame = new DataFrame("untitled");
        this.statEngine = StatEngineFactory.getEngine();
        // Lets `=exp' inside a macro reference evaluate against the live dataset and
        // whatever the last command left in r() and e().
        this.macros.setExpressionResolver(exp ->
                ExpressionEvaluator.evaluateScalar(exp, activeDataFrame, returns));
    }

    /** The cancellation token of the command currently running. */
    public Interrupt getInterrupt() {
        return interrupt;
    }

    public MacroManager getMacros() {
        return macros;
    }

    public ReturnContext getReturns() {
        return returns;
    }

    public EstimatesStore getEstimates() {
        return estimates;
    }

    /** The active {@code xtset} declaration, or {@code null} when the data are not declared as a panel. */
    public PanelSettings getPanelSettings() {
        return panelSettings;
    }

    public void setPanelSettings(PanelSettings panelSettings) {
        this.panelSettings = panelSettings;
    }

    /**
     * Replaces the data with a newly loaded or emptied dataset. Its {@code tsset} or
     * {@code xtset} declaration belonged to the old data, so it goes with it.
     */
    public void loadDataFrame(DataFrame df) {
        this.panelSettings = null;
        setActiveDataFrame(df);
    }

    /** The most recent {@code logit}/{@code probit} fit, kept so {@code margins} can reuse its sample. */
    public MleEstimator.Fit getLastMleFit() {
        return lastMleFit;
    }

    public void setLastMleFit(MleEstimator.Fit lastMleFit) {
        this.lastMleFit = lastMleFit;
    }

    /**
     * The last estimation in the form postestimation needs. Set by every estimation
     * command; cleared by {@code clear}, so a stale model cannot be predicted from.
     */
    public com.ccs.statisticstudio.engine.ModelFit getLastModelFit() {
        return lastModelFit;
    }

    /** The command being run, as typed; it names a result later explained. */
    public String getCurrentCommand() {
        return currentCommand;
    }

    /** The longest line of running text, in characters, however wide the console is. */
    public static final int WIDEST_TEXT = 74;
    private static final int NARROWEST_TEXT = 28;

    /** How many characters of running text fit on a line; tables keep their own width. */
    public int getTextColumns() {
        return textColumns;
    }

    public void setTextColumns(int columns) {
        textColumns = Math.max(NARROWEST_TEXT, Math.min(WIDEST_TEXT, columns));
    }

    /** Whether the last command reported an error; {@code explain} itself does not count. */
    public boolean hasCommandFailed() {
        return commandFailed;
    }

    void setCommandFailed(boolean commandFailed) {
        this.commandFailed = commandFailed;
    }

    void setCurrentCommand(String currentCommand) {
        this.currentCommand = currentCommand;
    }

    public void setLastModelFit(com.ccs.statisticstudio.engine.ModelFit lastModelFit) {
        this.lastModelFit = lastModelFit;
    }

    /** The most recent multi-layer graph, kept for {@code graph export}. */
    public GraphSpec getLastGraphSpec() {
        return lastGraphSpec;
    }

    public void setLastGraphSpec(GraphSpec lastGraphSpec) {
        this.lastGraphSpec = lastGraphSpec;
    }

    /** Enters a {@code quietly} scope; nested scopes are counted so they unwind correctly. */
    public void pushQuiet() {
        quietDepth++;
    }

    public void popQuiet() {
        if (quietDepth > 0) quietDepth--;
    }

    public boolean isQuiet() {
        return quietDepth > 0 || isCaptureSilent();
    }

    /**
     * A running {@code capture}: it keeps the code of the first failure and, unless
     * {@code noisily} says otherwise, shows nothing of what it runs.
     */
    private static final class Capture {
        final Capture outer;
        boolean silent = true;
        int code;

        Capture(Capture outer) {
            this.outer = outer;
        }
    }

    /** What a {@code noisily} scope has to put back when it ends. */
    static final class Noisy {
        private final int quietDepth;
        private final Capture capture;
        private final boolean silent;

        private Noisy(int quietDepth, Capture capture) {
            this.quietDepth = quietDepth;
            this.capture = capture;
            this.silent = capture != null && capture.silent;
        }
    }

    private static final Pattern RETURN_CODE = Pattern.compile("r\\((\\d+)\\);?\\s*$");
    /** For a failure that names no code of its own. */
    private static final int GENERAL_ERROR = 198;

    void pushCapture() {
        capture = new Capture(capture);
    }

    /** Ends the innermost {@code capture} and leaves its code in {@code _rc}. */
    void popCapture() {
        returns.setReturnCode(capture.code);
        capture = capture.outer;
        commandFailed = false;
    }

    /** Whether the running {@code capture} has caught a failure, so the rest of its block must not run. */
    boolean hasCaptureFailed() {
        return capture != null && capture.code != 0;
    }

    private boolean isCaptureSilent() {
        return capture != null && capture.silent;
    }

    /** Shows again what an outer {@code quietly} or {@code capture} hides. */
    Noisy pushNoisy() {
        Noisy before = new Noisy(quietDepth, capture);
        quietDepth = 0;
        if (capture != null) capture.silent = false;
        return before;
    }

    void popNoisy(Noisy before) {
        quietDepth = before.quietDepth;
        if (before.capture != null) before.capture.silent = before.silent;
    }

    private static int returnCode(String message) {
        Matcher m = RETURN_CODE.matcher(message == null ? "" : message);
        int code = 0;
        try {
            if (m.find()) code = Integer.parseInt(m.group(1));
        } catch (NumberFormatException ignored) {
            // Longer than any code there is.
        }
        return code != 0 ? code : GENERAL_ERROR;
    }

    /** Requests display of a multi-layer graph. */
    public void showGraph(GraphSpec spec) {
        this.lastGraphSpec = spec;
        // capture hides text only: a graph drawn under it is still wanted.
        if (outputListener != null && quietDepth == 0) {
            outputListener.onGraphSpecRequested(spec);
        }
    }

    /** The {@code by:} group restriction currently in force, or {@code null}. */
    public boolean[] getByRestriction() {
        return byRestriction;
    }

    public void setByRestriction(boolean[] byRestriction) {
        this.byRestriction = byRestriction;
    }

    public com.ccs.statisticstudio.parser.ExpressionEvaluator.ObsContext getObsContext() {
        return obsContext;
    }

    public void setObsContext(com.ccs.statisticstudio.parser.ExpressionEvaluator.ObsContext obsContext) {
        this.obsContext = obsContext;
    }

    public LogWriter getLogWriter() {
        return logWriter;
    }

    public void setLogWriter(LogWriter logWriter) {
        this.logWriter = logWriter;
    }

    public java.util.Map<String, java.util.List<String>> getPrograms() {
        return programs;
    }

    public java.util.Map<String, double[][]> getMatrices() {
        return matrices;
    }

    /** Allocates the next {@code __000001}-style name for {@code tempvar}/{@code tempfile}. */
    public String nextTempName() {
        return String.format(java.util.Locale.US, "__%06d", ++tempCounter);
    }

    /**
     * Swaps the dataset without telling the UI. Used when a command runs against an
     * {@code if}-restricted copy of the data: the browser must keep showing the real
     * dataset, and the copy disappears as soon as the command returns.
     */
    public void setActiveDataFrameQuiet(DataFrame df) {
        this.activeDataFrame = df;
    }

    public DataFrame getActiveDataFrame() {
        return activeDataFrame;
    }

    public void setActiveDataFrame(DataFrame activeDataFrame) {
        this.activeDataFrame = activeDataFrame;
        if (outputListener != null) {
            outputListener.onDatasetChanged(activeDataFrame);
        }
    }

    public StatEngine getStatEngine() {
        return statEngine;
    }

    public void setStatEngine(StatEngine statEngine) {
        this.statEngine = statEngine;
    }

    public Context getAndroidContext() {
        return androidContext;
    }

    public OutputListener getOutputListener() {
        return outputListener;
    }

    public void setOutputListener(OutputListener outputListener) {
        this.outputListener = outputListener;
    }

    public RegressionResult getLastRegressionResult() {
        return lastRegressionResult;
    }

    public void setLastRegressionResult(RegressionResult lastRegressionResult) {
        this.lastRegressionResult = lastRegressionResult;
    }

    /**
     * Announces estimates to the host. Called from the single point every estimator
     * already goes through, so no individual command has to know about the console.
     */
    public void publishEstimation(RegressionResult result) {
        if (result != null && outputListener != null && !isQuiet()) {
            outputListener.onEstimationResult(result);
        }
    }

    public Project getProject() {
        return project;
    }

    public void setProject(Project project) {
        this.project = project;
        if (outputListener != null) {
            outputListener.onProjectChanged(project);
        }
    }

    public File getWorkingDir() {
        if (project != null && project.getProjectDir() != null) {
            return project.getProjectDir();
        }
        if (androidContext != null) {
            return androidContext.getFilesDir();
        }
        return new File(".");
    }

    public void log(String text) {
        if (logWriter != null && !isCaptureSilent()) logWriter.write(text);
        if (outputListener != null && !isQuiet()) {
            outputListener.onOutput(text, false);
        }
    }

    /** Writes to the console even inside a {@code quietly} block; used for echoed commands. */
    public void logAlways(String text) {
        if (logWriter != null) logWriter.write(text);
        if (outputListener != null) {
            outputListener.onOutput(text, false);
        }
    }

    public void error(String text) {
        commandFailed = true;
        if (capture != null && capture.code == 0) capture.code = returnCode(text);
        if (isCaptureSilent()) return;
        if (logWriter != null) logWriter.write(text);
        // Only capture hides a failure: `quietly` hides results, not failures.
        if (outputListener != null) {
            outputListener.onOutput(text, true);
        }
    }
}
