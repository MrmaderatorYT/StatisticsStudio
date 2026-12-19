package com.ccs.statisticstudio.graph;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Writes a {@link GraphSpec} to a file in any supported format.
 *
 * <p>SVG is produced here in plain Java. PNG and PDF need Android's {@code Canvas}, so
 * they are delegated to a {@link Host} the app installs at start-up; without one (unit
 * tests, a headless run) only SVG is available. The console's {@code graph export} and
 * the export dialog both end up here.
 */
public final class GraphExport {

    /** The Android side of export: raster/PDF encoding and the user's saved settings. */
    public interface Host {
        /** The persisted rendering settings, used as defaults for console exports. */
        GraphStyle defaultStyle();

        /** Whether the app is currently showing a dark theme. */
        boolean isDarkTheme();

        /** Encodes {@code spec} as PNG or PDF into {@code out}. */
        void writeRaster(GraphSpec spec, GraphExportOptions options, boolean darkTheme,
                         OutputStream out) throws IOException;
    }

    private static volatile Host host;

    private GraphExport() {
    }

    public static void setHost(Host h) {
        host = h;
    }

    public static Host getHost() {
        return host;
    }

    /**
     * The palette a file is drawn with: the options' style resolved for the theme, with
     * enough series colours for every layer of {@code spec}.
     */
    public static GraphPalette palette(GraphSpec spec, GraphExportOptions options, boolean darkTheme) {
        GraphStyle style = options.effectiveStyle();
        GraphPalette p = style.toPalette(darkTheme);
        int layers = (spec != null) ? spec.getLayers().size() : 0;
        p.series = style.resolveSeries(darkTheme, layers);
        p.band = p.series[0];
        return p;
    }

    /** The finished SVG document for {@code spec} at the options' size and style. */
    public static String toSvg(GraphSpec spec, GraphExportOptions options, boolean darkTheme) {
        float lw = options.logicalWidth();
        float lh = options.logicalHeight();
        SvgSurface surface = new SvgSurface(lw, lh, options.width, options.height);
        GraphRenderer.render(spec, surface, palette(spec, options, darkTheme), lw, lh);
        return surface.toSvg();
    }

    /**
     * Writes {@code spec} in {@code options.format}.
     *
     * @throws UnsupportedOperationException for PNG/PDF when no {@link Host} is installed
     */
    public static void write(GraphSpec spec, GraphExportOptions options, boolean darkTheme,
                             OutputStream out) throws IOException {
        if (options.format == GraphExportOptions.Format.SVG) {
            out.write(toSvg(spec, options, darkTheme).getBytes(StandardCharsets.UTF_8));
            out.flush();
            return;
        }
        Host h = host;
        if (h == null) {
            throw new UnsupportedOperationException(options.format.getExtension().toUpperCase(java.util.Locale.US)
                    + " export needs the app's graphics engine; use .svg here");
        }
        h.writeRaster(spec, options, darkTheme, out);
    }
}
