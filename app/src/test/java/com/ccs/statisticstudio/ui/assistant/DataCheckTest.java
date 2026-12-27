package com.ccs.statisticstudio.ui.assistant;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.CommandTestBase;
import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.commands.ScriptRunner;
import com.ccs.statisticstudio.data.CsvManager;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Finding what is wrong with imported data, and putting it right with the proposed commands. */
public class DataCheckTest extends CommandTestBase {

    private void load(String csv) throws Exception {
        context().setActiveDataFrame(CsvManager.loadFromStream(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), "t"));
        clearMessages();
    }

    private DataCheck.Issue issue(int text, String variable) {
        for (DataCheck.Issue i : DataCheck.find(df())) {
            if (i.text == text && (variable == null || variable.equals(i.args[0]))) return i;
        }
        return null;
    }

    private void fix(DataCheck.Issue... issues) {
        ScriptRunner.run(DataCheck.script(java.util.Arrays.asList(issues)), context());
        assertNoErrors();
    }

    /** Twelve patients with everything that usually goes wrong at once. */
    private static String messy() {
        String[] city = {"Kyiv", "kyiv", "Kyiv ", "Lviv", "Lviv", "Kyiv", "LVIV", "Lviv", "n/a", "Kyiv", "Lviv", "Kyiv"};
        String[] age = {"34", "41", "999", "29", "55", "61", "999", "38", "47", "52", "33", "45"};
        StringBuilder sb = new StringBuilder("city,age,weight,salary,visit,site\n");
        for (int i = 0; i < 12; i++) {
            sb.append(city[i]).append(',').append(age[i]).append(",\"").append(60 + i).append(",5\",\"$1,").append(200 + i)
                    .append("\",").append(13 + i).append(".02.2024,A\n");
        }
        sb.append("Lviv,45,\"71,5\",\"$1,211\",24.02.2024,A\n");
        sb.append("Lviv,45,\"71,5\",\"$1,211\",24.02.2024,A\n");
        return sb.toString();
    }

    @Test
    public void putsMessyDataRight() throws Exception {
        load(messy());
        List<DataCheck.Issue> sure = new ArrayList<>();
        for (DataCheck.Issue i : DataCheck.find(df())) if (i.changes && i.sure) sure.add(i);
        fix(sure.toArray(new DataCheck.Issue[0]));

        assertTrue(df().getColumn("weight").isNumeric());
        assertEquals(60.5, df().getColumn("weight").getDouble(0), 1e-9);
        assertEquals(1200, df().getColumn("salary").getDouble(0), 1e-9);
        assertTrue(Double.isNaN(df().getColumn("age").getDouble(2)));
        assertEquals("Kyiv", df().getColumn("city").getString(1));
        assertEquals("Kyiv", df().getColumn("city").getString(2));
        assertEquals("Lviv", df().getColumn("city").getString(6));
        assertEquals("", df().getColumn("city").getString(8));
        assertEquals(java.time.LocalDate.of(2024, 2, 13).toEpochDay() + 3653, df().getColumn("visit_date").getDouble(0), 0);
        assertEquals(13, df().getRowCount());
        // Nothing sure is left to do the second time.
        for (DataCheck.Issue i : DataCheck.find(df())) assertFalse(i.script, i.changes && i.sure && i.text != R.string.check_date);
        assertNotNull(issue(R.string.check_missing, null));
    }

    @Test
    public void doubtfulFixesAreSwitchedOff() throws Exception {
        StringBuilder sb = new StringBuilder("x,when,score,k\n");
        String[] x = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "about 10", "11", "12"};
        for (int i = 0; i < 12; i++) sb.append(x[i]).append(',').append("0").append(1 + i % 9).append("/03/2024,").append(i).append(",7\n");
        load(sb.toString());
        DataCheck.Issue lost = issue(R.string.check_text_numbers_lost, "x");
        assertFalse(lost.sure);
        assertEquals("about 10", lost.args[1]);
        assertFalse(issue(R.string.check_date, "when").sure);
        assertFalse(issue(R.string.check_constant, "k").sure);
        fix(lost);
        assertEquals(11, df().getColumn("x").getDouble(10), 0);
        assertTrue(Double.isNaN(df().getColumn("x").getDouble(9)));
    }

    @Test
    public void emptyRowsAndColumns() throws Exception {
        load("a,b,c\n1,x,\n,,\n2,y,\n3,z,\n");
        DataCheck.Issue rows = issue(R.string.check_empty_rows, null);
        DataCheck.Issue column = issue(R.string.check_empty_variable, "c");
        assertNotNull(rows);
        assertNotNull(column);
        fix(rows, column);
        assertEquals(3, df().getRowCount());
        assertFalse(df().hasColumn("c"));
    }

    /** A far value is shown, never changed, and a code with a label is a category. */
    @Test
    public void farValuesAreOnlyShown() throws Exception {
        StringBuilder sb = new StringBuilder("h,g\n");
        for (int i = 0; i < 40; i++) sb.append(i == 7 ? 1700 : 160 + i % 20).append(',').append(i % 2).append('\n');
        load(sb.toString());
        DataCheck.Issue far = issue(R.string.check_far, "h");
        assertFalse(far.changes);
        fix(far);
        assertTrue(allOutput(), allOutput().contains("1700"));
        assertEquals(40, df().getRowCount());
        run("replace h = 999 if h == 1700");
        df().getColumn("h").getMeta().addValueLabel(999, "other");
        assertNoErrors();
        assertEquals(null, issue(R.string.check_code, "h"));
    }

    @Test
    public void duplicatesCountedAsDropped() throws Exception {
        load("a,b,c,d\n1,2,3,x\n1,2,3,x\n1,2,,x\n1,2,,x\n5,2,3,y\n1,2,3,x\n");
        DataCheck.Issue d = issue(R.string.check_duplicates, null);
        assertEquals(2, d.args[0]);
        fix(d);
        assertEquals(4, df().getRowCount());
    }

    /** The bundled datasets are clean apart from the gaps left in on purpose. */
    @Test
    public void sampleDataRaiseNoFalseAlarms() throws Exception {
        for (String name : new String[]{"auto", "census", "nlsw_panel", "tsmacro", "clinic"}) {
            for (DataCheck.Issue i : DataCheck.find(loadSample(name))) {
                assertFalse(name + ": " + i.script, i.changes);
            }
        }
    }

    @Test
    public void nothingToCheck() {
        assertTrue(DataCheck.find(null).isEmpty());
        assertTrue(DataCheck.find(new com.ccs.statisticstudio.model.DataFrame("e")).isEmpty());
    }
}
