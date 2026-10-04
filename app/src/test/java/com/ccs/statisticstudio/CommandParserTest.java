package com.ccs.statisticstudio;

import static org.junit.Assert.*;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.parser.CommandParser;

import org.junit.Test;

public class CommandParserTest {

    @Test
    public void testParseRegress() {
        ParsedCommand cmd = CommandParser.parse("regress price mpg weight, beta");
        assertNotNull(cmd);
        assertEquals("regress", cmd.getCommandName());
        assertEquals(3, cmd.getVarList().size());
        assertEquals("price", cmd.getVarList().get(0));
        assertEquals("mpg", cmd.getVarList().get(1));
        assertEquals("weight", cmd.getVarList().get(2));
        assertTrue(cmd.hasOption("beta"));
    }

    @Test
    public void testParseAbbreviation() {
        ParsedCommand cmd = CommandParser.parse("reg price mpg");
        assertNotNull(cmd);
        assertEquals("regress", cmd.getCommandName());

        ParsedCommand cmd2 = CommandParser.parse("sum price, detail");
        assertNotNull(cmd2);
        assertEquals("summarize", cmd2.getCommandName());
        assertTrue(cmd2.hasOption("detail"));

        ParsedCommand cmd3 = CommandParser.parse("tab foreign");
        assertNotNull(cmd3);
        assertEquals("tabulate", cmd3.getCommandName());

        ParsedCommand cmd4 = CommandParser.parse("corr price mpg");
        assertNotNull(cmd4);
        assertEquals("correlate", cmd4.getCommandName());
    }

    @Test
    public void testParseGenerateAndReplace() {
        ParsedCommand cmdGen = CommandParser.parse("gen high_mpg = mpg > 20 if foreign == 1");
        assertNotNull(cmdGen);
        assertEquals("generate", cmdGen.getCommandName());
        assertEquals("high_mpg", cmdGen.getAssignmentVar());
        assertEquals("mpg > 20", cmdGen.getAssignmentExp());
        assertEquals("foreign == 1", cmdGen.getIfCondition());

        ParsedCommand cmdRep = CommandParser.parse("replace price = price * 1.1");
        assertNotNull(cmdRep);
        assertEquals("replace", cmdRep.getCommandName());
        assertEquals("price", cmdRep.getAssignmentVar());
        assertEquals("price * 1.1", cmdRep.getAssignmentExp());
    }

    @Test
    public void testExpressionEvaluator() {
        DataFrame df = new DataFrame("eval_test");
        Series mpg = new Series(new VariableMeta("mpg", ColumnType.NUMERIC), 2);
        mpg.addDouble(15.0);
        mpg.addDouble(25.0);
        df.addColumn(mpg);

        // Test comparison
        assertEquals(0.0, ExpressionEvaluator.evaluateForRow("mpg > 20", df, 0), 1e-6);
        assertEquals(1.0, ExpressionEvaluator.evaluateForRow("mpg > 20", df, 1), 1e-6);

        // Test arithmetic
        assertEquals(30.0, ExpressionEvaluator.evaluateForRow("mpg * 2", df, 0), 1e-6);
        assertEquals(50.0, ExpressionEvaluator.evaluateForRow("mpg * 2", df, 1), 1e-6);
        assertEquals(19.0, ExpressionEvaluator.evaluateForRow("mpg + 4", df, 0), 1e-6);

        // Test math functions
        assertEquals(Math.log(15.0), ExpressionEvaluator.evaluateForRow("log(mpg)", df, 0), 1e-6);
        assertEquals(5.0, ExpressionEvaluator.evaluateForRow("sqrt(mpg)", df, 1), 1e-6);
        assertEquals(15.0, ExpressionEvaluator.evaluateForRow("abs(-15)", df, 0), 1e-6);
        assertEquals(Math.exp(1.0), ExpressionEvaluator.evaluateForRow("exp(1)", df, 0), 1e-6);
    }

    @Test
    public void testParsePhase2Commands() {
        // ttest with by() and unequal
        ParsedCommand cmdTtest = CommandParser.parse("ttest price, by(foreign) unequal");
        assertNotNull(cmdTtest);
        assertEquals("ttest", cmdTtest.getCommandName());
        assertEquals("price", cmdTtest.getVarList().get(0));
        assertEquals("foreign", cmdTtest.getOptionValue("by"));
        assertTrue(cmdTtest.hasOption("unequal"));

        // predict
        ParsedCommand cmdPredict = CommandParser.parse("predict yhat, xb");
        assertNotNull(cmdPredict);
        assertEquals("predict", cmdPredict.getCommandName());
        assertEquals("yhat", cmdPredict.getVarList().get(0));
        assertTrue(cmdPredict.hasOption("xb"));

        // encode
        ParsedCommand cmdEncode = CommandParser.parse("encode make, gen(make_id)");
        assertNotNull(cmdEncode);
        assertEquals("encode", cmdEncode.getCommandName());
        assertEquals("make", cmdEncode.getVarList().get(0));
        assertEquals("make_id", cmdEncode.getOptionValue("gen"));

        // test linear hypothesis
        ParsedCommand cmdTest = CommandParser.parse("test mpg = weight");
        assertNotNull(cmdTest);
        assertEquals("test", cmdTest.getCommandName());
        assertTrue(cmdTest.getRawCommand().contains("mpg = weight"));

        // box plot
        ParsedCommand cmdBox = CommandParser.parse("box mpg");
        assertNotNull(cmdBox);
        assertEquals("box", cmdBox.getCommandName());
        assertEquals("mpg", cmdBox.getVarList().get(0));
    }
}
