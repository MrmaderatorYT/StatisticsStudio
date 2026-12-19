package com.ccs.statisticstudio.graph;

import java.util.Arrays;
import java.util.Locale;

/**
 * The user's choices for how graphs look: colour scheme, background, grid, line width,
 * font scale, legend position and so on.
 *
 * <p>One instance holds the persisted rendering settings that every on-screen chart is
 * drawn with; the export dialog starts from a copy of it and lets the user change it
 * for a single file. {@link #toPalette(boolean)} turns the choices into the concrete
 * colours {@link GraphRenderer} needs, resolving "theme" and "auto" against the active
 * app theme.
 *
 * <p>Android-free, so serialisation and colour resolution are unit-tested directly.
 */
public final class GraphStyle {

    /** What fills the canvas behind the plot. */
    public enum Background {
        /** The app's own surface colour: dark in dark themes, white in light ones. */
        THEME("theme"),
        WHITE("white"),
        /** No fill at all; PNG keeps an alpha channel and SVG omits the background. */
        TRANSPARENT("none"),
        /** {@link #customBackground}. */
        CUSTOM("custom");

        private final String code;

        Background(String code) {
            this.code = code;
        }

        public String getCode() {
            return code;
        }

        public static Background parse(String s, Background fallback) {
            if (s == null) return fallback;
            String t = s.trim().toLowerCase(Locale.US);
            for (Background b : values()) {
                if (b.code.equals(t) || b.name().toLowerCase(Locale.US).equals(t)) return b;
            }
            if (t.equals("transparent") || t.equals("clear")) return TRANSPARENT;
            return fallback;
        }
    }

    /** Whether axis labels and titles are dark or light. */
    public enum TextTone {
        /** Picked for the best contrast against the background. */
        AUTO,
        DARK,
        LIGHT;

        public static TextTone parse(String s, TextTone fallback) {
            if (s == null) return fallback;
            for (TextTone t : values()) {
                if (t.name().equalsIgnoreCase(s.trim())) return t;
            }
            return fallback;
        }
    }

    public static final float MIN_LINE_SCALE = 0.5f;
    public static final float MAX_LINE_SCALE = 4f;
    public static final float MIN_FONT_SCALE = 0.6f;
    public static final float MAX_FONT_SCALE = 2.5f;

    public PaletteScheme scheme = PaletteScheme.DEFAULT;
    public Background background = Background.THEME;
    /** Used when {@link #background} is {@link Background#CUSTOM}. */
    public int customBackground = GraphColors.WHITE;
    public boolean grid = true;
    public float lineScale = 1f;
    public float fontScale = 1f;
    public LegendPosition legend = LegendPosition.BOTTOM;
    public boolean antialias = true;
    public TextTone textTone = TextTone.AUTO;
    /**
     * Per-series colours that replace the scheme's, indexed like the graph's layers; an
     * entry of 0 keeps the scheme colour. Never null.
     */
    private int[] seriesOverrides = new int[0];

    public GraphStyle copy() {
        GraphStyle c = new GraphStyle();
        c.scheme = scheme;
        c.background = background;
        c.customBackground = customBackground;
        c.grid = grid;
        c.lineScale = lineScale;
        c.fontScale = fontScale;
        c.legend = legend;
        c.antialias = antialias;
        c.textTone = textTone;
        c.seriesOverrides = seriesOverrides.clone();
        return c;
    }

    // ---------------------------------------------------------------------
    // Per-series overrides
    // ---------------------------------------------------------------------

    /** Sets the colour of series {@code index}; 0 restores the scheme colour. */
    public void setSeriesColor(int index, int argb) {
        if (index < 0) return;
        if (index >= seriesOverrides.length) {
            if (argb == 0) return;
            seriesOverrides = Arrays.copyOf(seriesOverrides, index + 1);
        }
        seriesOverrides[index] = (argb == 0) ? 0 : GraphColors.opaque(argb);
        trimOverrides();
    }

    /** The override for series {@code index}, or 0 when it follows the scheme. */
    public int getSeriesOverride(int index) {
        return (index >= 0 && index < seriesOverrides.length) ? seriesOverrides[index] : 0;
    }

    public boolean hasSeriesOverrides() {
        return seriesOverrides.length > 0;
    }

    public void clearSeriesOverrides() {
        seriesOverrides = new int[0];
    }

    private void trimOverrides() {
        int n = seriesOverrides.length;
        while (n > 0 && seriesOverrides[n - 1] == 0) n--;
        if (n != seriesOverrides.length) seriesOverrides = Arrays.copyOf(seriesOverrides, n);
    }

    // ---------------------------------------------------------------------
    // Resolution
    // ---------------------------------------------------------------------

    /** The canvas fill: a transparent colour when {@link Background#TRANSPARENT}. */
    public int resolveBackground(boolean darkTheme) {
        switch (background) {
            case WHITE:
                return GraphColors.WHITE;
            case TRANSPARENT:
                return GraphColors.TRANSPARENT;
            case CUSTOM:
                return GraphColors.opaque(customBackground);
            case THEME:
            default:
                return darkTheme ? GraphPalette.dark().background : GraphPalette.light().background;
        }
    }

    /**
     * Whether the text, axes and series should be drawn for a dark surface, on screen. A
     * transparent canvas is judged against the theme, since that is what shows through.
     */
    public boolean isDarkSurface(boolean darkTheme) {
        return isDarkSurface(darkTheme, false);
    }

    /**
     * As {@link #isDarkSurface(boolean)}, but for a file when {@code forFile}: a transparent
     * file is judged against a white page, where it normally ends up (Word, LaTeX, slides),
     * not against whatever theme the app happens to be showing.
     */
    public boolean isDarkSurface(boolean darkTheme, boolean forFile) {
        switch (textTone) {
            case DARK:
                return false;
            case LIGHT:
                return true;
            case AUTO:
            default:
                if (background == Background.TRANSPARENT) return !forFile && darkTheme;
                return GraphColors.isDark(resolveBackground(darkTheme));
        }
    }

    /** On-screen series colours after the scheme and the per-series overrides are applied. */
    public int[] resolveSeries(boolean darkTheme, int minimumCount) {
        return resolveSeries(darkTheme, minimumCount, false);
    }

    /**
     * Series colours after the scheme and the per-series overrides are applied, at least
     * {@code minimumCount} of them. Entry {@code i} is what {@link GraphPalette#seriesColor}
     * returns for layer {@code i}: the override, else the scheme colour cycled by index.
     */
    public int[] resolveSeries(boolean darkTheme, int minimumCount, boolean forFile) {
        int[] base = scheme.colors(isDarkSurface(darkTheme, forFile));
        int n = Math.max(Math.max(base.length, seriesOverrides.length), minimumCount);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            int o = getSeriesOverride(i);
            out[i] = (o != 0) ? o : base[i % base.length];
        }
        return out;
    }

    /** The concrete palette {@link GraphRenderer} draws on-screen charts with. */
    public GraphPalette toPalette(boolean darkTheme) {
        return toPalette(darkTheme, false);
    }

    /** The palette a file is drawn with; see {@link #isDarkSurface(boolean, boolean)}. */
    public GraphPalette toFilePalette(boolean darkTheme) {
        return toPalette(darkTheme, true);
    }

    private GraphPalette toPalette(boolean darkTheme, boolean forFile) {
        boolean darkSurface = isDarkSurface(darkTheme, forFile);
        GraphPalette neutrals = darkSurface ? GraphPalette.dark() : GraphPalette.light();
        // The scheme's own cycle plus the sparse overrides, so a layer without an override
        // gets the scheme colour for its index however many layers the graph has. Folding
        // the overrides into the cycle would make them repeat on later layers.
        int[] cycle = scheme.colors(darkSurface);
        GraphPalette p = new GraphPalette(resolveBackground(darkTheme), neutrals.axis, neutrals.grid,
                neutrals.text, neutrals.title, cycle, cycle[0]);
        p.seriesOverrides = seriesOverrides.clone();
        p.band = p.seriesColor(0);
        p.showGrid = grid;
        p.lineScale = clamp(lineScale, MIN_LINE_SCALE, MAX_LINE_SCALE);
        p.fontScale = clamp(fontScale, MIN_FONT_SCALE, MAX_FONT_SCALE);
        p.legend = legend;
        p.antialias = antialias;
        return p;
    }

    static float clamp(float v, float lo, float hi) {
        if (Float.isNaN(v)) return 1f;
        return Math.max(lo, Math.min(hi, v));
    }

    // ---------------------------------------------------------------------
    // Serialisation
    // ---------------------------------------------------------------------

    /**
     * A compact {@code key=value;...} form for SharedPreferences. Unknown keys are ignored
     * on the way back in, so settings written by a newer build still load.
     */
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        sb.append("v=1");
        sb.append(";scheme=").append(scheme.getCode());
        sb.append(";bg=").append(background.getCode());
        sb.append(";bgColor=").append(GraphColors.toHex(customBackground));
        sb.append(";grid=").append(grid);
        sb.append(";line=").append(String.format(Locale.US, "%.2f", lineScale));
        sb.append(";font=").append(String.format(Locale.US, "%.2f", fontScale));
        sb.append(";legend=").append(legend.getCode());
        sb.append(";aa=").append(antialias);
        sb.append(";text=").append(textTone.name().toLowerCase(Locale.US));
        if (seriesOverrides.length > 0) {
            sb.append(";series=");
            for (int i = 0; i < seriesOverrides.length; i++) {
                if (i > 0) sb.append(',');
                if (seriesOverrides[i] != 0) sb.append(GraphColors.toHex(seriesOverrides[i]));
            }
        }
        return sb.toString();
    }

    /** Reads {@link #serialize()} output; missing or malformed fields keep their defaults. */
    public static GraphStyle parse(String text) {
        GraphStyle s = new GraphStyle();
        if (text == null || text.trim().isEmpty()) return s;

        for (String part : text.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String key = part.substring(0, eq).trim();
            String value = part.substring(eq + 1).trim();
            switch (key) {
                case "scheme": {
                    PaletteScheme p = PaletteScheme.parse(value);
                    if (p != null) s.scheme = p;
                    break;
                }
                case "bg":
                    s.background = Background.parse(value, s.background);
                    break;
                case "bgColor":
                    s.customBackground = GraphColors.parseHexOr(value, s.customBackground);
                    break;
                case "grid":
                    s.grid = !"false".equalsIgnoreCase(value);
                    break;
                case "line":
                    s.lineScale = clamp(parseFloat(value, 1f), MIN_LINE_SCALE, MAX_LINE_SCALE);
                    break;
                case "font":
                    s.fontScale = clamp(parseFloat(value, 1f), MIN_FONT_SCALE, MAX_FONT_SCALE);
                    break;
                case "legend":
                    s.legend = LegendPosition.parse(value, s.legend);
                    break;
                case "aa":
                    s.antialias = !"false".equalsIgnoreCase(value);
                    break;
                case "text":
                    s.textTone = TextTone.parse(value, s.textTone);
                    break;
                case "series": {
                    String[] items = value.split(",", -1);
                    for (int i = 0; i < items.length; i++) {
                        if (!items[i].isEmpty()) {
                            s.setSeriesColor(i, GraphColors.parseHexOr(items[i], 0));
                        }
                    }
                    break;
                }
                default:
                    // Unknown key from a newer build: ignore.
            }
        }
        return s;
    }

    private static float parseFloat(String s, float fallback) {
        try {
            return Float.parseFloat(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof GraphStyle)) return false;
        return serialize().equals(((GraphStyle) o).serialize());
    }

    @Override
    public int hashCode() {
        return serialize().hashCode();
    }

    @Override
    public String toString() {
        return serialize();
    }
}
