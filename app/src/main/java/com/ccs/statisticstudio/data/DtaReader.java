package com.ccs.statisticstudio.data;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.DatasetProperties;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reader for Stata's binary {@code .dta} datasets, releases 117 (Stata 13), 118
 * (Stata 14-17) and 119 (Stata 16+ with more than 32,767 variables).
 *
 * <p>The file is a sequence of XML-delimited sections wrapped in {@code <stata_dta>}:
 * a header giving the release, byte order, variable count and observation count; a map of
 * section offsets; the per-variable descriptors (storage types, names, display formats,
 * value-label names, variable labels); the packed data matrix; the {@code strL} heap; and
 * the value-label tables.
 *
 * <p>Reading goes through {@link DtaByteSource}, which memory-maps the file, so the data
 * matrix is paged in on demand instead of being copied into the Java heap.
 *
 * <p>Storage types are mapped onto the app's in-memory representation as follows:
 * {@code byte}, {@code int} and {@code long} become integer columns, {@code float} and
 * {@code double} become numeric columns, and {@code str#}/{@code strL} become string
 * columns. Every numeric type carries its own reserved missing-value range, decoded by
 * {@link StatMissingValue} so that {@code .} and the extended {@code .a}-{@code .z}
 * survive the round trip.
 */
public final class DtaReader {

    // Storage-type codes used by releases 117 and later.
    private static final int TYPE_STRL = 32768;
    private static final int TYPE_DOUBLE = 65526;
    private static final int TYPE_FLOAT = 65527;
    private static final int TYPE_LONG = 65528;
    private static final int TYPE_INT = 65529;
    private static final int TYPE_BYTE = 65530;

    private DtaReader() {
    }

    /** Cheap sniff for the {@code <stata_dta>} signature, used before attempting a full parse. */
    public static boolean isDtaFile(File file) {
        if (file == null || !file.isFile() || file.length() < 16) return false;
        try (DtaByteSource src = new DtaByteSource(file)) {
            return src.matches("<stata_dta>") || looksLikeOldFormat(src);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean looksLikeOldFormat(DtaByteSource src) {
        src.seek(0);
        int release = src.readU8();
        int byteOrder = src.readU8();
        int fileType = src.readU8();
        return release >= 102 && release <= 115 && (byteOrder == 1 || byteOrder == 2) && fileType == 1;
    }

    /** Reads a {@code .dta} file into a {@link DataFrame}. */
    public static DataFrame read(File file) throws IOException {
        try (DtaByteSource src = new DtaByteSource(file)) {
            String name = file.getName();
            if (name.toLowerCase(Locale.US).endsWith(".dta")) {
                name = name.substring(0, name.length() - 4);
            }

            src.seek(0);
            if (src.matches("<stata_dta>")) {
                src.seek(0);
                return readModern(src, name, file.getName());
            }
            if (looksLikeOldFormat(src)) {
                src.seek(0);
                int release = src.readU8();
                throw new IOException("dta release " + release + " is not supported; this build reads "
                        + "releases 117, 118 and 119. Save the file with "
                        + "\"saveold filename, version(13)\" or export it as CSV.");
            }
            throw new IOException("file " + file.getName() + " is not a valid .dta dataset");
        }
    }

    // =====================================================================
    // Release 117 / 118 / 119
    // =====================================================================

    private static DataFrame readModern(DtaByteSource src, String datasetName, String fileName) throws IOException {
        src.expectTag("<stata_dta>");
        src.expectTag("<header>");

        src.expectTag("<release>");
        int release = Integer.parseInt(src.readUntilTagStart().trim());
        src.expectTag("</release>");
        if (release != 117 && release != 118 && release != 119) {
            throw new IOException("unsupported .dta release " + release
                    + "; this build reads releases 117, 118 and 119");
        }

        src.expectTag("<byteorder>");
        String order = src.readUntilTagStart().trim();
        src.expectTag("</byteorder>");
        src.setBigEndian("MSF".equalsIgnoreCase(order));

        // Field widths grew between releases; everything downstream keys off these.
        int nameWidth = (release == 117) ? 33 : 129;
        int formatWidth = (release == 117) ? 49 : 57;
        int varLabelWidth = (release == 117) ? 81 : 321;
        int kWidth = (release == 119) ? 4 : 2;
        boolean nIs64Bit = (release != 117);
        int datasetLabelLenWidth = (release == 117) ? 1 : 2;

        src.expectTag("<K>");
        int nVars = (kWidth == 2) ? src.readU16() : (int) src.readU32();
        src.expectTag("</K>");

        src.expectTag("<N>");
        long nObsLong = nIs64Bit ? src.readI64() : src.readU32();
        src.expectTag("</N>");
        if (nObsLong > Integer.MAX_VALUE) {
            throw new IOException("dataset has " + nObsLong + " observations, more than this build can hold");
        }
        int nObs = (int) nObsLong;

        src.expectTag("<label>");
        int labelLen = (datasetLabelLenWidth == 1) ? src.readU8() : src.readU16();
        String datasetLabel = (labelLen > 0) ? new String(src.readBytes(labelLen), StandardCharsets.UTF_8) : "";
        src.expectTag("</label>");

        src.expectTag("<timestamp>");
        int tsLen = src.readU8();
        String timestamp = (tsLen > 0) ? new String(src.readBytes(tsLen), StandardCharsets.UTF_8) : "";
        src.expectTag("</timestamp>");
        src.expectTag("</header>");

        // The map holds the absolute offset of every following section, which lets the
        // reader jump straight to <data>, <strls> and <value_labels> without scanning.
        src.expectTag("<map>");
        long[] map = new long[14];
        for (int i = 0; i < 14; i++) {
            map[i] = src.readI64();
        }
        src.expectTag("</map>");

        src.expectTag("<variable_types>");
        int[] types = new int[nVars];
        for (int i = 0; i < nVars; i++) {
            types[i] = src.readU16();
        }
        src.expectTag("</variable_types>");

        src.expectTag("<varnames>");
        String[] varNames = new String[nVars];
        for (int i = 0; i < nVars; i++) {
            varNames[i] = src.readFixedString(nameWidth);
            if (varNames[i].isEmpty()) varNames[i] = "var" + (i + 1);
        }
        src.expectTag("</varnames>");

        src.expectTag("<sortlist>");
        int sortWidth = (release == 119) ? 4 : 2;
        for (int i = 0; i <= nVars; i++) {
            if (sortWidth == 2) src.readU16(); else src.readU32();
        }
        src.expectTag("</sortlist>");

        src.expectTag("<formats>");
        String[] formats = new String[nVars];
        for (int i = 0; i < nVars; i++) {
            formats[i] = src.readFixedString(formatWidth);
        }
        src.expectTag("</formats>");

        src.expectTag("<value_label_names>");
        String[] valueLabelNames = new String[nVars];
        for (int i = 0; i < nVars; i++) {
            valueLabelNames[i] = src.readFixedString(nameWidth);
        }
        src.expectTag("</value_label_names>");

        src.expectTag("<variable_labels>");
        String[] varLabels = new String[nVars];
        for (int i = 0; i < nVars; i++) {
            varLabels[i] = src.readFixedString(varLabelWidth);
        }
        src.expectTag("</variable_labels>");

        // Characteristics are dataset annotations this app does not surface; the map
        // gives the offset of the section that follows, so they can simply be skipped.
        long dataOffset = map[9];
        long strlsOffset = map[10];
        long valueLabelsOffset = map[11];

        // A few third-party writers leave the map zeroed. Scanning for the tags costs one
        // linear pass and is far better than refusing to open the file.
        if (dataOffset <= 0 || dataOffset >= src.size()) {
            dataOffset = src.indexOf("<data>", src.position());
            if (dataOffset < 0) {
                throw new IOException("malformed .dta file: no <data> section found");
            }
        }
        if (strlsOffset <= 0 || strlsOffset >= src.size()) {
            strlsOffset = src.indexOf("<strls>", dataOffset);
        }
        if (valueLabelsOffset <= 0 || valueLabelsOffset >= src.size()) {
            valueLabelsOffset = src.indexOf("<value_labels>", Math.max(dataOffset, strlsOffset));
        }

        // strL contents must be resolved before the data pass so string cells can be filled in.
        Map<String, String> strls = (strlsOffset > 0 && strlsOffset < src.size())
                ? readStrls(src, strlsOffset, release)
                : new HashMap<>();

        // ---- Build the columns ----
        DataFrame df = new DataFrame(datasetName);
        DatasetProperties props = new DatasetProperties(datasetName);
        props.setLabel(datasetLabel);
        props.setFilename(fileName);
        props.setNotes(timestamp);
        df.setProperties(props);

        List<Series> series = new ArrayList<>(nVars);
        int[] widths = new int[nVars];
        for (int i = 0; i < nVars; i++) {
            widths[i] = storageWidth(types[i], release);
            VariableMeta meta = new VariableMeta(varNames[i], columnTypeOf(types[i]));
            meta.setLabel(varLabels[i]);
            if (!formats[i].isEmpty()) meta.setFormat(formats[i]);
            meta.setValueLabelName(valueLabelNames[i]);
            Series s = new Series(meta, nObs);
            series.add(s);
        }

        src.seek(dataOffset);
        src.expectTag("<data>");

        for (int r = 0; r < nObs; r++) {
            for (int c = 0; c < nVars; c++) {
                readCell(src, series.get(c), types[c], widths[c], release, strls);
            }
        }
        src.expectTag("</data>");

        // ---- Value labels ----
        if (valueLabelsOffset > 0 && valueLabelsOffset < src.size()) {
            Map<String, Map<Long, String>> labelSets = readValueLabels(src, valueLabelsOffset, nameWidth);
            for (Map.Entry<String, Map<Long, String>> e : labelSets.entrySet()) {
                // Kept by name as well: a set need not be used by any variable.
                if (!e.getKey().isEmpty()) df.defineValueLabelSet(e.getKey(), e.getValue());
            }
            for (int i = 0; i < nVars; i++) {
                Map<Long, String> set = labelSets.get(valueLabelNames[i]);
                if (set == null || set.isEmpty()) continue;
                VariableMeta meta = series.get(i).getMeta();
                for (Map.Entry<Long, String> e : set.entrySet()) {
                    meta.addValueLabel(e.getKey(), e.getValue());
                }
            }
        }

        for (Series s : series) {
            df.addColumn(s);
        }
        df.setRowCount(nObs);
        return df;
    }

    private static void readCell(DtaByteSource src, Series target, int type, int width,
                                 int release, Map<String, String> strls) {
        switch (type) {
            case TYPE_BYTE:
                target.addDouble(StatMissingValue.decodeByte(src.readI8()));
                return;
            case TYPE_INT:
                target.addDouble(StatMissingValue.decodeInt(src.readI16()));
                return;
            case TYPE_LONG:
                target.addDouble(StatMissingValue.decodeLong(src.readI32()));
                return;
            case TYPE_FLOAT:
                target.addDouble(StatMissingValue.decodeFloat(src.readFloat()));
                return;
            case TYPE_DOUBLE:
                target.addDouble(StatMissingValue.decodeDouble(src.readDouble()));
                return;
            case TYPE_STRL: {
                // An 8-byte (v, o) pointer into the strL heap. Release 117 splits it
                // 4+4; releases 118 and 119 split it 2+6.
                long v;
                long o;
                if (release == 117) {
                    v = src.readU32();
                    o = src.readU32();
                } else {
                    v = src.readUInt(2);
                    o = src.readUInt(6);
                }
                String text = (v == 0 && o == 0) ? "" : strls.get(strlKey(v, o));
                target.addString(text != null ? text : "");
                return;
            }
            default:
                // str1 .. str2045: fixed-width, NUL-padded.
                target.addString(src.readFixedString(width));
        }
    }

    /** Composite identity of a strL heap entry; kept textual so wide offsets cannot collide. */
    private static String strlKey(long v, long o) {
        return v + ":" + o;
    }

    private static int storageWidth(int type, int release) {
        switch (type) {
            case TYPE_BYTE: return 1;
            case TYPE_INT: return 2;
            case TYPE_LONG: return 4;
            case TYPE_FLOAT: return 4;
            case TYPE_DOUBLE: return 8;
            case TYPE_STRL: return 8;
            default:
                if (type >= 1 && type <= 2045) return type;
                throw new IllegalStateException("unknown .dta storage type code " + type);
        }
    }

    private static ColumnType columnTypeOf(int type) {
        switch (type) {
            case TYPE_BYTE:
            case TYPE_INT:
            case TYPE_LONG:
                return ColumnType.INTEGER;
            case TYPE_FLOAT:
            case TYPE_DOUBLE:
                return ColumnType.NUMERIC;
            default:
                return ColumnType.STRING;
        }
    }

    /**
     * Reads the {@code <strls>} heap: a run of {@code GSO} records, each identified by the
     * {@code (v, o)} pair that the data matrix points at.
     */
    private static Map<String, String> readStrls(DtaByteSource src, long offset, int release) {
        Map<String, String> out = new HashMap<>();
        src.seek(offset);
        if (!src.matches("<strls>")) {
            return out;
        }
        while (src.hasRemaining(3)) {
            long mark = src.position();
            if (src.matches("</strls>")) break;
            src.seek(mark);
            if (!src.matches("GSO")) break;

            long v = src.readU32();
            // The heap offset is 4 bytes in release 117 and 8 bytes from 118 onwards.
            long o = (release == 117) ? src.readU32() : src.readI64();
            int t = src.readU8();
            long len = src.readU32();
            if (len < 0 || !src.hasRemaining(len)) break;

            byte[] raw = src.readBytes((int) Math.min(len, Integer.MAX_VALUE));
            // t == 130 marks text (NUL-terminated); t == 129 marks arbitrary binary,
            // which is surfaced as text so the cell is at least inspectable.
            int end = raw.length;
            if (t == 130 && end > 0 && raw[end - 1] == 0) end--;
            out.put(strlKey(v, o), new String(raw, 0, end, StandardCharsets.UTF_8));
        }
        return out;
    }

    /**
     * Reads the {@code <value_labels>} section: a run of {@code <lbl>} tables, each mapping
     * integer codes onto display text for one or more variables.
     */
    private static Map<String, Map<Long, String>> readValueLabels(DtaByteSource src, long offset, int nameWidth) {
        Map<String, Map<Long, String>> out = new LinkedHashMap<>();
        src.seek(offset);
        if (!src.matches("<value_labels>")) {
            return out;
        }

        while (src.hasRemaining(5)) {
            long mark = src.position();
            if (src.matches("</value_labels>")) break;
            src.seek(mark);
            if (!src.matches("<lbl>")) break;

            long tableLen = src.readU32();
            long lblStart = src.position();
            String labelName = src.readFixedString(nameWidth);
            src.skip(3); // padding
            long tableStart = src.position();

            int n = src.readI32();
            int txtLen = src.readI32();
            if (n < 0 || txtLen < 0 || !src.hasRemaining((long) n * 8 + txtLen)) break;

            int[] offsets = new int[n];
            for (int i = 0; i < n; i++) offsets[i] = src.readI32();
            int[] values = new int[n];
            for (int i = 0; i < n; i++) values[i] = src.readI32();
            byte[] text = src.readBytes(txtLen);

            Map<Long, String> set = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                int start = offsets[i];
                if (start < 0 || start >= txtLen) continue;
                int end = start;
                while (end < txtLen && text[end] != 0) end++;
                set.put((long) values[i], new String(text, start, end - start, StandardCharsets.UTF_8));
            }
            out.put(labelName, set);

            // The reader is now exactly at the end of the table it just consumed. If the
            // closing tag is not there the file disagrees with the computed layout, so fall
            // back to the length the table declared for itself before giving up entirely.
            long afterTable = src.position();
            if (!src.matches("</lbl>")) {
                src.seek(tableStart + tableLen);
                if (!src.matches("</lbl>")) {
                    src.seek(lblStart + tableLen);
                    if (!src.matches("</lbl>")) {
                        src.seek(afterTable);
                        break;
                    }
                }
            }
        }
        return out;
    }

    /** Reads only the header, for a quick {@code describe}-style preview. */
    public static String describeFile(File file) throws IOException {
        try (DtaByteSource src = new DtaByteSource(file)) {
            src.seek(0);
            if (!src.matches("<stata_dta>")) {
                return file.getName() + ": not a release 117+ .dta file";
            }
            src.expectTag("<header>");
            src.expectTag("<release>");
            String release = src.readUntilTagStart().trim();
            src.expectTag("</release>");
            src.expectTag("<byteorder>");
            String order = src.readUntilTagStart().trim();
            src.expectTag("</byteorder>");
            src.setBigEndian("MSF".equalsIgnoreCase(order));

            int rel = Integer.parseInt(release);
            src.expectTag("<K>");
            long k = (rel == 119) ? src.readU32() : src.readU16();
            src.expectTag("</K>");
            src.expectTag("<N>");
            long n = (rel == 117) ? src.readU32() : src.readI64();
            src.expectTag("</N>");

            return String.format(Locale.US, "%s: dta release %s, %s byte order, %d vars, %d obs",
                    file.getName(), release, order, k, n);
        }
    }
}
