package com.ccs.statisticstudio.data;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Reads and writes Office Open XML spreadsheets (.xlsx) with nothing but the JDK's zip
 * and DOM parsers.
 *
 * <p>Reading understands the shared-string table, inline strings, booleans, error cells,
 * the workbook's 1900/1904 date system and the number formats in {@code styles.xml}, so a
 * cell formatted as a date arrives as a Stata date ({@code %td}, days since 01jan1960) or
 * datetime ({@code %tc}, milliseconds since 01jan1960 00:00).
 */
public final class XlsxIO {

    /** Days between Excel's 1900-system day 0 (30dec1899) and 01jan1960. */
    public static final int EXCEL_1900_TO_STATA = 21916;
    /** Days between Excel's 1904-system day 0 (01jan1904) and 01jan1960. */
    public static final int EXCEL_1904_TO_STATA = 20454;

    private XlsxIO() {
    }

    /** Options for {@link #read}. */
    public static class ReadOptions {
        public String sheet;          // null = first sheet
        public boolean firstRow;      // first row holds variable names
        public String cellRange;      // e.g. "A1:D20" or "B3:" ; null = whole sheet
        public boolean allString;     // allstring option
        public String caseMode = "preserve"; // preserve | lower | upper
    }

    /** One parsed cell. */
    private static final class Cell {
        final Object value; // Double or String
        final boolean date;

        Cell(Object value, boolean date) {
            this.value = value;
            this.date = date;
        }
    }

    // =====================================================================
    // Reading
    // =====================================================================

    /** Lists the sheet names of a workbook, in workbook order. */
    public static List<String> sheetNames(File file) throws IOException {
        Map<String, byte[]> parts = unzip(file);
        List<String> names = new ArrayList<>();
        for (String[] s : sheets(parts)) names.add(s[0]);
        return names;
    }

    public static DataFrame read(File file, ReadOptions opts, String datasetName) throws IOException {
        Map<String, byte[]> parts = unzip(file);
        if (!parts.containsKey("xl/workbook.xml")) {
            throw new IOException("file is not a valid .xlsx workbook");
        }
        List<String[]> sheets = sheets(parts);
        if (sheets.isEmpty()) throw new IOException("workbook contains no worksheets");

        String[] chosen = null;
        if (opts.sheet == null) {
            chosen = sheets.get(0);
        } else {
            for (String[] s : sheets) {
                if (s[0].equals(opts.sheet)) chosen = s;
            }
            if (chosen == null) {
                for (String[] s : sheets) {
                    if (s[0].equalsIgnoreCase(opts.sheet)) chosen = s;
                }
            }
            if (chosen == null) throw new IOException("worksheet " + opts.sheet + " not found");
        }
        byte[] sheetXml = parts.get(chosen[1]);
        if (sheetXml == null) throw new IOException("worksheet part " + chosen[1] + " missing");

        Document wb = parse(parts.get("xl/workbook.xml"));
        boolean date1904 = false;
        NodeList pr = wb.getElementsByTagNameNS("*", "workbookPr");
        if (pr.getLength() > 0) {
            String v = ((Element) pr.item(0)).getAttribute("date1904");
            date1904 = "1".equals(v) || "true".equalsIgnoreCase(v);
        }

        List<String> shared = sharedStrings(parts.get("xl/sharedStrings.xml"));
        boolean[] dateStyles = dateStyles(parts.get("xl/styles.xml"));

        // Grid: row -> (col -> cell), both 0-based.
        TreeMap<Integer, TreeMap<Integer, Cell>> grid = new TreeMap<>();
        Document doc = parse(sheetXml);
        NodeList rows = doc.getElementsByTagNameNS("*", "row");
        int implicitRow = 0;
        for (int i = 0; i < rows.getLength(); i++) {
            Element row = (Element) rows.item(i);
            String rAttr = row.getAttribute("r");
            int rowIdx = rAttr.isEmpty() ? implicitRow : Integer.parseInt(rAttr) - 1;
            implicitRow = rowIdx + 1;
            int implicitCol = 0;
            NodeList cells = row.getElementsByTagNameNS("*", "c");
            for (int j = 0; j < cells.getLength(); j++) {
                Element c = (Element) cells.item(j);
                String ref = c.getAttribute("r");
                int colIdx = ref.isEmpty() ? implicitCol : colIndex(ref);
                implicitCol = colIdx + 1;
                Cell cell = readCell(c, shared, dateStyles);
                if (cell != null) grid.computeIfAbsent(rowIdx, k -> new TreeMap<>()).put(colIdx, cell);
            }
        }

        // Range restriction.
        int r0 = 0, c0 = 0, r1 = Integer.MAX_VALUE, c1 = Integer.MAX_VALUE;
        if (opts.cellRange != null && !opts.cellRange.trim().isEmpty()) {
            String range = opts.cellRange.trim().toUpperCase(Locale.US);
            String[] ends = range.split(":", -1);
            if (!ends[0].isEmpty()) {
                int[] a = cellRef(ends[0]);
                r0 = a[0];
                c0 = a[1];
            }
            if (ends.length > 1 && !ends[1].isEmpty()) {
                int[] b = cellRef(ends[1]);
                r1 = b[0];
                c1 = b[1];
            }
        }
        int minCol = Integer.MAX_VALUE, maxCol = -1, minRow = Integer.MAX_VALUE, maxRow = -1;
        for (Map.Entry<Integer, TreeMap<Integer, Cell>> e : grid.entrySet()) {
            int r = e.getKey();
            if (r < r0 || r > r1) continue;
            for (int c : e.getValue().keySet()) {
                if (c < c0 || c > c1) continue;
                minCol = Math.min(minCol, c);
                maxCol = Math.max(maxCol, c);
                minRow = Math.min(minRow, r);
                maxRow = Math.max(maxRow, r);
            }
        }
        if (opts.cellRange != null) {
            // An explicit range starts where the user said, even over blank cells.
            if (r0 > 0 || c0 > 0) {
                minRow = r0;
                minCol = c0;
            }
            if (r1 != Integer.MAX_VALUE) maxRow = r1;
            if (c1 != Integer.MAX_VALUE) maxCol = c1;
        } else {
            // Stata starts at A1-row/col of the used range of the sheet.
            if (maxRow >= 0) minRow = Math.min(minRow, grid.firstKey());
        }

        DataFrame df = new DataFrame(datasetName);
        if (maxCol < 0) return df;

        int firstData = opts.firstRow ? minRow + 1 : minRow;
        int nRows = Math.max(0, maxRow - firstData + 1);
        Set<String> used = new HashSet<>();
        for (int c = minCol; c <= maxCol; c++) {
            String name = columnLetters(c);
            String label = "";
            if (opts.firstRow) {
                Cell h = get(grid, minRow, c);
                if (h != null) {
                    label = h.value instanceof Double ? fmtNumber((Double) h.value) : (String) h.value;
                    if (!label.trim().isEmpty()) name = toVarName(label, opts.caseMode);
                }
            }
            if (opts.caseMode.equals("lower")) name = name.toLowerCase(Locale.US);
            name = unique(name, used);

            boolean numeric = !opts.allString;
            boolean anyDate = false;
            boolean fractionalDate = false;
            boolean any = false;
            for (int r = firstData; r <= maxRow && numeric; r++) {
                Cell cell = get(grid, r, c);
                if (cell == null) continue;
                if (cell.value instanceof String) {
                    if (((String) cell.value).isEmpty()) continue;
                    numeric = false;
                } else {
                    any = true;
                    if (cell.date) {
                        anyDate = true;
                        double v = (Double) cell.value;
                        if (Math.abs(v - Math.rint(v)) > 1e-9) fractionalDate = true;
                    }
                }
            }
            // Skip columns that are entirely empty in the data area (and have no header).
            boolean anyCell = false;
            for (int r = firstData; r <= maxRow; r++) {
                if (get(grid, r, c) != null) {
                    anyCell = true;
                    break;
                }
            }
            if (!anyCell && label.trim().isEmpty() && opts.cellRange == null) {
                used.remove(name);
                continue;
            }
            if (!any && !anyCell) numeric = true;

            Series s;
            if (numeric) {
                VariableMeta meta = new VariableMeta(name, ColumnType.NUMERIC);
                double[] data = new double[nRows];
                int offset = date1904 ? EXCEL_1904_TO_STATA : EXCEL_1900_TO_STATA;
                for (int r = 0; r < nRows; r++) {
                    Cell cell = get(grid, firstData + r, c);
                    if (cell == null || !(cell.value instanceof Double)) {
                        data[r] = StatMissingValue.SYSTEM;
                        continue;
                    }
                    double v = (Double) cell.value;
                    if (anyDate && cell.date) {
                        v = fractionalDate ? Math.rint((v - offset) * 86400000.0) : v - offset;
                    }
                    data[r] = v;
                }
                if (anyDate) meta.setFormat(fractionalDate ? "%tc" : "%td");
                s = new Series(meta, data);
            } else {
                VariableMeta meta = new VariableMeta(name, ColumnType.STRING);
                List<String> data = new ArrayList<>(nRows);
                for (int r = 0; r < nRows; r++) {
                    Cell cell = get(grid, firstData + r, c);
                    if (cell == null) data.add("");
                    else if (cell.value instanceof Double) data.add(fmtNumber((Double) cell.value));
                    else data.add((String) cell.value);
                }
                s = new Series(meta, data);
            }
            if (opts.firstRow && !label.isEmpty() && !label.equals(name)) s.getMeta().setLabel(label);
            df.addColumn(s);
        }
        return df;
    }

    private static Cell get(Map<Integer, TreeMap<Integer, Cell>> grid, int r, int c) {
        TreeMap<Integer, Cell> row = grid.get(r);
        return row == null ? null : row.get(c);
    }

    private static Cell readCell(Element c, List<String> shared, boolean[] dateStyles) {
        String t = c.getAttribute("t");
        String v = childText(c, "v");
        if ("inlineStr".equals(t)) {
            NodeList is = c.getElementsByTagNameNS("*", "is");
            return new Cell(is.getLength() > 0 ? richText((Element) is.item(0)) : "", false);
        }
        if (v == null) return null;
        switch (t) {
            case "s": {
                int idx = Integer.parseInt(v.trim());
                return new Cell(idx >= 0 && idx < shared.size() ? shared.get(idx) : "", false);
            }
            case "str":
                return new Cell(v, false);
            case "b":
                return new Cell("1".equals(v.trim()) ? 1.0 : 0.0, false);
            case "e":
                return null; // #DIV/0! etc. become missing
            default: {
                double d;
                try {
                    d = Double.parseDouble(v.trim());
                } catch (NumberFormatException e) {
                    return new Cell(v, false);
                }
                boolean date = false;
                String s = c.getAttribute("s");
                if (!s.isEmpty()) {
                    int si = Integer.parseInt(s);
                    date = si >= 0 && si < dateStyles.length && dateStyles[si];
                }
                return new Cell(d, date);
            }
        }
    }

    private static List<String[]> sheets(Map<String, byte[]> parts) throws IOException {
        Document wb = parse(parts.get("xl/workbook.xml"));
        Map<String, String> rels = new HashMap<>();
        byte[] relBytes = parts.get("xl/_rels/workbook.xml.rels");
        if (relBytes != null) {
            NodeList rl = parse(relBytes).getElementsByTagNameNS("*", "Relationship");
            for (int i = 0; i < rl.getLength(); i++) {
                Element r = (Element) rl.item(i);
                String target = r.getAttribute("Target");
                if (target.startsWith("/")) target = target.substring(1);
                else target = "xl/" + target;
                rels.put(r.getAttribute("Id"), target);
            }
        }
        List<String[]> out = new ArrayList<>();
        NodeList sl = wb.getElementsByTagNameNS("*", "sheet");
        for (int i = 0; i < sl.getLength(); i++) {
            Element s = (Element) sl.item(i);
            String rid = s.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id");
            if (rid.isEmpty()) rid = s.getAttribute("r:id");
            String target = rels.get(rid);
            if (target == null) target = "xl/worksheets/sheet" + (i + 1) + ".xml";
            out.add(new String[]{s.getAttribute("name"), target});
        }
        return out;
    }

    private static List<String> sharedStrings(byte[] xml) throws IOException {
        List<String> out = new ArrayList<>();
        if (xml == null) return out;
        NodeList si = parse(xml).getElementsByTagNameNS("*", "si");
        for (int i = 0; i < si.getLength(); i++) out.add(richText((Element) si.item(i)));
        return out;
    }

    /** Concatenates the {@code <t>} runs of a string item, skipping phonetic runs. */
    private static String richText(Element e) {
        StringBuilder sb = new StringBuilder();
        NodeList ts = e.getElementsByTagNameNS("*", "t");
        for (int i = 0; i < ts.getLength(); i++) {
            Node t = ts.item(i);
            Node p = t.getParentNode();
            if (p != null && "rPh".equals(p.getLocalName())) continue;
            sb.append(t.getTextContent());
        }
        return sb.toString();
    }

    /** For each cellXfs entry, whether its number format displays a date. */
    private static boolean[] dateStyles(byte[] xml) throws IOException {
        if (xml == null) return new boolean[0];
        Document doc = parse(xml);
        Map<Integer, String> custom = new HashMap<>();
        NodeList fmts = doc.getElementsByTagNameNS("*", "numFmt");
        for (int i = 0; i < fmts.getLength(); i++) {
            Element f = (Element) fmts.item(i);
            try {
                custom.put(Integer.parseInt(f.getAttribute("numFmtId")), f.getAttribute("formatCode"));
            } catch (NumberFormatException ignored) {
                // malformed id: ignore
            }
        }
        NodeList xfsParent = doc.getElementsByTagNameNS("*", "cellXfs");
        if (xfsParent.getLength() == 0) return new boolean[0];
        List<Boolean> flags = new ArrayList<>();
        NodeList kids = xfsParent.item(0).getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            Node n = kids.item(i);
            if (n.getNodeType() != Node.ELEMENT_NODE || !"xf".equals(n.getLocalName())) continue;
            String id = ((Element) n).getAttribute("numFmtId");
            int fid = id.isEmpty() ? 0 : Integer.parseInt(id);
            flags.add(isDateFormat(fid, custom.get(fid)));
        }
        boolean[] out = new boolean[flags.size()];
        for (int i = 0; i < out.length; i++) out[i] = flags.get(i);
        return out;
    }

    static boolean isDateFormat(int id, String code) {
        if ((id >= 14 && id <= 22) || (id >= 45 && id <= 47) || (id >= 27 && id <= 36) || (id >= 50 && id <= 58)) {
            return true;
        }
        if (code == null) return false;
        // Remove quoted literals, escaped chars and [..] sections (colours, locales).
        String c = code.replaceAll("\"[^\"]*\"", "").replaceAll("\\\\.", "")
                .replaceAll("\\[[^\\]]*\\]", "").toLowerCase(Locale.US);
        if (c.contains("general")) return false;
        return c.matches(".*[dmyhs].*");
    }

    // =====================================================================
    // Writing
    // =====================================================================

    /** Options for {@link #write}. */
    public static class WriteOptions {
        public String sheet = "Sheet1";
        public boolean firstRowVarNames;
        public boolean firstRowVarLabels;
        public boolean useValueLabels = true;
    }

    public static void write(DataFrame df, List<String> vars, int[] rows, File file, WriteOptions opts)
            throws IOException {
        try (OutputStream os = new FileOutputStream(file); ZipOutputStream zip = new ZipOutputStream(os)) {
            put(zip, "[Content_Types].xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                            + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                            + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                            + "</Types>");
            put(zip, "_rels/.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                            + "</Relationships>");
            put(zip, "xl/workbook.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                            + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                            + "<sheets><sheet name=\"" + xml(opts.sheet) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                            + "</workbook>");
            put(zip, "xl/_rels/workbook.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                            + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                            + "</Relationships>");
            // Style 0 = General, 1 = date (numFmt 14), 2 = date-time (numFmt 22).
            put(zip, "xl/styles.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                            + "<fonts count=\"1\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
                            + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
                            + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                            + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                            + "<cellXfs count=\"3\">"
                            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                            + "<xf numFmtId=\"14\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                            + "<xf numFmtId=\"22\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                            + "</cellXfs>"
                            + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
                            + "</styleSheet>");

            StringBuilder sb = new StringBuilder();
            sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
                    .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
            int rowNo = 1;
            if (opts.firstRowVarNames || opts.firstRowVarLabels) {
                sb.append("<row r=\"1\">");
                for (int c = 0; c < vars.size(); c++) {
                    Series s = df.getColumn(vars.get(c));
                    String h = s.getName();
                    if (opts.firstRowVarLabels && s.getMeta().getLabel() != null && !s.getMeta().getLabel().isEmpty()) {
                        h = s.getMeta().getLabel();
                    }
                    inlineStr(sb, columnLetters(c) + "1", h);
                }
                sb.append("</row>");
                rowNo++;
            }
            for (int r : rows) {
                sb.append("<row r=\"").append(rowNo).append("\">");
                for (int c = 0; c < vars.size(); c++) {
                    Series s = df.getColumn(vars.get(c));
                    String ref = columnLetters(c) + rowNo;
                    if (s.isNumeric()) {
                        double v = s.getDouble(r);
                        if (StatMissingValue.isMissing(v) || Double.isNaN(v)) continue;
                        String vl = opts.useValueLabels ? s.getMeta().getLabelForValue(v) : null;
                        if (vl != null) {
                            inlineStr(sb, ref, vl);
                            continue;
                        }
                        String fmt = s.getMeta().getFormat();
                        int style = 0;
                        if (fmt != null && fmt.startsWith("%td")) {
                            v = v + EXCEL_1900_TO_STATA;
                            style = 1;
                        } else if (fmt != null && (fmt.startsWith("%tc") || fmt.startsWith("%tC"))) {
                            v = v / 86400000.0 + EXCEL_1900_TO_STATA;
                            style = 2;
                        }
                        sb.append("<c r=\"").append(ref).append('"');
                        if (style > 0) sb.append(" s=\"").append(style).append('"');
                        sb.append("><v>").append(fmtNumber(v)).append("</v></c>");
                    } else {
                        String str = s.getString(r);
                        if (str == null || str.isEmpty()) continue;
                        inlineStr(sb, ref, str);
                    }
                }
                sb.append("</row>");
                rowNo++;
            }
            sb.append("</sheetData></worksheet>");
            put(zip, "xl/worksheets/sheet1.xml", sb.toString());
        }
    }

    private static void inlineStr(StringBuilder sb, String ref, String text) {
        sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                .append(xml(text)).append("</t></is></c>");
    }

    // =====================================================================
    // Helpers (shared with the other OOXML writers in this package)
    // =====================================================================

    static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    public static String xml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                default:
                    if (ch < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') continue;
                    sb.append(ch);
            }
        }
        return sb.toString();
    }

    static Map<String, byte[]> unzip(File file) throws IOException {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        try (InputStream in = new FileInputStream(file); ZipInputStream zin = new ZipInputStream(in)) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                int n;
                while ((n = zin.read(buf)) > 0) bos.write(buf, 0, n);
                String name = e.getName();
                if (name.startsWith("/")) name = name.substring(1);
                parts.put(name, bos.toByteArray());
            }
        }
        if (parts.isEmpty()) throw new IOException("file is not a zip-based Office document");
        return parts;
    }

    static Document parse(byte[] bytes) throws IOException {
        if (bytes == null) throw new IOException("missing workbook part");
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            try {
                f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            } catch (Exception ignored) {
                // not supported by every parser
            }
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            return b.parse(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("malformed XML in workbook: " + e.getMessage(), e);
        }
    }

    private static String childText(Element e, String local) {
        NodeList kids = e.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            Node n = kids.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE && local.equals(n.getLocalName())) return n.getTextContent();
        }
        return null;
    }

    /** "C12" -> {row 11, col 2}. */
    static int[] cellRef(String ref) {
        int i = 0;
        while (i < ref.length() && Character.isLetter(ref.charAt(i))) i++;
        int col = i == 0 ? 0 : colIndex(ref.substring(0, i));
        int row = i < ref.length() ? Integer.parseInt(ref.substring(i)) - 1 : 0;
        return new int[]{row, col};
    }

    /** Column index (0-based) from the letters at the start of a cell reference. */
    static int colIndex(String ref) {
        int col = 0;
        for (int i = 0; i < ref.length(); i++) {
            char ch = Character.toUpperCase(ref.charAt(i));
            if (ch < 'A' || ch > 'Z') break;
            col = col * 26 + (ch - 'A' + 1);
        }
        return col - 1;
    }

    public static String columnLetters(int col) {
        StringBuilder sb = new StringBuilder();
        int c = col + 1;
        while (c > 0) {
            int rem = (c - 1) % 26;
            sb.insert(0, (char) ('A' + rem));
            c = (c - 1) / 26;
        }
        return sb.toString();
    }

    static String fmtNumber(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        String s = Double.toString(v);
        return s;
    }

    /** Turns arbitrary header text into a valid Stata name (max 32 chars). */
    public static String toVarName(String text, String caseMode) {
        String s = text.trim().replaceAll("[^A-Za-z0-9_]", "_");
        if (s.isEmpty()) s = "var";
        if (Character.isDigit(s.charAt(0))) s = "_" + s;
        if (s.length() > 32) s = s.substring(0, 32);
        if ("lower".equals(caseMode)) s = s.toLowerCase(Locale.US);
        else if ("upper".equals(caseMode)) s = s.toUpperCase(Locale.US);
        return s;
    }

    public static String unique(String name, Set<String> used) {
        String candidate = name;
        int k = 1;
        while (used.contains(candidate.toLowerCase(Locale.US))) {
            String suffix = String.valueOf(++k);
            String base = name.length() + suffix.length() > 32 ? name.substring(0, 32 - suffix.length()) : name;
            candidate = base + suffix;
        }
        used.add(candidate.toLowerCase(Locale.US));
        return candidate;
    }
}
