package com.ccs.statisticstudio.ui.autocomplete;

import android.content.Context;
import android.content.SharedPreferences;

/** The on/off switch for smart autocomplete and the remembered completion usage. */
public final class AutocompleteSettings {

    private static final String PREFS = "autocomplete";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_USAGE = "usage";

    private static UsageTracker sharedUsage;

    private AutocompleteSettings() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** The usage history shared by the console and the editor. */
    public static synchronized UsageTracker usage(Context context) {
        if (sharedUsage == null) {
            sharedUsage = UsageTracker.deserialize(prefs(context).getString(KEY_USAGE, ""));
        }
        return sharedUsage;
    }

    public static void saveUsage(Context context) {
        UsageTracker u = sharedUsage;
        if (u != null) prefs(context).edit().putString(KEY_USAGE, u.serialize()).apply();
    }
}
