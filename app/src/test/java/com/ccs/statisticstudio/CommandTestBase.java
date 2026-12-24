package com.ccs.statisticstudio;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.project.Project;

import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared harness for command-level tests: an {@link ExecutionContext} with no Android
 * context, the {@code auto} dataset loaded, and the console captured so a test can assert
 * on what the user would have seen.
 *
 * <p>Errors are collected separately from ordinary output, which lets every test state
 * whether it expected a failure instead of silently passing when a command errors out.
 */
public abstract class CommandTestBase {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ExecutionContext context;
    private final List<String> outputs = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();
    private File workingDir;

    @Before
    public void setUpHarness() throws Exception {
        outputs.clear();
        errors.clear();
        workingDir = folder.newFolder("work");

        ExecutionContext.OutputListener listener = new ExecutionContext.OutputListener() {
            @Override
            public void onOutput(String text, boolean isError) {
                if (isError) errors.add(text);
                else outputs.add(text);
            }

            @Override
            public void onGraphRequested(String type, String yVar, String xVar,
                                         double slope, double intercept) {
            }

            @Override
            public void onBrowseRequested() {
            }

            @Override
            public void onDatasetChanged(DataFrame df) {
            }

            @Override
            public void onClearConsole() {
                outputs.clear();
            }

            @Override
            public void onProjectChanged(Project project) {
            }
        };

        context = new ExecutionContext(null, listener);
        // Anchors relative filenames inside the test's temporary folder, so a test that
        // writes a file cannot touch the developer's working tree.
        context.setProject(new Project("test", workingDir));
        context.setActiveDataFrame(loadAuto());
        clearMessages();
    }

    private static DataFrame loadAuto() throws IOException {
        return loadSample("auto");
    }

    /** One of the datasets shipped in the assets. */
    protected static DataFrame loadSample(String name) throws IOException {
        File file = new File("src/main/assets/" + name + ".csv");
        if (!file.exists()) file = new File("app/src/main/assets/" + name + ".csv");
        assertTrue(name + ".csv asset must exist for testing", file.exists());
        try (InputStream is = new FileInputStream(file)) {
            return CsvManager.loadFromStream(is, name);
        }
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    protected ExecutionContext context() {
        return context;
    }

    protected DataFrame df() {
        return context.getActiveDataFrame();
    }

    protected File tempDir() {
        return workingDir;
    }

    /** Runs one command line through the real dispatcher. */
    protected void run(String line) {
        CommandDispatcher.execute(line, context);
    }

    /** Runs several lines, as a do-file would. */
    protected void runAll(String... lines) {
        for (String line : lines) run(line);
    }

    protected void clearMessages() {
        outputs.clear();
        errors.clear();
    }

    protected List<String> outputs() {
        return outputs;
    }

    protected List<String> errors() {
        return errors;
    }

    /** Everything written to the console, joined — for substring assertions. */
    protected String allOutput() {
        return String.join("\n", outputs);
    }

    protected String lastOutput() {
        return outputs.isEmpty() ? "" : outputs.get(outputs.size() - 1);
    }

    protected void assertNoErrors() {
        assertTrue("expected no errors but got: " + errors, errors.isEmpty());
    }

    protected void assertErrorContains(String fragment) {
        assertFalse("expected an error containing \"" + fragment + "\" but none was reported",
                errors.isEmpty());
        boolean found = false;
        for (String e : errors) {
            if (e.contains(fragment)) {
                found = true;
                break;
            }
        }
        assertTrue("expected an error containing \"" + fragment + "\" but got: " + errors, found);
    }

    protected static void writeText(File file, String content) throws IOException {
        try (OutputStreamWriter w = new OutputStreamWriter(
                new FileOutputStream(file), StandardCharsets.UTF_8)) {
            w.write(content);
        }
    }
}
