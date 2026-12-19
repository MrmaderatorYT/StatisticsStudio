package com.ccs.statisticstudio.ui.graphexport;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.graph.GraphColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * Colour chooser with a hex field and a grid of ready-made swatches.
 *
 * <p>The grid covers the palettes a researcher is likely to want (Okabe-Ito, Stata's
 * s2color, Material, greys) so most choices take one tap; the hex field takes anything
 * else, e.g. a journal's house colour.
 */
public final class ColorPickerDialog {

    /** Receives the chosen colour; 0 means "back to the default". */
    public interface Listener {
        void onColorChosen(int argb);
    }

    static final int[] SWATCHES = {
            // Okabe-Ito
            0xFF000000, 0xFFE69F00, 0xFF56B4E9, 0xFF009E73, 0xFFF0E442, 0xFF0072B2, 0xFFD55E00, 0xFFCC79A7,
            // Stata s2color
            0xFF1A476F, 0xFF90353B, 0xFF55752F, 0xFFE37E00, 0xFF6E8E84, 0xFFC10534, 0xFF938DD2, 0xFFCAC27E,
            // Material
            0xFF0B57D0, 0xFFE53E3E, 0xFF146C2E, 0xFFB26B00, 0xFF6B3FA0, 0xFFC2410C, 0xFF00897B, 0xFFAD1457,
            0xFF7FCFFF, 0xFFF2B8B5, 0xFF6DD58C, 0xFFF8D067, 0xFFC5A3FF, 0xFFFFB77C, 0xFF80DEEA, 0xFFF48FB1,
            // Greys and paper colours
            0xFFFFFFFF, 0xFFF5F5F5, 0xFFE0E0E0, 0xFFBDBDBD, 0xFF9E9E9E, 0xFF616161, 0xFF303030, 0xFF0C0E13,
    };

    private ColorPickerDialog() {
    }

    /** Columns of the swatch grid: one palette per row. */
    static final int GRID_COLUMNS = 8;
    private static final int MAX_CELL_DP = 32;
    private static final int MIN_CELL_DP = 20;
    static final int CELL_MARGIN_DP = 3;
    /** Horizontal padding of the dialog content, each side. */
    static final int CONTENT_PADDING_DP = 24;
    /** Space the alert dialog window leaves to each screen edge. */
    private static final int WINDOW_INSET_DP = 24;
    /** Widest an alert dialog window gets on large screens. */
    private static final int MAX_WINDOW_DP = 560;

    /**
     * Side of one swatch, in dp, so that a full row of {@link #GRID_COLUMNS} fits inside the
     * dialog on a screen {@code screenWidthDp} wide (on a 360dp phone the window leaves
     * about 264dp for the grid, less than eight 32dp swatches with their margins).
     */
    static int swatchCellDp(int screenWidthDp) {
        int window = Math.min(MAX_WINDOW_DP, Math.max(0, screenWidthDp - 2 * WINDOW_INSET_DP));
        int available = window - 2 * CONTENT_PADDING_DP;
        int cell = available / GRID_COLUMNS - 2 * CELL_MARGIN_DP;
        return Math.max(MIN_CELL_DP, Math.min(MAX_CELL_DP, cell));
    }

    /**
     * @param showDefault offers a "Default" button that reports 0
     * @return the dialog, already showing, so its owner can dismiss it with itself
     */
    public static androidx.appcompat.app.AlertDialog show(Context context, CharSequence title, int initial,
                                                          boolean showDefault, Listener listener) {
        float density = context.getResources().getDisplayMetrics().density;
        int pad = Math.round(CONTENT_PADDING_DP * density);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(8 * density), pad, 0);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);

        View preview = new View(context);
        int previewSize = Math.round(48 * density);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(previewSize, previewSize);
        plp.setMarginEnd(Math.round(16 * density));
        row.addView(preview, plp);

        TextInputLayout til = new TextInputLayout(context);
        til.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        til.setHint(context.getString(R.string.color_picker_hex));
        TextInputEditText hex = new TextInputEditText(til.getContext());
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
        hex.setTypeface(android.graphics.Typeface.MONOSPACE);
        hex.setSingleLine(true);
        til.addView(hex, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(til, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row);

        int[] chosen = {GraphColors.opaque(initial == 0 ? GraphColors.BLACK : initial)};
        paintSwatch(preview, chosen[0], previewSize / 2f);
        hex.setText(GraphColors.toHex(chosen[0]));

        GridLayout grid = new GridLayout(context);
        grid.setColumnCount(GRID_COLUMNS);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = Math.round(12 * density);
        glp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        int cell = Math.round(swatchCellDp(context.getResources().getConfiguration().screenWidthDp) * density);
        int margin = Math.round(CELL_MARGIN_DP * density);
        for (int color : SWATCHES) {
            View swatch = new View(context);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cell;
            lp.height = cell;
            lp.setMargins(margin, margin, margin, margin);
            paintSwatch(swatch, color, cell / 2f);
            swatch.setContentDescription(GraphColors.toHex(color));
            swatch.setClickable(true);
            swatch.setFocusable(true);
            swatch.setOnClickListener(v -> hex.setText(GraphColors.toHex(color)));
            grid.addView(swatch, lp);
        }
        root.addView(grid, glp);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
                .setTitle(title != null ? title : context.getString(R.string.color_picker_title))
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null);
        if (showDefault) {
            builder.setNeutralButton(R.string.color_picker_default, (d, w) -> listener.onColorChosen(0));
        }
        androidx.appcompat.app.AlertDialog dialog = builder.create();

        hex.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                Integer c = parse(s);
                til.setError(c == null ? context.getString(R.string.color_picker_invalid) : null);
                if (c != null) {
                    chosen[0] = c;
                    paintSwatch(preview, c, previewSize / 2f);
                }
                android.widget.Button ok = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE);
                if (ok != null) ok.setEnabled(c != null);
            }
        });

        dialog.setOnShowListener(d -> dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    Integer c = parse(hex.getText());
                    if (c == null) return;
                    listener.onColorChosen(c);
                    dialog.dismiss();
                }));
        dialog.show();
        return dialog;
    }

    @Nullable
    private static Integer parse(CharSequence text) {
        if (text == null) return null;
        String s = text.toString().trim();
        if (!GraphColors.isHex(s)) return null;
        return GraphColors.opaque(GraphColors.parseHex(s));
    }

    /** Paints {@code view} as a round swatch with a hairline ring, so white stays visible. */
    static void paintSwatch(View view, int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setCornerRadius(radius);
        d.setColor(color);
        int ring = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOutline, 0xFF888888);
        d.setStroke(Math.max(1, Math.round(view.getResources().getDisplayMetrics().density)), ring);
        view.setBackground(d);
        view.setBackgroundTintList((ColorStateList) null);
    }
}
