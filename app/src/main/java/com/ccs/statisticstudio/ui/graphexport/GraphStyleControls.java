package com.ccs.statisticstudio.ui.graphexport;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.graph.GraphColors;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.LegendPosition;
import com.ccs.statisticstudio.graph.PaletteScheme;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

import java.util.List;
import java.util.Locale;

/**
 * Binds {@code view_graph_style_options} to a {@link GraphStyle}.
 *
 * <p>The export dialog and the rendering settings sheet show the same controls; this
 * class keeps them behaving identically. Every change is written into the style and
 * reported through {@link #setOnChange}, which is where the caller redraws its preview
 * (and, for the settings sheet, persists).
 */
public final class GraphStyleControls {

    private static final int DEFAULT_SWATCHES = 6;

    private final Context context;
    private final View root;
    private final GraphStyle style;
    private final boolean darkTheme;
    /** Swatches show file colours (export dialog) rather than on-screen ones (settings). */
    private final boolean forFile;
    private GraphSpec spec;
    private Runnable onChange = () -> { };
    private boolean binding;

    private final ChipGroup schemeGroup;
    private final ChipGroup backgroundGroup;
    private final ChipGroup toneGroup;
    private final ChipGroup legendGroup;
    private final LinearLayout seriesRow;
    private final MaterialButton resetSeries;
    private final Slider lineSlider;
    private final Slider fontSlider;
    private final TextView lineValue;
    private final TextView fontValue;
    private final MaterialSwitch gridSwitch;
    private final MaterialSwitch antialiasSwitch;
    private Chip customBackgroundChip;
    /** The colour picker on screen, if any; dismissed with the controls' owner. */
    private android.app.Dialog picker;

    /**
     * @param forFile true in the export dialog, where the swatches show the colours the
     *                file gets; false in the rendering settings, where they show the screen's
     */
    public GraphStyleControls(View root, GraphStyle style, boolean darkTheme, boolean forFile) {
        this.context = root.getContext();
        this.root = root;
        this.style = style;
        this.darkTheme = darkTheme;
        this.forFile = forFile;

        schemeGroup = root.findViewById(R.id.groupGxScheme);
        backgroundGroup = root.findViewById(R.id.groupGxBackground);
        toneGroup = root.findViewById(R.id.groupGxTextTone);
        legendGroup = root.findViewById(R.id.groupGxLegend);
        seriesRow = root.findViewById(R.id.rowGxSeries);
        resetSeries = root.findViewById(R.id.btnGxResetSeries);
        lineSlider = root.findViewById(R.id.sliderGxLine);
        fontSlider = root.findViewById(R.id.sliderGxFont);
        lineValue = root.findViewById(R.id.tvGxLineValue);
        fontValue = root.findViewById(R.id.tvGxFontValue);
        gridSwitch = root.findViewById(R.id.switchGxGrid);
        antialiasSwitch = root.findViewById(R.id.switchGxAntialias);

        buildChoiceChips();
        lineSlider.addOnChangeListener((s, value, fromUser) -> {
            lineValue.setText(formatScale(value));
            if (fromUser) {
                style.lineScale = value;
                changed();
            }
        });
        fontSlider.addOnChangeListener((s, value, fromUser) -> {
            fontValue.setText(formatScale(value));
            if (fromUser) {
                style.fontScale = value;
                changed();
            }
        });
        lineSlider.setLabelFormatter(GraphStyleControls::formatScale);
        fontSlider.setLabelFormatter(GraphStyleControls::formatScale);
        gridSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (binding) return;
            style.grid = checked;
            changed();
        });
        antialiasSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (binding) return;
            style.antialias = checked;
            changed();
        });
        resetSeries.setOnClickListener(v -> {
            style.clearSeriesOverrides();
            changed();
            refresh();
        });
        refresh();
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = (onChange != null) ? onChange : () -> { };
    }

    /** The graph whose layers get one swatch each; null shows the scheme's first colours. */
    public void setSpec(GraphSpec spec) {
        this.spec = spec;
        buildSeriesSwatches();
    }

    /** Hides the antialias switch where it has no meaning (vector formats). */
    public void setAntialiasVisible(boolean visible) {
        antialiasSwitch.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    public View getRoot() {
        return root;
    }

    private void showPicker(android.app.Dialog dialog) {
        dismissPopups();
        picker = dialog;
    }

    /**
     * Closes a colour picker opened from these controls. Their owner calls this when it
     * goes away (dismissal, activity restart), so the picker's window does not leak.
     */
    public void dismissPopups() {
        if (picker != null) {
            if (picker.isShowing()) picker.dismiss();
            picker = null;
        }
    }

    private void changed() {
        if (binding) return;
        buildSeriesSwatches();
        updateCustomChip();
        onChange.run();
    }

    private void buildChoiceChips() {
        addChoice(schemeGroup, R.string.graph_scheme_default, () -> style.scheme == PaletteScheme.DEFAULT,
                () -> setScheme(PaletteScheme.DEFAULT));
        addChoice(schemeGroup, R.string.graph_scheme_stata, () -> style.scheme == PaletteScheme.STATA,
                () -> setScheme(PaletteScheme.STATA));
        addChoice(schemeGroup, R.string.graph_scheme_okabe, () -> style.scheme == PaletteScheme.OKABE_ITO,
                () -> setScheme(PaletteScheme.OKABE_ITO));
        addChoice(schemeGroup, R.string.graph_scheme_gray, () -> style.scheme == PaletteScheme.GRAYSCALE,
                () -> setScheme(PaletteScheme.GRAYSCALE));
        addChoice(schemeGroup, R.string.graph_scheme_mono, () -> style.scheme == PaletteScheme.MONOCHROME,
                () -> setScheme(PaletteScheme.MONOCHROME));

        addChoice(backgroundGroup, R.string.graph_bg_theme,
                () -> style.background == GraphStyle.Background.THEME,
                () -> style.background = GraphStyle.Background.THEME);
        addChoice(backgroundGroup, R.string.graph_bg_white,
                () -> style.background == GraphStyle.Background.WHITE,
                () -> style.background = GraphStyle.Background.WHITE);
        addChoice(backgroundGroup, R.string.graph_bg_transparent,
                () -> style.background == GraphStyle.Background.TRANSPARENT,
                () -> style.background = GraphStyle.Background.TRANSPARENT);
        customBackgroundChip = addChoice(backgroundGroup, R.string.graph_bg_custom,
                () -> style.background == GraphStyle.Background.CUSTOM, null);
        customBackgroundChip.setOnClickListener(v -> {
            // Keep the previous choice checked until a colour is actually picked.
            refresh();
            showPicker(ColorPickerDialog.show(context, context.getString(R.string.graph_bg_custom),
                    style.customBackground, false, color -> {
                        style.background = GraphStyle.Background.CUSTOM;
                        style.customBackground = color;
                        changed();
                        refresh();
                    }));
        });

        addChoice(toneGroup, R.string.graph_text_auto, () -> style.textTone == GraphStyle.TextTone.AUTO,
                () -> style.textTone = GraphStyle.TextTone.AUTO);
        addChoice(toneGroup, R.string.graph_text_dark, () -> style.textTone == GraphStyle.TextTone.DARK,
                () -> style.textTone = GraphStyle.TextTone.DARK);
        addChoice(toneGroup, R.string.graph_text_light, () -> style.textTone == GraphStyle.TextTone.LIGHT,
                () -> style.textTone = GraphStyle.TextTone.LIGHT);

        addChoice(legendGroup, R.string.graph_legend_bottom, () -> style.legend == LegendPosition.BOTTOM,
                () -> style.legend = LegendPosition.BOTTOM);
        addChoice(legendGroup, R.string.graph_legend_top, () -> style.legend == LegendPosition.TOP,
                () -> style.legend = LegendPosition.TOP);
        addChoice(legendGroup, R.string.graph_legend_right, () -> style.legend == LegendPosition.RIGHT,
                () -> style.legend = LegendPosition.RIGHT);
        addChoice(legendGroup, R.string.graph_legend_off, () -> style.legend == LegendPosition.HIDDEN,
                () -> style.legend = LegendPosition.HIDDEN);
    }

    private void setScheme(PaletteScheme scheme) {
        style.scheme = scheme;
        // A new scheme is a request for its colours; stale per-series picks would hide it.
        style.clearSeriesOverrides();
    }

    /** A checkable chip whose checked state is read from {@code isChecked} on refresh. */
    private Chip addChoice(ChipGroup group, int label, java.util.function.BooleanSupplier isChecked,
                           Runnable select) {
        Chip chip = new Chip(context);
        chip.setText(label);
        chip.setCheckable(true);
        chip.setTag(isChecked);
        if (select != null) {
            chip.setOnClickListener(v -> {
                select.run();
                changed();
                refresh();
            });
        }
        group.addView(chip);
        return chip;
    }

    /** Re-reads every control from the style. */
    public void refresh() {
        binding = true;
        try {
            for (ChipGroup group : new ChipGroup[]{schemeGroup, backgroundGroup, toneGroup, legendGroup}) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child instanceof Chip && child.getTag() instanceof java.util.function.BooleanSupplier) {
                        ((Chip) child).setChecked(((java.util.function.BooleanSupplier) child.getTag()).getAsBoolean());
                    }
                }
            }
            lineSlider.setValue(snap(style.lineScale, lineSlider));
            fontSlider.setValue(snap(style.fontScale, fontSlider));
            lineValue.setText(formatScale(lineSlider.getValue()));
            fontValue.setText(formatScale(fontSlider.getValue()));
            gridSwitch.setChecked(style.grid);
            antialiasSwitch.setChecked(style.antialias);
        } finally {
            binding = false;
        }
        updateCustomChip();
        buildSeriesSwatches();
    }

    private void updateCustomChip() {
        if (customBackgroundChip == null) return;
        if (style.background == GraphStyle.Background.CUSTOM) {
            customBackgroundChip.setText(GraphColors.toHex(style.customBackground));
            customBackgroundChip.setChipIconVisible(true);
            customBackgroundChip.setChipIcon(swatchDrawable(style.customBackground));
        } else {
            customBackgroundChip.setText(R.string.graph_bg_custom);
            customBackgroundChip.setChipIconVisible(false);
        }
    }

    private android.graphics.drawable.Drawable swatchDrawable(int color) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        d.setStroke(2, 0x66888888);
        int size = Math.round(18 * context.getResources().getDisplayMetrics().density);
        d.setSize(size, size);
        return d;
    }

    /** One tappable swatch per series, coloured as the graph will be drawn. */
    private void buildSeriesSwatches() {
        seriesRow.removeAllViews();
        List<GraphLayer> layers = (spec != null) ? spec.getLayers() : null;
        int count = (layers != null && !layers.isEmpty()) ? layers.size() : DEFAULT_SWATCHES;
        int[] colors = style.resolveSeries(darkTheme, count, forFile);
        float density = context.getResources().getDisplayMetrics().density;
        int size = Math.round(36 * density);

        for (int i = 0; i < count; i++) {
            int index = (layers != null && !layers.isEmpty()) ? layers.get(i).getColorIndex() : i;
            String label = (layers != null && !layers.isEmpty() && !layers.get(i).getLegendLabel().isEmpty())
                    ? layers.get(i).getLegendLabel()
                    : context.getString(R.string.graph_series_n, i + 1);
            int color = colors[Math.abs(index) % colors.length];

            LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            int pad = Math.round(6 * density);
            item.setPadding(pad, pad, pad, pad);
            item.setClickable(true);
            item.setFocusable(true);
            item.setBackgroundResource(resolveSelectableBackground());
            item.setContentDescription(label + " " + GraphColors.toHex(color));

            View swatch = new View(context);
            item.addView(swatch, new LinearLayout.LayoutParams(size, size));
            ColorPickerDialog.paintSwatch(swatch, color, size / 2f);

            TextView text = new TextView(context);
            text.setText(label);
            text.setMaxLines(1);
            text.setMaxWidth(Math.round(84 * density));
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.setTextAppearance(R.style.TextAppearance_StatisticStudio_Caption);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Math.round(2 * density);
            item.addView(text, tlp);

            final int seriesIndex = index;
            item.setOnClickListener(v -> showPicker(ColorPickerDialog.show(context, label, color, true, picked -> {
                style.setSeriesColor(seriesIndex, picked);
                changed();
            })));
            seriesRow.addView(item);
        }
        resetSeries.setVisibility(style.hasSeriesOverrides() ? View.VISIBLE : View.INVISIBLE);
    }

    private int resolveSelectableBackground() {
        android.util.TypedValue tv = new android.util.TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        return tv.resourceId;
    }

    private static float snap(float v, Slider slider) {
        float step = slider.getStepSize();
        float from = slider.getValueFrom();
        float to = slider.getValueTo();
        float clamped = Math.max(from, Math.min(to, v));
        if (step <= 0) return clamped;
        float snapped = from + Math.round((clamped - from) / step) * step;
        return Math.max(from, Math.min(to, snapped));
    }

    static String formatScale(float v) {
        return String.format(Locale.US, "%.2f×", v);
    }
}
