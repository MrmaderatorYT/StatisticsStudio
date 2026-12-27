package com.ccs.statisticstudio.model;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

public class DatasetProperties implements Serializable {
    private String name;
    private String label;
    private String filename;
    private long lastModified;
    private String notes;
    /** Named value label sets, including those no variable uses yet. */
    private Map<String, Map<Long, String>> valueLabelSets;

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

    /** The named value label sets, live; see {@link DataFrame#valueLabelSets()} for all of them. */
    Map<String, Map<Long, String>> getValueLabelSets() {
        if (valueLabelSets == null) valueLabelSets = new HashMap<>();
        return valueLabelSets;
    }

    /** An independent copy, so later changes to the labels do not reach it. */
    DatasetProperties copy() {
        DatasetProperties p = new DatasetProperties(name);
        p.label = label;
        p.filename = filename;
        p.lastModified = lastModified;
        p.notes = notes;
        for (Map.Entry<String, Map<Long, String>> e : getValueLabelSets().entrySet()) {
            p.getValueLabelSets().put(e.getKey(), new HashMap<>(e.getValue()));
        }
        return p;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }
}
