package com.ccs.statisticstudio.ui;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds an estimation command from menus instead of memory.
 *
 * <p>The command being assembled stays on screen the whole time. That is deliberate: a
 * dialog that hides what it produces leaves the user dependent on it forever, whereas one
 * that shows its output teaches the language, and the same user is soon typing
 * {@code regress price mpg, robust} directly.
 */
public class CommandBuilderSheet extends BottomSheetDialogFragment {

    /** What the sheet hands back when the user is done. */
    public interface Host {
        void onBuilderRun(String command);

        void onBuilderInsert(String command);

        DataFrame getBuilderDataFrame();
    }

    /** One estimator the builder can write. */
    private static class Model {
        final String command;
        final String label;
        final boolean allowsMultipleRegressors;

        Model(String command, String label, boolean allowsMultipleRegressors) {
            this.command = command;
            this.label = label;
            this.allowsMultipleRegressors = allowsMultipleRegressors;
        }
    }

    private static final List<Model> MODELS = new ArrayList<>();

    static {
        MODELS.add(new Model("regress", "regress", true));
        MODELS.add(new Model("logit", "logit", true));
        MODELS.add(new Model("probit", "probit", true));
        MODELS.add(new Model("poisson", "poisson", true));
        MODELS.add(new Model("ologit", "ologit", true));
        MODELS.add(new Model("mlogit", "mlogit", true));
        MODELS.add(new Model("summarize", "summarize", true));
        MODELS.add(new Model("correlate", "correlate", true));
        MODELS.add(new Model("tabulate", "tabulate", false));
        MODELS.add(new Model("histogram", "histogram", false));
    }

    private Host host;
    private Model model = MODELS.get(0);
    private String dependent;
    private final List<String> independent = new ArrayList<>();
    private String vce = "";

    private MaterialButton dependentButton;
    private ChipGroup independentGroup;
    private ChipGroup vceGroup;
    private android.widget.TextView preview;

    @Override
    public int getTheme() {
        return R.style.Widget_StatisticStudio_BottomSheetDialog;
    }

    @Override
    public void onAttach(@NonNull android.content.Context context) {
        super.onAttach(context);
        if (context instanceof Host) host = (Host) context;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_command_builder, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ((android.widget.TextView) view.findViewById(R.id.tvBuilderCategory))
                .setText(R.string.builder_category);
        ((android.widget.TextView) view.findViewById(R.id.tvBuilderTitle))
                .setText(R.string.builder_title);

        dependentButton = view.findViewById(R.id.btnBuilderDependent);
        independentGroup = view.findViewById(R.id.groupBuilderIndependent);
        vceGroup = view.findViewById(R.id.groupBuilderVce);
        preview = view.findViewById(R.id.tvBuilderPreview);

        DataFrame df = (host != null) ? host.getBuilderDataFrame() : null;
        List<String> numeric = numericVariables(df);
        if (!numeric.isEmpty()) dependent = numeric.get(0);

        buildModelChips(view.findViewById(R.id.groupBuilderModel));
        buildVceChips();

        dependentButton.setOnClickListener(v -> pickVariable(numeric, chosen -> {
            dependent = chosen;
            independent.remove(chosen);
            refresh();
        }));

        view.findViewById(R.id.btnBuilderInsert).setOnClickListener(v -> {
            if (host != null) host.onBuilderInsert(buildCommand());
            dismiss();
        });
        view.findViewById(R.id.btnBuilderRun).setOnClickListener(v -> {
            if (host != null) host.onBuilderRun(buildCommand());
            dismiss();
        });

        refresh();
    }

    private void buildModelChips(ChipGroup group) {
        for (Model candidate : MODELS) {
            Chip chip = new Chip(requireContext());
            chip.setText(candidate.label);
            chip.setTypeface(android.graphics.Typeface.MONOSPACE);
            chip.setCheckable(true);
            chip.setChecked(candidate == model);
            chip.setOnClickListener(v -> {
                model = candidate;
                if (!candidate.allowsMultipleRegressors && independent.size() > 1) {
                    // tabulate and histogram take a single variable; silently keeping the
                    // extras would produce a command that fails.
                    String first = independent.get(0);
                    independent.clear();
                    independent.add(first);
                }
                refresh();
            });
            group.addView(chip);
        }
    }

    private void buildVceChips() {
        String[][] options = {
                {"", getString(R.string.builder_vce_plain)},
                {"robust", getString(R.string.builder_vce_robust)},
        };
        for (String[] option : options) {
            Chip chip = new Chip(requireContext());
            chip.setText(option[1]);
            chip.setCheckable(true);
            chip.setChecked(option[0].equals(vce));
            chip.setOnClickListener(v -> {
                vce = option[0];
                refresh();
            });
            vceGroup.addView(chip);
        }
    }

    /** Rebuilds the regressor chips and the command preview. */
    private void refresh() {
        DataFrame df = (host != null) ? host.getBuilderDataFrame() : null;
        List<String> numeric = numericVariables(df);

        dependentButton.setText(dependent != null ? dependent : getString(R.string.builder_pick));

        independentGroup.removeAllViews();
        for (String name : new ArrayList<>(independent)) {
            Chip chip = new Chip(requireContext());
            chip.setText(name);
            chip.setTypeface(android.graphics.Typeface.MONOSPACE);
            chip.setCloseIconVisible(true);
            chip.setOnCloseIconClickListener(v -> {
                independent.remove(name);
                refresh();
            });
            independentGroup.addView(chip);
        }

        Chip add = new Chip(requireContext());
        add.setText(R.string.builder_add);
        add.setChipIconResource(R.drawable.ic_add_24);
        add.setChipIconVisible(true);
        add.setOnClickListener(v -> {
            List<String> available = new ArrayList<>(numeric);
            available.remove(dependent);
            available.removeAll(independent);
            pickVariable(available, chosen -> {
                if (!model.allowsMultipleRegressors) independent.clear();
                independent.add(chosen);
                refresh();
            });
        });
        independentGroup.addView(add);

        preview.setText(". " + buildCommand());
    }

    /** The command the current selections describe. */
    private String buildCommand() {
        StringBuilder sb = new StringBuilder(model.command);
        if (dependent != null && !dependent.isEmpty()) {
            sb.append(' ').append(dependent);
        }
        for (String name : independent) {
            sb.append(' ').append(name);
        }
        if (!vce.isEmpty() && supportsVce()) {
            sb.append(", ").append(vce);
        }
        return sb.toString();
    }

    /** Only the estimators accept a variance option; a tabulation does not. */
    private boolean supportsVce() {
        switch (model.command) {
            case "regress":
            case "logit":
            case "probit":
            case "poisson":
            case "ologit":
            case "mlogit":
                return true;
            default:
                return false;
        }
    }

    private interface OnPick {
        void onPicked(String name);
    }

    private void pickVariable(List<String> names, OnPick callback) {
        if (names.isEmpty()) {
            android.widget.Toast.makeText(requireContext(),
                    R.string.builder_no_variables, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = names.toArray(new String[0]);
        new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.builder_pick)
                .setItems(items, (d, which) -> callback.onPicked(items[which]))
                .show();
    }

    private static List<String> numericVariables(DataFrame df) {
        List<String> out = new ArrayList<>();
        if (df == null) return out;
        for (Series s : df.getColumns()) {
            if (s.isNumeric()) out.add(s.getName());
        }
        return out;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        return super.onCreateDialog(savedInstanceState);
    }
}
