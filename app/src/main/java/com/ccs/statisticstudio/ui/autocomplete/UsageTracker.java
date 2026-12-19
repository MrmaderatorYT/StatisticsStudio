package com.ccs.statisticstudio.ui.autocomplete;

import java.util.HashMap;
import java.util.Map;

/**
 * Remembers which completions were chosen and when, so that among equally good matches
 * the ones in use come first. Serialises to a plain string for SharedPreferences.
 */
public final class UsageTracker {

    private static final int MAX_ENTRIES = 300;

    private static final class Entry {
        int count;
        long stamp;
    }

    private final Map<String, Entry> entries = new HashMap<>();
    private long clock;

    /** Notes one more use of {@code key} ({@code cmd:regress}, {@code var:price}). */
    public synchronized void record(String key) {
        if (key == null || key.isEmpty()) return;
        Entry e = entries.get(key);
        if (e == null) {
            e = new Entry();
            entries.put(key, e);
        }
        e.count++;
        e.stamp = ++clock;
        if (entries.size() > MAX_ENTRIES) evictOldest();
    }

    /**
     * A score that grows with how often and how recently {@code key} was used; zero for
     * keys never used.
     */
    public synchronized double score(String key) {
        Entry e = entries.get(key);
        if (e == null) return 0;
        double recency = 1.0 / (1 + (clock - e.stamp));
        return Math.log(1 + e.count) + 2 * recency;
    }

    private void evictOldest() {
        String oldest = null;
        long min = Long.MAX_VALUE;
        for (Map.Entry<String, Entry> me : entries.entrySet()) {
            if (me.getValue().stamp < min) {
                min = me.getValue().stamp;
                oldest = me.getKey();
            }
        }
        if (oldest != null) entries.remove(oldest);
    }

    public synchronized String serialize() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Entry> me : entries.entrySet()) {
            if (me.getKey().indexOf('\n') >= 0 || me.getKey().indexOf('\t') >= 0) continue;
            sb.append(me.getKey()).append('\t').append(me.getValue().count).append('\t')
                    .append(me.getValue().stamp).append('\n');
        }
        return sb.toString();
    }

    public static UsageTracker deserialize(String text) {
        UsageTracker t = new UsageTracker();
        if (text == null) return t;
        for (String line : text.split("\n")) {
            String[] parts = line.split("\t");
            if (parts.length != 3) continue;
            try {
                Entry e = new Entry();
                e.count = Integer.parseInt(parts[1]);
                e.stamp = Long.parseLong(parts[2]);
                t.entries.put(parts[0], e);
                t.clock = Math.max(t.clock, e.stamp);
            } catch (NumberFormatException ignored) {
                // A damaged line costs one remembered completion, nothing more.
            }
        }
        return t;
    }
}
