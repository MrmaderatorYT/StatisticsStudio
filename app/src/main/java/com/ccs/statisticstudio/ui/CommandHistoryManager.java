package com.ccs.statisticstudio.ui;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

public class CommandHistoryManager {
    private static final String PREF_NAME = "command_history";
    private static final String LEGACY_PREF_NAME = "stata_history";
    private static final String KEY_HISTORY = "history_entries";
    private static final int MAX_HISTORY = 50;

    private final List<String> history = new ArrayList<>();
    private int currentIndex = -1;
    private final SharedPreferences prefs;

    public CommandHistoryManager(Context context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        // Migrate legacy history if needed
        SharedPreferences legacyPrefs = context.getSharedPreferences(LEGACY_PREF_NAME, Context.MODE_PRIVATE);
        if (legacyPrefs.contains(KEY_HISTORY) && !prefs.contains(KEY_HISTORY)) {
            prefs.edit().putString(KEY_HISTORY, legacyPrefs.getString(KEY_HISTORY, "")).apply();
            legacyPrefs.edit().clear().apply();
        }
        loadHistory();
    }

    private void loadHistory() {
        String saved = prefs.getString(KEY_HISTORY, "");
        if (!saved.isEmpty()) {
            String[] items = saved.split("\n");
            for (String it : items) {
                if (!it.trim().isEmpty()) {
                    history.add(it.trim());
                }
            }
        }
        currentIndex = history.size();
    }

    private void saveHistory() {
        StringBuilder sb = new StringBuilder();
        for (String s : history) {
            sb.append(s).append("\n");
        }
        prefs.edit().putString(KEY_HISTORY, sb.toString()).apply();
    }

    public void addCommand(String cmd) {
        if (cmd == null || cmd.trim().isEmpty()) return;
        cmd = cmd.trim();
        history.remove(cmd);
        history.add(cmd);
        if (history.size() > MAX_HISTORY) {
            history.remove(0);
        }
        currentIndex = history.size();
        saveHistory();
    }

    public String getPrevious() {
        if (history.isEmpty()) return null;
        if (currentIndex > 0) {
            currentIndex--;
        }
        return history.get(currentIndex);
    }

    public String getNext() {
        if (history.isEmpty()) return null;
        if (currentIndex < history.size() - 1) {
            currentIndex++;
            return history.get(currentIndex);
        } else {
            currentIndex = history.size();
            return "";
        }
    }

    public List<String> getHistoryList() {
        return new ArrayList<>(history);
    }
}
