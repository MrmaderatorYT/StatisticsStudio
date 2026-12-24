package com.ccs.statisticstudio.ui.gallery;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GroupPainters;
import com.ccs.statisticstudio.graph.LegendPosition;
import com.ccs.statisticstudio.ui.CanvasGraphSurface;
import com.ccs.statisticstudio.ui.CommandBuilderSheet;
import com.ccs.statisticstudio.ui.InputUtils;
import com.ccs.statisticstudio.ui.graphexport.GraphSettings;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Chooses a graph by its looks: a wall of pictures, then the variables for the one picked.
 *
 * <p>Like the command builder it shows the command it writes, so that the picture is also
 * the shortest way to learn what to type next time.
 */
public class GraphGallerySheet extends BottomSheetDialogFragment {

    private static final String STATE_ENTRY = "entry";
    private static final String STATE_SLOT = "slot";
    private static final String STATE_TOPIC = "topic";

    /** Size a thumbnail is laid out at before being scaled down, so its text stays in proportion. */
    private static final int DRAW_WIDTH = 600;
    private static final int DRAW_HEIGHT = 400;
    private static final int TITLE_BAND = 52;
    private static final int THUMB_WIDTH = 480;
    private static final int THUMB_HEIGHT = 320;

    private CommandBuilderSheet.Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService worker;
    private final Map<String, Bitmap> thumbs = new HashMap<>();
    private GraphPalette palette;

    private GraphGallery.Topic topic;
    private GraphGallery.Entry entry;
    private GraphGallery.Variables variables;
    private SlotPicker picker;
    private List<List<String>> chosen = new ArrayList<>();

    private View grid;
    private View details;
    private GridAdapter adapter;
    private LinearLayout slotList;
    private TextView preview;
    private TextView missing;
    private MaterialButton insert;
    private MaterialButton run;

    @Override
    public int getTheme() {
        return R.style.Widget_StatisticStudio_BottomSheetDialog;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof CommandBuilderSheet.Host) host = (CommandBuilderSheet.Host) context;
    }

    @NonNull
    @Override
    public android.app.Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        // Back leaves the variables for the pictures first, and only then the sheet.
        dialog.setOnKeyListener((d, code, event) -> {
            boolean leave = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE;
            if (!leave || entry == null) return false;
            if (event.getAction() == KeyEvent.ACTION_UP) showGrid();
            return true;
        });
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_graph_gallery, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        grid = view.findViewById(R.id.pageGalleryGrid);
        details = view.findViewById(R.id.pageGalleryDetails);
        slotList = view.findViewById(R.id.listGallerySlots);
        preview = view.findViewById(R.id.tvGalleryPreview);
        missing = view.findViewById(R.id.tvGalleryMissing);
        insert = view.findViewById(R.id.btnGalleryInsert);
        run = view.findViewById(R.id.btnGalleryRun);

        palette = GraphSettings.palette(requireContext()).copy();
        palette.legend = LegendPosition.HIDDEN;
        // Relative to a card a full-size stroke would be a hair and full-size text unreadable.
        palette.lineScale = Math.max(1.6f, palette.lineScale);
        palette.fontScale = 1.15f;
        variables = GraphGallery.Variables.of(host == null ? null : host.getBuilderDataFrame());
        picker = new SlotPicker(requireContext(), variables, this::refresh);

        if (savedInstanceState != null) {
            String t = savedInstanceState.getString(STATE_TOPIC);
            if (t != null) topic = GraphGallery.Topic.valueOf(t);
        }
        RecyclerView list = view.findViewById(R.id.rvGallery);
        adapter = new GridAdapter();
        GridLayoutManager layout = new GridLayoutManager(requireContext(), 2);
        list.setLayoutManager(layout);
        list.setAdapter(adapter);
        list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int span = Math.max(2, (int) ((r - l) / (170 * getResources().getDisplayMetrics().density)));
            if (span != layout.getSpanCount()) v.post(() -> layout.setSpanCount(span));
            // A topic with few graphs must not shrink the sheet and move the topics away
            // from under the finger.
            if (b - t > v.getMinimumHeight()) v.post(() -> v.setMinimumHeight(b - t));
        });

        ChipGroup topics = view.findViewById(R.id.groupGalleryTopics);
        addTopic(topics, null, R.string.gallery_topic_all);
        for (GraphGallery.Topic t : GraphGallery.Topic.values()) addTopic(topics, t, t.title);
        adapter.show(topic);

        View back = view.findViewById(R.id.btnGalleryBack);
        back.setOnClickListener(v -> showGrid());
        insert.setOnClickListener(v -> finish(false));
        run.setOnClickListener(v -> finish(true));
        InputUtils.applyHandPointer(back, insert, run);

        worker = Executors.newSingleThreadExecutor();
        for (GraphGallery.Entry e : GraphGallery.entries()) draw(e);

        GraphGallery.Entry open = savedInstanceState == null ? null
                : GraphGallery.find(savedInstanceState.getString(STATE_ENTRY, ""));
        if (open != null) {
            List<List<String>> saved = new ArrayList<>();
            for (int i = 0; i < open.slots.size(); i++) {
                List<String> names = savedInstanceState.getStringArrayList(STATE_SLOT + i);
                saved.add(names == null ? new ArrayList<>() : names);
            }
            showDetails(open, saved);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        if (topic != null) out.putString(STATE_TOPIC, topic.name());
        if (entry == null) return;
        out.putString(STATE_ENTRY, entry.id);
        for (int i = 0; i < chosen.size(); i++) {
            out.putStringArrayList(STATE_SLOT + i, new ArrayList<>(chosen.get(i)));
        }
    }

    @Override
    public void onDestroyView() {
        if (worker != null) worker.shutdownNow();
        worker = null;
        main.removeCallbacksAndMessages(null);
        super.onDestroyView();
    }

    // =====================================================================
    // Pictures
    // =====================================================================

    private void addTopic(ChipGroup group, @Nullable GraphGallery.Topic t, int title) {
        Chip chip = new Chip(requireContext());
        chip.setId(View.generateViewId());
        chip.setText(title);
        chip.setCheckable(true);
        chip.setChecked(t == topic);
        chip.setOnClickListener(v -> {
            topic = t;
            adapter.show(t);
        });
        InputUtils.applyHandPointer(chip);
        group.addView(chip);
    }

    /** Draws one thumbnail off the main thread and puts it up when it is ready. */
    private void draw(GraphGallery.Entry e) {
        GraphPalette p = palette;
        worker.execute(() -> {
            Bitmap bitmap = Bitmap.createBitmap(THUMB_WIDTH, THUMB_HEIGHT, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.scale((float) THUMB_WIDTH / DRAW_WIDTH, (float) THUMB_HEIGHT / DRAW_HEIGHT);
            GraphSpec spec = GraphGallery.example(e);
            // Without a title its band is empty; panels have none and use the full height.
            int band = spec.getPainter() instanceof GroupPainters.Panels ? 0 : TITLE_BAND;
            canvas.drawColor(p.background);
            canvas.translate(0, -band);
            GraphRenderer.render(spec, new CanvasGraphSurface(canvas), p, DRAW_WIDTH, DRAW_HEIGHT + band);
            main.post(() -> {
                thumbs.put(e.id, bitmap);
                adapter.refresh(e);
                View view = getView();
                if (e == entry && view != null) {
                    ((ImageView) view.findViewById(R.id.ivGalleryLarge)).setImageBitmap(bitmap);
                }
            });
        });
    }

    private final class GridAdapter extends RecyclerView.Adapter<GridAdapter.Holder> {
        private final List<GraphGallery.Entry> shown = new ArrayList<>();

        final class Holder extends RecyclerView.ViewHolder {
            final ImageView picture;
            final TextView name;

            Holder(View v) {
                super(v);
                picture = v.findViewById(R.id.ivGalleryThumb);
                name = v.findViewById(R.id.tvGalleryItemName);
            }
        }

        void show(@Nullable GraphGallery.Topic t) {
            shown.clear();
            for (GraphGallery.Entry e : GraphGallery.entries()) if (t == null || e.topic == t) shown.add(e);
            notifyDataSetChanged();
        }

        void refresh(GraphGallery.Entry e) {
            int at = shown.indexOf(e);
            if (at >= 0) notifyItemChanged(at);
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            Holder h = new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_gallery_graph, parent, false));
            InputUtils.applyHandPointer(h.itemView);
            return h;
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            GraphGallery.Entry e = shown.get(position);
            h.name.setText(e.title);
            h.picture.setImageBitmap(thumbs.get(e.id));
            h.itemView.setOnClickListener(v -> showDetails(e, variables.suggest(e)));
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    // =====================================================================
    // Variables
    // =====================================================================

    private void showGrid() {
        entry = null;
        details.setVisibility(View.GONE);
        grid.setVisibility(View.VISIBLE);
    }

    private void showDetails(GraphGallery.Entry e, List<List<String>> names) {
        entry = e;
        chosen = names;
        View view = requireView();
        ((TextView) view.findViewById(R.id.tvGalleryName)).setText(e.title);
        ((TextView) view.findViewById(R.id.tvGalleryDescription)).setText(e.description);
        ((ImageView) view.findViewById(R.id.ivGalleryLarge)).setImageBitmap(thumbs.get(e.id));
        grid.setVisibility(View.GONE);
        details.setVisibility(View.VISIBLE);
        details.scrollTo(0, 0);
        refresh();
    }

    private void refresh() {
        slotList.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        boolean noneFits = false;
        for (int i = 0; i < entry.slots.size(); i++) {
            GraphGallery.Slot slot = entry.slots.get(i);
            TextView label = new TextView(requireContext());
            label.setText(slot.label);
            label.setTextAppearance(R.style.TextAppearance_StatisticStudio_Caption);
            label.setPadding(0, (int) (12 * density), 0, 0);
            slotList.addView(label);
            slotList.addView(picker.chips(slot, chosen.get(i), chosen), new LinearLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
            noneFits |= variables.matching(slot).size() < slot.min;
        }
        preview.setText(getString(R.string.gallery_prompt, entry.preview(chosen)));
        boolean ready = entry.command(chosen) != null;
        insert.setEnabled(ready);
        run.setEnabled(ready);
        boolean noData = entry.needsData() && (host == null || host.getBuilderDataFrame() == null
                || host.getBuilderDataFrame().getRowCount() == 0);
        missing.setVisibility(noData || noneFits ? View.VISIBLE : View.GONE);
        missing.setText(noData ? R.string.gallery_no_data : R.string.gallery_none_fits);
    }

    private void finish(boolean runNow) {
        String command = entry == null ? null : entry.command(chosen);
        if (command == null || host == null) return;
        if (runNow) host.onBuilderRun(command);
        else host.onBuilderInsert(command);
        dismiss();
    }
}
