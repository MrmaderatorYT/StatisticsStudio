package com.ccs.statisticstudio.data;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipOutputStream;

/**
 * Builds a minimal but valid WordprocessingML (.docx) document: paragraphs with optional
 * styles (Title, Heading1-3) and bold/italic/underlined runs, and simple bordered tables.
 */
public final class DocxWriter {

    /** A run of text with character formatting. */
    public static final class Run {
        final String text;
        final boolean bold, italic, underline;

        public Run(String text, boolean bold, boolean italic, boolean underline) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
        }
    }

    private interface Block {
        void write(StringBuilder sb);
    }

    private final List<Block> blocks = new ArrayList<>();
    private List<Run> current;

    /** Starts a new paragraph; {@code style} may be null. */
    public void paragraph(String style) {
        final List<Run> runs = new ArrayList<>();
        final String st = style;
        current = runs;
        blocks.add(sb -> {
            sb.append("<w:p>");
            if (st != null && !st.isEmpty()) sb.append("<w:pPr><w:pStyle w:val=\"").append(XlsxIO.xml(st)).append("\"/></w:pPr>");
            for (Run r : runs) appendRun(sb, r);
            sb.append("</w:p>");
        });
    }

    /** Appends text to the current paragraph, starting one if none is open. */
    public void text(Run run) {
        if (current == null) paragraph(null);
        current.add(run);
    }

    public boolean hasOpenParagraph() {
        return current != null;
    }

    /** Adds a table; the first row is rendered bold as a header. */
    public void table(List<List<String>> cells) {
        current = null;
        final List<List<String>> rows = new ArrayList<>(cells);
        blocks.add(sb -> {
            sb.append("<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/><w:tblW w:w=\"0\" w:type=\"auto\"/>")
                    .append("<w:tblBorders>");
            for (String side : new String[]{"top", "left", "bottom", "right", "insideH", "insideV"}) {
                sb.append("<w:").append(side).append(" w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>");
            }
            sb.append("</w:tblBorders></w:tblPr>");
            int cols = 0;
            for (List<String> r : rows) cols = Math.max(cols, r.size());
            sb.append("<w:tblGrid>");
            for (int c = 0; c < cols; c++) sb.append("<w:gridCol/>");
            sb.append("</w:tblGrid>");
            for (int r = 0; r < rows.size(); r++) {
                sb.append("<w:tr>");
                for (int c = 0; c < cols; c++) {
                    String v = c < rows.get(r).size() ? rows.get(r).get(c) : "";
                    sb.append("<w:tc><w:tcPr><w:tcW w:w=\"0\" w:type=\"auto\"/></w:tcPr><w:p>");
                    if (c > 0) sb.append("<w:pPr><w:jc w:val=\"right\"/></w:pPr>");
                    appendRun(sb, new Run(v, r == 0, false, false));
                    sb.append("</w:p></w:tc>");
                }
                sb.append("</w:tr>");
            }
            sb.append("</w:tbl>");
        });
    }

    public int blockCount() {
        return blocks.size();
    }

    private static void appendRun(StringBuilder sb, Run r) {
        sb.append("<w:r>");
        if (r.bold || r.italic || r.underline) {
            sb.append("<w:rPr>");
            if (r.bold) sb.append("<w:b/>");
            if (r.italic) sb.append("<w:i/>");
            if (r.underline) sb.append("<w:u w:val=\"single\"/>");
            sb.append("</w:rPr>");
        }
        String[] lines = r.text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append("<w:br/>");
            sb.append("<w:t xml:space=\"preserve\">").append(XlsxIO.xml(lines[i])).append("</w:t>");
        }
        sb.append("</w:r>");
    }

    public void save(File file) throws IOException {
        StringBuilder body = new StringBuilder();
        body.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
                .append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>");
        for (Block b : blocks) b.write(body);
        body.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
                .append("<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>")
                .append("</w:sectPr></w:body></w:document>");

        try (FileOutputStream os = new FileOutputStream(file); ZipOutputStream zip = new ZipOutputStream(os)) {
            XlsxIO.put(zip, "[Content_Types].xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                            + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                            + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
                            + "</Types>");
            XlsxIO.put(zip, "_rels/.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                            + "</Relationships>");
            XlsxIO.put(zip, "word/_rels/document.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                            + "</Relationships>");
            XlsxIO.put(zip, "word/styles.xml", styles());
            XlsxIO.put(zip, "word/document.xml", body.toString());
        }
    }

    private static String styles() {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
                .append("<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">")
                .append("<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Calibri\"/>")
                .append("<w:sz w:val=\"22\"/></w:rPr></w:rPrDefault></w:docDefaults>")
                .append("<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>");
        heading(sb, "Title", "Title", 56);
        heading(sb, "Heading1", "heading 1", 32);
        heading(sb, "Heading2", "heading 2", 28);
        heading(sb, "Heading3", "heading 3", 24);
        sb.append("<w:style w:type=\"table\" w:styleId=\"TableGrid\"><w:name w:val=\"Table Grid\"/>")
                .append("<w:tblPr><w:tblCellMar><w:left w:w=\"108\" w:type=\"dxa\"/><w:right w:w=\"108\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr></w:style>")
                .append("</w:styles>");
        return sb.toString();
    }

    private static void heading(StringBuilder sb, String id, String name, int size) {
        sb.append("<w:style w:type=\"paragraph\" w:styleId=\"").append(id).append("\"><w:name w:val=\"").append(name)
                .append("\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>")
                .append("<w:pPr><w:spacing w:before=\"240\" w:after=\"120\"/></w:pPr>")
                .append("<w:rPr><w:b/><w:sz w:val=\"").append(size).append("\"/></w:rPr></w:style>");
    }
}
