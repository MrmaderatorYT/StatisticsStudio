package com.ccs.statisticstudio.ui;

import android.app.Activity;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Drives the two side panels of the Studio (three-pane) layout used on tablets,
 * Chromebooks and DeX desktops.
 *
 * <p>The panels exist only in {@code layout-sw720dp}, so every view is looked up
 * defensively: on a phone the lookups return {@code null}, {@link #isActive()} reports
 * false, and the controller becomes a no-op. That keeps one Activity serving both form
 * factors instead of forking it.
 *
 * <ul>
 *   <li><b>Review</b> lists the commands that have run, marking failures. A single click
 *       puts a command back on the input line; a double click runs it again — the
 *       desktop Stata behaviour, and the fastest way to iterate on a specification.</li>
 *   <li><b>Variables</b> lists the columns of the active dataset with a filter box.
 *       Clicking a name inserts it at the cursor, which is what stops long variable
 *       names from being mistyped, and shows its storage type, display format and
 *       labels underneath.</li>
 * </ul>
 */
public class StudioIdeController {

    /** What the controller needs from the hosting Activity. */
    public interface Host {
        /** Runs a command as though the user had typed it. */
        void runCommand(String command);

        /** Inserts text at the caret of the command input. */
        void insertAtCursor(String text);
    }

    /** One entry of the Review panel. */
    private static class ReviewEntry {
        final String command;
        boolean failed;

        ReviewEntry(String command) {
            this.command = command;
        }
    }

    /** Time within which a second click on the same row counts as a double click. */
    private static final long DOUBLE_CLICK_WINDOW_MS = 350;

    private final Activity activity;
    private final Host host;

    private final ListView listReview;
    private final ListView listVariables;
    private final TextView tvReviewEmpty;
    private final TextView tvVariablesEmpty;
    private final TextView tvProperties;
    private final EditText etFilter;

    private final List<ReviewEntry> reviewEntries = new ArrayList<>();
    private final List<Series> allVariables = new ArrayList<>();
    private final List<Series> shownVariables = new ArrayList<>();

    private final ReviewAdapter reviewAdapter = new ReviewAdapter();
    private final VariableAdapter variableAdapter = new VariableAdapter();

    private int lastClickedReviewRow = -1;
    private long lastReviewClickAt;
    private String filterText = "";

    public StudioIdeController(@NonNull Activity activity, @NonNull Host host) {
        this.activity = activity;
        this.host = host;

        this.listReview = activity.findViewById(R.id.listReview);
        this.listVariables = activity.findViewById(R.id.listVariables);
        this.tvReviewEmpty = activity.findViewById(R.id.tvReviewEmpty);
        this.tvVariablesEmpty = activity.findViewById(R.id.tvVariablesEmpty);
        this.tvProperties = activity.findViewById(R.id.tvVariableProperties);
        this.etFilter = activity.findViewById(R.id.etVariableFilter);

        if (!isActive()) {
            return;
        }

        listReview.setAdapter(reviewAdapter);
        listVariables.setAdapter(variableAdapter);

        listReview.setOnItemClickListener((parent, view, position, id) -> onReviewClicked(position));
        listVariables.setOnItemClickListener((parent, view, position, id) -> onVariableClicked(position));

        if (etFilter != null) {
            etFilter.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    filterText = s.toString().trim().toLowerCase(Locale.US);
                    applyFilter();
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });
        }

        InputUtils.applyHandPointer(listReview, listVariables);
        // The Studio layout used to carry its own strip of quick chips; the command
        // builder replaced them, so there is nothing extra to wire here now.
        refreshEmptyStates();
    }

    /** True when the Studio layout is in use and the panels are present. */
    public boolean isActive() {
        return listReview != null && listVariables != null;
    }

    // =====================================================================
    // Review panel
    // =====================================================================

    /** Records a command in the Review list. */
    public void onCommandExecuted(String command) {
        if (!isActive() || command == null) return;
        String trimmed = command.trim();
        if (trimmed.isEmpty()) return;

        reviewEntries.add(new ReviewEntry(trimmed));
        reviewAdapter.notifyDataSetChanged();
        listReview.setSelection(reviewEntries.size() - 1);
        refreshEmptyStates();
    }

    /**
     * Marks the most recent command as having failed, so the Review list shows at a
     * glance which specifications did not run.
     */
    public void onCommandFailed() {
        if (!isActive() || reviewEntries.isEmpty()) return;
        reviewEntries.get(reviewEntries.size() - 1).failed = true;
        reviewAdapter.notifyDataSetChanged();
    }

    private void onReviewClicked(int position) {
        if (position < 0 || position >= reviewEntries.size()) return;
        String command = reviewEntries.get(position).command;

        long now = SystemClock.uptimeMillis();
        boolean isDoubleClick = (position == lastClickedReviewRow)
                && (now - lastReviewClickAt) <= DOUBLE_CLICK_WINDOW_MS;
        lastClickedReviewRow = position;
        lastReviewClickAt = now;

        if (isDoubleClick) {
            // Reset so a third click starts a fresh single/double cycle.
            lastClickedReviewRow = -1;
            host.runCommand(command);
        } else {
            host.insertAtCursor(command);
        }
    }

    // =====================================================================
    // Variables panel
    // =====================================================================

    /** Rebuilds the variable list after the active dataset changed. */
    public void onDatasetChanged(@Nullable DataFrame df) {
        if (!isActive()) return;

        allVariables.clear();
        if (df != null) {
            allVariables.addAll(df.getColumns());
        }
        applyFilter();

        if (tvProperties != null) {
            tvProperties.setText(R.string.ide_prop_empty);
        }
    }

    private void applyFilter() {
        shownVariables.clear();
        for (Series s : allVariables) {
            if (filterText.isEmpty()
                    || s.getName().toLowerCase(Locale.US).contains(filterText)
                    || s.getMeta().getLabel().toLowerCase(Locale.US).contains(filterText)) {
                shownVariables.add(s);
            }
        }
        variableAdapter.notifyDataSetChanged();
        refreshEmptyStates();
    }

    private void onVariableClicked(int position) {
        if (position < 0 || position >= shownVariables.size()) return;
        Series s = shownVariables.get(position);
        showProperties(s);
        host.insertAtCursor(s.getName());
    }

    private void showProperties(Series s) {
        if (tvProperties == null) return;
        VariableMeta meta = s.getMeta();

        String label = meta.getLabel();
        if (label.equals(meta.getName())) {
            label = activity.getString(R.string.ide_prop_none);
        }
        String valueLabel = meta.getValueLabelName();
        if (valueLabel == null || valueLabel.trim().isEmpty()) {
            valueLabel = activity.getString(R.string.ide_prop_none);
        }

        StringBuilder sb = new StringBuilder();
        sb.append(activity.getString(R.string.ide_prop_name)).append(": ").append(meta.getName()).append('\n');
        sb.append(activity.getString(R.string.ide_prop_label)).append(": ").append(label).append('\n');
        sb.append(activity.getString(R.string.ide_prop_type)).append(": ").append(storageTypeOf(meta)).append('\n');
        sb.append(activity.getString(R.string.ide_prop_format)).append(": ").append(meta.getFormat()).append('\n');
        sb.append(activity.getString(R.string.ide_prop_values)).append(": ").append(valueLabel);
        tvProperties.setText(sb.toString());
    }

    /** Storage-type name in Stata's vocabulary rather than the internal enum name. */
    private static String storageTypeOf(VariableMeta meta) {
        if (meta.getType() == ColumnType.STRING) return "str";
        if (meta.getType() == ColumnType.INTEGER) return "long";
        return "double";
    }

    private void refreshEmptyStates() {
        if (tvReviewEmpty != null) {
            tvReviewEmpty.setVisibility(reviewEntries.isEmpty() ? View.VISIBLE : View.GONE);
        }
        if (tvVariablesEmpty != null) {
            tvVariablesEmpty.setVisibility(shownVariables.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    // =====================================================================
    // Adapters
    // =====================================================================

    private class ReviewAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return reviewEntries.size();
        }

        @Override
        public Object getItem(int position) {
            return reviewEntries.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(activity).inflate(R.layout.item_review_command, parent, false);
            }
            ReviewEntry entry = reviewEntries.get(position);

            TextView status = row.findViewById(R.id.tvReviewStatus);
            TextView command = row.findViewById(R.id.tvReviewCommand);
            status.setText(entry.failed ? "x" : ".");
            status.setTextColor(entry.failed
                    ? com.ccs.statisticstudio.theme.ThemeManager.getTerminalErrorColor(activity)
                    : com.ccs.statisticstudio.theme.ThemeManager.getTerminalCommandColor(activity));
            command.setText(entry.command);
            command.setTextColor(entry.failed
                    ? com.ccs.statisticstudio.theme.ThemeManager.getTerminalErrorColor(activity)
                    : com.ccs.statisticstudio.theme.ThemeManager.getTerminalTextColor(activity));

            row.setFocusable(true);
            InputUtils.applyHandPointer(row);
            return row;
        }
    }

    private class VariableAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shownVariables.size();
        }

        @Override
        public Object getItem(int position) {
            return shownVariables.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(activity).inflate(R.layout.item_variable_row, parent, false);
            }
            Series s = shownVariables.get(position);
            VariableMeta meta = s.getMeta();

            TextView name = row.findViewById(R.id.tvVariableName);
            TextView label = row.findViewById(R.id.tvVariableLabel);
            name.setText(meta.getName());
            name.setTextColor(com.ccs.statisticstudio.theme.ThemeManager.getTableTextColor(activity));

            String text = meta.getLabel();
            if (text.equals(meta.getName())) {
                text = storageTypeOf(meta);
            } else {
                text = storageTypeOf(meta) + " · " + text;
            }
            label.setText(text);

            row.setFocusable(true);
            InputUtils.applyHandPointer(row);
            return row;
        }
    }
}
