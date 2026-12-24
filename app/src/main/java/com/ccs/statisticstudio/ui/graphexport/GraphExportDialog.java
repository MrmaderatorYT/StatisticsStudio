package com.ccs.statisticstudio.ui.graphexport;

import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.ccs.statisticstudio.ui.InputUtils;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen dialog for downloading a graph.
 *
 * <p>Choose PNG, SVG or PDF; a background (theme, white, transparent or any colour); a
 * size preset or exact pixels, a text/line scale and any DPI; a colour scheme and per-series
 * colours; line width, font size, grid and legend. The preview is rendered by the same
 * code that writes the file, so what is shown is what is saved. The file can go to a
 * location the user picks, straight to Downloads, to the share sheet or into the active
 * project folder.
 *
 * <p>Normally shown through {@link GraphExportDialogFragment} (see {@link #open}), which
 * keeps the choices and a pending "Save as" across an activity restart such as rotation.
 */
public class GraphExportDialog extends Dialog {

    /** Asks the system file picker for a destination; the answer comes back through {@link #writeToDocument}. */
    public interface DocumentPicker {
        void pick(GraphExportOptions snapshot, String fileName);
    }

    private static final float[] SCALE_CHOICES = {0f, 1f, 1.5f, 2f, 3f};
    private static final long PREVIEW_DELAY_MS = 90;

    private final GraphSpec spec;
    @Nullable
    private final File projectDirectory;
    private final String baseName;
    private final boolean darkTheme;
    private final GraphExportOptions options;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable previewTask = this::renderPreview;

    private FrameLayout previewFrame;
    private ImageView previewImage;
    private TextView info;
    private ChipGroup sizeGroup;
    private ChipGroup scaleGroup;
    private ChipGroup dpiGroup;
    private TextInputLayout widthLayout;
    private TextInputLayout heightLayout;
    private TextInputEditText widthField;
    private TextInputEditText heightField;
    private TextInputLayout dpiLayout;
    private TextInputEditText dpiField;
    private GraphStyleControls styleControls;
    private LinearProgressIndicator progress;
    private View[] actionButtons;
    private Bitmap previewBitmap;
    private boolean syncingSize;
    /**
     * False while the width/height fields hold something unusable. {@link #options} then
     * still has the last valid size, so nothing may be previewed or written from it.
     */
    private boolean sizeFieldsValid = true;
    /** False while the DPI field holds something unusable; {@link #options} keeps the last valid DPI. */
    private boolean dpiFieldValid = true;
    /** Why the DPI field is unusable, for the info line; null when it is fine. */
    @Nullable
    private String dpiProblem;
    /**
     * The size last chosen by hand and the DPI it was chosen at. A new DPI resizes a PNG from
     * these, so its printed size stays put and does not drift with every keystroke.
     */
    private int baseWidth;
    private int baseHeight;
    private int baseDpi;
    /** Exports in flight; the actions stay disabled until they finish. */
    private int exportsRunning;
    @Nullable
    private final DocumentPicker documentPicker;

    /**
     * @param projectDirectory where "To project" copies the file; null hides that action
     */
    public GraphExportDialog(@NonNull Context context, @NonNull GraphSpec spec,
                             @Nullable File projectDirectory) {
        this(context, spec, projectDirectory, null, null);
    }

    /**
     * @param initial        choices to start from (restored state); null uses the saved defaults
     * @param documentPicker opens the system "Save as" picker; null makes Save write to Downloads
     */
    public GraphExportDialog(@NonNull Context context, @NonNull GraphSpec spec,
                             @Nullable File projectDirectory, @Nullable GraphExportOptions initial,
                             @Nullable DocumentPicker documentPicker) {
        super(context, R.style.ThemeOverlay_StatisticStudio_FullScreenDialog);
        this.spec = spec;
        this.projectDirectory = projectDirectory;
        this.baseName = GraphExportOptions.baseNameFor(spec.getTitle());
        this.darkTheme = ThemeManager.isDarkMode(context);
        this.options = (initial != null) ? initial.copy() : GraphSettings.exportDefaults(context);
        this.documentPicker = documentPicker;
    }

    /** Opens the dialog, or explains why it cannot when there is nothing to export. */
    public static void open(Context context, @Nullable GraphSpec spec, @Nullable File projectDirectory) {
        if (spec == null || spec.isEmpty()) {
            Toast.makeText(context, R.string.graph_export_no_graph, Toast.LENGTH_SHORT).show();
            return;
        }
        FragmentActivity activity = findActivity(context);
        if (activity != null) {
            FragmentManager fm = activity.getSupportFragmentManager();
            if (!fm.isStateSaved()) {
                GraphExportDialogFragment.show(fm, spec, projectDirectory);
            }
            return;
        }
        new GraphExportDialog(context, spec, projectDirectory).show();
    }

    /** The current choices, for saving the dialog's state. */
    public GraphExportOptions getOptions() {
        return options.copy();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(getContext().getResources().getBoolean(R.bool.graph_export_wide)
                ? R.layout.dialog_graph_export_wide : R.layout.dialog_graph_export);
        if (getWindow() != null) {
            getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            applySystemBarInsets(getWindow().getDecorView().findViewById(android.R.id.content));
        }

        previewFrame = findViewById(R.id.frameGxPreview);
        previewImage = findViewById(R.id.ivGxPreview);
        info = findViewById(R.id.tvGxInfo);
        progress = findViewById(R.id.progressGx);

        ImageButton close = findViewById(R.id.btnGxClose);
        close.setOnClickListener(v -> dismiss());

        MaterialButton makeDefault = findViewById(R.id.btnGxMakeDefault);
        makeDefault.setOnClickListener(v -> {
            GraphSettings.save(getContext(), options.style);
            Toast.makeText(getContext(), R.string.graph_export_saved_default, Toast.LENGTH_SHORT).show();
        });

        bindFileOptions();

        styleControls = new GraphStyleControls(findViewById(R.id.groupGxScheme).getRootView(),
                options.style, darkTheme, true);
        styleControls.setSpec(spec);
        styleControls.setOnChange(this::optionsChanged);

        bindActions();
        updateFormatDependentUi();

        previewFrame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) schedulePreview();
        });
        schedulePreview();
    }

    @Override
    public void dismiss() {
        release();
        super.dismiss();
    }

    /**
     * Also reached when the activity goes away without dismissing the dialog: without this
     * the idle worker thread would keep the dialog, and through it the old activity, alive.
     */
    @Override
    public void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }

    private void release() {
        main.removeCallbacks(previewTask);
        if (styleControls != null) styleControls.dismissPopups();
        // Running exports finish; the thread then ends instead of idling forever.
        worker.shutdown();
    }

    /** Keeps the content clear of the status and navigation bars on edge-to-edge windows. */
    private static void applySystemBarInsets(@Nullable View content) {
        if (content == null) return;
        int left = content.getPaddingLeft();
        int top = content.getPaddingTop();
        int right = content.getPaddingRight();
        int bottom = content.getPaddingBottom();
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                            | androidx.core.view.WindowInsetsCompat.Type.ime());
            v.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom);
            return insets;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(content);
    }

    // ---------------------------------------------------------------------
    // File options
    // ---------------------------------------------------------------------

    private void bindFileOptions() {
        MaterialButtonToggleGroup formats = findViewById(R.id.toggleGxFormat);
        int checked = options.format == GraphExportOptions.Format.SVG ? R.id.btnGxSvg
                : options.format == GraphExportOptions.Format.PDF ? R.id.btnGxPdf : R.id.btnGxPng;
        formats.check(checked);
        formats.addOnButtonCheckedListener((group, id, isChecked) -> {
            if (!isChecked) return;
            if (id == R.id.btnGxSvg) options.format = GraphExportOptions.Format.SVG;
            else if (id == R.id.btnGxPdf) options.format = GraphExportOptions.Format.PDF;
            else options.format = GraphExportOptions.Format.PNG;
            updateFormatDependentUi();
            // What the field says may be possible in one format and not in another.
            readDpiField();
            optionsChanged();
        });

        sizeGroup = findViewById(R.id.groupGxSize);
        for (GraphExportOptions.SizePreset preset : GraphExportOptions.PRESETS) {
            Chip chip = choiceChip(sizeGroup, preset.label);
            chip.setTag(preset);
            chip.setOnClickListener(v -> {
                options.width = preset.width;
                options.height = preset.height;
                syncSizeFields();
                sizeChosen();
                optionsChanged();
            });
        }
        Chip custom = choiceChip(sizeGroup, getContext().getString(R.string.graph_size_custom));
        custom.setOnClickListener(v -> {
            widthField.requestFocus();
            syncSizeChips();
        });

        widthLayout = findViewById(R.id.tilGxWidth);
        heightLayout = findViewById(R.id.tilGxHeight);
        widthField = findViewById(R.id.etGxWidth);
        heightField = findViewById(R.id.etGxHeight);
        TextWatcher sizeWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (syncingSize) return;
                readSizeFields();
            }
        };
        widthField.addTextChangedListener(sizeWatcher);
        heightField.addTextChangedListener(sizeWatcher);
        syncSizeFields();

        scaleGroup = findViewById(R.id.groupGxScale);
        for (float scale : SCALE_CHOICES) {
            String label = (scale == 0f) ? getContext().getString(R.string.graph_scale_auto)
                    : (scale == Math.rint(scale) ? String.format(Locale.US, "%.0f×", scale)
                    : String.format(Locale.US, "%.1f×", scale));
            Chip chip = choiceChip(scaleGroup, label);
            chip.setChecked(Math.abs(options.scale - scale) < 0.01f);
            chip.setOnClickListener(v -> {
                options.scale = scale;
                optionsChanged();
            });
        }

        dpiGroup = findViewById(R.id.groupGxDpi);
        dpiLayout = findViewById(R.id.tilGxDpi);
        dpiField = findViewById(R.id.etGxDpi);
        dpiLayout.setHint(getContext().getString(R.string.graph_export_dpi_field,
                GraphExportOptions.MIN_DPI, GraphExportOptions.MAX_DPI));
        for (int dpi : GraphExportOptions.DPI_CHOICES) {
            Chip chip = choiceChip(dpiGroup, String.valueOf(dpi));
            chip.setTag(dpi);
            // The field's watcher applies it, so a chip and a typed value act alike.
            chip.setOnClickListener(v -> dpiField.setText(String.valueOf(dpi)));
        }
        Chip customDpi = choiceChip(dpiGroup, getContext().getString(R.string.graph_size_custom));
        customDpi.setOnClickListener(v -> {
            dpiField.requestFocus();
            dpiField.selectAll();
            syncDpiChips();
        });
        dpiField.setText(String.valueOf(options.dpi));
        syncDpiChips();
        rememberBase();
        dpiField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                readDpiField();
            }
        });
    }

    /** Checks the chip matching the DPI field, or "Custom". */
    private void syncDpiChips() {
        int shown = GraphExportOptions.parseDpiField(dpiField.getText());
        Chip customChip = null;
        boolean matched = false;
        for (int i = 0; i < dpiGroup.getChildCount(); i++) {
            Chip chip = (Chip) dpiGroup.getChildAt(i);
            Object tag = chip.getTag();
            if (tag instanceof Integer) {
                boolean match = (Integer) tag == shown;
                chip.setChecked(match);
                matched |= match;
            } else {
                customChip = chip;
            }
        }
        if (customChip != null) customChip.setChecked(!matched);
    }

    /**
     * Applies the DPI field. For a PNG it also sets the pixels, as {@code dpi} does in R:
     * the picture prints at the same size with more or fewer dots. A PDF keeps its pixels
     * and changes the page size; an SVG has no resolution.
     */
    private void readDpiField() {
        syncDpiChips();
        int dpi = GraphExportOptions.parseDpiField(dpiField.getText());
        if (dpi < 0) {
            dpiRejected(getContext().getString(R.string.graph_export_bad_dpi,
                    GraphExportOptions.MIN_DPI, GraphExportOptions.MAX_DPI));
            return;
        }
        if (dpi != options.dpi && options.format == GraphExportOptions.Format.PNG) {
            int w = GraphExportOptions.sideAtDpi(baseWidth, baseDpi, dpi);
            int h = GraphExportOptions.sideAtDpi(baseHeight, baseDpi, dpi);
            if (!GraphExportOptions.isValidSide(w) || !GraphExportOptions.isValidSide(h)) {
                dpiRejected(getContext().getString(R.string.graph_export_dpi_size, dpi, w, h,
                        GraphExportOptions.MIN_SIDE, GraphExportOptions.MAX_SIDE));
                return;
            }
            options.width = w;
            options.height = h;
            options.dpi = dpi;
            syncSizeFields();
        } else if (dpi != options.dpi) {
            options.dpi = dpi;
            rememberBase();
        }
        dpiAccepted();
        optionsChanged();
    }

    private void dpiAccepted() {
        dpiFieldValid = true;
        dpiProblem = null;
        dpiLayout.setError(null);
    }

    private void dpiRejected(String problem) {
        dpiFieldValid = false;
        dpiProblem = problem;
        dpiLayout.setError(options.format == GraphExportOptions.Format.SVG ? null : " ");
        updateInfo();
    }

    /**
     * After the size was picked or typed: these pixels are wanted at the DPI the field
     * shows, even one the previous size could not be resized to.
     */
    private void sizeChosen() {
        int dpi = GraphExportOptions.parseDpiField(dpiField.getText());
        if (dpi > 0) {
            options.dpi = dpi;
            dpiAccepted();
        }
        rememberBase();
    }

    private void rememberBase() {
        baseWidth = options.width;
        baseHeight = options.height;
        baseDpi = options.dpi;
    }

    /** Whether every field that matters for the format shows a usable value. */
    private boolean fieldsValid() {
        return sizeFieldsValid && (dpiFieldValid || options.format == GraphExportOptions.Format.SVG);
    }

    private Chip choiceChip(ChipGroup group, String label) {
        Chip chip = new Chip(getContext());
        chip.setText(label);
        chip.setCheckable(true);
        group.addView(chip);
        return chip;
    }

    private void syncSizeFields() {
        sizeFieldsValid = true;
        syncingSize = true;
        try {
            widthField.setText(String.valueOf(options.width));
            heightField.setText(String.valueOf(options.height));
            widthLayout.setError(null);
            heightLayout.setError(null);
        } finally {
            syncingSize = false;
        }
        syncSizeChips();
    }

    /** Checks the preset chip matching the size, or "Custom". */
    private void syncSizeChips() {
        Chip customChip = null;
        boolean matched = false;
        for (int i = 0; i < sizeGroup.getChildCount(); i++) {
            Chip chip = (Chip) sizeGroup.getChildAt(i);
            Object tag = chip.getTag();
            if (tag instanceof GraphExportOptions.SizePreset) {
                GraphExportOptions.SizePreset p = (GraphExportOptions.SizePreset) tag;
                boolean match = p.width == options.width && p.height == options.height;
                chip.setChecked(match);
                matched |= match;
            } else {
                customChip = chip;
            }
        }
        if (customChip != null) customChip.setChecked(!matched);
    }

    private void readSizeFields() {
        int w = GraphExportOptions.parseSideField(widthField.getText());
        int h = GraphExportOptions.parseSideField(heightField.getText());
        widthLayout.setError(w > 0 ? null : " ");
        heightLayout.setError(h > 0 ? null : " ");
        sizeFieldsValid = w > 0 && h > 0;
        if (!sizeFieldsValid) {
            // A preview queued by an earlier keystroke must not bring the old size back.
            main.removeCallbacks(previewTask);
            updateInfo();
            return;
        }
        options.width = w;
        options.height = h;
        syncSizeChips();
        sizeChosen();
        optionsChanged();
    }

    private void updateFormatDependentUi() {
        // Antialiasing only affects pixels; transparency is impossible on a PDF page.
        styleControls.setAntialiasVisible(options.format == GraphExportOptions.Format.PNG);
        boolean dpiMatters = options.format != GraphExportOptions.Format.SVG;
        dpiGroup.setEnabled(dpiMatters);
        dpiLayout.setEnabled(dpiMatters);
        for (int i = 0; i < dpiGroup.getChildCount(); i++) dpiGroup.getChildAt(i).setEnabled(dpiMatters);
    }

    private void optionsChanged() {
        updateInfo();
        schedulePreview();
    }

    private void updateInfo() {
        if (!sizeFieldsValid || !options.hasValidSize()) {
            info.setText(getContext().getString(R.string.graph_export_bad_size,
                    GraphExportOptions.MIN_SIDE, GraphExportOptions.MAX_SIDE));
            refreshActions();
            return;
        }
        if (!fieldsValid()) {
            info.setText(dpiProblem);
            refreshActions();
            return;
        }
        StringBuilder sb = new StringBuilder(getContext().getString(R.string.graph_export_info,
                options.width, options.height, options.format.name(), options.dpi));
        GraphStyle effective = options.effectiveStyle();
        if (effective.background == GraphStyle.Background.TRANSPARENT) {
            sb.append(" · ").append(getContext().getString(R.string.graph_export_info_transparent));
        } else if (options.style.background == GraphStyle.Background.TRANSPARENT) {
            sb.append('\n').append(getContext().getString(R.string.graph_export_pdf_no_alpha));
        }
        boolean tooLarge = options.exceedsMemoryBudget();
        if (tooLarge) sb.append('\n').append(getContext().getString(R.string.graph_export_too_large));
        info.setText(sb);
        refreshActions();
    }

    // ---------------------------------------------------------------------
    // Preview
    // ---------------------------------------------------------------------

    private void schedulePreview() {
        main.removeCallbacks(previewTask);
        main.postDelayed(previewTask, PREVIEW_DELAY_MS);
    }

    /**
     * Renders the export at preview size: the same layout canvas as the file, scaled down
     * to fit the frame, over a checkerboard so a transparent background shows as one.
     */
    private void renderPreview() {
        if (!sizeFieldsValid || !options.hasValidSize() || previewFrame == null) return;
        int frameW = previewFrame.getWidth() - previewFrame.getPaddingLeft() - previewFrame.getPaddingRight();
        int frameH = previewFrame.getHeight() - previewFrame.getPaddingTop() - previewFrame.getPaddingBottom();
        if (frameW <= 0 || frameH <= 0) return;

        float aspect = (float) options.width / options.height;
        int pw = frameW;
        int ph = Math.round(pw / aspect);
        if (ph > frameH) {
            ph = frameH;
            pw = Math.round(ph * aspect);
        }
        // Rendering the preview larger than the file would only invent detail.
        float shrink = Math.min(1f, (float) options.width / pw);
        int bw = Math.max(1, Math.round(pw * shrink));
        int bh = Math.max(1, Math.round(ph * shrink));

        // The file's own logical canvas, only scaled down: a scale() field would be clamped
        // for large exports and make the preview's text bigger than the file's.
        Bitmap bitmap;
        try {
            bitmap = GraphImageExporter.renderBitmap(spec, options, darkTheme, bw, bh);
        } catch (OutOfMemoryError e) {
            return;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(pw, ph, Gravity.CENTER);
        previewImage.setLayoutParams(lp);
        previewImage.setBackground(new CheckerboardDrawable(
                Math.round(6 * getContext().getResources().getDisplayMetrics().density)));
        previewImage.setImageBitmap(bitmap);
        if (previewBitmap != null && previewBitmap != bitmap) previewBitmap.recycle();
        previewBitmap = bitmap;
        updateInfo();
    }

    // ---------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------

    private void bindActions() {
        MaterialButton saveAs = findViewById(R.id.btnGxSaveAs);
        MaterialButton downloads = findViewById(R.id.btnGxDownloads);
        MaterialButton share = findViewById(R.id.btnGxShare);
        MaterialButton project = findViewById(R.id.btnGxProject);
        actionButtons = new View[]{saveAs, downloads, share, project};
        InputUtils.applyHandPointer(saveAs, downloads, share, project);

        if (projectDirectory == null) project.setVisibility(View.GONE);

        saveAs.setOnClickListener(v -> saveAs());
        downloads.setOnClickListener(v -> saveToDownloads());
        share.setOnClickListener(v -> share());
        project.setOnClickListener(v -> copyToProject());
    }

    private void setActionsEnabled(boolean enabled) {
        if (actionButtons == null) return;
        for (View b : actionButtons) b.setEnabled(enabled);
    }

    /** Enables the actions only for a size and DPI the fields really show, and not mid-export. */
    private void refreshActions() {
        setActionsEnabled(exportsRunning == 0 && options.canExport(fieldsValid()));
    }

    private String fileName() {
        return options.fileName(baseName);
    }

    /** Lets the user pick any location through the system file picker. */
    private void saveAs() {
        if (!fieldsValid()) return;
        GraphExportOptions snapshot = options.copy();
        if (documentPicker == null) {
            saveToDownloads();
            return;
        }
        documentPicker.pick(snapshot, snapshot.fileName(baseName));
    }

    /** Writes {@code snapshot} to a document the system picker returned. */
    public void writeToDocument(Uri uri, GraphExportOptions snapshot) {
        runExport(snapshot, () -> {
            ContentResolver resolver = getContext().getContentResolver();
            try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException(getContext().getString(R.string.graph_export_err_open));
                GraphImageExporter.write(spec, snapshot, darkTheme, out);
            }
            return getContext().getString(R.string.graph_export_done,
                    displayName(uri, snapshot.fileName(baseName)));
        });
    }

    /** Writes into the public Downloads folder through MediaStore; no permission needed. */
    private void saveToDownloads() {
        GraphExportOptions snapshot = options.copy();
        String name = snapshot.fileName(baseName);
        runExport(snapshot, () -> {
            ContentResolver resolver = getContext().getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, snapshot.format.getMimeType());
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/Statistics Studio");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException(getContext().getString(R.string.graph_export_err_downloads));
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException(getContext().getString(R.string.graph_export_err_open));
                GraphImageExporter.write(spec, snapshot, darkTheme, out);
            } catch (IOException | RuntimeException e) {
                resolver.delete(uri, null, null);
                throw e;
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
            return getContext().getString(R.string.graph_export_done_downloads,
                    "Statistics Studio/" + displayName(uri, name));
        });
    }

    /** Writes to the cache and hands the file to the share sheet via the FileProvider. */
    private void share() {
        GraphExportOptions snapshot = options.copy();
        String name = snapshot.fileName(baseName);
        runExport(snapshot, () -> {
            File folder = new File(getContext().getCacheDir(), "images");
            if (!folder.isDirectory() && !folder.mkdirs()) {
                throw new IOException(getContext().getString(R.string.graph_export_err_folder, folder.getName()));
            }
            File file = new File(folder, name);
            try (OutputStream out = new FileOutputStream(file)) {
                GraphImageExporter.write(spec, snapshot, darkTheme, out);
            }
            Uri uri = FileProvider.getUriForFile(getContext(),
                    getContext().getPackageName() + ".fileprovider", file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(snapshot.format.getMimeType());
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            main.post(() -> getContext().startActivity(Intent.createChooser(send,
                    getContext().getString(R.string.graph_export_share))));
            return null;
        });
    }

    /** Copies into the active project folder, next to the do-files and datasets. */
    private void copyToProject() {
        if (projectDirectory == null) return;
        GraphExportOptions snapshot = options.copy();
        runExport(snapshot, () -> {
            if (!projectDirectory.isDirectory() && !projectDirectory.mkdirs()) {
                throw new IOException(getContext().getString(R.string.graph_export_err_folder,
                        projectDirectory.getName()));
            }
            File target = uniqueFile(projectDirectory, snapshot.fileName(baseName));
            try (OutputStream out = new FileOutputStream(target)) {
                GraphImageExporter.write(spec, snapshot, darkTheme, out);
            }
            return getContext().getString(R.string.graph_export_done, target.getName());
        });
    }

    private static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String stem = (dot > 0) ? name.substring(0, dot) : name;
        String ext = (dot > 0) ? name.substring(dot) : "";
        for (int i = 2; i < 1000; i++) {
            f = new File(dir, stem + "_" + i + ext);
            if (!f.exists()) return f;
        }
        return f;
    }

    private String displayName(Uri uri, String fallback) {
        try (android.database.Cursor c = getContext().getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null) return n;
            }
        } catch (RuntimeException ignored) {
            // Some providers do not answer queries; the requested name is close enough.
        }
        return fallback;
    }

    private interface ExportJob {
        /** Writes the file; returns the confirmation to show, or null for none. */
        String run() throws IOException;
    }

    /** Runs {@code job} off the main thread with the progress bar showing. */
    private void runExport(GraphExportOptions snapshot, ExportJob job) {
        if (!snapshot.hasValidSize()) {
            Toast.makeText(getContext(), getContext().getString(R.string.graph_export_bad_size,
                    GraphExportOptions.MIN_SIDE, GraphExportOptions.MAX_SIDE), Toast.LENGTH_SHORT).show();
            return;
        }
        if (snapshot.exceedsMemoryBudget()) {
            Toast.makeText(getContext(), R.string.graph_export_too_large, Toast.LENGTH_SHORT).show();
            return;
        }
        GraphSettings.rememberExport(getContext(), snapshot);
        progress.setVisibility(View.VISIBLE);
        exportsRunning++;
        refreshActions();
        Context appContext = getContext().getApplicationContext();
        try {
            worker.execute(() -> {
                String message;
                try {
                    message = job.run();
                } catch (IOException | RuntimeException e) {
                    String reason = (e.getMessage() != null) ? e.getMessage()
                            : appContext.getString(R.string.graph_export_err_unknown);
                    message = appContext.getString(R.string.graph_export_failed, reason);
                } catch (OutOfMemoryError e) {
                    message = appContext.getString(R.string.graph_export_too_large);
                }
                String shown = message;
                main.post(() -> {
                    exportsRunning = Math.max(0, exportsRunning - 1);
                    if (exportsRunning == 0 && progress != null) progress.setVisibility(View.GONE);
                    refreshActions();
                    if (shown != null) Toast.makeText(appContext, shown, Toast.LENGTH_LONG).show();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            exportsRunning = Math.max(0, exportsRunning - 1);
            if (exportsRunning == 0) progress.setVisibility(View.GONE);
            refreshActions();
        }
    }

    @Nullable
    static FragmentActivity findActivity(Context context) {
        Context c = context;
        while (c instanceof ContextWrapper) {
            if (c instanceof FragmentActivity) return (FragmentActivity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }
}
