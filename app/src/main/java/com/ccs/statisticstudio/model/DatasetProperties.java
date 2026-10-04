package com.ccs.statisticstudio.model;

import java.io.Serializable;

public class DatasetProperties implements Serializable {
    private String name;
    private String label;
    private String filename;
    private long lastModified;
    private String notes;

    public DatasetProperties(String name) {
        this.name = name;
        this.label = "";
        this.filename = name;
        this.lastModified = System.currentTimeMillis();
        this.notes = "";
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public long getLastModified() {
        return lastModified;
    }

    public void setLastModified(long lastModified) {
        this.lastModified = lastModified;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }
}
