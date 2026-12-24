package com.ccs.statisticstudio.ui.gallery;

import android.content.Context;
import android.graphics.Typeface;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.ui.InputUtils;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/** Chips that show and change the variables put into one gap of a command. */
public final class SlotPicker {

    private final Context context;
    private final GraphGallery.Variables variables;
    private final Runnable onChange;

    public SlotPicker(Context context, GraphGallery.Variables variables, Runnable onChange) {
        this.context = context;
        this.variables = variables;
        this.onChange = onChange;
    }

    /** @param chosen the variables of every gap; one already used elsewhere is not offered */
    public ChipGroup chips(GraphGallery.Slot slot, List<String> names, List<List<String>> chosen) {
        ChipGroup group = new ChipGroup(context);
        for (String name : new ArrayList<>(names)) {
            Chip chip = new Chip(context);
            chip.setText(name);
            chip.setTypeface(Typeface.MONOSPACE);
            if (slot.max == 1) {
                // A single choice is changed in place rather than removed and added again.
                chip.setOnClickListener(v -> pick(slot, names, chosen));
                chip.setCloseIconResource(R.drawable.ic_expand_more_16);
                chip.setCloseIconVisible(true);
                chip.setCloseIconContentDescription(context.getString(R.string.gallery_change, name));
                chip.setOnCloseIconClickListener(v -> pick(slot, names, chosen));
            } else {
                chip.setCloseIconVisible(true);
                chip.setCloseIconContentDescription(context.getString(R.string.gallery_remove, name));
                chip.setOnCloseIconClickListener(v -> {
                    names.remove(name);
                    onChange.run();
                });
            }
            InputUtils.applyHandPointer(chip);
            group.addView(chip);
        }
        if (names.size() < slot.max) {
            Chip add = new Chip(context);
            add.setText(names.isEmpty() ? R.string.builder_pick : R.string.builder_add);
            add.setChipIconResource(R.drawable.ic_add_24);
            add.setChipIconVisible(true);
            add.setOnClickListener(v -> pick(slot, names, chosen));
            InputUtils.applyHandPointer(add);
            group.addView(add);
        }
        return group;
    }

    private void pick(GraphGallery.Slot slot, List<String> names, List<List<String>> chosen) {
        List<String> free = variables.matching(slot);
        for (List<String> taken : chosen) free.removeAll(taken);
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(context).setTitle(slot.label);
        if (free.isEmpty()) {
            dialog.setMessage(R.string.gallery_none_fits).setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        String[] items = free.toArray(new String[0]);
        dialog.setItems(items, (d, which) -> {
            if (slot.max == 1) names.clear();
            names.add(items[which]);
            onChange.run();
        }).show();
    }
}
