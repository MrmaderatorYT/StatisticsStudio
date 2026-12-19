package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.project.ProjectArchive;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** import/export excel, import spss/json, esttab html/rtf, putdocx and project backup. */
public class DataIoCommandsTest extends CommandTestBase {

    private static double sum(Series s) {
        double t = 0;
        for (int i = 0; i < s.size(); i++) t += s.getDouble(i);
        return t;
    }

    // ---------------------------------------------------------------- Excel

    @Test
    public void exportThenImportExcelRoundTripsAuto() {
        double priceSum = sum(df().getColumn("price"));
        // The bundled auto.csv has 75 cars costing 455,457 in total.
        assertEquals(455457.0, priceSum, 1e-6);
        run("export excel using auto.xlsx, firstrow(variables) replace");
        assertNoErrors();
        run("import excel using auto.xlsx, firstrow clear");
        assertNoErrors();
        assertEquals(75, df().getRowCount());
        assertEquals(priceSum, sum(df().getColumn("price")), 1e-6);
        assertFalse(df().getColumn("make").isNumeric());
        assertTrue(df().getColumn("mpg").isNumeric());
        assertTrue(allOutput().contains("75 obs"));
    }

    @Test
    public void exportExcelHonoursVarlistAndIf() {
        run("export excel make price using sub.xlsx if price > 10000, firstrow(variables) replace");
        assertNoErrors();
        run("import excel sub.xlsx, firstrow clear");
        assertNoErrors();
        assertEquals(2, df().getColumnCount());
        // The bundled auto.csv has 9 cars priced above $10,000.
        assertEquals(9, df().getRowCount());
    }

    @Test
    public void importExcelSharedStringsDatesAndCellrange() throws IOException {
        File f = new File(tempDir(), "hand.xlsx");
        Map<String, String> parts = new HashMap<>();
        parts.put("[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>");
        parts.put("xl/workbook.xml", "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>"
                + "<sheet name=\"Intro\" sheetId=\"1\" r:id=\"rId1\"/><sheet name=\"Data\" sheetId=\"2\" r:id=\"rId2\"/>"
                + "</sheets></workbook>");
        parts.put("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"x\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"x\" Target=\"worksheets/sheet2.xml\"/></Relationships>");
        parts.put("xl/sharedStrings.xml", "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<si><t>Name</t></si><si><t>Born</t></si><si><r><t>Ann</t></r><r><t>a</t></r></si><si><t>Bob</t></si>"
                + "<si><t>Score x</t></si></sst>");
        parts.put("xl/styles.xml", "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<numFmts><numFmt numFmtId=\"164\" formatCode=\"dd/mm/yyyy\"/></numFmts>"
                + "<cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"164\"/></cellXfs></styleSheet>");
        parts.put("xl/worksheets/sheet1.xml", "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData/></worksheet>");
        // Data sits at B2:D4 with a title in A1 that cellrange must skip.
        parts.put("xl/worksheets/sheet2.xml", "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
                + "<row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>Title</t></is></c></row>"
                + "<row r=\"2\"><c r=\"B2\" t=\"s\"><v>0</v></c><c r=\"C2\" t=\"s\"><v>1</v></c><c r=\"D2\" t=\"s\"><v>4</v></c></row>"
                // 21916 is 01jan1960 in Excel's 1900 system, i.e. Stata date 0.
                + "<row r=\"3\"><c r=\"B3\" t=\"s\"><v>2</v></c><c r=\"C3\" s=\"1\"><v>21916</v></c><c r=\"D3\"><v>1.5</v></c></row>"
                + "<row r=\"4\"><c r=\"B4\" t=\"s\"><v>3</v></c><c r=\"C4\" s=\"1\"><v>45658</v></c><c r=\"D4\" t=\"e\"><v>#DIV/0!</v></c></row>"
                + "</sheetData></worksheet>");
        writeZip(f, parts);

        run("import excel using hand.xlsx, sheet(\"Data\") cellrange(B2:D4) firstrow clear");
        assertNoErrors();
        DataFrame d = df();
        assertEquals(3, d.getColumnCount());
        assertEquals(2, d.getRowCount());
        assertEquals("Anna", d.getColumn("Name").getString(0));
        Series born = d.getColumn("Born");
        assertEquals("%td", born.getMeta().getFormat());
        assertEquals(0.0, born.getDouble(0), 0);
        // 01jan2025 = Stata day 23742 (td(01jan2025)).
        assertEquals(23742.0, born.getDouble(1), 0);
        Series score = d.getColumn("Score_x");
        assertEquals("Score x", score.getMeta().getLabel());
        assertEquals(1.5, score.getDouble(0), 0);
        assertTrue(StatMissingValue.isMissing(score.getDouble(1)) || Double.isNaN(score.getDouble(1)));

        clearMessages();
        run("import excel using hand.xlsx, describe");
        assertTrue(allOutput().contains("Intro") && allOutput().contains("Data"));
    }

    @Test
    public void importExcelMissingFileIsR601() {
        run("import excel using nope.xlsx, clear");
        assertErrorContains("r(601)");
    }

    // ---------------------------------------------------------------- SPSS

    @Test
    public void importSpssCompressedWithLabels() throws IOException {
        File f = new File(tempDir(), "test.sav");
        Files.write(f.toPath(), buildSav());
        run("import spss using test.sav, clear");
        assertNoErrors();
        DataFrame d = df();
        assertEquals(3, d.getRowCount());
        assertEquals(3, d.getColumnCount());
        Series income = d.getColumn("household_income");
        assertEquals("Annual income", income.getMeta().getLabel());
        assertEquals(1500.5, income.getDouble(0), 0);
        assertEquals(3.0, income.getDouble(1), 0); // bytecode 103 - bias 100
        assertTrue(Double.isNaN(income.getDouble(2)));
        Series sex = d.getColumn("SEX");
        assertEquals("Male", sex.getString(0));
        assertEquals(2.0, sex.getDouble(1), 0);
        // 9 is declared user-missing -> .a
        assertEquals(".a", StatMissingValue.format(sex.getDouble(2)));
        Series city = d.getColumn("CITY");
        assertEquals("Kyiv", city.getString(0));
        assertEquals("Lviv-Center", city.getString(1));
        assertEquals("", city.getString(2));
    }

    @Test
    public void importSpssRejectsNonSav() throws IOException {
        writeText(new File(tempDir(), "bad.sav"), "hello world, not spss");
        run("import spss bad.sav, clear");
        assertErrorContains("not an SPSS system file");
    }

    /** A little-endian, bytecode-compressed .sav with 3 vars (numeric, labelled numeric, A16). */
    private static byte[] buildSav() {
        ByteBuffer b = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        b.put("$FL2".getBytes(StandardCharsets.US_ASCII));
        b.put(pad("@(#) SPSS DATA FILE test", 60));
        b.putInt(2).putInt(4).putInt(1).putInt(0).putInt(3).putDouble(100.0);
        b.put(pad("01 Jan 25", 9)).put(pad("10:00:00", 8)).put(pad("", 64)).put(new byte[3]);
        // var 1: INCOME numeric with a label
        b.putInt(2).putInt(0).putInt(1).putInt(0).putInt(0x050802).putInt(0x050802).put(pad("INCOME", 8));
        byte[] lab = "Annual income".getBytes(StandardCharsets.US_ASCII);
        b.putInt(lab.length).put(lab).put(new byte[(4 - lab.length % 4) % 4]);
        // var 2: SEX numeric with one discrete missing value 9
        b.putInt(2).putInt(0).putInt(0).putInt(1).putInt(0x050200).putInt(0x050200).put(pad("SEX", 8)).putDouble(9);
        // var 3: CITY A16 -> 2 slots (one continuation)
        b.putInt(2).putInt(16).putInt(0).putInt(0).putInt(0x011000).putInt(0x011000).put(pad("CITY", 8));
        b.putInt(2).putInt(-1).putInt(0).putInt(0).putInt(0).putInt(0).put(pad("", 8));
        // value labels for SEX (dictionary index 2)
        b.putInt(3).putInt(2);
        b.putDouble(1).put((byte) 4).put(pad("Male", 7));
        b.putDouble(2).put((byte) 6).put(pad("Female", 7));
        b.putInt(4).putInt(1).putInt(2);
        // long names
        byte[] ln = "INCOME=household_income\tSEX=SEX\tCITY=CITY".getBytes(StandardCharsets.US_ASCII);
        b.putInt(7).putInt(13).putInt(1).putInt(ln.length).put(ln);
        b.putInt(999).putInt(0);
        // Cases (4 slots each). Case 1: 1500.5 (raw), 1, "Kyiv    ", spaces
        b.put(new byte[]{(byte) 253, 101, (byte) 253, (byte) 254, 103, 102, (byte) 253, (byte) 253});
        b.putDouble(1500.5);
        b.put(pad("Kyiv", 8));
        // case 2: 3, 2, "Lviv-Cen", "ter     " ; case 3 starts: sysmis, 9
        b.put(pad("Lviv-Cen", 8));
        b.put(pad("ter", 8));
        b.put(new byte[]{(byte) 255, 109, (byte) 254, (byte) 254, (byte) 252, 0, 0, 0});
        byte[] out = new byte[b.position()];
        b.flip();
        b.get(out);
        return out;
    }

    private static byte[] pad(String s, int n) {
        byte[] out = new byte[n];
        java.util.Arrays.fill(out, (byte) ' ');
        byte[] src = s.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(src, 0, out, 0, Math.min(n, src.length));
        return out;
    }

    // ---------------------------------------------------------------- JSON

    @Test
    public void importJsonArrayOfObjects() throws IOException {
        writeText(new File(tempDir(), "r.json"), "{\"meta\":{\"n\":3},\"data\":["
                + "{\"id\":1,\"name\":\"Ann\",\"ok\":true,\"geo\":{\"lat\":50.45}},"
                + "{\"id\":2,\"name\":\"Bo\\\"b\",\"ok\":false,\"tags\":[1,2]},"
                + "{\"id\":3,\"name\":null,\"geo\":{\"lat\":49.84}}]}");
        run("import json using r.json, clear");
        assertNoErrors();
        DataFrame d = df();
        assertEquals(3, d.getRowCount());
        assertEquals(6.0, sum(d.getColumn("id")), 0);
        assertEquals("Bo\"b", d.getColumn("name").getString(1));
        assertEquals(1.0, d.getColumn("ok").getDouble(0), 0);
        assertEquals(49.84, d.getColumn("geo_lat").getDouble(2), 1e-12);
        assertEquals("[1,2]", d.getColumn("tags").getString(1));
    }

    @Test
    public void importJsonRequiresClear() throws IOException {
        writeText(new File(tempDir(), "r.json"), "[{\"a\":1}]");
        run("import json r.json");
        assertErrorContains("r(4)");
    }

    // ---------------------------------------------------------------- esttab / putdocx

    @Test
    public void esttabWritesHtmlAndRtf() throws IOException {
        runAll("regress price mpg weight", "estimates store m1", "regress price mpg", "estimates store m2");
        run("esttab m1 m2 using t.html, replace title(\"Price\")");
        run("esttab m1 m2 using t.rtf, replace");
        assertNoErrors();
        String html = new String(Files.readAllBytes(new File(tempDir(), "t.html").toPath()), StandardCharsets.UTF_8);
        // Bundled auto.csv (75 obs): regress price mpg weight -> weight 1.979 (se 0.624),
        // mpg -12.123 (se 85.012), _cons 329.733; the same numbers esttab prints on screen.
        assertTrue(html, html.contains("<td>1.979***</td>"));
        assertTrue(html.contains("(0.624)"));
        assertTrue(html.contains("<caption>Price</caption>"));
        assertTrue(html.contains("<td>75</td>"));
        String rtf = new String(Files.readAllBytes(new File(tempDir(), "t.rtf").toPath()), StandardCharsets.UTF_8);
        assertTrue(rtf.startsWith("{\\rtf1"));
        assertTrue(rtf.contains("329.733"));
    }

    @Test
    public void putdocxBuildsValidDocument() throws IOException {
        runAll("putdocx begin",
                "putdocx paragraph, style(Heading1)",
                "putdocx text (\"Price & weight\"), bold",
                "regress price mpg weight",
                "putdocx table t1 = etable",
                "putdocx table t2 = data(make price)",
                "putdocx save report.docx, replace");
        assertNoErrors();
        Map<String, String> parts = readZip(new File(tempDir(), "report.docx"));
        assertTrue(parts.containsKey("[Content_Types].xml"));
        assertTrue(parts.containsKey("word/styles.xml"));
        String doc = parts.get("word/document.xml");
        assertTrue(doc.contains("Price &amp; weight"));
        assertTrue(doc.contains("<w:b/>"));
        assertTrue(doc.contains("Heading1"));
        assertTrue(doc, doc.contains("-12.12342"));
        assertTrue(doc.contains("AMC Concord"));

        clearMessages();
        run("putdocx text (\"x\")");
        assertErrorContains("putdocx begin");
    }

    // ---------------------------------------------------------------- backup

    @Test
    public void projectArchiveRoundTrip() throws IOException {
        File root = new File(tempDir(), "root");
        File proj = new File(root, "Thesis");
        new File(proj, "do").mkdirs();
        writeText(new File(proj, "do/main.do"), "sysuse auto\nregress price mpg\n");
        writeText(new File(proj, "notes.txt"), "hello");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        assertEquals(2, ProjectArchive.backup(proj, bos));

        File restored = ProjectArchive.restore(new ByteArrayInputStream(bos.toByteArray()), root, "x");
        assertEquals("Thesis (2)", restored.getName());
        assertEquals("hello", new String(Files.readAllBytes(new File(restored, "notes.txt").toPath()), StandardCharsets.UTF_8));
        assertTrue(new File(restored, "do/main.do").exists());
        File[] hidden = root.listFiles(File::isHidden);
        assertEquals(0, hidden == null ? 0 : hidden.length);
    }

    @Test(expected = IOException.class)
    public void projectArchiveRejectsZipSlip() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            z.putNextEntry(new ZipEntry("../evil.txt"));
            z.write(1);
            z.closeEntry();
        }
        File root = new File(tempDir(), "root2");
        root.mkdirs();
        ProjectArchive.restore(new ByteArrayInputStream(bos.toByteArray()), root, "x");
    }

    // ---------------------------------------------------------------- helpers

    private static void writeZip(File f, Map<String, String> parts) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            for (Map.Entry<String, String> e : parts.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
    }

    private static Map<String, String> readZip(File f) throws IOException {
        Map<String, String> out = new HashMap<>();
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(f))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = z.read(buf)) > 0) bos.write(buf, 0, n);
                out.put(e.getName(), bos.toString("UTF-8"));
            }
        }
        return out;
    }
}
