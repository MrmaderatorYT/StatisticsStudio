package com.ccs.statisticstudio.ui;

import android.content.Context;
import android.os.Build;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;
import androidx.recyclerview.widget.RecyclerView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.project.Project;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class WelcomeProjectsAdapter extends RecyclerView.Adapter<WelcomeProjectsAdapter.ViewHolder> {

    public interface OnProjectActionListener {
        void onOpenProject(Project project);
        void onRenameProject(Project project);
        void onDeleteProject(Project project);
    }

    private final List<Project> originalList = new ArrayList<>();
    private final List<Project> filteredList = new ArrayList<>();
    private final OnProjectActionListener listener;

    /**
     * Tints used for the project avatar, chosen by hashing the project name so a project
     * keeps the same colour between sessions. Held as resource ids rather than literals,
     * per the zero-hardcode standard.
     */
    private static final int[] AVATAR_COLOR_RES = new int[]{
            R.color.avatar_blue,
            R.color.avatar_amber,
            R.color.avatar_red,
            R.color.avatar_gold,
            R.color.avatar_purple,
            R.color.avatar_teal,
            R.color.avatar_rose,
            R.color.avatar_orange,
    };


    public WelcomeProjectsAdapter(List<Project> projects, OnProjectActionListener listener) {
        this.listener = listener;
        setProjects(projects);
    }

    public void setProjects(List<Project> projects) {
        originalList.clear();
        filteredList.clear();
        if (projects != null) {
            originalList.addAll(projects);
            filteredList.addAll(projects);
        }
        notifyDataSetChanged();
    }

    public void filter(String query) {
        filteredList.clear();
        if (query == null || query.trim().isEmpty()) {
            filteredList.addAll(originalList);
        } else {
            String lower = query.toLowerCase(Locale.ROOT).trim();
            for (Project p : originalList) {
                if (p.getName().toLowerCase(Locale.ROOT).contains(lower) ||
                        p.getProjectDir().getAbsolutePath().toLowerCase(Locale.ROOT).contains(lower)) {
                    filteredList.add(p);
                }
            }
        }
        notifyDataSetChanged();
    }

    public int getFilteredCount() {
        return filteredList.size();
    }

    public Project getFirstVisibleProject() {
        return filteredList.isEmpty() ? null : filteredList.get(0);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_welcome_project, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Project project = filteredList.get(position);
        Context context = holder.itemView.getContext();

        holder.tvName.setText(project.getName());
        holder.tvPath.setText(project.getProjectDir().getAbsolutePath());

        // Dynamic 2-letter avatar initials and color (JavaDroid style)
        String initials = getAvatarInitials(project.getName());
        holder.tvAvatar.setText(initials);
        int avatarColor = androidx.core.content.ContextCompat.getColor(
                holder.itemView.getContext(), getAvatarColorRes(project.getName()));
        holder.tvAvatar.getBackground().mutate().setTint(avatarColor);

        // Click to open project
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onOpenProject(project);
        });

        // Hardware keyboard: Enter key opens project
        holder.itemView.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_DPAD_CENTER)) {
                if (listener != null) listener.onOpenProject(project);
                return true;
            }
            return false;
        });

        // Mouse hover pointer
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            holder.itemView.setPointerIcon(PointerIcon.getSystemIcon(context, PointerIcon.TYPE_HAND));
            holder.btnMenu.setPointerIcon(PointerIcon.getSystemIcon(context, PointerIcon.TYPE_HAND));
        }

        // 3-dots Context Menu
        holder.btnMenu.setOnClickListener(v -> showPopupMenu(v, project));
    }

    private void showPopupMenu(View anchor, Project project) {
        Context context = anchor.getContext();
        PopupMenu popup = new PopupMenu(context, anchor);
        popup.getMenu().add(0, 1, 0, context.getString(R.string.menu_project_open));
        popup.getMenu().add(0, 2, 1, context.getString(R.string.menu_project_rename));
        popup.getMenu().add(0, 3, 2, context.getString(R.string.menu_project_delete));

        popup.setOnMenuItemClickListener(item -> {
            if (listener == null) return false;
            switch (item.getItemId()) {
                case 1:
                    listener.onOpenProject(project);
                    return true;
                case 2:
                    listener.onRenameProject(project);
                    return true;
                case 3:
                    listener.onDeleteProject(project);
                    return true;
            }
            return false;
        });
        popup.show();
    }

    private String getAvatarInitials(String name) {
        if (name == null || name.trim().isEmpty()) return "ST";
        String clean = name.trim();
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2) {
            String f = parts[0].substring(0, 1).toUpperCase(Locale.ROOT);
            String s = parts[1].substring(0, 1).toUpperCase(Locale.ROOT);
            return f + s;
        } else if (clean.length() >= 2) {
            return clean.substring(0, 2).toUpperCase(Locale.ROOT);
        } else {
            return clean.toUpperCase(Locale.ROOT);
        }
    }

    private int getAvatarColorRes(String name) {
        int hash = Math.abs(name != null ? name.hashCode() : 0);
        return AVATAR_COLOR_RES[hash % AVATAR_COLOR_RES.length];
    }

    @Override
    public int getItemCount() {
        return filteredList.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvAvatar;
        TextView tvName;
        TextView tvPath;
        ImageButton btnMenu;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvAvatar = itemView.findViewById(R.id.tvProjectAvatar);
            tvName = itemView.findViewById(R.id.tvProjectName);
            tvPath = itemView.findViewById(R.id.tvProjectPath);
            btnMenu = itemView.findViewById(R.id.btnProjectMenu);
        }
    }
}
