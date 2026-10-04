package com.ccs.statisticstudio.project;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.model.DataFrame;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Regressions for project operations that used to reuse or overwrite user workspaces. */
public class ProjectWorkspaceSafetyTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void duplicateCreationPreservesExistingDatasetAndScript() throws Exception {
        File root = temp.newFolder("projects");
        File project = ProjectManager.createProjectDirectory(root, "My analysis");
        byte[] data = "my,user,data\n1,2,3\n".getBytes(StandardCharsets.UTF_8);
        byte[] script = "regress income age\n".getBytes(StandardCharsets.UTF_8);
        Files.write(new File(project, "auto.csv").toPath(), data);
        Files.write(new File(project, "analysis.do").toPath(), script);

        expectFailure(ProjectManager.FailureReason.NAME_EXISTS,
                () -> ProjectManager.createProjectDirectory(root, "  My analysis  "));
        expectFailure(ProjectManager.FailureReason.NAME_EXISTS,
                () -> ProjectManager.createProjectDirectory(root, "MY ANALYSIS"));

        assertArrayEquals(data, Files.readAllBytes(new File(project, "auto.csv").toPath()));
        assertArrayEquals(script, Files.readAllBytes(new File(project, "analysis.do").toPath()));
        assertEquals(1, root.listFiles().length);
    }

    @Test
    public void fileWithRequestedProjectNameIsNotReplaced() throws Exception {
        File root = temp.newFolder("projects");
        File existing = new File(root, "Reserved");
        Files.write(existing.toPath(), new byte[]{7, 8, 9});

        expectFailure(ProjectManager.FailureReason.NAME_EXISTS,
                () -> ProjectManager.createProjectDirectory(root, "reserved"));

        assertArrayEquals(new byte[]{7, 8, 9}, Files.readAllBytes(existing.toPath()));
    }

    @Test
    public void invalidNamesDoNotCreateOrEscapeWorkspace() throws Exception {
        File root = temp.newFolder("projects");
        String[] invalidNames = {null, "", "   ", ".", "..", ".hidden", "../outside",
                "a/b", "a\\b", "a:b", "a*", "a?", "a\"b", "a<b", "a>b", "a|b",
                "first\nsecond\nthird", "a\u0000b", "a\u0085b"};
        for (String name : invalidNames) {
            expectFailure(ProjectManager.FailureReason.INVALID_NAME,
                    () -> ProjectManager.createProjectDirectory(root, name));
        }
        assertEquals(0, root.listFiles().length);
        assertEquals(1, temp.getRoot().listFiles().length);
    }

    @Test
    public void validUkrainianNameIsTrimmedAndRemainsVisible() throws Exception {
        File root = temp.newFolder("projects");
        File project = ProjectManager.createProjectDirectory(root, "  Аналіз доходів  ");
        assertEquals("Аналіз доходів", project.getName());
        assertTrue(project.isDirectory());
        assertFalse(project.isHidden());
    }

    @Test
    public void unavailableRootReportsStorageFailureWithoutModifyingExistingFile() throws Exception {
        File root = temp.newFile("projects");
        Files.write(root.toPath(), new byte[]{1, 2});

        expectFailure(ProjectManager.FailureReason.STORAGE_ERROR,
                () -> ProjectManager.createProjectDirectory(root, "Workspace"));

        assertArrayEquals(new byte[]{1, 2}, Files.readAllBytes(root.toPath()));
    }

    @Test
    public void automaticDefaultCreationSkipsLegacyFilesWithoutOverwritingThem() throws Exception {
        File root = temp.newFolder("projects");
        File legacyFile = new File(root, "auto economy");
        File anotherLegacyFile = new File(root, "Auto Economy (2)");
        Files.write(legacyFile.toPath(), new byte[]{1});
        Files.write(anotherLegacyFile.toPath(), new byte[]{2});

        String name = ProjectManager.availableDefaultProjectName(root);
        File defaultProject = ProjectManager.createProjectDirectory(root, name);

        assertEquals("Auto Economy (3)", defaultProject.getName());
        assertTrue(defaultProject.isDirectory());
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(legacyFile.toPath()));
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(anotherLegacyFile.toPath()));
    }

    @Test
    public void renameCollisionPreservesBothWorkspaces() throws Exception {
        File root = temp.newFolder("projects");
        File source = ProjectManager.createProjectDirectory(root, "Source");
        File target = ProjectManager.createProjectDirectory(root, "Target");
        Files.write(new File(source, "study.csv").toPath(), new byte[]{1});
        Files.write(new File(target, "study.csv").toPath(), new byte[]{2});

        expectFailure(ProjectManager.FailureReason.NAME_EXISTS,
                () -> ProjectManager.renameProjectDirectory(root, source, "target"));

        assertArrayEquals(new byte[]{1}, Files.readAllBytes(new File(source, "study.csv").toPath()));
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(new File(target, "study.csv").toPath()));
        assertEquals(2, root.listFiles().length);
    }

    @Test
    public void renameCannotReplaceEvenEmptyExistingWorkspace() throws Exception {
        File root = temp.newFolder("projects");
        File source = ProjectManager.createProjectDirectory(root, "Source");
        File target = ProjectManager.createProjectDirectory(root, "Empty");
        Files.write(new File(source, "study.csv").toPath(), new byte[]{3});

        expectFailure(ProjectManager.FailureReason.NAME_EXISTS,
                () -> ProjectManager.renameProjectDirectory(root, source, "Empty"));

        assertTrue(source.isDirectory());
        assertTrue(target.isDirectory());
        assertEquals(0, target.listFiles().length);
    }

    @Test
    public void successfulRenameMovesFilesAndOwnNameIsNoOp() throws Exception {
        File root = temp.newFolder("projects");
        File source = ProjectManager.createProjectDirectory(root, "Before");
        Files.write(new File(source, "study.csv").toPath(), new byte[]{4});

        assertEquals(source, ProjectManager.renameProjectDirectory(root, source, "BEFORE"));
        File renamed = ProjectManager.renameProjectDirectory(root, source, "  After  ");

        assertEquals("After", renamed.getName());
        assertFalse(source.exists());
        assertArrayEquals(new byte[]{4}, Files.readAllBytes(new File(renamed, "study.csv").toPath()));
        assertEquals(1, root.listFiles().length);
    }

    @Test
    public void invalidRenameDoesNotMoveWorkspace() throws Exception {
        File root = temp.newFolder("projects");
        File source = ProjectManager.createProjectDirectory(root, "Source");
        expectFailure(ProjectManager.FailureReason.INVALID_NAME,
                () -> ProjectManager.renameProjectDirectory(root, source, ".."));
        assertTrue(source.isDirectory());
    }

    @Test
    public void simultaneousCaseVariantsCannotCreateTwoAmbiguousProjects() throws Exception {
        File root = temp.newFolder("projects");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> tryCreate(root, "Shared"));
            Future<Boolean> second = executor.submit(() -> tryCreate(root, "SHARED"));
            assertTrue(first.get() != second.get());
            assertEquals(1, root.listFiles().length);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void sampleInitializationCannotTruncateExistingCsv() throws Exception {
        File project = temp.newFolder("workspace");
        File target = new File(project, "auto.csv");
        byte[] original = "user-defined data".getBytes(StandardCharsets.UTF_8);
        Files.write(target.toPath(), original);
        try {
            ProjectManager.populateSampleFiles(project, ProjectManager.SampleDataset.AUTO,
                    new ByteArrayInputStream(new byte[]{5}));
            fail("Existing user data must be rejected");
        } catch (IOException expected) {
            assertArrayEquals(original, Files.readAllBytes(target.toPath()));
            assertFalse(new File(project, "analysis.do").exists());
        }
    }

    @Test
    public void sampleScriptCollisionPreservesScriptAndRollsBackNewCsv() throws Exception {
        File project = temp.newFolder("workspace");
        File script = new File(project, "analysis.do");
        Files.write(script.toPath(), new byte[]{9});
        try {
            ProjectManager.populateSampleFiles(project, ProjectManager.SampleDataset.AUTO,
                    new ByteArrayInputStream(new byte[]{5}));
            fail("Existing script must be rejected");
        } catch (IOException expected) {
            assertArrayEquals(new byte[]{9}, Files.readAllBytes(script.toPath()));
            assertFalse(new File(project, "auto.csv").exists());
        }
    }

    @Test
    public void interruptedSampleCopyRemovesIncompleteFile() throws Exception {
        File project = temp.newFolder("workspace");
        File csv = new File(project, "auto.csv");
        InputStream failingInput = new InputStream() {
            private boolean first = true;
            @Override public int read() throws IOException { throw new IOException("Read failed"); }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (first) {
                    first = false;
                    b[off] = 7;
                    return 1;
                }
                throw new IOException("Read failed");
            }
        };
        try {
            ProjectManager.writeNewFile(csv, failingInput);
            fail("Read failure must be reported");
        } catch (IOException expected) {
            assertFalse(csv.exists());
        }
    }

    @Test
    public void censusSampleHasCensusDataAndRunsItsAnalysisScript() throws Exception {
        File projectDir = temp.newFolder("census");
        File asset = new File("src/main/assets/census.csv");
        if (!asset.exists()) asset = new File("app/src/main/assets/census.csv");
        try (InputStream data = Files.newInputStream(asset.toPath())) {
            ProjectManager.populateSampleFiles(projectDir, ProjectManager.SampleDataset.CENSUS, data);
        }
        assertArrayEquals(Files.readAllBytes(asset.toPath()),
                Files.readAllBytes(new File(projectDir, "census.csv").toPath()));
        assertFalse(new File(projectDir, "auto.csv").exists());
        List<String> errors = new ArrayList<>();
        List<String> output = new ArrayList<>();
        ExecutionContext context = new ExecutionContext(null, new ExecutionContext.OutputListener() {
            @Override public void onOutput(String text, boolean isError) {
                (isError ? errors : output).add(text);
            }
            @Override public void onGraphRequested(String type, String y, String x, double slope, double intercept) {}
            @Override public void onBrowseRequested() {}
            @Override public void onDatasetChanged(DataFrame df) {}
            @Override public void onClearConsole() {}
            @Override public void onProjectChanged(Project p) {}
        });
        context.setProject(new Project("Census", projectDir));
        CommandDispatcher.execute("do analysis.do", context);
        assertTrue("Census analysis errors: " + errors, errors.isEmpty());
        assertTrue(context.getActiveDataFrame().getRowCount() > 0);
        assertTrue(context.getActiveDataFrame().getColumnNames().contains("pop"));
        assertTrue(output.stream().anyMatch(line -> line.contains("pop65p") && line.contains("medage")));
    }

    private static boolean tryCreate(File root, String name) {
        try {
            ProjectManager.createProjectDirectory(root, name);
            return true;
        } catch (ProjectManager.ProjectOperationException e) {
            assertEquals(ProjectManager.FailureReason.NAME_EXISTS, e.getReason());
            return false;
        }
    }

    private static void expectFailure(ProjectManager.FailureReason reason, Runnable operation) {
        try {
            operation.run();
            fail("Expected project operation failure: " + reason);
        } catch (ProjectManager.ProjectOperationException e) {
            assertEquals(reason, e.getReason());
        }
    }
}
