package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.data.DtaReader;
import com.ccs.statisticstudio.data.DtaWriter;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

/**
 * Round-trips a dataset through the release 118 writer and the memory-mapped reader,
 * which exercises the header, the section map, every numeric storage width, fixed-width
 * strings, extended missing values and value labels in one pass.
 */
public class DtaRoundTripTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private DataFrame buildFixture() {
        DataFrame df = new DataFrame("roundtrip");
        df.getProperties().setLabel("Round-trip fixture");

        // byte range
        Series small = new Series(new VariableMeta("small", ColumnType.INTEGER), 4);
        small.addDouble(1);
        small.addDouble(-5);
        small.addDouble(100);
        small.addDouble(StatMissingValue.SYSTEM);
        df.addColumn(small);

        // long range, forcing the wider integer storage type
        Series big = new Series(new VariableMeta("big", ColumnType.INTEGER), 4);
        big.addDouble(70000);
        big.addDouble(-70000);
        big.addDouble(2000000000L);
        big.addDouble(StatMissingValue.of(0)); // .a
        df.addColumn(big);

        // fractional values, forcing double storage
        Series price = new Series(new VariableMeta("price", "Price in USD", ColumnType.NUMERIC), 4);
        price.addDouble(3.14159);
        price.addDouble(-2.5);
        price.addDouble(1e15);
        price.addDouble(StatMissingValue.of(25)); // .z
        df.addColumn(price);

        // string column
        Series make = new Series(new VariableMeta("make", ColumnType.STRING), 4);
        make.addString("Volvo");
        make.addString("");
        make.addString("Mercedes-Benz 300");
        make.addString("Ford");
        df.addColumn(make);

        // labelled categorical
        VariableMeta originMeta = new VariableMeta("foreign", "Car origin", ColumnType.INTEGER);
        originMeta.setValueLabelName("origin");
        originMeta.addValueLabel(0, "Domestic");
        originMeta.addValueLabel(1, "Foreign");
        Series origin = new Series(originMeta, 4);
        origin.addDouble(0);
        origin.addDouble(1);
        origin.addDouble(1);
        origin.addDouble(0);
        df.addColumn(origin);

        df.setRowCount(4);
        return df;
    }

    @Test
    public void writesAndReadsBackEveryStorageType() throws Exception {
        DataFrame original = buildFixture();
        File out = new File(folder.getRoot(), "roundtrip.dta");
        DtaWriter.write(original, out);

        assertTrue("writer must produce a file", out.length() > 0);
        assertTrue("written file must be recognised as .dta", DtaReader.isDtaFile(out));

        DataFrame back = DtaReader.read(out);

        assertEquals(original.getRowCount(), back.getRowCount());
        assertEquals(original.getColumnCount(), back.getColumnCount());
        assertEquals("Round-trip fixture", back.getProperties().getLabel());

        assertEquals(1.0, back.getColumn("small").getDouble(0), 1e-9);
        assertEquals(-5.0, back.getColumn("small").getDouble(1), 1e-9);
        assertEquals(100.0, back.getColumn("small").getDouble(2), 1e-9);
        assertTrue(StatMissingValue.isMissing(back.getColumn("small").getDouble(3)));

        assertEquals(70000.0, back.getColumn("big").getDouble(0), 1e-9);
        assertEquals(-70000.0, back.getColumn("big").getDouble(1), 1e-9);
        assertEquals(2000000000.0, back.getColumn("big").getDouble(2), 1e-9);

        assertEquals(3.14159, back.getColumn("price").getDouble(0), 1e-12);
        assertEquals(-2.5, back.getColumn("price").getDouble(1), 1e-12);
        assertEquals(1e15, back.getColumn("price").getDouble(2), 1.0);

        assertEquals("Volvo", back.getColumn("make").getString(0));
        assertEquals("", back.getColumn("make").getString(1));
        assertEquals("Mercedes-Benz 300", back.getColumn("make").getString(2));
        assertEquals("Ford", back.getColumn("make").getString(3));

        assertEquals("Price in USD", back.getColumn("price").getMeta().getLabel());
    }

    @Test
    public void preservesExtendedMissingValues() throws Exception {
        DataFrame original = buildFixture();
        File out = new File(folder.getRoot(), "missing.dta");
        DtaWriter.write(original, out);
        DataFrame back = DtaReader.read(out);

        double bigMissing = back.getColumn("big").getDouble(3);
        assertTrue(StatMissingValue.isMissing(bigMissing));
        assertEquals(".a", StatMissingValue.format(bigMissing));

        double priceMissing = back.getColumn("price").getDouble(3);
        assertTrue(StatMissingValue.isMissing(priceMissing));
        assertEquals(".z", StatMissingValue.format(priceMissing));
    }

    @Test
    public void preservesValueLabels() throws Exception {
        DataFrame original = buildFixture();
        File out = new File(folder.getRoot(), "labels.dta");
        DtaWriter.write(original, out);
        DataFrame back = DtaReader.read(out);

        Series foreign = back.getColumn("foreign");
        assertEquals("Domestic", foreign.getMeta().getLabelForValue(0));
        assertEquals("Foreign", foreign.getMeta().getLabelForValue(1));
        assertEquals("Domestic", foreign.getString(0));
        assertEquals("Foreign", foreign.getString(1));
    }

    @Test
    public void promotesOverlongStringsToStrl() throws Exception {
        DataFrame df = new DataFrame("strl");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            longText.append('x');
        }
        Series notes = new Series(new VariableMeta("notes", ColumnType.STRING), 2);
        notes.addString(longText.toString());
        notes.addString("short");
        df.addColumn(notes);
        df.setRowCount(2);

        File out = new File(folder.getRoot(), "strl.dta");
        DtaWriter.write(df, out);
        DataFrame back = DtaReader.read(out);

        assertEquals(3000, back.getColumn("notes").getString(0).length());
        assertEquals("short", back.getColumn("notes").getString(1));
    }

    @Test
    public void rejectsFilesThatAreNotDta() throws Exception {
        File csv = folder.newFile("plain.csv");
        java.nio.file.Files.write(csv.toPath(), "a,b\n1,2\n".getBytes("UTF-8"));
        assertFalse(DtaReader.isDtaFile(csv));
    }
}
