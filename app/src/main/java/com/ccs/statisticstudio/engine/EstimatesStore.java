package com.ccs.statisticstudio.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * In-memory register of estimated models, the backing store for
 * {@code estimates store}, {@code estimates dir} and the table builders
 * {@code esttab} / {@code outreg2}.
 *
 * <p>A stored model is a snapshot: coefficients, standard errors, fit statistics and the
 * command that produced it. That is what makes it possible to fit several specifications
 * in sequence and then line them up side by side as columns of a publication table.
 */
public class EstimatesStore {

    /** One snapshot of an estimation. */
    public static class StoredModel {
        public final String name;
        public final RegressionResult result;
        public final String commandLine;
        public final long storedAt;

        public StoredModel(String name, RegressionResult result, String commandLine) {
            this.name = name;
            this.result = result;
            this.commandLine = commandLine;
            this.storedAt = System.currentTimeMillis();
        }

        /** Short estimator description shown by {@code estimates dir}. */
        public String describe() {
            return String.format(Locale.US, "%-12s %-28s N=%d, k=%d",
                    name, result.getModelTitle(), result.getNObs(), result.getKVars());
        }
    }

    private final Map<String, StoredModel> models = new LinkedHashMap<>();

    /** Stores (or replaces) a model under {@code name}. */
    public void store(String name, RegressionResult result, String commandLine) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("estimates store requires a name\nr(198);");
        }
        models.put(name.trim(), new StoredModel(name.trim(), result, commandLine));
    }

    public StoredModel get(String name) {
        if (name == null) return null;
        StoredModel m = models.get(name.trim());
        if (m != null) return m;
        for (Map.Entry<String, StoredModel> e : models.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name.trim())) return e.getValue();
        }
        return null;
    }

    public boolean has(String name) {
        return get(name) != null;
    }

    public boolean drop(String name) {
        StoredModel m = get(name);
        if (m == null) return false;
        models.remove(m.name);
        return true;
    }

    public void clear() {
        models.clear();
    }

    public List<StoredModel> list() {
        return new ArrayList<>(models.values());
    }

    public List<String> names() {
        return new ArrayList<>(models.keySet());
    }

    public int size() {
        return models.size();
    }

    /** Resolves a list of names into models, failing on the first one that is not stored. */
    public List<StoredModel> resolve(List<String> names) {
        List<StoredModel> out = new ArrayList<>();
        for (String n : names) {
            StoredModel m = get(n);
            if (m == null) {
                throw new IllegalArgumentException("estimation result " + n + " not found\nr(111);");
            }
            out.add(m);
        }
        return out;
    }
}
