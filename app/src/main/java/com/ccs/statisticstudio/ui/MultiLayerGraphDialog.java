package com.ccs.statisticstudio.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Full-screen viewer for a multi-layer {@code twoway} graph.
 *
 * <p>Offers a quick PNG share and the full export dialog (PNG, SVG or PDF with a chosen
 * background, size and colours). Both are produced by the same renderer that painted the
 * screen, so what is exported is what was seen.
 */
public class MultiLayerGraphDialog extends Dialog {

    private final GraphSpec spec;
    private final File exportDirectory;

    /**
     * @param exportDirectory where "SVG" writes its file, normally the active project folder
     */
    public MultiLayerGraphDialog(@NonNull Context context, GraphSpec spec, File exportDirectory) {
        super(context, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        this.spec = spec;
        this.exportDirectory = exportDirectory;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.dialog_multi_graph);

        if (getWindow() != null) {
            getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        TextView title = findViewById(R.id.tvMultiGraphTitle);
        TextView subtitle = findViewById(R.id.tvMultiGraphSubtitle);
        MultiLayerChartView chart = findViewById(R.id.multiLayerChart);
        MaterialButton btnClose = findViewById(R.id.btnMultiGraphClose);
        MaterialButton btnShare = findViewById(R.id.btnMultiGraphShare);
        MaterialButton btnSvg = findViewById(R.id.btnMultiGraphSvg);
        MaterialButton btnReset = findViewById(R.id.btnMultiGraphReset);

        InputUtils.applyHandPointer(btnClose, btnShare, btnSvg, btnReset);
        com.ccs.statisticstudio.ui.graphexport.HeaderActions.compactIfNarrow(btnSvg, btnShare);

        chart.setSpec(spec);
        if (spec != null && !spec.getTitle().isEmpty()) {
            title.setText(spec.getTitle());
        }
        int layers = spec != null ? spec.getLayers().size() : 0;
        // Trees, bars, panels and the like are drawn whole and have no layers to count.
        subtitle.setText(layers > 0 ? getContext().getString(R.string.subtitle_graph_layers, layers)
                : getContext().getString(R.string.subtitle_graph_gestures));

        btnClose.setOnClickListener(v -> dismiss());
        btnReset.setOnClickListener(v -> chart.resetTransform());
        btnShare.setOnClickListener(v -> sharePng(chart));
        // Opens the export dialog: PNG/SVG/PDF, background, size, colours, live preview.
        btnSvg.setOnClickListener(v -> com.ccs.statisticstudio.ui.graphexport.GraphExportDialog.open(
                getContext(), spec, exportDirectory));
    }

    private void sharePng(MultiLayerChartView chart) {
        try {
            Bitmap bitmap = chart.captureBitmap();
            File imagesFolder = new File(getContext().getCacheDir(), "images");
            if (!imagesFolder.exists() && !imagesFolder.mkdirs()) {
                throw new IllegalStateException("cannot create cache directory");
            }
            File file = new File(imagesFolder, "stat_twoway.png");
            try (FileOutputStream out = new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            }

            Uri uri = FileProvider.getUriForFile(getContext(),
                    getContext().getPackageName() + ".fileprovider", file);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("image/png");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getContext().startActivity(Intent.createChooser(share,
                    getContext().getString(R.string.title_graph_layers)));
        } catch (Exception e) {
            Toast.makeText(getContext(),
                    getContext().getString(R.string.msg_svg_export_failed, String.valueOf(e.getMessage())),
                    Toast.LENGTH_SHORT).show();
        }
    }
}
