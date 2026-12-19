package com.ccs.statisticstudio.ui.autocomplete;

import java.util.ArrayList;
import java.util.List;

/**
 * Matches what has been typed against a candidate the way an IDE's completion does: an
 * exact or prefix match first, then the initials of the parts of a name
 * ({@code lf} for {@code log_freq}, {@code xr} for {@code xtreg}), then any in-order
 * subsequence that starts on the same letter ({@code lfci} for {@code lfitci}).
 */
public final class FuzzyMatcher {

    public static final int EXACT = 4;
    public static final int PREFIX = 3;
    public static final int WORD_START = 2;
    public static final int FUZZY = 1;

    /** The quality of a match and the candidate characters it used, for highlighting. */
    public static final class Match {
        public final int quality;
        public final int[] indices;

        Match(int quality, int[] indices) {
            this.quality = quality;
            this.indices = indices;
        }
    }

    private FuzzyMatcher() {
    }

    /** Matches {@code pattern} against {@code candidate}, ignoring case; null when it does not match. */
    public static Match match(String pattern, String candidate) {
        if (candidate == null) return null;
        if (pattern == null || pattern.isEmpty()) return new Match(PREFIX, new int[0]);
        String p = pattern.toLowerCase(java.util.Locale.ROOT);
        String c = candidate.toLowerCase(java.util.Locale.ROOT);
        if (c.equals(p)) return new Match(EXACT, range(0, p.length()));
        if (c.startsWith(p)) return new Match(PREFIX, range(0, p.length()));
        if (p.charAt(0) != c.charAt(0)) return null;

        int[] word = matchWordStarts(p, candidate);
        if (word != null) return new Match(WORD_START, word);

        int[] idx = new int[p.length()];
        int j = 0;
        for (int i = 0; i < c.length() && j < p.length(); i++) {
            if (c.charAt(i) == p.charAt(j)) idx[j++] = i;
        }
        return j == p.length() ? new Match(FUZZY, idx) : null;
    }

    /**
     * Each typed character either continues the current part of the name or starts the
     * next part (after {@code _}, a digit run or a lower-to-upper change).
     */
    private static int[] matchWordStarts(String p, String candidate) {
        List<Integer> starts = new ArrayList<>();
        for (int i = 0; i < candidate.length(); i++) {
            if (i == 0) {
                starts.add(i);
                continue;
            }
            char prev = candidate.charAt(i - 1);
            char ch = candidate.charAt(i);
            if (prev == '_' || prev == '.' || (Character.isLowerCase(prev) && Character.isUpperCase(ch))
                    || (!Character.isDigit(prev) && Character.isDigit(ch))) {
                starts.add(i);
            }
        }
        if (starts.size() < 2) return null;
        String c = candidate.toLowerCase(java.util.Locale.ROOT);
        int[] idx = new int[p.length()];
        return matchFrom(p, 0, c, starts, 0, 0, idx) ? idx : null;
    }

    private static boolean matchFrom(String p, int pi, String c, List<Integer> starts,
                                     int startIdx, int ci, int[] idx) {
        if (pi == p.length()) return true;
        // Continue inside the current part.
        if (ci < c.length() && pi > 0 && c.charAt(ci) == p.charAt(pi) && !starts.contains(ci)) {
            idx[pi] = ci;
            if (matchFrom(p, pi + 1, c, starts, startIdx, ci + 1, idx)) return true;
        }
        // Or jump to the start of a later part.
        for (int s = startIdx; s < starts.size(); s++) {
            int pos = starts.get(s);
            if (pos < ci && pi > 0) continue;
            if (c.charAt(pos) == p.charAt(pi)) {
                idx[pi] = pos;
                if (matchFrom(p, pi + 1, c, starts, s + 1, pos + 1, idx)) return true;
            }
            if (pi == 0) break;
        }
        return false;
    }

    private static int[] range(int from, int to) {
        int[] r = new int[to - from];
        for (int i = 0; i < r.length; i++) r[i] = from + i;
        return r;
    }
}
