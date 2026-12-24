package com.ccs.statisticstudio.ui.autocomplete;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Descriptions of the example datasets bundled as assets, shown next to their names when
 * {@code sysuse} is completed. The datasets themselves are discovered from the assets, so
 * one added later is offered even before it is described here.
 */
public final class DatasetCatalog {

    private static final Map<String, String[]> KNOWN = new HashMap<>();

    static {
        KNOWN.put("auto", new String[]{"1978 Automobile Data", "Дані про автомобілі 1978 року"});
        KNOWN.put("census", new String[]{"1980 Census Data by State", "Дані перепису 1980 року за штатами"});
        KNOWN.put("tsmacro", new String[]{"Quarterly macroeconomic time series", "Квартальні макроекономічні часові ряди"});
        KNOWN.put("clinic", new String[]{"Synthetic trial: 240 patients, time to relapse",
                "Синтетичне випробування: 240 пацієнтів, час до рецидиву"});
        KNOWN.put("nlsw_panel", new String[]{"Panel of young women's wages", "Панель заробітків молодих жінок"});
    }

    private DatasetCatalog() {
    }

    /** The dataset name an asset file stands for ({@code auto.csv} gives {@code auto}), or null. */
    public static String datasetName(String assetFile) {
        if (assetFile == null) return null;
        String lower = assetFile.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".csv")) return assetFile.substring(0, assetFile.length() - 4);
        if (lower.endsWith(".dta")) return assetFile.substring(0, assetFile.length() - 4);
        return null;
    }

    /** A one-line description, or {@code fallback} when the dataset is not described. */
    public static String describe(String name, boolean ukrainian, String fallback) {
        String[] d = name == null ? null : KNOWN.get(name.toLowerCase(Locale.ROOT));
        if (d == null) return fallback;
        return ukrainian ? d[1] : d[0];
    }
}
