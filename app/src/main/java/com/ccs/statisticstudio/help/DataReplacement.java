package com.ccs.statisticstudio.help;

import java.util.Locale;

/**
 * Whether a script sent from help or the welcome screen would replace the data in memory.
 *
 * <p>{@code sysuse} and {@code use} here never refuse, as Stata's do when the data has
 * changed since it was saved, so the screens that send such a script ask first.
 */
public final class DataReplacement {

    private DataReplacement() {
    }

    /**
     * The dataset the script loads in place of the data in memory — {@code auto} for
     * {@code sysuse auto} — or {@code null} when it loads none. {@code clear} counts too,
     * with an empty name.
     */
    public static String datasetLoadedBy(String script) {
        if (script == null) return null;
        for (String raw : script.split("\n")) {
            String line = raw.trim();
            // Prefixes that still run the command: capture sysuse auto, quietly use x.
            String lower = line.toLowerCase(Locale.US);
            for (String prefix : new String[]{"capture ", "cap ", "quietly ", "qui ", "noisily ", "noi "}) {
                if (lower.startsWith(prefix)) {
                    line = line.substring(prefix.length()).trim();
                    lower = line.toLowerCase(Locale.US);
                }
            }
            String[] words = line.split("[\\s,]+");
            if (words.length == 0) continue;
            String cmd = words[0].toLowerCase(Locale.US);
            if (cmd.equals("sysuse") || cmd.equals("use")) {
                return words.length > 1 ? words[1].replace("\"", "") : "";
            }
            if (cmd.equals("clear")) return "";
        }
        return null;
    }

    /** True when running {@code script} would throw away data the session holds. */
    public static boolean needsConfirmation(String script, int variablesInMemory) {
        return variablesInMemory > 0 && datasetLoadedBy(script) != null;
    }
}
