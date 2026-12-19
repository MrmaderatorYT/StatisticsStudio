package com.ccs.statisticstudio.ui.help;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.help.ExampleRunPlanner;
import com.ccs.statisticstudio.help.HelpCatalog;
import com.ccs.statisticstudio.help.HelpCategory;
import com.ccs.statisticstudio.help.HelpTopic;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.ccs.statisticstudio.ui.InputUtils;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The searchable help browser.
 *
 * <p>An index of every command, filed by category and searchable as you type, and a page
 * view that turns the reference text into something to act on: the syntax coloured like the
 * editor, options as a list, each example a card that runs in the console — loading the
 * sample data it was written for first — and links to related pages. Pages opened from
 * other pages form a back stack, so following "see also" links can always be retraced.
 */
public class HelpActivity extends AppCompatActivity {

    private static final String STATE_STACK = "help_stack";
    private static final String STATE_QUERY = "help_query";
    private static final String STATE_CATEGORY = "help_category";

    private HelpCatalog catalog;
    private boolean twoPane;

    private TextView tvTitle;
    private EditText etSearch;
    private ImageButton btnClearSearch;
    private ChipGroup groupCategories;
    private RecyclerView rvTopics;
    private TextView tvEmpty;
    private View paneIndex;
    private NestedScrollView scrollPage;
    private LinearLayout containerPage;
    private View placeholder;

    private final TopicAdapter adapter = new TopicAdapter();
    /** Pages opened, most recent last. */
    private final Deque<String> stack = new ArrayDeque<>();
    /** The category filter, or {@code null} for all. */
    private HelpCategory category;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.init(this);
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_help);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.helpRoot), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        catalog = HelpLauncher.catalog(this);
        tvTitle = findViewById(R.id.tvHelpTitle);
        etSearch = findViewById(R.id.etHelpSearch);
        btnClearSearch = findViewById(R.id.btnHelpClearSearch);
        groupCategories = findViewById(R.id.groupHelpCategories);
        rvTopics = findViewById(R.id.rvHelpTopics);
        tvEmpty = findViewById(R.id.tvHelpEmpty);
        paneIndex = findViewById(R.id.paneHelpIndex);
        scrollPage = findViewById(R.id.scrollHelpPage);
        containerPage = findViewById(R.id.containerHelpPage);
        placeholder = findViewById(R.id.tvHelpPlaceholder);
        twoPane = placeholder != null;

        rvTopics.setLayoutManager(new LinearLayoutManager(this));
        rvTopics.setAdapter(adapter);

        ImageButton back = findViewById(R.id.btnHelpBack);
        back.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        btnClearSearch.setOnClickListener(v -> etSearch.setText(""));
        InputUtils.applyHandPointer(back, btnClearSearch);

        String restoredQuery = null;
        if (savedInstanceState != null) {
            ArrayList<String> saved = savedInstanceState.getStringArrayList(STATE_STACK);
            if (saved != null) stack.addAll(saved);
            restoredQuery = savedInstanceState.getString(STATE_QUERY);
            category = HelpCategory.fromKey(savedInstanceState.getString(STATE_CATEGORY));
        }

        buildCategoryChips();
        if (restoredQuery != null) etSearch.setText(restoredQuery);
        // The watcher below keeps the clear button in step from now on; it is not attached
        // yet, so a query restored after rotation has to show the button here.
        btnClearSearch.setVisibility(restoredQuery != null && !restoredQuery.isEmpty()
                ? View.VISIBLE : View.GONE);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                btnClearSearch.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                refreshIndex();
                // Typing is a request for the index; on a phone it must come back into view.
                if (!twoPane && !stack.isEmpty() && s.length() > 0) {
                    stack.clear();
                    showCurrent();
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            // Enter opens the best match, which is what a keyboard user expects.
            List<HelpTopic> results = catalog.search(etSearch.getText().toString());
            if (!results.isEmpty()) openTopic(results.get(0).getName(), true);
            return true;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // Opened on a page from elsewhere, one Back returns there; otherwise Back
                // retraces the pages, then the index.
                boolean openedOnPage = getIntent().hasExtra(HelpLauncher.EXTRA_TOPIC);
                if (stack.size() > 1 || (!twoPane && !openedOnPage && !stack.isEmpty())) {
                    stack.removeLast();
                    showCurrent();
                } else {
                    finish();
                }
            }
        });

        refreshIndex();
        if (savedInstanceState == null) {
            String topic = getIntent().getStringExtra(HelpLauncher.EXTRA_TOPIC);
            if (topic != null) {
                HelpTopic t = catalog.find(topic);
                if (t != null) {
                    stack.add(t.getName());
                } else {
                    Toast.makeText(this, getString(R.string.msg_help_not_found, topic), Toast.LENGTH_SHORT).show();
                }
            }
        }
        showCurrent();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putStringArrayList(STATE_STACK, new ArrayList<>(stack));
        outState.putString(STATE_QUERY, etSearch.getText().toString());
        outState.putString(STATE_CATEGORY, category != null ? category.key : null);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean ctrl = event.isCtrlPressed() || event.isMetaPressed();
            if (ctrl && event.getKeyCode() == KeyEvent.KEYCODE_F) {
                etSearch.requestFocus();
                etSearch.selectAll();
                return true;
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE) {
                getOnBackPressedDispatcher().onBackPressed();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    // =====================================================================
    // Index
    // =====================================================================

    private void buildCategoryChips() {
        groupCategories.removeAllViews();
        addCategoryChip(null, getString(R.string.help_filter_all));
        for (HelpCategory c : HelpCategory.values()) {
            addCategoryChip(c, HelpLauncher.categoryLabel(this, c));
        }
    }

    private void addCategoryChip(HelpCategory c, String label) {
        Chip chip = (Chip) LayoutInflater.from(this)
                .inflate(R.layout.item_help_category_chip, groupCategories, false);
        chip.setText(label);
        chip.setId(View.generateViewId());
        chip.setChecked(c == category);
        chip.setOnClickListener(v -> selectCategory(c));
        groupCategories.addView(chip);
    }

    private void selectCategory(HelpCategory c) {
        category = c;
        for (int i = 0; i < groupCategories.getChildCount(); i++) {
            Chip chip = (Chip) groupCategories.getChildAt(i);
            HelpCategory chipCategory = i == 0 ? null : HelpCategory.values()[i - 1];
            chip.setChecked(chipCategory == c);
        }
        refreshIndex();
        rvTopics.scrollToPosition(0);
        if (!twoPane && !stack.isEmpty()) {
            stack.clear();
            showCurrent();
        }
    }

    /** Rebuilds the list for the current query and category filter. */
    private void refreshIndex() {
        String query = etSearch.getText().toString().trim();
        List<Object> rows = new ArrayList<>();
        if (!query.isEmpty()) {
            for (HelpTopic t : catalog.search(query)) {
                if (category == null || t.getCategory() == category) rows.add(t);
            }
        } else {
            for (Map.Entry<HelpCategory, List<HelpTopic>> e : catalog.index().entrySet()) {
                if (category != null && e.getKey() != category) continue;
                rows.add(e.getKey());
                rows.addAll(e.getValue());
            }
        }
        adapter.setRows(rows);
        boolean empty = rows.isEmpty();
        tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) tvEmpty.setText(getString(R.string.help_no_results, query));
    }

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_TOPIC = 1;

    private class TopicAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private List<Object> rows = new ArrayList<>();

        void setRows(List<Object> rows) {
            this.rows = rows;
            notifyDataSetChanged();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position) instanceof HelpCategory ? TYPE_HEADER : TYPE_TOPIC;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            View v = inflater.inflate(viewType == TYPE_HEADER
                    ? R.layout.item_help_header : R.layout.item_help_topic, parent, false);
            if (viewType == TYPE_TOPIC) InputUtils.applyHandPointer(v);
            return new RecyclerView.ViewHolder(v) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object row = rows.get(position);
            if (row instanceof HelpCategory) {
                ((TextView) holder.itemView).setText(HelpLauncher.categoryLabel(HelpActivity.this, (HelpCategory) row));
                return;
            }
            HelpTopic t = (HelpTopic) row;
            ((TextView) holder.itemView.findViewById(R.id.tvHelpTopicName)).setText(t.getName());
            ((TextView) holder.itemView.findViewById(R.id.tvHelpTopicTitle)).setText(t.getTitle());
            boolean selected = twoPane && t.getName().equals(stack.peekLast());
            holder.itemView.setActivated(selected);
            holder.itemView.setOnClickListener(v -> openTopic(t.getName(), true));
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }

    // =====================================================================
    // Pages
    // =====================================================================

    /** Opens a page; {@code fromIndex} starts a new trail on a tablet instead of extending one. */
    private void openTopic(String name, boolean fromIndex) {
        HelpTopic t = catalog.find(name);
        if (t == null) return;
        if (fromIndex && twoPane) stack.clear();
        if (!t.getName().equals(stack.peekLast())) stack.addLast(t.getName());
        showCurrent();
    }

    private void showCurrent() {
        String current = stack.peekLast();
        HelpTopic topic = current != null ? catalog.find(current) : null;
        if (!twoPane) {
            paneIndex.setVisibility(topic == null ? View.VISIBLE : View.GONE);
            scrollPage.setVisibility(topic == null ? View.GONE : View.VISIBLE);
        } else {
            placeholder.setVisibility(topic == null ? View.VISIBLE : View.GONE);
            scrollPage.setVisibility(topic == null ? View.INVISIBLE : View.VISIBLE);
            adapter.notifyDataSetChanged();
        }
        tvTitle.setText(topic == null || twoPane ? getString(R.string.help_title) : topic.getName());
        if (topic != null) {
            renderPage(topic);
            scrollPage.scrollTo(0, 0);
        }
    }

    private void renderPage(HelpTopic topic) {
        containerPage.removeAllViews();
        int s2 = getResources().getDimensionPixelSize(R.dimen.space_2);
        int s4 = getResources().getDimensionPixelSize(R.dimen.space_4);

        // Name and title
        TextView name = text(topic.getName(), R.dimen.text_screen_title, ATTR_PRIMARY);
        name.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        name.setPadding(0, s4, 0, 0);
        name.setTextIsSelectable(true);
        containerPage.addView(name);
        TextView title = text(topic.getTitle(), R.dimen.text_section, ATTR_ON_SURFACE);
        title.setPadding(0, s2 / 2, 0, s2);
        containerPage.addView(title);

        Chip categoryChip = new Chip(this);
        categoryChip.setText(HelpLauncher.categoryLabel(this, topic.getCategory()));
        categoryChip.setEnsureMinTouchTargetSize(false);
        categoryChip.setOnClickListener(v -> {
            etSearch.setText("");
            selectCategory(topic.getCategory());
        });
        containerPage.addView(categoryChip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Syntax
        addSection(R.string.help_section_syntax);
        TextView syntax = new TextView(this);
        syntax.setText(HelpLauncher.highlight(this, topic.getSyntax()));
        syntax.setTypeface(android.graphics.Typeface.MONOSPACE);
        syntax.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.text_mono));
        syntax.setTextIsSelectable(true);
        int s3 = getResources().getDimensionPixelSize(R.dimen.space_3);
        syntax.setPadding(s3, s3, s3, s3);
        android.widget.HorizontalScrollView syntaxScroll = new android.widget.HorizontalScrollView(this);
        syntaxScroll.setBackgroundResource(R.drawable.bg_command_field);
        syntaxScroll.addView(syntax);
        containerPage.addView(syntaxScroll);

        // Description
        addSection(R.string.help_section_description);
        TextView description = text(topic.getDescription(), R.dimen.text_body, ATTR_ON_SURFACE);
        description.setLineSpacing(0, 1.15f);
        description.setTextIsSelectable(true);
        containerPage.addView(description);

        // Options
        if (!topic.getOptions().isEmpty()) {
            addSection(R.string.help_section_options);
            for (HelpTopic.Option o : topic.getOptions()) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, s2 / 2, 0, s2 / 2);
                if (!o.term.isEmpty()) {
                    TextView term = text(o.term, R.dimen.text_control, ATTR_TERTIARY);
                    term.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
                    row.addView(term);
                }
                TextView explanation = text(o.text, R.dimen.text_control, ATTR_ON_SURFACE_VARIANT);
                explanation.setPadding(o.term.isEmpty() ? 0 : s4, 0, 0, 0);
                row.addView(explanation);
                containerPage.addView(row);
            }
        }

        // Examples
        List<HelpTopic.ExampleBlock> examples = topic.getExamples();
        if (!examples.isEmpty()) {
            LinearLayout header = new LinearLayout(this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView label = sectionLabel(R.string.help_section_examples);
            header.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (examples.size() > 1 && !forScript()) {
                MaterialButton runAll = new MaterialButton(this, null,
                        com.google.android.material.R.attr.borderlessButtonStyle);
                runAll.setText(R.string.help_action_run_all);
                runAll.setIconResource(R.drawable.ic_play_arrow_24);
                runAll.setOnClickListener(v -> {
                    ExampleRunPlanner.Plan plan = ExampleRunPlanner.planAll(topic,
                            HelpLauncher.currentVariables());
                    HelpLauncher.runInConsole(this, plan.toScript());
                });
                InputUtils.applyHandPointer(runAll);
                header.addView(runAll);
            }
            containerPage.addView(header);

            Set<String> current = HelpLauncher.currentVariables();
            LayoutInflater inflater = LayoutInflater.from(this);
            for (int i = 0; i < examples.size(); i++) {
                containerPage.addView(buildExampleCard(inflater, topic, i, current));
            }
        }

        // See also
        List<HelpTopic> related = catalog.related(topic, 8);
        if (!related.isEmpty()) {
            addSection(R.string.help_section_see_also);
            ChipGroup group = new ChipGroup(this);
            for (HelpTopic r : related) {
                Chip chip = new Chip(this);
                chip.setText(r.getName());
                chip.setTypeface(android.graphics.Typeface.MONOSPACE);
                chip.setEnsureMinTouchTargetSize(false);
                chip.setTooltipText(r.getTitle());
                chip.setContentDescription(r.getName() + ", " + r.getTitle());
                chip.setOnClickListener(v -> openTopic(r.getName(), false));
                InputUtils.applyHandPointer(chip);
                group.addView(chip);
            }
            containerPage.addView(group);
        }
    }

    private View buildExampleCard(LayoutInflater inflater, HelpTopic topic, int index, Set<String> current) {
        HelpTopic.ExampleBlock block = topic.getExamples().get(index);
        View card = inflater.inflate(R.layout.item_help_example, containerPage, false);
        TextView code = card.findViewById(R.id.tvHelpExampleCode);
        TextView note = card.findViewById(R.id.tvHelpExampleNote);
        MaterialButton run = card.findViewById(R.id.btnHelpExampleRun);
        MaterialButton insert = card.findViewById(R.id.btnHelpExampleInsert);
        MaterialButton copy = card.findViewById(R.id.btnHelpExampleCopy);

        code.setText(HelpLauncher.highlight(this, block.text));

        if (forScript()) {
            // From the do-file editor: the example goes into the script. Reaching the
            // console from here would close the editor, and its unsaved text with it.
            run.setVisibility(View.GONE);
            insert.setText(R.string.help_action_insert_script);
            insert.setOnClickListener(v -> {
                setResult(RESULT_OK, new android.content.Intent()
                        .putExtra(HelpLauncher.EXTRA_INSERT_COMMAND, block.text));
                finish();
            });
            copy.setOnClickListener(v -> {
                HelpLauncher.copy(this, block.text);
                Toast.makeText(this, R.string.help_copied, Toast.LENGTH_SHORT).show();
            });
            InputUtils.applyHandPointer(insert, copy);
            return card;
        }

        ExampleRunPlanner.Plan plan = ExampleRunPlanner.plan(topic, index, current);
        List<String> notes = new ArrayList<>();
        if (plan.illustrative) notes.add(getString(R.string.help_plan_illustrative));
        if (plan.dataset != null) {
            notes.add(current.isEmpty()
                    ? getString(R.string.help_plan_loads, plan.dataset.loadCommand())
                    : getString(R.string.help_plan_replaces, plan.dataset.sysuseName));
        }
        if (!plan.setup.isEmpty()) notes.add(getString(R.string.help_plan_setup));
        if (!notes.isEmpty()) {
            note.setVisibility(View.VISIBLE);
            note.setText(android.text.TextUtils.join(" · ", notes));
        }

        run.setOnClickListener(v -> {
            // Planned again at the moment of the tap: the console's data may have changed.
            ExampleRunPlanner.Plan fresh = ExampleRunPlanner.plan(topic, index,
                    HelpLauncher.currentVariables());
            HelpLauncher.runInConsole(this, fresh.toScript());
        });
        // A loop or a program does not fit the one-line command box.
        insert.setVisibility(block.isMultiLine() ? View.GONE : View.VISIBLE);
        insert.setOnClickListener(v -> HelpLauncher.insertInConsole(this, block.text));
        copy.setOnClickListener(v -> {
            HelpLauncher.copy(this, block.text);
            Toast.makeText(this, R.string.help_copied, Toast.LENGTH_SHORT).show();
        });
        InputUtils.applyHandPointer(run, insert, copy);
        return card;
    }

    /** Opened from the do-file editor, to hand an example back rather than run it. */
    private boolean forScript() {
        return getIntent().getBooleanExtra(HelpLauncher.EXTRA_FOR_SCRIPT, false);
    }

    private void addSection(int labelRes) {
        containerPage.addView(sectionLabel(labelRes));
    }

    private TextView sectionLabel(int labelRes) {
        TextView tv = new TextView(this);
        tv.setText(labelRes);
        tv.setTextAppearance(R.style.TextAppearance_StatisticStudio_ColumnHeader);
        tv.setTextColor(resolveColor(com.google.android.material.R.attr.colorTertiary));
        tv.setAccessibilityHeading(true);
        int s4 = getResources().getDimensionPixelSize(R.dimen.space_4);
        int s2 = getResources().getDimensionPixelSize(R.dimen.space_2);
        tv.setPadding(0, s4 + s2, 0, s2);
        return tv;
    }

    private static final int ATTR_PRIMARY = androidx.appcompat.R.attr.colorPrimary;
    private static final int ATTR_ON_SURFACE = com.google.android.material.R.attr.colorOnSurface;
    private static final int ATTR_TERTIARY = com.google.android.material.R.attr.colorTertiary;
    private static final int ATTR_ON_SURFACE_VARIANT = com.google.android.material.R.attr.colorOnSurfaceVariant;

    private TextView text(String value, int sizeRes, int colorAttr) {
        TextView tv = new TextView(this);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(sizeRes));
        tv.setTextColor(resolveColor(colorAttr));
        return tv;
    }

    private int resolveColor(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
