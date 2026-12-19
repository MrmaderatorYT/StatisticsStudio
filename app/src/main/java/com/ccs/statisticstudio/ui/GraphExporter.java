package com.ccs.statisticstudio.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.pdf.PdfDocument;

import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Raster (PNG) and PDF export of a {@link GraphSpec}. The graph is always laid out on
 * the same logical canvas the SVG export uses and then scaled, so fonts and margins keep
 * their proportions at any output width.
 */
public final class GraphExporter {

    public static final float LOGICAL_W = 900f;
    public static final float LOGICAL_H = 620f;

    private GraphExporter() {
    }

    /** Writes a PNG {@code widthPx} pixels wide. */
    public static void writePng(GraphSpec spec, GraphPalette palette, File file, int widthPx) throws IOException {
        float scale = widthPx / LOGICAL_W;
        int heightPx = Math.max(1, Math.round(LOGICAL_H * scale));
        Bitmap bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale, scale);
        GraphRenderer.render(spec, new CanvasGraphSurface(canvas), palette, LOGICAL_W, LOGICAL_H);
        try (FileOutputStream out = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw new IOException("PNG encoder failed");
            }
        } finally {
            bitmap.recycle();
        }
    }

    /** Writes a one-page PDF whose page is {@code widthPt} points (1/72 inch) wide. */
    public static void writePdf(GraphSpec spec, GraphPalette palette, File file, int widthPt) throws IOException {
        float scale = widthPt / LOGICAL_W;
        int heightPt = Math.max(1, Math.round(LOGICAL_H * scale));
        PdfDocument doc = new PdfDocument();
        try {
            PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(widthPt, heightPt, 1).create());
            Canvas canvas = page.getCanvas();
            canvas.scale(scale, scale);
            GraphRenderer.render(spec, new CanvasGraphSurface(canvas), palette, LOGICAL_W, LOGICAL_H);
            doc.finishPage(page);
            try (FileOutputStream out = new FileOutputStream(file)) {
                doc.writeTo(out);
            }
        } finally {
            doc.close();
        }
    }
}
