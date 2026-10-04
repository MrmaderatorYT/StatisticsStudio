package com.ccs.statisticstudio.project;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ProjectManager {
    private static final String PREF_NAME = "statistics_studio_projects_pref";
    private static final String KEY_ACTIVE_PROJECT = "active_project_name";
    private static final String FOLDER_ROOT = "Statistics Studio";
    private static final String DEFAULT_PROJECT_NAME = "Auto Economy";

    public enum FailureReason {
        INVALID_NAME, NAME_EXISTS, STORAGE_ERROR
    }

    public enum SampleDataset {
        AUTO("auto.csv"), CENSUS("census.csv");

        private final String assetName;

        SampleDataset(String assetName) {
            this.assetName = assetName;
        }
    }

    /** A project operation failed before the active project was changed. */
    public static class ProjectOperationException extends RuntimeException {
        private final FailureReason reason;

        ProjectOperationException(FailureReason reason) {
            this(reason, null);
        }

        ProjectOperationException(FailureReason reason, Throwable cause) {
            super(reason.name(), cause);
            this.reason = reason;
        }

        public FailureReason getReason() {
            return reason;
        }
    }

    public interface OnProjectChangeListener {
        void onProjectChanged(Project newProject);
    }

    private static final List<OnProjectChangeListener> listeners = new ArrayList<>();
    private static Project currentActiveProject = null;

    public static void addListener(OnProjectChangeListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static void removeListener(OnProjectChangeListener listener) {
        listeners.remove(listener);
    }

    private static void notifyProjectChanged(Project project) {
        currentActiveProject = project;
        for (OnProjectChangeListener l : new ArrayList<>(listeners)) {
            l.onProjectChanged(project);
        }
    }

    /**
     * Where projects live: the app's own external documents directory.
     *
     * <p>It used to be the shared {@code Documents/Statistics Studio}, which needs
     * MANAGE_EXTERNAL_STORAGE — a permission Google Play grants only to file managers and
     * the like, and which this app does not need: the only files it reads from outside its
     * own storage arrive through the document picker. The directory here is still reachable
     * from a file manager, under {@code Android/data}, and it is removed when the app is
     * uninstalled, which is what the user expects of a project workspace.
     */
    public static File getRootDirectory(Context context) {
        File appDocs = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (appDocs == null) {
            // No external volume mounted; internal storage is always there.
            appDocs = new File(context.getFilesDir(), Environment.DIRECTORY_DOCUMENTS);
        }
        File root = new File(appDocs, FOLDER_ROOT);
        if (!root.exists()) {
            root.mkdirs();
        }
        return root;
    }

    public static synchronized void init(Context context) {
        File root = getRootDirectory(context);
        if (!root.exists()) {
            root.mkdirs();
        }

        // Projects made by earlier versions sit in the shared Documents folder. Without the
        // storage permission those are mostly unreadable now, so this is best effort: it
        // rescues what it can and stays quiet about the rest rather than failing startup.
        migrateLegacyProjects(root);

        List<Project> existing = getProjects(context);
        if (existing.isEmpty()) {
            // Create default project on first launch
            createDefaultProject(context, "1978 Automobile Econometric Dataset & Scripts");
        }

        getActiveProject(context);
    }

    /** Moves projects out of the pre-scoped-storage locations, as far as access allows. */
    private static void migrateLegacyProjects(File root) {
        String[] legacyNames = {FOLDER_ROOT, "Statistics Mobile"};
        for (String name : legacyNames) {
            try {
                File docsDir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOCUMENTS);
                File oldRoot = new File(docsDir, name);
                if (!oldRoot.isDirectory() || oldRoot.equals(root)) continue;
                File[] oldProjects = oldRoot.listFiles(File::isDirectory);
                if (oldProjects == null) continue;
                for (File project : oldProjects) {
                    File target = new File(root, project.getName());
                    if (!target.exists()) {
                        if (!project.renameTo(target)) {
                            copyDirectory(project, target);
                        }
                    }
                }
            } catch (Exception ignored) {
                // An unreadable legacy folder is not a reason to refuse to start.
            }
        }
    }

    /** Recursive copy, for the case where a rename across storage volumes is refused. */
    private static void copyDirectory(File from, File to) throws IOException {
        if (!to.exists() && !to.mkdirs()) return;
        File[] children = from.listFiles();
        if (children == null) return;
        for (File child : children) {
            File target = new File(to, child.getName());
            if (child.isDirectory()) {
                copyDirectory(child, target);
            } else {
                try (InputStream in = new java.io.FileInputStream(child);
                     OutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                    }
                }
            }
        }
    }

    public static List<Project> getProjects(Context context) {
        List<Project> list = new ArrayList<>();
        File root = getRootDirectory(context);
        if (!root.exists()) return list;

        File[] subdirs = root.listFiles(File::isDirectory);
        if (subdirs != null) {
            for (File d : subdirs) {
                if (!d.isHidden()) {
                    list.add(new Project(d.getName(), d));
                }
            }
        }
        // Sort by last modified descending
        Collections.sort(list, (p1, p2) -> Long.compare(p2.getLastModified(), p1.getLastModified()));
        return list;
    }

    public static synchronized Project getActiveProject(Context context) {
        if (currentActiveProject != null && currentActiveProject.getProjectDir().exists()) {
            return currentActiveProject;
        }

        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String savedName = prefs.getString(KEY_ACTIVE_PROJECT, DEFAULT_PROJECT_NAME);

        List<Project> list = getProjects(context);
        for (Project p : list) {
            if (p.getName().equalsIgnoreCase(savedName)) {
                currentActiveProject = p;
                return p;
            }
        }

        if (!list.isEmpty()) {
            currentActiveProject = list.get(0);
            prefs.edit().putString(KEY_ACTIVE_PROJECT, currentActiveProject.getName()).apply();
            return currentActiveProject;
        }

        // None found, create default
        currentActiveProject = createDefaultProject(context, "Sample analysis");
        return currentActiveProject;
    }

    private static Project createDefaultProject(Context context, String description) {
        File root = getRootDirectory(context);
        String name = availableDefaultProjectName(root);
        return createProject(context, name, description, true);
    }

    /** Earlier files using the default name must survive automatic first-launch setup. */
    static String availableDefaultProjectName(File root) {
        ensureRootDirectory(root);
        int suffix = 1;
        while (true) {
            String name = suffix == 1 ? DEFAULT_PROJECT_NAME : DEFAULT_PROJECT_NAME + " (" + suffix + ")";
            try {
                rejectNameCollision(root, name, null);
                return name;
            } catch (ProjectOperationException e) {
                if (e.getReason() != FailureReason.NAME_EXISTS) throw e;
                suffix++;
            }
        }
    }

    public static void setActiveProject(Context context, Project project) {
        if (project == null) return;
        currentActiveProject = project;
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_ACTIVE_PROJECT, project.getName()).apply();
        notifyProjectChanged(project);
    }

    public static synchronized Project createProject(Context context, String name, String description, boolean includeSampleData) {
        return createProjectWithSample(context, name, description,
                includeSampleData ? SampleDataset.AUTO : null);
    }

    public static synchronized Project createSampleProject(Context context, String name, SampleDataset sample) {
        if (sample == null) {
            throw new ProjectOperationException(FailureReason.INVALID_NAME);
        }
        return createProjectWithSample(context, name, "", sample);
    }

    private static Project createProjectWithSample(Context context, String name, String description, SampleDataset sample) {
        File projectDir = createProjectDirectory(getRootDirectory(context), name);
        try {
            if (sample != null) {
                populateSampleData(context, projectDir, sample);
            }
        } catch (IOException e) {
            // Only remove an empty directory; do not remove files that arrived separately.
            projectDir.delete();
            throw new ProjectOperationException(FailureReason.STORAGE_ERROR, e);
        }

        Project project = new Project(projectDir.getName(), projectDir);
        project.setDescription(description);
        setActiveProject(context, project);
        return project;
    }

    public static synchronized boolean deleteProject(Context context, Project project) {
        if (project == null || project.getProjectDir() == null) return false;
        deleteRecursive(project.getProjectDir());

        List<Project> remaining = getProjects(context);
        if (remaining.isEmpty()) {
            createDefaultProject(context, "Default Workspace");
        } else {
            setActiveProject(context, remaining.get(0));
        }
        return true;
    }

    public static synchronized Project renameProject(Context context, Project project, String newName) {
        if (project == null || project.getProjectDir() == null) {
            throw new ProjectOperationException(FailureReason.STORAGE_ERROR);
        }
        File newDir = renameProjectDirectory(getRootDirectory(context), project.getProjectDir(), newName);
        if (newDir.equals(project.getProjectDir())) return project;
        Project updated = new Project(newDir.getName(), newDir);
        updated.setDescription(project.getDescription());
        setActiveProject(context, updated);
        return updated;
    }

    private static String validateProjectName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new ProjectOperationException(FailureReason.INVALID_NAME);
        }
        String trimmed = name.trim();
        // Hidden projects are omitted by getProjects, so they must not be created either.
        if (trimmed.startsWith(".")) {
            throw new ProjectOperationException(FailureReason.INVALID_NAME);
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char character = trimmed.charAt(i);
            if (Character.isISOControl(character) || "\\/:*?\"<>|".indexOf(character) >= 0) {
                throw new ProjectOperationException(FailureReason.INVALID_NAME);
            }
        }
        return trimmed;
    }

    /** Reserve a new workspace without ever reusing an existing file or directory. */
    static synchronized File createProjectDirectory(File root, String name) {
        String safeName = validateProjectName(name);
        ensureRootDirectory(root);
        rejectNameCollision(root, safeName, null);
        File projectDir = new File(root, safeName);
        // mkdir (rather than mkdirs) atomically refuses a directory created meanwhile.
        if (!projectDir.mkdir()) {
            if (projectDir.exists()) {
                throw new ProjectOperationException(FailureReason.NAME_EXISTS);
            }
            throw new ProjectOperationException(FailureReason.STORAGE_ERROR);
        }
        return projectDir;
    }

    static synchronized File renameProjectDirectory(File root, File currentDir, String name) {
        String safeName = validateProjectName(name);
        ensureRootDirectory(root);
        try {
            if (!currentDir.isDirectory()
                    || !root.getCanonicalFile().equals(currentDir.getCanonicalFile().getParentFile())) {
                throw new ProjectOperationException(FailureReason.STORAGE_ERROR);
            }
        } catch (IOException e) {
            throw new ProjectOperationException(FailureReason.STORAGE_ERROR, e);
        }
        if (currentDir.getName().equalsIgnoreCase(safeName)) return currentDir;
        rejectNameCollision(root, safeName, currentDir);
        File newDir = new File(root, safeName);
        try {
            // No REPLACE_EXISTING: a destination created meanwhile must remain intact.
            Files.move(currentDir.toPath(), newDir.toPath());
        } catch (FileAlreadyExistsException e) {
            throw new ProjectOperationException(FailureReason.NAME_EXISTS, e);
        } catch (IOException e) {
            throw new ProjectOperationException(FailureReason.STORAGE_ERROR, e);
        }
        return newDir;
    }

    private static void ensureRootDirectory(File root) {
        if ((!root.isDirectory() && !root.mkdirs()) || !root.isDirectory()) {
            throw new ProjectOperationException(FailureReason.STORAGE_ERROR);
        }
    }

    private static void rejectNameCollision(File root, String name, File ownDirectory) {
        File[] entries = root.listFiles();
        if (entries == null) {
            throw new ProjectOperationException(FailureReason.STORAGE_ERROR);
        }
        for (File entry : entries) {
            if (entry.getName().equalsIgnoreCase(name) && !entry.equals(ownDirectory)) {
                throw new ProjectOperationException(FailureReason.NAME_EXISTS);
            }
        }
    }

    private static void populateSampleData(Context context, File projectDir, SampleDataset sample) throws IOException {
        try (InputStream is = context.getAssets().open(sample.assetName)) {
            populateSampleFiles(projectDir, sample, is);
        }
    }

    static void populateSampleFiles(File projectDir, SampleDataset sample, InputStream dataset) throws IOException {
        File targetCsv = new File(projectDir, sample.assetName);
        writeNewFile(targetCsv, dataset);
        File targetDo = new File(projectDir, "analysis.do");
        String script = sampleAnalysisScript(sample);
        try (InputStream is = new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8))) {
            writeNewFile(targetDo, is);
        } catch (IOException e) {
            // The CSV was created by this invocation; leave any pre-existing script alone.
            targetCsv.delete();
            throw e;
        }
    }

    static String sampleAnalysisScript(SampleDataset sample) {
        if (sample == SampleDataset.CENSUS) {
            return "use census.csv\n" +
                    "describe\n" +
                    "summarize pop pop65p medage\n";
        }
        return
                "sysuse auto\n" +
                "describe\n" +
                "summarize price mpg weight, detail\n" +
                "tabulate foreign\n" +
                "correlate price mpg weight\n" +
                "regress price mpg weight, robust\n" +
                "test mpg = 0\n" +
                "scatter price weight\n";
    }

    /** CREATE_NEW prevents sample initialization from truncating user data. */
    static void writeNewFile(File target, InputStream source) throws IOException {
        boolean created = false;
        try (OutputStream out = Files.newOutputStream(target.toPath(),
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            created = true;
            byte[] buffer = new byte[4096];
            int read;
            while ((read = source.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        } catch (IOException e) {
            if (created) target.delete();
            throw e;
        }
    }

    private static void deleteRecursive(File fileOrDirectory) {
        if (fileOrDirectory.isDirectory()) {
            File[] children = fileOrDirectory.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursive(child);
                }
            }
        }
        fileOrDirectory.delete();
    }
}
