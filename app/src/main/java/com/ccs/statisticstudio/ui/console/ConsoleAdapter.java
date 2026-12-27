package com.ccs.statisticstudio.ui.console;

import android.content.Context;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.engine.DesignMatrix;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.help.HelpCatalog;
import com.ccs.statisticstudio.help.HelpLinker;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Renders the results list.
 *
 * <p>The central decision is in {@link #bindEstimation}: Stata's coefficient table is 78
 * characters wide and a phone fits about 49 in monospace, so an estimation result is
 * rendered as a real table that reflows to the available width. The original fixed-width
 * text is one tap away, because that is the form people paste into a paper.
 */
public class ConsoleAdapter extends RecyclerView.Adapter<ConsoleAdapter.EntryHolder> {

    /** What the card's buttons and suggested next steps report back to the host. */
    public interface Listener {
        /** Run a command again, or run one suggested by a result. */
        void onRunCommand(String command);

        /** Put a command in the input box without running it. */
        void onInsertCommand(String command);

        void onCopy(String text);

        /** Open the full-size viewer for the graph this card is showing. */
        void onOpenGraph(ConsoleEntry entry);

        /** The dataset a single-plot graph should be drawn from. */
        com.ccs.statisticstudio.model.DataFrame getDataFrame();

        /** Run several lines — a loop or a program from a help page — as one script. */
        default void onRunScript(String script) {
            onRunCommand(script);
        }

        /** Open the help browser at a command's page. */
        default void onOpenHelp(String topic) {
        }

        /** Put this card's result into a report. */
        default void onCreateReport(ConsoleEntry entry) {
        }

        /** Where "To project" in the graph export dialog writes; null hides that action. */
        default java.io.File getExportDirectory() {
            return null;
        }
    }

    /** Marks a chip that opens the help browser rather than typing a command. */
    private static final String HELP_PREFIX = "\u0000help:";

    private final List<ConsoleEntry> entries;
    private final Listener listener;
    /** Size of the fixed-width result text, driven by Ctrl + wheel as before. */
    private float monoTextSize = 13f;

    public ConsoleAdapter(List<ConsoleEntry> entries, Listener listener) {
        this.entries = entries;
        this.listener = listener;
        setHasStableIds(false);
    }

    @NonNull
    @Override
    public EntryHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_console_entry, parent, false);
        return new EntryHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull EntryHolder holder, int position) {
        holder.bind(entries.get(position));
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    /** Sets the fixed-width text size and redraws. */
    public void setMonoTextSize(float sizeSp) {
        this.monoTextSize = Math.max(8f, Math.min(30f, sizeSp));
        notifyDataSetChanged();
    }

    /** How many fixed-width characters fit across a card in a list {@code listWidth} pixels wide. */
    public int textColumns(Context ctx, int listWidth) {
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setTypeface(android.graphics.Typeface.MONOSPACE);
        paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                monoTextSize, ctx.getResources().getDisplayMetrics()));
        float inside = listWidth - 2f * ctx.getResources().getDimension(R.dimen.space_3);
        return (int) Math.floor(inside / paint.measureText("0") + 0.01f);
    }

    public float getMonoTextSize() {
        return monoTextSize;
    }

    class EntryHolder extends RecyclerView.ViewHolder {

        final View header;
        final ImageView chevron;
        final TextView command;
        final ImageButton rerun;
        final ImageButton copy;
        final View body;
        final LinearLayout stats;
        final LinearLayout table;
        final View textScroll;
        final TextView text;
        final ChipGroup actions;
        final View actionsScroll;
        final android.widget.FrameLayout graph;

        EntryHolder(@NonNull View itemView) {
            super(itemView);
            header = itemView.findViewById(R.id.rowEntryHeader);
            chevron = itemView.findViewById(R.id.ivEntryChevron);
            command = itemView.findViewById(R.id.tvEntryCommand);
            rerun = itemView.findViewById(R.id.btnEntryRerun);
            copy = itemView.findViewById(R.id.btnEntryCopy);
            body = itemView.findViewById(R.id.containerEntryBody);
            stats = itemView.findViewById(R.id.rowEntryStats);
            table = itemView.findViewById(R.id.containerEntryTable);
            textScroll = itemView.findViewById(R.id.scrollEntryText);
            text = itemView.findViewById(R.id.tvEntryText);
            actions = itemView.findViewById(R.id.groupEntryActions);
            actionsScroll = itemView.findViewById(R.id.scrollEntryActions);
            graph = itemView.findViewById(R.id.containerEntryGraph);
            com.ccs.statisticstudio.ui.InputUtils.applyHandPointer(graph);
        }

        void bind(ConsoleEntry entry) {
            Context ctx = itemView.getContext();

            if (entry.isBanner || entry.command == null) {
                header.setVisibility(View.GONE);
            } else {
                header.setVisibility(View.VISIBLE);
                command.setText(entry.command);
                command.setTextColor(entry.hasError()
                        ? ThemeManager.getTerminalErrorColor(ctx)
                        : ThemeManager.getTerminalCommandColor(ctx));
                chevron.setImageResource(entry.isCollapsed()
                        ? R.drawable.ic_chevron_right_16
                        : R.drawable.ic_expand_more_16);

                header.setOnClickListener(v -> {
                    entry.setCollapsed(!entry.isCollapsed());
                    notifyItemChanged(getAdapterPosition());
                });
                rerun.setOnClickListener(v -> listener.onRunCommand(entry.command));
                copy.setOnClickListener(v -> listener.onCopy(entry.getCopyText()));
            }

            if (entry.isCollapsed()) {
                body.setVisibility(View.GONE);
                return;
            }
            body.setVisibility(View.VISIBLE);

            RegressionResult estimation = entry.getEstimation();
            boolean structured = estimation != null && !entry.isShowRawText();

            stats.setVisibility(structured ? View.VISIBLE : View.GONE);
            table.setVisibility(structured ? View.VISIBLE : View.GONE);
            // A graph-only command prints nothing, and an empty text block left a band of
            // dead space under the plot.
            boolean hasText = !entry.getLines().isEmpty();
            textScroll.setVisibility((!structured && hasText) ? View.VISIBLE : View.GONE);

            bindGraph(ctx, entry);

            if (structured) {
                bindEstimation(ctx, estimation);
            } else if (hasText) {
                text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, monoTextSize);
                CharSequence body = colourise(ctx, entry);
                if (HelpLinker.isHelpCommand(entry.command)) {
                    // Help output is for acting on: examples and page names are links.
                    // Selectable text swallows link taps, so the two are exclusive.
                    text.setTextIsSelectable(false);
                    text.setText(linkHelp(ctx, (SpannableStringBuilder) body));
                    text.setMovementMethod(LinkMovementMethod.getInstance());
                } else {
                    // Turning selection back on also restores its movement method.
                    text.setTextIsSelectable(true);
                    text.setText(body);
                }
            }

            bindActions(ctx, entry);
        }

        /** Draws the card's graph, if it has one, at a size that fits in the list. */
        private void bindGraph(Context ctx, ConsoleEntry entry) {
            graph.removeAllViews();
            if (!entry.hasGraph()) {
                graph.setVisibility(View.GONE);
                return;
            }

            com.ccs.statisticstudio.ui.MultiLayerChartView plot = null;
            if (entry.getGraphSpec() != null) {
                com.ccs.statisticstudio.ui.MultiLayerChartView chart =
                        new com.ccs.statisticstudio.ui.MultiLayerChartView(ctx);
                chart.setSpec(entry.getGraphSpec());
                plot = chart;
            } else if (entry.getGraphType() != null) {
                com.ccs.statisticstudio.ui.StatChartView chart =
                        new com.ccs.statisticstudio.ui.StatChartView(ctx);
                com.ccs.statisticstudio.ui.ChartBinder.bind(chart, listener.getDataFrame(),
                        entry.getGraphType(), entry.getGraphY(), entry.getGraphX(),
                        entry.getGraphSlope(), entry.getGraphIntercept());
                plot = chart;
            }

            if (plot == null) {
                graph.setVisibility(View.GONE);
                return;
            }
            // The inline plot is a preview: touches belong to the card, which scrolls with
            // the list and opens the full viewer.
            plot.setInteractive(false);
            plot.setClickable(false);
            plot.setFocusable(false);
            graph.addView(plot, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            com.ccs.statisticstudio.graph.GraphPainter painter = entry.getGraphSpec() == null ? null
                    : entry.getGraphSpec().getPainter();
            // Cards are recycled, so the ordinary height is set as well as the tall one.
            graph.getLayoutParams().height = ctx.getResources().getDimensionPixelSize(
                    painter != null && painter.needsHeight() ? R.dimen.console_graph_tall : R.dimen.console_graph);
            graph.setVisibility(View.VISIBLE);
            graph.setOnClickListener(v -> listener.onOpenGraph(entry));
        }

        /** Opens the export dialog for the card's graph, whichever kind it is. */
        private void openGraphExport(Context ctx, ConsoleEntry entry) {
            com.ccs.statisticstudio.graph.GraphSpec spec = entry.getGraphSpec();
            if (spec == null) {
                spec = com.ccs.statisticstudio.graph.LegacyGraphs.build(listener.getDataFrame(),
                        entry.getGraphType(), entry.getGraphY(), entry.getGraphX(),
                        entry.getGraphSlope(), entry.getGraphIntercept());
            }
            com.ccs.statisticstudio.ui.graphexport.GraphExportDialog.open(ctx, spec,
                    listener.getExportDirectory());
        }

        /** Colours the output the way the terminal used to, per line rather than per card. */
        private CharSequence colourise(Context ctx, ConsoleEntry entry) {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int textColor = ThemeManager.getTerminalTextColor(ctx);
            int errorColor = ThemeManager.getTerminalErrorColor(ctx);
            List<ConsoleEntry.Line> lines = entry.getLines();
            for (int i = 0; i < lines.size(); i++) {
                ConsoleEntry.Line line = lines.get(i);
                int start = sb.length();
                sb.append(line.text);
                if (i < lines.size() - 1) sb.append('\n');
                sb.setSpan(new ForegroundColorSpan(line.isError ? errorColor : textColor),
                        start, sb.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return sb;
        }

        /**
         * Builds the fit statistics and the coefficient table.
         *
         * <p>Rows follow the result's own layout when it has one, so factor-variable
         * headers and base levels appear exactly as in the text output.
         */
        private void bindEstimation(Context ctx, RegressionResult r) {
            stats.removeAllViews();
            addStat(ctx, stats, ctx.getString(R.string.stat_obs), String.valueOf(r.getNObs()));

            boolean likelihood = !Double.isNaN(r.getExtraStat("ll", Double.NaN));
            if (!likelihood && Double.isNaN(r.getR2()) || "mixed".equals(r.getEstimatorKind())) {
                // No R-squared to show; the chi-squared only where the model has one.
                if (r.getExtraStats().containsKey("chi2_p")) {
                    addStat(ctx, stats, ctx.getString(R.string.stat_chi2), format(r.getExtraStat("chi2", 0), 2));
                    addStat(ctx, stats, ctx.getString(R.string.stat_prob), format(r.getExtraStat("chi2_p", 1), 4));
                }
            } else if (likelihood) {
                addStat(ctx, stats, ctx.getString(R.string.stat_pseudo_r2),
                        format(r.getExtraStat("r2_p", 0), 4));
                addStat(ctx, stats, ctx.getString(R.string.stat_chi2),
                        format(r.getExtraStat("chi2", 0), 2));
                addStat(ctx, stats, ctx.getString(R.string.stat_prob),
                        format(r.getExtraStat("chi2_p", 1), 4));
            } else {
                addStat(ctx, stats, ctx.getString(R.string.stat_r2), format(r.getR2(), 4));
                addStat(ctx, stats, String.format(Locale.US, "F(%d, %d)",
                        r.getDfModel(), r.getDfResidual()), format(r.getFStat(), 2));
                addStat(ctx, stats, ctx.getString(R.string.stat_prob), format(r.getProbF(), 4));
            }

            table.removeAllViews();
            LayoutInflater inflater = LayoutInflater.from(ctx);
            table.addView(buildHeaderRow(ctx, inflater, r.isUseNormalInference()));

            double[] b = r.getCoefficients();
            double[] se = r.getStdErrors();
            double[] p = r.getPValues();
            List<DesignMatrix.CoefRow> layout = r.getLayout();

            if (layout != null && !layout.isEmpty()) {
                for (DesignMatrix.CoefRow row : layout) {
                    if (row.isHeader) {
                        table.addView(buildBlockHeader(ctx, row.label));
                    } else if (row.isBase) {
                        table.addView(buildRow(ctx, inflater, row.label, null, null, null, true));
                    } else if (row.betaIndex < b.length) {
                        int i = row.betaIndex;
                        table.addView(buildRow(ctx, inflater, row.label,
                                format(b[i], 4), format(se[i], 4), format(p[i], 3), false));
                    }
                }
            } else {
                List<String> names = r.getIndepVarNames();
                for (int i = 0; i < names.size() && i < b.length; i++) {
                    table.addView(buildRow(ctx, inflater, names.get(i),
                            format(b[i], 4), format(se[i], 4), format(p[i], 3), false));
                }
            }
            if (r.hasConstant()) {
                int c = r.getIndepVarNames().size();
                if (c < b.length) {
                    table.addView(buildRow(ctx, inflater, "_cons",
                            format(b[c], 4), format(se[c], 4), format(p[c], 3), false));
                }
            }
        }

        private View buildHeaderRow(Context ctx, LayoutInflater inflater, boolean normal) {
            View row = inflater.inflate(R.layout.item_coef_row, table, false);
            TextView name = row.findViewById(R.id.tvCoefName);
            TextView value = row.findViewById(R.id.tvCoefValue);
            TextView seView = row.findViewById(R.id.tvCoefSe);
            TextView pView = row.findViewById(R.id.tvCoefP);

            name.setText(R.string.col_variable);
            value.setText(R.string.col_coefficient);
            seView.setText(R.string.col_std_err);
            pView.setText(normal ? R.string.col_p_z : R.string.col_p_t);

            for (TextView tv : new TextView[]{name, value, seView, pView}) {
                tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f);
                tv.setTypeface(null, android.graphics.Typeface.NORMAL);
                tv.setTextColor(resolve(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant));
            }
            row.setMinimumHeight(0);
            return row;
        }

        private View buildBlockHeader(Context ctx, String label) {
            TextView tv = new TextView(ctx);
            tv.setText(label);
            tv.setTypeface(android.graphics.Typeface.MONOSPACE);
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);
            tv.setTextColor(resolve(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant));
            int pad = ctx.getResources().getDimensionPixelSize(R.dimen.space_3);
            tv.setPadding(pad, pad / 2, pad, 0);
            return tv;
        }

        private View buildRow(Context ctx, LayoutInflater inflater, String label,
                              String coef, String se, String p, boolean base) {
            View row = inflater.inflate(R.layout.item_coef_row, table, false);
            ((TextView) row.findViewById(R.id.tvCoefName)).setText(label);
            TextView value = row.findViewById(R.id.tvCoefValue);
            TextView seView = row.findViewById(R.id.tvCoefSe);
            TextView pView = row.findViewById(R.id.tvCoefP);

            if (base) {
                // A base level has no estimate; saying so beats an empty row.
                value.setText(R.string.coef_base_level);
                value.setTextColor(resolve(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant));
                seView.setText("");
                pView.setText("");
            } else {
                value.setText(coef);
                seView.setText(se);
                pView.setText(p);
                // A conventionally significant coefficient is the one a reader looks for.
                boolean significant = parseOrNaN(p) < 0.05;
                pView.setTypeface(android.graphics.Typeface.MONOSPACE,
                        significant ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
            return row;
        }

        /** Lays tappable spans over the examples and page names of a help card. */
        private CharSequence linkHelp(Context ctx, SpannableStringBuilder sb) {
            int linkColor = ThemeManager.getTerminalCommandColor(ctx);
            for (HelpLinker.Link link : HelpLinker.findLinks(sb.toString())) {
                if (link.end > sb.length()) continue;
                final HelpLinker.Link target = link;
                sb.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(@NonNull View widget) {
                        if (target.kind == HelpLinker.Kind.TOPIC) {
                            listener.onRunCommand("help " + target.value);
                        } else {
                            showExampleActions((TextView) widget, target);
                        }
                    }

                    @Override
                    public void updateDrawState(@NonNull android.text.TextPaint ds) {
                        ds.setColor(linkColor);
                        ds.setUnderlineText(target.kind == HelpLinker.Kind.TOPIC);
                    }
                }, link.start, link.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return sb;
        }

        /** Run, type in or copy a tapped example, from a menu opened on its line. */
        private void showExampleActions(TextView widget, HelpLinker.Link link) {
            Context ctx = widget.getContext();
            boolean multiLine = link.value.contains("\n");
            List<String> labels = new ArrayList<>();
            labels.add(ctx.getString(R.string.help_action_run));
            if (!multiLine) labels.add(ctx.getString(R.string.help_action_insert));
            labels.add(ctx.getString(R.string.help_action_copy));

            android.widget.ListPopupWindow popup = new android.widget.ListPopupWindow(ctx);
            popup.setAdapter(new android.widget.ArrayAdapter<>(ctx,
                    android.R.layout.simple_list_item_1, labels));
            popup.setAnchorView(widget);
            popup.setModal(true);
            popup.setContentWidth(ctx.getResources().getDimensionPixelSize(R.dimen.pane_rail_width));
            android.text.Layout layout = widget.getLayout();
            if (layout != null) {
                // Under the tapped line rather than under the whole, possibly tall, card.
                int line = layout.getLineForOffset(link.start);
                int x = (int) layout.getPrimaryHorizontal(link.start) + widget.getTotalPaddingLeft();
                popup.setHorizontalOffset(x);
                popup.setVerticalOffset(layout.getLineBottom(line) + widget.getTotalPaddingTop()
                        - widget.getHeight());
            }
            popup.setOnItemClickListener((parent, view, position, id) -> {
                String label = labels.get(position);
                if (label.equals(ctx.getString(R.string.help_action_run))) {
                    if (multiLine) listener.onRunScript(link.value);
                    else listener.onRunCommand(link.value);
                } else if (label.equals(ctx.getString(R.string.help_action_insert))) {
                    listener.onInsertCommand(link.value);
                } else {
                    listener.onCopy(link.value);
                }
                popup.dismiss();
            });
            popup.show();
        }

        /** Suggested next commands, plus the switch back to Stata's own text. */
        private void bindActions(Context ctx, ConsoleEntry entry) {
            actions.removeAllViews();
            List<String[]> suggestions = new ArrayList<>();

            // A help card offers the full, interactive page in the help browser.
            String helpTopic = null;
            if (HelpLinker.isHelpCommand(entry.command)) {
                String[] parts = entry.command.trim().split("\\s+");
                helpTopic = parts.length > 1 ? HelpCatalog.resolveName(parts[1]) : "";
                if (helpTopic != null) {
                    suggestions.add(new String[]{ctx.getString(R.string.help_open_page), HELP_PREFIX + helpTopic});
                }
            }

            if (entry.getEstimation() != null) {
                suggestions.add(new String[]{
                        ctx.getString(entry.isShowRawText()
                                ? R.string.action_show_table : R.string.action_show_stat_text),
                        null});
                suggestions.add(new String[]{"predict yhat, xb", "predict yhat, xb"});
                suggestions.add(new String[]{"margins, dydx(*)", "margins, dydx(*)"});
                suggestions.add(new String[]{"estat ic", "estat ic"});
            }

            boolean graphAction = entry.hasGraph();
            boolean report = com.ccs.statisticstudio.ui.report.Report.isAnalysis(entry);
            if (suggestions.isEmpty() && !graphAction && !report) {
                actionsScroll.setVisibility(View.GONE);
                return;
            }
            actionsScroll.setVisibility(View.VISIBLE);

            if (graphAction) {
                Chip download = new Chip(ctx);
                download.setText(R.string.graph_export_card_action);
                download.setTextSize(12f);
                download.setChipMinHeight(ctx.getResources().getDisplayMetrics().density * 32);
                download.setEnsureMinTouchTargetSize(false);
                download.setChipIconResource(R.drawable.ic_cloud_download_24);
                download.setChipIconVisible(true);
                download.setOnClickListener(v -> openGraphExport(ctx, entry));
                actions.addView(download);
            }

            if (report) {
                Chip chip = new Chip(ctx);
                chip.setText(R.string.report_open);
                chip.setTextSize(12f);
                chip.setChipMinHeight(ctx.getResources().getDisplayMetrics().density * 32);
                chip.setEnsureMinTouchTargetSize(false);
                chip.setChipIconResource(R.drawable.ic_share_24);
                chip.setChipIconVisible(true);
                chip.setOnClickListener(v -> listener.onCreateReport(entry));
                actions.addView(chip);
            }

            for (String[] suggestion : suggestions) {
                Chip chip = new Chip(ctx);
                chip.setText(suggestion[0]);
                chip.setTextSize(12f);
                chip.setChipMinHeight(ctx.getResources().getDisplayMetrics().density * 32);
                chip.setEnsureMinTouchTargetSize(false);
                if (suggestion[1] == null) {
                    chip.setOnClickListener(v -> {
                        entry.setShowRawText(!entry.isShowRawText());
                        notifyItemChanged(getAdapterPosition());
                    });
                } else if (suggestion[1].startsWith(HELP_PREFIX)) {
                    String topic = suggestion[1].substring(HELP_PREFIX.length());
                    chip.setChipIconResource(R.drawable.ic_help_outline_24);
                    chip.setOnClickListener(v -> listener.onOpenHelp(topic.isEmpty() ? null : topic));
                } else {
                    String command = suggestion[1];
                    chip.setTypeface(android.graphics.Typeface.MONOSPACE);
                    chip.setOnClickListener(v -> listener.onInsertCommand(command));
                }
                actions.addView(chip);
            }
        }

        private void addStat(Context ctx, LinearLayout parent, String label, String value) {
            LinearLayout column = new LinearLayout(ctx);
            column.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(ctx.getResources().getDimensionPixelSize(R.dimen.space_4));
            column.setLayoutParams(lp);

            TextView caption = new TextView(ctx);
            caption.setText(label);
            caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f);
            caption.setTextColor(resolve(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant));

            TextView number = new TextView(ctx);
            number.setText(value);
            number.setTypeface(android.graphics.Typeface.MONOSPACE);
            number.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f);
            number.setTextColor(resolve(ctx, com.google.android.material.R.attr.colorOnSurface));

            column.addView(caption);
            column.addView(number);
            parent.addView(column);
        }

        private static double parseOrNaN(String s) {
            try {
                return Double.parseDouble(s);
            } catch (Exception e) {
                return Double.NaN;
            }
        }
    }

    /**
     * Formats a coefficient for a narrow column. Large magnitudes drop decimals rather
     * than overflow into the next column, which is what made a four-figure constant and
     * its standard error run together.
     */
    private static String format(double v, int decimals) {
        if (Double.isNaN(v)) return ".";
        double magnitude = Math.abs(v);
        int used = decimals;
        if (magnitude >= 100000) used = Math.min(used, 0);
        else if (magnitude >= 10000) used = Math.min(used, 1);
        else if (magnitude >= 1000) used = Math.min(used, 2);
        else if (magnitude >= 100) used = Math.min(used, 3);
        return String.format(Locale.US, "%." + used + "f", v);
    }

    private static int resolve(Context ctx, int attr) {
        android.util.TypedValue tv = new android.util.TypedValue();
        ctx.getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
