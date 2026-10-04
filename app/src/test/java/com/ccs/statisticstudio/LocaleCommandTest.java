package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.parser.CommandParser;
import com.ccs.statisticstudio.parser.ParsedCommand;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;

public class LocaleCommandTest extends CommandTestBase {

    @Test
    public void uppercaseImportAndListWorkWithTurkishLocale() throws Exception {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            writeText(new File(tempDir(), "CITY.CSV"),
                    "city;income\nISTANBUL;10\nIZMIR;20\n");

            run("IMPORT DELIMITED \"CITY.CSV\", DELIMITER(\";\") CLEAR");
            assertNoErrors();
            assertEquals(2, df().getColumnCount());
            assertEquals(2, df().getRowCount());
            assertEquals("ISTANBUL", df().getColumn("city").getString(0));
            assertEquals(20.0, df().getColumn("income").getDouble(1), 0.0);

            clearMessages();
            run("LIST city IN 1/1");
            assertNoErrors();
            assertTrue(allOutput().contains("ISTANBUL"));
            assertFalse(allOutput().contains("IZMIR"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    public void optionNamesIgnoreLocaleAndPreserveValues() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            ParsedCommand command = CommandParser.parse("import CITY.CSV, delimiter(\"I\")");
            assertEquals("\"I\"", command.getOptionValue("DELIMITER"));
            ParsedCommand direct = new ParsedCommand("LIST", "LIST", Collections.emptyList(),
                    null, null, Collections.emptyList(), null, null);
            assertEquals("list", direct.getCommandName());
            assertEquals("list", CommandParser.canonicalizeCommand("LI"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    public void autoColumnLabelsIgnoreLocaleAndPreserveNames() throws Exception {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            byte[] csv = "PRICE,FOREIGN\n1000,1\n".getBytes(StandardCharsets.UTF_8);
            DataFrame frame = CsvManager.loadFromStream(new ByteArrayInputStream(csv), "auto");
            assertEquals("PRICE", frame.getColumn("PRICE").getName());
            assertEquals("Price ($)", frame.getColumn("PRICE").getMeta().getLabel());
            assertEquals("Car origin", frame.getColumn("FOREIGN").getMeta().getLabel());
            assertEquals("Foreign", frame.getColumn("FOREIGN").getString(0));
        } finally {
            Locale.setDefault(previous);
        }
    }
}
