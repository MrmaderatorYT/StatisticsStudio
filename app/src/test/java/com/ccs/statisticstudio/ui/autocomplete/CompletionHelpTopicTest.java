package com.ccs.statisticstudio.ui.autocomplete;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** A long press on a completion row opens the help page behind that row. */
public class CompletionHelpTopicTest {

    private static CompletionItem item(CompletionItem.Kind kind, String label) {
        return new CompletionItem(kind, label, "", null, null, null, null,
                0, 0, label, label.length(), label, 0, 0, 0);
    }

    @Test
    public void commandRowOpensItsOwnPage() {
        assertEquals("regress", AutocompleteController.helpTopicFor(
                item(CompletionItem.Kind.COMMAND, "regress"), "reg", 3));
    }

    @Test
    public void abbreviatedCommandRowResolvesToTheFullPage() {
        assertEquals("regress", AutocompleteController.helpTopicFor(
                item(CompletionItem.Kind.COMMAND, "reg"), "re", 2));
    }

    @Test
    public void optionRowOpensThePageOfItsCommand() {
        assertEquals("regress", AutocompleteController.helpTopicFor(
                item(CompletionItem.Kind.OPTION, "robust"), "regress price mpg, ro", 21));
    }

    @Test
    public void variableRowWithNoCommandOnTheLineHasNoPage() {
        assertNull(AutocompleteController.helpTopicFor(
                item(CompletionItem.Kind.VARIABLE, "price"), "", 0));
    }
}
