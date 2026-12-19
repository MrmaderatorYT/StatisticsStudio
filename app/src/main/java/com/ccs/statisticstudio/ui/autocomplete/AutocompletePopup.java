package com.ccs.statisticstudio.ui.autocomplete;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.ccs.statisticstudio.R;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

/**
 * The lookup list: one row per completion (kind badge, bold name with the matched letters
 * highlighted, the signature in gray, the type on the right) under a header carrying the
 * parameter info of the command being typed.
 *
 * <p>The window never takes focus, so typing, the IME and hardware keys stay with the
 * text field; the controller forwards the navigation keys it needs.
 */
final class AutocompletePopup {

    interface Listener {
        void onItemChosen(CompletionItem item);

        /** A long press on a row: open the help page behind it. False leaves the press unhandled. */
        default boolean onItemHelp(CompletionItem item) {
            return false;
        }
    }

    private static final int VISIBLE_ROWS = 7;

    private final Context context;
    private final PopupWindow window;
    private final View root;
    private final TextView header;
    private final View divider;
    private final ListView list;
    private final Adapter adapter = new Adapter();
    private final Listener listener;
    private ParameterInfo info;
    private int selected;
    /** True when the header had to be cut down to the variants that fit, for lack of room. */
    private boolean compactHeader;

    private final int colorText;
    private final int colorMuted;
    private final int colorPrimary;
    private final int colorSelected;

    AutocompletePopup(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        root = LayoutInflater.from(context).inflate(R.layout.popup_autocomplete, new android.widget.FrameLayout(context), false);
        header = root.findViewById(R.id.acHeader);
        divider = root.findViewById(R.id.acDivider);
        list = root.findViewById(R.id.acList);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            CompletionItem item = adapter.getItem(position);
            if (item != null) this.listener.onItemChosen(item);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            CompletionItem item = adapter.getItem(position);
            return item != null && this.listener.onItemHelp(item);
        });

        colorText = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurface);
        colorMuted = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurfaceVariant);
        colorPrimary = MaterialColors.getColor(root, androidx.appcompat.R.attr.colorPrimary);
        colorSelected = MaterialColors.getColor(root, com.google.android.material.R.attr.colorSecondaryContainer);

        window = new PopupWindow(root, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false);
        window.setFocusable(false);
        window.setOutsideTouchable(false);
        window.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setElevation(8 * context.getResources().getDisplayMetrics().density);
        window.setClippingEnabled(true);
    }

    boolean isShowing() {
        return window.isShowing();
    }

    boolean hasItems() {
        return adapter.getCount() > 0;
    }

    void dismiss() {
        if (window.isShowing()) window.dismiss();
    }

    CompletionItem selectedItem() {
        return adapter.getCount() == 0 ? null : adapter.getItem(selected);
    }

    void moveSelection(int delta) {
        int n = adapter.getCount();
        if (n == 0) return;
        selected = ((selected + delta) % n + n) % n;
        adapter.notifyDataSetChanged();
        list.setSelection(Math.max(0, selected - VISIBLE_ROWS / 2));
        bindHeader();
    }

    /**
     * Shows or updates the popup next to the caret.
     *
     * @param anchor the text field
     * @param caretX caret position inside the anchor
     * @param lineTop top of the caret's line inside the anchor
     * @param lineBottom bottom of the caret's line inside the anchor
     * @param preferAbove true for the console, whose field sits at the bottom of the screen
     */
    void show(View anchor, int caretX, int lineTop, int lineBottom, List<CompletionItem> items,
              ParameterInfo parameterInfo, boolean preferAbove) {
        CompletionItem keep = selectedItem();
        adapter.setItems(items);
        selected = 0;
        if (keep != null) {
            for (int i = 0; i < items.size(); i++) {
                CompletionItem it = items.get(i);
                if (it.label.equals(keep.label) && it.tail.equals(keep.tail) && it.kind == keep.kind) {
                    selected = i;
                    break;
                }
            }
        }
        info = parameterInfo;
        compactHeader = false;
        header.setMaxLines(Integer.MAX_VALUE);
        bindHeader();
        list.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        if (items.isEmpty() && header.getVisibility() != View.VISIBLE) {
            dismiss();
            return;
        }
        if (!anchor.isAttachedToWindow()) return;

        float density = context.getResources().getDisplayMetrics().density;
        Rect frame = new Rect();
        anchor.getWindowVisibleDisplayFrame(frame);
        int[] loc = new int[2];
        anchor.getLocationInWindow(loc);
        int margin = (int) (8 * density);

        int minWidth = context.getResources().getDimensionPixelSize(R.dimen.ac_popup_min_width);
        int maxWidth = context.getResources().getDimensionPixelSize(R.dimen.ac_popup_max_width);
        int width = preferAbove ? Math.max(anchor.getWidth(), minWidth) : Math.min(maxWidth, Math.max(minWidth, anchor.getWidth() * 2 / 3));
        width = Math.min(width, frame.width() - 2 * margin);

        int rowHeight = context.getResources().getDimensionPixelSize(R.dimen.ac_row_height);
        int rows = Math.min(VISIBLE_ROWS, adapter.getCount());
        int listHeight = rows * rowHeight;
        list.getLayoutParams().height = rows == 0 ? 0 : listHeight;
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(frame.height(), View.MeasureSpec.AT_MOST));
        int height = root.getMeasuredHeight();

        int lineTopInWindow = loc[1] + lineTop;
        int lineBottomInWindow = loc[1] + lineBottom;
        int spaceAbove = lineTopInWindow - frame.top - margin;
        int spaceBelow = frame.bottom - lineBottomInWindow - margin;
        boolean above = preferAbove
                ? spaceAbove >= height || spaceAbove >= spaceBelow
                : spaceBelow < height && spaceAbove > spaceBelow;
        // The popup has to stay clear of the caret's line, so it never grows past this.
        int available = Math.max(0, above ? spaceAbove : spaceBelow);
        if (height > available && rows > 0) {
            // Not enough room: shrink the list first, down to one row.
            int headerHeight = height - listHeight;
            listHeight = Math.max(rowHeight, available - headerHeight);
            list.getLayoutParams().height = listHeight;
            height = headerHeight + listHeight;
        }
        if (height > available && header.getVisibility() == View.VISIBLE) {
            // The parameter info alone is too tall (a command with many variants, a phone in
            // landscape with the keyboard open): keep the variants that fit what is typed and
            // as many lines of them as there is room for.
            int chrome = height - listHeight - header.getMeasuredHeight()
                    + header.getPaddingTop() + header.getPaddingBottom();
            compactHeader = true;
            bindHeader();
            int lineHeight = Math.max(1, header.getLineHeight());
            header.setEllipsize(TextUtils.TruncateAt.END);
            header.setMaxLines(Math.max(1, (available - listHeight - chrome) / lineHeight));
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(frame.height(), View.MeasureSpec.AT_MOST));
            height = root.getMeasuredHeight();
        }
        if (height > available) {
            if (available < rowHeight) {
                // Not even one line fits beside the caret: better no popup than one over the text.
                dismiss();
                return;
            }
            height = available;
        }
        int y = above ? lineTopInWindow - height : lineBottomInWindow;

        int x;
        if (preferAbove) {
            x = loc[0];
        } else {
            x = loc[0] + caretX - (int) (24 * density);
        }
        x = Math.max(frame.left + margin, Math.min(x, frame.right - margin - width));

        if (window.isShowing()) {
            window.update(x, y, width, height);
        } else {
            window.setWidth(width);
            window.setHeight(height);
            window.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y);
        }
        list.setSelection(Math.max(0, selected - VISIBLE_ROWS / 2));
    }

    // ---- header ---------------------------------------------------------------------

    private void bindHeader() {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (info != null) {
            for (ParameterInfo.Line line : headerLines()) {
                if (sb.length() > 0) sb.append('\n');
                int start = sb.length();
                sb.append(line.text);
                if (!line.fits) {
                    sb.setSpan(new ForegroundColorSpan(withAlpha(colorMuted, 0x99)), start, sb.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (line.hasHighlight()) {
                    int hs = start + line.highlightStart;
                    int he = start + line.highlightEnd;
                    sb.setSpan(new StyleSpan(Typeface.BOLD), hs, he, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new ForegroundColorSpan(colorPrimary), hs, he, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
        CompletionItem item = selectedItem();
        String doc = item != null && item.documentation != null && item.kind != CompletionItem.Kind.COMMAND
                ? item.documentation : null;
        if (item != null && item.kind == CompletionItem.Kind.COMMAND && item.documentation != null) {
            doc = item.label + " \u2014 " + item.documentation;
        }
        String note = info == null ? null : info.optionNote;
        String description = info == null ? null : info.description;
        appendNote(sb, doc != null ? doc : (note != null ? note : (sb.length() > 0 ? description : null)));
        header.setText(sb);
        boolean visible = sb.length() > 0;
        header.setVisibility(visible ? View.VISIBLE : View.GONE);
        divider.setVisibility(visible && adapter.getCount() > 0 ? View.VISIBLE : View.GONE);
    }

    /** Every variant, or in compact mode only the ones that fit what has been typed. */
    private List<ParameterInfo.Line> headerLines() {
        if (!compactHeader) return info.lines;
        List<ParameterInfo.Line> out = new ArrayList<>();
        for (ParameterInfo.Line line : info.lines) {
            if (line.fits && line.hasHighlight()) out.add(line);
        }
        if (out.isEmpty()) {
            for (ParameterInfo.Line line : info.lines) {
                if (line.fits) {
                    out.add(line);
                    break;
                }
            }
        }
        return out;
    }

    private void appendNote(SpannableStringBuilder sb, String note) {
        if (note == null || note.isEmpty()) return;
        if (sb.length() > 0) sb.append('\n');
        int start = sb.length();
        sb.append(note);
        sb.setSpan(new ForegroundColorSpan(colorMuted), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.ITALIC), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    // ---- rows -----------------------------------------------------------------------

    private final class Adapter extends BaseAdapter {
        private final List<CompletionItem> items = new ArrayList<>();

        void setItems(List<CompletionItem> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public CompletionItem getItem(int position) {
            return position >= 0 && position < items.size() ? items.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView != null ? convertView
                    : LayoutInflater.from(context).inflate(R.layout.item_autocomplete, parent, false);
            CompletionItem item = items.get(position);
            TextView badge = row.findViewById(R.id.acBadge);
            TextView text = row.findViewById(R.id.acText);
            TextView type = row.findViewById(R.id.acType);

            int[] colors = badgeColors(item.kind);
            badge.setText(badgeLetter(item.kind));
            badge.setBackgroundTintList(ColorStateList.valueOf(colors[0]));
            badge.setTextColor(colors[1]);

            SpannableStringBuilder sb = new SpannableStringBuilder(item.label);
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, item.label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            for (int idx : item.matched) {
                if (idx >= 0 && idx < item.label.length()) {
                    sb.setSpan(new ForegroundColorSpan(colorPrimary), idx, idx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            if (!item.tail.isEmpty()) {
                int start = sb.length();
                sb.append(item.kind == CompletionItem.Kind.OPTION || item.kind == CompletionItem.Kind.FUNCTION
                        ? "" : "  ").append(item.tail);
                sb.setSpan(new ForegroundColorSpan(colorMuted), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (item.kind == CompletionItem.Kind.VARIABLE || item.kind == CompletionItem.Kind.DATASET) {
                    sb.setSpan(new RelativeSizeSpan(0.92f), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            text.setText(sb);
            text.setTextColor(colorText);
            type.setText(typeLabel(item));
            row.setBackgroundColor(position == selected ? colorSelected : Color.TRANSPARENT);
            return row;
        }
    }

    private String typeLabel(CompletionItem item) {
        if (item.typeText != null) return item.typeText;
        if (item.category != null) {
            switch (item.category) {
                case DATA: return context.getString(R.string.ac_cat_data);
                case FILES: return context.getString(R.string.ac_cat_files);
                case STATISTICS: return context.getString(R.string.ac_cat_statistics);
                case MODELS: return context.getString(R.string.ac_cat_models);
                case POSTESTIMATION: return context.getString(R.string.ac_cat_postestimation);
                case GRAPHICS: return context.getString(R.string.ac_cat_graphics);
                case PROGRAMMING: return context.getString(R.string.ac_cat_programming);
                default: return context.getString(R.string.ac_cat_session);
            }
        }
        switch (item.kind) {
            case COMMAND: return context.getString(R.string.ac_kind_command);
            case VARIABLE: return context.getString(R.string.ac_kind_variable);
            case DATASET: return context.getString(R.string.ac_kind_dataset);
            case FILE: return context.getString(R.string.ac_kind_file);
            case FOLDER: return context.getString(R.string.ac_kind_folder);
            case OPTION: return context.getString(R.string.ac_kind_option);
            case KEYWORD: return context.getString(R.string.ac_kind_keyword);
            case PROJECT: return context.getString(R.string.ac_kind_project);
            case ESTIMATE: return context.getString(R.string.ac_kind_estimate);
            case FUNCTION: return context.getString(R.string.ac_kind_function);
            case PLOT: return context.getString(R.string.ac_kind_plot);
            default: return context.getString(R.string.ac_kind_value);
        }
    }

    private static String badgeLetter(CompletionItem.Kind kind) {
        switch (kind) {
            case COMMAND: return "c";
            case VARIABLE: return "v";
            case DATASET: return "d";
            case FILE: return "f";
            case FOLDER: return "/";
            case OPTION: return "o";
            case KEYWORD: return "k";
            case PROJECT: return "p";
            case ESTIMATE: return "e";
            case FUNCTION: return "\u0192";
            case PLOT: return "g";
            default: return "=";
        }
    }

    /** Background and foreground of the badge, from the theme so every theme stays legible. */
    private int[] badgeColors(CompletionItem.Kind kind) {
        int bg;
        int fg;
        switch (kind) {
            case COMMAND:
                bg = com.google.android.material.R.attr.colorPrimaryContainer;
                fg = com.google.android.material.R.attr.colorOnPrimaryContainer;
                break;
            case VARIABLE:
            case FUNCTION:
                bg = com.google.android.material.R.attr.colorTertiaryContainer;
                fg = com.google.android.material.R.attr.colorOnTertiaryContainer;
                break;
            case OPTION:
            case KEYWORD:
            case VALUE:
                bg = com.google.android.material.R.attr.colorSecondaryContainer;
                fg = com.google.android.material.R.attr.colorOnSecondaryContainer;
                break;
            default:
                bg = com.google.android.material.R.attr.colorSurfaceVariant;
                fg = com.google.android.material.R.attr.colorOnSurfaceVariant;
                break;
        }
        return new int[]{MaterialColors.getColor(root, bg), MaterialColors.getColor(root, fg)};
    }
}
