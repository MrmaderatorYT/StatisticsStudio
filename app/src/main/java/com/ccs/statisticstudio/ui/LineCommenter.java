package com.ccs.statisticstudio.ui;

/** Pure text logic for toggling Stata line comments ("* ") over a selection. */
public final class LineCommenter {

    private LineCommenter() {
    }

    /** Replace [start, end) of the original text with {@code replacement}. */
    public static final class Edit {
        public final int start;
        public final int end;
        public final String replacement;

        Edit(int start, int end, String replacement) {
            this.start = start;
            this.end = end;
            this.replacement = replacement;
        }
    }

    public static Edit toggle(String text, int selStart, int selEnd) {
        int start = text.lastIndexOf('\n', Math.max(0, selStart - 1)) + 1;
        if (selStart == 0) start = 0;
        int scanFrom = (selEnd > selStart && selEnd > 0 && text.charAt(selEnd - 1) == '\n')
                ? selEnd - 1 : selEnd;
        int end = text.indexOf('\n', scanFrom);
        if (end < 0) end = text.length();
        String[] lines = text.substring(start, end).split("\n", -1);

        boolean allCommented = true;
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            if (!t.startsWith("*") && !t.startsWith("//")) {
                allCommented = false;
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i > 0) sb.append('\n');
            if (allCommented) {
                int lead = 0;
                while (lead < line.length() && Character.isWhitespace(line.charAt(lead))) lead++;
                String rest = line.substring(lead);
                if (rest.startsWith("* ")) rest = rest.substring(2);
                else if (rest.startsWith("*")) rest = rest.substring(1);
                else if (rest.startsWith("// ")) rest = rest.substring(3);
                else if (rest.startsWith("//")) rest = rest.substring(2);
                sb.append(line, 0, lead).append(rest);
            } else if (line.trim().isEmpty()) {
                sb.append(line);
            } else {
                sb.append("* ").append(line);
            }
        }
        return new Edit(start, end, sb.toString());
    }
}
