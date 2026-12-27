package com.ccs.statisticstudio.parser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Stata macro symbol table plus the textual pre-processor that expands macro
 * references before a command is parsed.
 *
 * <p>Two namespaces exist, exactly as in Stata:
 * <ul>
 *   <li><b>local</b> macros live in the innermost scope only ({@code local x "a b"},
 *       referenced as <code>`x'</code>). Do-files and program bodies each push a scope.
 *       A loop does not: what its body defines is still there when the loop ends, and
 *       only the loop's own macro goes away.</li>
 *   <li><b>global</b> macros live for the whole session ({@code global path "/sdcard"},
 *       referenced as {@code $path} or <code>${path}</code>).</li>
 * </ul>
 *
 * <p>The expander also understands <code>`=exp'</code>, which evaluates a numeric
 * expression and substitutes the result, and <code>`:list ...'</code> style extended
 * functions are deliberately left unsupported (they report themselves as empty).
 */
public class MacroManager {

    /** Evaluates a numeric expression for <code>`=exp'</code> substitution. */
    public interface ExpressionResolver {
        double evaluate(String expression);
    }

    private final Deque<Map<String, String>> localScopes = new ArrayDeque<>();
    private final Map<String, String> globals = new LinkedHashMap<>();
    private ExpressionResolver expressionResolver;

    public MacroManager() {
        localScopes.push(new LinkedHashMap<>());
    }

    public void setExpressionResolver(ExpressionResolver resolver) {
        this.expressionResolver = resolver;
    }

    // ---- Scope management ----

    /** Enters a new local scope (do-file, program body). */
    public void pushScope() {
        localScopes.push(new LinkedHashMap<>());
    }

    /** Leaves the innermost local scope, discarding its locals. The root scope is never popped. */
    public void popScope() {
        if (localScopes.size() > 1) {
            localScopes.pop();
        }
    }

    public int scopeDepth() {
        return localScopes.size();
    }

    // ---- Local macros ----

    public void setLocal(String name, String value) {
        if (name == null || name.trim().isEmpty()) return;
        localScopes.peek().put(name.trim(), value == null ? "" : value);
    }

    /** Removes a local from the innermost scope. */
    public void clearLocal(String name) {
        if (name == null) return;
        localScopes.peek().remove(name.trim());
    }

    /** The value {@code name} has in the innermost scope itself, or null. */
    public String getOwnLocal(String name) {
        return name == null ? null : localScopes.peek().get(name.trim());
    }

    /** Puts back what {@link #getOwnLocal} returned, removing the local when that was null. */
    public void restoreLocal(String name, String value) {
        if (value == null) clearLocal(name);
        else setLocal(name, value);
    }

    /** Returns the local's contents, or {@code ""} — Stata treats undefined macros as empty. */
    public String getLocal(String name) {
        if (name == null) return "";
        String key = name.trim();
        for (Map<String, String> scope : localScopes) {
            String v = scope.get(key);
            if (v != null) return v;
        }
        return "";
    }

    public boolean hasLocal(String name) {
        if (name == null) return false;
        String key = name.trim();
        for (Map<String, String> scope : localScopes) {
            if (scope.containsKey(key)) return true;
        }
        return false;
    }

    // ---- Global macros ----

    public void setGlobal(String name, String value) {
        if (name == null || name.trim().isEmpty()) return;
        globals.put(name.trim(), value == null ? "" : value);
    }

    public void clearGlobal(String name) {
        if (name != null) globals.remove(name.trim());
    }

    public String getGlobal(String name) {
        if (name == null) return "";
        String v = globals.get(name.trim());
        return (v != null) ? v : "";
    }

    public boolean hasGlobal(String name) {
        return name != null && globals.containsKey(name.trim());
    }

    public Map<String, String> getGlobals() {
        return new LinkedHashMap<>(globals);
    }

    /** All locals visible from the current scope, innermost definition winning. */
    public Map<String, String> getVisibleLocals() {
        Map<String, String> out = new LinkedHashMap<>();
        List<Map<String, String>> reversed = new ArrayList<>(localScopes);
        for (int i = reversed.size() - 1; i >= 0; i--) {
            out.putAll(reversed.get(i));
        }
        return out;
    }

    public void clearAll() {
        localScopes.clear();
        localScopes.push(new LinkedHashMap<>());
        globals.clear();
    }

    // ---- Expansion ----

    /**
     * Expands every macro reference in {@code line}.
     *
     * <p>Expansion is repeated until the text stops changing (bounded, so that a
     * self-referential macro cannot hang the interpreter), which is what allows
     * <code>`var`i''</code>-style nested references to resolve.
     */
    public String expand(String line) {
        if (line == null || line.isEmpty()) return line;
        String current = line;
        for (int pass = 0; pass < 16; pass++) {
            String next = expandOnce(current);
            if (next.equals(current)) return next;
            current = next;
        }
        return current;
    }

    private String expandOnce(String line) {
        StringBuilder out = new StringBuilder(line.length() + 16);
        int i = 0;
        int n = line.length();
        while (i < n) {
            char c = line.charAt(i);
            if (c == '`') {
                int close = findMacroClose(line, i);
                if (close < 0) {
                    out.append(c);
                    i++;
                    continue;
                }
                String inner = line.substring(i + 1, close);
                out.append(resolveLocalReference(inner));
                i = close + 1;
            } else if (c == '$' && i + 1 < n) {
                char next = line.charAt(i + 1);
                if (next == '{') {
                    int close = line.indexOf('}', i + 2);
                    if (close < 0) {
                        out.append(c);
                        i++;
                        continue;
                    }
                    out.append(getGlobal(line.substring(i + 2, close)));
                    i = close + 1;
                } else if (Character.isLetter(next) || next == '_') {
                    int j = i + 1;
                    while (j < n && (Character.isLetterOrDigit(line.charAt(j)) || line.charAt(j) == '_')) {
                        j++;
                    }
                    out.append(getGlobal(line.substring(i + 1, j)));
                    i = j;
                } else {
                    out.append(c);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** Finds the {@code '} that closes the backtick at {@code openIdx}, honouring nesting. */
    private static int findMacroClose(String line, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '`') {
                depth++;
            } else if (c == '\'') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private String resolveLocalReference(String inner) {
        String body = inner.trim();
        if (body.startsWith("=")) {
            String exp = body.substring(1).trim();
            if (expressionResolver == null || exp.isEmpty()) return "";
            double v = expressionResolver.evaluate(exp);
            return formatMacroNumber(v);
        }
        if (body.startsWith(":")) {
            // Extended macro functions are not implemented; Stata-like empty result.
            return "";
        }
        // A nested reference such as `var`i'' arrives here still containing the inner
        // backtick, because the outer one was consumed first. Expanding the body before
        // the lookup is what turns `var`i'' into the contents of `var2'.
        String name = body.indexOf('`') >= 0 ? expandOnce(body) : body;
        return getLocal(name);
    }

    /** Formats a number the way Stata substitutes it into text: no trailing ".0". */
    public static String formatMacroNumber(double v) {
        if (Double.isNaN(v)) return ".";
        if (Double.isInfinite(v)) return v > 0 ? "." : ".";
        if (Math.abs(v - Math.rint(v)) < 1e-10 && Math.abs(v) < 1e15) {
            return String.valueOf((long) Math.rint(v));
        }
        String s = String.format(Locale.US, "%.10g", v).trim();
        if (s.contains(".") && !s.contains("e") && !s.contains("E")) {
            s = s.replaceAll("0+$", "");
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
