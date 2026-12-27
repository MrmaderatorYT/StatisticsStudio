package com.ccs.statisticstudio.ui.report;

import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.commands.AdvancedHelpUk;
import com.ccs.statisticstudio.graph.GraphExport;
import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.LegacyGraphs;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.ui.InputUtils;
import com.ccs.statisticstudio.ui.console.ConsoleEntry;
import com.ccs.statisticstudio.ui.graphexport.GraphImageExporter;
import com.ccs.statisticstudio.ui.graphexport.GraphSettings;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.checkbox.MaterialCheckBox;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Chooses results of the session and turns them into one PDF or Word file. */
public class ReportSheet extends BottomSheetDialogFragment {

    /** What the sheet needs from the screen that opens it. */
    public interface Host {
        List<ConsoleEntry> getReportEntries();

        DataFrame getBuilderDataFrame();
    }

    private static final String ARG_ONLY = "only";
    private static final String STATE_CHOSEN = "chosen";
    private static final int MOST_LISTED = 60;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private final Handler main = new Handler(Looper.getMainLooper());
    private Host host;
    /** The results on offer, in the order of the session, and whether each one is chosen. */
    private final List<ConsoleEntry> offered = new ArrayList<>();
    private boolean[] chosen = new boolean[0];
    private EditText title;
    private MaterialCheckBox explain;
    private MaterialButtonToggleGroup format;
    private View save;
    private View share;
    private View progress;
    private boolean writing;

    /** @param only position in the console of the one result to start with, or -1 for all analyses */
    public static ReportSheet newInstance(int only) {
        ReportSheet sheet = new ReportSheet();
        Bundle args = new Bundle();
        args.putInt(ARG_ONLY, only);
        sheet.setArguments(args);
        return sheet;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof Host) host = (Host) context;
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
        return inflater.inflate(R.layout.sheet_report, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        title = view.findViewById(R.id.etReportTitle);
        explain = view.findViewById(R.id.cbReportExplain);
        format = view.findViewById(R.id.groupReportFormat);
        save = view.findViewById(R.id.btnReportSave);
        share = view.findViewById(R.id.btnReportShare);
        progress = view.findViewById(R.id.progressReport);

        List<ConsoleEntry> all = host == null ? new ArrayList<>() : host.getReportEntries();
        int only = requireArguments().getInt(ARG_ONLY, -1);
        ConsoleEntry first = only >= 0 && only < all.size() ? all.get(only) : null;
        for (ConsoleEntry e : all) if (Report.fits(e)) offered.add(e);
        while (offered.size() > MOST_LISTED && offered.get(0) != first) offered.remove(0);
        boolean[] saved = savedInstanceState == null ? null : savedInstanceState.getBooleanArray(STATE_CHOSEN);
        chosen = new boolean[offered.size()];
        for (int i = 0; i < chosen.length; i++) {
            ConsoleEntry e = offered.get(i);
            chosen[i] = saved != null && saved.length == chosen.length ? saved[i]
                    : first != null ? e == first : Report.isAnalysis(e);
        }

        LinearLayout list = view.findViewById(R.id.listReportResults);
        for (int i = offered.size() - 1; i >= 0; i--) {
            int at = i;
            MaterialCheckBox box = (MaterialCheckBox) getLayoutInflater()
                    .inflate(R.layout.item_report_result, list, false);
            box.setText(offered.get(i).command);
            box.setChecked(chosen[i]);
            box.setOnCheckedChangeListener((b, on) -> {
                chosen[at] = on;
                refresh();
            });
            InputUtils.applyHandPointer(box);
            list.addView(box);
        }
        view.findViewById(R.id.tvReportEmpty).setVisibility(offered.isEmpty() ? View.VISIBLE : View.GONE);
        if (savedInstanceState == null) title.setText(R.string.report_default_title);
        save.setOnClickListener(v -> write(false));
        share.setOnClickListener(v -> write(true));
        InputUtils.applyHandPointer(save, share, explain);
        refresh();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBooleanArray(STATE_CHOSEN, chosen);
    }

    private void refresh() {
        boolean any = false;
        for (boolean c : chosen) any |= c;
        save.setEnabled(any && !writing);
        share.setEnabled(any && !writing);
        progress.setVisibility(writing ? View.VISIBLE : View.INVISIBLE);
    }

    private Report build() {
        List<ConsoleEntry> entries = new ArrayList<>();
        for (int i = 0; i < chosen.length; i++) if (chosen[i]) entries.add(offered.get(i));
        Report.Labels words = new Report.Labels();
        words.variable = getString(R.string.col_variable);
        words.coefficient = getString(R.string.col_coefficient);
        words.stdError = getString(R.string.col_std_err);
        words.pValue = getString(R.string.report_p);
        words.interval = getString(R.string.report_interval);
        words.baseLevel = getString(R.string.coef_base_level);
        words.observations = getString(R.string.stat_obs);
        words.graph = getString(R.string.report_graph);
        DataFrame df = host.getBuilderDataFrame();
        String name = title.getText().toString().trim();
        Locale locale = new Locale(AdvancedHelpUk.ukrainianActive() ? "uk" : "en");
        String date = DateFormat.getDateInstance(DateFormat.LONG, locale).format(new Date());
        return Report.build(name.isEmpty() ? getString(R.string.report_default_title) : name,
                getString(R.string.report_caption, date), entries, explain.isChecked(), words, e -> graph(e, df));
    }

    @Nullable
    private static GraphSpec graph(ConsoleEntry e, DataFrame df) {
        if (e.getGraphSpec() != null) return e.getGraphSpec();
        try {
            return LegacyGraphs.build(df, e.getGraphType(), e.getGraphY(), e.getGraphX(), e.getGraphSlope(),
                    e.getGraphIntercept());
        } catch (RuntimeException noLonger) {
            // The data the graph was drawn from are gone; the rest of the result still counts.
            return null;
        }
    }

    private void write(boolean toShare) {
        if (host == null || writing) return;
        Report report = build();
        boolean word = format.getCheckedButtonId() == R.id.btnReportWord;
        String mime = word ? "application/vnd.openxmlformats-officedocument.wordprocessingml.document" : "application/pdf";
        String fileName = report.baseName() + (word ? ".docx" : ".pdf");
        Context app = requireContext().getApplicationContext();
        // Paper is white whatever the theme of the screen.
        GraphExportOptions options = new GraphExportOptions();
        options.style = GraphSettings.load(app);
        options.style.background = GraphStyle.Background.WHITE;
        writing = true;
        refresh();
        WORKER.execute(() -> {
            String message = null;
            Uri shared = null;
            try {
                File folder = new File(app.getCacheDir(), "reports");
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    throw new IOException(app.getString(R.string.graph_export_err_folder, folder.getName()));
                }
                File file = new File(folder, fileName);
                if (word) {
                    WordReport.write(report, file, (spec, w, h) -> {
                        GraphExportOptions o = options.copy();
                        o.width = w;
                        o.height = h;
                        return GraphImageExporter.encodePng(spec, o, false);
                    });
                } else {
                    try (OutputStream out = new FileOutputStream(file)) {
                        PdfReport.write(report, spec -> GraphExport.palette(spec, options, false), out);
                    }
                }
                if (toShare) {
                    shared = FileProvider.getUriForFile(app, app.getPackageName() + ".fileprovider", file);
                } else {
                    message = app.getString(R.string.graph_export_done_downloads,
                            "Statistics Studio/" + toDownloads(app, file, mime));
                }
            } catch (IOException | RuntimeException e) {
                message = app.getString(R.string.report_failed, e.getMessage() != null ? e.getMessage()
                        : app.getString(R.string.graph_export_err_unknown));
            } catch (OutOfMemoryError e) {
                message = app.getString(R.string.report_failed, app.getString(R.string.report_too_large));
            }
            String said = message;
            Uri uri = shared;
            main.post(() -> finish(app, said, uri, mime));
        });
    }

    private void finish(Context app, @Nullable String said, @Nullable Uri uri, String mime) {
        writing = false;
        if (said != null) Toast.makeText(app, said, Toast.LENGTH_LONG).show();
        if (!isAdded() || getView() == null) return;
        refresh();
        if (uri == null) return;
        Intent send = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, getString(R.string.graph_export_share)));
    }

    /** Copies the file to the public Downloads folder; returns the name it got there. */
    private static String toDownloads(Context app, File file, String mime) throws IOException {
        ContentResolver resolver = app.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, file.getName());
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Statistics Studio");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException(app.getString(R.string.graph_export_err_downloads));
        try (InputStream in = new FileInputStream(file); OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) throw new IOException(app.getString(R.string.graph_export_err_open));
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        } catch (IOException | RuntimeException e) {
            resolver.delete(uri, null, null);
            throw e;
        }
        values.clear();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(uri, values, null, null);
        try (android.database.Cursor c = resolver.query(uri,
                new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        }
        return file.getName();
    }
}
