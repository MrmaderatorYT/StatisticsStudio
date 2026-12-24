package com.ccs.statisticstudio.help;

/**
 * The sections of the help index, in the order a newcomer meets them.
 *
 * <p>The English label is what the console prints; the help browser shows the localised
 * label from string resources instead, keyed by {@link #key}.
 */
public enum HelpCategory {
    DATA("data", "Data management"),
    DESCRIPTIVE("descriptive", "Descriptive statistics"),
    TESTS("tests", "Statistical tests"),
    REGRESSION("regression", "Regression"),
    PANEL("panel", "Panel data"),
    TIME_SERIES("timeseries", "Time series"),
    GRAPHS("graphs", "Graphs"),
    PATTERNS("patterns", "Trees, clusters and components"),
    STUDIES("studies", "Planning, survival and diagnosis"),
    POSTESTIMATION("postestimation", "Postestimation"),
    PROGRAMMING("programming", "Programming and session"),
    IMPORT_EXPORT("files", "Import, export and files");

    /** Stable identifier, safe to keep in saved state. */
    public final String key;
    /** English label for the fixed-width console index. */
    public final String englishLabel;

    HelpCategory(String key, String englishLabel) {
        this.key = key;
        this.englishLabel = englishLabel;
    }

    /** The category with {@code key}, or {@code null}. */
    public static HelpCategory fromKey(String key) {
        if (key == null) return null;
        for (HelpCategory c : values()) {
            if (c.key.equals(key)) return c;
        }
        return null;
    }
}
