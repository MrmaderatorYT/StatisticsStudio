package com.ccs.statisticstudio.ui;

import android.content.Intent;
import android.database.Cursor;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.PointerIcon;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ccs.statisticstudio.BuildConfig;
import com.ccs.statisticstudio.MainActivity;
import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.project.ProjectMessages;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;

public class WelcomeActivity extends AppCompatActivity implements WelcomeProjectsAdapter.OnProjectActionListener {

    private RecyclerView rvProjects;
    private WelcomeProjectsAdapter adapter;
    private EditText etSearch;
    private View layoutEmpty;
    private MaterialButton btnNewProject;
    private MaterialButton btnOpenProject;
    private MaterialButton btnVcsImport;
    private ImageButton btnSettingsTheme;
    private View navItemProjects;
    private View navItemSamples;
    private View navItemDocs;
    private View navItemPrivacyPolicy;

    private ActivityResultLauncher<String> importCsvLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.init(this);
        ThemeManager.applyTheme(this);

        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_welcome);
        TextView version = findViewById(R.id.tvWelcomeVersion);
        version.setText(BuildConfig.VERSION_NAME);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.welcomeRoot), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // Initialize project manager and default workspace
        try {
            ProjectManager.init(this);
        } catch (ProjectManager.ProjectOperationException e) {
            Toast.makeText(this, ProjectMessages.error(this, e), Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        // Bind Views
        rvProjects = findViewById(R.id.rvWelcomeProjects);
        etSearch = findViewById(R.id.etSearchProjects);
        layoutEmpty = findViewById(R.id.layoutEmptyProjects);
        btnNewProject = findViewById(R.id.btnNewProject);
        btnOpenProject = findViewById(R.id.btnOpenProject);
        btnVcsImport = findViewById(R.id.btnVcsImport);
        btnSettingsTheme = findViewById(R.id.btnSettingsTheme);
        navItemProjects = findViewById(R.id.navItemProjects);
        navItemSamples = findViewById(R.id.navItemSamples);
        navItemDocs = findViewById(R.id.navItemDocs);
        navItemPrivacyPolicy = findViewById(R.id.navItemPrivacyPolicy);

        setupRecyclerView();
        setupSearch();
        setupButtons();
        setupMousePointers();
        setupCsvLauncher();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) loadProjects();
    }

    private void setupRecyclerView() {
        rvProjects.setLayoutManager(new LinearLayoutManager(this));
        adapter = new WelcomeProjectsAdapter(ProjectManager.getProjects(this), this);
        rvProjects.setAdapter(adapter);
    }

    private void loadProjects() {
        List<Project> list = ProjectManager.getProjects(this);
        adapter.setProjects(list);
        if (etSearch != null && etSearch.getText() != null) {
            adapter.filter(etSearch.getText().toString());
        }
        updateEmptyState();
    }

    private void updateEmptyState() {
        if (adapter.getFilteredCount() == 0) {
            layoutEmpty.setVisibility(View.VISIBLE);
            rvProjects.setVisibility(View.GONE);
        } else {
            layoutEmpty.setVisibility(View.GONE);
            rvProjects.setVisibility(View.VISIBLE);
        }
    }

    private void setupSearch() {
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int count, int after) {
                if (adapter != null) {
                    adapter.filter(s != null ? s.toString() : "");
                    updateEmptyState();
                }
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        // Pressing Enter in search field opens the first matching project
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            Project first = adapter.getFirstVisibleProject();
            if (first != null) {
                onOpenProject(first);
                return true;
            }
            return false;
        });
    }

    private void setupButtons() {
        btnNewProject.setOnClickListener(v -> showNewProjectDialog());

        btnOpenProject.setOnClickListener(v -> {
            // If projects exist, open the first or show dialog
            Project active = ProjectManager.getActiveProject(this);
            if (active != null) {
                onOpenProject(active);
            } else {
                showNewProjectDialog();
            }
        });

        btnVcsImport.setOnClickListener(v -> importCsvLauncher.launch("text/*"));

        btnSettingsTheme.setOnClickListener(v -> {
            ThemeBottomSheet sheet = ThemeBottomSheet.newInstance();
            sheet.show(getSupportFragmentManager(), "welcome_theme_sheet");
        });

        navItemSamples.setOnClickListener(v -> showSamplesDialog());
        navItemPrivacyPolicy.setOnClickListener(v -> PrivacyPolicy.open(this));

        navItemDocs.setOnClickListener(v -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle(R.string.nav_documentation);
            builder.setMessage(
                    "Statistics Studio CLI Syntax & Commands:\n\n" +
                    "· sysuse auto - Load built-in 1978 Automobile dataset\n" +
                    "· summarize [varlist] - Detailed summary statistics (Mean, SD, Min, Max)\n" +
                    "· regress depvar indepvars [, robust] - OLS regression with SE\n" +
                    "· ttest varname, by(group) - Two-sample t-test\n" +
                    "· scatter yvar xvar - Interactive scatter plot\n" +
                    "· histogram varname - Distribution histogram\n" +
                    "· browse - Full-screen Data Browser\n" +
                    "· pwd / dir / cd - Project workspace directory management\n" +
                    "· theme [dark|light|amoled|classic] - Instant visual scheme switcher"
            );
            builder.setPositiveButton(android.R.string.ok, null);
            builder.show();
        });
    }

    private void setupMousePointers() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PointerIcon hand = PointerIcon.getSystemIcon(this, PointerIcon.TYPE_HAND);
            btnNewProject.setPointerIcon(hand);
            btnOpenProject.setPointerIcon(hand);
            btnVcsImport.setPointerIcon(hand);
            btnSettingsTheme.setPointerIcon(hand);
            navItemProjects.setPointerIcon(hand);
            navItemSamples.setPointerIcon(hand);
            navItemDocs.setPointerIcon(hand);
            navItemPrivacyPolicy.setPointerIcon(hand);
        }
    }

    private void setupCsvLauncher() {
        importCsvLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) {
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is != null) {
                        String name = getString(R.string.project_imported_name);
                        try (Cursor cursor = getContentResolver().query(uri,
                                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                                name = cursor.getString(0);
                            }
                        }
                        if (name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
                            name = name.substring(0, name.length() - 4);
                        }
                        DataFrame df = CsvManager.loadFromStream(is, name);
                        Project p = ProjectManager.createProject(this, name, "", false);
                        File target = new File(p.getProjectDir(), name + ".csv");
                        CsvManager.exportToFile(df, target);
                        Toast.makeText(this, getString(R.string.msg_project_created, name), Toast.LENGTH_SHORT).show();
                        onOpenProject(p);
                    }
                } catch (ProjectManager.ProjectOperationException e) {
                    Toast.makeText(this, ProjectMessages.error(this, e), Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(this, getString(R.string.msg_import_error,
                            String.valueOf(e.getMessage())), Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void showNewProjectDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.dialog_new_project_title);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 24, 48, 24);

        final EditText input = new EditText(this);
        input.setHint(R.string.dialog_new_project_hint);
        input.setSingleLine(true);
        layout.addView(input);

        final CheckBox cbSample = new CheckBox(this);
        cbSample.setText(R.string.dialog_new_project_check_sample);
        cbSample.setChecked(true);
        cbSample.setPadding(0, 16, 0, 16);
        layout.addView(cbSample);

        builder.setView(layout);
        builder.setPositiveButton(R.string.btn_create, null);
        builder.setNegativeButton(R.string.btn_cancel, null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                Project p = ProjectManager.createProject(this, input.getText().toString(), "", cbSample.isChecked());
                String name = p.getName();
                dialog.dismiss();
                Toast.makeText(this, getString(R.string.msg_project_created, name), Toast.LENGTH_SHORT).show();
                onOpenProject(p);
            } catch (ProjectManager.ProjectOperationException e) {
                input.setError(ProjectMessages.error(this, e));
            }
        }));
        dialog.show();
    }

    private void showSamplesDialog() {
        String[] samples = new String[]{
                getString(R.string.sample_auto_title),
                getString(R.string.sample_census_title)
        };
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.nav_sample_datasets);
        builder.setItems(samples, (dialog, which) -> {
            ProjectManager.SampleDataset sample = which == 0
                    ? ProjectManager.SampleDataset.AUTO : ProjectManager.SampleDataset.CENSUS;
            try {
                Project p = ProjectManager.createSampleProject(this, samples[which], sample);
                Toast.makeText(this, getString(R.string.msg_project_created, p.getName()), Toast.LENGTH_SHORT).show();
                ProjectManager.setActiveProject(this, p);
                Intent intent = new Intent(this, MainActivity.class);
                intent.putExtra(MainActivity.EXTRA_SAMPLE_DATASET, which == 0 ? "auto" : "census");
                startActivity(intent);
            } catch (ProjectManager.ProjectOperationException e) {
                Toast.makeText(this, ProjectMessages.error(this, e), Toast.LENGTH_LONG).show();
            }
        });
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.show();
    }

    @Override
    public void onOpenProject(Project project) {
        if (project == null) return;
        ProjectManager.setActiveProject(this, project);
        Intent intent = new Intent(this, MainActivity.class);
        startActivity(intent);
    }

    @Override
    public void onRenameProject(Project project) {
        if (project == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.dialog_rename_title);

        final EditText input = new EditText(this);
        input.setText(project.getName());
        input.setSelection(project.getName().length());
        builder.setView(input);

        builder.setPositiveButton(R.string.btn_rename, null);
        builder.setNegativeButton(R.string.btn_cancel, null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                Project updated = ProjectManager.renameProject(this, project, input.getText().toString());
                dialog.dismiss();
                if (updated != null && !updated.getName().equals(project.getName())) {
                    Toast.makeText(this, getString(R.string.msg_project_renamed, updated.getName()), Toast.LENGTH_SHORT).show();
                    loadProjects();
                }
            } catch (ProjectManager.ProjectOperationException e) {
                input.setError(ProjectMessages.error(this, e));
            }
        }));
        dialog.show();
    }

    @Override
    public void onDeleteProject(Project project) {
        if (project == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.dialog_delete_title);
        builder.setMessage(getString(R.string.dialog_delete_message, project.getName()));
        builder.setPositiveButton(R.string.btn_delete, (dialog, which) -> {
            boolean success = ProjectManager.deleteProject(this, project);
            if (success) {
                Toast.makeText(this, getString(R.string.msg_project_deleted, project.getName()), Toast.LENGTH_SHORT).show();
                loadProjects();
            }
        });
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.show();
    }

    // Hardware Keyboard shortcuts (Desktop/Chromebook UX)
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean isCtrl = event.isCtrlPressed() || (event.getMetaState() & KeyEvent.META_CTRL_ON) != 0;
            if (isCtrl && event.getKeyCode() == KeyEvent.KEYCODE_N) {
                showNewProjectDialog();
                return true;
            }
            if (isCtrl && event.getKeyCode() == KeyEvent.KEYCODE_F) {
                etSearch.requestFocus();
                return true;
            }
            if (isCtrl && event.getKeyCode() == KeyEvent.KEYCODE_O) {
                btnOpenProject.performClick();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
