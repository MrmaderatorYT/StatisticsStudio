package com.ccs.statisticstudio.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.ccs.statisticstudio.MainActivity;
import com.ccs.statisticstudio.R;


/**
 * The labelled navigation bar shared by the top-level screens.
 *
 * <p>The interface used to navigate through eight unlabelled icons in a title bar, which
 * a user had to learn by trial. Five named destinations at the bottom are learnable at a
 * glance, and the same bar on every screen makes it obvious where you are.
 *
 * <p>Destinations are separate Activities rather than fragments — that keeps this a
 * change to navigation rather than a rewrite of every screen — and each is brought to the
 * front rather than stacked, so the back button never walks through a chain of tabs.
 */
public final class NavigationBar {

    /** Where a destination goes. {@code MORE} opens the overflow menu instead. */
    public enum Destination {
        CONSOLE, DATA, VARIABLES, SCRIPT, MORE
    }

    /**
     * A screen that can show the variables of the dataset it is holding. The sheet needs
     * the data and a click target, which only the hosting screen knows.
     */
    public interface VariablesHost {
        void showVariables();
    }

    private NavigationBar() {
    }

    /**
     * Wires the bar included in {@code activity}'s layout.
     *
     * @param current the destination this screen represents, shown as selected
     * @return the instance, or {@code null} when the layout has no navigation bar
     */
    public static NavigationBar attach(AppCompatActivity activity, Destination current) {
        View bar = activity.findViewById(R.id.bottomNav);
        if (bar == null) return null;

        bind(activity, current, Destination.CONSOLE,
                R.id.navConsole, R.id.pillConsole, R.id.iconConsole, R.id.labelConsole);
        bind(activity, current, Destination.DATA,
                R.id.navData, R.id.pillData, R.id.iconData, R.id.labelData);
        bind(activity, current, Destination.VARIABLES,
                R.id.navVariables, R.id.pillVariables, R.id.iconVariables, R.id.labelVariables);
        bind(activity, current, Destination.SCRIPT,
                R.id.navScript, R.id.pillScript, R.id.iconScript, R.id.labelScript);
        bind(activity, current, Destination.MORE,
                R.id.navMore, R.id.pillMore, R.id.iconMore, R.id.labelMore);

        return new NavigationBar();
    }

    private static void bind(AppCompatActivity activity, Destination current, Destination target,
                             int itemId, int pillId, int iconId, int labelId) {
        View item = activity.findViewById(itemId);
        View pill = activity.findViewById(pillId);
        ImageView icon = activity.findViewById(iconId);
        TextView label = activity.findViewById(labelId);
        if (item == null) return;

        boolean selected = (current == target);
        if (pill != null) {
            pill.setBackgroundResource(selected ? R.drawable.bg_nav_pill : 0);
        }
        int tint = resolve(activity, selected
                ? com.google.android.material.R.attr.colorOnSecondaryContainer
                : com.google.android.material.R.attr.colorOnSurfaceVariant);
        if (icon != null) icon.setImageTintList(android.content.res.ColorStateList.valueOf(tint));
        if (label != null) {
            label.setTextColor(resolve(activity, selected
                    ? com.google.android.material.R.attr.colorOnSurface
                    : com.google.android.material.R.attr.colorOnSurfaceVariant));
            label.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }

        InputUtils.applyHandPointer(item);
        item.setOnClickListener(v -> navigate(activity, target, v));
    }

    private static void navigate(AppCompatActivity activity, Destination target, View anchor) {
        switch (target) {
            case CONSOLE:
                open(activity, MainActivity.class);
                return;
            case DATA:
                open(activity, DataBrowserActivity.class);
                return;
            case SCRIPT:
                open(activity, DoFileActivity.class);
                return;
            case VARIABLES:
                // Variables are still a sheet rather than a screen of their own. A screen
                // that owns a dataset opens it itself; any other screen falls back to the
                // session's dataset, so the destination works from everywhere rather than
                // silently navigating somewhere else.
                if (activity instanceof VariablesHost) {
                    ((VariablesHost) activity).showVariables();
                } else {
                    showSessionVariables(activity);
                }
                return;
            case MORE:
            default:
                if (activity instanceof MainActivity) {
                    ((MainActivity) activity).showOverflowMenu(anchor);
                } else {
                    open(activity, MainActivity.class);
                }
        }
    }

    /** Shows the session's variables from a screen that holds no dataset of its own. */
    private static void showSessionVariables(AppCompatActivity activity) {
        com.ccs.statisticstudio.commands.ExecutionContext context = MainActivity.sharedContext();
        com.ccs.statisticstudio.model.DataFrame df =
                (context != null) ? context.getActiveDataFrame() : null;
        if (df == null || df.getColumnCount() == 0) {
            android.widget.Toast.makeText(activity, R.string.msg_no_dataset,
                    android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        new VariablesBottomSheet(df, name ->
                android.widget.Toast.makeText(activity,
                        R.string.msg_command_inserted,
                        android.widget.Toast.LENGTH_SHORT).show())
                .show(activity.getSupportFragmentManager(), "variables");
    }

    /**
     * Brings a destination to the front instead of pushing a new copy, so switching tabs
     * does not build a back stack the user has to unwind.
     */
    private static void open(Activity from, Class<?> destination) {
        if (from.getClass().equals(destination)) return;
        Intent intent = new Intent(from, destination);
        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        from.startActivity(intent);
        from.overridePendingTransition(0, 0);
    }

    private static int resolve(Activity activity, int attr) {
        android.util.TypedValue tv = new android.util.TypedValue();
        activity.getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
