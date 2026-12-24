package com.ccs.statisticstudio.ui.help;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.text.SpannableStringBuilder;

import com.ccs.statisticstudio.MainActivity;
import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.help.DataReplacement;
import com.ccs.statisticstudio.help.HelpCatalog;
import com.ccs.statisticstudio.help.HelpCategory;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.ui.editor.DoFileHighlighter;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The links between the help pages and the rest of the app: opening a page, and sending an
 * example to the console to be run or typed in.
 *
 * <p>The console is reached by intent rather than by reference so the same calls work from
 * the welcome screen, where no console exists yet, and from a help page opened over one.
 */
public final class HelpLauncher {

    /** Page to open, by name, alias or abbreviation. */
    public static final String EXTRA_TOPIC = "com.ccs.statisticstudio.help.TOPIC";
    /** Script for the console to run as soon as it is showing. */
    public static final String EXTRA_RUN_SCRIPT = "com.ccs.statisticstudio.help.RUN_SCRIPT";
    /** Command for the console to put in its command line, unrun. */
    public static final String EXTRA_INSERT_COMMAND = "com.ccs.statisticstudio.help.INSERT_COMMAND";

    /**
     * Help opened from the do-file editor: examples go back into the script rather than to
     * the console, since reaching the console would close the editor and its unsaved text.
     */
    public static final String EXTRA_FOR_SCRIPT = "com.ccs.statisticstudio.help.FOR_SCRIPT";

    /** Asks the console to open the do-file editor, so a script written there can run. */
    public static final String EXTRA_OPEN_SCRIPT_EDITOR = "com.ccs.statisticstudio.help.OPEN_SCRIPT_EDITOR";

    private HelpLauncher() {
    }

    /** Opens the do-file editor on top of the console, which runs what it sends back. */
    public static void openScriptEditor(Context context) {
        Intent intent = consoleIntent(context);
        intent.putExtra(EXTRA_OPEN_SCRIPT_EDITOR, true);
        context.startActivity(intent);
    }

    /** Opens the help browser, at {@code topic}'s page when it is given. */
    public static void openHelp(Context context, String topic) {
        Intent intent = new Intent(context, HelpActivity.class);
        if (topic != null) intent.putExtra(EXTRA_TOPIC, topic);
        context.startActivity(intent);
    }

    /**
     * Opens the page of the command around {@code offset} in {@code text} — or, when the
     * caret is on a variable or nothing, the page of its line's command — falling back to
     * the index.
     */
    public static void openHelpAt(Context context, String text, int offset) {
        openHelp(context, HelpCatalog.topicAt(text, offset));
    }

    /**
     * Help for the command at {@code offset} of a script, to be started for a result: an
     * example the user picks comes back in {@link #EXTRA_INSERT_COMMAND}.
     */
    public static Intent scriptHelpIntent(Context context, String text, int offset) {
        return scriptHelpIntent(context, HelpCatalog.topicAt(text, offset));
    }

    /** Help on {@code topic} for the script editor; see {@link #scriptHelpIntent(Context, String, int)}. */
    public static Intent scriptHelpIntent(Context context, String topic) {
        Intent intent = new Intent(context, HelpActivity.class);
        if (topic != null) intent.putExtra(EXTRA_TOPIC, topic);
        intent.putExtra(EXTRA_FOR_SCRIPT, true);
        return intent;
    }

    /** Brings the console forward and runs {@code script} there, asking first if it would replace the data. */
    public static void runInConsole(Activity activity, String script) {
        sendToConsole(activity, script, null);
    }

    /**
     * Brings the console forward, runs {@code run} (if any) and then types {@code type}
     * (if any) into its command line. When {@code run} loads a dataset over data the
     * session holds, the user is asked first: nothing here refuses as Stata's sysuse does.
     */
    public static void sendToConsole(Activity activity, String run, String type) {
        int variables = currentVariables().size();
        if (!DataReplacement.needsConfirmation(run, variables)) {
            startConsole(activity, run, type);
            return;
        }
        String name = DataReplacement.datasetLoadedBy(run);
        String message = name.isEmpty()
                ? activity.getString(R.string.help_replace_data_clear, variables)
                : activity.getString(R.string.help_replace_data_message, name, variables);
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.help_replace_data_title)
                .setMessage(message)
                .setPositiveButton(R.string.help_replace_data_confirm,
                        (d, w) -> startConsole(activity, run, type))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void startConsole(Activity activity, String run, String type) {
        Intent intent = consoleIntent(activity);
        if (run != null) intent.putExtra(EXTRA_RUN_SCRIPT, run);
        if (type != null) intent.putExtra(EXTRA_INSERT_COMMAND, type);
        activity.startActivity(intent);
        // The help page has done its job; Back from the console should not land on it.
        if (activity instanceof HelpActivity) activity.finish();
    }

    /** Brings the console forward with {@code command} typed into its command line. */
    public static void insertInConsole(Activity activity, String command) {
        startConsole(activity, null, command);
    }

    private static Intent consoleIntent(Context context) {
        Intent intent = new Intent(context, MainActivity.class);
        // Reuse a console already in the task rather than stacking a second session view —
        // by moving it to the front, as the navigation bar does, not by clearing what is
        // above it: that would destroy a do-file editor with unsaved text, or a data browser.
        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    public static void copy(Context context, String text) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.help_title), text));
    }

    /**
     * The variables of the dataset the console has open, or none.
     *
     * <p>Read on the UI thread while a command may be adding or dropping variables on the
     * runner's thread: a copy that collides with such a change is retried, and after a few
     * collisions the answer is "unknown" (empty), which at worst plans a sample dataset
     * load — and that is confirmed before it replaces anything.
     */
    public static Set<String> currentVariables() {
        ExecutionContext session = MainActivity.sharedContext();
        DataFrame df = session != null ? session.getActiveDataFrame() : null;
        if (df == null) return Collections.emptySet();
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                if (df.getColumnCount() == 0) return Collections.emptySet();
                return new LinkedHashSet<>(df.getColumnNames());
            } catch (java.util.ConcurrentModificationException
                     | ArrayIndexOutOfBoundsException | NullPointerException e) {
                Thread.yield();
            }
        }
        return Collections.emptySet();
    }

    /** The catalogue in the interface language. */
    public static HelpCatalog catalog(Context context) {
        String language = context.getResources().getConfiguration().getLocales().get(0).getLanguage();
        return HelpCatalog.get(language);
    }

    public static String categoryLabel(Context context, HelpCategory category) {
        switch (category) {
            case DATA: return context.getString(R.string.help_cat_data);
            case DESCRIPTIVE: return context.getString(R.string.help_cat_descriptive);
            case TESTS: return context.getString(R.string.help_cat_tests);
            case REGRESSION: return context.getString(R.string.help_cat_regression);
            case PANEL: return context.getString(R.string.help_cat_panel);
            case TIME_SERIES: return context.getString(R.string.help_cat_timeseries);
            case GRAPHS: return context.getString(R.string.help_cat_graphs);
            case PATTERNS: return context.getString(R.string.help_cat_patterns);
            case STUDIES: return context.getString(R.string.help_cat_studies);
            case POSTESTIMATION: return context.getString(R.string.help_cat_postestimation);
            case PROGRAMMING: return context.getString(R.string.help_cat_programming);
            case IMPORT_EXPORT:
            default: return context.getString(R.string.help_cat_files);
        }
    }

    /** Command text coloured the way the do-file editor colours it, in the current theme. */
    public static CharSequence highlight(Context context, String code) {
        SpannableStringBuilder sb = new SpannableStringBuilder(code);
        new DoFileHighlighter(DoFileHighlighter.SyntaxColors.fromContext(context)).highlight(sb);
        return sb;
    }
}
