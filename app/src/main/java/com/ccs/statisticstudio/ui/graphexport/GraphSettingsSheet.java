package com.ccs.statisticstudio.ui.graphexport;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.graph.GraphLayer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.ccs.statisticstudio.ui.MultiLayerChartView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;

/**
 * Graph rendering settings: default colour scheme, background, grid, line width, font
 * scale, legend position and antialiasing.
 *
 * <p>Every change is saved at once and shown on a sample graph, and every chart in the
 * app picks it up the next time it draws. The export dialog starts from these values.
 */
public class GraphSettingsSheet extends BottomSheetDialogFragment {

    private GraphStyle style;
    private MultiLayerChartView preview;
    private GraphStyleControls controls;

    public static GraphSettingsSheet newInstance() {
        return new GraphSettingsSheet();
    }

    @Override
    public int getTheme() {
        return R.style.Widget_StatisticStudio_BottomSheetDialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.setOnShowListener(d -> {
            FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
            }
        });
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.layout_graph_settings_sheet, container, false);
        style = GraphSettings.load(requireContext());

        preview = view.findViewById(R.id.chartGraphSettingsPreview);
        GraphSpec sample = sampleGraph(getString(R.string.graph_sample_title));
        preview.setSpec(sample);

        controls = new GraphStyleControls(view, style,
                ThemeManager.isDarkMode(requireContext()), false);
        controls.setSpec(sample);

        MaterialButton clearSeries = view.findViewById(R.id.btnGraphSettingsClearSeries);
        Runnable updateClear = () -> clearSeries.setVisibility(
                style.hasSeriesOverrides() ? View.VISIBLE : View.GONE);
        updateClear.run();

        controls.setOnChange(() -> {
            persist();
            updateClear.run();
        });
        clearSeries.setOnClickListener(v -> {
            style.clearSeriesOverrides();
            controls.refresh();
            persist();
            updateClear.run();
        });

        MaterialButton reset = view.findViewById(R.id.btnGraphSettingsReset);
        reset.setOnClickListener(v -> {
            GraphStyle defaults = new GraphStyle();
            style.scheme = defaults.scheme;
            style.background = defaults.background;
            style.customBackground = defaults.customBackground;
            style.grid = defaults.grid;
            style.lineScale = defaults.lineScale;
            style.fontScale = defaults.fontScale;
            style.legend = defaults.legend;
            style.antialias = defaults.antialias;
            style.textTone = defaults.textTone;
            style.clearSeriesOverrides();
            controls.refresh();
            persist();
            updateClear.run();
        });
        return view;
    }

    @Override
    public void onDestroyView() {
        // A colour picker left open would leak its window when the activity restarts.
        if (controls != null) controls.dismissPopups();
        super.onDestroyView();
    }

    private void persist() {
        GraphSettings.save(requireContext(), style);
        preview.refreshPalette();
        preview.invalidate();
    }

    /** A small three-layer graph that shows off every setting: points, a fit and a line. */
    static GraphSpec sampleGraph(String title) {
        int n = 24;
        double[] x = new double[n];
        double[] y = new double[n];
        double[] y2 = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = i;
            // Deterministic scatter around a trend, so the preview never jumps.
            y[i] = 10 + 0.8 * i + 3 * Math.sin(i * 1.7);
            y2[i] = 6 + 0.5 * i + 2 * Math.cos(i * 0.6);
        }
        GraphLayer points = new GraphLayer(GraphLayer.Kind.SCATTER, "y", "x");
        points.setData(x, y);
        GraphLayer fit = new GraphLayer(GraphLayer.Kind.LFIT, "y", "x");
        fit.setFit(new double[]{0, n - 1}, new double[]{10, 10 + 0.8 * (n - 1)});
        GraphLayer line = new GraphLayer(GraphLayer.Kind.LINE, "z", "x");
        line.setData(x, y2);
        return new GraphSpec()
                .setTitle(title)
                .setXTitle("x")
                .setYTitle("y")
                .addLayer(points)
                .addLayer(fit)
                .addLayer(line);
    }
}
