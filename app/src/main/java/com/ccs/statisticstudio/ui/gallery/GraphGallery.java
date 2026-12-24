package com.ccs.statisticstudio.ui.gallery;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.graph.GraphSpec;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.project.Project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * The graphs offered in the gallery and the commands that draw them.
 *
 * <p>Nothing here knows how a graph is drawn: an entry is a command with gaps, the
 * variables that may fill them, and a picture made by running that same command on a small
 * built-in sample. A thumbnail therefore cannot promise something the command does not do.
 */
public final class GraphGallery {

    /** What a gap in a command accepts. */
    public enum Kind {
        /** Any numeric variable. */
        NUMBER,
        /** A variable with a few distinct values. */
        GROUP,
        /** A variable with exactly two distinct values. */
        PAIR,
        /** A numeric variable that is 1 when something happened and 0 when it did not. */
        EVENT,
        /** A numeric variable that holds a time; any number will do, one named so comes first. */
        TIME,
        /** Numbers to predict or groups to predict. */
        ANY
    }

    /** The question an entry answers, used as a filter. */
    public enum Topic {
        COMPARE(R.string.gallery_topic_compare),
        RELATE(R.string.gallery_topic_relate),
        SPREAD(R.string.gallery_topic_spread),
        STRUCTURE(R.string.gallery_topic_structure),
        STUDY(R.string.gallery_topic_study);

        public final int title;

        Topic(int title) {
            this.title = title;
        }
    }

    /** One gap: how many variables it takes and what kind. */
    public static final class Slot {
        public final int label;
        public final Kind kind;
        public final int min;
        public final int max;
        /** Variables of the built-in sample that fill the gap for the thumbnail. */
        final List<String> example;

        public Slot(int label, Kind kind, int min, int max, String... example) {
            this.label = label;
            this.kind = kind;
            this.min = min;
            this.max = max;
            this.example = Arrays.asList(example);
        }
    }

    public static final class Entry {
        public final String id;
        public final Topic topic;
        public final int title;
        public final int description;
        public final List<Slot> slots;
        /** The command, with {@code {0}}, {@code {1}} ... where the slots go. */
        final String template;

        Entry(String id, Topic topic, int title, int description, String template, Slot... slots) {
            this.id = id;
            this.topic = topic;
            this.title = title;
            this.description = description;
            this.template = template;
            this.slots = Collections.unmodifiableList(Arrays.asList(slots));
        }

        /** Whether the picture shows the dataset; a simulation does without one. */
        public boolean needsData() {
            return !slots.isEmpty();
        }

        /** The finished command, or null while a required gap is still empty. */
        public String command(List<List<String>> chosen) {
            String out = template;
            for (int i = 0; i < slots.size(); i++) {
                List<String> names = i < chosen.size() ? chosen.get(i) : Collections.emptyList();
                if (names.size() < slots.get(i).min) return null;
                out = out.replace("{" + i + "}", String.join(" ", names));
            }
            return out.trim();
        }

        /** The same command for display, unfilled gaps shown as an ellipsis. */
        public String preview(List<List<String>> chosen) {
            String out = template;
            for (int i = 0; i < slots.size(); i++) {
                List<String> names = i < chosen.size() ? chosen.get(i) : Collections.emptyList();
                String text = names.isEmpty() && slots.get(i).min > 0 ? "\u2026" : String.join(" ", names);
                if (!names.isEmpty() && names.size() < slots.get(i).min) text += " \u2026";
                out = out.replace("{" + i + "}", text);
            }
            return out.trim();
        }
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();

    private static Slot value() {
        return new Slot(R.string.gallery_slot_value, Kind.NUMBER, 1, 1, "y");
    }

    private static Slot group() {
        return new Slot(R.string.gallery_slot_group, Kind.GROUP, 1, 1, "group");
    }

    private static Slot several(int min, int max, String... example) {
        return new Slot(R.string.gallery_slot_variables, Kind.NUMBER, min, max, example);
    }

    private static Slot axisY() {
        return new Slot(R.string.gallery_slot_y, Kind.NUMBER, 1, 1, "y");
    }

    private static Slot axisX() {
        return new Slot(R.string.gallery_slot_x, Kind.NUMBER, 1, 1, "x");
    }

    private static void add(String id, Topic topic, int title, int description, String template, Slot... slots) {
        ENTRIES.add(new Entry(id, topic, title, description, template, slots));
    }

    static {
        Slot colour = new Slot(R.string.gallery_slot_colour, Kind.GROUP, 1, 1, "sex");

        add("bar", Topic.COMPARE, R.string.gallery_bar, R.string.gallery_bar_desc,
                "graph bar (mean) {0}, over({1})", value(), group());
        add("hbar", Topic.COMPARE, R.string.gallery_hbar, R.string.gallery_hbar_desc,
                "graph hbar (mean) {0}, over({1})", value(), group());
        add("bar_groups", Topic.COMPARE, R.string.gallery_bar_groups, R.string.gallery_bar_groups_desc,
                "graph bar (mean) {0}, over({2}) over({1})", value(), group(), colour);
        add("bar_stack", Topic.COMPARE, R.string.gallery_bar_stack, R.string.gallery_bar_stack_desc,
                "graph bar, over({1}) over({0}) stack percent", group(), colour);
        add("hbar_stack", Topic.COMPARE, R.string.gallery_hbar_stack, R.string.gallery_hbar_stack_desc,
                "graph hbar, over({1}) over({0}) stack percent", group(), colour);
        add("pyramid", Topic.COMPARE, R.string.gallery_pyramid, R.string.gallery_pyramid_desc,
                "graph pyramid {0}, over({1})",
                new Slot(R.string.gallery_slot_value, Kind.NUMBER, 1, 1, "age"),
                new Slot(R.string.gallery_slot_pair, Kind.PAIR, 1, 1, "sex"));
        add("box", Topic.COMPARE, R.string.gallery_box, R.string.gallery_box_desc,
                "graph box {0}, over({1})", value(), group());
        add("violin", Topic.COMPARE, R.string.gallery_violin, R.string.gallery_violin_desc,
                "graph violin {0}, over({1})", value(), group());
        add("pie", Topic.COMPARE, R.string.gallery_pie, R.string.gallery_pie_desc,
                "graph pie, over({0})", group());

        add("scatter", Topic.RELATE, R.string.gallery_scatter, R.string.gallery_scatter_desc,
                "scatter {0} {1}", axisY(), axisX());
        add("scatter_over", Topic.RELATE, R.string.gallery_scatter_over, R.string.gallery_scatter_over_desc,
                "scatter {0} {1}, over({2}) lfit", axisY(), axisX(), colour);
        add("scatter_by", Topic.RELATE, R.string.gallery_scatter_by, R.string.gallery_scatter_by_desc,
                "scatter {0} {1}, by({2})", axisY(), axisX(), group());
        add("fit_ci", Topic.RELATE, R.string.gallery_fit_ci, R.string.gallery_fit_ci_desc,
                "twoway (lfitci {0} {1}) (scatter {0} {1})", axisY(), axisX());
        add("line", Topic.RELATE, R.string.gallery_line, R.string.gallery_line_desc,
                "line {0} {1}",
                new Slot(R.string.gallery_slot_y, Kind.NUMBER, 1, 1, "trend"),
                new Slot(R.string.gallery_slot_x, Kind.NUMBER, 1, 1, "time"));
        add("matrix", Topic.RELATE, R.string.gallery_matrix, R.string.gallery_matrix_desc,
                "graph matrix {0}", several(2, 6, "y", "x", "z"));
        add("heatmap", Topic.RELATE, R.string.gallery_heatmap, R.string.gallery_heatmap_desc,
                "graph heatmap {0}", several(2, 12, "y", "x", "z", "age"));

        add("histogram", Topic.SPREAD, R.string.gallery_histogram, R.string.gallery_histogram_desc,
                "histogram {0}", value());
        add("histogram_over", Topic.SPREAD, R.string.gallery_histogram_over, R.string.gallery_histogram_over_desc,
                "histogram {0}, over({1}) percent", value(), colour);
        add("kdensity", Topic.SPREAD, R.string.gallery_kdensity, R.string.gallery_kdensity_desc,
                "kdensity {0}, over({1})", value(), group());
        add("histogram_by", Topic.SPREAD, R.string.gallery_histogram_by, R.string.gallery_histogram_by_desc,
                "histogram {0}, by({1})", value(), group());
        add("qnorm", Topic.SPREAD, R.string.gallery_qnorm, R.string.gallery_qnorm_desc,
                "qnorm {0}", value());

        add("dtree", Topic.STRUCTURE, R.string.gallery_dtree, R.string.gallery_dtree_desc,
                "dtree {0} {1}",
                new Slot(R.string.gallery_slot_outcome, Kind.ANY, 1, 1, "sick"),
                new Slot(R.string.gallery_slot_predictors, Kind.ANY, 1, 20, "x", "age", "sex"));
        add("svm", Topic.STRUCTURE, R.string.gallery_svm, R.string.gallery_svm_desc,
                "svm {0} {1} {2}",
                new Slot(R.string.gallery_slot_outcome_group, Kind.GROUP, 1, 1, "sick"), axisX(),
                new Slot(R.string.gallery_slot_y, Kind.NUMBER, 1, 1, "age"));
        add("svm_bw", Topic.STRUCTURE, R.string.gallery_svm_bw, R.string.gallery_svm_bw_desc,
                "svm {0} {1} {2}, bw",
                new Slot(R.string.gallery_slot_outcome_pair, Kind.PAIR, 1, 1, "sick"), axisX(),
                new Slot(R.string.gallery_slot_y, Kind.NUMBER, 1, 1, "age"));
        add("kmeans", Topic.STRUCTURE, R.string.gallery_kmeans, R.string.gallery_kmeans_desc,
                "cluster kmeans {0}, k(3) standardize", several(2, 20, "y", "x"));
        add("dendrogram", Topic.STRUCTURE, R.string.gallery_dendrogram, R.string.gallery_dendrogram_desc,
                "cluster wardslinkage {0}, standardize groups(3)", several(1, 20, "y", "x"));
        add("biplot", Topic.STRUCTURE, R.string.gallery_biplot, R.string.gallery_biplot_desc,
                "biplot {0}", several(2, 20, "y", "x", "z", "age"));

        add("roc", Topic.STUDY, R.string.gallery_roc, R.string.gallery_roc_desc,
                "roctab {0} {1}, graph",
                new Slot(R.string.gallery_slot_event, Kind.EVENT, 1, 1, "event"),
                new Slot(R.string.gallery_slot_marker, Kind.NUMBER, 1, 1, "age"));
        add("survival", Topic.STUDY, R.string.gallery_survival, R.string.gallery_survival_desc,
                "sts graph {1}, failure({0}) by({2}) risktable",
                new Slot(R.string.gallery_slot_event, Kind.EVENT, 1, 1, "event"),
                new Slot(R.string.gallery_slot_time, Kind.TIME, 1, 1, "waited"), colour);
        add("missing", Topic.STUDY, R.string.gallery_missing, R.string.gallery_missing_desc,
                "misstable graph {0}",
                new Slot(R.string.gallery_slot_all, Kind.ANY, 0, 20, "z", "lab", "visit", "waited"));
        add("power", Topic.STUDY, R.string.gallery_power, R.string.gallery_power_desc,
                "power twomeans 0 5, sd(10) graph");
        add("demo_ci", Topic.STUDY, R.string.gallery_demo_ci, R.string.gallery_demo_ci_desc, "demo ci");
        add("demo_clt", Topic.STUDY, R.string.gallery_demo_clt, R.string.gallery_demo_clt_desc, "demo clt");
    }

    private GraphGallery() {
    }

    public static List<Entry> entries() {
        return Collections.unmodifiableList(ENTRIES);
    }

    public static Entry find(String id) {
        for (Entry e : ENTRIES) if (e.id.equals(id)) return e;
        return null;
    }

    // =====================================================================
    // Which variables fit
    // =====================================================================

    /** The variables of a dataset sorted by what they can be used for. */
    public static final class Variables {
        private final List<String> numeric = new ArrayList<>();
        /** Numeric variables with enough values to be amounts, the better first suggestion. */
        private final List<String> amounts = new ArrayList<>();
        private final List<String> groups = new ArrayList<>();
        private final List<String> pairs = new ArrayList<>();
        private final List<String> events = new ArrayList<>();
        private final List<String> any = new ArrayList<>();

        /** Reads each column until it is clear that it has more than a dozen values. */
        public static Variables of(DataFrame df) {
            Variables v = new Variables();
            if (df == null) return v;
            for (Series s : df.getColumns()) {
                int distinct = distinct(s, 13);
                if (distinct == 0) continue;
                String name = s.getName();
                if (s.isNumeric()) {
                    v.numeric.add(name);
                    if (distinct > 12 && !isRowNumber(s)) v.amounts.add(name);
                }
                if (distinct >= 2 && distinct <= 12) v.groups.add(name);
                if (distinct == 2) v.pairs.add(name);
                if (distinct == 2 && s.isNumeric() && isEvent(s)) v.events.add(name);
                if (distinct >= 2 && (s.isNumeric() || distinct <= 12)) v.any.add(name);
            }
            return v;
        }

        /** Whether the variable only numbers the rows, as an identifier does. */
        public static boolean isRowNumber(Series s) {
            for (int i = 0; i < s.size(); i++) if (s.getDouble(i) != i + 1) return false;
            return true;
        }

        /** Whether the values are only 0 and 1; called for a variable with two of them. */
        private static boolean isEvent(Series s) {
            for (int i = 0; i < s.size(); i++) {
                double d = s.getDouble(i);
                if (!Double.isNaN(d) && d != 0 && d != 1) return false;
            }
            return true;
        }

        private static int distinct(Series s, int stopAt) {
            Set<Object> seen = new HashSet<>();
            for (int i = 0; i < s.size() && seen.size() < stopAt; i++) {
                if (s.isNumeric()) {
                    double d = s.getDouble(i);
                    if (!Double.isNaN(d)) seen.add(d);
                } else {
                    String t = s.getString(i);
                    if (t != null && !t.isEmpty()) seen.add(t);
                }
            }
            return seen.size();
        }

        /** Everything the gap accepts, in dataset order. */
        public List<String> matching(Slot slot) {
            switch (slot.kind) {
                case GROUP:
                    return new ArrayList<>(groups);
                case PAIR:
                    return new ArrayList<>(pairs);
                case EVENT:
                    return new ArrayList<>(events);
                case ANY:
                    return new ArrayList<>(any);
                default:
                    return new ArrayList<>(numeric);
            }
        }

        private static final String[] EVENT_NAMES = {"event", "relapse", "died", "dead", "death", "failure", "failed",
                "outcome", "disease", "sick", "diagnosis", "cured", "recovered", "survived", "подія", "помер", "хвороба"};
        private static final String[] TIME_NAMES = {"time", "weeks", "months", "days", "years", "duration", "survival",
                "час", "тижні", "місяці", "дні", "роки", "тривалість"};

        /** Numeric variables with one of the words as a whole part of their names, in the order of the words. */
        public List<String> named(String... words) {
            return named(numeric, words);
        }

        private static List<String> named(List<String> from, String... words) {
            List<String> out = new ArrayList<>();
            for (String word : words) {
                for (String name : from) {
                    if (Arrays.asList(name.toLowerCase(Locale.ROOT).split("[_0-9]+")).contains(word)) out.add(name);
                }
            }
            return out;
        }

        /** A sensible first choice for every gap, no variable used twice; gaps may stay empty. */
        public List<List<String>> suggest(Entry entry) {
            return suggest(entry.slots);
        }

        public List<List<String>> suggest(List<Slot> slots) {
            List<List<String>> out = new ArrayList<>();
            for (int i = 0; i < slots.size(); i++) out.add(new ArrayList<>());
            Set<String> used = new HashSet<>();
            // The scarcest kinds choose first, or a yes/no variable is spent as a number.
            for (Kind kind : new Kind[]{Kind.EVENT, Kind.TIME, Kind.PAIR, Kind.GROUP, Kind.ANY, Kind.NUMBER}) {
                for (int i = 0; i < slots.size(); i++) {
                    Slot slot = slots.get(i);
                    if (slot.kind != kind) continue;
                    List<String> order = new ArrayList<>();
                    if (kind == Kind.EVENT) {
                        order.addAll(named(events, EVENT_NAMES));
                        // What happened is usually written after what was known before it.
                        List<String> last = new ArrayList<>(events);
                        Collections.reverse(last);
                        order.addAll(last);
                    }
                    if (kind == Kind.TIME) order.addAll(named(numeric, TIME_NAMES));
                    if (kind == Kind.NUMBER || kind == Kind.TIME) order.addAll(amounts);
                    if (kind == Kind.ANY && slot.max == 1) order.addAll(pairs);
                    for (String name : matching(slot)) if (!order.contains(name)) order.add(name);
                    // An optional gap left empty means every variable.
                    int want = slot.min == 0 ? 0 : slot.max == 1 ? 1 : Math.max(slot.min, Math.min(slot.max, 3));
                    for (String name : order) {
                        if (out.get(i).size() == want) break;
                        if (used.add(name)) out.get(i).add(name);
                    }
                }
            }
            return out;
        }
    }

    // =====================================================================
    // Thumbnails
    // =====================================================================

    /** The picture of an entry: its own command run on the built-in sample, without titles. */
    public static GraphSpec example(Entry entry) {
        ExecutionContext context = new ExecutionContext(null, new SilentListener());
        context.setActiveDataFrameQuiet(sample());
        List<List<String>> chosen = new ArrayList<>();
        for (Slot s : entry.slots) chosen.add(s.example);
        CommandDispatcher.drawExample(entry.command(chosen), context);
        GraphSpec spec = context.getLastGraphSpec();
        if (spec == null) throw new IllegalStateException("no graph drawn for " + entry.id);
        return spec.setTitle("").setSubtitle("").setXTitle("").setYTitle("").setNote("").setShowLegend(false);
    }

    /** Ninety invented patients; the same ones every time. */
    static DataFrame sample() {
        int n = 90;
        Random rng = new Random(11);
        double[] y = new double[n];
        double[] x = new double[n];
        double[] z = new double[n];
        double[] age = new double[n];
        double[] time = new double[n];
        double[] trend = new double[n];
        List<String> group = new ArrayList<>();
        List<String> sex = new ArrayList<>();
        List<String> sick = new ArrayList<>();
        double level = 20;
        for (int i = 0; i < n; i++) {
            int g = i % 3;
            boolean female = rng.nextBoolean();
            age[i] = Math.rint(20 + 60 * rng.nextDouble());
            x[i] = 10 + 6 * g + 3 * rng.nextGaussian();
            y[i] = 12 + 0.9 * x[i] + (female ? 5 : 0) + 3 * rng.nextGaussian();
            z[i] = 40 - 0.8 * x[i] + 4 * rng.nextGaussian();
            time[i] = i + 1;
            level += 0.25 + 2 * rng.nextGaussian();
            trend[i] = level;
            group.add(String.valueOf((char) ('A' + g)));
            sex.add(female ? "F" : "M");
            double risk = (x[i] - 16) / 5 + (age[i] - 50) / 14 + 0.7 * rng.nextGaussian();
            sick.add(risk > 0 ? "yes" : "no");
        }
        DataFrame df = new DataFrame("sample");
        df.addColumn(new Series(new VariableMeta("y", ColumnType.NUMERIC), y));
        df.addColumn(new Series(new VariableMeta("x", ColumnType.NUMERIC), x));
        df.addColumn(new Series(new VariableMeta("z", ColumnType.NUMERIC), z));
        df.addColumn(new Series(new VariableMeta("age", ColumnType.NUMERIC), age));
        df.addColumn(new Series(new VariableMeta("time", ColumnType.NUMERIC), time));
        df.addColumn(new Series(new VariableMeta("trend", ColumnType.NUMERIC), trend));
        // Their own generator, so that the older pictures stay as they were.
        Random later = new Random(4);
        double[] event = new double[n];
        double[] waited = new double[n];
        double[] lab = z.clone();
        double[] visit = age.clone();
        for (int i = 0; i < n; i++) {
            double rate = Math.exp((age[i] - 50) / 25 + (sex.get(i).equals("F") ? -0.6 : 0.6)) / 20;
            double until = -Math.log(1 - later.nextDouble()) / rate;
            waited[i] = Math.ceil(Math.min(until, 8 + 22 * later.nextDouble()));
            event[i] = until <= waited[i] ? 1 : 0;
            if (later.nextDouble() < 0.3) lab[i] = Double.NaN;
            if (later.nextDouble() < (Double.isNaN(lab[i]) ? 0.6 : 0.1)) visit[i] = Double.NaN;
        }
        df.addColumn(new Series(new VariableMeta("event", ColumnType.NUMERIC), event));
        df.addColumn(new Series(new VariableMeta("waited", ColumnType.NUMERIC), waited));
        df.addColumn(new Series(new VariableMeta("lab", ColumnType.NUMERIC), lab));
        df.addColumn(new Series(new VariableMeta("visit", ColumnType.NUMERIC), visit));
        df.addColumn(new Series(new VariableMeta("group", ColumnType.STRING), group));
        df.addColumn(new Series(new VariableMeta("sex", ColumnType.STRING), sex));
        df.addColumn(new Series(new VariableMeta("sick", ColumnType.STRING), sick));
        return df;
    }

    private static final class SilentListener implements ExecutionContext.OutputListener {
        @Override
        public void onOutput(String text, boolean isError) {
        }

        @Override
        public void onGraphRequested(String type, String yVar, String xVar, double slope, double intercept) {
        }

        @Override
        public void onBrowseRequested() {
        }

        @Override
        public void onDatasetChanged(DataFrame df) {
        }

        @Override
        public void onClearConsole() {
        }

        @Override
        public void onProjectChanged(Project project) {
        }
    }
}
