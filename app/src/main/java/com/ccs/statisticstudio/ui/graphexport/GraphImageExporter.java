package com.ccs.statisticstudio.ui.graphexport;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.pdf.PdfDocument;

import com.ccs.statisticstudio.graph.GraphExport;
import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.graph.GraphStyle;
import com.ccs.statisticstudio.graph.PngMetadata;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.ccs.statisticstudio.ui.CanvasGraphSurface;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Android implementation of graph export: PNG through a {@link Bitmap}, PDF through
 * {@link PdfDocument}, both drawn by the shared {@link GraphRenderer}.
 *
 * <p>Installed as the {@link GraphExport.Host} when the app starts, which is what lets
 * the console's {@code graph export figure.png} write raster files.
 */
public final class GraphImageExporter implements GraphExport.Host {

    private final Context appContext;

    private GraphImageExporter(Context context) {
        this.appContext = context.getApplicationContext();
    }

    /** Makes PNG and PDF export available to the console. */
    public static void install(Context context) {
        GraphExport.setHost(new GraphImageExporter(context));
    }

    @Override
    public GraphStyle defaultStyle() {
        return GraphSettings.load(appContext);
    }

    @Override
    public boolean isDarkTheme() {
        return ThemeManager.isDarkMode(appContext);
    }

    @Override
    public void writeRaster(GraphSpec spec, GraphExportOptions options, boolean darkTheme,
                            OutputStream out) throws IOException {
        write(spec, options, darkTheme, out);
    }

    /**
     * Renders the graph into a new ARGB_8888 bitmap of {@code options.width x height}.
     * A transparent background is never filled, so the pixels outside the drawing keep
     * alpha 0.
     */
    public static Bitmap renderBitmap(GraphSpec spec, GraphExportOptions options, boolean darkTheme) {
        return renderBitmap(spec, options, darkTheme, options.width, options.height);
    }

    /**
     * Renders the file's layout ({@code options}' logical canvas, so the same text and line
     * proportions) scaled into a {@code bitmapWidth x bitmapHeight} bitmap. The export
     * dialog's preview uses this with the frame's size.
     */
    public static Bitmap renderBitmap(GraphSpec spec, GraphExportOptions options, boolean darkTheme,
                                      int bitmapWidth, int bitmapHeight) {
        Bitmap bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888);
        bitmap.setHasAlpha(true);
        bitmap.eraseColor(0);
        Canvas canvas = new Canvas(bitmap);
        GraphPalette palette = GraphExport.palette(spec, options, darkTheme);
        float lw = options.logicalWidth();
        float lh = options.logicalHeight();
        canvas.scale(options.pixelScaleFor(bitmapWidth), bitmapHeight / lh);
        GraphRenderer.render(spec, new CanvasGraphSurface(canvas, palette.antialias), palette, lw, lh);
        return bitmap;
    }

    /** Encodes {@code spec} in {@code options.format}, SVG included. */
    public static void write(GraphSpec spec, GraphExportOptions options, boolean darkTheme,
                             OutputStream out) throws IOException {
        switch (options.format) {
            case PNG:
                out.write(encodePng(spec, options, darkTheme));
                out.flush();
                return;
            case PDF:
                writePdf(spec, options, darkTheme, out);
                return;
            case SVG:
            default:
                out.write(GraphExport.toSvg(spec, options, darkTheme)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
        }
    }

    /** PNG bytes carrying the requested DPI in a {@code pHYs} chunk. */
    public static byte[] encodePng(GraphSpec spec, GraphExportOptions options, boolean darkTheme) {
        Bitmap bitmap = renderBitmap(spec, options, darkTheme);
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer);
            return PngMetadata.withDpi(buffer.toByteArray(), options.dpi);
        } finally {
            bitmap.recycle();
        }
    }

    /**
     * One vector page sized so the figure prints at the chosen DPI. PDF pages are opaque,
     * so a transparent choice falls back to white (see {@link GraphExportOptions#effectiveStyle()}).
     */
    private static void writePdf(GraphSpec spec, GraphExportOptions options, boolean darkTheme,
                                 OutputStream out) throws IOException {
        int pageW = options.pdfPageWidth();
        int pageH = options.pdfPageHeight();
        PdfDocument document = new PdfDocument();
        try {
            PdfDocument.Page page = document.startPage(
                    new PdfDocument.PageInfo.Builder(pageW, pageH, 1).create());
            Canvas canvas = page.getCanvas();
            float lw = options.logicalWidth();
            float lh = options.logicalHeight();
            canvas.scale(pageW / lw, pageH / lh);
            GraphPalette palette = GraphExport.palette(spec, options, darkTheme);
            GraphRenderer.render(spec, new CanvasGraphSurface(canvas, true), palette, lw, lh);
            document.finishPage(page);
            document.writeTo(out);
            out.flush();
        } finally {
            document.close();
        }
    }
}
