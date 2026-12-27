package com.ccs.statisticstudio.parser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CommandParser {

    /** One end of an in range: an observation number (negative counts from the end), f or l. */
    private static final String IN_BOUND = "(?:-?\\d+|[fl])";
    /** {@code in 5}, {@code in 1/20}, {@code in f/10}, {@code in -6/l}. */
    private static final Pattern IN_PATTERN = Pattern.compile(
            "\\bin\\s+(" + IN_BOUND + "(?:\\s*/\\s*" + IN_BOUND + ")?)(?![\\w./])",
            Pattern.CASE_INSENSITIVE);

    /**
     * The first {@code in} range of {@code s} that is a qualifier, or {@code null}. Text in
     * quotes and in the option list of a parenthesised group ({@code twoway (line y x,
     * title(Change in -5))}) is not a qualifier.
     */
    private static Matcher findInRange(String s) {
        Matcher m = IN_PATTERN.matcher(s);
        while (m.find()) {
            if (isQualifierPosition(s, m.start())) return m;
        }
        return null;
    }

    private static boolean isQualifierPosition(String s, int pos) {
        boolean quote = false;
        java.util.ArrayDeque<Boolean> groups = new java.util.ArrayDeque<>();
        boolean inOptions = false;
        for (int i = 0; i < pos && i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                quote = !quote;
            } else if (!quote) {
                if (c == '(') {
                    groups.push(inOptions);
                    inOptions = false;
                } else if (c == ')') {
                    inOptions = groups.isEmpty() ? false : groups.pop();
                } else if (c == ',' && !groups.isEmpty()) {
                    inOptions = true;
                }
            }
        }
        if (quote || inOptions) return false;
        for (boolean outer : groups) if (outer) return false;
        return true;
    }

    /**
     * Removes the {@code if} and {@code in} qualifiers from a command line, keeping its
     * options. For a command that is re-run on data already restricted to its sample.
     */
    public static String stripSampleQualifiers(String line) {
        int comma = findTopLevelComma(line);
        String main = comma >= 0 ? line.substring(0, comma) : line;
        String opts = comma >= 0 ? line.substring(comma) : "";
        Matcher in = findInRange(main);
        if (in != null) {
            main = main.substring(0, in.start()).replaceAll("\\s+$", "") + " "
                    + main.substring(in.end()).replaceAll("^\\s+", "");
        }
        Matcher ifm = Pattern.compile("\\bif\\b\\s+.*$", Pattern.CASE_INSENSITIVE).matcher(main);
        if (ifm.find()) main = main.substring(0, ifm.start());
        main = main.trim();
        return (main + opts).trim();
    }

    public static ParsedCommand parse(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("*") || trimmed.startsWith("//")) {
            return null;
        }

        // Remove leading period if copied from Stata log
        if (trimmed.startsWith(".")) {
            trimmed = trimmed.substring(1).trim();
        }

        String rawCommand = trimmed;
        trimmed = foldRandomParts(trimmed);

        // Extract options after top-level comma
        List<String> options = new ArrayList<>();
        int commaIdx = findTopLevelComma(trimmed);
        if (commaIdx >= 0) {
            String optString = trimmed.substring(commaIdx + 1).trim();
            trimmed = trimmed.substring(0, commaIdx).trim();
            options = parseOptionTokens(optString);
        }

        // Extract the in range first: Stata accepts it before or after the if condition,
        // and taking it out first keeps it from ending up inside the condition.
        String inRange = null;
        Matcher inMatcher = findInRange(trimmed);
        if (inMatcher != null) {
            inRange = inMatcher.group(1).replaceAll("\\s+", "");
            trimmed = (trimmed.substring(0, inMatcher.start()).trim() + " "
                    + trimmed.substring(inMatcher.end()).trim()).trim();
        }

        // Extract if condition
        String ifCondition = null;
        Pattern ifPattern = Pattern.compile("\\bif\\b\\s+(.*)", Pattern.CASE_INSENSITIVE);
        Matcher ifMatcher = ifPattern.matcher(trimmed);
        if (ifMatcher.find()) {
            ifCondition = ifMatcher.group(1).trim();
            trimmed = trimmed.substring(0, ifMatcher.start()).trim();
        }

        // Extract command name and remaining arguments
        String[] tokens = trimmed.split("\\s+", 2);
        String rawCmd = tokens[0].toLowerCase(Locale.ROOT);
        // "notes: text" attaches the colon to the command word. The prefix forms that
        // also use a colon (by:, quietly:, capture:) are intercepted before parsing, so
        // anything still carrying one here is a command name.
        if (rawCmd.endsWith(":") && rawCmd.length() > 1) {
            rawCmd = rawCmd.substring(0, rawCmd.length() - 1);
        }
        String canonicalCmd = canonicalizeCommand(rawCmd);

        String rest = (tokens.length > 1) ? tokens[1].trim() : "";

        String assignVar = null;
        String assignExp = null;

        if (canonicalCmd.equals("generate") || canonicalCmd.equals("replace")
                || canonicalCmd.equals("egen")) {
            int eqIdx = rest.indexOf('=');
            if (eqIdx >= 0) {
                String lhs = rest.substring(0, eqIdx).trim();
                assignExp = rest.substring(eqIdx + 1).trim();
                String[] lhsTokens = lhs.split("\\s+");
                assignVar = lhsTokens[lhsTokens.length - 1];
            }
        }

        List<String> varList = new ArrayList<>();
        if (assignVar == null && !rest.isEmpty()) {
            varList = parseTokensRespectingQuotes(rest);
        }

        return new ParsedCommand(rawCommand, canonicalCmd, varList, ifCondition, inRange, options, assignVar, assignExp);
    }

    private static int findTopLevelComma(String s) {
        int depth = 0;
        boolean inQuote = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\"') inQuote = !inQuote;
            else if (!inQuote) {
                if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == ',' && depth == 0) return i;
            }
        }
        return -1;
    }

    /** Pseudo-option that carries the {@code || group: varlist} parts of {@code mixed}. */
    public static final String RANDOM_PART = "__random";
    private static final Pattern RANDOM_START = Pattern.compile("\\|\\|\\s*([\\p{L}_][\\p{L}\\p{N}_*~]*)\\s*:");

    /**
     * Turns {@code mixed y x if c || g: z, cov(un) reml} into {@code mixed y x if c, reml
     * __random(g: z, cov(un))}, so that the rest of the parser sees an ordinary command. The
     * sign || inside a condition stays: only one followed by a name and a colon starts a part.
     */
    private static String foldRandomParts(String line) {
        if (!line.toLowerCase(Locale.ROOT).startsWith("mixed ")) return line;
        Matcher m = RANDOM_START.matcher(line);
        if (!m.find()) return line;
        String head = line.substring(0, m.start()).trim();
        StringBuilder parts = new StringBuilder();
        StringBuilder global = new StringBuilder();
        int from = m.end();
        String group = m.group(1);
        while (group != null) {
            boolean more = m.find();
            String body = line.substring(from, more ? m.start() : line.length());
            int comma = findTopLevelComma(body);
            StringBuilder own = new StringBuilder();
            if (comma >= 0) {
                for (String o : parseOptionTokens(body.substring(comma + 1))) {
                    boolean local = o.toLowerCase(Locale.ROOT).matches("cov[a-z]*\\(.*\\)|nocons[a-z]*");
                    (local ? own : global).append(' ').append(o);
                }
                body = body.substring(0, comma);
            }
            if (parts.length() > 0) parts.append(" || ");
            parts.append(group).append(": ").append(body.trim());
            if (own.length() > 0) parts.append(',').append(own);
            group = more ? m.group(1) : null;
            from = more ? m.end() : line.length();
        }
        return head + (findTopLevelComma(head) < 0 ? "," : "") + global + " " + RANDOM_PART + "(" + parts + ")";
    }

    private static List<String> parseOptionTokens(String s) {
        List<String> list = new ArrayList<>();
        int depth = 0;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;

            if (depth == 0 && (Character.isWhitespace(c) || c == ',')) {
                if (sb.length() > 0) {
                    list.add(sb.toString().trim());
                    sb.setLength(0);
                }
            } else {
                sb.append(c);
            }
        }
        if (sb.length() > 0) {
            list.add(sb.toString().trim());
        }
        return list;
    }

    public static String canonicalizeCommand(String cmd) {
        String c = cmd.toLowerCase(Locale.ROOT);
        if (c.equals("reg") || c.equals("regress") || c.equals("regre") || c.equals("regres")) {
            return "regress";
        }
        if (c.equals("sum") || c.equals("summ") || c.equals("summar") || c.equals("summarize") || c.equals("su")) {
            return "summarize";
        }
        if (c.equals("corr") || c.equals("corre") || c.equals("correlate") || c.equals("cor")) {
            return "correlate";
        }
        if (c.equals("tab") || c.equals("tabu") || c.equals("tabul") || c.equals("tabulate") || c.equals("ta")) {
            return "tabulate";
        }
        if (c.equals("des") || c.equals("desc") || c.equals("describe") || c.equals("d")) {
            return "describe";
        }
        if (c.equals("l") || c.equals("li") || c.equals("list")) {
            return "list";
        }
        if (c.equals("g") || c.equals("gen") || c.equals("generate")) {
            return "generate";
        }
        if (c.equals("rep") || c.equals("replace")) {
            return "replace";
        }
        if (c.equals("drop")) {
            return "drop";
        }
        if (c.equals("keep")) {
            return "keep";
        }
        if (c.equals("sort")) {
            return "sort";
        }
        if (c.equals("clear")) {
            return "clear";
        }
        if (c.equals("sysuse")) {
            return "sysuse";
        }
        if (c.equals("use")) {
            return "use";
        }
        if (c.equals("import")) {
            return "import";
        }
        if (c.equals("export")) {
            return "export";
        }
        if (c.equals("scatter") || c.equals("scat")) {
            return "scatter";
        }
        if (c.equals("histogram") || c.equals("hist")) {
            return "histogram";
        }
        if (c.equals("line")) {
            return "line";
        }
        if (c.equals("box")) {
            return "box";
        }
        if (c.equals("ttest") || c.equals("tt")) {
            return "ttest";
        }
        if (c.equals("predict")) {
            return "predict";
        }
        if (c.equals("test")) {
            return "test";
        }
        if (c.equals("encode")) {
            return "encode";
        }
        if (c.equals("label") || c.equals("la")) {
            return "label";
        }
        if (c.equals("browse") || c.equals("br") || c.equals("edit")) {
            return "browse";
        }
        if (c.equals("do") || c.equals("run")) {
            return "do";
        }
        if (c.equals("help") || c.equals("h")) {
            return "help";
        }
        if (c.equals("cls") || c.equals("reset")) {
            return "cls";
        }
        if (c.equals("save") || c.equals("sa")) {
            return "save";
        }
        if (c.equals("pwd")) {
            return "pwd";
        }
        if (c.equals("cd")) {
            return "cd";
        }
        if (c.equals("dir") || c.equals("ls")) {
            return "dir";
        }
        if (c.equals("project") || c.equals("proj")) {
            return "project";
        }
        if (c.equals("mkdir")) {
            return "mkdir";
        }
        if (c.equals("theme") || c.equals("themes") || c.equals("scheme") || c.equals("schemes")) {
            return "theme";
        }
        if (c.equals("welcome") || c.equals("home") || c.equals("start")) {
            return "welcome";
        }
        // ---- Panel data ----
        if (c.equals("xtset")) {
            return "xtset";
        }
        if (c.equals("tsset")) {
            // Not folded into xtset: tsset names a time variable and no panel, and
            // treating its single argument as a panel identifier would declare every
            // observation its own group.
            return "tsset";
        }
        if (c.equals("xtreg") || c.equals("xtregress")) {
            return "xtreg";
        }
        if (c.equals("xtdes") || c.equals("xtdescribe")) {
            return "xtdescribe";
        }
        if (c.equals("hausman")) {
            return "hausman";
        }

        // ---- Binary choice models ----
        if (c.equals("logit") || c.equals("logistic")) {
            return "logit";
        }
        if (c.equals("probit")) {
            return "probit";
        }
        if (c.equals("margins") || c.equals("mfx")) {
            return "margins";
        }

        // ---- Dataset transformation ----
        if (c.equals("merge")) {
            return "merge";
        }
        if (c.equals("append")) {
            return "append";
        }
        if (c.equals("reshape")) {
            return "reshape";
        }
        if (c.equals("collapse")) {
            return "collapse";
        }

        // ---- Stored estimates and publication tables ----
        if (c.equals("est") || c.equals("ests") || c.equals("estimates")) {
            return "estimates";
        }
        if (c.equals("esttab") || c.equals("estout")) {
            return "esttab";
        }
        if (c.equals("outreg2") || c.equals("outreg")) {
            return "outreg2";
        }

        // ---- Multi-layer graphics ----
        if (c.equals("twoway") || c.equals("tw")) {
            return "twoway";
        }
        if (c.equals("lfit")) {
            return "lfit";
        }
        if (c.equals("qfit")) {
            return "qfit";
        }
        if (c.equals("lfitci")) {
            return "lfitci";
        }
        if (c.equals("qfitci")) {
            return "qfitci";
        }
        if (c.equals("graph") || c.equals("gr")) {
            return "graph";
        }

        // ---- Macro language and stored results ----
        if (c.equals("di") || c.equals("dis") || c.equals("disp") || c.equals("display")) {
            return "display";
        }
        if (c.equals("return")) {
            return "return";
        }
        if (c.equals("ereturn")) {
            return "ereturn";
        }
        // ---- Postestimation ----
        if (c.equals("estat") || c.equals("est_at")) {
            return "estat";
        }
        if (c.equals("lincom")) {
            return "lincom";
        }
        if (c.equals("nlcom")) {
            return "nlcom";
        }

        // ---- Extended generation and data management ----
        if (c.equals("egen")) {
            return "egen";
        }
        if (c.equals("ren") || c.equals("rena") || c.equals("renam") || c.equals("rename")) {
            return "rename";
        }
        if (c.equals("order")) {
            return "order";
        }
        if (c.equals("count") || c.equals("cou") || c.equals("coun")) {
            return "count";
        }
        if (c.equals("recode")) {
            return "recode";
        }
        if (c.equals("destring")) {
            return "destring";
        }
        if (c.equals("tostring")) {
            return "tostring";
        }
        if (c.equals("duplicates") || c.equals("dups")) {
            return "duplicates";
        }
        if (c.equals("gsort")) {
            return "gsort";
        }
        if (c.equals("format") || c.equals("fo") || c.equals("form") || c.equals("forma")) {
            return "format";
        }
        if (c.equals("codebook") || c.equals("cb")) {
            return "codebook";
        }
        if (c.equals("inspect")) {
            return "inspect";
        }
        if (c.equals("notes") || c.equals("note")) {
            return "notes";
        }
        if (c.length() >= 4 && "confirm".startsWith(c)) {
            return "confirm";
        }
        if (c.equals("assert")) {
            return "assert";
        }
        if (c.equals("preserve")) {
            return "preserve";
        }
        if (c.equals("restore")) {
            return "restore";
        }

        // ---- Session infrastructure ----
        if (c.equals("log")) {
            return "log";
        }
        if (c.equals("cmdlog")) {
            return "cmdlog";
        }
        if (c.equals("program") || c.equals("prog")) {
            return "program";
        }
        if (c.equals("matrix") || c.equals("mat")) {
            return "matrix";
        }
        if (c.equals("tempfile")) {
            return "tempfile";
        }
        if (c.equals("tempvar")) {
            return "tempvar";
        }
        if (c.equals("set")) {
            return "set";
        }

        // ---- Additional estimators ----
        if (c.equals("anova") || c.equals("an") || c.equals("ano")) {
            return "anova";
        }
        if (c.equals("oneway")) {
            return "oneway";
        }
        if (c.equals("poisson") || c.equals("pois")) {
            return "poisson";
        }
        if (c.equals("nbreg")) {
            return "nbreg";
        }
        if (c.equals("mlogit") || c.equals("mlog")) {
            return "mlogit";
        }
        if (c.equals("ologit")) {
            return "ologit";
        }
        if (c.equals("oprobit")) {
            return "oprobit";
        }
        if (c.equals("tobit")) {
            return "tobit";
        }
        if (c.equals("ivregress") || c.equals("ivreg") || c.equals("ivreg2")) {
            return "ivregress";
        }
        if (c.equals("areg")) {
            return "areg";
        }

        if (c.equals("local")) {
            return "local";
        }
        if (c.equals("global")) {
            return "global";
        }
        if (c.equals("macro")) {
            return "macro";
        }

        return c;
    }

    public static List<String> parseTokensRespectingQuotes(String s) {
        List<String> tokens = new ArrayList<>();
        boolean inQuotes = false;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\"') {
                inQuotes = !inQuotes;
            } else if ((Character.isWhitespace(c) || c == ',') && !inQuotes) {
                if (sb.length() > 0) {
                    tokens.add(sb.toString().trim());
                    sb.setLength(0);
                }
            } else {
                sb.append(c);
            }
        }
        if (sb.length() > 0) {
            tokens.add(sb.toString().trim());
        }
        return tokens;
    }
}
