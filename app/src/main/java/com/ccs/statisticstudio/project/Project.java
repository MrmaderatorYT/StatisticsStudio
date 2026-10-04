package com.ccs.statisticstudio.project;

import java.io.File;
import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class Project implements Serializable {
    private String name;
    private File projectDir;
    private String description;
    private long createdAt;

    public Project(String name, File projectDir) {
        this.name = name;
        this.projectDir = projectDir;
        this.createdAt = System.currentTimeMillis();
        this.description = "";
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public File getProjectDir() {
        return projectDir;
    }

    public void setProjectDir(File projectDir) {
        this.projectDir = projectDir;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getLastModified() {
        if (projectDir != null && projectDir.exists()) {
            return projectDir.lastModified();
        }
        return createdAt;
    }

    public String getLastModifiedFormatted() {
        SimpleDateFormat sdf = new SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault());
        return sdf.format(new Date(getLastModified()));
    }

    public File getFile(String relativeName) {
        if (projectDir == null) return null;
        return new File(projectDir, relativeName);
    }

    public List<File> getAllFiles() {
        List<File> result = new ArrayList<>();
        if (projectDir == null || !projectDir.exists()) return result;
        File[] files = projectDir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.isHidden()) {
                    result.add(f);
                }
            }
        }
        return result;
    }

    public List<File> getDataFiles() {
        List<File> result = new ArrayList<>();
        for (File f : getAllFiles()) {
            String n = f.getName().toLowerCase();
            if (n.endsWith(".csv") || n.endsWith(".dta")) {
                result.add(f);
            }
        }
        return result;
    }

    public List<File> getDoFiles() {
        List<File> result = new ArrayList<>();
        for (File f : getAllFiles()) {
            String n = f.getName().toLowerCase();
            if (n.endsWith(".do")) {
                result.add(f);
            }
        }
        return result;
    }

    public int getFileCount() {
        return getAllFiles().size();
    }

    @Override
    public String toString() {
        return name;
    }
}
