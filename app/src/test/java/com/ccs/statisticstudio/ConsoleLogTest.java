package com.ccs.statisticstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.ui.console.ConsoleEntry;
import com.ccs.statisticstudio.ui.console.ConsoleLog;

import org.junit.Test;

/**
 * Grouping the output stream into result cards.
 *
 * <p>The grouping rule is the dispatcher's command echo, so the risk is misreading a line
 * of Stata's own output as a new command. These tests pin the boundary cases: a lone
 * period is a missing value, not a command, and output arriving before any command still
 * has to land somewhere.
 */
public class ConsoleLogTest {

    @Test
    public void commandEchoStartsANewCard() {
        ConsoleLog log = new ConsoleLog();
        log.append(". summarize price", false);
        log.append("    Variable |  Obs   Mean", false);
        log.append(". describe", false);
        log.append("Contains data", false);

        assertEquals(2, log.size());
        assertEquals("summarize price", log.getEntries().get(0).command);
        assertEquals("describe", log.getEntries().get(1).command);
        assertEquals(1, log.getEntries().get(0).getLines().size());
    }

    @Test
    public void outputIsGroupedUnderTheCommandThatCausedIt() {
        ConsoleLog log = new ConsoleLog();
        log.append(". regress price mpg", false);
        log.append("line one\nline two\nline three", false);

        assertEquals(1, log.size());
        assertEquals(3, log.last().getLines().size());
    }

    @Test
    public void aLoneMissingValueIsNotMistakenForACommand() {
        ConsoleLog log = new ConsoleLog();
        log.append(". list rep78", false);
        // Stata prints a bare period for a missing value; it must not open a card.
        log.append(".", false);
        log.append(".5", false);

        assertEquals(1, log.size());
        assertEquals(2, log.last().getLines().size());
    }

    @Test
    public void outputBeforeAnyCommandStillLands() {
        ConsoleLog log = new ConsoleLog();
        log.append("startup message", false);

        assertEquals(1, log.size());
        assertNull("an entry with no command has none", log.last().command);
        assertEquals(1, log.last().getLines().size());
    }

    @Test
    public void errorsAreRememberedPerLine() {
        ConsoleLog log = new ConsoleLog();
        log.append(". regress price mpgg", false);
        log.append("variable mpgg not found", true);

        assertTrue(log.last().hasError());
        assertTrue(log.last().getLines().get(0).isError);
    }

    @Test
    public void aSuccessfulCommandIsNotMarkedAsFailed() {
        ConsoleLog log = new ConsoleLog();
        log.append(". summarize", false);
        log.append("all good", false);
        assertFalse(log.last().hasError());
    }

    @Test
    public void theBannerIsItsOwnEntryWithNoCommand() {
        ConsoleLog log = new ConsoleLog();
        log.appendBanner("Statistics Studio v1.0\nJava Statistical Engine");
        log.append(". sysuse auto", false);

        assertEquals(2, log.size());
        assertTrue(log.getEntries().get(0).isBanner);
        assertEquals(2, log.getEntries().get(0).getLines().size());
        assertFalse(log.getEntries().get(1).isBanner);
    }

    @Test
    public void copyTextRestoresTheCommandAndItsOutput() {
        ConsoleLog log = new ConsoleLog();
        log.append(". summarize price", false);
        log.append("Obs = 74", false);

        String copied = log.last().getCopyText();
        assertTrue(copied.startsWith(". summarize price"));
        assertTrue(copied.contains("Obs = 74"));
    }

    @Test
    public void clearEmptiesTheLog() {
        ConsoleLog log = new ConsoleLog();
        log.append(". summarize", false);
        log.clear();
        assertEquals(0, log.size());
        assertNull(log.last());
    }

    @Test
    public void aLongSessionDoesNotGrowWithoutBound() {
        ConsoleLog log = new ConsoleLog();
        for (int i = 0; i < 600; i++) {
            log.append(". display " + i, false);
        }
        assertTrue("the oldest cards must be dropped", log.size() <= 400);
        assertEquals("the newest card is kept", "display 599", log.last().command);
    }

    @Test
    public void estimatesAttachToTheCardBeingFilled() {
        ConsoleLog log = new ConsoleLog();
        log.append(". regress price mpg", false);
        log.append("output", false);

        ConsoleEntry entry = log.last();
        assertFalse(entry.hasStructuredResult());

        // A trivially small fit is enough: what is under test is where it lands.
        log.attachEstimation(new com.ccs.statisticstudio.engine.RegressionResult(
                "price", java.util.Collections.singletonList("mpg"), 74, 1,
                new double[]{1, 2}, new double[]{1, 1}, new double[]{1, 1},
                new double[]{0.1, 0.1}, new double[]{0, 0}, new double[]{2, 2},
                new double[][]{{1, 0}, {0, 1}},
                1, 1, 2, 1, 72, 73, 1, 1, 1, 0.5, 0.5, 0.5, 1, false));

        assertNotNull(entry.getEstimation());
        assertTrue(entry.hasStructuredResult());
    }

    @Test
    public void attachingEstimatesToTheBannerIsRefused() {
        ConsoleLog log = new ConsoleLog();
        log.appendBanner("banner");
        log.attachEstimation(null);
        assertNull(log.last().getEstimation());
    }

    @Test
    public void graphsAreRememberedOnTheirCard() {
        ConsoleLog log = new ConsoleLog();
        log.append(". scatter price weight", false);
        log.attachGraph();
        assertTrue(log.last().hasGraph());
    }
}
