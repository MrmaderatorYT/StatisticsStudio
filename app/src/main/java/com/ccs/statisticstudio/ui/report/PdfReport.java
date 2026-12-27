package com.ccs.statisticstudio.ui.report;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import com.ccs.statisticstudio.graph.GraphPalette;
import com.ccs.statisticstudio.graph.GraphRenderer;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.ui.CanvasGraphSurface;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.function.Function;

/** Lays a {@link Report} out on A4 pages; text stays text and graphs stay vector drawings. */
public final class PdfReport {

    private static final int PAGE_WIDTH = 595;
    private static final int PAGE_HEIGHT = 842;
    private static final int MARGIN = 56;
    private static final int WIDTH = PAGE_WIDTH - 2 * MARGIN;
    private static final int BOTTOM = PAGE_HEIGHT - MARGIN;
    /** Width the graph renderer lays out on; text in graphs then prints at a readable size. */
    private static final float GRAPH_LAYOUT = 760f;

    private final PdfDocument document = new PdfDocument();
    private final Function<GraphSpec, GraphPalette> palette;
    private PdfDocument.Page page;
    private Canvas canvas;
    private int pages;
    private float y;

    private PdfReport(Function<GraphSpec, GraphPalette> palette) {
        this.palette = palette;
    }

    public static void write(Report report, Function<GraphSpec, GraphPalette> palette, OutputStream out) throws IOException {
        PdfReport pdf = new PdfReport(palette);
        try {
            pdf.openPage();
            for (int i = 0; i < report.blocks.size(); i++) {
                pdf.block(report.blocks.get(i));
            }
            pdf.closePage();
            pdf.document.writeTo(out);
            out.flush();
        } finally {
            pdf.document.close();
        }
    }

    private void openPage() {
        page = document.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, ++pages).create());
        canvas = page.getCanvas();
        y = MARGIN;
    }

    private void closePage() {
        TextPaint small = paint(9, Typeface.DEFAULT);
        small.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(String.valueOf(pages), PAGE_WIDTH / 2f, PAGE_HEIGHT - MARGIN / 2f, small);
        document.finishPage(page);
    }

    /** Starts a new page unless {@code height} more points fit on this one. */
    private void need(float height) {
        if (y + height <= BOTTOM || y <= MARGIN) return;
        closePage();
        openPage();
    }

    private static TextPaint paint(float size, Typeface face) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        p.setTextSize(size);
        p.setTypeface(face);
        return p;
    }

    private void block(Report.Block b) {
        switch (b.kind) {
            case TITLE:
                text(b.text, paint(22, Typeface.DEFAULT_BOLD), 0);
                y += 4;
                break;
            case HEADING:
                y += y > MARGIN ? 18 : 0;
                // A heading alone at the foot of a page belongs with what follows it.
                need(90);
                text(b.text, paint(14, Typeface.DEFAULT_BOLD), 0);
                y += 6;
                break;
            case SUBHEADING:
                y += 8;
                need(50);
                text(b.text, paint(11.5f, Typeface.DEFAULT_BOLD), 0);
                y += 2;
                break;
            case CAPTION:
                y += 2;
                text(b.text, paint(10, Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)), 0);
                y += 4;
                break;
            case BULLET: {
                TextPaint p = paint(11, Typeface.DEFAULT);
                need(p.getFontSpacing());
                canvas.drawText("•", MARGIN + 2, y - p.ascent(), p);
                text(b.text, p, 14);
                y += 3;
                break;
            }
            case CODE: {
                TextPaint p = paint((float) WordReport.codeSize(b.text, WIDTH, 9), Typeface.MONOSPACE);
                for (String line : b.text.split("\n", -1)) {
                    need(p.getFontSpacing());
                    canvas.drawText(line, MARGIN, y - p.ascent(), p);
                    y += p.getFontSpacing();
                }
                y += 4;
                break;
            }
            case TABLE:
                table(b.table);
                break;
            case GRAPH:
                graph(b.graph);
                break;
        }
    }

    /** Flows a paragraph over as many pages as it takes. */
    private void text(String text, TextPaint p, float indent) {
        StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(), p, (int) (WIDTH - indent))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build();
        for (int i = 0; i < layout.getLineCount(); i++) {
            float height = layout.getLineBottom(i) - layout.getLineTop(i);
            need(height);
            canvas.drawText(text.substring(layout.getLineStart(i), layout.getLineEnd(i)).trim(),
                    MARGIN + indent, y + layout.getLineBaseline(i) - layout.getLineTop(i), p);
            y += height;
        }
    }

    private void table(List<List<String>> rows) {
        TextPaint plain = paint(10, Typeface.DEFAULT);
        TextPaint bold = paint(10, Typeface.DEFAULT_BOLD);
        int columns = rows.get(0).size();
        float[] widths = new float[columns];
        float sum = 0;
        for (int c = 0; c < columns; c++) {
            for (int r = 0; r < rows.size(); r++) {
                widths[c] = Math.max(widths[c], (r == 0 ? bold : plain).measureText(rows.get(r).get(c)) + 12);
            }
            sum += widths[c];
        }
        if (sum > WIDTH) {
            float size = 10 * WIDTH / sum;
            plain.setTextSize(size);
            bold.setTextSize(size);
            for (int c = 0; c < columns; c++) widths[c] *= WIDTH / sum;
            sum = WIDTH;
        }
        Paint rule = new Paint();
        rule.setColor(Color.GRAY);
        rule.setStrokeWidth(0.6f);
        float height = plain.getFontSpacing() + 5;
        need(height * Math.min(3, rows.size()));
        canvas.drawLine(MARGIN, y, MARGIN + sum, y, rule);
        for (int r = 0; r < rows.size(); r++) {
            need(height);
            TextPaint p = r == 0 ? bold : plain;
            float x = MARGIN;
            for (int c = 0; c < columns; c++) {
                String cell = rows.get(r).get(c);
                canvas.drawText(cell, c == 0 ? x + 4 : x + widths[c] - 6 - p.measureText(cell), y + 2 - p.ascent(), p);
                x += widths[c];
            }
            y += height;
            if (r == 0 || r == rows.size() - 1) canvas.drawLine(MARGIN, y, MARGIN + sum, y, rule);
        }
        y += 4;
    }

    private void graph(GraphSpec spec) {
        float height = (float) (WIDTH * WordReport.heightShare(spec));
        y += 4;
        need(height);
        float scale = WIDTH / GRAPH_LAYOUT;
        canvas.save();
        canvas.translate(MARGIN, y);
        // The renderer paints its background over the whole canvas, here a page with text on it.
        canvas.clipRect(0, 0, WIDTH, height);
        canvas.scale(scale, scale);
        GraphRenderer.render(spec, new CanvasGraphSurface(canvas, true), palette.apply(spec), GRAPH_LAYOUT, height / scale);
        canvas.restore();
        y += height + 6;
    }
}
