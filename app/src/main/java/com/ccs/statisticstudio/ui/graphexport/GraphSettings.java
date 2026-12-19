package com.ccs.statisticstudio.ui.graphexport;

import android.content.Context;
import android.content.SharedPreferences;

import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.theme.ThemeManager;

/**
 * Persists the graph rendering settings and hands them to every chart.
 *
 * <p>The settings are one serialised {@link GraphStyle}, so adding a setting never needs
 * a preference migration. Charts ask for {@link #palette(Context)} whenever they bind a
 * graph; the export dialog starts from {@link #load(Context)}.
 */
public final class GraphSettings {

    private static final String PREFS = "statistic_studio_graphs";
    private static final String KEY_STYLE = "render_style";
    private static final String KEY_EXPORT_FORMAT = "export_format";
    private static final String KEY_EXPORT_WIDTH = "export_width";
    private static final String KEY_EXPORT_HEIGHT = "export_height";
    private static final String KEY_EXPORT_SCALE = "export_scale";
    private static final String KEY_EXPORT_DPI = "export_dpi";

    /** Bumped on every save, so views can tell their cached palette is stale. */
    private static int version;
    private static GraphStyle cached;

    private GraphSettings() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** A copy of the saved rendering settings. */
    public static synchronized GraphStyle load(Context context) {
        if (cached == null) {
            cached = GraphStyle.parse(prefs(context).getString(KEY_STYLE, null));
        }
        return cached.copy();
    }

    public static synchronized void save(Context context, GraphStyle style) {
        cached = style.copy();
        version++;
        prefs(context).edit().putString(KEY_STYLE, style.serialize()).apply();
    }

    public static synchronized void reset(Context context) {
        save(context, new GraphStyle());
    }

    public static synchronized int getVersion() {
        return version;
    }

    /** The palette on-screen charts draw with: saved settings resolved for the theme. */
    public static GraphPalette palette(Context context) {
        return load(context).toPalette(ThemeManager.isDarkMode(context));
    }

    /** Export defaults: the last-used size and format, with the saved rendering style. */
    public static GraphExportOptions exportDefaults(Context context) {
        SharedPreferences p = prefs(context);
        GraphExportOptions o = new GraphExportOptions();
        try {
            o.format = GraphExportOptions.Format.valueOf(p.getString(KEY_EXPORT_FORMAT, o.format.name()));
        } catch (IllegalArgumentException ignored) {
            // Unknown format from an older build: keep the default.
        }
        o.width = GraphExportOptions.clampSide(p.getInt(KEY_EXPORT_WIDTH, o.width));
        o.height = GraphExportOptions.clampSide(p.getInt(KEY_EXPORT_HEIGHT, o.height));
        o.scale = p.getFloat(KEY_EXPORT_SCALE, o.scale);
        o.dpi = p.getInt(KEY_EXPORT_DPI, o.dpi);
        o.style = load(context);
        return o;
    }

    /** Remembers size and format for the next export; the style is not saved here. */
    public static void rememberExport(Context context, GraphExportOptions o) {
        prefs(context).edit()
                .putString(KEY_EXPORT_FORMAT, o.format.name())
                .putInt(KEY_EXPORT_WIDTH, o.width)
                .putInt(KEY_EXPORT_HEIGHT, o.height)
                .putFloat(KEY_EXPORT_SCALE, o.scale)
                .putInt(KEY_EXPORT_DPI, o.dpi)
                .apply();
    }
}
