package com.ccs.statisticstudio.graph;

import java.util.Locale;

/**
 * Named series-colour schemes a graph can be drawn or exported with.
 *
 * <p>Each scheme supplies colours for a light and for a dark surface. Schemes that are
 * defined by an outside standard (Stata's s2color, Okabe-Ito) keep their published hues
 * on light backgrounds; on dark backgrounds any colour too dark to see is lifted toward
 * white rather than replaced, so the scheme stays recognisable.
 */
public enum PaletteScheme {

    /** The app's own Material palette, following the active theme. */
    DEFAULT("default",
            new int[]{0xFF0B57D0, 0xFFE53E3E, 0xFF146C2E, 0xFFB26B00, 0xFF6B3FA0, 0xFFC2410C},
            new int[]{0xFF7FCFFF, 0xFFF2B8B5, 0xFF6DD58C, 0xFFF8D067, 0xFFC5A3FF, 0xFFFFB77C}),

    /** Stata's {@code s2color}: navy, maroon, forest green, dark orange, teal, cranberry... */
    STATA("s2color",
            new int[]{0xFF1A476F, 0xFF90353B, 0xFF55752F, 0xFFE37E00, 0xFF6E8E84,
                    0xFFC10534, 0xFF938DD2, 0xFFCAC27E},
            null),

    /** Okabe-Ito, distinguishable under the common forms of colour blindness. */
    OKABE_ITO("okabeito",
            new int[]{0xFF0072B2, 0xFFE69F00, 0xFF009E73, 0xFFD55E00, 0xFF56B4E9,
                    0xFFCC79A7, 0xFFF0E442, 0xFF000000},
            new int[]{0xFF56B4E9, 0xFFE69F00, 0xFF009E73, 0xFFD55E00, 0xFF0072B2,
                    0xFFCC79A7, 0xFFF0E442, 0xFFFFFFFF}),

    /** Shades of grey, for print that has no colour. */
    GRAYSCALE("grayscale",
            new int[]{0xFF1A1A1A, 0xFF6B6B6B, 0xFF9E9E9E, 0xFF424242, 0xFFBDBDBD, 0xFF575757},
            new int[]{0xFFF5F5F5, 0xFFB0B0B0, 0xFF808080, 0xFFD6D6D6, 0xFF616161, 0xFF9E9E9E}),

    /** A single ink for journal figures: black on light paper, white on dark. */
    MONOCHROME("mono",
            new int[]{0xFF000000},
            new int[]{0xFFFFFFFF});

    private final String code;
    private final int[] light;
    private final int[] dark;

    PaletteScheme(String code, int[] light, int[] dark) {
        this.code = code;
        this.light = light;
        this.dark = dark;
    }

    /** The token used by {@code scheme()} and in saved settings. */
    public String getCode() {
        return code;
    }

    /** Series colours for a surface of the given darkness. A fresh copy each call. */
    public int[] colors(boolean darkSurface) {
        if (!darkSurface) return light.clone();
        if (dark != null) return dark.clone();
        int[] out = new int[light.length];
        for (int i = 0; i < light.length; i++) out[i] = liftForDark(light[i]);
        return out;
    }

    /** Lightens a colour that would vanish against a near-black background. */
    static int liftForDark(int color) {
        double l = GraphColors.luminance(color);
        if (l >= 0.18) return color;
        float t = (float) Math.min(0.6, (0.18 - l) / 0.18 * 0.6 + 0.15);
        return GraphColors.blend(color, GraphColors.WHITE, t);
    }

    /**
     * Resolves a scheme name, accepting Stata's names and common aliases.
     *
     * @return the scheme, or {@code null} when the name is unknown
     */
    public static PaletteScheme parse(String name) {
        if (name == null) return null;
        String s = name.trim().toLowerCase(Locale.US).replace("-", "").replace("_", "").replace(" ", "");
        for (PaletteScheme p : values()) {
            if (p.code.equals(s) || p.name().toLowerCase(Locale.US).replace("_", "").equals(s)) return p;
        }
        switch (s) {
            case "app":
            case "material":
                return DEFAULT;
            case "stata":
            case "s2":
            case "s2colour":
                return STATA;
            case "colorblind":
            case "colourblind":
            case "cb":
            case "cbsafe":
                return OKABE_ITO;
            case "gray":
            case "grey":
            case "greyscale":
            case "s2gray":
            case "s2mono":
                return GRAYSCALE;
            case "monochrome":
            case "publication":
            case "s1mono":
            case "bw":
                return MONOCHROME;
            default:
                return null;
        }
    }

    /** The scheme names a user may type, for help and error messages. */
    public static String names() {
        StringBuilder sb = new StringBuilder();
        for (PaletteScheme p : values()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(p.code);
        }
        return sb.toString();
    }
}
