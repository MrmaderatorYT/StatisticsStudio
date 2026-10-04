package com.ccs.statisticstudio;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.hasErrorText;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withHint;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.ui.PrivacyPolicy;
import com.ccs.statisticstudio.ui.WelcomeActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Regressions for project preservation, sample selection, and the privacy-policy entry. */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class PublicationReadinessTest {
    private static final String TEST_PREFIX = "publication-test-";
    private static final String EDITED_CSV = "user_note,value\nEdited by the user,42\n";

    private final List<File> testDirectories = new ArrayList<>();
    private Instrumentation instrumentation;
    private Context context;
    private Project originalActiveProject;
    private Project originalSessionProject;
    private DataFrame originalSessionDataFrame;

    @Before
    public void rememberActiveProject() {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        instrumentation.runOnMainSync(() -> {
            ExecutionContext session = MainActivity.sharedContext();
            if (session != null) {
                originalSessionProject = session.getProject();
                originalSessionDataFrame = session.getActiveDataFrame();
            }
            originalActiveProject = ProjectManager.getActiveProject(context);
        });
    }

    @After
    public void restoreActiveProjectAndRemoveOnlyTestDirectories() throws IOException {
        if (originalActiveProject != null) {
            instrumentation.runOnMainSync(() -> {
                ProjectManager.setActiveProject(context, originalActiveProject);
                ExecutionContext session = MainActivity.sharedContext();
                if (session != null) {
                    // The tested activity has closed; restore state without calling its UI.
                    ExecutionContext.OutputListener listener = session.getOutputListener();
                    session.setOutputListener(null);
                    try {
                        session.setProject(originalSessionProject != null
                                ? originalSessionProject : originalActiveProject);
                        session.setActiveDataFrameQuiet(originalSessionDataFrame != null
                                ? originalSessionDataFrame : new DataFrame("untitled"));
                    } finally {
                        session.setOutputListener(listener);
                    }
                }
            });
        }
        File root = ProjectManager.getRootDirectory(context).getCanonicalFile();
        for (File directory : testDirectories) {
            assertTrue("cleanup must only remove this test's projects", directory.getName().startsWith(TEST_PREFIX));
            assertEquals("cleanup must stay inside the project root", root,
                    directory.getCanonicalFile().getParentFile());
            if (!directory.exists()) continue;
            // Files.walk does not follow symbolic links, so cleanup cannot escape a fixture.
            List<Path> paths;
            try (Stream<Path> stream = Files.walk(directory.toPath())) {
                paths = stream.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
            }
            for (Path path : paths) Files.delete(path);
        }
    }

    @Test
    public void duplicateCreationPreservesEditedDatasetAndActiveProject() throws IOException {
        Project existing = createProject(true);
        File auto = existing.getFile("auto.csv");
        Files.write(auto.toPath(), EDITED_CSV.getBytes(StandardCharsets.UTF_8));
        Project active = createProject(false);

        instrumentation.runOnMainSync(() -> {
            try {
                ProjectManager.createProject(context, existing.getName(), "", true);
                fail("an existing project name must be rejected before writing files");
            } catch (ProjectManager.ProjectOperationException error) {
                assertEquals(ProjectManager.FailureReason.NAME_EXISTS, error.getReason());
            }
            assertEquals("a rejected creation must not switch the active workspace",
                    active.getProjectDir(), ProjectManager.getActiveProject(context).getProjectDir());
        });
        assertEquals("the user's CSV must remain byte-for-byte intact", EDITED_CSV, read(auto));
    }

    @Test
    public void censusSampleUsesCensusDataAndItsMatchingScript() throws IOException {
        Project census = createSampleProject(ProjectManager.SampleDataset.CENSUS);
        assertTrue(census.getFile("census.csv").isFile());
        assertFalse("Census must not silently initialize the automobile dataset",
                census.getFile("auto.csv").exists());
        assertEquals("state,state2,region,pop,pop65p,medage,death,marriage,divorce",
                read(census.getFile("census.csv")).split("\\r?\\n", 2)[0]);
        String script = read(census.getFile("analysis.do"));
        assertTrue("the example must load its own project dataset", script.contains("use census.csv"));
        assertTrue(script.contains("summarize pop pop65p medage"));
        assertFalse(script.contains("sysuse auto"));
    }

    @Test
    public void defaultSampleStillInitializesTheAutomobileDataset() throws IOException {
        Project auto = createProject(true);
        assertTrue(auto.getFile("auto.csv").isFile());
        assertFalse(auto.getFile("census.csv").exists());
        assertTrue(read(auto.getFile("auto.csv")).split("\\r?\\n", 2)[0].contains("price"));
        assertTrue(read(auto.getFile("analysis.do")).contains("sysuse auto"));
    }

    @Test
    public void openingCensusSampleLoadsItsDataAndRecreationPreservesEdits() {
        Project census = createSampleProject(ProjectManager.SampleDataset.CENSUS);
        Intent openCensus = new Intent(context, MainActivity.class)
                .putExtra(MainActivity.EXTRA_SAMPLE_DATASET, "census");
        double editedPopulation = 123456789.0;

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(openCensus)) {
            Await.until("the Census project and dataset to open", () -> isCensusSession(scenario, census));
            scenario.onActivity(activity -> {
                ExecutionContext session = MainActivity.sharedContext();
                assertEquals(census.getProjectDir(), session.getProject().getProjectDir());
                session.getActiveDataFrame().getColumn("pop").setDouble(0, editedPopulation);
            });

            scenario.recreate();
            Await.until("the Census dataset to survive activity recreation", () -> isCensusSession(scenario, census));
            scenario.onActivity(activity -> assertEquals("recreation must preserve an edited dataset",
                    editedPopulation, MainActivity.sharedContext().getActiveDataFrame().getColumn("pop").getDouble(0), 0.0));
        }
    }

    @Test
    public void welcomePrivacyEntryOpensTheActualPolicyUrl() {
        AtomicReference<Intent> browserIntent = new AtomicReference<>();
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
            @Override
            public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (!Intent.ACTION_VIEW.equals(intent.getAction())) return null;
                browserIntent.set(new Intent(intent));
                // Inspect the launch without opening a real browser or requiring network access.
                return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };

        try (ActivityScenario<WelcomeActivity> scenario = ActivityScenario.launch(WelcomeActivity.class)) {
            instrumentation.addMonitor(monitor);
            try {
                scenario.onActivity(activity -> {
                    View privacy = activity.findViewById(R.id.navItemPrivacyPolicy);
                    assertNotNull("both welcome layouts need a privacy-policy entry", privacy);
                    assertTrue("the policy entry must be wired", privacy.performClick());
                });
                assertNotNull("clicking the policy entry must request a browser", browserIntent.get());
                assertEquals(Intent.ACTION_VIEW, browserIntent.get().getAction());
                assertEquals(PrivacyPolicy.URL, browserIntent.get().getDataString());
                assertEquals(1, monitor.getHits());
            } finally {
                instrumentation.removeMonitor(monitor);
            }
        }
    }

    @Test
    public void duplicateNameLeavesTheCreationDialogOpenWithAnInlineError() throws IOException {
        Project existing = createProject(true);
        Files.write(existing.getFile("auto.csv").toPath(), EDITED_CSV.getBytes(StandardCharsets.UTF_8));
        try (ActivityScenario<WelcomeActivity> scenario = ActivityScenario.launch(WelcomeActivity.class)) {
            // The button can live below the fold on a phone; performClick avoids a scroll assumption.
            scenario.onActivity(activity -> activity.findViewById(R.id.btnNewProject).performClick());
            onView(withHint(R.string.dialog_new_project_hint))
                    .inRoot(isDialog())
                    .perform(replaceText(existing.getName()), closeSoftKeyboard());
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());

            onView(withHint(R.string.dialog_new_project_hint))
                    .inRoot(isDialog())
                    .check(matches(allOf(isDisplayed(), withText(existing.getName()),
                            hasErrorText(context.getString(R.string.msg_project_name_exists)))));
            onView(withText(R.string.dialog_new_project_title)).inRoot(isDialog()).check(matches(isDisplayed()));
            assertEquals(EDITED_CSV, read(existing.getFile("auto.csv")));
            scenario.onActivity(activity -> assertEquals(existing.getProjectDir(),
                    ProjectManager.getActiveProject(activity).getProjectDir()));
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
        }
    }

    @Test
    public void portraitWelcomeCanCreateProjectFromVisibleButton() {
        String name = uniqueProjectName();
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor(
                MainActivity.class.getName(),
                new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true);
        try (ActivityScenario<WelcomeActivity> scenario = ActivityScenario.launch(WelcomeActivity.class)) {
            orientWelcome(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT);
            scenario.onActivity(activity -> assertTrue("portrait must not reserve a side rail",
                    activity.findViewById(R.id.navSidebar) == null));
            onView(withId(R.id.btnNewProject)).check(matches(isCompletelyDisplayed())).perform(click());
            onView(withHint(R.string.dialog_new_project_hint)).inRoot(isDialog())
                    .perform(replaceText(name), closeSoftKeyboard());
            instrumentation.addMonitor(monitor);
            try {
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                assertTrue("creation must write the project", testDirectories.get(testDirectories.size() - 1).isDirectory());
                assertEquals("creation should request the project workspace", 1, monitor.getHits());
            } finally {
                instrumentation.removeMonitor(monitor);
            }
        }
    }

    @Test
    public void welcomeNavigationMovesWhenTabletRotates() {
        try (ActivityScenario<WelcomeActivity> scenario = ActivityScenario.launch(WelcomeActivity.class)) {
            orientWelcome(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE);
            scenario.onActivity(activity -> {
                if (activity.getResources().getConfiguration().smallestScreenWidthDp >= 600) {
                    assertNotNull("landscape tablet keeps the side rail", activity.findViewById(R.id.navSidebar));
                }
            });
            orientWelcome(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT);
            scenario.onActivity(activity -> assertTrue("portrait uses top navigation", activity.findViewById(R.id.navSidebar) == null));
            onView(withId(R.id.navItemSamples)).check(matches(isDisplayed()));
            onView(withId(R.id.btnNewProject)).check(matches(isCompletelyDisplayed())).perform(click());
            onView(withText(R.string.dialog_new_project_title)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
        }
    }

    private void orientWelcome(ActivityScenario<WelcomeActivity> scenario, int request, int expected) {
        scenario.onActivity(activity -> activity.setRequestedOrientation(request));
        long deadline = SystemClock.uptimeMillis() + 10000;
        long stableSince = 0;
        AtomicReference<Boolean> ready = new AtomicReference<>(false);
        do {
            instrumentation.waitForIdleSync();
            scenario.onActivity(activity -> {
                View root = activity.findViewById(R.id.welcomeRoot);
                boolean portraitSize = root.getHeight() > root.getWidth();
                ready.set(activity.getResources().getConfiguration().orientation == expected
                        && activity.hasWindowFocus() && root.isLaidOut()
                        && portraitSize == (expected == Configuration.ORIENTATION_PORTRAIT));
            });
            if (ready.get()) {
                if (stableSince == 0) stableSince = SystemClock.uptimeMillis();
                if (SystemClock.uptimeMillis() - stableSince >= 500) return;
            } else {
                stableSince = 0;
            }
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("WelcomeActivity did not reach the requested orientation");
    }

    private Project createProject(boolean includeSample) {
        String name = uniqueProjectName();
        AtomicReference<Project> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> result.set(ProjectManager.createProject(context, name, "", includeSample)));
        return result.get();
    }

    private Project createSampleProject(ProjectManager.SampleDataset sample) {
        String name = uniqueProjectName();
        AtomicReference<Project> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> result.set(ProjectManager.createSampleProject(context, name, sample)));
        return result.get();
    }

    private String uniqueProjectName() {
        String name = TEST_PREFIX + UUID.randomUUID();
        File directory = new File(ProjectManager.getRootDirectory(context), name);
        assertFalse("fixtures must never reuse a real project", directory.exists());
        testDirectories.add(directory);
        return name;
    }

    private static boolean isCensusSession(ActivityScenario<MainActivity> scenario, Project census) {
        AtomicReference<Boolean> ready = new AtomicReference<>(false);
        scenario.onActivity(activity -> {
            ExecutionContext session = MainActivity.sharedContext();
            if (session == null || session.getProject() == null) return;
            DataFrame data = session.getActiveDataFrame();
            ready.set(census.getProjectDir().equals(session.getProject().getProjectDir())
                    && data != null && data.getRowCount() > 0
                    && data.hasColumn("pop") && data.hasColumn("pop65p") && data.hasColumn("medage")
                    && !data.hasColumn("mpg"));
        });
        return ready.get();
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
