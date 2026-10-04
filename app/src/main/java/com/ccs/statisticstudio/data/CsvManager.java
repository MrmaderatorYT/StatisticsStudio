package com.ccs.statisticstudio.data;

import android.content.Context;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.DatasetProperties;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class CsvManager {

    public static DataFrame loadFromAssets(Context context, String assetFileName) throws IOException {
        InputStream is = context.getAssets().open(assetFileName);
        String name = assetFileName;
        if (name.contains("/")) name = name.substring(name.lastIndexOf('/') + 1);
        if (name.toLowerCase(Locale.ROOT).endsWith(".csv")) name = name.substring(0, name.length() - 4);
        return loadFromStream(is, name);
    }

    public static DataFrame loadFromFile(File file) throws IOException {
        InputStream is = new FileInputStream(file);
        String name = file.getName();
        if (name.toLowerCase(Locale.ROOT).endsWith(".csv")) name = name.substring(0, name.length() - 4);
        return loadFromStream(is, name);
    }

    public static DataFrame loadFromStream(InputStream is, String datasetName) throws IOException {
        return loadFromStream(is, datasetName, ',', true);
    }

    /**
     * Reads delimited text with an explicit separator.
     *
     * @param delimiter  the field separator; {@code import delimited} defaults to a comma
     * @param hasHeader  when false, variables are named {@code v1}, {@code v2}, … as Stata does
     */
    public static DataFrame loadFromStream(InputStream is, String datasetName,
                                           char delimiter, boolean hasHeader) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        String headerLine = reader.readLine();
        if (headerLine == null) {
            throw new IOException("Empty CSV file");
        }

        List<String> headers;
        String pushBack = null;
        if (hasHeader) {
            headers = parseLine(headerLine, delimiter);
        } else {
            List<String> firstRow = parseLine(headerLine, delimiter);
            headers = new ArrayList<>();
            for (int i = 1; i <= firstRow.size(); i++) headers.add("v" + i);
            pushBack = headerLine;
        }
        return buildFrame(reader, headers, datasetName, delimiter, pushBack);
    }

    private static DataFrame buildFrame(BufferedReader reader, List<String> headers,
                                        String datasetName, char delimiter, String pushBack)
            throws IOException {
        int colCount = headers.size();

        List<List<String>> rawRows = new ArrayList<>();
        if (pushBack != null) {
            rawRows.add(parseLine(pushBack, delimiter));
        }
        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) continue;
            List<String> row = parseLine(line, delimiter);
            rawRows.add(row);
        }
        reader.close();

        int rowCount = rawRows.size();
        DataFrame df = new DataFrame(datasetName);
        DatasetProperties props = new DatasetProperties(datasetName);
        props.setFilename(datasetName + ".csv");
        df.setProperties(props);

        // Detect column types and create series
        for (int c = 0; c < colCount; c++) {
            String colName = headers.get(c).trim();
            if (colName.isEmpty()) colName = "var" + (c + 1);

            boolean isAllNumeric = true;
            boolean isAllInteger = true;
            int nonMissingCount = 0;

            for (List<String> row : rawRows) {
                if (c >= row.size()) continue;
                String val = row.get(c).trim();
                if (val.isEmpty() || val.equals(".")) continue;

                nonMissingCount++;
                try {
                    double d = Double.parseDouble(val);
                    if (isAllInteger && Math.abs(d - Math.round(d)) > 1e-9) {
                        isAllInteger = false;
                    }
                } catch (NumberFormatException e) {
                    isAllNumeric = false;
                    isAllInteger = false;
                    break;
                }
            }

            ColumnType type;
            if (nonMissingCount == 0 || !isAllNumeric) {
                type = ColumnType.STRING;
            } else if (isAllInteger) {
                type = ColumnType.INTEGER;
            } else {
                type = ColumnType.NUMERIC;
            }

            VariableMeta meta = new VariableMeta(colName, type);
            // Assign default labels for known datasets like auto
            if (datasetName.equalsIgnoreCase("auto")) {
                assignAutoLabels(meta);
            }

            Series series = new Series(meta, rowCount);
            for (List<String> row : rawRows) {
                String val = (c < row.size()) ? row.get(c).trim() : "";
                if (type == ColumnType.STRING) {
                    series.addString(val);
                } else {
                    if (val.isEmpty() || val.equals(".")) {
                        series.addDouble(Double.NaN);
                    } else {
                        try {
                            series.addDouble(Double.parseDouble(val));
                        } catch (Exception e) {
                            series.addDouble(Double.NaN);
                        }
                    }
                }
            }
            df.addColumn(series);
        }

        return df;
    }

    private static void assignAutoLabels(VariableMeta meta) {
        String name = meta.getName().toLowerCase(Locale.ROOT);
        switch (name) {
            case "make": meta.setLabel("Make and Model"); break;
            case "price": meta.setLabel("Price ($)"); break;
            case "mpg": meta.setLabel("Mileage (mpg)"); break;
            case "rep78": meta.setLabel("Repair Record 1978"); break;
            case "headroom": meta.setLabel("Headroom (in.)"); break;
            case "trunk": meta.setLabel("Trunk space (cu. ft.)"); break;
            case "weight": meta.setLabel("Weight (lbs.)"); break;
            case "length": meta.setLabel("Length (in.)"); break;
            case "turn": meta.setLabel("Turn Circle (ft.)"); break;
            case "displacement": meta.setLabel("Displacement (cu. in.)"); break;
            case "gear_ratio": meta.setLabel("Gear Ratio"); break;
            case "foreign":
                meta.setLabel("Car origin");
                meta.setValueLabelName("origin");
                meta.addValueLabel(0, "Domestic");
                meta.addValueLabel(1, "Foreign");
                break;
        }
    }

    public static void exportToFile(DataFrame df, File file) throws IOException {
        exportToFile(df, file, ',', false, true);
    }

    /**
     * Writes delimited text.
     *
     * @param useLabels  write value labels instead of the underlying codes
     * @param header     emit the variable-name row
     */
    public static void exportToFile(DataFrame df, File file, char delimiter,
                                    boolean useLabels, boolean header) throws IOException {
        PrintWriter pw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8));
        List<String> colNames = df.getColumnNames();
        if (header) {
            for (int i = 0; i < colNames.size(); i++) {
                pw.print(escapeCsv(colNames.get(i)));
                if (i < colNames.size() - 1) pw.print(delimiter);
            }
            pw.println();
        }
        int n = df.getRowCount();
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < colNames.size(); c++) {
                Series s = df.getColumn(colNames.get(c));
                String val;
                if (!useLabels && s.isNumeric()) {
                    // Stata exports the underlying numeric code unless asked otherwise, so
                    // a round trip through CSV does not turn 1 into "Foreign".
                    double d = s.getDouble(r);
                    val = Double.isNaN(d) ? "" : com.ccs.statisticstudio.parser.StatFormat.trimNumber(d);
                } else {
                    val = s.getString(r);
                }
                pw.print(escapeCsv(val));
                if (c < colNames.size() - 1) pw.print(delimiter);
            }
            pw.println();
        }
        pw.flush();
        pw.close();
    }

    public static String exportToString(DataFrame df) {
        StringBuilder sb = new StringBuilder();
        List<String> colNames = df.getColumnNames();
        for (int i = 0; i < colNames.size(); i++) {
            sb.append(escapeCsv(colNames.get(i)));
            if (i < colNames.size() - 1) sb.append(",");
        }
        sb.append("\n");

        int n = df.getRowCount();
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < colNames.size(); c++) {
                Series s = df.getColumn(colNames.get(c));
                sb.append(escapeCsv(s.getString(r)));
                if (c < colNames.size() - 1) sb.append(",");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    public static List<String> parseCsvLine(String line) {
        return parseLine(line, ',');
    }

    /** Splits one line on {@code delimiter}, honouring double-quoted fields. */
    public static List<String> parseLine(String line, char delimiter) {
        if (delimiter == ',') return parseCsvLineImpl(line);
        List<String> result = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == delimiter && !inQuotes) {
                result.add(sb.toString().trim());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        result.add(sb.toString().trim());
        return result;
    }

    private static List<String> parseCsvLineImpl(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '\"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '\"') {
                    sb.append('\"');
                    i++; // skip escaped quote
                } else {
                    inQuotes = !inQuotes;
                }
            } else if ((ch == ',' || ch == '\t') && !inQuotes) {
                result.add(sb.toString().trim());
                sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        result.add(sb.toString().trim());
        return result;
    }

    private static String escapeCsv(String val) {
        if (val == null) return "";
        if (val.contains(",") || val.contains("\"") || val.contains("\n")) {
            return "\"" + val.replace("\"", "\"\"") + "\"";
        }
        return val;
    }
}
