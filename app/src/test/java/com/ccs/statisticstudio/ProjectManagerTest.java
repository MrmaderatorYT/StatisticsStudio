package com.ccs.statisticstudio;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.project.Project;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ProjectManagerTest {
    private File tempProjectDir;
    private Project project;
    private ExecutionContext context;
    private List<String> outputs;
    private List<String> errors;

    @Before
    public void setUp() throws Exception {
        tempProjectDir = Files.createTempDirectory("StudioProjectTest").toFile();
        project = new Project("Test Workspace", tempProjectDir);

        outputs = new ArrayList<>();
        errors = new ArrayList<>();

        ExecutionContext.OutputListener listener = new ExecutionContext.OutputListener() {
            @Override
            public void onOutput(String text, boolean isError) {
                if (isError) {
                    errors.add(text);
                } else {
                    outputs.add(text);
                }
            }

            @Override
            public void onGraphRequested(String type, String yVar, String xVar, double slope, double intercept) {}

            @Override
            public void onBrowseRequested() {}

            @Override
            public void onDatasetChanged(DataFrame df) {}

            @Override
            public void onClearConsole() {
                outputs.clear();
            }

            @Override
            public void onProjectChanged(Project p) {}
        };

        context = new ExecutionContext(null, listener);
        context.setProject(project);
    }

    @After
    public void tearDown() {
        if (tempProjectDir != null && tempProjectDir.exists()) {
            File[] files = tempProjectDir.listFiles();
            if (files != null) {
                for (File f : files) f.delete();
            }
            tempProjectDir.delete();
        }
    }

    @Test
    public void testProjectProperties() {
        assertEquals("Test Workspace", project.getName());
        assertEquals(tempProjectDir, project.getProjectDir());
        assertNotNull(project.getLastModifiedFormatted());
        assertEquals(0, project.getFileCount());
    }

    @Test
    public void testPwdAndDirCommands() {
        CommandDispatcher.execute("pwd", context);
        boolean foundPwd = false;
        for (String out : outputs) {
            if (out.contains(tempProjectDir.getAbsolutePath())) {
                foundPwd = true;
                break;
            }
        }
        assertTrue("pwd output should contain working directory path", foundPwd);

        CommandDispatcher.execute("dir", context);
        boolean foundDir = false;
        for (String out : outputs) {
            if (out.contains("Directory:") || out.contains("empty directory")) {
                foundDir = true;
                break;
            }
        }
        assertTrue("dir output should show directory listing", foundDir);
    }

    @Test
    public void testSaveAndUseCommands() throws Exception {
        // Load standard auto dataset from file in test
        File autoFile = new File("src/main/assets/auto.csv");
        if (!autoFile.exists()) {
            autoFile = new File("app/src/main/assets/auto.csv");
        }
        DataFrame df = CsvManager.loadFromFile(autoFile);
        context.setActiveDataFrame(df);

        // Test save without replace
        CommandDispatcher.execute("save my_dataset", context);
        File savedFile = new File(tempProjectDir, "my_dataset.csv");
        assertTrue("Saved CSV file should exist in project dir", savedFile.exists());

        // Test save again without replace should error r(602)
        CommandDispatcher.execute("save my_dataset", context);
        boolean hasConflictError = false;
        for (String err : errors) {
            if (err.contains("already exists") && err.contains("r(602)")) {
                hasConflictError = true;
                break;
            }
        }
        assertTrue("Duplicate save without replace should report r(602)", hasConflictError);

        // Test save with replace
        errors.clear();
        CommandDispatcher.execute("save my_dataset, replace", context);
        assertEquals("No errors on save with replace", 0, errors.size());

        // Clear dataset from memory
        CommandDispatcher.execute("clear", context);
        assertEquals("Memory dataset rows after clear", 0, context.getActiveDataFrame().getRowCount());

        // Test use command
        CommandDispatcher.execute("use my_dataset", context);
        assertEquals("Loaded dataset row count", df.getRowCount(), context.getActiveDataFrame().getRowCount());
        assertEquals("Loaded dataset col count", df.getColumnCount(), context.getActiveDataFrame().getColumnCount());
    }

    @Test
    public void testDoScriptExecution() throws Exception {
        // Load dataset into memory first
        File autoFile = new File("src/main/assets/auto.csv");
        if (!autoFile.exists()) {
            autoFile = new File("app/src/main/assets/auto.csv");
        }
        DataFrame df = CsvManager.loadFromFile(autoFile);
        context.setActiveDataFrame(df);

        // Write a test do file into the project directory
        File doFile = new File(tempProjectDir, "test_script.do");
        String script = "summarize price\n";
        Files.write(doFile.toPath(), script.getBytes());

        assertTrue(project.getDoFiles().contains(doFile));
        assertEquals(1, project.getDoFiles().size());

        CommandDispatcher.execute("do test_script.do", context);
        boolean foundSummarize = false;
        for (String out : outputs) {
            if (out.contains("Variable") && out.contains("Obs") && out.contains("Mean")) {
                foundSummarize = true;
                break;
            }
        }
        assertTrue("do script should execute summarize from file", foundSummarize);
    }
}
