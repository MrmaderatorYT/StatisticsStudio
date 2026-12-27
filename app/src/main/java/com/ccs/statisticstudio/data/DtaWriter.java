package com.ccs.statisticstudio.data;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Writes a {@link DataFrame} as a Stata release 118 {@code .dta} file — the format
 * Stata 14 through 17 read natively and the one Stata 13 opens after a
 * {@code saveold}-free upgrade.
 *
 * <p>Storage types are chosen to be as narrow as the data allows, exactly as Stata's own
 * {@code compress} would: an integer column becomes {@code byte}, {@code int} or
 * {@code long} depending on its range, a fractional column becomes {@code double}, and a
 * string column becomes {@code str#} unless some value exceeds 2045 bytes, in which case
 * the column is promoted to {@code strL} and its contents move to the heap.
 *
 * <p>Missing values are re-encoded into each type's reserved range, so {@code .} and the
 * extended {@code .a}-{@code .z} survive a write-then-read round trip.
 */
public final class DtaWriter {

    private static final int RELEASE = 118;
    private static final int NAME_WIDTH = 129;
    private static final int FORMAT_WIDTH = 57;
    private static final int VAR_LABEL_WIDTH = 321;
    private static final int MAX_FIXED_STRING = 2045;

    private static final int TYPE_STRL = 32768;
    private static final int TYPE_DOUBLE = 65526;
    private static final int TYPE_LONG = 65528;
    private static final int TYPE_INT = 65529;
    private static final int TYPE_BYTE = 65530;

    private DtaWriter() {
    }

    /** Storage decision for one column. */
    private static class ColumnPlan {
        Series series;
        int typeCode;
        int width;
        /** Position of this column in the dataset, used to key strL pointers. */
        int columnIndex;
    }

    /** Position-tracking output stream, so section offsets can be recorded as they are written. */
    private static class Counting extends OutputStream {
        private final OutputStream out;
        long position;

        Counting(OutputStream out) {
            this.out = out;
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
            position++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            position += len;
        }

        @Override
        public void flush() throws IOException {
            out.flush();
        }

        @Override
        public void close() throws IOException {
            out.close();
        }
    }

    /** Writes {@code df} to {@code file} in release 118 format, little-endian. */
    public static void write(DataFrame df, File file) throws IOException {
        List<ColumnPlan> plans = planColumns(df);
        int nVars = plans.size();
        int nObs = df.getRowCount();

        // strL values are collected first so the data matrix can point at them.
        Map<String, long[]> strlPointers = new LinkedHashMap<>();
        List<String> strlContents = new ArrayList<>();
        List<long[]> strlKeys = new ArrayList<>();
        assignStrlPointers(plans, nObs, strlPointers, strlContents, strlKeys);

        long[] map = new long[14];

        try (Counting out = new Counting(new BufferedOutputStream(new FileOutputStream(file), 1 << 16))) {
            map[0] = out.position;
            ascii(out, "<stata_dta>");

            ascii(out, "<header>");
            ascii(out, "<release>" + RELEASE + "</release>");
            ascii(out, "<byteorder>LSF</byteorder>");
            ascii(out, "<K>");
            u16(out, nVars);
            ascii(out, "</K>");
            ascii(out, "<N>");
            i64(out, nObs);
            ascii(out, "</N>");

            ascii(out, "<label>");
            byte[] label = truncateUtf8(df.getProperties().getLabel(), 320);
            u16(out, label.length);
            out.write(label, 0, label.length);
            ascii(out, "</label>");

            ascii(out, "<timestamp>");
            byte[] stamp = new SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US)
                    .format(new Date()).getBytes(StandardCharsets.US_ASCII);
            out.write(stamp.length);
            out.write(stamp, 0, stamp.length);
            ascii(out, "</timestamp>");
            ascii(out, "</header>");

            map[1] = out.position;
            ascii(out, "<map>");
            long mapValuesOffset = out.position;
            for (int i = 0; i < 14; i++) {
                i64(out, 0);
            }
            ascii(out, "</map>");

            map[2] = out.position;
            ascii(out, "<variable_types>");
            for (ColumnPlan p : plans) {
                u16(out, p.typeCode);
            }
            ascii(out, "</variable_types>");

            map[3] = out.position;
            ascii(out, "<varnames>");
            for (ColumnPlan p : plans) {
                fixed(out, p.series.getName(), NAME_WIDTH);
            }
            ascii(out, "</varnames>");

            map[4] = out.position;
            ascii(out, "<sortlist>");
            for (int i = 0; i <= nVars; i++) {
                u16(out, 0);
            }
            ascii(out, "</sortlist>");

            map[5] = out.position;
            ascii(out, "<formats>");
            for (ColumnPlan p : plans) {
                fixed(out, displayFormat(p), FORMAT_WIDTH);
            }
            ascii(out, "</formats>");

            map[6] = out.position;
            ascii(out, "<value_label_names>");
            for (ColumnPlan p : plans) {
                VariableMeta labelled = p.series.getMeta();
                // A name whose set is not defined yet is kept, as Stata does.
                String vl = labelled.getValueLabels().isEmpty()
                        ? labelled.getValueLabelName() : valueLabelSetName(labelled);
                if (vl == null) vl = "";
                fixed(out, vl, NAME_WIDTH);
            }
            ascii(out, "</value_label_names>");

            map[7] = out.position;
            ascii(out, "<variable_labels>");
            for (ColumnPlan p : plans) {
                VariableMeta meta = p.series.getMeta();
                String lbl = meta.getLabel();
                // VariableMeta falls back to the name when no label was set; do not
                // persist that fallback as if it were a real label.
                if (lbl.equals(meta.getName())) lbl = "";
                fixed(out, lbl, VAR_LABEL_WIDTH);
            }
            ascii(out, "</variable_labels>");

            map[8] = out.position;
            ascii(out, "<characteristics></characteristics>");

            map[9] = out.position;
            ascii(out, "<data>");
            for (int r = 0; r < nObs; r++) {
                for (ColumnPlan p : plans) {
                    writeCell(out, p, r, strlPointers);
                }
            }
            ascii(out, "</data>");

            map[10] = out.position;
            ascii(out, "<strls>");
            for (int i = 0; i < strlContents.size(); i++) {
                long[] vo = strlKeys.get(i);
                byte[] text = strlContents.get(i).getBytes(StandardCharsets.UTF_8);
                ascii(out, "GSO");
                u32(out, vo[0]);
                i64(out, vo[1]);
                out.write(130); // 130 marks a NUL-terminated text payload
                u32(out, text.length + 1L);
                out.write(text, 0, text.length);
                out.write(0);
            }
            ascii(out, "</strls>");

            map[11] = out.position;
            ascii(out, "<value_labels>");
            writeValueLabels(out, plans, df);
            ascii(out, "</value_labels>");

            map[12] = out.position;
            ascii(out, "</stata_dta>");
            map[13] = out.position;

            out.flush();

            // Patch the placeholder map now that every offset is known.
            try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
                raf.seek(mapValuesOffset);
                byte[] buf = new byte[14 * 8];
                for (int i = 0; i < 14; i++) {
                    long v = map[i];
                    for (int b = 0; b < 8; b++) {
                        buf[i * 8 + b] = (byte) ((v >>> (8 * b)) & 0xFF);
                    }
                }
                raf.write(buf);
            }
        }
    }

    // ---- Planning ----

    private static List<ColumnPlan> planColumns(DataFrame df) {
        List<ColumnPlan> plans = new ArrayList<>();
        int n = df.getRowCount();

        for (Series s : df.getColumns()) {
            ColumnPlan p = new ColumnPlan();
            p.series = s;
            p.columnIndex = plans.size();

            if (!s.isNumeric()) {
                int maxBytes = 0;
                for (int r = 0; r < n; r++) {
                    String v = s.getString(r);
                    if (v == null) continue;
                    maxBytes = Math.max(maxBytes, v.getBytes(StandardCharsets.UTF_8).length);
                }
                if (maxBytes > MAX_FIXED_STRING) {
                    p.typeCode = TYPE_STRL;
                    p.width = 8;
                } else {
                    // Stata has no zero-width string type, so an all-empty column becomes str1.
                    p.width = Math.max(1, maxBytes);
                    p.typeCode = p.width;
                }
                plans.add(p);
                continue;
            }

            boolean allIntegral = s.getType() == ColumnType.INTEGER;
            double min = Double.MAX_VALUE;
            double max = -Double.MAX_VALUE;
            for (int r = 0; r < n; r++) {
                double v = s.getDouble(r);
                if (StatMissingValue.isMissing(v)) continue;
                if (allIntegral && Math.abs(v - Math.rint(v)) > 1e-9) allIntegral = false;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            if (min == Double.MAX_VALUE) {
                min = 0;
                max = 0;
            }

            if (allIntegral && min >= -127 && max <= StatMissingValue.BYTE_MAX_VALID) {
                p.typeCode = TYPE_BYTE;
                p.width = 1;
            } else if (allIntegral && min >= -32767 && max <= StatMissingValue.INT_MAX_VALID) {
                p.typeCode = TYPE_INT;
                p.width = 2;
            } else if (allIntegral && min >= -2147483647.0 && max <= StatMissingValue.LONG_MAX_VALID) {
                p.typeCode = TYPE_LONG;
                p.width = 4;
            } else {
                p.typeCode = TYPE_DOUBLE;
                p.width = 8;
            }
            plans.add(p);
        }
        return plans;
    }

    private static void assignStrlPointers(List<ColumnPlan> plans, int nObs,
                                           Map<String, long[]> pointers,
                                           List<String> contents, List<long[]> keys) {
        for (int c = 0; c < plans.size(); c++) {
            ColumnPlan p = plans.get(c);
            if (p.typeCode != TYPE_STRL) continue;
            for (int r = 0; r < nObs; r++) {
                String v = p.series.getString(r);
                if (v == null || v.isEmpty()) continue;
                // (v, o) identifies a heap entry; using (variable, observation) keeps
                // every pointer unique without needing a de-duplication pass.
                long[] vo = new long[]{c + 1L, r + 1L};
                pointers.put(cellKey(c, r), vo);
                contents.add(v);
                keys.add(vo);
            }
        }
    }

    private static String cellKey(int col, int row) {
        return col + ":" + row;
    }

    private static String displayFormat(ColumnPlan p) {
        String fmt = p.series.getMeta().getFormat();
        if (fmt != null && fmt.startsWith("%")) return fmt;
        switch (p.typeCode) {
            case TYPE_BYTE: return "%8.0g";
            case TYPE_INT: return "%8.0g";
            case TYPE_LONG: return "%12.0g";
            case TYPE_DOUBLE: return "%10.0g";
            case TYPE_STRL: return "%9s";
            default: return "%" + p.width + "s";
        }
    }

    private static String valueLabelSetName(VariableMeta meta) {
        String name = meta.getValueLabelName();
        return (name != null && !name.trim().isEmpty()) ? name.trim() : meta.getName();
    }

    // ---- Cell writing ----

    private static void writeCell(Counting out, ColumnPlan p, int row, Map<String, long[]> strlPointers)
            throws IOException {
        Series s = p.series;
        switch (p.typeCode) {
            case TYPE_BYTE: {
                double v = s.getDouble(row);
                out.write((int) (encodeInteger(v, StatMissingValue.BYTE_MISSING_BASE) & 0xFFL));
                return;
            }
            case TYPE_INT: {
                double v = s.getDouble(row);
                u16(out, (int) (encodeInteger(v, StatMissingValue.INT_MISSING_BASE) & 0xFFFF));
                return;
            }
            case TYPE_LONG: {
                double v = s.getDouble(row);
                i32(out, (int) encodeInteger(v, StatMissingValue.LONG_MISSING_BASE));
                return;
            }
            case TYPE_DOUBLE: {
                double v = StatMissingValue.encodeDouble(s.getDouble(row));
                i64(out, Double.doubleToRawLongBits(v));
                return;
            }
            case TYPE_STRL: {
                long[] vo = strlPointers.get(cellKey(indexOfPlan(p), row));
                // 2-byte v followed by 6-byte o, the release 118 pointer layout.
                if (vo == null) {
                    for (int i = 0; i < 8; i++) {
                        out.write(0);
                    }
                } else {
                    u16(out, (int) vo[0]);
                    uInt(out, vo[1], 6);
                }
                return;
            }
            default: {
                byte[] raw = truncateUtf8(s.getString(row), p.width);
                out.write(raw, 0, raw.length);
                for (int i = raw.length; i < p.width; i++) {
                    out.write(0);
                }
            }
        }
    }

    /**
     * The column index a plan occupies. Set once during planning and cached on the plan,
     * so the strL pointer lookup stays O(1) inside the data loop.
     */
    private static int indexOfPlan(ColumnPlan p) {
        return p.columnIndex;
    }

    private static long encodeInteger(double v, long missingBase) {
        if (!StatMissingValue.isMissing(v)) {
            return Math.round(v);
        }
        int letter = StatMissingValue.letterIndexOf(v);
        return missingBase + (letter < 0 ? 0 : letter + 1);
    }

    private static void writeValueLabels(Counting out, List<ColumnPlan> plans, DataFrame df) throws IOException {
        // One <lbl> table per distinct label set; variables sharing a set share the table.
        Map<String, Map<Long, String>> sets = new LinkedHashMap<>();
        for (ColumnPlan p : plans) {
            VariableMeta meta = p.series.getMeta();
            if (meta.getValueLabels().isEmpty()) continue;
            sets.putIfAbsent(valueLabelSetName(meta), meta.getValueLabels());
        }

        for (Map.Entry<String, Map<Long, String>> e : df.valueLabelSets().entrySet()) {
            if (!e.getValue().isEmpty()) sets.putIfAbsent(e.getKey(), e.getValue());
        }

        for (Map.Entry<String, Map<Long, String>> entry : sets.entrySet()) {
            Map<Long, String> labels = entry.getValue();
            int n = labels.size();

            List<Long> values = new ArrayList<>(labels.keySet());
            values.sort(Long::compareTo);

            int[] offsets = new int[n];
            StringBuilder text = new StringBuilder();
            int cursor = 0;
            for (int i = 0; i < n; i++) {
                offsets[i] = cursor;
                String t = labels.get(values.get(i));
                if (t == null) t = "";
                cursor += t.getBytes(StandardCharsets.UTF_8).length + 1;
                text.append(t).append('\0');
            }
            byte[] txt = text.toString().getBytes(StandardCharsets.UTF_8);
            int tableLen = 4 + 4 + 4 * n + 4 * n + txt.length;

            ascii(out, "<lbl>");
            i32(out, tableLen);
            fixed(out, entry.getKey(), NAME_WIDTH);
            for (int i = 0; i < 3; i++) {
                out.write(0);
            }
            i32(out, n);
            i32(out, txt.length);
            for (int i = 0; i < n; i++) i32(out, offsets[i]);
            for (int i = 0; i < n; i++) i32(out, values.get(i).intValue());
            out.write(txt, 0, txt.length);
            ascii(out, "</lbl>");
        }
    }

    // ---- Primitive writers (little-endian) ----

    private static void ascii(Counting out, String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.US_ASCII);
        out.write(b, 0, b.length);
    }

    private static void fixed(Counting out, String s, int width) throws IOException {
        byte[] raw = truncateUtf8(s, width - 1);
        out.write(raw, 0, raw.length);
        for (int i = raw.length; i < width; i++) {
            out.write(0);
        }
    }

    private static void u16(Counting out, int v) throws IOException {
        uInt(out, v, 2);
    }

    private static void i32(Counting out, int v) throws IOException {
        uInt(out, v & 0xFFFFFFFFL, 4);
    }

    private static void u32(Counting out, long v) throws IOException {
        uInt(out, v, 4);
    }

    private static void i64(Counting out, long v) throws IOException {
        uInt(out, v, 8);
    }

    private static void uInt(Counting out, long v, int bytes) throws IOException {
        for (int i = 0; i < bytes; i++) {
            out.write((int) ((v >>> (8 * i)) & 0xFF));
        }
    }

    /** Truncates on a UTF-8 character boundary so a multi-byte glyph is never cut in half. */
    private static byte[] truncateUtf8(String s, int maxBytes) {
        if (s == null) return new byte[0];
        byte[] raw = s.getBytes(StandardCharsets.UTF_8);
        if (raw.length <= maxBytes) return raw;
        int end = maxBytes;
        while (end > 0 && (raw[end] & 0xC0) == 0x80) {
            end--;
        }
        byte[] out = new byte[end];
        System.arraycopy(raw, 0, out, 0, end);
        return out;
    }
}
