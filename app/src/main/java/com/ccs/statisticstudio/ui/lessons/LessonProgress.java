package com.ccs.statisticstudio.ui.lessons;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Set;

/** Remembers which lessons are done and which one is under way. */
public final class LessonProgress {

    private static final String PREFS = "statistic_studio_lessons";
    private static final String KEY_DONE = "done";
    private static final String KEY_CURRENT = "current";

    private LessonProgress() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isDone(Context context, Lesson lesson) {
        return prefs(context).getStringSet(KEY_DONE, new HashSet<>()).contains(lesson.name());
    }

    /** Marks the lesson as answered; it is no longer under way. */
    public static void finish(Context context, Lesson lesson) {
        Set<String> done = new HashSet<>(prefs(context).getStringSet(KEY_DONE, new HashSet<>()));
        done.add(lesson.name());
        prefs(context).edit().putStringSet(KEY_DONE, done).remove(KEY_CURRENT).apply();
    }

    public static void setCurrent(Context context, @Nullable Lesson lesson) {
        prefs(context).edit().putString(KEY_CURRENT, lesson == null ? null : lesson.name()).apply();
    }

    /** The lesson the person has begun and not answered yet, or null. */
    @Nullable
    public static Lesson current(Context context) {
        String name = prefs(context).getString(KEY_CURRENT, null);
        for (Lesson l : Lesson.values()) if (l.name().equals(name)) return l;
        return null;
    }
}
