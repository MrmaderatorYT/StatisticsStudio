package com.ccs.statisticstudio.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class Series implements Serializable {
    private final VariableMeta meta;
    private double[] doubleData;
    private List<String> stringData;
    private int size;

    public Series(VariableMeta meta, int initialCapacity) {
        this.meta = meta;
        this.size = 0;
        if (meta.getType() == ColumnType.STRING) {
            this.stringData = new ArrayList<>(Math.max(initialCapacity, 16));
            this.doubleData = null;
        } else {
            this.doubleData = new double[Math.max(initialCapacity, 16)];
            Arrays.fill(this.doubleData, Double.NaN);
            this.stringData = null;
        }
    }

    public Series(VariableMeta meta, double[] data) {
        this.meta = meta;
        this.doubleData = Arrays.copyOf(data, data.length);
        this.size = data.length;
        this.stringData = null;
    }

    public Series(VariableMeta meta, List<String> data) {
        this.meta = meta;
        this.stringData = new ArrayList<>(data);
        this.size = data.size();
        this.doubleData = null;
    }

    public VariableMeta getMeta() {
        return meta;
    }

    public String getName() {
        return meta.getName();
    }

    public ColumnType getType() {
        return meta.getType();
    }

    public int size() {
        return size;
    }

    public boolean isNumeric() {
        return meta.getType() != ColumnType.STRING;
    }

    public double getDouble(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("Index " + index + " out of bounds for size " + size);
        }
        if (isNumeric()) {
            return doubleData[index];
        } else {
            try {
                String s = stringData.get(index);
                if (s == null || s.trim().isEmpty() || s.equals(".")) {
                    return Double.NaN;
                }
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                return Double.NaN;
            }
        }
    }

    public String getString(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("Index " + index + " out of bounds for size " + size);
        }
        if (isNumeric()) {
            double val = doubleData[index];
            if (StatMissingValue.isMissing(val)) {
                // Prints "." for system missing and ".a" .. ".z" for the extended codes,
                // so a value read from a .dta file keeps the meaning its author gave it.
                return StatMissingValue.format(val);
            }
            String valLabel = meta.getLabelForValue(val);
            if (valLabel != null) {
                return valLabel;
            }
            if (meta.getType() == ColumnType.INTEGER || Math.abs(val - Math.round(val)) < 1e-9) {
                return String.valueOf(Math.round(val));
            }
            return String.format(java.util.Locale.US, "%.3f", val);
        } else {
            String s = stringData.get(index);
            return (s == null) ? "" : s;
        }
    }

    public void addDouble(double value) {
        ensureCapacity(size + 1);
        doubleData[size++] = value;
    }

    public void addString(String value) {
        if (stringData == null) {
            stringData = new ArrayList<>();
        }
        stringData.add(value != null ? value : "");
        size++;
    }

    /**
     * Lengthens the series by {@code count} missing values in one step.
     *
     * <p>Row by row through {@link #addDouble} this costs a bounds check and a possible
     * doubling copy per observation; {@code set obs 3000000} spent most of its time there.
     * One capacity request and one fill do the same work.
     */
    public void appendMissing(int count) {
        if (count <= 0) return;
        if (isNumeric()) {
            ensureCapacity(size + count);
            Arrays.fill(doubleData, size, size + count, Double.NaN);
        } else {
            if (stringData == null) {
                stringData = new ArrayList<>();
            }
            if (stringData instanceof ArrayList) {
                ((ArrayList<String>) stringData).ensureCapacity(size + count);
            }
            for (int i = 0; i < count; i++) {
                stringData.add("");
            }
        }
        size += count;
    }

    public void setDouble(int index, double value) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("Index " + index + " out of bounds for size " + size);
        }
        if (isNumeric()) {
            doubleData[index] = value;
        }
    }

    public void setString(int index, String value) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("Index " + index + " out of bounds for size " + size);
        }
        if (!isNumeric()) {
            stringData.set(index, value);
        }
    }

    public void remove(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("Index " + index + " out of bounds for size " + size);
        }
        if (isNumeric()) {
            System.arraycopy(doubleData, index + 1, doubleData, index, size - index - 1);
            doubleData[size - 1] = Double.NaN;
            size--;
        } else {
            stringData.remove(index);
            size--;
        }
    }

    public double[] getRawDoubleArray() {
        if (doubleData == null) {
            double[] res = new double[size];
            for (int i = 0; i < size; i++) {
                res[i] = getDouble(i);
            }
            return res;
        }
        if (doubleData.length == size) {
            return doubleData;
        }
        return Arrays.copyOf(doubleData, size);
    }

    private void ensureCapacity(int minCapacity) {
        if (doubleData != null && minCapacity > doubleData.length) {
            int newCap = Math.max(doubleData.length * 2, minCapacity);
            double[] copy = new double[newCap];
            System.arraycopy(doubleData, 0, copy, 0, size);
            Arrays.fill(copy, size, newCap, Double.NaN);
            doubleData = copy;
        }
    }

    public Series copy() {
        return copy(meta);
    }

    /** The same values under another description of the same storage type. */
    Series copy(VariableMeta meta) {
        if (isNumeric()) {
            return new Series(meta, Arrays.copyOf(doubleData, size));
        } else {
            return new Series(meta, new ArrayList<>(stringData));
        }
    }
}
