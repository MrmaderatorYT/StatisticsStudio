package com.ccs.statisticstudio.data;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns JSON into a dataset: an array of objects becomes one observation per object and one
 * variable per key (keys in order of first appearance). Nested objects are flattened with
 * {@code _} ({@code {"a":{"b":1}}} gives {@code a_b}); arrays inside a record are kept as
 * their JSON text. A top-level object is searched for its first array of objects (the
 * common {@code {"data":[...]}} envelope); newline-delimited JSON is accepted too.
 *
 * <p>A self-contained parser is used instead of {@code org.json} so the same code runs in
 * local unit tests, where the Android framework classes are stubs.
 */
public final class JsonImport {

    private JsonImport() {
    }

    public static DataFrame read(String text, String datasetName) throws IOException {
        Object root;
        String trimmed = text.trim();
        if (trimmed.startsWith("{") && trimmed.contains("\n") && looksLikeNdjson(trimmed)) {
            List<Object> list = new ArrayList<>();
            for (String line : trimmed.split("\r?\n")) {
                if (!line.trim().isEmpty()) list.add(new Parser(line).parseTop());
            }
            root = list;
        } else {
            root = new Parser(text).parseTop();
        }
        List<?> records = findRecords(root);
        if (records == null) throw new IOException("JSON does not contain an array of objects");

        List<Map<String, Object>> rows = new ArrayList<>();
        LinkedHashMap<String, Boolean> keys = new LinkedHashMap<>(); // key -> numeric?
        for (Object o : records) {
            Map<String, Object> flat = new LinkedHashMap<>();
            if (o instanceof Map) flatten("", (Map<?, ?>) o, flat);
            else flat.put("value", o);
            for (Map.Entry<String, Object> e : flat.entrySet()) {
                Object v = e.getValue();
                boolean num = v == null || v instanceof Double || v instanceof Boolean;
                keys.merge(e.getKey(), num, (a, b) -> a && b);
            }
            rows.add(flat);
        }

        DataFrame df = new DataFrame(datasetName);
        Set<String> used = new HashSet<>();
        int n = rows.size();
        for (Map.Entry<String, Boolean> k : keys.entrySet()) {
            String name = XlsxIO.unique(XlsxIO.toVarName(k.getKey(), "preserve"), used);
            Series s;
            if (k.getValue()) {
                double[] d = new double[n];
                for (int i = 0; i < n; i++) {
                    Object v = rows.get(i).get(k.getKey());
                    if (v instanceof Double) d[i] = (Double) v;
                    else if (v instanceof Boolean) d[i] = ((Boolean) v) ? 1 : 0;
                    else d[i] = StatMissingValue.SYSTEM;
                }
                s = new Series(new VariableMeta(name, ColumnType.NUMERIC), d);
            } else {
                List<String> d = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    Object v = rows.get(i).get(k.getKey());
                    d.add(v == null ? "" : v instanceof Double ? XlsxIO.fmtNumber((Double) v) : toText(v));
                }
                s = new Series(new VariableMeta(name, ColumnType.STRING), d);
            }
            if (!name.equals(k.getKey())) s.getMeta().setLabel(k.getKey());
            df.addColumn(s);
        }
        return df;
    }

    private static boolean looksLikeNdjson(String s) {
        String first = s.split("\r?\n", 2)[0].trim();
        try {
            new Parser(first).parseTop();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static List<?> findRecords(Object root) {
        if (root instanceof List) return (List<?>) root;
        if (root instanceof Map) {
            for (Object v : ((Map<?, ?>) root).values()) {
                if (v instanceof List && !((List<?>) v).isEmpty() && ((List<?>) v).get(0) instanceof Map) {
                    return (List<?>) v;
                }
            }
            for (Object v : ((Map<?, ?>) root).values()) {
                List<?> nested = v instanceof Map ? findRecords(v) : null;
                if (nested != null) return nested;
            }
            List<Object> single = new ArrayList<>();
            single.add(root);
            return single;
        }
        return null;
    }

    private static void flatten(String prefix, Map<?, ?> m, Map<String, Object> out) {
        for (Map.Entry<?, ?> e : m.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(e.getKey()) : prefix + "_" + e.getKey();
            if (e.getValue() instanceof Map) flatten(key, (Map<?, ?>) e.getValue(), out);
            else out.put(key, e.getValue() instanceof List ? toText(e.getValue()) : e.getValue());
        }
    }

    static String toText(Object v) {
        if (v == null) return "null";
        if (v instanceof String) return (String) v;
        if (v instanceof Double) return XlsxIO.fmtNumber((Double) v);
        if (v instanceof Boolean) return v.toString();
        StringBuilder sb = new StringBuilder();
        if (v instanceof List) {
            sb.append('[');
            boolean first = true;
            for (Object o : (List<?>) v) {
                if (!first) sb.append(',');
                first = false;
                sb.append(o instanceof String ? quote((String) o) : toText(o));
            }
            sb.append(']');
        } else if (v instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(quote(String.valueOf(e.getKey()))).append(':');
                Object o = e.getValue();
                sb.append(o instanceof String ? quote((String) o) : toText(o));
            }
            sb.append('}');
        }
        return sb.toString();
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Minimal RFC 8259 parser: Map, List, String, Double, Boolean, null. */
    static final class Parser {
        private final String s;
        private int i;

        Parser(String s) {
            this.s = s;
        }

        Object parseTop() throws IOException {
            if (s.startsWith("\uFEFF")) i = 1;
            Object v = value();
            ws();
            if (i < s.length()) throw err("unexpected trailing characters");
            return v;
        }

        private IOException err(String msg) {
            return new IOException("invalid JSON at position " + i + ": " + msg);
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private Object value() throws IOException {
            ws();
            if (i >= s.length()) throw err("unexpected end of input");
            char c = s.charAt(i);
            switch (c) {
                case '{': return object();
                case '[': return array();
                case '"': return string();
                case 't': return literal("true", Boolean.TRUE);
                case 'f': return literal("false", Boolean.FALSE);
                case 'n': return literal("null", null);
                default: return number();
            }
        }

        private Object literal(String word, Object v) throws IOException {
            if (!s.startsWith(word, i)) throw err("unexpected token");
            i += word.length();
            return v;
        }

        private Map<String, Object> object() throws IOException {
            Map<String, Object> m = new LinkedHashMap<>();
            i++;
            ws();
            if (i < s.length() && s.charAt(i) == '}') {
                i++;
                return m;
            }
            while (true) {
                ws();
                if (i >= s.length() || s.charAt(i) != '"') throw err("expected key");
                String k = string();
                ws();
                if (i >= s.length() || s.charAt(i) != ':') throw err("expected ':'");
                i++;
                m.put(k, value());
                ws();
                if (i >= s.length()) throw err("unterminated object");
                char c = s.charAt(i++);
                if (c == '}') return m;
                if (c != ',') throw err("expected ',' or '}'");
            }
        }

        private List<Object> array() throws IOException {
            List<Object> l = new ArrayList<>();
            i++;
            ws();
            if (i < s.length() && s.charAt(i) == ']') {
                i++;
                return l;
            }
            while (true) {
                l.add(value());
                ws();
                if (i >= s.length()) throw err("unterminated array");
                char c = s.charAt(i++);
                if (c == ']') return l;
                if (c != ',') throw err("expected ',' or ']'");
            }
        }

        private String string() throws IOException {
            StringBuilder sb = new StringBuilder();
            i++;
            while (true) {
                if (i >= s.length()) throw err("unterminated string");
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (i >= s.length()) throw err("bad escape");
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (i + 4 > s.length()) throw err("bad unicode escape");
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                        break;
                    default: sb.append(e);
                }
            }
        }

        private Double number() throws IOException {
            int start = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            if (start == i) throw err("unexpected character '" + s.charAt(i) + "'");
            try {
                return Double.parseDouble(s.substring(start, i));
            } catch (NumberFormatException e) {
                throw err("bad number");
            }
        }
    }
}
