package com.ccs.statisticstudio.ui;

import android.app.Dialog;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectArchive;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.project.ProjectMessages;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class ProjectsBottomSheet extends BottomSheetDialogFragment {

    public interface OnProjectSelectedListener {
        void onProjectSelected(Project project);
    }

    private OnProjectSelectedListener listener;
    private RecyclerView rvProjects;
    private TextView tvEmptyProjects;
    private TextView tvSheetRootPath;
    private ProjectAdapter adapter;
    private final List<Project> projectList = new ArrayList<>();
    private Project activeProject;
    private Project pendingBackup;

    // Storage Access Framework pickers: any document provider works, Google Drive included.
    private final ActivityResultLauncher<String> backupLauncher = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/zip"), this::onBackupTarget);
    private final ActivityResultLauncher<String[]> restoreLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::onRestoreSource);

    public ProjectsBottomSheet() {}

    public ProjectsBottomSheet(OnProjectSelectedListener listener) {
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.layout_projects_sheet, container, false);

        rvProjects = view.findViewById(R.id.rvProjects);
        tvEmptyProjects = view.findViewById(R.id.tvEmptyProjects);
        tvSheetRootPath = view.findViewById(R.id.tvSheetRootPath);
        View btnNewProject = view.findViewById(R.id.btnNewProject);

        Context context = requireContext();
        File root = ProjectManager.getRootDirectory(context);
        tvSheetRootPath.setText(getString(R.string.path_documents, root.getName()));

        rvProjects.setLayoutManager(new LinearLayoutManager(context));
        adapter = new ProjectAdapter();
        rvProjects.setAdapter(adapter);

        btnNewProject.setOnClickListener(v -> showCreateProjectDialog());
        view.findViewById(R.id.btnBackupProject).setOnClickListener(v -> startBackup());
        view.findViewById(R.id.btnRestoreProject).setOnClickListener(v -> restoreLauncher.launch(
                new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"}));

        reloadProjects();

        return view;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
            }
        });
        return dialog;
    }

    private void startBackup() {
        Project p = ProjectManager.getActiveProject(requireContext());
        if (p == null || p.getProjectDir() == null) {
            Toast.makeText(requireContext(), R.string.msg_backup_no_project, Toast.LENGTH_SHORT).show();
            return;
        }
        pendingBackup = p;
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(new java.util.Date());
        backupLauncher.launch(p.getName() + "-" + stamp + ".zip");
    }

    private void onBackupTarget(Uri uri) {
        Project p = pendingBackup;
        pendingBackup = null;
        if (uri == null || p == null) return;
        Context app = requireContext().getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String msg;
            try (OutputStream out = app.getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new java.io.IOException("cannot open destination");
                int n = ProjectArchive.backup(p.getProjectDir(), out);
                msg = app.getString(R.string.msg_backup_done, p.getName(), n);
            } catch (Exception e) {
                msg = app.getString(R.string.msg_backup_failed, String.valueOf(e.getMessage()));
            }
            String text = msg;
            main.post(() -> Toast.makeText(app, text, Toast.LENGTH_LONG).show());
        }, "project-backup").start();
    }

    private void onRestoreSource(Uri uri) {
        if (uri == null) return;
        Context app = requireContext().getApplicationContext();
        File root = ProjectManager.getRootDirectory(app);
        String fallback = uri.getLastPathSegment();
        if (fallback != null) {
            int slash = Math.max(fallback.lastIndexOf('/'), fallback.lastIndexOf(':'));
            fallback = fallback.substring(slash + 1).replaceAll("(?i)\\.zip$", "");
        }
        String name = fallback;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String msg;
            try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("cannot open archive");
                File dir = ProjectArchive.restore(in, root, name);
                msg = app.getString(R.string.msg_restore_done, dir.getName());
            } catch (Exception e) {
                msg = app.getString(R.string.msg_restore_failed, String.valueOf(e.getMessage()));
            }
            String text = msg;
            main.post(() -> {
                Toast.makeText(app, text, Toast.LENGTH_LONG).show();
                if (isAdded()) reloadProjects();
            });
        }, "project-restore").start();
    }

    private void reloadProjects() {
        Context context = getContext();
        if (context == null) return;

        projectList.clear();
        projectList.addAll(ProjectManager.getProjects(context));
        activeProject = ProjectManager.getActiveProject(context);

        if (projectList.isEmpty()) {
            tvEmptyProjects.setVisibility(View.VISIBLE);
            rvProjects.setVisibility(View.GONE);
        } else {
            tvEmptyProjects.setVisibility(View.GONE);
            rvProjects.setVisibility(View.VISIBLE);
        }

        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void showCreateProjectDialog() {
        Context context = requireContext();
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_new_project, null, false);
        EditText etName = dialogView.findViewById(R.id.etNewProjectName);
        CheckBox cbSample = dialogView.findViewById(R.id.cbIncludeSampleData);

        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.dialog_new_project_title)
                .setView(dialogView)
                .setPositiveButton(R.string.btn_create, null)
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    String name = etName.getText().toString().trim();
                    if (name.isEmpty()) {
                        name = getString(R.string.project_default_name, projectList.size() + 1);
                    }
                    boolean sample = cbSample.isChecked();
                    Project created = ProjectManager.createProject(context, name, "", sample);
                    if (listener != null) {
                        listener.onProjectSelected(created);
                    }
                    dialog.dismiss();
                    dismiss();
                } catch (ProjectManager.ProjectOperationException e) {
                    etName.setError(ProjectMessages.error(context, e));
                }
        }));
        dialog.show();
    }

    private void confirmDeleteProject(Project project) {
        Context context = requireContext();
        if (projectList.size() <= 1) {
            Toast.makeText(context, R.string.msg_cannot_delete_only, Toast.LENGTH_SHORT).show();
            return;
        }

        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.dialog_delete_title)
                .setMessage(getString(R.string.dialog_delete_message, project.getName()))
                .setPositiveButton(R.string.btn_delete, (dialog, which) -> {
                    ProjectManager.deleteProject(context, project);
                    activeProject = ProjectManager.getActiveProject(context);
                    if (listener != null) {
                        listener.onProjectSelected(activeProject);
                    }
                    reloadProjects();
                    Toast.makeText(context, getString(R.string.msg_project_deleted, project.getName()),
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private class ProjectAdapter extends RecyclerView.Adapter<ProjectAdapter.ViewHolder> {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_project_card, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Project p = projectList.get(position);
            boolean isActive = activeProject != null && p.getName().equalsIgnoreCase(activeProject.getName());

            holder.tvName.setText(p.getName());
            holder.tvMeta.setText(getString(R.string.project_files_meta, p.getFileCount(), p.getLastModifiedFormatted()));
            holder.tvPath.setText(p.getProjectDir().getAbsolutePath());
            holder.tvActiveBadge.setVisibility(isActive ? View.VISIBLE : View.GONE);

            holder.itemView.setOnClickListener(v -> {
                if (!isActive) {
                    ProjectManager.setActiveProject(requireContext(), p);
                    if (listener != null) {
                        listener.onProjectSelected(p);
                    }
                }
                dismiss();
            });

            holder.btnDelete.setOnClickListener(v -> confirmDeleteProject(p));
        }

        @Override
        public int getItemCount() {
            return projectList.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvName, tvMeta, tvPath, tvActiveBadge;
            ImageButton btnDelete;
            ImageView ivIcon;

            ViewHolder(View itemView) {
                super(itemView);
                tvName = itemView.findViewById(R.id.tvItemProjectName);
                tvMeta = itemView.findViewById(R.id.tvItemProjectMeta);
                tvPath = itemView.findViewById(R.id.tvItemProjectPath);
                tvActiveBadge = itemView.findViewById(R.id.tvItemActiveBadge);
                btnDelete = itemView.findViewById(R.id.btnItemDeleteProject);
                ivIcon = itemView.findViewById(R.id.ivProjectIcon);
            }
        }
    }
}
