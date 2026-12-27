package com.ccs.statisticstudio.ui.report;

import com.ccs.statisticstudio.data.DocxWriter;
import com.ccs.statisticstudio.graph.GraphSpec;

import java.io.File;
import java.io.IOException;

/** Writes a {@link Report} as a Word document. */
public final class WordReport {

    /** Width of the text between the margins of the page, in points. */
    private static final double TEXT_WIDTH = 451;

    /** Draws a graph as a PNG picture. */
    public interface Pictures {
        byte[] png(GraphSpec spec, int width, int height);
    }

    private WordReport() {
    }

    public static void write(Report report, File file, Pictures pictures) throws IOException {
        DocxWriter doc = new DocxWriter();
        for (Report.Block b : report.blocks) {
            switch (b.kind) {
                case TITLE: styled(doc, "Title", b.text); break;
                case HEADING: styled(doc, "Heading1", b.text); break;
                case SUBHEADING: styled(doc, "Heading3", b.text); break;
                case CAPTION:
                    doc.paragraph(null);
                    doc.text(new DocxWriter.Run(b.text, false, true, false));
                    break;
                case BULLET: doc.bullet(b.text); break;
                case CODE: doc.code(b.text, codeSize(b.text, TEXT_WIDTH, 9)); break;
                case TABLE: doc.table(b.table); break;
                case GRAPH: {
                    double share = heightShare(b.graph);
                    byte[] png = pictures.png(b.graph, 1600, (int) Math.round(1600 * share));
                    if (png != null) doc.image(png, TEXT_WIDTH, TEXT_WIDTH * share, b.text);
                    break;
                }
            }
        }
        doc.save(file);
    }

    private static void styled(DocxWriter doc, String style, String text) {
        doc.paragraph(style);
        doc.text(new DocxWriter.Run(text, false, false, false));
    }

    /** Graphs with many rows get a taller frame, as in the console. */
    static double heightShare(GraphSpec spec) {
        return spec.getPainter() != null && spec.getPainter().needsHeight() ? 0.95 : 0.62;
    }

    /** The largest size, up to {@code most}, at which the longest line fits; a character is 0.6 em wide. */
    static double codeSize(String text, double width, double most) {
        int longest = 1;
        for (String line : text.split("\n")) longest = Math.max(longest, line.length());
        return Math.max(4, Math.min(most, Math.floor(2 * width / (0.602 * longest)) / 2));
    }
}
