package com.ccs.statisticstudio.engine;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * The panel declaration created by {@code xtset panelvar [timevar]}.
 *
 * <p>Holds only the variable names and the time increment; the actual grouping is
 * recomputed on demand by {@link #buildStructure}, because commands such as
 * {@code drop}, {@code keep} and {@code generate} change the dataset underneath a
 * declaration that stays valid.
 */
public class PanelSettings implements Serializable {

    private final String panelVar;
    private final String timeVar;
    private final double delta;

    public PanelSettings(String panelVar, String timeVar, double delta) {
        this.panelVar = panelVar;
        this.timeVar = timeVar;
        this.delta = (delta > 0) ? delta : 1.0;
    }

    public String getPanelVar() {
        return panelVar;
    }

    public String getTimeVar() {
        return timeVar;
    }

    public boolean hasTimeVar() {
        return timeVar != null && !timeVar.trim().isEmpty();
    }

    public double getDelta() {
        return delta;
    }

    /** How evenly the panel is filled, in Stata's vocabulary. */
    public enum Balance {
        STRONGLY_BALANCED("strongly balanced"),
        WEAKLY_BALANCED("weakly balanced"),
        UNBALANCED("unbalanced");

        private final String label;

        Balance(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    /** The concrete grouping of a set of rows into panels. */
    public static class Structure {
        /** Dense group index for every element of {@link #rowIndices}. */
        public int[] groupOfRow;
        /** Original DataFrame row numbers, grouped and in input order. */
        public int[] rowIndices;
        /** Row positions (indices into {@link #rowIndices}) belonging to each group. */
        public List<int[]> groups = new ArrayList<>();
        /** Panel-variable value of each group, in group-index order. */
        public double[] groupKeys;
        public int nGroups;
        public int nObs;
        public int tMin;
        public int tMax;
        public double tAvg;
        public Balance balance = Balance.UNBALANCED;
        /** Distinct time periods observed anywhere in the panel. */
        public int nPeriods;

        public int groupSize(int g) {
            return groups.get(g).length;
        }
    }

    /**
     * Groups {@code rowIndices} by the panel variable.
     *
     * @param rowIndices rows to consider, or {@code null} for every row of {@code df}
     */
    public Structure buildStructure(DataFrame df, int[] rowIndices) {
        if (panelVar == null) {
            throw new IllegalStateException("panel variable not set; use xtset varname ...\nr(459);");
        }
        Series idSeries = df.getColumn(panelVar);
        if (idSeries == null) {
            throw new IllegalArgumentException("panel variable " + panelVar + " not found\nr(111);");
        }
        Series timeSeries = hasTimeVar() ? df.getColumn(timeVar) : null;
        if (hasTimeVar() && timeSeries == null) {
            throw new IllegalArgumentException("time variable " + timeVar + " not found\nr(111);");
        }

        int[] rows = rowIndices;
        if (rows == null) {
            rows = new int[df.getRowCount()];
            for (int i = 0; i < rows.length; i++) rows[i] = i;
        }

        // Drop rows whose panel identifier is missing; Stata refuses to use them.
        List<Integer> usable = new ArrayList<>(rows.length);
        for (int r : rows) {
            if (!StatMissingValue.isMissing(idSeries.getDouble(r))) {
                usable.add(r);
            }
        }

        Structure st = new Structure();
        st.rowIndices = new int[usable.size()];
        for (int i = 0; i < usable.size(); i++) {
            st.rowIndices[i] = usable.get(i);
        }
        st.nObs = st.rowIndices.length;
        st.groupOfRow = new int[st.nObs];

        Map<Double, Integer> keyToGroup = new HashMap<>();
        List<List<Integer>> members = new ArrayList<>();
        List<Double> keys = new ArrayList<>();

        for (int i = 0; i < st.nObs; i++) {
            double key = idSeries.getDouble(st.rowIndices[i]);
            Integer g = keyToGroup.get(key);
            if (g == null) {
                g = members.size();
                keyToGroup.put(key, g);
                members.add(new ArrayList<>());
                keys.add(key);
            }
            st.groupOfRow[i] = g;
            members.get(g).add(i);
        }

        st.nGroups = members.size();
        st.groupKeys = new double[st.nGroups];
        for (int g = 0; g < st.nGroups; g++) {
            List<Integer> list = members.get(g);
            int[] arr = new int[list.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = list.get(i);
            st.groups.add(arr);
            st.groupKeys[g] = keys.get(g);
        }

        st.tMin = Integer.MAX_VALUE;
        st.tMax = 0;
        for (int[] g : st.groups) {
            st.tMin = Math.min(st.tMin, g.length);
            st.tMax = Math.max(st.tMax, g.length);
        }
        if (st.nGroups == 0) st.tMin = 0;
        st.tAvg = (st.nGroups > 0) ? ((double) st.nObs / st.nGroups) : 0.0;

        if (timeSeries != null) {
            TreeSet<Double> allPeriods = new TreeSet<>();
            for (int i = 0; i < st.nObs; i++) {
                double t = timeSeries.getDouble(st.rowIndices[i]);
                if (!StatMissingValue.isMissing(t)) allPeriods.add(t);
            }
            st.nPeriods = allPeriods.size();

            boolean allComplete = true;
            for (int[] g : st.groups) {
                TreeSet<Double> own = new TreeSet<>();
                for (int pos : g) {
                    own.add(timeSeries.getDouble(st.rowIndices[pos]));
                }
                if (own.size() != allPeriods.size() || !own.containsAll(allPeriods)) {
                    allComplete = false;
                    break;
                }
            }
            if (allComplete) {
                st.balance = Balance.STRONGLY_BALANCED;
            } else if (st.tMin == st.tMax) {
                st.balance = Balance.WEAKLY_BALANCED;
            } else {
                st.balance = Balance.UNBALANCED;
            }
        } else {
            st.nPeriods = st.tMax;
            st.balance = (st.tMin == st.tMax) ? Balance.WEAKLY_BALANCED : Balance.UNBALANCED;
        }

        return st;
    }

    /**
     * Verifies that {@code (panelvar, timevar)} identifies observations uniquely, the
     * condition {@code xtset} enforces before accepting a declaration.
     *
     * @return {@code null} when the declaration is valid, otherwise a description of the
     *         first duplicate found
     */
    public String findDuplicateKey(DataFrame df) {
        if (!hasTimeVar()) return null;
        Series idSeries = df.getColumn(panelVar);
        Series timeSeries = df.getColumn(timeVar);
        if (idSeries == null || timeSeries == null) return null;

        Map<String, Integer> seenPairs = new HashMap<>();
        int n = df.getRowCount();
        for (int i = 0; i < n; i++) {
            double id = idSeries.getDouble(i);
            double t = timeSeries.getDouble(i);
            if (StatMissingValue.isMissing(id) || StatMissingValue.isMissing(t)) continue;
            String key = id + " " + t;
            Integer prev = seenPairs.put(key, i);
            if (prev != null) {
                return String.format(Locale.US,
                        "repeated time values within panel (%s = %s, %s = %s at obs %d and %d)",
                        panelVar, trimNumber(id), timeVar, trimNumber(t), prev + 1, i + 1);
            }
        }
        return null;
    }

    private static String trimNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.US, "%g", v);
    }
}
