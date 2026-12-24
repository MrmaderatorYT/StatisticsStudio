package com.ccs.statisticstudio.ui.assistant;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.ui.CommandBuilderSheet;
import com.ccs.statisticstudio.ui.InputUtils;
import com.ccs.statisticstudio.ui.gallery.GraphGallery;
import com.ccs.statisticstudio.ui.gallery.SlotPicker;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Asks what the person wants to know and proposes a test for it.
 *
 * <p>The reasons are shown before the button is pressed, and the test that was not proposed
 * stays one tap away: the sheet advises, the person decides.
 */
public class TestAdvisorSheet extends BottomSheetDialogFragment {

    private static final String STATE_QUESTION = "question";
    private static final String STATE_SLOT = "slot";
    private static final String STATE_NUMBERS = "numbers";
    private static final String STATE_OPTION = "option";

    private CommandBuilderSheet.Host host;
    private TestAdvisor.Question question;
    private List<List<String>> chosen = new ArrayList<>();
    private final ArrayList<String> numbers = new ArrayList<>();
    /** Title of the test picked by hand, or 0 to follow the advice. */
    private int picked;
    private TestAdvisor.Option option;
    private GraphGallery.Variables variables;
    private SlotPicker picker;

    private View questions;
    private View details;
    private LinearLayout slotList;
    private LinearLayout numberList;
    private LinearLayout checkList;
    private LinearLayout optionList;
    private TextView missing;
    private TextView preview;
    private MaterialCheckBox explain;
    private MaterialCheckBox draw;
    private View insert;
    private View run;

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
        // Back leaves the variables for the questions first, and only then the sheet.
        dialog.setOnKeyListener((d, code, event) -> {
            boolean leave = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE;
            if (!leave || question == null) return false;
            if (event.getAction() == KeyEvent.ACTION_UP) showQuestions();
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
        return inflater.inflate(R.layout.sheet_test_advisor, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        questions = view.findViewById(R.id.pageAdvisorQuestions);
        details = view.findViewById(R.id.pageAdvisorDetails);
        slotList = view.findViewById(R.id.listAdvisorSlots);
        numberList = view.findViewById(R.id.listAdvisorNumbers);
        checkList = view.findViewById(R.id.listAdvisorChecks);
        optionList = view.findViewById(R.id.listAdvisorOptions);
        missing = view.findViewById(R.id.tvAdvisorMissing);
        preview = view.findViewById(R.id.tvAdvisorPreview);
        explain = view.findViewById(R.id.cbAdvisorExplain);
        draw = view.findViewById(R.id.cbAdvisorDraw);
        insert = view.findViewById(R.id.btnAdvisorInsert);
        run = view.findViewById(R.id.btnAdvisorRun);

        variables = GraphGallery.Variables.of(data());
        picker = new SlotPicker(requireContext(), variables, this::refresh);
        LinearLayout list = view.findViewById(R.id.listAdvisorQuestions);
        for (TestAdvisor.Question q : TestAdvisor.Question.values()) {
            MaterialCardView card = card(list, q.title, q.description);
            card.setOnClickListener(v -> {
                List<String> initial = new ArrayList<>();
                for (TestAdvisor.Number n : q.numbers) initial.add(n.initial);
                picked = 0;
                show(q, TestAdvisor.suggest(q, data()), initial);
            });
        }

        View back = view.findViewById(R.id.btnAdvisorBack);
        back.setOnClickListener(v -> showQuestions());
        insert.setOnClickListener(v -> finish(false));
        run.setOnClickListener(v -> finish(true));
        explain.setOnClickListener(v -> showCommand());
        draw.setOnClickListener(v -> showCommand());
        InputUtils.applyHandPointer(back, insert, run, explain, draw);

        String open = savedInstanceState == null ? null : savedInstanceState.getString(STATE_QUESTION);
        if (open != null) {
            TestAdvisor.Question q = TestAdvisor.Question.valueOf(open);
            List<List<String>> saved = new ArrayList<>();
            for (int i = 0; i < q.slots.size(); i++) {
                List<String> names = savedInstanceState.getStringArrayList(STATE_SLOT + i);
                saved.add(names == null ? new ArrayList<>() : names);
            }
            picked = savedInstanceState.getInt(STATE_OPTION);
            show(q, saved, savedInstanceState.getStringArrayList(STATE_NUMBERS));
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        if (question == null) return;
        out.putString(STATE_QUESTION, question.name());
        out.putInt(STATE_OPTION, picked);
        out.putStringArrayList(STATE_NUMBERS, new ArrayList<>(numbers));
        for (int i = 0; i < chosen.size(); i++) {
            out.putStringArrayList(STATE_SLOT + i, new ArrayList<>(chosen.get(i)));
        }
    }

    private DataFrame data() {
        return host == null ? null : host.getBuilderDataFrame();
    }

    private MaterialCardView card(LinearLayout parent, int title, int about) {
        MaterialCardView card = (MaterialCardView) getLayoutInflater().inflate(R.layout.item_advisor_card, parent, false);
        ((TextView) card.findViewById(R.id.tvAdvisorName)).setText(title);
        ((TextView) card.findViewById(R.id.tvAdvisorAbout)).setText(about);
        InputUtils.applyHandPointer(card);
        parent.addView(card);
        return card;
    }

    private void hideKeyboard() {
        InputMethodManager keyboard = requireContext().getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(details.getWindowToken(), 0);
    }

    private void showQuestions() {
        question = null;
        hideKeyboard();
        details.setVisibility(View.GONE);
        questions.setVisibility(View.VISIBLE);
    }

    private void show(TestAdvisor.Question q, List<List<String>> names, List<String> typed) {
        question = q;
        chosen = names;
        numbers.clear();
        numbers.addAll(typed);
        View view = requireView();
        ((TextView) view.findViewById(R.id.tvAdvisorQuestion)).setText(q.title);
        ((TextView) view.findViewById(R.id.tvAdvisorDescription)).setText(q.description);
        numberList.removeAllViews();
        for (int i = 0; i < q.numbers.size(); i++) addNumber(i);
        questions.setVisibility(View.GONE);
        details.setVisibility(View.VISIBLE);
        view.findViewById(R.id.scrollAdvisorDetails).scrollTo(0, 0);
        refresh();
    }

    private void addNumber(int at) {
        TextInputLayout box = (TextInputLayout) getLayoutInflater()
                .inflate(R.layout.item_advisor_number, numberList, false);
        box.setHint(getString(question.numbers.get(at).label));
        EditText field = box.findViewById(R.id.etAdvisorNumber);
        field.setText(numbers.get(at));
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                numbers.set(at, s.toString());
                advise();
            }
        });
        numberList.addView(box);
    }

    /** Shows the variables, then the advice for them. */
    private void refresh() {
        slotList.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < question.slots.size(); i++) {
            GraphGallery.Slot slot = question.slots.get(i);
            TextView label = new TextView(requireContext());
            label.setText(slot.label);
            label.setTextAppearance(R.style.TextAppearance_StatisticStudio_Caption);
            label.setPadding(0, (int) (12 * density), 0, 0);
            slotList.addView(label);
            slotList.addView(picker.chips(slot, chosen.get(i), chosen));
        }
        advise();
    }

    private void advise() {
        DataFrame df = data();
        boolean noData = question.needsData() && (df == null || df.getRowCount() == 0);
        TestAdvisor.Advice advice = noData ? null : TestAdvisor.advise(question, df, chosen, numbers);
        missing.setVisibility(advice == null ? View.VISIBLE : View.GONE);
        boolean noneFits = false;
        for (GraphGallery.Slot slot : question.slots) noneFits |= variables.matching(slot).size() < slot.min;
        missing.setText(noData ? R.string.gallery_no_data : noneFits ? R.string.gallery_none_fits
                : R.string.advisor_choose);
        requireView().findViewById(R.id.groupAdvisorAdvice).setVisibility(advice == null ? View.GONE : View.VISIBLE);

        checkList.removeAllViews();
        optionList.removeAllViews();
        option = null;
        if (advice != null) {
            for (TestAdvisor.Check c : advice.checks) addCheck(c);
            for (TestAdvisor.Option o : advice.options) if (o.title == picked) option = o;
            if (option == null && !advice.options.isEmpty()) option = advice.options.get(0);
            for (TestAdvisor.Option o : advice.options) addOption(o, o == advice.options.get(0) && advice.options.size() > 1);
        }
        requireView().findViewById(R.id.groupAdvisorOptions).setVisibility(option == null ? View.GONE : View.VISIBLE);
        insert.setEnabled(option != null);
        run.setEnabled(option != null);
        showCommand();
    }

    private void addCheck(TestAdvisor.Check check) {
        View row = getLayoutInflater().inflate(R.layout.item_advisor_check, checkList, false);
        TextView mark = row.findViewById(R.id.tvAdvisorMark);
        TextView text = row.findViewById(R.id.tvAdvisorCheck);
        String said = check.args.length == 0 ? getString(check.text) : getString(check.text, check.args);
        text.setText(said);
        int color;
        switch (check.level) {
            case GOOD:
                mark.setText(R.string.advisor_mark_good);
                color = androidx.appcompat.R.attr.colorPrimary;
                break;
            case NOTE:
                mark.setText(R.string.advisor_mark_note);
                text.setContentDescription(getString(R.string.advisor_say_note, said));
                color = com.google.android.material.R.attr.colorTertiary;
                break;
            case ASK:
                mark.setText(R.string.advisor_mark_ask);
                text.setContentDescription(getString(R.string.advisor_say_ask, said));
                color = com.google.android.material.R.attr.colorOnSurfaceVariant;
                break;
            default:
                mark.setText(R.string.advisor_mark_bad);
                text.setContentDescription(getString(R.string.advisor_say_bad, said));
                color = androidx.appcompat.R.attr.colorError;
        }
        mark.setTextColor(MaterialColors.getColor(mark, color));
        checkList.addView(row);
    }

    private void addOption(TestAdvisor.Option o, boolean recommended) {
        MaterialCardView card = card(optionList, o.title, o.reason);
        card.findViewById(R.id.tvAdvisorBadge).setVisibility(recommended ? View.VISIBLE : View.GONE);
        card.setCheckable(true);
        card.setChecked(o == option);
        card.setStrokeColor(MaterialColors.getColor(card, o == option ? androidx.appcompat.R.attr.colorPrimary
                : com.google.android.material.R.attr.colorOutlineVariant));
        card.setStrokeWidth((int) ((o == option ? 2 : 1) * getResources().getDisplayMetrics().density));
        card.setOnClickListener(v -> {
            picked = o.title;
            advise();
        });
    }

    private void showCommand() {
        if (option == null) return;
        draw.setVisibility(option.canDraw() ? View.VISIBLE : View.GONE);
        StringBuilder sb = new StringBuilder();
        for (String line : script().split("\n")) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(getString(R.string.gallery_prompt, line));
        }
        preview.setText(sb.toString());
    }

    private String script() {
        return option.script(explain.isChecked(), draw.isChecked());
    }

    /** The command line holds one command, so inserting takes the test alone. */
    private void finish(boolean runNow) {
        if (option == null || host == null) return;
        hideKeyboard();
        if (runNow) host.onBuilderRun(script());
        else host.onBuilderInsert(option.command);
        dismiss();
    }
}
