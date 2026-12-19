package com.ccs.statisticstudio.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class GraphViewerDialog extends Dialog {
    private final String type;
    private final String yVar;
    private final String xVar;
    private final double slope;
    private final double intercept;
    private final DataFrame df;
    private File exportDirectory;

    public GraphViewerDialog(@NonNull Context context, DataFrame df,
                             String type, String yVar, String xVar,
                             double slope, double intercept) {
        super(context, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        this.df = df;
        this.type = type;
        this.yVar = yVar;
        this.xVar = xVar;
        this.slope = slope;
        this.intercept = intercept;
    }

    /** Where the export dialog's "To project" action writes. */
    public GraphViewerDialog setExportDirectory(File exportDirectory) {
        this.exportDirectory = exportDirectory;
        return this;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.dialog_graph_viewer);

        if (getWindow() != null) {
            getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        TextView tvHeader = findViewById(R.id.tvGraphHeader);
        TextView tvSub = findViewById(R.id.tvGraphSubtitle);
        StatChartView chartView = findViewById(R.id.statChartView);
        Button btnClose = findViewById(R.id.btnCloseGraph);
        Button btnShare = findViewById(R.id.btnShareGraph);

        btnClose.setOnClickListener(v -> dismiss());

        Button btnDownload = findViewById(R.id.btnDownloadGraph);
        com.ccs.statisticstudio.ui.graphexport.HeaderActions.compactIfNarrow(
                (com.google.android.material.button.MaterialButton) btnDownload,
                (com.google.android.material.button.MaterialButton) btnShare);
        btnDownload.setOnClickListener(v -> com.ccs.statisticstudio.ui.graphexport.GraphExportDialog.open(
                getContext(),
                com.ccs.statisticstudio.graph.LegacyGraphs.build(df, type, yVar, xVar, slope, intercept),
                exportDirectory));

        btnShare.setOnClickListener(v -> {
            try {
                Bitmap bmp = chartView.captureBitmap();
                File imagesFolder = new File(getContext().getCacheDir(), "images");
                if (!imagesFolder.exists()) imagesFolder.mkdirs();
                File file = new File(imagesFolder, "stat_plot.png");
                FileOutputStream out = new FileOutputStream(file);
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
                out.flush();
                out.close();

                Uri contentUri = FileProvider.getUriForFile(getContext(),
                        getContext().getPackageName() + ".fileprovider", file);
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("image/png");
                shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
                shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                getContext().startActivity(Intent.createChooser(shareIntent, getContext().getString(R.string.title_graph_viewer)));
            } catch (Exception e) {
                Toast.makeText(getContext(), getContext().getString(R.string.msg_share_failed,
                        String.valueOf(e.getMessage())), Toast.LENGTH_SHORT).show();
            }
        });

        if (type.equals("scatter")) {
            tvHeader.setText(getContext().getString(R.string.graph_title_scatter, yVar, xVar));
            if (slope != 0.0 || intercept != 0.0) {
                tvSub.setText(String.format(Locale.US, "Fitted OLS line: %s = %.4f * %s + %.4f",
                        yVar, slope, xVar, intercept));
            }

            Series sy = df.getColumn(yVar);
            Series sx = df.getColumn(xVar);
            if (sy != null && sx != null) {
                List<Double> xData = new ArrayList<>();
                List<Double> yData = new ArrayList<>();
                for (int i = 0; i < df.getRowCount(); i++) {
                    xData.add(sx.getDouble(i));
                    yData.add(sy.getDouble(i));
                }
                chartView.setScatterData(xVar, yVar, xData, yData, true, slope, intercept);
            }
        } else if (type.equals("histogram")) {
            tvHeader.setText(getContext().getString(R.string.graph_title_histogram, xVar));
            tvSub.setText(R.string.graph_sub_histogram);

            Series sx = df.getColumn(xVar);
            if (sx != null) {
                List<Double> data = new ArrayList<>();
                for (int i = 0; i < df.getRowCount(); i++) {
                    data.add(sx.getDouble(i));
                }
                chartView.setHistogramData(xVar, data);
            }
        } else if (type.equals("line")) {
            tvHeader.setText(getContext().getString(R.string.graph_title_line, yVar, xVar));
            tvSub.setText(R.string.graph_sub_line);

            Series sy = df.getColumn(yVar);
            Series sx = df.getColumn(xVar);
            if (sy != null && sx != null) {
                List<Double> xData = new ArrayList<>();
                List<Double> yData = new ArrayList<>();
                for (int i = 0; i < df.getRowCount(); i++) {
                    xData.add(sx.getDouble(i));
                    yData.add(sy.getDouble(i));
                }
                chartView.setLineData(xVar, yVar, xData, yData);
            }
        } else if (type.equals("box")) {
            tvHeader.setText(getContext().getString(R.string.graph_title_box, xVar));
            tvSub.setText(R.string.graph_sub_box);

            Series sx = df.getColumn(xVar);
            if (sx != null) {
                List<Double> data = new ArrayList<>();
                for (int i = 0; i < df.getRowCount(); i++) {
                    data.add(sx.getDouble(i));
                }
                chartView.setBoxData(xVar, data);
            }
        }
    }
}
