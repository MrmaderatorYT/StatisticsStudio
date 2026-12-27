package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.MacroManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Executes Stata do-file text: the control-flow constructs, the command prefixes and the
 * macro definitions that {@link CommandDispatcher} deliberately leaves alone.
 *
 * <p>{@code CommandDispatcher} runs exactly one command. Everything that spans more than
 * one command — a loop body, a conditional branch, a {@code quietly} block — is this
 * class's job, which keeps the dispatcher a flat switch over command names.
 *
 * <p>Supported constructs:
 * <ul>
 *   <li>{@code local name value} / {@code local name = exp} and the {@code global} pair;</li>
 *   <li>{@code foreach v of varlist ...}, {@code of local ...}, {@code of numlist ...},
 *       {@code in ...};</li>
 *   <li>{@code forvalues i = 1/10} and {@code forvalues i = 1(2)10};</li>
 *   <li>{@code while condition { ... }};</li>
 *   <li>{@code if condition { ... } else { ... }};</li>
 *   <li>{@code if condition command} and {@code else command} on one line;</li>
 *   <li>the {@code quietly}, {@code noisily} and {@code capture} prefixes, before a command or
 *       a block in braces;</li>
 *   <li>{@code ///} line continuation and {@code /* ... *}{@code /} comment blocks.</li>
 * </ul>
 */
public final class ScriptRunner {

    /** Guard against a {@code while} condition that never becomes false. */
    private static final int MAX_LOOP_ITERATIONS = 100000;

    /** Raised by a construct that cannot be run: it ends the script, or the capture around it. */
    private static class ScriptAbort extends RuntimeException {
        ScriptAbort(String message) {
            super(message);
        }
    }

    private ScriptRunner() {
    }

    /** Runs a whole do-file. */
    public static void run(String script, ExecutionContext context) {
        if (script == null) return;
        List<String> lines = preprocess(script.split("\n", -1));
        context.getMacros().pushScope();
        try {
            execute(lines, 0, lines.size(), context);
        } catch (ScriptAbort abort) {
            context.error(abort.getMessage());
        } finally {
            context.getMacros().popScope();
        }
    }

    /**
     * Runs one interactive line, which may still open a block if the user typed a whole
     * loop on a single line.
     */
    public static void runLine(String line, ExecutionContext context) {
        if (line == null || line.trim().isEmpty()) return;
        List<String> lines = preprocess(new String[]{line});
        try {
            execute(lines, 0, lines.size(), context);
        } catch (ScriptAbort abort) {
            context.error(abort.getMessage());
        }
    }

    // =====================================================================
    // Pre-processing
    // =====================================================================

    /**
     * Strips comments and joins {@code ///} continuations, and splits a line that both
     * opens and closes a brace so the block executor sees a uniform, one-statement-per-line
     * stream.
     */
    static List<String> preprocess(String[] rawLines) {
        List<String> joined = new ArrayList<>();
        StringBuilder pending = new StringBuilder();
        boolean inBlockComment = false;

        for (String raw : rawLines) {
            String line = (raw != null) ? raw : "";

            // /* ... */ comment blocks, possibly spanning lines.
            if (inBlockComment) {
                int close = line.indexOf("*/");
                if (close < 0) continue;
                line = line.substring(close + 2);
                inBlockComment = false;
            }
            while (true) {
                int open = indexOfOutsideQuotes(line, "/*");
                if (open < 0) break;
                int close = line.indexOf("*/", open + 2);
                if (close < 0) {
                    line = line.substring(0, open);
                    inBlockComment = true;
                    break;
                }
                line = line.substring(0, open) + " " + line.substring(close + 2);
            }

            String trimmed = line.trim();

            // Whole-line comments.
            if (trimmed.startsWith("*") && pending.length() == 0) continue;
            int slashSlash = indexOfOutsideQuotes(trimmed, "//");
            boolean continued = false;
            if (slashSlash >= 0) {
                if (trimmed.startsWith("///", slashSlash)) {
                    continued = true;
                }
                trimmed = trimmed.substring(0, slashSlash).trim();
            }

            if (continued) {
                pending.append(trimmed).append(' ');
                continue;
            }

            pending.append(trimmed);
            String complete = pending.toString().trim();
            pending.setLength(0);
            if (complete.isEmpty()) continue;

            splitBraces(complete, joined);
        }

        String tail = pending.toString().trim();
        if (!tail.isEmpty()) splitBraces(tail, joined);
        return joined;
    }

    /**
     * Normalises braces onto their own lines, so {@code foreach v of varlist a b { sum `v' }}
     * becomes three statements and the block executor needs only one code path.
     */
    private static void splitBraces(String line, List<String> out) {
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') inQuotes = !inQuotes;

            if (!inQuotes && (c == '{' || c == '}')) {
                String before = current.toString().trim();
                if (!before.isEmpty()) {
                    out.add(c == '{' ? before + " {" : before);
                }
                if (c == '{') {
                    if (before.isEmpty()) out.add("{");
                } else {
                    out.add("}");
                }
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        String rest = current.toString().trim();
        if (!rest.isEmpty()) out.add(rest);
    }

    private static int indexOfOutsideQuotes(String s, String needle) {
        boolean inQuotes = false;
        for (int i = 0; i + needle.length() <= s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
                continue;
            }
            if (!inQuotes && s.startsWith(needle, i)) return i;
        }
        return -1;
    }

    // =====================================================================
    // Block execution
    // =====================================================================

    /** Executes {@code lines[from, to)}. */
    private static void execute(List<String> lines, int from, int to, ExecutionContext context) {
        int i = from;
        while (i < to && !context.hasCaptureFailed()) {
            i = executeStatement(lines, i, to, context);
        }
    }

    /** Executes the statement starting at {@code index}; returns the index of the next one. */
    private static int executeStatement(List<String> lines, int index, int to, ExecutionContext context) {
        context.getInterrupt().check();

        String raw = lines.get(index).trim();
        // A line copied from a log keeps its prompt.
        if (raw.startsWith(". ")) raw = raw.substring(2).trim();
        if (raw.isEmpty() || raw.equals("}")) {
            return index + 1;
        }
        // What is left of "quietly {" and the like once the prefix is off.
        if (raw.equals("{")) {
            int bodyEnd = findMatchingBrace(lines, index + 1, to);
            execute(lines, index + 1, bodyEnd, context);
            return bodyEnd + 1;
        }

        // Macro references are expanded now, so a loop body sees the current iteration's value.
        String line = context.getMacros().expand(raw);
        String lower = line.toLowerCase(Locale.US);

        // ---- Prefixes ----
        String prefixStripped = stripPrefix(lower, line, "quietly", "qui", "quie", "quiet");
        if (prefixStripped != null) {
            context.pushQuiet();
            try {
                return runPrefixedBody(lines, index, to, context, prefixStripped);
            } finally {
                context.popQuiet();
            }
        }

        String captured = stripPrefix(lower, line, "capture", "cap", "capt");
        if (captured != null) {
            // The command itself stays visible, as in a log; noisily echoes it on its own.
            if (!captured.equals("{") && noisilyBody(captured) == null) context.log(". " + line);
            context.pushCapture();
            try {
                return runPrefixedBody(lines, index, to, context, captured);
            } catch (Interrupt.Cancelled cancelled) {
                // capture is for failures the script should survive. A user pressing stop
                // is not one of them, or the script would carry on regardless.
                throw cancelled;
            } catch (RuntimeException e) {
                context.error(e.getMessage() != null ? e.getMessage() : e.toString());
                return skipBlock(lines, index, to);
            } finally {
                context.popCapture();
            }
        }

        String noisy = noisilyBody(line);
        if (noisy != null) {
            ExecutionContext.Noisy before = context.pushNoisy();
            try {
                return runPrefixedBody(lines, index, to, context, noisy);
            } finally {
                context.popNoisy(before);
            }
        }

        // ---- Macro definitions ----
        if (lower.equals("local") || lower.startsWith("local ")) {
            handleLocal(line, context);
            return index + 1;
        }
        if (lower.equals("global") || lower.startsWith("global ")) {
            handleGlobal(line, context);
            return index + 1;
        }
        if (lower.startsWith("macro ")) {
            handleMacroCommand(line, context);
            return index + 1;
        }

        // ---- Program definition ----
        if (lower.equals("program") || lower.startsWith("program ")) {
            String spec = line.substring("program".length()).trim();
            String specLower = spec.toLowerCase(Locale.US);
            // "program list" and "program drop" are ordinary commands; only the define
            // form opens a body that has to be collected up to "end".
            if (specLower.startsWith("define ")) spec = spec.substring(7).trim();
            boolean isDefine = !specLower.startsWith("list") && !specLower.startsWith("dir")
                    && !specLower.startsWith("drop") && !spec.isEmpty();
            if (isDefine) {
                return collectProgram(lines, index, to, spec, context);
            }
        }

        // ---- Control flow ----
        if (lower.startsWith("foreach ")) {
            return runForeach(lines, index, to, line, context);
        }
        if (lower.startsWith("forvalues ") || lower.startsWith("forval ") || lower.startsWith("forv ")) {
            return runForvalues(lines, index, to, line, context);
        }
        if (lower.startsWith("while ")) {
            // Deliberately passes the raw text, not the expanded one: the condition has to
            // be re-expanded on every pass or the macro it tests would be frozen at its
            // first value and the loop would never end.
            return runWhile(lines, index, to, raw, context);
        }
        if (lower.startsWith("if ")) {
            return runIf(lines, index, to, line, context);
        }

        // An else with no if before it, a while with no condition: the dispatcher would only
        // send it back here.
        if (CommandDispatcher.isScriptConstruct(line)) {
            throw new ScriptAbort("\"" + line + "\" is incomplete or out of place\nr(198);");
        }

        // ---- Ordinary command ----
        CommandDispatcher.execute(line, context);
        return index + 1;
    }

    /**
     * Runs the body a prefix applies to: either the rest of the same line, or — when the
     * prefix stands in front of a block-opening construct — the whole block.
     */
    private static int runPrefixedBody(List<String> lines, int index, int to,
                                       ExecutionContext context, String body) {
        List<String> rewritten = new ArrayList<>(lines);
        rewritten.set(index, body);
        return executeStatement(rewritten, index, to, context);
    }

    private static String noisilyBody(String line) {
        return stripPrefix(line.toLowerCase(Locale.US), line, "noisily", "noi");
    }

    /** Returns the command after a prefix keyword, or {@code null} when no prefix is present. */
    private static String stripPrefix(String lower, String original, String... keywords) {
        for (String kw : keywords) {
            if (lower.equals(kw)) return "";
            if (lower.startsWith(kw + " ")) {
                String rest = original.substring(kw.length()).trim();
                // "quietly: summarize" is also valid Stata.
                if (rest.startsWith(":")) rest = rest.substring(1).trim();
                return rest;
            }
            if (lower.startsWith(kw + ":")) {
                return original.substring(kw.length() + 1).trim();
            }
        }
        return null;
    }

    /**
     * Collects a {@code program define} body up to its {@code end} and stores it.
     *
     * @return the index just past the {@code end} line
     */
    private static int collectProgram(List<String> lines, int index, int to, String spec,
                                      ExecutionContext context) {
        String name = spec.split("[\\s,]+")[0].trim();
        List<String> body = new ArrayList<>();
        int i = index + 1;
        boolean closed = false;
        while (i < to) {
            String candidate = lines.get(i).trim();
            if (candidate.equalsIgnoreCase("end")) {
                closed = true;
                i++;
                break;
            }
            body.add(candidate);
            i++;
        }
        if (!closed) {
            context.error("program " + name + " has no \"end\"\nr(197);");
            return i;
        }
        SessionCommands.defineProgram(name, body, context);
        return i;
    }

    /** Runs a stored program body. Used by {@link SessionCommands#runProgram}. */
    public static void runBlock(List<String> body, ExecutionContext context) {
        List<String> normalised = new ArrayList<>();
        for (String line : body) splitBraces(line, normalised);
        execute(normalised, 0, normalised.size(), context);
    }

    /** Skips past the statement at {@code index}, including its block if it opens one. */
    private static int skipBlock(List<String> lines, int index, int to) {
        if (!lines.get(index).trim().endsWith("{")) {
            return index + 1;
        }
        int bodyStart = index + 1;
        int bodyEnd = findMatchingBrace(lines, bodyStart, to);
        return bodyEnd + 1;
    }

    /**
     * Finds the {@code }} closing the block that starts at {@code bodyStart}.
     *
     * @return the index of the closing brace, or {@code to} when the block is unterminated
     */
    private static int findMatchingBrace(List<String> lines, int bodyStart, int to) {
        int depth = 1;
        for (int i = bodyStart; i < to; i++) {
            String s = lines.get(i).trim();
            if (s.endsWith("{")) depth++;
            else if (s.equals("}")) {
                depth--;
                if (depth == 0) return i;
            }
        }
        return to;
    }

    // =====================================================================
    // Macro definition
    // =====================================================================

    private static void handleLocal(String line, ExecutionContext context) {
        String rest = line.substring("local".length()).trim();
        if (rest.isEmpty()) return;

        String[] head = rest.split("\\s+", 2);
        String name = head[0];
        String value = (head.length > 1) ? head[1].trim() : "";

        // "local name = exp" evaluates; "local name text" stores the text verbatim.
        if (name.contains("=")) {
            int eq = name.indexOf('=');
            value = (name.substring(eq + 1) + " " + value).trim();
            name = name.substring(0, eq).trim();
            context.getMacros().setLocal(name, evaluateMacroValue(value, context));
            return;
        }
        if (value.startsWith("=")) {
            context.getMacros().setLocal(name, evaluateMacroValue(value.substring(1).trim(), context));
            return;
        }
        context.getMacros().setLocal(name, unquote(value));
    }

    private static void handleGlobal(String line, ExecutionContext context) {
        String rest = line.substring("global".length()).trim();
        if (rest.isEmpty()) return;

        String[] head = rest.split("\\s+", 2);
        String name = head[0];
        String value = (head.length > 1) ? head[1].trim() : "";

        if (name.contains("=")) {
            int eq = name.indexOf('=');
            value = (name.substring(eq + 1) + " " + value).trim();
            name = name.substring(0, eq).trim();
            context.getMacros().setGlobal(name, evaluateMacroValue(value, context));
            return;
        }
        if (value.startsWith("=")) {
            context.getMacros().setGlobal(name, evaluateMacroValue(value.substring(1).trim(), context));
            return;
        }
        context.getMacros().setGlobal(name, unquote(value));
    }

    /** {@code macro drop name} and {@code macro list}. */
    private static void handleMacroCommand(String line, ExecutionContext context) {
        String rest = line.substring("macro".length()).trim();
        String[] tokens = rest.split("\\s+");
        if (tokens.length == 0) return;

        String sub = tokens[0].toLowerCase(Locale.US);
        MacroManager macros = context.getMacros();

        if (sub.equals("drop")) {
            for (int i = 1; i < tokens.length; i++) {
                String n = tokens[i];
                if (n.startsWith("_")) {
                    macros.clearLocal(n.substring(1));
                } else {
                    macros.clearGlobal(n);
                    macros.clearLocal(n);
                }
            }
            return;
        }

        if (sub.equals("list") || sub.equals("dir")) {
            StringBuilder sb = new StringBuilder("\n");
            for (java.util.Map.Entry<String, String> e : macros.getVisibleLocals().entrySet()) {
                sb.append(String.format(Locale.US, "%-20s: \"%s\"%n", "_" + e.getKey(), e.getValue()));
            }
            for (java.util.Map.Entry<String, String> e : macros.getGlobals().entrySet()) {
                sb.append(String.format(Locale.US, "%-20s: \"%s\"%n", e.getKey(), e.getValue()));
            }
            context.log(sb.toString());
        }
    }

    private static String evaluateMacroValue(String exp, ExecutionContext context) {
        String e = exp.trim();
        if (e.startsWith("\"") && e.endsWith("\"") && e.length() >= 2) {
            return e.substring(1, e.length() - 1);
        }
        double v = ExpressionEvaluator.evaluateScalar(e, context.getActiveDataFrame(), context.getReturns());
        return MacroManager.formatMacroNumber(v);
    }

    private static String unquote(String s) {
        String t = s.trim();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    // =====================================================================
    // Loops and conditionals
    // =====================================================================

    private static int runForeach(List<String> lines, int index, int to, String line, ExecutionContext context) {
        if (!line.trim().endsWith("{")) {
            throw new ScriptAbort("foreach requires an opening brace at the end of the line\nr(198);");
        }
        String header = line.trim();
        header = header.substring(0, header.length() - 1).trim();

        // foreach <name> of <listtype> <list>   |   foreach <name> in <list>
        String rest = header.substring("foreach".length()).trim();
        String[] head = rest.split("\\s+", 2);
        if (head.length < 2) {
            throw new ScriptAbort("syntax: foreach lname { in | of listtype } list\nr(198);");
        }
        String loopVar = head[0];
        String tail = head[1].trim();

        List<String> items;
        String tailLower = tail.toLowerCase(Locale.US);
        if (tailLower.startsWith("in ")) {
            items = splitList(tail.substring(3).trim());
        } else if (tailLower.startsWith("of ")) {
            String afterOf = tail.substring(3).trim();
            String[] parts = afterOf.split("\\s+", 2);
            String listType = parts[0].toLowerCase(Locale.US);
            String listBody = (parts.length > 1) ? parts[1].trim() : "";
            items = resolveList(listType, listBody, context);
        } else {
            throw new ScriptAbort("syntax: foreach lname { in | of listtype } list\nr(198);");
        }

        int bodyStart = index + 1;
        int bodyEnd = findMatchingBrace(lines, bodyStart, to);

        // Only the loop's own macro is temporary: a counter kept in the body has to survive.
        String before = context.getMacros().getOwnLocal(loopVar);
        try {
            for (String item : items) {
                if (context.hasCaptureFailed()) break;
                context.getMacros().setLocal(loopVar, item);
                execute(lines, bodyStart, bodyEnd, context);
            }
        } finally {
            context.getMacros().restoreLocal(loopVar, before);
        }
        return bodyEnd + 1;
    }

    /** Expands the list a {@code foreach ... of} header refers to. */
    private static List<String> resolveList(String listType, String body, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        switch (listType) {
            case "varlist":
            case "newlist": {
                List<String> out = new ArrayList<>();
                for (String token : splitList(body)) {
                    if (token.contains("*") || token.contains("?")) {
                        out.addAll(matchVariables(df, token));
                    } else {
                        out.add(token);
                    }
                }
                return out;
            }
            case "local":
                return splitList(context.getMacros().getLocal(body.trim()));
            case "global":
                return splitList(context.getMacros().getGlobal(body.trim()));
            case "numlist":
                return expandNumlist(body);
            default:
                return splitList(body);
        }
    }

    /** Expands a wildcard variable pattern such as {@code inc*} against the dataset. */
    private static List<String> matchVariables(DataFrame df, String pattern) {
        List<String> out = new ArrayList<>();
        String regex = pattern.replace(".", "\\.").replace("*", ".*").replace("?", ".");
        for (String col : df.getColumnNames()) {
            if (col.matches("(?i)" + regex)) out.add(col);
        }
        return out;
    }

    /** Expands {@code 1 3 5} and {@code 1/5} into individual values. */
    private static List<String> expandNumlist(String body) {
        List<String> out = new ArrayList<>();
        for (String token : splitList(body)) {
            if (token.contains("/")) {
                String[] bounds = token.split("/");
                try {
                    int lo = (int) Double.parseDouble(bounds[0].trim());
                    int hi = (int) Double.parseDouble(bounds[1].trim());
                    for (int v = lo; v <= hi; v++) {
                        out.add(String.valueOf(v));
                    }
                    continue;
                } catch (RuntimeException ignored) {
                    // Not a numeric range after all; fall through and keep it verbatim.
                }
            }
            out.add(token);
        }
        return out;
    }

    private static List<String> splitList(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        String body = s.trim();
        if (body.startsWith("\"") && body.endsWith("\"") && body.length() >= 2) {
            body = body.substring(1, body.length() - 1);
        }
        for (String token : body.split("\\s+")) {
            String t = token.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static int runForvalues(List<String> lines, int index, int to, String line, ExecutionContext context) {
        if (!line.trim().endsWith("{")) {
            throw new ScriptAbort("forvalues requires an opening brace at the end of the line\nr(198);");
        }
        String header = line.trim();
        header = header.substring(0, header.length() - 1).trim();

        int space = header.indexOf(' ');
        String rest = header.substring(space + 1).trim();
        int eq = rest.indexOf('=');
        if (eq < 0) {
            throw new ScriptAbort("syntax: forvalues lname = range { ... }\nr(198);");
        }
        String loopVar = rest.substring(0, eq).trim();
        String range = rest.substring(eq + 1).trim();

        double start;
        double step;
        double end;

        // Accepted forms: 1/10, 1(2)10, 1 2 to 10 is not supported.
        java.util.regex.Matcher stepMatcher = java.util.regex.Pattern
                .compile("^([-+0-9.eE]+)\\s*\\(\\s*([-+0-9.eE]+)\\s*\\)\\s*([-+0-9.eE]+)$")
                .matcher(range);
        if (stepMatcher.matches()) {
            start = Double.parseDouble(stepMatcher.group(1));
            step = Double.parseDouble(stepMatcher.group(2));
            end = Double.parseDouble(stepMatcher.group(3));
        } else if (range.contains("/")) {
            String[] bounds = range.split("/");
            start = Double.parseDouble(bounds[0].trim());
            end = Double.parseDouble(bounds[1].trim());
            step = 1;
        } else {
            throw new ScriptAbort("invalid forvalues range \"" + range + "\"\nr(198);");
        }

        if (step == 0) {
            throw new ScriptAbort("forvalues step must not be zero\nr(198);");
        }

        int bodyStart = index + 1;
        int bodyEnd = findMatchingBrace(lines, bodyStart, to);

        int iterations = 0;
        String before = context.getMacros().getOwnLocal(loopVar);
        try {
            for (double v = start; (step > 0) ? (v <= end + 1e-9) : (v >= end - 1e-9); v += step) {
                if (context.hasCaptureFailed()) break;
                if (++iterations > MAX_LOOP_ITERATIONS) {
                    throw new ScriptAbort("forvalues exceeded " + MAX_LOOP_ITERATIONS + " iterations; loop aborted\nr(198);");
                }
                context.getMacros().setLocal(loopVar, MacroManager.formatMacroNumber(v));
                execute(lines, bodyStart, bodyEnd, context);
            }
        } finally {
            context.getMacros().restoreLocal(loopVar, before);
        }
        return bodyEnd + 1;
    }

    /**
     * @param rawLine the source line before macro expansion, so the condition can be
     *                re-expanded on every pass
     */
    private static int runWhile(List<String> lines, int index, int to, String rawLine, ExecutionContext context) {
        if (!rawLine.trim().endsWith("{")) {
            throw new ScriptAbort("while requires an opening brace at the end of the line\nr(198);");
        }
        String header = rawLine.trim();
        String condition = header.substring("while".length(), header.length() - 1).trim();

        int bodyStart = index + 1;
        int bodyEnd = findMatchingBrace(lines, bodyStart, to);

        int iterations = 0;
        while (true) {
            // The condition is re-expanded every pass so a macro updated in the body is seen.
            String expanded = context.getMacros().expand(condition);
            double v = ExpressionEvaluator.evaluateScalar(expanded, context.getActiveDataFrame(), context.getReturns());
            if (Double.isNaN(v) || v == 0.0) break;

            if (++iterations > MAX_LOOP_ITERATIONS) {
                throw new ScriptAbort("while exceeded " + MAX_LOOP_ITERATIONS + " iterations; loop aborted\nr(198);");
            }
            execute(lines, bodyStart, bodyEnd, context);
            if (context.hasCaptureFailed()) break;
        }
        return bodyEnd + 1;
    }

    /**
     * Runs {@code if} with the {@code else} branches after it. Each branch is either a block
     * in braces or one command on the same line.
     */
    private static int runIf(List<String> lines, int index, int to, String line, ExecutionContext context) {
        int at = index;
        String rest = line.trim().substring("if".length()).trim();
        boolean conditional = true;
        boolean taken = false;

        while (true) {
            boolean block = rest.endsWith("{");
            String body = block ? rest.substring(0, rest.length() - 1).trim() : rest;
            int split = !conditional ? 0 : block ? body.length() : CommandSupport.expressionEnd(body, 0);
            String condition = body.substring(0, split).trim();
            String command = body.substring(split).trim();
            if ((conditional && condition.isEmpty()) || block == !command.isEmpty()) {
                throw new ScriptAbort("syntax: if exp command, or if exp { ... }\nr(198);");
            }
            int next = block ? findMatchingBrace(lines, at + 1, to) + 1 : at + 1;

            if (!taken && (!conditional || isTrue(condition, context))) {
                taken = true;
                if (block) execute(lines, at + 1, next - 1, context);
                else runPrefixedBody(lines, at, at + 1, context, command);
            }
            // An "else" or "else if" may follow the closing brace or the command.
            if (!conditional || next >= to || !ELSE.matcher(lines.get(next)).find()) return next;
            at = next;
            rest = ELSE.matcher(lines.get(at)).replaceFirst("").trim();
            conditional = IF.matcher(rest).find();
            if (conditional) rest = IF.matcher(rest).replaceFirst("").trim();
        }
    }

    private static final Pattern ELSE = Pattern.compile("^\\s*else(?=\\s|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IF = Pattern.compile("^if(?=\\s)", Pattern.CASE_INSENSITIVE);

    private static boolean isTrue(String condition, ExecutionContext context) {
        double v = ExpressionEvaluator.evaluateScalar(context.getMacros().expand(condition),
                context.getActiveDataFrame(), context.getReturns());
        return !Double.isNaN(v) && v != 0.0;
    }
}
