package com.ccs.statisticstudio.model;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

public class VariableMeta implements Serializable {
    private String name;
    private String label;
    private ColumnType type;
    private String format;
    private String valueLabelName;
    private Map<Long, String> valueLabels;

    public VariableMeta(String name, ColumnType type) {
        this.name = name;
        this.label = "";
        this.type = type;
        this.format = (type == ColumnType.STRING) ? "%-15s" : "%9.2f";
        this.valueLabelName = "";
        this.valueLabels = new HashMap<>();
    }

    public VariableMeta(String name, String label, ColumnType type) {
        this(name, type);
        this.label = (label != null) ? label : "";
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getLabel() {
        return (label != null && !label.isEmpty()) ? label : name;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public ColumnType getType() {
        return type;
    }

    public void setType(ColumnType type) {
        this.type = type;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getValueLabelName() {
        return valueLabelName;
    }

    public void setValueLabelName(String valueLabelName) {
        this.valueLabelName = valueLabelName;
    }

    public Map<Long, String> getValueLabels() {
        return valueLabels;
    }

    public void addValueLabel(long value, String text) {
        if (valueLabels == null) {
            valueLabels = new HashMap<>();
        }
        valueLabels.put(value, text);
    }

    /** Replaces the whole set of value labels; the map is copied. */
    public void setValueLabels(String setName, Map<Long, String> labels) {
        valueLabelName = setName;
        valueLabels = labels != null ? new HashMap<>(labels) : new HashMap<>();
    }

    /** An independent copy: changing its labels leaves this one alone. */
    public VariableMeta copy() {
        VariableMeta meta = new VariableMeta(name, label, type);
        meta.format = format;
        meta.setValueLabels(valueLabelName, valueLabels);
        return meta;
    }

    public String getLabelForValue(double val) {
        if (valueLabels != null && !valueLabels.isEmpty()) {
            long l = (long) Math.round(val);
            if (Math.abs(val - l) < 1e-6 && valueLabels.containsKey(l)) {
                return valueLabels.get(l);
            }
        }
        return null;
    }
}
