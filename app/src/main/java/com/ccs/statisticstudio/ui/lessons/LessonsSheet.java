package com.ccs.statisticstudio.ui.lessons;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.ui.CommandBuilderSheet;
import com.ccs.statisticstudio.ui.InputUtils;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.radiobutton.MaterialRadioButton;

/**
 * Lessons with an answer to check. The work itself is done in the console: the sheet sets the
 * task, steps aside, and is opened again to answer.
 */
public class LessonsSheet extends BottomSheetDialogFragment {

    /** The screen that shows the way back to a lesson under way. */
    public interface Host extends CommandBuilderSheet.Host {
        void onLessonsClosed();
    }

    private static final String STATE_HINT = "hint";

    private Host host;
    private Lesson lesson;
    private boolean hintShown;
    private View list;
    private View page;
    private EditText number;
    private RadioGroup choices;
    private TextView feedback;
    private View check;
    private View next;

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof Host) host = (Host) context;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.setOnKeyListener((d, code, event) -> {
            boolean leave = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE;
            if (!leave || lesson == null) return false;
            if (event.getAction() == KeyEvent.ACTION_UP) showList();
            return true;
        });
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        return dialog;
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        super.onDismiss(dialog);
        if (host != null) host.onLessonsClosed();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_lessons, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        list = view.findViewById(R.id.pageLessonList);
        page = view.findViewById(R.id.pageLesson);
        number = view.findViewById(R.id.etLessonAnswer);
        choices = view.findViewById(R.id.groupLessonChoices);
        feedback = view.findViewById(R.id.tvLessonFeedback);
        check = view.findViewById(R.id.btnLessonCheck);
        next = view.findViewById(R.id.btnLessonNext);
        View back = view.findViewById(R.id.btnLessonBack);
        View open = view.findViewById(R.id.btnLessonOpen);
        View hint = view.findViewById(R.id.btnLessonHint);
        View insert = view.findViewById(R.id.btnLessonInsert);

        back.setOnClickListener(v -> showList());
        open.setOnClickListener(v -> {
            // Without data of its own the lesson starts with its command.
            if (host != null) host.onBuilderRun(lesson.dataset == null ? lesson.command
                    : "sysuse " + lesson.dataset + ", clear");
            dismiss();
        });
        hint.setOnClickListener(v -> {
            hintShown = true;
            showHint();
        });
        insert.setOnClickListener(v -> {
            if (host == null) return;
            if (lesson.command.contains("\n")) host.onBuilderRun(lesson.command);
            else host.onBuilderInsert(lesson.command);
            dismiss();
        });
        check.setOnClickListener(v -> check());
        next.setOnClickListener(v -> {
            Lesson following = lesson.next();
            if (following == null) showList();
            else show(following);
        });
        InputUtils.applyHandPointer(back, open, hint, insert, check, next);

        Lesson current = LessonProgress.current(requireContext());
        if (current == null) {
            showList();
        } else {
            show(current);
            if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_HINT)) {
                hintShown = true;
                showHint();
            }
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean(STATE_HINT, hintShown);
    }

    /** The number pad has nothing to type into once the answer is given or the page is left. */
    private void hideKeyboard() {
        number.clearFocus();
        android.view.inputmethod.InputMethodManager keyboard =
                requireContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(number.getWindowToken(), 0);
    }

    private void showList() {
        lesson = null;
        hideKeyboard();
        LessonProgress.setCurrent(requireContext(), null);
        LinearLayout cards = requireView().findViewById(R.id.listLessons);
        cards.removeAllViews();
        int done = 0;
        for (Lesson l : Lesson.values()) {
            MaterialCardView card = (MaterialCardView) getLayoutInflater().inflate(R.layout.item_advisor_card, cards, false);
            boolean finished = LessonProgress.isDone(requireContext(), l);
            if (finished) done++;
            TextView badge = card.findViewById(R.id.tvAdvisorBadge);
            badge.setText(R.string.lessons_done_badge);
            badge.setVisibility(finished ? View.VISIBLE : View.GONE);
            ((TextView) card.findViewById(R.id.tvAdvisorName)).setText(
                    getString(R.string.lessons_numbered, l.ordinal() + 1, getString(l.title)));
            ((TextView) card.findViewById(R.id.tvAdvisorAbout)).setText(l.task);
            ((TextView) card.findViewById(R.id.tvAdvisorAbout)).setMaxLines(2);
            ((TextView) card.findViewById(R.id.tvAdvisorAbout)).setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.setOnClickListener(v -> show(l));
            InputUtils.applyHandPointer(card);
            cards.addView(card);
        }
        ((TextView) requireView().findViewById(R.id.tvLessonsProgress)).setText(
                getString(R.string.lessons_progress, done, Lesson.values().length));
        page.setVisibility(View.GONE);
        list.setVisibility(View.VISIBLE);
    }

    private void show(Lesson l) {
        lesson = l;
        hintShown = false;
        hideKeyboard();
        LessonProgress.setCurrent(requireContext(), l);
        View view = requireView();
        ((TextView) view.findViewById(R.id.tvLessonTitle)).setText(l.title);
        ((TextView) view.findViewById(R.id.tvLessonTask)).setText(l.task);
        TextView open = view.findViewById(R.id.btnLessonOpen);
        open.setText(l.dataset == null ? R.string.lessons_start : R.string.lessons_open_data);
        DataFrame df = host == null ? null : host.getBuilderDataFrame();
        boolean replaces = l.dataset != null && df != null && df.getRowCount() > 0
                && !l.dataset.equals(df.getProperties().getName());
        view.findViewById(R.id.tvLessonReplaces).setVisibility(replaces ? View.VISIBLE : View.GONE);

        boolean typed = l.choices.length == 0;
        view.findViewById(R.id.boxLessonAnswer).setVisibility(typed ? View.VISIBLE : View.GONE);
        number.setText("");
        choices.setVisibility(typed ? View.GONE : View.VISIBLE);
        choices.removeAllViews();
        for (int i = 0; i < l.choices.length; i++) {
            MaterialRadioButton button = new MaterialRadioButton(requireContext());
            button.setId(i + 1);
            button.setText(l.choices[i]);
            button.setMinHeight(getResources().getDimensionPixelSize(R.dimen.touch_target));
            InputUtils.applyHandPointer(button);
            choices.addView(button, new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        feedback.setVisibility(View.GONE);
        check.setVisibility(View.VISIBLE);
        next.setVisibility(View.GONE);
        list.setVisibility(View.GONE);
        page.setVisibility(View.VISIBLE);
        view.findViewById(R.id.scrollLesson).scrollTo(0, 0);
        showHint();
    }

    private void showHint() {
        View view = requireView();
        view.findViewById(R.id.btnLessonHint).setVisibility(hintShown ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.groupLessonHint).setVisibility(hintShown ? View.VISIBLE : View.GONE);
        ((TextView) view.findViewById(R.id.tvLessonHint)).setText(lesson.hint);
        StringBuilder sb = new StringBuilder();
        for (String line : lesson.command.split("\n")) {
            sb.append(sb.length() > 0 ? "\n" : "").append(getString(R.string.gallery_prompt, line));
        }
        ((TextView) view.findViewById(R.id.tvLessonCommand)).setText(sb);
        ((TextView) view.findViewById(R.id.btnLessonInsert)).setText(
                lesson.command.contains("\n") ? R.string.advisor_run : R.string.builder_insert);
    }

    private void check() {
        boolean typed = lesson.choices.length == 0;
        int picked = choices.getCheckedRadioButtonId() - 1;
        String text = number.getText().toString();
        if (typed ? Double.isNaN(Lesson.parse(text)) : picked < 0) {
            say(getString(typed ? R.string.lessons_type_number : R.string.lessons_choose), false);
            return;
        }
        boolean right = typed ? lesson.isRight(text) : lesson.isRight(picked);
        if (!right) {
            say(getString(R.string.lessons_wrong), false);
            return;
        }
        LessonProgress.finish(requireContext(), lesson);
        hideKeyboard();
        say(getString(R.string.lessons_right, getString(lesson.why)), true);
        check.setVisibility(View.GONE);
        next.setVisibility(View.VISIBLE);
        ((TextView) next).setText(lesson.next() == null ? R.string.lessons_all : R.string.lessons_next);
    }

    private void say(String text, boolean good) {
        feedback.setText(text);
        feedback.setTextColor(MaterialColors.getColor(feedback, good ? com.google.android.material.R.attr.colorOnSurface
                : androidx.appcompat.R.attr.colorError));
        feedback.setVisibility(View.VISIBLE);
        feedback.post(() -> {
            View view = getView();
            if (view != null) ((androidx.core.widget.NestedScrollView) view.findViewById(R.id.scrollLesson))
                    .smoothScrollTo(0, feedback.getBottom());
        });
    }
}
