package com.ccs.statisticstudio.ui.help;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.help.GettingStarted;
import com.ccs.statisticstudio.help.SampleDatasets;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.ui.InputUtils;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.time.LocalDate;

/**
 * Drives the "Getting started" block of the welcome screen.
 *
 * <p>The block is optional in a layout: {@link #attach} does nothing when the include is
 * missing, so a layout variant can leave it out without a code change.
 */
public final class GettingStartedController {

    private static final String PREFS = "help_prefs";
    private static final String KEY_COLLAPSED = "getting_started_collapsed";
    /** Below this height, in dp, the block starts folded unless the user unfolded it. */
    private static final int SHORT_SCREEN_DP = 480;

    private final Activity activity;
    private final View root;
    private final View body;
    private final ImageView chevron;
    private final TextView tipText;
    private final String[] tips;
    private int tipIndex;

    private GettingStartedController(Activity activity, View root) {
        this.activity = activity;
        this.root = root;
        this.body = root.findViewById(R.id.containerGettingStartedBody);
        this.chevron = root.findViewById(R.id.ivGettingStartedChevron);
        this.tipText = root.findViewById(R.id.tvTipOfTheDay);
        this.tips = activity.getResources().getStringArray(R.array.gs_tips);
    }

    /** Binds the block if the current layout has it. */
    public static GettingStartedController attach(Activity activity) {
        View root = activity.findViewById(R.id.gettingStartedRoot);
        if (root == null) return null;
        GettingStartedController c = new GettingStartedController(activity, root);
        c.bind();
        return c;
    }

    private void bind() {
        View header = root.findViewById(R.id.rowGettingStartedHeader);
        header.setOnClickListener(v -> setCollapsed(body.getVisibility() == View.VISIBLE));
        // Until the user chooses, start folded where the screen is short (a phone in
        // landscape), so the projects stay in view; the choice, once made, is kept.
        boolean shortScreen = activity.getResources().getConfiguration().screenHeightDp < SHORT_SCREEN_DP;
        showCollapsed(prefs().getBoolean(KEY_COLLAPSED, shortScreen));

        MaterialButton browse = root.findViewById(R.id.btnGettingStartedHelp);
        browse.setOnClickListener(v -> HelpLauncher.openHelp(activity, null));

        bindQuickStarts();
        bindSamples();

        tipIndex = GettingStarted.tipIndex(LocalDate.now().toEpochDay(), tips.length);
        showTip();
        MaterialButton next = root.findViewById(R.id.btnTipNext);
        MaterialButton tryIt = root.findViewById(R.id.btnTipTry);
        next.setOnClickListener(v -> {
            tipIndex = (tipIndex + 1) % Math.max(1, tips.length);
            showTip();
        });
        tryIt.setOnClickListener(v -> {
            if (tipIndex < GettingStarted.TIPS.length) {
                // Planned like a help example, so a tip about price still works when the
                // session holds other data: the sample it needs is loaded (after asking).
                GettingStarted.TryIt plan = GettingStarted.tryIt(GettingStarted.TIPS[tipIndex],
                        HelpLauncher.currentVariables());
                prepareProject();
                HelpLauncher.sendToConsole(activity, plan.run, plan.type);
            }
        });
        InputUtils.applyHandPointer(header, browse, next, tryIt);
    }

    private void setCollapsed(boolean collapsed) {
        showCollapsed(collapsed);
        prefs().edit().putBoolean(KEY_COLLAPSED, collapsed).apply();
    }

    private void showCollapsed(boolean collapsed) {
        body.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        chevron.setImageResource(collapsed ? R.drawable.ic_chevron_right_16 : R.drawable.ic_expand_more_16);
    }

    private SharedPreferences prefs() {
        return activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void showTip() {
        if (tips.length == 0) return;
        tipText.setText(tips[tipIndex % tips.length]);
    }

    // =====================================================================
    // Quick starts
    // =====================================================================

    private static int titleOf(GettingStarted.Guide g) {
        switch (g) {
            case LOAD_DATA: return R.string.gs_guide_load_data_title;
            case FIRST_REGRESSION: return R.string.gs_guide_first_regression_title;
            case MAKE_GRAPH: return R.string.gs_guide_make_graph_title;
            case PANEL_DATA: return R.string.gs_guide_panel_data_title;
            case WRITE_SCRIPT:
            default: return R.string.gs_guide_write_script_title;
        }
    }

    private static int subtitleOf(GettingStarted.Guide g) {
        switch (g) {
            case LOAD_DATA: return R.string.gs_guide_load_data_sub;
            case FIRST_REGRESSION: return R.string.gs_guide_first_regression_sub;
            case MAKE_GRAPH: return R.string.gs_guide_make_graph_sub;
            case PANEL_DATA: return R.string.gs_guide_panel_data_sub;
            case WRITE_SCRIPT:
            default: return R.string.gs_guide_write_script_sub;
        }
    }

    private static int iconOf(GettingStarted.Guide g) {
        switch (g) {
            case LOAD_DATA: return R.drawable.ic_table_chart_24;
            case FIRST_REGRESSION: return R.drawable.ic_data_object_24;
            case MAKE_GRAPH: return R.drawable.ic_show_chart_24;
            case PANEL_DATA: return R.drawable.ic_variables_24;
            case WRITE_SCRIPT:
            default: return R.drawable.ic_code_24;
        }
    }

    /** Explanations of each step, in the order of {@link GettingStarted.Guide#getSteps()}. */
    private static int[] stepTextsOf(GettingStarted.Guide g) {
        switch (g) {
            case LOAD_DATA:
                return new int[]{R.string.gs_step_load_data_1, R.string.gs_step_load_data_2,
                        R.string.gs_step_load_data_3};
            case FIRST_REGRESSION:
                return new int[]{R.string.gs_step_first_regression_1, R.string.gs_step_first_regression_2,
                        R.string.gs_step_first_regression_3, R.string.gs_step_first_regression_4};
            case MAKE_GRAPH:
                return new int[]{R.string.gs_step_make_graph_1, R.string.gs_step_make_graph_2,
                        R.string.gs_step_make_graph_3};
            case PANEL_DATA:
                return new int[]{R.string.gs_step_panel_data_1, R.string.gs_step_panel_data_2,
                        R.string.gs_step_panel_data_3};
            case WRITE_SCRIPT:
            default:
                return new int[]{R.string.gs_step_write_script_1, R.string.gs_step_write_script_2};
        }
    }

    private void bindQuickStarts() {
        LinearLayout row = root.findViewById(R.id.rowQuickStarts);
        row.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(activity);
        for (GettingStarted.Guide guide : GettingStarted.Guide.values()) {
            View card = inflater.inflate(R.layout.item_quick_start, row, false);
            ((ImageView) card.findViewById(R.id.ivQuickStartIcon)).setImageResource(iconOf(guide));
            ((TextView) card.findViewById(R.id.tvQuickStartTitle)).setText(titleOf(guide));
            ((TextView) card.findViewById(R.id.tvQuickStartSubtitle)).setText(subtitleOf(guide));
            ((TextView) card.findViewById(R.id.tvQuickStartSteps)).setText(
                    activity.getString(R.string.gs_steps_count, guide.getSteps().size()));
            card.setOnClickListener(v -> showGuide(guide));
            InputUtils.applyHandPointer(card);
            row.addView(card);
        }
    }

    /** The guide's steps in a sheet, with the commands ready to run or type. */
    @android.annotation.SuppressLint("InflateParams")   // a sheet has no parent to inflate into
    private void showGuide(GettingStarted.Guide guide) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View sheet = LayoutInflater.from(activity).inflate(R.layout.sheet_quick_start, null, false);
        ((TextView) sheet.findViewById(R.id.tvQuickStartSheetTitle)).setText(titleOf(guide));
        ((TextView) sheet.findViewById(R.id.tvQuickStartSheetSubtitle)).setText(subtitleOf(guide));

        ViewGroup steps = sheet.findViewById(R.id.containerQuickStartSteps);
        int[] texts = stepTextsOf(guide);
        LayoutInflater inflater = LayoutInflater.from(activity);
        for (int i = 0; i < guide.getSteps().size(); i++) {
            View step = inflater.inflate(R.layout.item_quick_start_step, steps, false);
            ((TextView) step.findViewById(R.id.tvStepNumber)).setText(String.valueOf(i + 1));
            TextView explanation = step.findViewById(R.id.tvStepText);
            if (i < texts.length) explanation.setText(texts[i]);
            else explanation.setVisibility(View.GONE);
            ((TextView) step.findViewById(R.id.tvStepCode)).setText(
                    HelpLauncher.highlight(activity, guide.getSteps().get(i)));
            steps.addView(step);
        }

        MaterialButton run = sheet.findViewById(R.id.btnQuickStartRun);
        MaterialButton secondary = sheet.findViewById(R.id.btnQuickStartSecondary);
        run.setOnClickListener(v -> {
            dialog.dismiss();
            openConsoleRunning(guide.scriptFor(HelpLauncher.currentVariables()));
        });
        if (guide == GettingStarted.Guide.WRITE_SCRIPT) {
            secondary.setText(R.string.gs_btn_open_editor);
            secondary.setOnClickListener(v -> {
                dialog.dismiss();
                prepareProject();
                HelpLauncher.openScriptEditor(activity);
            });
        } else {
            secondary.setText(R.string.gs_btn_type_first);
            secondary.setOnClickListener(v -> {
                dialog.dismiss();
                prepareProject();
                HelpLauncher.insertInConsole(activity, guide.getSteps().get(0));
            });
        }
        InputUtils.applyHandPointer(run, secondary);
        dialog.setContentView(sheet);
        dialog.show();
    }

    // =====================================================================
    // Sample data
    // =====================================================================

    private void bindSamples() {
        ChipGroup group = root.findViewById(R.id.groupSampleDatasets);
        group.removeAllViews();
        for (SampleDatasets d : SampleDatasets.values()) {
            Chip chip = new Chip(activity);
            chip.setText(sampleLabel(d));
            chip.setEnsureMinTouchTargetSize(false);
            chip.setChipIconResource(R.drawable.ic_table_chart_24);
            chip.setOnClickListener(v -> openConsoleRunning(d.loadCommand()));
            InputUtils.applyHandPointer(chip);
            group.addView(chip);
        }
    }

    private int sampleLabel(SampleDatasets d) {
        switch (d) {
            case AUTO: return R.string.gs_sample_auto;
            case CENSUS: return R.string.gs_sample_census;
            case NLSW_PANEL: return R.string.gs_sample_nlsw_panel;
            case CLINIC: return R.string.gs_sample_clinic;
            case TSMACRO:
            default: return R.string.gs_sample_tsmacro;
        }
    }

    // =====================================================================

    /** The console works in the active project; make sure there is one. */
    private void prepareProject() {
        try {
            Project active = ProjectManager.getActiveProject(activity);
            if (active != null) ProjectManager.setActiveProject(activity, active);
        } catch (ProjectManager.ProjectOperationException ignored) {
            // The console reports a storage problem itself when it opens.
        }
    }

    private void openConsoleRunning(String script) {
        prepareProject();
        HelpLauncher.runInConsole(activity, script);
    }
}
