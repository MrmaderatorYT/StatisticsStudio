package com.ccs.statisticstudio.graph;

import java.util.Locale;

/**
 * Colour arithmetic for graphs, kept free of {@code android.graphics.Color} so the
 * export options, the console command and the unit tests can all share it.
 *
 * <p>Colours are packed ARGB integers, the same layout Android uses.
 */
public final class GraphColors {

    public static final int WHITE = 0xFFFFFFFF;
    public static final int BLACK = 0xFF000000;
    public static final int TRANSPARENT = 0x00000000;

    private GraphColors() {
    }

    /**
     * Parses {@code #RGB}, {@code #RRGGBB} or {@code #AARRGGBB}; the leading {@code #} is
     * optional. A colour without an alpha component is fully opaque.
     *
     * @throws IllegalArgumentException when the text is not a hex colour
     */
    public static int parseHex(String text) {
        if (text == null) throw new IllegalArgumentException("empty colour");
        String s = text.trim();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);

        for (int i = 0; i < s.length(); i++) {
            if (Character.digit(s.charAt(i), 16) < 0) {
                throw new IllegalArgumentException("not a hex colour: " + text);
            }
        }
        switch (s.length()) {
            case 3: {
                int r = Character.digit(s.charAt(0), 16);
                int g = Character.digit(s.charAt(1), 16);
                int b = Character.digit(s.charAt(2), 16);
                return 0xFF000000 | (r * 17) << 16 | (g * 17) << 8 | (b * 17);
            }
            case 6:
                return 0xFF000000 | (int) Long.parseLong(s, 16);
            case 8:
                return (int) Long.parseLong(s, 16);
            default:
                throw new IllegalArgumentException("not a hex colour: " + text);
        }
    }

    /** Like {@link #parseHex} but returns {@code fallback} instead of throwing. */
    public static int parseHexOr(String text, int fallback) {
        try {
            return parseHex(text);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    /** True when {@code text} is a colour {@link #parseHex} accepts. */
    public static boolean isHex(String text) {
        try {
            parseHex(text);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** {@code #RRGGBB}, dropping alpha. */
    public static String toHex(int argb) {
        return String.format(Locale.US, "#%06X", argb & 0xFFFFFF);
    }

    /** {@code #AARRGGBB}, or {@code #RRGGBB} when the colour is opaque. */
    public static String toHexWithAlpha(int argb) {
        if (alpha(argb) == 0xFF) return toHex(argb);
        return String.format(Locale.US, "#%08X", argb);
    }

    public static int alpha(int argb) {
        return (argb >>> 24) & 0xFF;
    }

    public static boolean isTransparent(int argb) {
        return alpha(argb) == 0;
    }

    /** Relative luminance as defined by WCAG 2, in 0..1. */
    public static double luminance(int argb) {
        double r = channel((argb >> 16) & 0xFF);
        double g = channel((argb >> 8) & 0xFF);
        double b = channel(argb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int c) {
        double v = c / 255.0;
        return (v <= 0.03928) ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** WCAG contrast ratio between two opaque colours, 1..21. */
    public static double contrast(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    /**
     * True when text should be light to read on {@code background}: whichever of black
     * and white contrasts more wins.
     */
    public static boolean isDark(int background) {
        return contrast(background, WHITE) > contrast(background, BLACK);
    }

    /** Linear blend from {@code a} (t = 0) to {@code b} (t = 1), alpha included. */
    public static int blend(int a, int b, float t) {
        float u = Math.max(0f, Math.min(1f, t));
        int aa = Math.round(alpha(a) + (alpha(b) - alpha(a)) * u);
        int r = Math.round(((a >> 16) & 0xFF) + ((((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * u));
        int g = Math.round(((a >> 8) & 0xFF) + ((((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * u));
        int bl = Math.round((a & 0xFF) + (((b & 0xFF) - (a & 0xFF)) * u));
        return (aa << 24) | (r << 16) | (g << 8) | bl;
    }

    /** {@code argb} made fully opaque. */
    public static int opaque(int argb) {
        return argb | 0xFF000000;
    }
}
