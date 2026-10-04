package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Expands a Stata variable list containing factor-variable notation into a numeric
 * design matrix, without ever materialising dummy columns in the dataset itself.
 *
 * <p>Supported notation:
 * <ul>
 *   <li>{@code mpg} — a continuous regressor;</li>
 *   <li>{@code i.rep78} — one indicator per level, the lowest level held back as base;</li>
 *   <li>{@code 3b.rep78} — the same, but with level 3 chosen as the base;</li>
 *   <li>{@code c.age} — an explicitly continuous regressor;</li>
 *   <li>{@code c.age#c.income} — the product of two continuous regressors;</li>
 *   <li>{@code c.age#i.educ} — a separate age slope inside every education level;</li>
 *   <li>{@code i.foreign##c.mpg} — full factorial: main effects plus the interaction.</li>
 * </ul>
 *
 * <p>Rows with a missing value in any participating variable are dropped listwise, which
 * is what Stata does, and levels left empty by that deletion are omitted from the matrix.
 * The {@link #getLayout()} list describes how the estimation table should be printed,
 * including the {@code (base)} rows.
 */
public class DesignMatrix {

    /** One printable line of a coefficient table. */
    public static class CoefRow {
        public final String label;
        /** Index into the coefficient vector, or -1 for header and base rows. */
        public final int betaIndex;
        public final boolean isHeader;
        public final boolean isBase;

        CoefRow(String label, int betaIndex, boolean isHeader, boolean isBase) {
            this.label = label;
            this.betaIndex = betaIndex;
            this.isHeader = isHeader;
            this.isBase = isBase;
        }

        public static CoefRow coefficient(String label, int index) {
            return new CoefRow(label, index, false, false);
        }

        public static CoefRow header(String label) {
            return new CoefRow(label, -1, true, false);
        }

        public static CoefRow base(String label) {
            return new CoefRow(label, -1, false, true);
        }
    }

    /** A single factor of one interaction term. */
    private static class Part {
        String varName;
        boolean isFactor;
        Double explicitBase;
        List<Double> levels = new ArrayList<>();
        double baseLevel;
    }

    /** One term of the variable list — an interaction of one or more {@link Part}s. */
    private static class Term {
        String raw;
        final List<Part> parts = new ArrayList<>();

        boolean hasFactor() {
            for (Part p : parts) {
                if (p.isFactor) return true;
            }
            return false;
        }
    }

    private final List<String> columnNames = new ArrayList<>();
    private final List<double[]> columns = new ArrayList<>();
    /** Canonical description of the term each column came from, e.g. {@code "rep78"} or {@code "foreign#c.mpg"}. */
    private final List<String> columnTermKeys = new ArrayList<>();
    /** True when the column is a plain indicator of a single factor, with no interaction. */
    private final List<Boolean> columnPureIndicator = new ArrayList<>();
    private final List<CoefRow> layout = new ArrayList<>();
    private int[] rowIndices = new int[0];
    private boolean hasFactorNotation;
    private final List<String> omittedColumns = new ArrayList<>();

    private DesignMatrix() {
    }

    /** True when at least one term used {@code i.}, {@code c.} or {@code #}. */
    public boolean hasFactorNotation() {
        return hasFactorNotation;
    }

    /** Design-matrix column names, in coefficient order (the constant is not included). */
    public List<String> getColumnNames() {
        return new ArrayList<>(columnNames);
    }

    /** Column-major data: {@code getColumns().get(j)[i]} is column {@code j} of retained row {@code i}. */
    public List<double[]> getColumns() {
        return columns;
    }

    public int getColumnCount() {
        return columns.size();
    }

    public int getRowCount() {
        return rowIndices.length;
    }

    /** Original DataFrame row numbers that survived listwise deletion. */
    public int[] getRowIndices() {
        return rowIndices;
    }

    public List<CoefRow> getLayout() {
        return layout;
    }

    /**
     * The term a column belongs to. Columns sharing a term key are the sibling levels of
     * the same factor (or the same interaction), which is what {@code margins} needs in
     * order to compute a discrete change instead of a derivative.
     */
    public String getColumnTermKey(int columnIndex) {
        return columnTermKeys.get(columnIndex);
    }

    /** True when the column is a bare {@code i.var} indicator rather than part of an interaction. */
    public boolean isPureIndicator(int columnIndex) {
        return columnPureIndicator.get(columnIndex);
    }

    /** Names of columns dropped because the level was empty after listwise deletion. */
    public List<String> getOmittedColumns() {
        return omittedColumns;
    }

    /** Pulls the dependent variable for the retained rows. */
    public double[] extractY(DataFrame df, String depVar) {
        Series s = df.getColumn(depVar);
        double[] y = new double[rowIndices.length];
        for (int i = 0; i < rowIndices.length; i++) {
            y[i] = (s != null) ? s.getDouble(rowIndices[i]) : Double.NaN;
        }
        return y;
    }

    /** True when {@code token} uses factor-variable notation and so needs expansion. */
    public static boolean isFactorNotation(String token) {
        if (token == null) return false;
        String t = token.trim();
        if (t.contains("#")) return true;
        String lower = t.toLowerCase(Locale.US);
        if (lower.startsWith("i.") || lower.startsWith("c.")) return true;
        return lower.matches("^\\d+b\\..+");
    }

    /** True when any element of {@code terms} needs factor expansion. */
    public static boolean anyFactorNotation(List<String> terms) {
        if (terms == null) return false;
        for (String t : terms) {
            if (isFactorNotation(t)) return true;
        }
        return false;
    }

    /**
     * Builds the design matrix.
     *
     * @param df       the active dataset
     * @param terms    the independent-variable list, possibly using factor notation
     * @param depVar   dependent variable to include in listwise deletion, or {@code null}
     * @param extraVars further variables that must be non-missing (panel id, weights, …)
     * @param rowFilter optional per-row mask; rows where this is {@code false} are excluded
     */
    public static DesignMatrix build(DataFrame df, List<String> terms, String depVar,
                                     List<String> extraVars, boolean[] rowFilter) {
        DesignMatrix dm = new DesignMatrix();

        List<Term> parsed = new ArrayList<>();
        for (String raw : terms) {
            if (raw == null || raw.trim().isEmpty()) continue;
            if (isFactorNotation(raw)) dm.hasFactorNotation = true;
            parsed.addAll(parseTermWithFactorial(raw.trim()));
        }

        // Every variable that participates, for listwise deletion.
        Set<String> involved = new LinkedHashSet<>();
        if (depVar != null && !depVar.trim().isEmpty()) involved.add(depVar.trim());
        if (extraVars != null) {
            for (String v : extraVars) {
                if (v != null && !v.trim().isEmpty()) involved.add(v.trim());
            }
        }
        for (Term t : parsed) {
            for (Part p : t.parts) {
                involved.add(p.varName);
                Series s = df.getColumn(p.varName);
                if (s == null) {
                    throw new IllegalArgumentException("variable " + p.varName + " not found\nr(111);");
                }
                if (!s.isNumeric()) {
                    throw new IllegalArgumentException(p.varName + " is a string variable; not allowed");
                }
            }
        }

        int nTotal = df.getRowCount();
        List<Integer> keep = new ArrayList<>(nTotal);
        outer:
        for (int i = 0; i < nTotal; i++) {
            if (rowFilter != null && (i >= rowFilter.length || !rowFilter[i])) continue;
            for (String v : involved) {
                Series s = df.getColumn(v);
                if (s == null) continue outer;
                if (s.isNumeric()) {
                    if (StatMissingValue.isMissing(s.getDouble(i))) continue outer;
                } else if (s.getString(i).trim().isEmpty()) {
                    continue outer;
                }
            }
            keep.add(i);
        }

        dm.rowIndices = new int[keep.size()];
        for (int i = 0; i < keep.size(); i++) {
            dm.rowIndices[i] = keep.get(i);
        }
        int n = dm.rowIndices.length;

        // Resolve the observed levels of every factor part.
        for (Term t : parsed) {
            for (Part p : t.parts) {
                if (!p.isFactor) continue;
                Series s = df.getColumn(p.varName);
                TreeSet<Double> levels = new TreeSet<>();
                for (int idx : dm.rowIndices) {
                    double v = s.getDouble(idx);
                    if (!StatMissingValue.isMissing(v)) levels.add(v);
                }
                p.levels = new ArrayList<>(levels);
                if (p.levels.isEmpty()) {
                    throw new IllegalArgumentException("factor variable " + p.varName + " has no non-missing levels");
                }
                if (p.explicitBase != null && p.levels.contains(p.explicitBase)) {
                    p.baseLevel = p.explicitBase;
                } else {
                    p.baseLevel = p.levels.get(0);
                }
            }
        }

        // Emit the columns term by term.
        for (Term t : parsed) {
            dm.emitTerm(df, t, n);
        }

        return dm;
    }

    /** Convenience overload for the common case: no extra variables, no row filter. */
    public static DesignMatrix build(DataFrame df, List<String> terms, String depVar) {
        return build(df, terms, depVar, null, null);
    }

    private void emitTerm(DataFrame df, Term term, int n) {
        boolean singleContinuous = term.parts.size() == 1 && !term.parts.get(0).isFactor;

        if (singleContinuous) {
            Part p = term.parts.get(0);
            Series s = df.getColumn(p.varName);
            double[] col = new double[n];
            for (int i = 0; i < n; i++) {
                col[i] = s.getDouble(rowIndices[i]);
            }
            addColumn(p.varName, col, CoefRow.coefficient(p.varName, columns.size()),
                    p.varName, false);
            return;
        }

        // Interaction and/or factor term: iterate the cartesian product of the parts.
        String headerLabel = describeTerm(term);
        boolean needHeader = term.hasFactor();
        boolean headerEmitted = false;

        List<int[]> combos = cartesian(term);
        for (int[] combo : combos) {
            StringBuilder name = new StringBuilder();
            double[] col = new double[n];
            boolean isBaseCombo = false;

            for (int pi = 0; pi < term.parts.size(); pi++) {
                Part p = term.parts.get(pi);
                if (pi > 0) name.append('#');
                if (p.isFactor) {
                    double level = p.levels.get(combo[pi]);
                    if (level == p.baseLevel) isBaseCombo = true;
                    name.append(formatLevel(level)).append('.').append(p.varName);
                } else {
                    name.append("c.").append(p.varName);
                }
            }

            if (isBaseCombo) {
                if (needHeader && !headerEmitted) {
                    layout.add(CoefRow.header(headerLabel));
                    headerEmitted = true;
                }
                layout.add(CoefRow.base(baseRowLabel(term, combo)));
                continue;
            }

            for (int i = 0; i < n; i++) {
                int row = rowIndices[i];
                double value = 1.0;
                for (int pi = 0; pi < term.parts.size(); pi++) {
                    Part p = term.parts.get(pi);
                    Series s = df.getColumn(p.varName);
                    double v = s.getDouble(row);
                    if (p.isFactor) {
                        double level = p.levels.get(combo[pi]);
                        value *= (v == level) ? 1.0 : 0.0;
                    } else {
                        value *= v;
                    }
                    if (value == 0.0) break;
                }
                col[i] = value;
            }

            if (isAllZero(col)) {
                omittedColumns.add(name.toString());
                continue;
            }

            if (needHeader && !headerEmitted) {
                layout.add(CoefRow.header(headerLabel));
                headerEmitted = true;
            }
            String label = needHeader ? shortLevelLabel(term, combo) : name.toString();
            boolean pureIndicator = term.parts.size() == 1 && term.parts.get(0).isFactor;
            addColumn(name.toString(), col, CoefRow.coefficient(label, columns.size()),
                    headerLabel, pureIndicator);
        }
    }

    private void addColumn(String name, double[] data, CoefRow row, String termKey, boolean pureIndicator) {
        columnNames.add(name);
        columns.add(data);
        columnTermKeys.add(termKey);
        columnPureIndicator.add(pureIndicator);
        layout.add(row);
    }

    private static boolean isAllZero(double[] col) {
        for (double v : col) {
            if (v != 0.0) return false;
        }
        return true;
    }

    private static List<int[]> cartesian(Term term) {
        List<int[]> out = new ArrayList<>();
        int[] sizes = new int[term.parts.size()];
        for (int i = 0; i < sizes.length; i++) {
            Part p = term.parts.get(i);
            sizes[i] = p.isFactor ? p.levels.size() : 1;
        }
        int[] idx = new int[sizes.length];
        while (true) {
            out.add(idx.clone());
            int pos = sizes.length - 1;
            while (pos >= 0) {
                idx[pos]++;
                if (idx[pos] < sizes[pos]) break;
                idx[pos] = 0;
                pos--;
            }
            if (pos < 0) break;
        }
        return out;
    }

    private static String describeTerm(Term term) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < term.parts.size(); i++) {
            if (i > 0) sb.append('#');
            Part p = term.parts.get(i);
            if (!p.isFactor) sb.append("c.");
            sb.append(p.varName);
        }
        return sb.toString();
    }

    /** Short label used inside a factor block, e.g. {@code "2"} or {@code "2#c.mpg"}. */
    private static String shortLevelLabel(Term term, int[] combo) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < term.parts.size(); i++) {
            if (i > 0) sb.append('#');
            Part p = term.parts.get(i);
            if (p.isFactor) {
                sb.append(formatLevel(p.levels.get(combo[i])));
            } else {
                sb.append("c.").append(p.varName);
            }
        }
        return sb.toString();
    }

    private static String baseRowLabel(Term term, int[] combo) {
        return shortLevelLabel(term, combo);
    }

    private static String formatLevel(double level) {
        if (Math.abs(level - Math.rint(level)) < 1e-9) {
            return String.valueOf((long) Math.rint(level));
        }
        return String.format(Locale.US, "%g", level);
    }

    /**
     * Parses one variable-list token, expanding the full-factorial operator {@code ##}.
     * {@code a##b} becomes the three terms {@code a}, {@code b} and {@code a#b}.
     */
    private static List<Term> parseTermWithFactorial(String raw) {
        List<Term> out = new ArrayList<>();
        if (raw.contains("##")) {
            String[] pieces = raw.split("##");
            List<Part> parts = new ArrayList<>();
            for (String piece : pieces) {
                parts.add(parsePart(piece.trim()));
            }
            int m = parts.size();
            // Every non-empty subset, ordered by size so main effects come first.
            for (int size = 1; size <= m; size++) {
                for (int mask = 1; mask < (1 << m); mask++) {
                    if (Integer.bitCount(mask) != size) continue;
                    Term t = new Term();
                    StringBuilder rawName = new StringBuilder();
                    for (int i = 0; i < m; i++) {
                        if ((mask & (1 << i)) == 0) continue;
                        if (rawName.length() > 0) rawName.append('#');
                        rawName.append(pieces[i].trim());
                        t.parts.add(copyPart(parts.get(i)));
                    }
                    t.raw = rawName.toString();
                    out.add(t);
                }
            }
            return out;
        }

        Term t = new Term();
        t.raw = raw;
        for (String piece : raw.split("#")) {
            String p = piece.trim();
            if (!p.isEmpty()) t.parts.add(parsePart(p));
        }
        if (t.parts.isEmpty()) {
            throw new IllegalArgumentException("invalid variable specification: " + raw);
        }
        out.add(t);
        return out;
    }

    private static Part copyPart(Part src) {
        Part p = new Part();
        p.varName = src.varName;
        p.isFactor = src.isFactor;
        p.explicitBase = src.explicitBase;
        return p;
    }

    private static Part parsePart(String token) {
        Part p = new Part();
        String t = token.trim();
        String lower = t.toLowerCase(Locale.US);

        if (lower.startsWith("i.")) {
            p.isFactor = true;
            p.varName = t.substring(2).trim();
        } else if (lower.startsWith("c.")) {
            p.isFactor = false;
            p.varName = t.substring(2).trim();
        } else if (lower.matches("^\\d+b\\..+")) {
            int dot = t.indexOf('.');
            String basePart = t.substring(0, dot);
            p.isFactor = true;
            p.explicitBase = Double.parseDouble(basePart.substring(0, basePart.length() - 1));
            p.varName = t.substring(dot + 1).trim();
        } else {
            p.isFactor = false;
            p.varName = t;
        }

        if (p.varName.isEmpty()) {
            throw new IllegalArgumentException("invalid variable specification: " + token);
        }
        return p;
    }
}
