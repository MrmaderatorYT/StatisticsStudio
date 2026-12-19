package com.ccs.statisticstudio.graph;

import java.util.Locale;

/** Where {@link GraphRenderer} places the legend of a multi-layer graph. */
public enum LegendPosition {
    BOTTOM("bottom"),
    TOP("top"),
    RIGHT("right"),
    /** No legend, whatever the graph's own {@code nolegend} setting says. */
    HIDDEN("off");

    private final String code;

    LegendPosition(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    /** Parses a code or name; returns {@code fallback} when unrecognised. */
    public static LegendPosition parse(String s, LegendPosition fallback) {
        if (s == null) return fallback;
        String t = s.trim().toLowerCase(Locale.US);
        for (LegendPosition p : values()) {
            if (p.code.equals(t) || p.name().toLowerCase(Locale.US).equals(t)) return p;
        }
        if (t.equals("none") || t.equals("hide") || t.equals("off")) return HIDDEN;
        return fallback;
    }
}
