package com.ccs.statisticstudio.graph;

import java.util.Locale;
import java.util.function.Function;

/**
 * Everything that decides what a graph file looks like: format, pixel size, scale,
 * resolution metadata and the {@link GraphStyle} it is drawn with.
 *
 * <p>Shared by the export dialog and the {@code graph export} command, so both produce
 * the same file from the same choices. Android-free.
 */
public final class GraphExportOptions {

    /** Output file formats. */
    public enum Format {
        PNG("png", "image/png", true),
        SVG("svg", "image/svg+xml", true),
        PDF("pdf", "application/pdf", false);

        private final String extension;
        private final String mimeType;
        private final boolean supportsTransparency;

        Format(String extension, String mimeType, boolean supportsTransparency) {
            this.extension = extension;
            this.mimeType = mimeType;
            this.supportsTransparency = supportsTransparency;
        }

        public String getExtension() {
            return extension;
        }

        public String getMimeType() {
            return mimeType;
        }

        /** PDF pages are opaque paper; PNG and SVG can leave the background empty. */
        public boolean supportsTransparency() {
            return supportsTransparency;
        }

        /** The format implied by a file name's extension, or null. */
        public static Format fromFileName(String name) {
            if (name == null) return null;
            String lower = name.trim().toLowerCase(Locale.US);
            for (Format f : values()) {
                if (lower.endsWith("." + f.extension)) return f;
            }
            return null;
        }
    }

    /** A named canvas size offered as a one-tap choice. */
    public static final class SizePreset {
        public final String label;
        public final int width;
        public final int height;

        SizePreset(String label, int width, int height) {
            this.label = label;
            this.width = width;
            this.height = height;
        }
    }

    public static final SizePreset[] PRESETS = {
            new SizePreset("1280×800", 1280, 800),
            new SizePreset("1920×1200", 1920, 1200),
            new SizePreset("2560×1600", 2560, 1600),
            new SizePreset("4K 3840×2400", 3840, 2400),
            new SizePreset("1200×1200", 1200, 1200),
    };

    /** The common print resolutions, in dots per inch; any other value can be typed. */
    public static final int[] DPI_CHOICES = {72, 150, 300, 600};

    public static final int MIN_DPI = 36;
    public static final int MAX_DPI = 2400;

    public static final int MIN_SIDE = 100;
    public static final int MAX_SIDE = 8000;
    /** Width and height at which the renderer's built-in text sizes look right. */
    static final float REFERENCE_WIDTH = 1280f;
    static final float REFERENCE_HEIGHT = 800f;

    /** The default figure: 6.4 x 4 inches when printed. */
    private static final int DEFAULT_WIDTH = 1920;
    private static final int DEFAULT_HEIGHT = 1200;
    private static final int DEFAULT_DPI = 300;

    public Format format = Format.PNG;
    public int width = DEFAULT_WIDTH;
    public int height = DEFAULT_HEIGHT;
    /**
     * Pixels per layout unit. Text and line widths grow with it, so a 4K export reads like
     * a large 1080p one instead of a tiny one. 0 picks it from the size.
     */
    public float scale = 0f;
    public int dpi = DEFAULT_DPI;
    public GraphStyle style = new GraphStyle();

    public GraphExportOptions copy() {
        GraphExportOptions c = new GraphExportOptions();
        c.format = format;
        c.width = width;
        c.height = height;
        c.scale = scale;
        c.dpi = dpi;
        c.style = style.copy();
        return c;
    }

    /**
     * A one-line form of every choice, for keeping the export dialog's state across an
     * activity restart. The style goes last because its own text contains {@code ;}.
     */
    public String serialize() {
        return "format=" + format.name()
                + "|w=" + width
                + "|h=" + height
                + "|scale=" + String.format(Locale.US, "%.3f", scale)
                + "|dpi=" + dpi
                + "|style=" + style.serialize();
    }

    /** Reads {@link #serialize()} output; missing or malformed fields keep {@code fallback}'s. */
    public static GraphExportOptions parse(String text, GraphExportOptions fallback) {
        GraphExportOptions o = (fallback != null) ? fallback.copy() : new GraphExportOptions();
        if (text == null) return o;
        for (String part : text.split("\\|")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String key = part.substring(0, eq);
            String value = part.substring(eq + 1);
            try {
                switch (key) {
                    case "format":
                        o.format = Format.valueOf(value);
                        break;
                    case "w":
                        o.width = clampSide(Integer.parseInt(value));
                        break;
                    case "h":
                        o.height = clampSide(Integer.parseInt(value));
                        break;
                    case "scale": {
                        float sc = Float.parseFloat(value);
                        o.scale = (sc >= 0f && sc <= 8f) ? sc : 0f;
                        break;
                    }
                    case "dpi":
                        o.dpi = Math.max(MIN_DPI, Math.min(MAX_DPI, Integer.parseInt(value)));
                        break;
                    case "style":
                        o.style = GraphStyle.parse(value);
                        break;
                    default:
                        // Unknown key from a newer build: ignore.
                }
            } catch (IllegalArgumentException ignored) {
                // Malformed value: keep the fallback's.
            }
        }
        return o;
    }

    /**
     * Parses a width or height field; -1 when it is empty, not a whole number or outside
     * {@link #MIN_SIDE}..{@link #MAX_SIDE}.
     */
    public static int parseSideField(CharSequence text) {
        return parseField(text, MIN_SIDE, MAX_SIDE);
    }

    /**
     * Parses a DPI field; -1 when it is empty, not a whole number or outside
     * {@link #MIN_DPI}..{@link #MAX_DPI}.
     */
    public static int parseDpiField(CharSequence text) {
        return parseField(text, MIN_DPI, MAX_DPI);
    }

    private static int parseField(CharSequence text, int min, int max) {
        if (text == null) return -1;
        try {
            int v = Integer.parseInt(text.toString().trim());
            return (v >= min && v <= max) ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * The pixels a side needs at {@code toDpi} to print as long as {@code side} pixels do at
     * {@code fromDpi}. The result may fall outside {@link #MIN_SIDE}..{@link #MAX_SIDE}.
     */
    public static int sideAtDpi(int side, int fromDpi, int toDpi) {
        return (int) Math.round((double) side * toDpi / Math.max(1, fromDpi));
    }

    /** Whether {@code side} is within {@link #MIN_SIDE}..{@link #MAX_SIDE}. */
    public static boolean isValidSide(int side) {
        return side >= MIN_SIDE && side <= MAX_SIDE;
    }

    /**
     * Whether the export actions may run. {@code fieldsValid} is false while the size or
     * DPI fields hold something unusable; the options then still carry the last valid
     * values, which must not be written as if they were what the fields show.
     */
    public boolean canExport(boolean fieldsValid) {
        return fieldsValid && hasValidSize() && !exceedsMemoryBudget();
    }

    /**
     * Pixels per layout unit when the file's logical canvas ({@link #logicalWidth()}) is
     * drawn into a bitmap {@code bitmapWidth} pixels wide: {@link #effectiveScale()} for
     * the file itself, less for the dialog's preview. The preview is only scaled down, never
     * laid out afresh, so its text and lines keep the file's proportions at any export size;
     * unlike {@link #scale} this is not clamped.
     */
    public float pixelScaleFor(int bitmapWidth) {
        return Math.max(1, bitmapWidth) / logicalWidth();
    }

    /** The scale actually used: {@link #scale}, or the automatic one when it is 0. */
    public float effectiveScale() {
        if (scale > 0f) return Math.max(0.05f, Math.min(8f, scale));
        double auto = Math.sqrt((double) width * height / (REFERENCE_WIDTH * REFERENCE_HEIGHT));
        return (float) Math.max(0.5, Math.min(6.0, auto));
    }

    /** Width of the canvas the renderer lays out on, before scaling to pixels. */
    public float logicalWidth() {
        return width / effectiveScale();
    }

    public float logicalHeight() {
        return height / effectiveScale();
    }

    /** PDF page width in points, so the page prints at {@link #dpi}. */
    public int pdfPageWidth() {
        return Math.max(1, Math.round(width * 72f / Math.max(1, dpi)));
    }

    public int pdfPageHeight() {
        return Math.max(1, Math.round(height * 72f / Math.max(1, dpi)));
    }

    /**
     * The style a file in {@link #format} really gets. PDF cannot be transparent, so a
     * transparent background falls back to white there.
     */
    public GraphStyle effectiveStyle() {
        if (!format.supportsTransparency() && style.background == GraphStyle.Background.TRANSPARENT) {
            GraphStyle s = style.copy();
            s.background = GraphStyle.Background.WHITE;
            return s;
        }
        return style;
    }

    /** {@code base} with this format's extension, replacing any image extension it had. */
    public String fileName(String base) {
        String b = (base == null || base.trim().isEmpty()) ? "graph" : base.trim();
        Format existing = Format.fromFileName(b);
        if (existing != null) b = b.substring(0, b.length() - existing.extension.length() - 1);
        b = b.replaceAll("[\\\\/:*?\"<>|]", "_");
        return b + "." + format.extension;
    }

    /**
     * Largest PNG, in pixels, the app will try to allocate. A 4-byte-per-pixel bitmap of
     * this size is about 160 MB, which already strains a mid-range phone.
     */
    public static final long MAX_PNG_PIXELS = 40_000_000L;

    /** True when a PNG of this size would not fit in memory. */
    public boolean exceedsMemoryBudget() {
        return format == Format.PNG && (long) width * height > MAX_PNG_PIXELS;
    }

    /** True when both sides are within {@link #MIN_SIDE}..{@link #MAX_SIDE}. */
    public boolean hasValidSize() {
        return isValidSide(width) && isValidSide(height);
    }

    /**
     * A file name stem made from a graph title: "price vs weight" becomes
     * {@code price_vs_weight}. Letters of any script are kept; anything else collapses to
     * a single underscore.
     */
    public static String baseNameFor(String title) {
        if (title == null) return "graph";
        String s = title.trim().replaceAll("[^\\p{L}\\p{N}._-]+", "_").replaceAll("_+", "_");
        s = s.replaceAll("^[_.]+|[_.]+$", "");
        if (s.isEmpty()) return "graph";
        return (s.length() > 60) ? s.substring(0, 60) : s;
    }

    public static int clampSide(int v) {
        return Math.max(MIN_SIDE, Math.min(MAX_SIDE, v));
    }

    // ---------------------------------------------------------------------
    // Console command
    // ---------------------------------------------------------------------

    /**
     * Builds options for {@code graph export file.ext [, options]}.
     *
     * <p>Accepted options: {@code width(#) height(#) scale(#) dpi(#)
     * background(none|white|theme|#RRGGBB) scheme(name) linewidth(#) fontscale(#)
     * legend(bottom|top|right|off) grid nogrid}.
     *
     * <p>{@code dpi()} without a size works as in R's {@code ggsave}: a PNG of the default
     * figure gets the pixels that resolution needs. With {@code width()} or
     * {@code height()} the size is exactly what was asked for.
     *
     * @param option returns the text inside {@code name(...)}, or null when absent
     * @param flag   whether a bare option such as {@code nogrid} was given
     * @param base   the style to start from, normally the saved rendering settings
     * @throws IllegalArgumentException with a user-facing message on a bad value
     */
    public static GraphExportOptions fromCommand(String fileName, Function<String, String> option,
                                                 Function<String, Boolean> flag, GraphStyle base) {
        GraphExportOptions o = new GraphExportOptions();
        Format format = Format.fromFileName(fileName);
        if (format == null) {
            throw new IllegalArgumentException("unknown graph format; use a .png, .svg or .pdf filename");
        }
        o.format = format;
        o.style = (base != null) ? base.copy() : new GraphStyle();

        String w = option.apply("width");
        String h = option.apply("height");
        if (w != null) o.width = parseSide("width", w);
        if (h != null) o.height = parseSide("height", h);
        // One side given: keep the default 8:5 aspect ratio, as Stata keeps the graph's own.
        if (w != null && h == null) o.height = clampSide(Math.round(o.width * 5f / 8f));
        if (h != null && w == null) o.width = clampSide(Math.round(o.height * 8f / 5f));

        String scale = option.apply("scale");
        if (scale != null) {
            float s = parseNumber("scale", scale);
            if (s <= 0 || s > 8) throw new IllegalArgumentException("scale() must be between 0 and 8");
            o.scale = s;
        }
        String dpi = option.apply("dpi");
        if (dpi != null) {
            float d = parseNumber("dpi", dpi);
            if (!(d >= MIN_DPI && d <= MAX_DPI)) {
                throw new IllegalArgumentException("dpi() must be between " + MIN_DPI + " and " + MAX_DPI);
            }
            o.dpi = Math.round(d);
            if (o.format == Format.PNG && w == null && h == null) {
                o.width = sideAtDpi(DEFAULT_WIDTH, DEFAULT_DPI, o.dpi);
                o.height = sideAtDpi(DEFAULT_HEIGHT, DEFAULT_DPI, o.dpi);
                if (!o.hasValidSize() || o.exceedsMemoryBudget()) {
                    throw new IllegalArgumentException("dpi(" + o.dpi + ") makes a " + o.width + "x" + o.height
                            + " PNG, which is too large; reduce dpi() or set width() and height()");
                }
            }
        }

        String bg = option.apply("background");
        if (bg == null) bg = option.apply("bgcolor");
        if (bg != null) applyBackground(o.style, stripQuotes(bg));

        String scheme = option.apply("scheme");
        if (scheme != null) {
            PaletteScheme p = PaletteScheme.parse(stripQuotes(scheme));
            if (p == null) {
                throw new IllegalArgumentException("scheme " + scheme + " not found; available: "
                        + PaletteScheme.names());
            }
            o.style.scheme = p;
            o.style.clearSeriesOverrides();
        }

        String lw = option.apply("linewidth");
        if (lw != null) o.style.lineScale = GraphStyle.clamp(parseNumber("linewidth", lw),
                GraphStyle.MIN_LINE_SCALE, GraphStyle.MAX_LINE_SCALE);
        String fs = option.apply("fontscale");
        if (fs != null) o.style.fontScale = GraphStyle.clamp(parseNumber("fontscale", fs),
                GraphStyle.MIN_FONT_SCALE, GraphStyle.MAX_FONT_SCALE);

        String legend = option.apply("legend");
        if (legend != null) {
            LegendPosition p = LegendPosition.parse(stripQuotes(legend), null);
            if (p == null) throw new IllegalArgumentException("legend() must be bottom, top, right or off");
            o.style.legend = p;
        }

        if (Boolean.TRUE.equals(flag.apply("nogrid"))) o.style.grid = false;
        if (Boolean.TRUE.equals(flag.apply("grid"))) o.style.grid = true;

        if (o.exceedsMemoryBudget()) {
            throw new IllegalArgumentException("a " + o.width + "x" + o.height
                    + " PNG is too large; reduce width() or height()");
        }
        if (o.format == Format.PDF && o.style.background == GraphStyle.Background.TRANSPARENT) {
            throw new IllegalArgumentException("PDF does not support a transparent background; "
                    + "use .png or .svg");
        }
        return o;
    }

    /** Applies {@code none|transparent|white|theme|#RRGGBB} to {@code style}. */
    public static void applyBackground(GraphStyle style, String value) {
        String v = value.trim().toLowerCase(Locale.US);
        GraphStyle.Background named = GraphStyle.Background.parse(v, null);
        if (named != null && named != GraphStyle.Background.CUSTOM) {
            style.background = named;
            return;
        }
        if (v.equals("black")) {
            style.background = GraphStyle.Background.CUSTOM;
            style.customBackground = GraphColors.BLACK;
            return;
        }
        if (!GraphColors.isHex(v)) {
            throw new IllegalArgumentException("background() must be none, white, theme or a colour such as #1A2B3C");
        }
        int color = GraphColors.parseHex(v);
        if (GraphColors.isTransparent(color)) {
            style.background = GraphStyle.Background.TRANSPARENT;
        } else {
            style.background = GraphStyle.Background.CUSTOM;
            style.customBackground = GraphColors.opaque(color);
        }
    }

    private static int parseSide(String name, String value) {
        float v = parseNumber(name, value);
        if (v < MIN_SIDE || v > MAX_SIDE) {
            throw new IllegalArgumentException(name + "() must be between " + MIN_SIDE + " and " + MAX_SIDE);
        }
        return Math.round(v);
    }

    private static float parseNumber(String name, String value) {
        try {
            return Float.parseFloat(stripQuotes(value));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + "() expects a number, got " + value);
        }
    }

    private static String stripQuotes(String s) {
        String t = s.trim();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) return t.substring(1, t.length() - 1);
        return t;
    }
}
