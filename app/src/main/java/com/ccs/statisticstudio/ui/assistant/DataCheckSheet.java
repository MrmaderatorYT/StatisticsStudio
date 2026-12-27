package com.ccs.statisticstudio.ui.assistant;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.ui.CommandBuilderSheet;
import com.ccs.statisticstudio.ui.InputUtils;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.checkbox.MaterialCheckBox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Shows what {@link DataCheck} found and runs the commands of the chosen fixes. */
public class DataCheckSheet extends BottomSheetDialogFragment {

    private static final String STATE_CHOSEN = "chosen";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CommandBuilderSheet.Host host;
    private final List<DataCheck.Issue> issues = new ArrayList<>();
    private boolean[] chosen = new boolean[0];
    private View run;

    /** Looks through the data off the main thread and reports back on it. */
    public static void check(@Nullable DataFrame df, Consumer<List<DataCheck.Issue>> result) {
        WORKER.execute(() -> {
            List<DataCheck.Issue> found;
            try {
                found = DataCheck.find(df);
            } catch (RuntimeException changedMeanwhile) {
                // A command changed the data while they were being read.
                found = new ArrayList<>();
            }
            List<DataCheck.Issue> done = found;
            MAIN.post(() -> result.accept(done));
        });
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof CommandBuilderSheet.Host) host = (CommandBuilderSheet.Host) context;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_data_check, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        run = view.findViewById(R.id.btnCheckRun);
        run.setOnClickListener(v -> {
            List<DataCheck.Issue> picked = new ArrayList<>();
            for (int i = 0; i < chosen.length; i++) if (chosen[i]) picked.add(issues.get(i));
            if (picked.isEmpty() || host == null) return;
            host.onBuilderRun(DataCheck.script(picked));
            dismiss();
        });
        InputUtils.applyHandPointer(run);
        DataFrame df = host == null ? null : host.getBuilderDataFrame();
        TextView state = view.findViewById(R.id.tvCheckState);
        if (df == null || df.getRowCount() == 0) {
            state.setText(R.string.gallery_no_data);
            return;
        }
        boolean[] saved = savedInstanceState == null ? null : savedInstanceState.getBooleanArray(STATE_CHOSEN);
        check(df, found -> {
            if (getView() == null) return;
            issues.clear();
            issues.addAll(found);
            chosen = new boolean[issues.size()];
            state.setText(R.string.check_clean);
            state.setVisibility(issues.isEmpty() ? View.VISIBLE : View.GONE);
            for (int i = 0; i < chosen.length; i++) {
                DataCheck.Issue issue = issues.get(i);
                chosen[i] = issue.changes
                        && (saved != null && saved.length == chosen.length ? saved[i] : issue.sure);
                if (issue.changes) addChange(view, issue, i);
                else addLook(view, issue);
            }
            refresh();
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBooleanArray(STATE_CHOSEN, chosen);
    }

    private void addChange(View view, DataCheck.Issue issue, int at) {
        view.findViewById(R.id.tvCheckSubtitle).setVisibility(View.VISIBLE);
        view.findViewById(R.id.tvCheckChange).setVisibility(View.VISIBLE);
        LinearLayout list = view.findViewById(R.id.listCheckChange);
        View row = getLayoutInflater().inflate(R.layout.item_check_change, list, false);
        MaterialCheckBox box = row.findViewById(R.id.cbCheckIssue);
        box.setText(getString(issue.text, issue.args));
        box.setChecked(chosen[at]);
        box.setOnCheckedChangeListener((b, on) -> {
            chosen[at] = on;
            refresh();
        });
        InputUtils.applyHandPointer(box);
        ((TextView) row.findViewById(R.id.tvCheckCommand)).setText(issue.script);
        list.addView(row);
    }

    private void addLook(View view, DataCheck.Issue issue) {
        view.findViewById(R.id.tvCheckLook).setVisibility(View.VISIBLE);
        LinearLayout list = view.findViewById(R.id.listCheckLook);
        View row = getLayoutInflater().inflate(R.layout.item_check_look, list, false);
        String said = getString(issue.text, issue.args);
        ((TextView) row.findViewById(R.id.tvCheckIssue)).setText(said);
        View show = row.findViewById(R.id.btnCheckShow);
        show.setContentDescription(getString(R.string.check_look) + ": " + said);
        show.setOnClickListener(v -> {
            if (host != null) host.onBuilderRun(issue.script);
            dismiss();
        });
        InputUtils.applyHandPointer(show);
        list.addView(row);
    }

    private void refresh() {
        boolean any = false;
        for (boolean c : chosen) any |= c;
        run.setEnabled(any);
        boolean fixable = false;
        for (DataCheck.Issue issue : issues) fixable |= issue.changes;
        run.setVisibility(fixable ? View.VISIBLE : View.GONE);
    }
}
