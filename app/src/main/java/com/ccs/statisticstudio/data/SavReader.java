package com.ccs.statisticstudio.data;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reader for SPSS system files (.sav, "$FL2").
 *
 * <p>Handles both byte orders, uncompressed and bytecode-compressed data, variable labels,
 * value labels, discrete user-missing values (mapped to {@code .a}, {@code .b}, {@code .c}
 * like Stata's {@code import spss}), long variable names (record 7.13), the character
 * encoding record (7.20) and SPSS date formats (converted to Stata {@code %td}/{@code %tc}).
 * Not supported: zlib-compressed files ("$FL3"/compression 2) and very long strings
 * (record 7.14, width > 255) which arrive split into their 255-byte segments.
 */
public final class SavReader {

    /** Days from SPSS's epoch (14oct1582) to Stata's (01jan1960). */
    public static final long SPSS_TO_STATA_DAYS = 137775L;

    private SavReader() {
    }

    private static final class Var {
        String shortName;
        String name;
        int width;      // 0 numeric, else string width
        int segments;   // 8-byte slots occupied
        String label;
        double[] missing = new double[0];
        double missLo = Double.NaN, missHi = Double.NaN;
        int printType;
        Map<Double, String> valueLabels;
    }

    private static final class In {
        final InputStream in;
        ByteOrder order = ByteOrder.LITTLE_ENDIAN;
        final byte[] b8 = new byte[8];

        In(InputStream in) {
            this.in = in;
        }

        void fully(byte[] b, int off, int len) throws IOException {
            int n = 0;
            while (n < len) {
                int r = in.read(b, off + n, len - n);
                if (r < 0) throw new EOFException("unexpected end of .sav file");
                n += r;
            }
        }

        byte[] bytes(int len) throws IOException {
            byte[] b = new byte[len];
            fully(b, 0, len);
            return b;
        }

        int int32() throws IOException {
            fully(b8, 0, 4);
            return ByteBuffer.wrap(b8, 0, 4).order(order).getInt();
        }

        double dbl() throws IOException {
            fully(b8, 0, 8);
            return ByteBuffer.wrap(b8, 0, 8).order(order).getDouble();
        }

        double dblFrom(byte[] b) {
            return ByteBuffer.wrap(b, 0, 8).order(order).getDouble();
        }

        boolean tryFully(byte[] b) throws IOException {
            int n = 0;
            while (n < b.length) {
                int r = in.read(b, n, b.length - n);
                if (r < 0) {
                    if (n == 0) return false;
                    throw new EOFException("truncated case in .sav file");
                }
                n += r;
            }
            return true;
        }
    }

    public static DataFrame read(File file, String datasetName) throws IOException {
        try (InputStream raw = new BufferedInputStream(new FileInputStream(file), 1 << 16)) {
            return read(raw, datasetName);
        }
    }

    public static DataFrame read(InputStream raw, String datasetName) throws IOException {
        In in = new In(raw);
        byte[] magic = in.bytes(4);
        String m = new String(magic, StandardCharsets.US_ASCII);
        if (m.equals("$FL3")) throw new IOException("zlib-compressed .sav files (ZSAV) are not supported");
        if (!m.equals("$FL2")) throw new IOException("file is not an SPSS system file");
        in.bytes(60); // product name
        byte[] layout = in.bytes(4);
        int le = ByteBuffer.wrap(layout).order(ByteOrder.LITTLE_ENDIAN).getInt();
        if (le != 2 && le != 3) in.order = ByteOrder.BIG_ENDIAN;
        in.int32(); // nominal case size
        int compression = in.int32();
        if (compression == 2) throw new IOException("zlib-compressed .sav files are not supported");
        in.int32(); // weight index
        int ncases = in.int32();
        double bias = in.dbl();
        in.bytes(9 + 8); // date, time
        byte[] fileLabel = in.bytes(64);
        in.bytes(3);

        List<Var> slots = new ArrayList<>(); // one per 8-byte slot (null for continuation)
        List<Var> vars = new ArrayList<>();
        Map<String, String> longNames = new HashMap<>();
        Charset cs = Charset.forName("windows-1252");
        List<Object[]> pendingLabels = new ArrayList<>(); // {Map<Double,byte[]>, int[] indices}
        double sysmis = -Double.MAX_VALUE;

        while (true) {
            int rec = in.int32();
            if (rec == 2) {
                int type = in.int32();
                int hasLabel = in.int32();
                int nMiss = in.int32();
                int print = in.int32();
                in.int32(); // write format
                byte[] name = in.bytes(8);
                String label = null;
                byte[] labelBytes = null;
                if (hasLabel == 1) {
                    int len = in.int32();
                    labelBytes = in.bytes(len);
                    in.bytes((4 - len % 4) % 4);
                }
                double[] miss = new double[Math.abs(nMiss)];
                for (int i = 0; i < miss.length; i++) miss[i] = in.dbl();
                if (type == -1) {
                    slots.add(null);
                    continue;
                }
                Var v = new Var();
                v.shortName = new String(name, StandardCharsets.US_ASCII).trim();
                v.width = type;
                v.segments = type == 0 ? 1 : (type + 7) / 8;
                v.printType = (print >> 16) & 0xFF;
                v.label = labelBytes == null ? null : new String(labelBytes, StandardCharsets.ISO_8859_1);
                if (nMiss > 0) {
                    v.missing = miss;
                } else if (nMiss == -2 || nMiss == -3) {
                    v.missLo = miss[0];
                    v.missHi = miss[1];
                    if (nMiss == -3) v.missing = new double[]{miss[2]};
                }
                slots.add(v);
                vars.add(v);
            } else if (rec == 3) {
                int count = in.int32();
                Map<Double, byte[]> labels = new LinkedHashMap<>();
                for (int i = 0; i < count; i++) {
                    byte[] valueBytes = in.bytes(8);
                    int len = in.bytes(1)[0] & 0xFF;
                    byte[] text = in.bytes(len);
                    in.bytes((8 - (len + 1) % 8) % 8);
                    labels.put(in.dblFrom(valueBytes), text);
                }
                int rec4 = in.int32();
                if (rec4 != 4) throw new IOException("malformed value-label record");
                int n = in.int32();
                int[] idx = new int[n];
                for (int i = 0; i < n; i++) idx[i] = in.int32();
                pendingLabels.add(new Object[]{labels, idx});
            } else if (rec == 6) {
                int n = in.int32();
                in.bytes(80 * n);
            } else if (rec == 7) {
                int sub = in.int32();
                int size = in.int32();
                int count = in.int32();
                byte[] data = in.bytes(size * count);
                if (sub == 13) {
                    String s = new String(data, StandardCharsets.UTF_8);
                    for (String pair : s.split("\t")) {
                        int eq = pair.indexOf('=');
                        if (eq > 0) longNames.put(pair.substring(0, eq).trim().toUpperCase(Locale.US),
                                pair.substring(eq + 1).trim());
                    }
                } else if (sub == 20) {
                    try {
                        cs = Charset.forName(new String(data, StandardCharsets.US_ASCII).trim());
                    } catch (Exception ignored) {
                        // unknown charset: keep default
                    }
                } else if (sub == 4 && size == 8 && count >= 1) {
                    sysmis = ByteBuffer.wrap(data, 0, 8).order(in.order).getDouble();
                } else if (sub == 3 && size == 4 && count >= 8) {
                    int code = ByteBuffer.wrap(data, 28, 4).order(in.order).getInt();
                    if (code == 65001) cs = StandardCharsets.UTF_8;
                }
            } else if (rec == 999) {
                in.int32();
                break;
            } else {
                throw new IOException("unknown record type " + rec + " in .sav dictionary");
            }
        }

        // Names and labels (decoded now that the encoding is known).
        Set<String> used = new HashSet<>();
        for (Var v : vars) {
            String ln = longNames.get(v.shortName.toUpperCase(Locale.US));
            String nm = ln != null ? ln : v.shortName;
            v.name = XlsxIO.unique(XlsxIO.toVarName(nm, "preserve"), used);
            if (v.label != null) v.label = new String(v.label.getBytes(StandardCharsets.ISO_8859_1), cs).trim();
        }
        for (Object[] pl : pendingLabels) {
            @SuppressWarnings("unchecked")
            Map<Double, byte[]> labels = (Map<Double, byte[]>) pl[0];
            for (int idx : (int[]) pl[1]) {
                if (idx < 1 || idx > slots.size()) continue;
                Var v = slots.get(idx - 1);
                if (v == null || v.width != 0) continue;
                if (v.valueLabels == null) v.valueLabels = new LinkedHashMap<>();
                for (Map.Entry<Double, byte[]> e : labels.entrySet()) {
                    v.valueLabels.put(e.getKey(), new String(e.getValue(), cs).trim());
                }
            }
        }

        // Data.
        List<double[]> num = new ArrayList<>();
        List<List<String>> str = new ArrayList<>();
        int cap = ncases > 0 ? ncases : 1024;
        for (Var v : vars) {
            num.add(v.width == 0 ? new double[cap] : null);
            str.add(v.width == 0 ? null : new ArrayList<>(cap));
        }
        int totalSlots = slots.size();
        byte[][] caseSlots = new byte[totalSlots][];
        for (int i = 0; i < totalSlots; i++) caseSlots[i] = new byte[8];

        Bytecode bc = compression == 1 ? new Bytecode(in, bias, sysmis) : null;
        int row = 0;
        while (ncases < 0 || row < ncases) {
            boolean ok = true;
            for (int s = 0; s < totalSlots; s++) {
                if (bc != null) {
                    if (!bc.next(caseSlots[s])) {
                        ok = false;
                        break;
                    }
                } else if (!in.tryFully(caseSlots[s])) {
                    ok = false;
                    break;
                }
            }
            if (!ok) break;
            int s = 0;
            for (int vi = 0; vi < vars.size(); vi++) {
                Var v = vars.get(vi);
                if (v.width == 0) {
                    double d = in.dblFrom(caseSlots[s]);
                    double[] arr = num.get(vi);
                    if (row >= arr.length) {
                        arr = java.util.Arrays.copyOf(arr, arr.length * 2);
                        num.set(vi, arr);
                    }
                    arr[row] = convertNumber(v, d, sysmis);
                } else {
                    byte[] buf = new byte[v.segments * 8];
                    for (int k = 0; k < v.segments; k++) System.arraycopy(caseSlots[s + k], 0, buf, k * 8, 8);
                    str.get(vi).add(rtrim(new String(buf, 0, Math.min(v.width, buf.length), cs)));
                }
                s += v.segments;
            }
            row++;
        }

        DataFrame df = new DataFrame(datasetName);
        String fl = new String(fileLabel, cs).trim();
        if (!fl.isEmpty()) df.getProperties().setLabel(fl);
        for (int vi = 0; vi < vars.size(); vi++) {
            Var v = vars.get(vi);
            Series series;
            if (v.width == 0) {
                VariableMeta meta = new VariableMeta(v.name, ColumnType.NUMERIC);
                series = new Series(meta, java.util.Arrays.copyOf(num.get(vi), row));
                String f = dateFormat(v.printType);
                if (f != null) meta.setFormat(f);
                if (v.valueLabels != null && !v.valueLabels.isEmpty()) {
                    meta.setValueLabelName(v.name);
                    for (Map.Entry<Double, String> e : v.valueLabels.entrySet()) {
                        double key = e.getKey();
                        if (key == Math.rint(key)) meta.addValueLabel((long) key, e.getValue());
                    }
                }
            } else {
                series = new Series(new VariableMeta(v.name, ColumnType.STRING), str.get(vi));
            }
            if (v.label != null && !v.label.isEmpty()) series.getMeta().setLabel(v.label);
            df.addColumn(series);
        }
        return df;
    }

    private static double convertNumber(Var v, double d, double sysmis) {
        if (d == sysmis || Double.isNaN(d)) return StatMissingValue.SYSTEM;
        for (int i = 0; i < v.missing.length; i++) {
            if (d == v.missing[i]) return StatMissingValue.of(Math.min(i, StatMissingValue.EXTENDED_COUNT - 1));
        }
        if (!Double.isNaN(v.missLo) && d >= v.missLo && d <= v.missHi) return StatMissingValue.of(0);
        String f = dateFormat(v.printType);
        if (f != null) {
            if (f.equals("%td")) return Math.floor(d / 86400.0) - SPSS_TO_STATA_DAYS;
            return Math.rint((d - SPSS_TO_STATA_DAYS * 86400.0) * 1000.0);
        }
        return d;
    }

    static String dateFormat(int printType) {
        switch (printType) {
            case 20: case 23: case 24: case 28: case 29: case 30: case 38: case 39:
                return "%td";
            case 22: case 41:
                return "%tc";
            default:
                return null;
        }
    }

    private static String rtrim(String s) {
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == ' ' || s.charAt(end - 1) == '\0')) end--;
        return s.substring(0, end);
    }

    /** Decoder for SPSS bytecode compression. */
    private static final class Bytecode {
        final In in;
        final double bias;
        final double sysmis;
        final byte[] codes = new byte[8];
        int pos = 8;
        boolean eof;

        Bytecode(In in, double bias, double sysmis) {
            this.in = in;
            this.bias = bias;
            this.sysmis = sysmis;
        }

        boolean next(byte[] out) throws IOException {
            while (true) {
                if (eof) return false;
                if (pos >= 8) {
                    if (!in.tryFully(codes)) {
                        eof = true;
                        return false;
                    }
                    pos = 0;
                }
                int c = codes[pos++] & 0xFF;
                switch (c) {
                    case 0:
                        continue;
                    case 252:
                        eof = true;
                        return false;
                    case 253:
                        in.fully(out, 0, 8);
                        return true;
                    case 254:
                        java.util.Arrays.fill(out, (byte) ' ');
                        return true;
                    case 255:
                        ByteBuffer.wrap(out).order(in.order).putDouble(sysmis);
                        return true;
                    default:
                        ByteBuffer.wrap(out).order(in.order).putDouble(c - bias);
                        return true;
                }
            }
        }
    }
}
