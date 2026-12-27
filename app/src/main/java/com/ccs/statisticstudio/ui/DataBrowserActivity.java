package com.ccs.statisticstudio.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class DataBrowserActivity extends AppCompatActivity implements NavigationBar.VariablesHost {
    public static DataFrame currentDataFrame = null;

    private static final float MIN_CELL_FONT_SIZE = 8.0f;
    private static final float MAX_CELL_FONT_SIZE = 24.0f;

    private LinearLayout rowHeader;
    private TableLayout tableData;
    private HorizontalScrollView hScrollBrowser;
    private ScrollView scrollBrowser;
    private TextView tvBrowserTitle;
    private TextView tvStatsInfo;
    private EditText etSearchData;
    private Button btnAddRow;
    private Button btnExportCsv;
    private ImageButton btnBack;

    private DataFrame df;
    private List<Integer> visibleRowIndices = new ArrayList<>();
    private String currentSortCol = null;
    /** Undo/redo stack for in-place cell edits, so a mistyped value is never final. */
    private final CellEditHistory editHistory = new CellEditHistory();
    private boolean sortAscending = true;

    private float browserCellFontSize = 13.0f;
    private float browserHeaderFontSize = 12.0f;

    /** Opens the variables of the dataset this screen is showing. */
    @Override
    public void showVariables() {
        if (df == null || df.getColumnCount() == 0) {
            Toast.makeText(this, R.string.msg_no_dataset, Toast.LENGTH_SHORT).show();
            return;
        }
        new VariablesBottomSheet(df, name ->
                Toast.makeText(this, R.string.msg_command_inserted,
                        Toast.LENGTH_SHORT).show())
                .show(getSupportFragmentManager(), "variables");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        // Also gives the clock and the battery a colour that shows on a light theme.
        androidx.activity.EdgeToEdge.enable(this);
        setContentView(R.layout.activity_data_browser);
        InputUtils.applySystemBarInsets(findViewById(R.id.browserRoot));

        df = currentDataFrame;
        if (df == null) {
            // Reached from the navigation bar rather than from the console, which is the
            // only path that pre-loads the static hand-off.
            com.ccs.statisticstudio.commands.ExecutionContext shared =
                    com.ccs.statisticstudio.MainActivity.sharedContext();
            if (shared != null) df = shared.getActiveDataFrame();
        }
        if (df == null || df.getColumnCount() == 0) {
            Toast.makeText(this, R.string.msg_no_dataset, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        rowHeader = findViewById(R.id.rowHeader);
        tableData = findViewById(R.id.tableData);
        hScrollBrowser = findViewById(R.id.hScrollBrowser);
        scrollBrowser = findViewById(R.id.scrollBrowser);
        tvBrowserTitle = findViewById(R.id.tvBrowserTitle);
        tvStatsInfo = findViewById(R.id.tvStatsInfo);
        etSearchData = findViewById(R.id.etSearchData);
        btnAddRow = findViewById(R.id.btnAddRow);
        btnExportCsv = findViewById(R.id.btnExportCsv);
        btnBack = findViewById(R.id.btnBackBrowser);

        InputUtils.applyHandPointer(btnAddRow, btnExportCsv, btnBack);
        InputUtils.attachHorizontalScrollWheel(hScrollBrowser);

        View.OnGenericMotionListener zoomListener = (v, event) -> {
            if ((event.getSource() & InputDevice.SOURCE_CLASS_POINTER) != 0) {
                if (event.getAction() == MotionEvent.ACTION_SCROLL) {
                    if (InputUtils.isCtrlPressed(event)) {
                        float vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                        if (vScroll > 0) {
                            adjustBrowserFontSize(1.0f);
                            return true;
                        } else if (vScroll < 0) {
                            adjustBrowserFontSize(-1.0f);
                            return true;
                        }
                    }
                }
            }
            return false;
        };
        if (scrollBrowser != null) {
            scrollBrowser.setOnGenericMotionListener(zoomListener);
        }

        btnBack.setOnClickListener(v -> finish());
        tvBrowserTitle.setText(df.getProperties().getName());
        tvStatsInfo.setText(getString(R.string.status_obs_vars, df.getRowCount(), df.getColumnCount()));

        btnAddRow.setOnClickListener(v -> {
            df.addRow(Collections.emptyMap());
            initIndices();
            filter(etSearchData.getText().toString());
            tvStatsInfo.setText(getString(R.string.status_obs_vars, df.getRowCount(), df.getColumnCount()));
            Toast.makeText(this, getString(R.string.msg_row_added, df.getRowCount()), Toast.LENGTH_SHORT).show();
        });

        btnExportCsv.setOnClickListener(v -> {
            Project p = ProjectManager.getActiveProject(this);
            if (p != null) {
                String safeName = df.getProperties().getName();
                if (safeName == null || safeName.isEmpty()) safeName = "data";
                File target = new File(p.getProjectDir(), safeName + ".csv");
                try {
                    CsvManager.exportToFile(df, target);
                    Toast.makeText(this, getString(R.string.msg_saved_to_project, target.getName()), Toast.LENGTH_SHORT).show();
                } catch (Exception ignored) {}
            }
            String csv = CsvManager.exportToString(df);
            Intent sendIntent = new Intent();
            sendIntent.setAction(Intent.ACTION_SEND);
            sendIntent.putExtra(Intent.EXTRA_TEXT, csv);
            sendIntent.setType("text/csv");
            Intent shareIntent = Intent.createChooser(sendIntent, getString(R.string.title_export_csv));
            startActivity(shareIntent);
        });

        initIndices();
        buildHeader();
        renderRows();

        etSearchData.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filter(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        NavigationBar.attach(this, NavigationBar.Destination.DATA);
    }

    private void adjustBrowserFontSize(float delta) {
        browserCellFontSize = Math.max(MIN_CELL_FONT_SIZE, Math.min(MAX_CELL_FONT_SIZE, browserCellFontSize + delta));
        browserHeaderFontSize = Math.max(7.0f, Math.min(22.0f, browserHeaderFontSize + delta));
        buildHeader();
        renderRows();
        Toast.makeText(this, getString(R.string.msg_zoom_level, (int) browserCellFontSize), Toast.LENGTH_SHORT).show();
    }

    private void resetBrowserFontSize() {
        browserCellFontSize = 13.0f;
        browserHeaderFontSize = 12.0f;
        buildHeader();
        renderRows();
        Toast.makeText(this, getString(R.string.msg_zoom_level, (int) browserCellFontSize), Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean ctrl = event.isCtrlPressed();
            int code = event.getKeyCode();

            if (ctrl) {
                switch (code) {
                    case KeyEvent.KEYCODE_F:
                        etSearchData.requestFocus();
                        etSearchData.selectAll();
                        return true;
                    case KeyEvent.KEYCODE_S:
                        btnExportCsv.performClick();
                        return true;
                    case KeyEvent.KEYCODE_N:
                        btnAddRow.performClick();
                        return true;
                    case KeyEvent.KEYCODE_K:
                        InputUtils.showShortcutsDialog(this);
                        return true;
                    case KeyEvent.KEYCODE_Z:
                        // Ctrl+Shift+Z is the second conventional redo binding.
                        if (event.isShiftPressed()) {
                            redoCellEdit();
                        } else {
                            undoCellEdit();
                        }
                        return true;
                    case KeyEvent.KEYCODE_Y:
                        redoCellEdit();
                        return true;
                    case KeyEvent.KEYCODE_PLUS:
                    case KeyEvent.KEYCODE_EQUALS:
                    case KeyEvent.KEYCODE_NUMPAD_ADD:
                        adjustBrowserFontSize(1.0f);
                        return true;
                    case KeyEvent.KEYCODE_MINUS:
                    case KeyEvent.KEYCODE_NUMPAD_SUBTRACT:
                        adjustBrowserFontSize(-1.0f);
                        return true;
                    case KeyEvent.KEYCODE_0:
                    case KeyEvent.KEYCODE_NUMPAD_0:
                        resetBrowserFontSize();
                        return true;
                }
            } else {
                if (code == KeyEvent.KEYCODE_F1) {
                    InputUtils.showShortcutsDialog(this);
                    return true;
                } else if (code == KeyEvent.KEYCODE_ESCAPE) {
                    if (etSearchData.hasFocus() || !etSearchData.getText().toString().isEmpty()) {
                        etSearchData.setText("");
                        etSearchData.clearFocus();
                        return true;
                    }
                    finish();
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void initIndices() {
        visibleRowIndices.clear();
        for (int i = 0; i < df.getRowCount(); i++) {
            visibleRowIndices.add(i);
        }
    }

    private void filter(String query) {
        visibleRowIndices.clear();
        String q = query.toLowerCase(Locale.ROOT).trim();
        int n = df.getRowCount();
        List<Series> cols = df.getColumns();

        if (q.isEmpty()) {
            initIndices();
        } else {
            for (int r = 0; r < n; r++) {
                boolean match = false;
                for (Series s : cols) {
                    if (s.getString(r).toLowerCase(Locale.ROOT).contains(q)) {
                        match = true;
                        break;
                    }
                }
                if (match) {
                    visibleRowIndices.add(r);
                }
            }
        }
        renderRows();
        tvStatsInfo.setText(getString(R.string.status_obs_filtered, visibleRowIndices.size(), df.getRowCount()));
    }

    private void buildHeader() {
        rowHeader.removeAllViews();
        // Lined up by their text, the taller cells would slip under the edge of the row.
        rowHeader.setBaselineAligned(false);
        int headerBg = ThemeManager.getTableHeaderBg(this);
        int headerText = ThemeManager.getTableHeaderTextColor(this);
        int defaultText = ThemeManager.getTableTextColor(this);
        int colWidth = dp((int) (110 * (browserCellFontSize / 13.0f)));
        int idxWidth = dp((int) (50 * (browserCellFontSize / 13.0f)));

        // Column 0: Row Index '#'
        TextView tvIdx = new TextView(this);
        tvIdx.setText("#");
        tvIdx.setWidth(idxWidth);
        tvIdx.setGravity(Gravity.CENTER);
        tvIdx.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvIdx.setTextColor(headerText);
        tvIdx.setTextSize(browserHeaderFontSize);
        tvIdx.setBackgroundColor(headerBg);
        tvIdx.setPadding(dp(4), dp(8), dp(4), dp(8));
        rowHeader.addView(tvIdx, fullHeight());

        for (Series col : df.getColumns()) {
            TextView tv = new TextView(this);
            String arrow = "";
            if (col.getName().equalsIgnoreCase(currentSortCol)) {
                arrow = sortAscending ? " ▲" : " ▼";
            }
            tv.setText(getString(R.string.browser_column_header, col.getName(), arrow,
                    col.getType().name().toLowerCase(Locale.ROOT)));
            tv.setWidth(colWidth);
            tv.setGravity(Gravity.CENTER);
            tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tv.setTextColor(col.getName().equalsIgnoreCase(currentSortCol) ? headerText : defaultText);
            tv.setTextSize(browserHeaderFontSize);
            tv.setPadding(dp(6), dp(6), dp(6), dp(6));
            tv.setBackgroundColor(headerBg);
            tv.setClickable(true);
            InputUtils.applyHandPointer(tv);

            final String colName = col.getName();
            tv.setOnClickListener(v -> {
                if (colName.equalsIgnoreCase(currentSortCol)) {
                    sortAscending = !sortAscending;
                } else {
                    currentSortCol = colName;
                    sortAscending = true;
                }
                df.sortBy(colName, sortAscending);
                initIndices();
                filter(etSearchData.getText().toString());
                buildHeader();
            });

            rowHeader.addView(tv);
        }
    }

    /** For the number of a row: its background has to reach the bottom of a row with long text. */
    private static TableRow.LayoutParams fullHeight() {
        return new TableRow.LayoutParams(TableRow.LayoutParams.WRAP_CONTENT,
                TableRow.LayoutParams.MATCH_PARENT);
    }

    private void renderRows() {
        tableData.removeAllViews();
        List<Series> cols = df.getColumns();
        int rowEven = ThemeManager.getTableRowEven(this);
        int rowOdd = ThemeManager.getTableRowOdd(this);
        int cellText = ThemeManager.getTableTextColor(this);
        int headerBg = ThemeManager.getTableHeaderBg(this);
        int colWidth = dp((int) (110 * (browserCellFontSize / 13.0f)));
        int idxWidth = dp((int) (50 * (browserCellFontSize / 13.0f)));

        int limit = Math.min(visibleRowIndices.size(), 200); // Efficient rendering up to 200 rows in viewport
        for (int i = 0; i < limit; i++) {
            int rowIdx = visibleRowIndices.get(i);
            TableRow tr = new TableRow(this);
            tr.setBackgroundColor((i % 2 == 0) ? rowEven : rowOdd);
            tr.setBaselineAligned(false);

            // Row index cell
            TextView tvIdx = new TextView(this);
            tvIdx.setText(String.valueOf(rowIdx + 1));
            tvIdx.setWidth(idxWidth);
            tvIdx.setGravity(Gravity.CENTER_HORIZONTAL);
            tvIdx.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
            tvIdx.setTextColor(cellText);
            tvIdx.setTextSize(browserCellFontSize);
            tvIdx.setBackgroundColor(headerBg);
            tvIdx.setPadding(dp(4), dp(10), dp(4), dp(10));
            tr.addView(tvIdx, fullHeight());

            for (Series s : cols) {
                TextView tvVal = new TextView(this);
                tvVal.setText(s.getString(rowIdx));
                tvVal.setWidth(colWidth);
                tvVal.setGravity(s.isNumeric() ? Gravity.END : Gravity.START);
                tvVal.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
                tvVal.setTextColor(cellText);
                tvVal.setTextSize(browserCellFontSize);
                tvVal.setPadding(dp(8), dp(10), dp(8), dp(10));
                tvVal.setClickable(true);
                InputUtils.applyHandPointer(tvVal);

                final int r = rowIdx;
                final Series col = s;
                tvVal.setOnClickListener(v -> showEditCellDialog(r, col));
                tvVal.setOnGenericMotionListener((v, event) -> {
                    if ((event.getSource() & InputDevice.SOURCE_CLASS_POINTER) != 0) {
                        if (event.getAction() == MotionEvent.ACTION_BUTTON_PRESS &&
                                event.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
                            showCellContextMenu(r, col);
                            return true;
                        }
                    }
                    return false;
                });
                tvVal.setOnLongClickListener(v -> {
                    showCellContextMenu(r, col);
                    return true;
                });

                tr.addView(tvVal);
            }

            tableData.addView(tr);
        }
    }

    /** Reverts the most recent cell edit and re-renders the affected row. */
    private void undoCellEdit() {
        CellEditHistory.Edit edit = editHistory.undo();
        if (edit == null) {
            Toast.makeText(this, R.string.msg_nothing_to_undo, Toast.LENGTH_SHORT).show();
            return;
        }
        renderRows();
        Toast.makeText(this, getString(R.string.msg_undone, edit.describe(), edit.row + 1),
                Toast.LENGTH_SHORT).show();
    }

    /** Re-applies the most recently undone cell edit. */
    private void redoCellEdit() {
        CellEditHistory.Edit edit = editHistory.redo();
        if (edit == null) {
            Toast.makeText(this, R.string.msg_nothing_to_redo, Toast.LENGTH_SHORT).show();
            return;
        }
        renderRows();
        Toast.makeText(this, getString(R.string.msg_redone, edit.describe(), edit.row + 1),
                Toast.LENGTH_SHORT).show();
    }

    private void showCellContextMenu(int rowIdx, Series col) {
        String[] options = new String[] {
                getString(R.string.menu_edit_cell),
                getString(R.string.menu_copy_cell),
                getString(R.string.menu_delete_row),
                getString(R.string.btn_undo),
                getString(R.string.btn_redo)
        };

        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.dialog_cell_title, col.getName(), rowIdx + 1))
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        showEditCellDialog(rowIdx, col);
                    } else if (which == 1) {
                        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboard != null) {
                            ClipData clip = ClipData.newPlainText(getString(R.string.clipboard_cell_value), col.getString(rowIdx));
                            clipboard.setPrimaryClip(clip);
                            Toast.makeText(this, getString(R.string.msg_cell_copied, col.getString(rowIdx)), Toast.LENGTH_SHORT).show();
                        }
                    } else if (which == 2) {
                        deleteRow(rowIdx);
                    } else if (which == 3) {
                        undoCellEdit();
                    } else if (which == 4) {
                        redoCellEdit();
                    }
                })
                .show();
    }

    private void deleteRow(int rowIdx) {
        df.removeRow(rowIdx);
        initIndices();
        filter(etSearchData.getText().toString());
        tvStatsInfo.setText(getString(R.string.status_obs_vars, df.getRowCount(), df.getColumnCount()));
        Toast.makeText(this, getString(R.string.msg_row_deleted, rowIdx + 1), Toast.LENGTH_SHORT).show();
    }

    private void showEditCellDialog(int rowIdx, Series col) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(getString(R.string.dialog_edit_cell_title, col.getName(), rowIdx + 1));

        final EditText input = new EditText(this);
        input.setSingleLine(true);
        if (col.isNumeric()) {
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
            double d = col.getDouble(rowIdx);
            if (!Double.isNaN(d)) {
                if (col.getType() == com.ccs.statisticstudio.model.ColumnType.INTEGER || Math.abs(d - Math.round(d)) < 1e-9) {
                    input.setText(String.valueOf(Math.round(d)));
                } else {
                    input.setText(String.valueOf(d));
                }
            } else {
                input.setHint(R.string.hint_cell_missing);
            }
        } else {
            input.setText(col.getString(rowIdx));
            input.setHint(R.string.hint_cell_string);
        }
        input.setSelection(input.getText().length());

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(10), dp(20), dp(10));
        container.addView(input);
        builder.setView(container);

        builder.setPositiveButton(R.string.btn_save, (dialog, which) -> {
            String val = input.getText().toString().trim();
            if (col.isNumeric()) {
                Double parsed = com.ccs.statisticstudio.model.StatMissingValue.parse(val);
                if (val.isEmpty()) {
                    parsed = com.ccs.statisticstudio.model.StatMissingValue.SYSTEM;
                }
                if (parsed == null) {
                    try {
                        parsed = Double.parseDouble(val);
                    } catch (NumberFormatException e) {
                        Toast.makeText(this, getString(R.string.msg_invalid_number, val), Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
                editHistory.setNumeric(col, rowIdx, parsed);
            } else {
                editHistory.setText(col, rowIdx, val);
            }
            renderRows();
            Toast.makeText(this, getString(R.string.msg_cell_updated, col.getName(), rowIdx + 1), Toast.LENGTH_SHORT).show();
        });

        builder.setNeutralButton(R.string.btn_set_missing, (dialog, which) -> {
            if (col.isNumeric()) {
                editHistory.setNumeric(col, rowIdx, com.ccs.statisticstudio.model.StatMissingValue.SYSTEM);
            } else {
                editHistory.setText(col, rowIdx, "");
            }
            renderRows();
        });

        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.show();
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }
}
