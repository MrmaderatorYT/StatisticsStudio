package com.ccs.statisticstudio.help;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds what is tappable in the text a {@code help} command printed: example commands,
 * and the names of other help pages.
 *
 * <p>Works on the plain text so the console card can lay spans over exactly the
 * characters it shows. The rules follow the layout {@code help} prints:
 * <ul>
 *   <li>{@code "    . regress price mpg"} — an example; consecutive example lines that
 *       form a loop or program are one example;</li>
 *   <li>{@code "  regress y x  - Linear regression"} — a summary row; its first word links
 *       to that page;</li>
 *   <li>{@code "  Regression   : regress logit probit"} and {@code "See also: xtset xtreg"}
 *       — every page name after the colon links.</li>
 * </ul>
 */
public final class HelpLinker {

    public enum Kind { EXAMPLE, TOPIC }

    /** A tappable range of the text. */
    public static final class Link {
        public final int start;
        public final int end;
        public final Kind kind;
        /** The example's command text, or the page name. */
        public final String value;

        Link(int start, int end, Kind kind, String value) {
            this.start = start;
            this.end = end;
            this.kind = kind;
            this.value = value;
        }
    }

    private static final Pattern EXAMPLE_LINE = Pattern.compile("^ {4}\\. (.*)$");
    private static final Pattern SUMMARY_LINE = Pattern.compile("^ {2}([a-z][a-z0-9]*)\\b.*\\s- \\S");
    private static final Pattern NAME_LIST = Pattern.compile("^(?:See also| {2}[A-Za-z ,]+?)\\s*:((?:\\s+[a-z][a-z0-9]*)+)\\s*$");
    private static final Pattern WORD = Pattern.compile("[a-z][a-z0-9]*");

    private HelpLinker() {
    }

    /** True when a console card holds output of the {@code help} command. */
    public static boolean isHelpCommand(String command) {
        if (command == null) return false;
        String t = command.trim().toLowerCase(java.util.Locale.US);
        return t.equals("help") || t.equals("h") || t.startsWith("help ") || t.startsWith("h ");
    }

    /** Every link in {@code text}, in order. */
    public static List<Link> findLinks(String text) {
        List<Link> links = new ArrayList<>();
        if (text == null || text.isEmpty()) return links;

        String[] lines = text.split("\n", -1);
        int[] offsets = new int[lines.length];
        int pos = 0;
        for (int i = 0; i < lines.length; i++) {
            offsets[i] = pos;
            pos += lines[i].length() + 1;
        }

        int i = 0;
        while (i < lines.length) {
            Matcher ex = EXAMPLE_LINE.matcher(lines[i]);
            if (ex.matches()) {
                // Collect the run of example lines, then regroup it into runnable blocks.
                int runStart = i;
                List<String> commands = new ArrayList<>();
                while (i < lines.length) {
                    Matcher m = EXAMPLE_LINE.matcher(lines[i]);
                    if (!m.matches()) break;
                    commands.add(m.group(1));
                    i++;
                }
                for (HelpTopic.ExampleBlock block : HelpTopic.groupExamples(commands)) {
                    for (int k = block.firstLine; k < block.endLine; k++) {
                        int line = runStart + k;
                        int start = offsets[line] + 6;
                        int end = offsets[line] + lines[line].length();
                        if (end > start) {
                            links.add(new Link(start, end, Kind.EXAMPLE, block.text));
                        }
                    }
                }
                continue;
            }

            String line = lines[i];
            Matcher list = NAME_LIST.matcher(line);
            if (list.matches()) {
                int base = offsets[i] + list.start(1);
                Matcher w = WORD.matcher(list.group(1));
                while (w.find()) {
                    String name = HelpCatalog.resolveName(w.group());
                    if (name != null) {
                        links.add(new Link(base + w.start(), base + w.end(), Kind.TOPIC, name));
                    }
                }
                i++;
                continue;
            }

            Matcher summary = SUMMARY_LINE.matcher(line);
            if (summary.find()) {
                String name = HelpCatalog.resolveName(summary.group(1));
                if (name != null) {
                    links.add(new Link(offsets[i] + summary.start(1), offsets[i] + summary.end(1),
                            Kind.TOPIC, name));
                }
            }
            i++;
        }
        return links;
    }
}
