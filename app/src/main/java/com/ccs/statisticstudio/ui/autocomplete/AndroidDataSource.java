package com.ccs.statisticstudio.ui.autocomplete;

import android.content.Context;
import android.os.SystemClock;

import com.ccs.statisticstudio.MainActivity;
import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Feeds the completion engine from the running session: the variables of the dataset in
 * memory, the example datasets in the assets, the files of the working folder, projects,
 * stored models and user programs.
 */
final class AndroidDataSource implements AutocompleteEngine.DataSource {

    private static final long FILE_CACHE_MS = 2000;
    private static final int MAX_FILES = 300;

    private final Context app;
    private List<AutocompleteEngine.DatasetInfo> datasets;
    private boolean datasetsUkrainian;
    private final Map<String, List<AutocompleteEngine.FileInfo>> fileCache = new HashMap<>();
    private final Map<String, Long> fileCacheTime = new HashMap<>();

    AndroidDataSource(Context context) {
        this.app = context.getApplicationContext();
    }

    private static ExecutionContext session() {
        return MainActivity.sharedContext();
    }

    private boolean ukrainian() {
        return "uk".equals(app.getResources().getConfiguration().getLocales().get(0).getLanguage());
    }

    @Override
    public List<AutocompleteEngine.VariableInfo> variables() {
        ExecutionContext ctx = session();
        DataFrame df = ctx == null ? null : ctx.getActiveDataFrame();
        if (df == null) return Collections.emptyList();
        List<AutocompleteEngine.VariableInfo> out = new ArrayList<>();
        for (Series s : df.getColumns()) {
            String label = s.getMeta() == null ? null : s.getMeta().getLabel();
            out.add(new AutocompleteEngine.VariableInfo(s.getName(), typeName(s.getType()), label));
        }
        return out;
    }

    private static String typeName(ColumnType type) {
        if (type == ColumnType.STRING) return "str";
        if (type == ColumnType.INTEGER) return "int";
        return "double";
    }

    @Override
    public synchronized List<AutocompleteEngine.DatasetInfo> datasets() {
        boolean uk = ukrainian();
        if (datasets == null || datasetsUkrainian != uk) {
            List<AutocompleteEngine.DatasetInfo> list = new ArrayList<>();
            String fallback = app.getString(R.string.ac_kind_dataset);
            try {
                String[] assets = app.getAssets().list("");
                if (assets != null) {
                    Arrays.sort(assets);
                    for (String a : assets) {
                        String name = DatasetCatalog.datasetName(a);
                        if (name == null) continue;
                        list.add(new AutocompleteEngine.DatasetInfo(name,
                                DatasetCatalog.describe(name, uk, fallback)));
                    }
                }
            } catch (Exception ignored) {
                // No assets readable: nothing to offer, which is not worth reporting.
            }
            datasets = list;
            datasetsUkrainian = uk;
        }
        return datasets;
    }

    private File workingDir() {
        ExecutionContext ctx = session();
        if (ctx != null) return ctx.getWorkingDir();
        try {
            Project p = ProjectManager.getActiveProject(app);
            if (p != null && p.getProjectDir() != null) return p.getProjectDir();
        } catch (RuntimeException ignored) {
            // Fall through to the private files folder.
        }
        return app.getFilesDir();
    }

    @Override
    public synchronized List<AutocompleteEngine.FileInfo> listFiles(String relativeDir) {
        File dir = relativeDir == null || relativeDir.isEmpty()
                ? workingDir() : new File(workingDir(), relativeDir);
        String key = dir.getAbsolutePath();
        Long at = fileCacheTime.get(key);
        long now = SystemClock.uptimeMillis();
        if (at != null && now - at < FILE_CACHE_MS) return fileCache.get(key);

        List<AutocompleteEngine.FileInfo> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files != null) {
            Arrays.sort(files, (a, b) -> {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            });
            for (File f : files) {
                if (f.isHidden()) continue;
                out.add(new AutocompleteEngine.FileInfo(f.getName(), f.isDirectory()));
                if (out.size() >= MAX_FILES) break;
            }
        }
        fileCache.put(key, out);
        fileCacheTime.put(key, now);
        return out;
    }

    @Override
    public List<String> projects() {
        List<String> out = new ArrayList<>();
        try {
            for (Project p : ProjectManager.getProjects(app)) out.add(p.getName());
        } catch (RuntimeException ignored) {
            // Projects unavailable: offer folders only.
        }
        return out;
    }

    @Override
    public List<String> estimates() {
        ExecutionContext ctx = session();
        if (ctx == null || ctx.getEstimates() == null) return Collections.emptyList();
        return ctx.getEstimates().names();
    }

    @Override
    public List<String> programs() {
        ExecutionContext ctx = session();
        if (ctx == null) return Collections.emptyList();
        List<String> out = new ArrayList<>(ctx.getPrograms().keySet());
        Collections.sort(out);
        return out;
    }
}
