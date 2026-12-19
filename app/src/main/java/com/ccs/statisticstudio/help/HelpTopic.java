package com.ccs.statisticstudio.help;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One help page as the interactive browser sees it: the reference text split into the
 * parts it renders separately — options as term/explanation pairs and examples as
 * runnable blocks — plus the category it is filed under.
 */
public final class HelpTopic {

    /** One option: {@code term} is empty when the page states it as a plain sentence. */
    public static final class Option {
        public final String term;
        public final String text;

        Option(String term, String text) {
            this.term = term;
            this.text = text;
        }
    }

    /**
     * A runnable example. Usually one line; a loop, a branch or a program definition
     * spans the lines up to its closing brace or {@code end}.
     */
    public static final class ExampleBlock {
        /** Index of the first line in {@link HelpTopic#getExampleLines()}. */
        public final int firstLine;
        /** Index one past the last line. */
        public final int endLine;
        public final String text;

        ExampleBlock(int firstLine, int endLine, String text) {
            this.firstLine = firstLine;
            this.endLine = endLine;
            this.text = text;
        }

        public boolean isMultiLine() {
            return endLine - firstLine > 1;
        }
    }

    private final String name;
    private final HelpCategory category;
    private final String title;
    private final String englishTitle;
    private final String syntax;
    private final String description;
    private final String englishDescription;
    private final List<Option> options;
    private final List<String> exampleLines;
    private final List<ExampleBlock> examples;

    HelpTopic(String name, HelpCategory category, String title, String englishTitle,
              String syntax, String description, String englishDescription,
              String[] options, String[] exampleLines) {
        this.name = name;
        this.category = category;
        this.title = title;
        this.englishTitle = englishTitle;
        this.syntax = syntax;
        this.description = description;
        this.englishDescription = englishDescription;
        this.options = Collections.unmodifiableList(parseOptions(options));
        List<String> lines = new ArrayList<>();
        Collections.addAll(lines, exampleLines);
        this.exampleLines = Collections.unmodifiableList(lines);
        this.examples = Collections.unmodifiableList(groupExamples(this.exampleLines));
    }

    public String getName() {
        return name;
    }

    public HelpCategory getCategory() {
        return category;
    }

    /** Title in the catalogue's language, falling back to English. */
    public String getTitle() {
        return title;
    }

    public String getEnglishTitle() {
        return englishTitle;
    }

    public String getSyntax() {
        return syntax;
    }

    /** Description in the catalogue's language, falling back to English. */
    public String getDescription() {
        return description;
    }

    public String getEnglishDescription() {
        return englishDescription;
    }

    public List<Option> getOptions() {
        return options;
    }

    public List<String> getExampleLines() {
        return exampleLines;
    }

    public List<ExampleBlock> getExamples() {
        return examples;
    }

    /** Splits {@code "term - explanation"} at the first spaced dash. */
    static List<Option> parseOptions(String[] raw) {
        List<Option> out = new ArrayList<>();
        if (raw == null) return out;
        for (String opt : raw) {
            int dash = opt.indexOf(" - ");
            if (dash > 0) {
                out.add(new Option(opt.substring(0, dash).trim(), opt.substring(dash + 3).trim()));
            } else {
                out.add(new Option("", opt.trim()));
            }
        }
        return out;
    }

    /**
     * Groups example lines into blocks. A line ending in an opening brace starts a block
     * that runs to its matching close; {@code program define} runs to {@code end}.
     */
    public static List<ExampleBlock> groupExamples(List<String> lines) {
        List<ExampleBlock> blocks = new ArrayList<>();
        int i = 0;
        while (i < lines.size()) {
            int start = i;
            String first = lines.get(i).trim();
            String lower = first.toLowerCase(Locale.US);
            if (lower.startsWith("program ") && !lower.startsWith("program list")
                    && !lower.startsWith("program drop") && !lower.startsWith("program dir")) {
                i++;
                while (i < lines.size() && !lines.get(i).trim().equalsIgnoreCase("end")) i++;
                if (i < lines.size()) i++;
            } else if (first.endsWith("{")) {
                int depth = 0;
                do {
                    depth += braceDelta(lines.get(i));
                    i++;
                } while (i < lines.size() && depth > 0);
                // "} else {" continues the same construct.
                while (i < lines.size() && lines.get(i).trim().startsWith("else")) {
                    depth = 0;
                    do {
                        depth += braceDelta(lines.get(i));
                        i++;
                    } while (i < lines.size() && depth > 0);
                }
            } else {
                i++;
            }
            StringBuilder text = new StringBuilder();
            for (int j = start; j < i; j++) {
                if (j > start) text.append('\n');
                text.append(lines.get(j));
            }
            blocks.add(new ExampleBlock(start, i, text.toString()));
        }
        return blocks;
    }

    private static int braceDelta(String line) {
        int d = 0;
        boolean inQuote = false;
        for (int k = 0; k < line.length(); k++) {
            char c = line.charAt(k);
            if (c == '"') inQuote = !inQuote;
            else if (!inQuote && c == '{') d++;
            else if (!inQuote && c == '}') d--;
        }
        return d;
    }
}
