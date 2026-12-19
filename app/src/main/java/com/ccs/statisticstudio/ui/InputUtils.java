package com.ccs.statisticstudio.ui;

import android.content.Context;
import android.os.Build;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import com.ccs.statisticstudio.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class InputUtils {

    /**
     * Pads {@code root} by the system bars.
     *
     * <p>From targetSdk 35 the platform draws every activity edge to edge whether or not
     * it asked to, so a screen that does not account for the bars puts its toolbar under
     * the clock. The console already did this; the other screens did not, which is why
     * their top bars were clipped.
     */
    public static void applySystemBarInsets(android.view.View root) {
        if (root == null) return;
        final int left = root.getPaddingLeft();
        final int top = root.getPaddingTop();
        final int right = root.getPaddingRight();
        final int bottom = root.getPaddingBottom();
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            int imeBottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom;
            v.setPadding(left + bars.left, top + bars.top, right + bars.right,
                    bottom + Math.max(bars.bottom, imeBottom));
            return insets;
        });
    }


    /**
     * Checks if the Control key was held down during a MotionEvent.
     */
    public static boolean isCtrlPressed(MotionEvent event) {
        return event != null && (event.getMetaState() & KeyEvent.META_CTRL_ON) != 0;
    }

    /**
     * Recursively applies a hand cursor pointer (PointerIcon.TYPE_HAND) to all clickable views.
     */
    public static void applyHandPointer(View... views) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || views == null) return;

        for (View view : views) {
            if (view == null) continue;
            try {
                PointerIcon handIcon = PointerIcon.getSystemIcon(view.getContext(), PointerIcon.TYPE_HAND);
                view.setPointerIcon(handIcon);

                if (view instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) view;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        View child = group.getChildAt(i);
                        if (child.isClickable() || child.isFocusable()) {
                            child.setPointerIcon(handIcon);
                        }
                        if (child instanceof ViewGroup) {
                            applyHandPointer(child);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    /**
     * Attaches mouse wheel listener to a HorizontalScrollView so that vertical wheel
     * motion smoothly scrolls the horizontal scroll view.
     */
    public static void attachHorizontalScrollWheel(HorizontalScrollView scrollView) {
        if (scrollView == null) return;

        scrollView.setOnGenericMotionListener((v, event) -> {
            if (event.isFromSource(InputDevice.SOURCE_CLASS_POINTER) &&
                    event.getAction() == MotionEvent.ACTION_SCROLL) {

                if (isCtrlPressed(event)) {
                    return false; // Let Ctrl + Wheel zoom handlers process the event
                }

                float vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                float hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL);

                float scrollDelta = (vScroll != 0) ? vScroll : hScroll;
                if (scrollDelta != 0) {
                    // Smoothly scroll horizontally: negative scrollDelta moves right, positive moves left
                    int deltaPx = (int) (-scrollDelta * 140);
                    scrollView.smoothScrollBy(deltaPx, 0);
                    return true;
                }
            }
            return false;
        });
    }

    /**
     * Displays a Material 3 dialog with all keyboard shortcuts and mouse interactions.
     */
    public static void showShortcutsDialog(Context context) {
        if (context == null) return;

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
        builder.setTitle(R.string.title_shortcuts_dialog);
        builder.setIcon(R.drawable.ic_help_outline_24);

        // Sections are built as icon-headed blocks rather than one string with
        // pictographs in it: a vector heading scales with the text, takes the theme's
        // colour, and does not depend on the device having an emoji font.
        android.widget.LinearLayout root = new android.widget.LinearLayout(context);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (16 * context.getResources().getDisplayMetrics().density);
        root.setPadding(pad + pad / 2, pad, pad + pad / 2, pad);

        addShortcutSection(context, root, R.drawable.ic_keyboard_20,
                R.string.shortcuts_category_general, new String[]{
                        "Ctrl + P  \u2192  " + context.getString(R.string.shortcuts_ctrl_p_desc),
                        "Ctrl + B  \u2192  " + context.getString(R.string.shortcuts_ctrl_b_desc),
                        "Ctrl + D  \u2192  " + context.getString(R.string.shortcuts_ctrl_d_desc),
                        "Ctrl + O  \u2192  " + context.getString(R.string.shortcuts_ctrl_o_desc),
                        "Ctrl + S  \u2192  " + context.getString(R.string.shortcuts_ctrl_s_desc),
                        "Ctrl + T  \u2192  " + context.getString(R.string.shortcuts_ctrl_t_desc),
                        "Ctrl + H  \u2192  " + context.getString(R.string.shortcuts_ctrl_h_desc),
                        "Ctrl + K  \u2192  " + context.getString(R.string.shortcuts_ctrl_k_desc)});

        addShortcutSection(context, root, R.drawable.ic_terminal_24,
                R.string.shortcuts_category_terminal, new String[]{
                        "Enter / Ctrl + Enter  \u2192  " + context.getString(R.string.shortcuts_enter_desc),
                        "Ctrl + L  \u2192  " + context.getString(R.string.shortcuts_ctrl_l_desc),
                        "\u2191 / \u2193  \u2192  " + context.getString(R.string.shortcuts_history_nav_desc),
                        "Tab  \u2192  " + context.getString(R.string.shortcuts_tab_desc),
                        "Ctrl + Space  \u2192  " + context.getString(R.string.ac_shortcut_ctrl_space),
                        "Ctrl + P  \u2192  " + context.getString(R.string.ac_shortcut_ctrl_p),
                        "Tab / \u2192  \u2192  " + context.getString(R.string.ac_shortcut_accept),
                        "Esc  \u2192  " + context.getString(R.string.ac_shortcut_escape),
                        context.getString(R.string.ac_shortcut_long_press),
                        "Ctrl + + / Ctrl + -  \u2192  " + context.getString(R.string.shortcuts_ctrl_zoom_desc),
                        "Ctrl + 0  \u2192  " + context.getString(R.string.shortcuts_ctrl_zero_desc),
                        "PageUp / PageDown  \u2192  " + context.getString(R.string.shortcuts_page_scroll_desc)});

        addShortcutSection(context, root, R.drawable.ic_table_chart_24,
                R.string.shortcuts_category_browser, new String[]{
                        "Ctrl + Z  \u2192  " + context.getString(R.string.shortcuts_ctrl_z_desc),
                        "Ctrl + Y / Ctrl + Shift + Z  \u2192  " + context.getString(R.string.shortcuts_ctrl_y_desc),
                        "Ctrl + F  \u2192  " + context.getString(R.string.shortcuts_ctrl_f_desc),
                        "Ctrl + N  \u2192  " + context.getString(R.string.shortcuts_ctrl_n_desc)});

        addShortcutSection(context, root, R.drawable.ic_mouse_20,
                R.string.shortcuts_category_mouse, new String[]{
                        context.getString(R.string.shortcuts_mouse_wheel_label) + "  \u2192  "
                                + context.getString(R.string.shortcuts_mouse_wheel_desc),
                        "Ctrl + " + context.getString(R.string.shortcuts_mouse_wheel_label) + "  \u2192  "
                                + context.getString(R.string.shortcuts_mouse_zoom_desc),
                        context.getString(R.string.shortcuts_mouse_right_label) + "  \u2192  "
                                + context.getString(R.string.shortcuts_mouse_right_click_desc)});

        android.widget.ScrollView tv = new android.widget.ScrollView(context);
        tv.addView(root);

        builder.setView(tv);
        builder.setPositiveButton(R.string.shortcuts_btn_close, null);
        builder.show();
    }

    /** One titled block of shortcuts, headed by a vector icon. */
    private static void addShortcutSection(Context context, android.widget.LinearLayout parent,
                                           int iconRes, int titleRes, String[] lines) {
        float density = context.getResources().getDisplayMetrics().density;

        TextView title = new TextView(context);
        title.setText(titleRes);
        title.setTextSize(13f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(iconRes, 0, 0, 0);
        title.setCompoundDrawablePadding((int) (8 * density));
        title.setGravity(android.view.Gravity.CENTER_VERTICAL);
        if (parent.getChildCount() > 0) {
            title.setPadding(0, (int) (16 * density), 0, (int) (6 * density));
        } else {
            title.setPadding(0, 0, 0, (int) (6 * density));
        }
        parent.addView(title);

        StringBuilder body = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) body.append('\n');
            body.append(lines[i]);
        }

        TextView text = new TextView(context);
        text.setText(body.toString());
        text.setTextSize(13f);
        text.setLineSpacing((int) (5 * density), 1.1f);
        text.setPadding((int) (28 * density), 0, 0, 0);
        parent.addView(text);
    }
}
