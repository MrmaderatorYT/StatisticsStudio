package com.ccs.statisticstudio.theme;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatDelegate;

import com.ccs.statisticstudio.R;

import java.util.ArrayList;
import java.util.List;

public class ThemeManager {
    private static final String PREF_NAME = "statistic_studio_theme";
    private static final String KEY_THEME = "current_theme";

    public enum AppTheme {
        DARK("dark", "Темна M3 Studio", "Сучасна темна тема Material You (#111318)", "#111318", "#A8C7FA", "#6DD58C"),
        LIGHT("light", "Світла M3", "Чистий світлий денний інтерфейс (#FFFFFF)", "#FFFFFF", "#0B57D0", "#146C2E"),
        AMOLED("amoled", "Super AMOLED Black", "Глибокий чорний #000000 для OLED дисплеїв", "#000000", "#7FCFFF", "#6DD58C"),
        CLASSIC("classic", "Класична десктопна", "Десктопний стиль з синьо-сірою палітрою", "#F1F5F9", "#1B365D", "#000080"),
        SYSTEM("system", "Системна тема", "Слідувати за налаштуваннями пристрою", "#1D2024", "#A8C7FA", "#7FCFFF");

        private final String code;
        private final String title;
        private final String description;
        private final String previewBg;
        private final String previewPrimary;
        private final String previewAccent;

        AppTheme(String code, String title, String description, String previewBg, String previewPrimary, String previewAccent) {
            this.code = code;
            this.title = title;
            this.description = description;
            this.previewBg = previewBg;
            this.previewPrimary = previewPrimary;
            this.previewAccent = previewAccent;
        }

        public String getCode() {
            return code;
        }

        public String getTitle() {
            return title;
        }

        public String getDescription() {
            return description;
        }

        public String getPreviewBg() {
            return previewBg;
        }

        public String getPreviewPrimary() {
            return previewPrimary;
        }

        public String getPreviewAccent() {
            return previewAccent;
        }

        public static AppTheme fromCode(String code) {
            if (code == null) return DARK;
            String lower = code.trim().toLowerCase();
            for (AppTheme t : values()) {
                if (t.code.equalsIgnoreCase(lower)) return t;
            }
            if (lower.contains("dark") || lower.contains("night")) return DARK;
            if (lower.contains("light") || lower.contains("day")) return LIGHT;
            if (lower.contains("oled") || lower.contains("amoled") || lower.contains("black")) return AMOLED;
            if (lower.contains("classic") || lower.contains("desktop") || lower.contains("blue")) return CLASSIC;
            if (lower.contains("sys") || lower.contains("auto")) return SYSTEM;
            return DARK;
        }
    }

    public interface OnThemeChangeListener {
        void onThemeChanged(AppTheme newTheme);
    }

    private static final List<OnThemeChangeListener> listeners = new ArrayList<>();
    private static AppTheme cachedTheme = null;

    public static synchronized void init(Context context) {
        if (cachedTheme == null) {
            SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            String saved = prefs.getString(KEY_THEME, AppTheme.DARK.getCode());
            cachedTheme = AppTheme.fromCode(saved);
            applyNightMode(cachedTheme);
        }
    }

    public static AppTheme getTheme(Context context) {
        if (cachedTheme == null) {
            init(context);
        }
        return cachedTheme;
    }

    public static void setTheme(Context context, AppTheme theme) {
        if (theme == null) return;
        cachedTheme = theme;
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_THEME, theme.getCode()).apply();

        // The theme command runs off the main thread, and only that one may touch the screens.
        if (Looper.myLooper() == Looper.getMainLooper()) tellScreens(theme);
        else new Handler(Looper.getMainLooper()).post(() -> tellScreens(theme));
    }

    private static void tellScreens(AppTheme theme) {
        applyNightMode(theme);
        for (OnThemeChangeListener l : new ArrayList<>(listeners)) {
            try {
                l.onThemeChanged(theme);
            } catch (Exception ignored) {}
        }
    }

    public static void applyNightMode(AppTheme theme) {
        switch (theme) {
            case LIGHT:
            case CLASSIC:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
            case AMOLED:
            case DARK:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            case SYSTEM:
            default:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                break;
        }
    }

    public static void applyTheme(Activity activity) {
        AppTheme current = getTheme(activity);
        applyNightMode(current);
        switch (current) {
            case AMOLED:
                activity.setTheme(R.style.Theme_StatisticStudio_Amoled);
                break;
            case CLASSIC:
                activity.setTheme(R.style.Theme_StatisticStudio_Classic);
                break;
            case LIGHT:
                activity.setTheme(R.style.Theme_StatisticStudio_Light);
                break;
            case SYSTEM:
                activity.setTheme(R.style.Theme_StatisticStudio_System);
                break;
            case DARK:
            default:
                activity.setTheme(R.style.Theme_StatisticStudio_Dark);
                break;
        }
    }

    public static boolean isDarkMode(Context context) {
        AppTheme current = getTheme(context);
        if (current == AppTheme.DARK || current == AppTheme.AMOLED) return true;
        if (current == AppTheme.LIGHT || current == AppTheme.CLASSIC) return false;
        // System
        int nightModeFlags = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightModeFlags == Configuration.UI_MODE_NIGHT_YES;
    }

    public static int getTerminalTextColor(Context context) {
        AppTheme theme = getTheme(context);
        if (theme == AppTheme.LIGHT) return Color.parseColor("#1F1F1F");
        if (theme == AppTheme.CLASSIC) return Color.parseColor("#000000");
        if (theme == AppTheme.AMOLED) return Color.parseColor("#F5F5F5");
        if (theme == AppTheme.DARK) return Color.parseColor("#E2E2E9");
        return isDarkMode(context) ? Color.parseColor("#E2E2E9") : Color.parseColor("#1F1F1F");
    }

    public static int getTerminalCommandColor(Context context) {
        AppTheme theme = getTheme(context);
        if (theme == AppTheme.LIGHT) return Color.parseColor("#146C2E");
        if (theme == AppTheme.CLASSIC) return Color.parseColor("#000080"); // Classic navy
        if (theme == AppTheme.AMOLED) return Color.parseColor("#4ADE80");
        if (theme == AppTheme.DARK) return Color.parseColor("#6DD58C");
        return isDarkMode(context) ? Color.parseColor("#6DD58C") : Color.parseColor("#146C2E");
    }

    public static int getTerminalErrorColor(Context context) {
        AppTheme theme = getTheme(context);
        if (theme == AppTheme.LIGHT) return Color.parseColor("#BA1A1A");
        if (theme == AppTheme.CLASSIC) return Color.parseColor("#D00000");
        if (theme == AppTheme.AMOLED || theme == AppTheme.DARK) return Color.parseColor("#F2B8B5");
        return isDarkMode(context) ? Color.parseColor("#F2B8B5") : Color.parseColor("#BA1A1A");
    }

    public static int getTerminalBannerColor(Context context) {
        AppTheme theme = getTheme(context);
        if (theme == AppTheme.LIGHT) return Color.parseColor("#0B57D0");
        if (theme == AppTheme.CLASSIC) return Color.parseColor("#1B365D");
        if (theme == AppTheme.AMOLED) return Color.parseColor("#7FCFFF");
        if (theme == AppTheme.DARK) return Color.parseColor("#A8C7FA");
        return isDarkMode(context) ? Color.parseColor("#A8C7FA") : Color.parseColor("#0B57D0");
    }

    // Data Browser row and table styling
    public static int getTableRowEven(Context context) {
        AppTheme theme = getTheme(context);
        if (theme == AppTheme.AMOLED) return Color.parseColor("#000000");
        if (theme == AppTheme.DARK) return Color.parseColor("#0C0E13");
        if (theme == AppTheme.CLASSIC) return Color.parseColor("#FFFFFF");
        if (theme == AppTheme.LIGHT) return Color.parseColor("#FFFFFF");
        return isDarkMode(context) ? Color.parseColor("#0C0E13") : Color.parseColor("#FFFFFF");
    }

    public static int getTableRowOdd(Context context) {
        AppTheme theme = getTheme(context);
        if (theme == AppTheme.AMOLED) return Color.parseColor("#0A0A0A");
        if (theme == AppTheme.DARK) return Color.parseColor("#191C20");
        if (theme == AppTheme.CLASSIC) return Color.parseColor("#F1F5F9");
        if (theme == AppTheme.LIGHT) return Color.parseColor("#F4F6F9");
        return isDarkMode(context) ? Color.parseColor("#191C20") : Color.parseColor("#F4F6F9");
    }

    public static int getTableTextColor(Context context) {
        return getTerminalTextColor(context);
    }

    public static int getTableHeaderBg(Context context) {
        AppTheme theme = getTheme(context);
        if (theme == AppTheme.AMOLED) return Color.parseColor("#121212");
        if (theme == AppTheme.DARK) return Color.parseColor("#1D2024");
        if (theme == AppTheme.CLASSIC) return Color.parseColor("#E2E8F0");
        if (theme == AppTheme.LIGHT) return Color.parseColor("#E9EEF6");
        return isDarkMode(context) ? Color.parseColor("#1D2024") : Color.parseColor("#E9EEF6");
    }

    public static int getTableHeaderTextColor(Context context) {
        AppTheme theme = getTheme(context);
        if (theme == AppTheme.LIGHT) return Color.parseColor("#0B57D0");
        if (theme == AppTheme.CLASSIC) return Color.parseColor("#1B365D");
        if (theme == AppTheme.AMOLED) return Color.parseColor("#7FCFFF");
        if (theme == AppTheme.DARK) return Color.parseColor("#A8C7FA");
        return isDarkMode(context) ? Color.parseColor("#A8C7FA") : Color.parseColor("#0B57D0");
    }

    public static void addListener(OnThemeChangeListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static void removeListener(OnThemeChangeListener listener) {
        listeners.remove(listener);
    }
}
