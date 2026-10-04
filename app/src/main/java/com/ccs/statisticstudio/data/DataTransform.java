package com.ccs.statisticstudio.data;

import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The dataset-reshaping half of Stata: {@code merge}, {@code append}, {@code reshape}
 * and {@code collapse}.
 *
 * <p>Every routine builds and returns a brand-new {@link DataFrame} rather than mutating
 * the active one, so a command handler can validate the result before installing it and
 * a failed transformation leaves the user's data untouched.
 */
public final class DataTransform {

    private DataTransform() {
    }

    // =====================================================================
    // merge
    // =====================================================================

    /** How many observations each side of a {@code merge} may contribute per key. */
    public enum MergeType {
        ONE_TO_ONE("1:1"),
        ONE_TO_MANY("1:m"),
        MANY_TO_ONE("m:1"),
        MANY_TO_MANY("m:m");

        private final String spec;

        MergeType(String spec) {
            this.spec = spec;
        }

        public String getSpec() {
            return spec;
        }

        public static MergeType parse(String token) {
            if (token == null) return null;
            String t = token.trim().toLowerCase(Locale.US);
            for (MergeType m : values()) {
                if (m.spec.equals(t)) return m;
            }
            return null;
        }

        boolean masterMustBeUnique() {
            return this == ONE_TO_ONE || this == ONE_TO_MANY;
        }

        boolean usingMustBeUnique() {
            return this == ONE_TO_ONE || this == MANY_TO_ONE;
        }
    }

    /** Counts of the three {@code _merge} outcomes, for the report Stata prints. */
    public static class MergeReport {
        public int masterOnly;
        public int usingOnly;
        public int matched;

        public int total() {
            return masterOnly + usingOnly + matched;
        }
    }

    /**
     * Joins {@code master} and {@code using} on {@code keyVars}.
     *
     * <p>A categorical {@code _merge} column records the provenance of every resulting
     * observation: 1 for master only, 2 for using only, 3 for matched. Where a variable
     * exists on both sides but is not a key, the master value wins and the using copy is
     * discarded, which is Stata's behaviour without the {@code update} option.
     *
     * @param mergeVarName name for the provenance column, or {@code null} to omit it
     *                     ({@code nogenerate})
     * @param keepUsing    restrict which using-only variables are brought across, or
     *                     {@code null} for all of them
     */
    public static DataFrame merge(DataFrame master, DataFrame using, List<String> keyVars,
                                  MergeType type, String mergeVarName, List<String> keepUsing,
                                  MergeReport report) {
        if (keyVars == null || keyVars.isEmpty()) {
            throw new IllegalArgumentException("merge requires at least one key variable\nr(198);");
        }
        for (String k : keyVars) {
            if (!master.hasColumn(k)) {
                throw new IllegalArgumentException("key variable " + k + " not found in master data\nr(111);");
            }
            if (!using.hasColumn(k)) {
                throw new IllegalArgumentException("key variable " + k + " not found in using data\nr(111);");
            }
        }

        // Index the using dataset by composite key.
        Map<String, List<Integer>> usingIndex = new LinkedHashMap<>();
        for (int r = 0; r < using.getRowCount(); r++) {
            String key = compositeKey(using, keyVars, r);
            usingIndex.computeIfAbsent(key, x -> new ArrayList<>()).add(r);
        }

        Map<String, List<Integer>> masterIndex = new LinkedHashMap<>();
        for (int r = 0; r < master.getRowCount(); r++) {
            String key = compositeKey(master, keyVars, r);
            masterIndex.computeIfAbsent(key, x -> new ArrayList<>()).add(r);
        }

        if (type.masterMustBeUnique()) {
            String dup = firstDuplicate(masterIndex);
            if (dup != null) {
                throw new IllegalArgumentException("variables " + String.join(" ", keyVars)
                        + " do not uniquely identify observations in the master data (key " + dup + ")\nr(459);");
            }
        }
        if (type.usingMustBeUnique()) {
            String dup = firstDuplicate(usingIndex);
            if (dup != null) {
                throw new IllegalArgumentException("variables " + String.join(" ", keyVars)
                        + " do not uniquely identify observations in the using data (key " + dup + ")\nr(459);");
            }
        }

        // Column plan: all master columns, then the using-only columns being carried over.
        List<String> masterCols = master.getColumnNames();
        Set<String> masterLower = lowerSet(masterCols);
        List<String> usingOnlyCols = new ArrayList<>();
        for (String c : using.getColumnNames()) {
            if (masterLower.contains(c.toLowerCase(Locale.US))) continue;
            if (keepUsing != null && !containsIgnoreCase(keepUsing, c)) continue;
            usingOnlyCols.add(c);
        }

        MergeReport rep = (report != null) ? report : new MergeReport();

        // Row plan: (masterRow, usingRow) pairs; -1 means "absent on that side".
        List<int[]> pairs = new ArrayList<>();
        for (int r = 0; r < master.getRowCount(); r++) {
            String key = compositeKey(master, keyVars, r);
            List<Integer> matches = usingIndex.get(key);
            if (matches == null || matches.isEmpty()) {
                pairs.add(new int[]{r, -1});
                rep.masterOnly++;
            } else {
                for (int u : matches) {
                    pairs.add(new int[]{r, u});
                    rep.matched++;
                }
            }
        }
        for (Map.Entry<String, List<Integer>> e : usingIndex.entrySet()) {
            if (masterIndex.containsKey(e.getKey())) continue;
            for (int u : e.getValue()) {
                pairs.add(new int[]{-1, u});
                rep.usingOnly++;
            }
        }

        int n = pairs.size();
        DataFrame out = new DataFrame(master.getProperties().getName());
        out.setProperties(master.getProperties());

        for (String colName : masterCols) {
            Series src = master.getColumn(colName);
            Series usingSrc = using.getColumn(colName);
            Series dst = new Series(copyMeta(src.getMeta()), n);
            for (int[] pair : pairs) {
                if (pair[0] >= 0) {
                    appendValue(dst, src, pair[0]);
                } else if (usingSrc != null && containsIgnoreCase(keyVars, colName)) {
                    // Key columns must be filled for using-only rows, otherwise the
                    // resulting dataset would lose the identity of those observations.
                    appendConverted(dst, usingSrc, pair[1]);
                } else if (usingSrc != null && pair[1] >= 0) {
                    appendConverted(dst, usingSrc, pair[1]);
                } else {
                    appendMissing(dst);
                }
            }
            out.addColumn(dst);
        }

        for (String colName : usingOnlyCols) {
            Series src = using.getColumn(colName);
            Series dst = new Series(copyMeta(src.getMeta()), n);
            for (int[] pair : pairs) {
                if (pair[1] >= 0) {
                    appendValue(dst, src, pair[1]);
                } else {
                    appendMissing(dst);
                }
            }
            out.addColumn(dst);
        }

        if (mergeVarName != null && !mergeVarName.trim().isEmpty()) {
            VariableMeta meta = new VariableMeta(mergeVarName.trim(), ColumnType.INTEGER);
            meta.setLabel("Matching result from merge");
            meta.setValueLabelName("_merge");
            meta.addValueLabel(1, "master only (1)");
            meta.addValueLabel(2, "using only (2)");
            meta.addValueLabel(3, "matched (3)");
            Series mergeCol = new Series(meta, n);
            for (int[] pair : pairs) {
                if (pair[0] >= 0 && pair[1] >= 0) {
                    mergeCol.addDouble(3);
                } else if (pair[0] >= 0) {
                    mergeCol.addDouble(1);
                } else {
                    mergeCol.addDouble(2);
                }
            }
            out.addColumn(mergeCol);
        }

        out.setRowCount(n);
        return out;
    }

    private static String firstDuplicate(Map<String, List<Integer>> index) {
        for (Map.Entry<String, List<Integer>> e : index.entrySet()) {
            if (e.getValue().size() > 1) return e.getKey();
        }
        return null;
    }

    // =====================================================================
    // append
    // =====================================================================

    /**
     * Stacks {@code addition} underneath {@code base}.
     *
     * <p>The result carries the union of both variable lists; variables absent from one
     * side are missing for that side's observations. Numeric and string columns of the
     * same name are reconciled by falling back to a string column, so no data is silently
     * turned into a missing value.
     */
    public static DataFrame append(DataFrame base, DataFrame addition) {
        List<String> columns = new ArrayList<>(base.getColumnNames());
        Set<String> lower = lowerSet(columns);
        for (String c : addition.getColumnNames()) {
            if (!lower.contains(c.toLowerCase(Locale.US))) {
                columns.add(c);
                lower.add(c.toLowerCase(Locale.US));
            }
        }

        int n1 = base.getRowCount();
        int n2 = addition.getRowCount();
        int n = n1 + n2;

        DataFrame out = new DataFrame(base.getProperties().getName());
        out.setProperties(base.getProperties());

        for (String colName : columns) {
            Series a = base.getColumn(colName);
            Series b = addition.getColumn(colName);

            VariableMeta meta;
            boolean asString;
            if (a != null && b != null) {
                asString = !a.isNumeric() || !b.isNumeric();
                meta = copyMeta(a.getMeta());
                if (asString) meta.setType(ColumnType.STRING);
            } else if (a != null) {
                asString = !a.isNumeric();
                meta = copyMeta(a.getMeta());
            } else {
                asString = !b.isNumeric();
                meta = copyMeta(b.getMeta());
            }

            Series dst = new Series(meta, n);
            for (int r = 0; r < n1; r++) {
                if (a == null) appendMissing(dst);
                else if (asString) dst.addString(a.getString(r));
                else appendValue(dst, a, r);
            }
            for (int r = 0; r < n2; r++) {
                if (b == null) appendMissing(dst);
                else if (asString) dst.addString(b.getString(r));
                else appendValue(dst, b, r);
            }
            out.addColumn(dst);
        }

        out.setRowCount(n);
        return out;
    }

    // =====================================================================
    // reshape
    // =====================================================================

    /**
     * {@code reshape long stub..., i(idvars) j(newvar)}.
     *
     * <p>Wide columns named {@code stub<suffix>} collapse into a single {@code stub}
     * column, and the suffix becomes the value of the new {@code j} variable. So
     * {@code inc1990 inc1991 inc1992} with {@code i(id) j(year)} produces one row per
     * (id, year) pair carrying a single {@code inc}.
     */
    public static DataFrame reshapeLong(DataFrame df, List<String> stubs, List<String> idVars, String jVar) {
        if (stubs == null || stubs.isEmpty()) {
            throw new IllegalArgumentException("reshape long requires at least one stub\nr(198);");
        }
        if (idVars == null || idVars.isEmpty()) {
            throw new IllegalArgumentException("option i() required\nr(198);");
        }
        if (jVar == null || jVar.trim().isEmpty()) {
            throw new IllegalArgumentException("option j() required\nr(198);");
        }
        for (String id : idVars) {
            if (!df.hasColumn(id)) {
                throw new IllegalArgumentException("variable " + id + " not found\nr(111);");
            }
        }
        if (df.hasColumn(jVar)) {
            throw new IllegalArgumentException("variable " + jVar + " already defined\nr(110);");
        }

        // Discover the suffixes carried by every stub.
        TreeSet<String> suffixes = new TreeSet<>(DataTransform::compareSuffix);
        Map<String, Map<String, String>> stubColumns = new LinkedHashMap<>();
        for (String stub : stubs) {
            Map<String, String> bySuffix = new LinkedHashMap<>();
            for (String col : df.getColumnNames()) {
                if (col.length() > stub.length() && col.toLowerCase(Locale.US).startsWith(stub.toLowerCase(Locale.US))) {
                    String suffix = col.substring(stub.length());
                    bySuffix.put(suffix, col);
                    suffixes.add(suffix);
                }
            }
            if (bySuffix.isEmpty()) {
                throw new IllegalArgumentException("no variables found matching stub " + stub + "\nr(111);");
            }
            stubColumns.put(stub, bySuffix);
        }

        Set<String> consumed = new LinkedHashSet<>();
        for (Map<String, String> m : stubColumns.values()) {
            consumed.addAll(m.values());
        }

        // Variables that vary neither by stub nor by j travel along unchanged.
        List<String> constantVars = new ArrayList<>();
        for (String col : df.getColumnNames()) {
            if (consumed.contains(col)) continue;
            if (containsIgnoreCase(idVars, col)) continue;
            constantVars.add(col);
        }

        boolean numericSuffixes = true;
        for (String s : suffixes) {
            if (!isNumeric(s)) {
                numericSuffixes = false;
                break;
            }
        }

        int nWide = df.getRowCount();
        int nLong = nWide * suffixes.size();

        DataFrame out = new DataFrame(df.getProperties().getName());
        out.setProperties(df.getProperties());

        for (String id : idVars) {
            Series src = df.getColumn(id);
            Series dst = new Series(copyMeta(src.getMeta()), nLong);
            for (int r = 0; r < nWide; r++) {
                for (int s = 0; s < suffixes.size(); s++) {
                    appendValue(dst, src, r);
                }
            }
            out.addColumn(dst);
        }

        VariableMeta jMeta = new VariableMeta(jVar.trim(),
                numericSuffixes ? ColumnType.NUMERIC : ColumnType.STRING);
        Series jCol = new Series(jMeta, nLong);
        for (int r = 0; r < nWide; r++) {
            for (String suffix : suffixes) {
                if (numericSuffixes) {
                    jCol.addDouble(Double.parseDouble(suffix));
                } else {
                    jCol.addString(suffix);
                }
            }
        }
        out.addColumn(jCol);

        for (String stub : stubs) {
            Map<String, String> bySuffix = stubColumns.get(stub);
            // The reshaped column inherits the storage type of its first wide source.
            Series template = null;
            for (String colName : bySuffix.values()) {
                template = df.getColumn(colName);
                if (template != null) break;
            }
            boolean asString = template != null && !template.isNumeric();
            VariableMeta meta = new VariableMeta(stub, asString ? ColumnType.STRING : ColumnType.NUMERIC);
            if (template != null) meta.setLabel(template.getMeta().getLabel());
            Series dst = new Series(meta, nLong);

            for (int r = 0; r < nWide; r++) {
                for (String suffix : suffixes) {
                    String colName = bySuffix.get(suffix);
                    Series src = (colName != null) ? df.getColumn(colName) : null;
                    if (src == null) {
                        appendMissing(dst);
                    } else if (asString) {
                        dst.addString(src.getString(r));
                    } else {
                        dst.addDouble(src.getDouble(r));
                    }
                }
            }
            out.addColumn(dst);
        }

        for (String col : constantVars) {
            Series src = df.getColumn(col);
            Series dst = new Series(copyMeta(src.getMeta()), nLong);
            for (int r = 0; r < nWide; r++) {
                for (int s = 0; s < suffixes.size(); s++) {
                    appendValue(dst, src, r);
                }
            }
            out.addColumn(dst);
        }

        out.setRowCount(nLong);
        return out;
    }

    /**
     * {@code reshape wide varlist, i(idvars) j(jvar)} — the inverse operation.
     *
     * <p>One row per distinct combination of {@code i()}, with a {@code <var><jvalue>}
     * column for every value the {@code j} variable takes.
     */
    public static DataFrame reshapeWide(DataFrame df, List<String> varNames, List<String> idVars, String jVar) {
        if (varNames == null || varNames.isEmpty()) {
            throw new IllegalArgumentException("reshape wide requires a variable list\nr(198);");
        }
        if (idVars == null || idVars.isEmpty()) {
            throw new IllegalArgumentException("option i() required\nr(198);");
        }
        if (jVar == null || !df.hasColumn(jVar)) {
            throw new IllegalArgumentException("variable " + jVar + " not found\nr(111);");
        }
        for (String v : varNames) {
            if (!df.hasColumn(v)) {
                throw new IllegalArgumentException("variable " + v + " not found\nr(111);");
            }
        }

        Series jSeries = df.getColumn(jVar);
        int n = df.getRowCount();

        // Distinct j values, ordered the way a person expects to read them.
        TreeSet<String> jValues = new TreeSet<>(DataTransform::compareSuffix);
        for (int r = 0; r < n; r++) {
            String v = rawToken(jSeries, r);
            if (!v.isEmpty()) jValues.add(v);
        }

        // Group rows by the i() key, preserving first-appearance order.
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        for (int r = 0; r < n; r++) {
            groups.computeIfAbsent(compositeKey(df, idVars, r), x -> new ArrayList<>()).add(r);
        }

        List<String> carried = new ArrayList<>();
        for (String col : df.getColumnNames()) {
            if (containsIgnoreCase(idVars, col)) continue;
            if (containsIgnoreCase(varNames, col)) continue;
            if (col.equalsIgnoreCase(jVar)) continue;
            carried.add(col);
        }

        int nOut = groups.size();
        DataFrame out = new DataFrame(df.getProperties().getName());
        out.setProperties(df.getProperties());

        List<List<Integer>> groupRows = new ArrayList<>(groups.values());

        for (String id : idVars) {
            Series src = df.getColumn(id);
            Series dst = new Series(copyMeta(src.getMeta()), nOut);
            for (List<Integer> rows : groupRows) {
                appendValue(dst, src, rows.get(0));
            }
            out.addColumn(dst);
        }

        for (String var : varNames) {
            Series src = df.getColumn(var);
            for (String jValue : jValues) {
                VariableMeta meta = new VariableMeta(var + jValue,
                        src.isNumeric() ? src.getType() : ColumnType.STRING);
                meta.setLabel(src.getMeta().getLabel());
                Series dst = new Series(meta, nOut);
                for (List<Integer> rows : groupRows) {
                    Integer hit = null;
                    for (int r : rows) {
                        if (rawToken(jSeries, r).equals(jValue)) {
                            hit = r;
                            break;
                        }
                    }
                    if (hit == null) {
                        appendMissing(dst);
                    } else {
                        appendValue(dst, src, hit);
                    }
                }
                out.addColumn(dst);
            }
        }

        for (String col : carried) {
            Series src = df.getColumn(col);
            Series dst = new Series(copyMeta(src.getMeta()), nOut);
            for (List<Integer> rows : groupRows) {
                appendValue(dst, src, rows.get(0));
            }
            out.addColumn(dst);
        }

        out.setRowCount(nOut);
        return out;
    }

    // =====================================================================
    // collapse
    // =====================================================================

    /** Aggregation functions accepted by {@code collapse}. */
    public enum Stat {
        MEAN("mean"), SUM("sum"), SD("sd"), MIN("min"), MAX("max"),
        COUNT("count"), MEDIAN("median"), FIRST("first"), LAST("last"),
        P25("p25"), P75("p75");

        private final String name;

        Stat(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        public static Stat parse(String token) {
            if (token == null) return null;
            String t = token.trim().toLowerCase(Locale.US);
            if (t.equals("n")) return COUNT;
            if (t.equals("p50")) return MEDIAN;
            for (Stat s : values()) {
                if (s.name.equals(t)) return s;
            }
            return null;
        }
    }

    /** One {@code (stat) varname} request. */
    public static class CollapseSpec {
        public final Stat stat;
        public final String sourceVar;
        public final String targetVar;

        public CollapseSpec(Stat stat, String sourceVar, String targetVar) {
            this.stat = stat;
            this.sourceVar = sourceVar;
            this.targetVar = (targetVar != null && !targetVar.isEmpty()) ? targetVar : sourceVar;
        }
    }

    /**
     * {@code collapse (stat) varlist [, by(groupvars)]}.
     *
     * <p>Groups are formed in a single {@code O(N)} pass over the data and every requested
     * statistic is accumulated for all groups at once, so the cost does not grow with the
     * number of statistics requested.
     */
    public static DataFrame collapse(DataFrame df, List<CollapseSpec> specs, List<String> byVars) {
        if (specs == null || specs.isEmpty()) {
            throw new IllegalArgumentException("collapse requires a variable list\nr(198);");
        }
        for (CollapseSpec s : specs) {
            if (!df.hasColumn(s.sourceVar)) {
                throw new IllegalArgumentException("variable " + s.sourceVar + " not found\nr(111);");
            }
        }
        if (byVars != null) {
            for (String b : byVars) {
                if (!df.hasColumn(b)) {
                    throw new IllegalArgumentException("variable " + b + " not found\nr(111);");
                }
            }
        }

        int n = df.getRowCount();
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        if (byVars == null || byVars.isEmpty()) {
            List<Integer> all = new ArrayList<>(n);
            for (int r = 0; r < n; r++) all.add(r);
            groups.put("", all);
        } else {
            for (int r = 0; r < n; r++) {
                groups.computeIfAbsent(compositeKey(df, byVars, r), x -> new ArrayList<>()).add(r);
            }
        }

        // Stata leaves the collapsed dataset sorted by the by() variables.
        List<Map.Entry<String, List<Integer>>> ordered = new ArrayList<>(groups.entrySet());
        if (byVars != null && !byVars.isEmpty()) {
            ordered.sort((a, b) -> compareGroupKeys(df, byVars, a.getValue().get(0), b.getValue().get(0)));
        }

        int nOut = ordered.size();
        DataFrame out = new DataFrame(df.getProperties().getName());
        out.setProperties(df.getProperties());

        if (byVars != null) {
            for (String b : byVars) {
                Series src = df.getColumn(b);
                Series dst = new Series(copyMeta(src.getMeta()), nOut);
                for (Map.Entry<String, List<Integer>> g : ordered) {
                    appendValue(dst, src, g.getValue().get(0));
                }
                out.addColumn(dst);
            }
        }

        for (CollapseSpec spec : specs) {
            Series src = df.getColumn(spec.sourceVar);
            VariableMeta meta = new VariableMeta(spec.targetVar, ColumnType.NUMERIC);
            meta.setLabel("(" + spec.stat.getName() + ") " + src.getMeta().getLabel());
            Series dst = new Series(meta, nOut);
            for (Map.Entry<String, List<Integer>> g : ordered) {
                dst.addDouble(aggregate(src, g.getValue(), spec.stat));
            }
            out.addColumn(dst);
        }

        out.setRowCount(nOut);
        return out;
    }

    private static double aggregate(Series s, List<Integer> rows, Stat stat) {
        List<Double> values = new ArrayList<>(rows.size());
        for (int r : rows) {
            double v = s.getDouble(r);
            if (!StatMissingValue.isMissing(v)) values.add(v);
        }
        int m = values.size();

        switch (stat) {
            case COUNT:
                return m;
            case FIRST:
                return values.isEmpty() ? StatMissingValue.SYSTEM : values.get(0);
            case LAST:
                return values.isEmpty() ? StatMissingValue.SYSTEM : values.get(m - 1);
            default:
                break;
        }

        if (m == 0) return StatMissingValue.SYSTEM;

        switch (stat) {
            case SUM: {
                double sum = 0.0;
                for (double v : values) sum += v;
                return sum;
            }
            case MEAN: {
                double sum = 0.0;
                for (double v : values) sum += v;
                return sum / m;
            }
            case SD: {
                if (m < 2) return StatMissingValue.SYSTEM;
                double sum = 0.0;
                for (double v : values) sum += v;
                double mean = sum / m;
                double acc = 0.0;
                for (double v : values) {
                    double d = v - mean;
                    acc += d * d;
                }
                return Math.sqrt(acc / (m - 1));
            }
            case MIN: {
                double min = Double.MAX_VALUE;
                for (double v : values) min = Math.min(min, v);
                return min;
            }
            case MAX: {
                double max = -Double.MAX_VALUE;
                for (double v : values) max = Math.max(max, v);
                return max;
            }
            case MEDIAN:
                return percentile(values, 0.50);
            case P25:
                return percentile(values, 0.25);
            case P75:
                return percentile(values, 0.75);
            default:
                return StatMissingValue.SYSTEM;
        }
    }

    private static double percentile(List<Double> values, double p) {
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int m = sorted.size();
        if (m == 1) return sorted.get(0);
        double rank = p * (m - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);
        if (low == high) return sorted.get(low);
        double w = rank - low;
        return sorted.get(low) * (1.0 - w) + sorted.get(high) * w;
    }

    // =====================================================================
    // Shared helpers
    // =====================================================================

    /** Builds the composite key used to match observations across datasets. */
    public static String compositeKey(DataFrame df, List<String> keyVars, int row) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keyVars.size(); i++) {
            if (i > 0) sb.append('');
            Series s = df.getColumn(keyVars.get(i));
            sb.append(s == null ? "" : rawToken(s, row));
        }
        return sb.toString();
    }

    /**
     * The raw value of a cell as a matching token — numeric columns bypass value labels
     * and display formats so that two datasets join on the stored value, not on its label.
     */
    private static String rawToken(Series s, int row) {
        if (s.isNumeric()) {
            double v = s.getDouble(row);
            if (StatMissingValue.isMissing(v)) return "";
            if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
            return String.format(Locale.US, "%.10g", v).trim();
        }
        return s.getString(row).trim();
    }

    private static int compareGroupKeys(DataFrame df, List<String> byVars, int rowA, int rowB) {
        for (String v : byVars) {
            Series s = df.getColumn(v);
            if (s == null) continue;
            int cmp;
            if (s.isNumeric()) {
                cmp = Double.compare(s.getDouble(rowA), s.getDouble(rowB));
            } else {
                cmp = s.getString(rowA).compareToIgnoreCase(s.getString(rowB));
            }
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    /** Orders reshape suffixes numerically when they are numbers, alphabetically otherwise. */
    private static int compareSuffix(String a, String b) {
        boolean na = isNumeric(a);
        boolean nb = isNumeric(b);
        if (na && nb) {
            int cmp = Double.compare(Double.parseDouble(a), Double.parseDouble(b));
            if (cmp != 0) return cmp;
        } else if (na != nb) {
            return na ? -1 : 1;
        }
        return a.compareTo(b);
    }

    private static boolean isNumeric(String s) {
        if (s == null || s.trim().isEmpty()) return false;
        try {
            Double.parseDouble(s.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static void appendValue(Series dst, Series src, int row) {
        if (dst.isNumeric()) {
            // Series.getDouble parses string columns on the fly, so a string source
            // feeding a numeric destination degrades to missing rather than throwing.
            dst.addDouble(src.getDouble(row));
        } else {
            dst.addString(src.getString(row));
        }
    }

    /** Appends a value read from a differently-typed source column. */
    private static void appendConverted(Series dst, Series src, int row) {
        if (row < 0) {
            appendMissing(dst);
            return;
        }
        appendValue(dst, src, row);
    }

    private static void appendMissing(Series dst) {
        if (dst.isNumeric()) {
            dst.addDouble(StatMissingValue.SYSTEM);
        } else {
            dst.addString("");
        }
    }

    private static VariableMeta copyMeta(VariableMeta src) {
        VariableMeta meta = new VariableMeta(src.getName(), src.getType());
        meta.setLabel(src.getLabel().equals(src.getName()) ? "" : src.getLabel());
        meta.setFormat(src.getFormat());
        meta.setValueLabelName(src.getValueLabelName());
        for (Map.Entry<Long, String> e : src.getValueLabels().entrySet()) {
            meta.addValueLabel(e.getKey(), e.getValue());
        }
        return meta;
    }

    private static Set<String> lowerSet(List<String> names) {
        Set<String> out = new LinkedHashSet<>();
        for (String n : names) out.add(n.toLowerCase(Locale.US));
        return out;
    }

    private static boolean containsIgnoreCase(List<String> list, String target) {
        if (list == null) return false;
        for (String s : list) {
            if (s.equalsIgnoreCase(target)) return true;
        }
        return false;
    }
}
