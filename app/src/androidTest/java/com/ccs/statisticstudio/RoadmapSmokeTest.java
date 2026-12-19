package com.ccs.statisticstudio;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertTrue;

import android.util.Log;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Smoke script over every command family added by the roadmap: each command must be
 * recognised (no r(199)) and the app must survive the whole script.
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class RoadmapSmokeTest {

    private static final String TAG = "RoadmapSmoke";

    @Test
    public void everyNewCommandFamilyIsRecognised() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<String> dirRef = new AtomicReference<>();
            scenario.onActivity(a -> dirRef.set(a.getFilesDir().getAbsolutePath()));
            String d = dirRef.get();

            String[] script = {
                    "sysuse tsmacro",
                    "tsset t",
                    "arima growth, ar(1)",
                    "dfuller gdp",
                    "var growth inflation, lags(1/2)",
                    "corrgram growth",
                    "sysuse auto",
                    "ranksum price, by(foreign)",
                    "kwallis price, by(rep78)",
                    "swilk price mpg",
                    "spearman price mpg",
                    "tab foreign rep78, chi2 exact",
                    "prtest foreign == 0.3",
                    "sdtest mpg, by(foreign)",
                    "qreg price mpg weight",
                    "cloglog foreign mpg weight",
                    "bootstrap, reps(20): regress price mpg",
                    "jackknife: regress price mpg",
                    "tabstat price mpg, by(foreign) stats(mean sd)",
                    "pwcorr price mpg weight, sig",
                    "table foreign rep78",
                    "graph bar price, over(foreign)",
                    "kdensity price",
                    "qnorm price",
                    "regress price mpg weight",
                    "coefplot",
                    "rvfplot",
                    "graph export " + d + "/smoke.png, replace",
                    "graph export " + d + "/smoke.pdf, replace",
                    "estimates store m1",
                    "esttab using " + d + "/smoke.tex, replace",
                    "putdocx begin",
                    "putdocx paragraph",
                    "putdocx text (\"smoke\")",
                    "putdocx save " + d + "/smoke.docx, replace",
                    "export excel using " + d + "/smoke.xlsx, firstrow(variables) replace",
                    "import excel using " + d + "/smoke.xlsx, firstrow clear",
                    "export json using " + d + "/smoke.json, replace",
                    "import json using " + d + "/smoke.json, clear",
                    "sysuse nlsw_panel",
                    "xtset idcode year",
                    "generate cnt = round(tenure)",
                    "zip cnt grade, inflate(age)",
                    "heckman ln_wage grade tenure, select(union = grade age south)",
                    "xtlogit union grade age",
                    "help regress",
            };

            List<String> unrecognised = new ArrayList<>();
            int i = 0;
            for (String cmd : script) {
                if (cmd.equals("help regress")) {
                    com.ccs.statisticstudio.commands.AdvancedHelpUk.setLocaleSource(() -> new java.util.Locale("uk"));
                }
                int before = entryCount(scenario);
                awaitIdle(scenario);
                run(cmd);
                awaitIdle(scenario);
                String marker = "SMOKE_DONE_" + (i++);
                run("display \"" + marker + "\"");
                try {
                    Await.until("command to finish: " + cmd, 60_000, () -> consoleText(scenario).contains(marker));
                } catch (AssertionError timeout) {
                    Log.e(TAG, "TIMEOUT on " + cmd + "; console since:\n" + textSince(scenario, before - 2)
                            + "\nentries=" + entryCount(scenario));
                    throw timeout;
                }
                String out = textSince(scenario, before);
                Log.i(TAG, "=== " + cmd + "\n" + out);
                if (out.contains("r(199)") || out.toLowerCase().contains("unrecognized command")) {
                    unrecognised.add(cmd);
                }
            }
            com.ccs.statisticstudio.commands.AdvancedHelpUk.setLocaleSource(java.util.Locale::getDefault);
            String last = textSince(scenario, entryCount(scenario) - 4);
            assertTrue("help regress should be Ukrainian: " + last, last.matches("(?s).*[\u0400-\u04FF].*"));
            assertTrue("unrecognised commands: " + unrecognised, unrecognised.isEmpty());
        }
    }

    /** The run button turns into Stop while a command runs; wait until it is Run again. */
    private void awaitIdle(ActivityScenario<MainActivity> scenario) {
        Await.until("the console to be idle", 120_000, () -> {
            AtomicReference<Boolean> idle = new AtomicReference<>(false);
            scenario.onActivity(a -> {
                CharSequence d = a.findViewById(R.id.btnRunCommand).getContentDescription();
                idle.set(d != null && d.toString().equals(a.getString(R.string.desc_btn_run)));
            });
            return idle.get();
        });
    }

    private void run(String command) {
        onView(withId(R.id.etCommandInput)).perform(replaceText(command), closeSoftKeyboard());
        onView(withId(R.id.btnRunCommand)).perform(click());
    }

    private int entryCount(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Integer> n = new AtomicReference<>();
        scenario.onActivity(a -> n.set(MainActivity.sConsoleLog.getEntries().size()));
        return n.get();
    }

    private String textSince(ActivityScenario<MainActivity> scenario, int from) {
        AtomicReference<String> v = new AtomicReference<>();
        scenario.onActivity(a -> {
            StringBuilder sb = new StringBuilder();
            List<com.ccs.statisticstudio.ui.console.ConsoleEntry> e = MainActivity.sConsoleLog.getEntries();
            for (int k = Math.max(0, from); k < e.size(); k++) sb.append(e.get(k).getRawText()).append('\n');
            v.set(sb.toString());
        });
        return v.get();
    }

    private String consoleText(ActivityScenario<MainActivity> scenario) {
        return textSince(scenario, 0);
    }
}
