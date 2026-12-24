package com.ccs.statisticstudio.help;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The datasets bundled in {@code assets/} that {@code sysuse} can load, with their
 * variables, so an example can be matched to the data it was written for without opening
 * the files. A test checks these lists against the CSV headers.
 */
public enum SampleDatasets {
    AUTO("auto", null, "make", "price", "mpg", "rep78", "headroom", "trunk", "weight", "length",
            "turn", "displacement", "gear_ratio", "foreign"),
    CENSUS("census", null, "state", "state2", "region", "pop", "pop65p", "medage", "death",
            "marriage", "divorce"),
    NLSW_PANEL("nlsw_panel", "xtset idcode year", "idcode", "year", "age", "grade", "ln_wage",
            "tenure", "union", "south"),
    TSMACRO("tsmacro", "tsset t", "t", "year", "quarter", "gdp", "growth", "inflation", "interest"),
    CLINIC("clinic", null, "patient", "drug", "age", "female", "severity", "smoker", "bp_before", "bp_after",
            "marker", "weeks", "relapse");

    /** The name {@code sysuse} takes, which is also the asset's file name without .csv. */
    public final String sysuseName;
    /** Declares the dataset's panel or time structure, or {@code null} when it has none. */
    public final String settingsCommand;
    private final Set<String> variables;

    SampleDatasets(String sysuseName, String settingsCommand, String... variables) {
        this.sysuseName = sysuseName;
        this.settingsCommand = settingsCommand;
        this.variables = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(variables)));
    }

    public Set<String> getVariables() {
        return variables;
    }

    public String assetName() {
        return sysuseName + ".csv";
    }

    /** The command that loads this dataset. */
    public String loadCommand() {
        return "sysuse " + sysuseName;
    }

    public static SampleDatasets fromName(String name) {
        if (name == null) return null;
        for (SampleDatasets d : values()) {
            if (d.sysuseName.equalsIgnoreCase(name.trim())) return d;
        }
        return null;
    }

    public static List<SampleDatasets> all() {
        return Arrays.asList(values());
    }
}
