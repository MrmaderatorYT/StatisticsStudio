package com.ccs.statisticstudio.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class DataFrame implements Serializable {
    private final Map<String, Series> columns;
    private DatasetProperties properties;
    private int rowCount;

    public DataFrame() {
        this.columns = new LinkedHashMap<>();
        this.properties = new DatasetProperties("untitled");
        this.rowCount = 0;
    }

    public DataFrame(String datasetName) {
        this.columns = new LinkedHashMap<>();
        this.properties = new DatasetProperties(datasetName);
        this.rowCount = 0;
    }

    public DatasetProperties getProperties() {
        return properties;
    }

    public void setProperties(DatasetProperties properties) {
        this.properties = properties;
    }

    public int getRowCount() {
        return rowCount;
    }

    public int getColumnCount() {
        return columns.size();
    }

    public List<String> getColumnNames() {
        return new ArrayList<>(columns.keySet());
    }

    public List<Series> getColumns() {
        return new ArrayList<>(columns.values());
    }

    public boolean hasColumn(String name) {
        if (name == null) return false;
        return findColumnKey(name) != null;
    }

    public Series getColumn(String name) {
        String key = findColumnKey(name);
        return (key != null) ? columns.get(key) : null;
    }

    private String findColumnKey(String name) {
        for (String key : columns.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return key;
            }
        }
        return null;
    }

    public void addColumn(Series series) {
        if (columns.isEmpty()) {
            this.rowCount = series.size();
        } else if (series.size() != this.rowCount) {
            // Adjust length if needed
            while (series.size() < this.rowCount) {
                if (series.isNumeric()) {
                    series.addDouble(Double.NaN);
                } else {
                    series.addString("");
                }
            }
        }
        String existing = findColumnKey(series.getName());
        if (existing != null && !existing.equals(series.getName())) {
            // Keep one entry per name: replacing "Price" with "price" must not leave both.
            columns.remove(existing);
        }
        columns.put(series.getName(), series);
    }

    /**
     * Renames a column, keeping its position in the variable list. Stata's {@code rename}
     * never reorders the dataset, so a plain remove-and-append would be wrong.
     */
    public void renameColumn(String oldName, String newName) {
        String key = findColumnKey(oldName);
        if (key == null) {
            throw new IllegalArgumentException("variable " + oldName + " not found\nr(111);");
        }
        if (!key.equalsIgnoreCase(newName) && findColumnKey(newName) != null) {
            throw new IllegalArgumentException("variable " + newName + " already defined\nr(110);");
        }
        Map<String, Series> rebuilt = new LinkedHashMap<>();
        for (Map.Entry<String, Series> e : columns.entrySet()) {
            if (e.getKey().equals(key)) {
                e.getValue().getMeta().setName(newName);
                rebuilt.put(newName, e.getValue());
            } else {
                rebuilt.put(e.getKey(), e.getValue());
            }
        }
        columns.clear();
        columns.putAll(rebuilt);
    }

    /**
     * Moves {@code names} to the front of the variable list, in the order given; every
     * other column keeps its relative position behind them. This is what {@code order}
     * does without {@code last} or {@code after()}.
     */
    public void moveColumnsFirst(List<String> names) {
        reorderRelative(names, null, true);
    }

    /** Moves {@code names} to the end of the variable list. */
    public void moveColumnsLast(List<String> names) {
        reorderRelative(names, null, false);
    }

    /** Moves {@code names} so they follow {@code anchor}. */
    public void moveColumnsAfter(List<String> names, String anchor) {
        String key = findColumnKey(anchor);
        if (key == null) {
            throw new IllegalArgumentException("variable " + anchor + " not found\nr(111);");
        }
        reorderRelative(names, key, false);
    }

    private void reorderRelative(List<String> names, String anchorKey, boolean toFront) {
        List<String> moving = new ArrayList<>();
        for (String n : names) {
            String key = findColumnKey(n);
            if (key == null) {
                throw new IllegalArgumentException("variable " + n + " not found\nr(111);");
            }
            if (!moving.contains(key)) moving.add(key);
        }
        if (anchorKey != null && moving.contains(anchorKey)) {
            throw new IllegalArgumentException("after(" + anchorKey + ") names a variable being moved\nr(198);");
        }

        List<String> rest = new ArrayList<>();
        for (String key : columns.keySet()) {
            if (!moving.contains(key)) rest.add(key);
        }

        List<String> order = new ArrayList<>();
        if (anchorKey != null) {
            for (String key : rest) {
                order.add(key);
                if (key.equals(anchorKey)) order.addAll(moving);
            }
        } else if (toFront) {
            order.addAll(moving);
            order.addAll(rest);
        } else {
            order.addAll(rest);
            order.addAll(moving);
        }

        Map<String, Series> rebuilt = new LinkedHashMap<>();
        for (String key : order) rebuilt.put(key, columns.get(key));
        columns.clear();
        columns.putAll(rebuilt);
    }

    /**
     * Keeps the observations for which {@code mask} is true, discarding the rest.
     * Rebuilding each column is cheaper than repeated {@link #removeRow(int)}, which
     * shifts the tail of every array on every deleted row.
     */
    public int keepRows(boolean[] mask) {
        if (mask == null || mask.length != rowCount) {
            throw new IllegalArgumentException("row mask length does not match the dataset");
        }
        int kept = 0;
        for (boolean b : mask) if (b) kept++;
        if (kept == rowCount) return 0;

        for (Map.Entry<String, Series> entry : columns.entrySet()) {
            Series old = entry.getValue();
            Series fresh = new Series(old.getMeta(), Math.max(kept, 1));
            for (int i = 0; i < rowCount; i++) {
                if (!mask[i]) continue;
                if (old.isNumeric()) fresh.addDouble(old.getDouble(i));
                else fresh.addString(old.getString(i));
            }
            entry.setValue(fresh);
        }
        int removed = rowCount - kept;
        rowCount = kept;
        return removed;
    }

    /** Drops the observations for which {@code mask} is true; returns how many went. */
    public int dropRows(boolean[] mask) {
        boolean[] keep = new boolean[mask.length];
        for (int i = 0; i < mask.length; i++) keep[i] = !mask[i];
        return keepRows(keep);
    }

    /**
     * Reorders every column by {@code order}, where {@code order[newIndex]} is the row
     * that moves into that slot. Used by the sort commands and by {@code egen}'s
     * group-aware statistics, which build the permutation themselves.
     */
    public void applyRowOrder(int[] order) {
        if (order == null || order.length != rowCount) {
            throw new IllegalArgumentException("row order length does not match the dataset");
        }
        for (Map.Entry<String, Series> entry : columns.entrySet()) {
            Series old = entry.getValue();
            Series fresh = new Series(old.getMeta(), rowCount);
            if (old.isNumeric()) {
                for (int idx : order) fresh.addDouble(old.getDouble(idx));
            } else {
                for (int idx : order) fresh.addString(old.getString(idx));
            }
            entry.setValue(fresh);
        }
    }

    /**
     * Stable multi-key sort. {@code descending[j]} flips the direction of key {@code j},
     * which is what {@code gsort -price make} needs.
     */
    public void sortBy(List<String> keys, boolean[] descending) {
        if (keys == null || keys.isEmpty() || rowCount <= 1) return;
        List<Series> cols = new ArrayList<>();
        for (String k : keys) {
            Series s = getColumn(k);
            if (s == null) {
                throw new IllegalArgumentException("variable " + k + " not found\nr(111);");
            }
            cols.add(s);
        }

        Integer[] idx = new Integer[rowCount];
        for (int i = 0; i < rowCount; i++) idx[i] = i;
        Arrays.sort(idx, (a, b) -> {
            for (int j = 0; j < cols.size(); j++) {
                int cmp = compareRows(cols.get(j), a, b);
                if (cmp != 0) {
                    boolean desc = descending != null && j < descending.length && descending[j];
                    return desc ? -cmp : cmp;
                }
            }
            // Falling back to the original position keeps the sort stable, so a second
            // sort key never silently reshuffles ties from the first.
            return Integer.compare(a, b);
        });

        int[] order = new int[rowCount];
        for (int i = 0; i < rowCount; i++) order[i] = idx[i];
        applyRowOrder(order);
    }

    /** Stata's ordering: missing sorts above every number; strings compare case-sensitively. */
    private static int compareRows(Series s, int i1, int i2) {
        if (s.isNumeric()) {
            double d1 = s.getDouble(i1);
            double d2 = s.getDouble(i2);
            boolean m1 = Double.isNaN(d1);
            boolean m2 = Double.isNaN(d2);
            if (m1 && m2) return 0;
            if (m1) return 1;
            if (m2) return -1;
            return Double.compare(d1, d2);
        }
        return s.getString(i1).compareTo(s.getString(i2));
    }

    public void dropColumn(String name) {
        String key = findColumnKey(name);
        if (key != null) {
            columns.remove(key);
            if (columns.isEmpty()) {
                rowCount = 0;
            }
        }
    }

    public void keepColumns(List<String> toKeep) {
        List<String> all = getColumnNames();
        for (String col : all) {
            boolean keep = false;
            for (String k : toKeep) {
                if (k.equalsIgnoreCase(col)) {
                    keep = true;
                    break;
                }
            }
            if (!keep) {
                dropColumn(col);
            }
        }
    }

    /**
     * Thrown when a dataset would not fit in the heap.
     *
     * <p>Letting the allocation fail instead gives an OutOfMemoryError, which may well
     * land somewhere other than the command that caused it and leaves the session in a
     * state nobody can reason about. Refusing up front keeps the existing data intact.
     */
    public static class NoRoomException extends RuntimeException {
        public NoRoomException(String message) {
            super(message);
        }
    }

    /**
     * Grows every variable by {@code count} missing observations.
     *
     * @throws NoRoomException when the request does not fit in the remaining heap
     */
    public void appendMissingRows(int count) {
        if (count <= 0) return;
        requireRoomFor(count);
        for (Series col : columns.values()) {
            col.appendMissing(count);
        }
        rowCount += count;
    }

    /**
     * Checks that {@code additionalRows} more observations will fit.
     *
     * <p>Eight bytes per numeric cell is the storage itself; the factor of two covers the
     * copy that doubling the backing array makes, since for a moment both the old and the
     * new array are live. String variables are counted at a nominal forty bytes, which is
     * a guess — a long string variable can exceed it — so this is a guard against the
     * obviously impossible request, not a precise accounting.
     */
    public void requireRoomFor(int additionalRows) {
        if (additionalRows <= 0) return;
        long bytesPerRow = 0;
        for (Series col : columns.values()) {
            bytesPerRow += col.isNumeric() ? 8L : 40L;
        }
        if (bytesPerRow == 0) bytesPerRow = 8L;

        long needed = bytesPerRow * additionalRows * 2L;
        Runtime runtime = Runtime.getRuntime();
        long free = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory());
        // Leave a margin: the interface, the console log and the command itself all need
        // to keep running after the dataset has grown.
        long usable = free - (16L * 1024 * 1024);

        if (needed > usable) {
            throw new NoRoomException(String.format(java.util.Locale.US,
                    "no room to add %,d observations\n"
                            + "%,d MB would be needed and %,d MB is available",
                    additionalRows, needed / (1024 * 1024), Math.max(usable, 0) / (1024 * 1024)));
        }
    }

    public void addRow(Map<String, Object> values) {
        for (Series col : columns.values()) {
            Object val = values.get(col.getName());
            if (val == null) {
                // Try case-insensitive lookup
                for (Map.Entry<String, Object> entry : values.entrySet()) {
                    if (entry.getKey().equalsIgnoreCase(col.getName())) {
                        val = entry.getValue();
                        break;
                    }
                }
            }

            if (col.isNumeric()) {
                if (val instanceof Number) {
                    col.addDouble(((Number) val).doubleValue());
                } else if (val instanceof String) {
                    try {
                        col.addDouble(Double.parseDouble((String) val));
                    } catch (Exception e) {
                        col.addDouble(Double.NaN);
                    }
                } else {
                    col.addDouble(Double.NaN);
                }
            } else {
                col.addString(val != null ? val.toString() : "");
            }
        }
        rowCount++;
    }

    public void removeRow(int index) {
        if (index < 0 || index >= rowCount) {
            throw new IndexOutOfBoundsException("Row index out of bounds: " + index);
        }
        for (Series col : columns.values()) {
            col.remove(index);
        }
        rowCount--;
    }

    public void setRowCount(int rowCount) {
        this.rowCount = rowCount;
    }

    public void clear() {
        columns.clear();
        rowCount = 0;
        properties = new DatasetProperties("untitled");
    }

    public DataFrame copy() {
        DataFrame copy = new DataFrame(properties.getName());
        copy.setProperties(properties);
        copy.rowCount = this.rowCount;
        for (Series col : columns.values()) {
            copy.addColumn(col.copy());
        }
        return copy;
    }

    /**
     * A copy that shares nothing with this dataset. {@link #copy()} shares the variables'
     * descriptions, so a label changed afterwards would show in both.
     */
    public DataFrame snapshot() {
        DataFrame copy = new DataFrame(properties.getName());
        copy.setProperties(properties.copy());
        copy.rowCount = this.rowCount;
        for (Series col : columns.values()) {
            copy.addColumn(col.copy(col.getMeta().copy()));
        }
        return copy;
    }

    // ---- Value labels ----

    /**
     * Every value label set by name, codes in ascending order: those defined on their own
     * and those that came with a variable (from a file, {@code encode} or the samples).
     */
    public Map<String, Map<Long, String>> valueLabelSets() {
        Map<String, Map<Long, String>> out = new TreeMap<>();
        for (Map.Entry<String, Map<Long, String>> e : properties.getValueLabelSets().entrySet()) {
            out.put(e.getKey(), new TreeMap<>(e.getValue()));
        }
        for (Series s : columns.values()) {
            Map<Long, String> labels = s.getMeta().getValueLabels();
            if (labels == null || labels.isEmpty()) continue;
            String set = labelSetName(s.getMeta());
            if (!out.containsKey(set)) out.put(set, new TreeMap<>(labels));
        }
        return out;
    }

    /** The set called {@code name}, or {@code null}. */
    public Map<Long, String> findValueLabelSet(String name) {
        return valueLabelSets().get(name);
    }

    /** Stores a set and updates every variable that uses it. */
    public void defineValueLabelSet(String name, Map<Long, String> labels) {
        properties.getValueLabelSets().put(name, new TreeMap<>(labels));
        for (Series s : columns.values()) {
            if (name.equals(labelSetName(s.getMeta()))) s.getMeta().setValueLabels(name, labels);
        }
    }

    /**
     * Makes {@code varName} use the set {@code name}, which may be defined later; an empty
     * name detaches the labels. A set the variable brought with it stays in the dataset.
     */
    public void attachValueLabelSet(String varName, String name) {
        VariableMeta meta = getColumn(varName).getMeta();
        if (meta.getValueLabels() != null && !meta.getValueLabels().isEmpty()) {
            properties.getValueLabelSets().putIfAbsent(labelSetName(meta), new TreeMap<>(meta.getValueLabels()));
        }
        meta.setValueLabels(name, findValueLabelSet(name));
    }

    /** Forgets a set. Variables keep its name, so defining it again labels them again. */
    public void dropValueLabelSet(String name) {
        properties.getValueLabelSets().remove(name);
        for (Series s : columns.values()) {
            if (name.equals(labelSetName(s.getMeta()))) s.getMeta().setValueLabels(name, null);
        }
    }

    /** The name of a variable's set; labels that came without one go by the variable's name. */
    private static String labelSetName(VariableMeta meta) {
        String set = meta.getValueLabelName();
        if (set != null && !set.trim().isEmpty()) return set.trim();
        return meta.getValueLabels() == null || meta.getValueLabels().isEmpty() ? "" : meta.getName();
    }

    public long getMemorySizeBytes() {
        long bytes = 128;
        for (Series s : columns.values()) {
            bytes += 64;
            if (s.isNumeric()) {
                bytes += (long) s.size() * 8;
            } else {
                bytes += (long) s.size() * 32;
            }
        }
        return bytes;
    }

    public void sortBy(String colName, boolean ascending) {
        Series sortCol = getColumn(colName);
        if (sortCol == null || rowCount <= 1) return;

        List<Integer> indices = new ArrayList<>(rowCount);
        for (int i = 0; i < rowCount; i++) {
            indices.add(i);
        }

        indices.sort((i1, i2) -> {
            int cmp;
            if (sortCol.isNumeric()) {
                double d1 = sortCol.getDouble(i1);
                double d2 = sortCol.getDouble(i2);
                if (Double.isNaN(d1) && Double.isNaN(d2)) cmp = 0;
                else if (Double.isNaN(d1)) cmp = 1; // In Stata, missing (.) is greater than any number
                else if (Double.isNaN(d2)) cmp = -1;
                else cmp = Double.compare(d1, d2);
            } else {
                String s1 = sortCol.getString(i1);
                String s2 = sortCol.getString(i2);
                cmp = s1.compareToIgnoreCase(s2);
            }
            return ascending ? cmp : -cmp;
        });

        // Reorder all columns according to indices
        for (Map.Entry<String, Series> entry : columns.entrySet()) {
            Series oldSeries = entry.getValue();
            Series newSeries = new Series(oldSeries.getMeta(), rowCount);
            if (oldSeries.isNumeric()) {
                for (int idx : indices) {
                    newSeries.addDouble(oldSeries.getDouble(idx));
                }
            } else {
                for (int idx : indices) {
                    newSeries.addString(oldSeries.getString(idx));
                }
            }
            entry.setValue(newSeries);
        }
    }
}
