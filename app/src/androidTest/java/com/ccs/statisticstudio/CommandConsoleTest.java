package com.ccs.statisticstudio;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

/**
 * End-to-end checks of the console: a command typed into the field reaches the background
 * runner, and its result comes back onto the right screen.
 *
 * <p>The unit tests cover whether the statistics are correct. What they cannot cover is
 * the threading, which is where the console's bugs have actually been: results arriving
 * on the wrong thread, or attaching to the wrong card.
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class CommandConsoleTest {

    @Test
    public void loadingDatasetUpdatesTheHeader() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            run("sysuse auto");
            Await.until("the header to report the loaded dataset",
                    () -> statusText(scenario).contains("75"));
            assertTrue("header should name the dataset",
                    statusText(scenario).toLowerCase().contains("auto"));
        }
    }

    @Test
    public void estimationTableAttachesToItsOwnCard() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            run("sysuse auto");
            Await.until("the dataset to load", () -> statusText(scenario).contains("75"));

            run("regress price mpg weight");
            Await.until("the regression to finish", () -> lastCommand(scenario).startsWith("regress"));

            // The regression once landed under the card of the command before it, because
            // the result was delivered straight from the worker thread while the command
            // echo was still queued.
            assertTrue("the last card should carry the coefficient table",
                    hasEstimationOnLastCard(scenario));
        }
    }

    @Test
    public void unknownCommandReportsAReturnCode() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            run("nonesuch");
            Await.until("the error to be reported", () -> consoleText(scenario).contains("r(199)"));
        }
    }

    @Test
    public void refusingAnImpossibleDatasetLeavesTheSessionUsable() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            run("sysuse auto");
            Await.until("the dataset to load", () -> statusText(scenario).contains("75"));

            run("set obs 300000000");
            Await.until("the request to be refused", () -> consoleText(scenario).contains("r(901)"));

            assertFalse("the dataset should be untouched after a refusal",
                    statusText(scenario).contains("300000000"));

            run("summarize price");
            Await.until("the session to still accept commands",
                    () -> lastCommand(scenario).startsWith("summarize"));
        }
    }

    /**
     * The chart fills its card and used to consume every touch for zooming, so the card
     * underneath never saw the tap that opens the graph full size.
     */
    @Test
    public void tappingAnInlineGraphOpensItFullSize() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            run("sysuse auto");
            Await.until("the dataset to load", () -> statusText(scenario).contains("75"));
            run("cls");
            run("graph bar price, over(foreign)");
            Await.until("the graph to be drawn", () -> consoleText(scenario).contains("(graph drawn)"));

            onView(allOf(withId(R.id.containerEntryGraph), isDisplayed())).perform(click());
            onView(withId(R.id.multiLayerChart)).check(matches(isDisplayed()));
        }
    }

    private void run(String command) {
        onView(withId(R.id.etCommandInput)).perform(replaceText(command), closeSoftKeyboard());
        onView(withId(R.id.btnRunCommand)).perform(click());
    }

    private String statusText(ActivityScenario<MainActivity> scenario) {
        return readOnMainThread(scenario, activity ->
                ((TextView) activity.findViewById(R.id.tvDatasetStatus)).getText().toString());
    }

    private String consoleText(ActivityScenario<MainActivity> scenario) {
        return readOnMainThread(scenario, activity -> {
            StringBuilder text = new StringBuilder();
            for (com.ccs.statisticstudio.ui.console.ConsoleEntry entry
                    : MainActivity.sConsoleLog.getEntries()) {
                text.append(entry.getRawText()).append('\n');
            }
            return text.toString();
        });
    }

    private String lastCommand(ActivityScenario<MainActivity> scenario) {
        return readOnMainThread(scenario, activity -> {
            com.ccs.statisticstudio.ui.console.ConsoleEntry last = MainActivity.sConsoleLog.last();
            return (last == null || last.command == null) ? "" : last.command.trim();
        });
    }

    private boolean hasEstimationOnLastCard(ActivityScenario<MainActivity> scenario) {
        return Boolean.TRUE.equals(readOnMainThread(scenario, activity -> {
            com.ccs.statisticstudio.ui.console.ConsoleEntry last = MainActivity.sConsoleLog.last();
            return last != null && last.getEstimation() != null;
        }));
    }

    private interface Reader<T> {
        T read(MainActivity activity);
    }

    /** Reads activity state on the main thread, where it is safe to touch views. */
    private <T> T readOnMainThread(ActivityScenario<MainActivity> scenario, Reader<T> reader) {
        AtomicReference<T> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(reader.read(activity)));
        return value.get();
    }
}
