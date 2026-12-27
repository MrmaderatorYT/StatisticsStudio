package com.ccs.statisticstudio.graph;

import com.ccs.statisticstudio.commands.AdvancedHelpUk;

import java.util.Locale;

/**
 * The words the app itself writes inside a graph, in the language of the interface or in the
 * one chosen with {@code set graphlang}. Variable names, value labels and anything typed in
 * {@code title()} are never touched.
 */
public final class GraphText {

    /** Which language graphs are labelled in. */
    public enum Language {
        INTERFACE("auto"), ENGLISH("en"), UKRAINIAN("uk");

        public final String token;

        Language(String token) {
            this.token = token;
        }

        /** {@code en}, {@code uk} or {@code auto}; null for anything else. */
        public static Language parse(String s) {
            for (Language l : values()) if (l.token.equalsIgnoreCase(s == null ? "" : s.trim())) return l;
            return null;
        }
    }

    private static volatile Language language = Language.INTERFACE;

    private GraphText() {
    }

    public static void setLanguage(Language chosen) {
        language = chosen == null ? Language.INTERFACE : chosen;
    }

    public static Language getLanguage() {
        return language;
    }

    static boolean ukrainian() {
        return language == Language.UKRAINIAN || language == Language.INTERFACE && AdvancedHelpUk.ukrainianActive();
    }

    /** The phrase in the language of the graph; the English text itself when there is no translation. */
    public static String of(String english) {
        if (english == null || !ukrainian()) return english;
        String uk = GraphTextUk.PHRASES.get(english);
        return uk == null ? english : uk;
    }

    /** {@link #of} for a pattern with places for names and numbers. */
    public static String format(String pattern, Object... args) {
        return String.format(Locale.US, of(pattern), args);
    }
}
