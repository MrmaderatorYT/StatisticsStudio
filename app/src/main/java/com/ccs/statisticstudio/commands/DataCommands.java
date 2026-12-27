package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.data.DtaReader;
import com.ccs.statisticstudio.data.DtaWriter;
import com.ccs.statisticstudio.model.ColumnType;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;
import com.ccs.statisticstudio.model.VariableMeta;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.parser.StatFormat;
import com.ccs.statisticstudio.ui.DataOutputFormatter;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Data-management commands: the ones that reshape, rename, retype or describe the
 * dataset in place rather than estimating anything from it.
 *
 * <p>These are the commands that dominate a real do-file. They are grouped here so that
 * {@link CommandDispatcher} keeps delegating rather than growing, and so that they share
 * one implementation of the sample restriction and variable-list expansion via
 * {@link CommandSupport}.
 */
public final class DataCommands {

    private DataCommands() {
    }

    /**
     * Runs {@code cmd} if it names one of the commands implemented here.
     *
     * @return {@code true} when the command was recognised and handled
     */
    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        switch (cmd.getCommandName()) {
            case "import": handleImport(cmd, context); return true;
            case "export": handleExport(cmd, context); return true;
            case "rename": handleRename(cmd, context); return true;
            case "order": handleOrder(cmd, context); return true;
            case "count": handleCount(cmd, context); return true;
            case "recode": handleRecode(cmd, context); return true;
            case "destring": handleDestring(cmd, context); return true;
            case "tostring": handleTostring(cmd, context); return true;
            case "duplicates": handleDuplicates(cmd, context); return true;
            case "gsort": handleGsort(cmd, context); return true;
            case "format": handleFormat(cmd, context); return true;
            case "codebook": handleCodebook(cmd, context); return true;
            case "inspect": handleInspect(cmd, context); return true;
            case "notes": handleNotes(cmd, context); return true;
            case "assert": handleAssert(cmd, context); return true;
            case "preserve": handlePreserve(cmd, context); return true;
            case "restore": handleRestore(cmd, context); return true;
            default: return false;
        }
    }

    // =====================================================================
    // import / export
    // =====================================================================

    /**
     * {@code import delimited "file.csv" [, delimiter(";") varnames(1|nonames) clear]}
     * and {@code import excel}, which for our purposes reads the same delimited text.
     */
    private static void handleImport(ParsedCommand cmd, ExecutionContext context) throws Exception {
        List<String> args = new ArrayList<>(cmd.getVarList());
        if (args.isEmpty()) {
            context.error("syntax error: import delimited \"filename\" [, clear]\nr(100);");
            return;
        }

        String sub = args.get(0).toLowerCase(Locale.US);
        if (sub.equals("delimited") || sub.equals("delim") || sub.equals("excel") || sub.equals("dbase")) {
            args.remove(0);
        }
        if (args.isEmpty()) {
            context.error("no filename specified\nr(100);");
            return;
        }

        // `import delimited using file.csv' is equally valid Stata.
        if (args.get(0).equalsIgnoreCase("using")) args.remove(0);
        if (args.isEmpty()) {
            context.error("no filename specified\nr(100);");
            return;
        }

        File file = resolveFile(args.get(0), context, ".csv");
        if (!file.exists()) {
            context.error("file " + file.getAbsolutePath() + " not found\nr(601);");
            return;
        }

        char delimiter = ',';
        String delimOpt = cmd.getOptionValue("delimiter");
        if (delimOpt != null) {
            String d = unquote(delimOpt.trim());
            if (d.equalsIgnoreCase("tab") || d.equals("\\t")) delimiter = '\t';
            else if (d.equalsIgnoreCase("whitespace") || d.equalsIgnoreCase("space")) delimiter = ' ';
            else if (d.equalsIgnoreCase("semicolon")) delimiter = ';';
            else if (d.length() == 1) delimiter = d.charAt(0);
            else {
                context.error("delimiter(" + delimOpt + ") is not a single character\nr(198);");
                return;
            }
        } else if (file.getName().toLowerCase(Locale.US).endsWith(".tsv")) {
            delimiter = '\t';
        }

        boolean hasHeader = true;
        String varnames = cmd.getOptionValue("varnames");
        if (cmd.hasOption("nonames") || (varnames != null && varnames.equalsIgnoreCase("nonames"))) {
            hasHeader = false;
        }

        DataFrame current = context.getActiveDataFrame();
        if (current != null && current.getColumnCount() > 0 && !cmd.hasOption("clear")) {
            context.error("no; dataset in memory has changed since last saved\nr(4);");
            return;
        }

        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);

        try (FileInputStream in = new FileInputStream(file)) {
            DataFrame df = CsvManager.loadFromStream(in, name, delimiter, hasHeader);
            df.getProperties().setFilename(file.getAbsolutePath());
            context.loadDataFrame(df);
            context.log(String.format(Locale.US, "(%d var%s, %d obs)",
                    df.getColumnCount(), df.getColumnCount() == 1 ? "" : "s", df.getRowCount()));
        }
    }

    /** {@code export delimited "file.csv" [, delimiter(";") nolabel novarnames replace]}. */
    private static void handleExport(ParsedCommand cmd, ExecutionContext context) throws Exception {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getColumnCount() == 0) {
            context.error("no variables defined\nr(111);");
            return;
        }

        List<String> args = new ArrayList<>(cmd.getVarList());
        if (!args.isEmpty()) {
            String sub = args.get(0).toLowerCase(Locale.US);
            if (sub.equals("delimited") || sub.equals("delim") || sub.equals("excel")) args.remove(0);
        }
        if (!args.isEmpty() && args.get(0).equalsIgnoreCase("using")) args.remove(0);
        if (args.isEmpty()) {
            context.error("syntax error: export delimited \"filename\" [, replace]\nr(100);");
            return;
        }

        File file = resolveFile(args.get(0), context, ".csv");
        if (file.exists() && !cmd.hasOption("replace")) {
            context.error("file " + file.getAbsolutePath() + " already exists\nr(602);");
            return;
        }

        char delimiter = ',';
        String delimOpt = cmd.getOptionValue("delimiter");
        if (delimOpt != null) {
            String d = unquote(delimOpt.trim());
            if (d.equalsIgnoreCase("tab") || d.equals("\\t")) delimiter = '\t';
            else if (d.length() == 1) delimiter = d.charAt(0);
        }

        boolean useLabels = !cmd.hasOption("nolabel");
        boolean header = !cmd.hasOption("novarnames");
        CsvManager.exportToFile(df, file, delimiter, useLabels, header);
        context.log("file " + file.getAbsolutePath() + " saved");
    }

    /** Resolves a possibly-quoted, possibly-relative filename against the working directory. */
    private static File resolveFile(String token, ExecutionContext context, String defaultExt) {
        String name = unquote(token.trim());
        if (defaultExt != null && !name.contains(".")) name = name + defaultExt;
        File f = new File(name);
        return f.isAbsolute() ? f : new File(context.getWorkingDir(), name);
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    // =====================================================================
    // rename / order / format / notes
    // =====================================================================

    /** {@code rename old new} and the list form {@code rename (a b) (x y)}. */
    private static void handleRename(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        String raw = stripCommandWord(cmd.getRawCommand());

        // The grouped form renames several variables at once.
        if (raw.contains("(")) {
            List<String> oldNames = extractGroup(raw, 0);
            List<String> newNames = extractGroup(raw, 1);
            if (oldNames.isEmpty() || oldNames.size() != newNames.size()) {
                context.error("rename: the two variable lists must be the same length\nr(198);");
                return;
            }
            List<String> expanded = CommandSupport.expandVarList(oldNames, df);
            if (expanded.size() != newNames.size()) {
                context.error("rename: the two variable lists must be the same length\nr(198);");
                return;
            }
            for (int i = 0; i < expanded.size(); i++) {
                df.renameColumn(expanded.get(i), newNames.get(i));
            }
            context.setActiveDataFrame(df);
            return;
        }

        List<String> vars = cmd.getVarList();
        if (vars.size() != 2) {
            context.error("syntax error: rename oldname newname\nr(100);");
            return;
        }
        df.renameColumn(vars.get(0), vars.get(1));
        context.setActiveDataFrame(df);
    }

    /** Returns the {@code index}-th parenthesised group of a command line. */
    private static List<String> extractGroup(String raw, int index) {
        int seen = -1;
        int depth = 0;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '(') {
                depth++;
                if (depth == 1) {
                    seen++;
                    sb.setLength(0);
                }
                continue;
            }
            if (c == ')') {
                depth--;
                if (depth == 0 && seen == index) break;
                continue;
            }
            if (depth == 1 && seen == index) sb.append(c);
        }
        List<String> out = new ArrayList<>();
        for (String t : sb.toString().trim().split("[\\s,]+")) {
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** {@code order varlist [, first | last | after(var) before(var)]}. */
    private static void handleOrder(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        if (vars.isEmpty()) {
            context.error("syntax error: order varlist\nr(100);");
            return;
        }
        CommandSupport.requireVars(df, vars);

        String after = cmd.getOptionValue("after");
        String before = cmd.getOptionValue("before");
        if (after != null) {
            df.moveColumnsAfter(vars, after);
        } else if (before != null) {
            // "before X" is "after the variable preceding X"; when X is first, that is the front.
            List<String> all = df.getColumnNames();
            int idx = -1;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).equalsIgnoreCase(before)) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                context.error("variable " + before + " not found\nr(111);");
                return;
            }
            if (idx == 0) df.moveColumnsFirst(vars);
            else df.moveColumnsAfter(vars, all.get(idx - 1));
        } else if (cmd.hasOption("last")) {
            df.moveColumnsLast(vars);
        } else {
            df.moveColumnsFirst(vars);
        }
        context.setActiveDataFrame(df);
    }

    /** {@code format varlist %fmt} — the format may lead or trail the variable list. */
    private static void handleFormat(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> tokens = new ArrayList<>(cmd.getVarList());
        String fmt = null;
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).startsWith("%")) {
                fmt = tokens.remove(i);
                break;
            }
        }
        if (fmt == null || tokens.isEmpty()) {
            context.error("syntax error: format varlist %fmt\nr(100);");
            return;
        }
        if (!StatFormat.isValid(fmt)) {
            context.error(fmt + " is not a valid format\nr(120);");
            return;
        }

        List<String> vars = CommandSupport.expandVarList(tokens, df);
        CommandSupport.requireVars(df, vars);
        boolean stringFmt = StatFormat.isStringFormat(fmt);
        for (String v : vars) {
            Series s = df.getColumn(v);
            if (s.isNumeric() == stringFmt) {
                context.error("may not use a " + (stringFmt ? "string" : "numeric")
                        + " format for " + v + "\nr(120);");
                return;
            }
            s.getMeta().setFormat(fmt);
        }
        context.setActiveDataFrame(df);
    }

    /** {@code notes}, {@code notes: text} and {@code notes drop _all}. */
    private static void handleNotes(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null) {
            context.error("no dataset loaded\nr(111);");
            return;
        }
        String raw = stripCommandWord(cmd.getRawCommand()).trim();

        if (raw.isEmpty()) {
            String notes = df.getProperties().getNotes();
            if (notes == null || notes.isEmpty()) {
                context.log("(no notes)");
            } else {
                StringBuilder sb = new StringBuilder("_dta:\n");
                String[] lines = notes.split("\n");
                for (int i = 0; i < lines.length; i++) {
                    sb.append(String.format(Locale.US, "  %d. %s%n", i + 1, lines[i]));
                }
                context.log(sb.toString().trim());
            }
            return;
        }

        if (raw.toLowerCase(Locale.US).startsWith("drop")) {
            df.getProperties().setNotes("");
            context.log("(notes dropped)");
            return;
        }

        String text = raw.startsWith(":") ? raw.substring(1).trim() : raw;
        String existing = df.getProperties().getNotes();
        df.getProperties().setNotes((existing == null || existing.isEmpty()) ? text : existing + "\n" + text);
    }

    // =====================================================================
    // count / assert
    // =====================================================================

    /** {@code count [if] [in]} — the qualifiers are already applied to the frame we see. */
    private static void handleCount(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        int n = (df != null) ? df.getRowCount() : 0;
        context.getReturns().clearR();
        context.getReturns().setR("N", n);
        context.log("  " + n);
    }

    /** {@code assert exp} — fails the script when the condition is not true everywhere. */
    private static void handleAssert(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        String exp = cmd.getAssignmentExp() != null
                ? cmd.getAssignmentExp()
                : stripCommandWord(cmd.getRawCommand());
        // The raw text still carries the if/in qualifiers, which the evaluator would read
        // as part of the assertion and fail on every observation.
        exp = stripQualifiers(exp);
        // The dispatcher has already narrowed the frame to the `if' sample, so what is
        // left to check is the assertion itself against every remaining observation.
        int violations = 0;
        for (int i = 0; i < df.getRowCount(); i++) {
            double v = ExpressionEvaluator.evaluateForRow(exp, df, i, context.getReturns(),
                    context.getObsContext());
            if (Double.isNaN(v) || v == 0.0) violations++;
        }
        if (violations > 0) {
            context.error(violations + " contradiction" + (violations == 1 ? "" : "s")
                    + " in " + df.getRowCount() + " observations\nassertion is false\nr(9);");
            throw new IllegalStateException("assertion is false\nr(9);");
        }
    }

    /**
     * {@code exp} up to its first {@code if} or {@code in} qualifier — a whole word outside
     * quotes and parentheses — so {@code make != "Fiat in red"} keeps its string intact.
     */
    static String stripQualifiers(String exp) {
        boolean inQuote = false;
        int depth = 0;
        for (int i = 0; i < exp.length(); i++) {
            char c = exp.charAt(i);
            if (c == '"') {
                inQuote = !inQuote;
            } else if (!inQuote) {
                if (c == '(') depth++;
                else if (c == ')') depth = Math.max(0, depth - 1);
                else if (depth == 0 && i > 0 && Character.isWhitespace(exp.charAt(i - 1))
                        && isQualifierAt(exp, i)) {
                    return exp.substring(0, i).trim();
                }
            }
        }
        return exp.trim();
    }

    private static boolean isQualifierAt(String s, int i) {
        for (String q : new String[]{"if", "in"}) {
            int end = i + q.length();
            if (s.regionMatches(true, i, q, 0, q.length())
                    && end < s.length() && Character.isWhitespace(s.charAt(end))) {
                return true;
            }
        }
        return false;
    }

    // =====================================================================
    // recode / destring / tostring
    // =====================================================================

    /**
     * {@code recode var (rule) (rule) ...}, where a rule is {@code 1=0}, {@code 2/5=1},
     * {@code missing=0}, {@code nonmissing=1} or {@code else=.}.
     */
    private static void handleRecode(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        String raw = stripCommandWord(cmd.getRawCommand());
        int firstParen = raw.indexOf('(');
        if (firstParen < 0) {
            context.error("syntax error: recode varlist (rule) [(rule) ...]\nr(100);");
            return;
        }

        List<String> tokens = new ArrayList<>();
        for (String t : raw.substring(0, firstParen).trim().split("[\\s,]+")) {
            if (!t.isEmpty()) tokens.add(t);
        }
        List<String> vars = CommandSupport.expandVarList(tokens, df);
        if (vars.isEmpty()) {
            context.error("syntax error: recode varlist (rule)\nr(100);");
            return;
        }

        List<Rule> rules = parseRecodeRules(raw.substring(firstParen));
        if (rules.isEmpty()) {
            context.error("no recode rules specified\nr(198);");
            return;
        }

        String genPrefix = cmd.getOptionValue("generate");
        boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
        int changed = 0;

        for (String v : vars) {
            Series src = CommandSupport.requireNumeric(df, v);
            int n = df.getRowCount();
            double[] out = new double[n];
            for (int i = 0; i < n; i++) {
                double value = src.getDouble(i);
                out[i] = value;
                if (!mask[i]) continue;
                for (Rule rule : rules) {
                    if (rule.matches(value)) {
                        if (Double.isNaN(out[i]) != Double.isNaN(rule.target)
                                || Math.abs(out[i] - rule.target) > 1e-12) {
                            changed++;
                        }
                        out[i] = rule.target;
                        break;
                    }
                }
            }
            if (genPrefix != null) {
                String newName = (vars.size() == 1) ? genPrefix : genPrefix + v;
                if (df.hasColumn(newName)) {
                    context.error("variable " + newName + " already defined\nr(110);");
                    return;
                }
                df.addColumn(new Series(new VariableMeta(newName, src.getType()), out));
            } else {
                for (int i = 0; i < n; i++) src.setDouble(i, out[i]);
            }
        }
        context.setActiveDataFrame(df);
        context.log(String.format(Locale.US, "(%d change%s made)", changed, changed == 1 ? "" : "s"));
    }

    /** One {@code (from=to)} clause of a {@code recode} command. */
    private static class Rule {
        double lo;
        double hi;
        boolean missingOnly;
        boolean nonMissingOnly;
        boolean matchesEverything;
        double target;

        boolean matches(double v) {
            if (missingOnly) return Double.isNaN(v);
            if (Double.isNaN(v)) return matchesEverything;
            if (nonMissingOnly || matchesEverything) return true;
            return v >= lo - 1e-12 && v <= hi + 1e-12;
        }
    }

    private static List<Rule> parseRecodeRules(String text) {
        List<Rule> rules = new ArrayList<>();
        int depth = 0;
        StringBuilder sb = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '(') {
                depth++;
                if (depth == 1) sb.setLength(0);
                continue;
            }
            if (c == ')') {
                depth--;
                if (depth == 0) {
                    Rule r = parseRecodeRule(sb.toString().trim());
                    if (r != null) rules.add(r);
                }
                continue;
            }
            if (depth >= 1) sb.append(c);
        }
        return rules;
    }

    private static Rule parseRecodeRule(String spec) {
        int eq = spec.indexOf('=');
        if (eq < 0) return null;
        String from = spec.substring(0, eq).trim().toLowerCase(Locale.US);
        String to = spec.substring(eq + 1).trim();

        Rule r = new Rule();
        Double parsedTarget = StatMissingValue.parse(to);
        if (parsedTarget != null) {
            r.target = parsedTarget;
        } else {
            try {
                r.target = Double.parseDouble(to);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("invalid recode target \"" + to + "\"\nr(198);");
            }
        }

        if (from.equals("missing") || from.equals(".")) {
            r.missingOnly = true;
            return r;
        }
        if (from.equals("nonmissing")) {
            r.nonMissingOnly = true;
            return r;
        }
        if (from.equals("else") || from.equals("*")) {
            r.matchesEverything = true;
            return r;
        }

        int slash = from.indexOf('/');
        if (slash >= 0) {
            r.lo = parseRecodeBound(from.substring(0, slash).trim(), true);
            r.hi = parseRecodeBound(from.substring(slash + 1).trim(), false);
            return r;
        }

        // A bare list such as "1 2 3" collapses to a set of exact matches, which for a
        // numeric variable is the same as the closed range [min, max] only when
        // contiguous — so keep the values explicitly instead.
        String[] parts = from.split("\\s+");
        if (parts.length > 1) {
            double lo = Double.POSITIVE_INFINITY;
            double hi = Double.NEGATIVE_INFINITY;
            for (String part : parts) {
                double v = Double.parseDouble(part);
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
            r.lo = lo;
            r.hi = hi;
            return r;
        }

        double single = Double.parseDouble(from);
        r.lo = single;
        r.hi = single;
        return r;
    }

    private static double parseRecodeBound(String token, boolean isLow) {
        if (token.equals("min")) return Double.NEGATIVE_INFINITY;
        if (token.equals("max")) return Double.POSITIVE_INFINITY;
        if (token.isEmpty()) return isLow ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        return Double.parseDouble(token);
    }

    /** {@code destring varlist, replace | generate(stub) [ignore("chars") force]}. */
    private static void handleDestring(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        if (vars.isEmpty()) vars = df.getColumnNames();
        CommandSupport.requireVars(df, vars);

        boolean replace = cmd.hasOption("replace");
        String genStub = cmd.getOptionValue("generate");
        if (!replace && genStub == null) {
            context.error("either replace or generate() is required\nr(198);");
            return;
        }
        String ignore = cmd.getOptionValue("ignore");
        String ignoreChars = (ignore != null) ? unquote(ignore) : "";
        boolean force = cmd.hasOption("force");

        for (String v : vars) {
            Series src = df.getColumn(v);
            if (src.isNumeric()) {
                context.log(v + " already numeric; no replace");
                continue;
            }
            int n = df.getRowCount();
            double[] out = new double[n];
            int failures = 0;
            for (int i = 0; i < n; i++) {
                String text = src.getString(i);
                if (text != null && !ignoreChars.isEmpty()) {
                    for (char c : ignoreChars.toCharArray()) {
                        text = text.replace(String.valueOf(c), "");
                    }
                }
                if (text == null || text.trim().isEmpty() || text.trim().equals(".")) {
                    out[i] = StatMissingValue.SYSTEM;
                    continue;
                }
                try {
                    out[i] = Double.parseDouble(text.trim());
                } catch (NumberFormatException e) {
                    out[i] = StatMissingValue.SYSTEM;
                    failures++;
                }
            }
            if (failures > 0 && !force) {
                context.error(v + " contains nonnumeric characters; no replace\nr(109);");
                continue;
            }

            ColumnType type = allIntegers(out) ? ColumnType.INTEGER : ColumnType.NUMERIC;
            // getLabel() falls back to the name, which is not a label to carry over.
            String label = src.getMeta().getLabel().equals(src.getName()) ? "" : src.getMeta().getLabel();
            if (replace) {
                // Replacing in place has to preserve the variable's position, so rebuild
                // through rename rather than dropping and appending.
                String temp = v + "__destring";
                df.addColumn(new Series(new VariableMeta(temp, label, type), out));
                df.moveColumnsAfter(java.util.Collections.singletonList(temp), v);
                df.dropColumn(v);
                df.renameColumn(temp, v);
                context.log(v + ": all characters numeric; replaced as "
                        + (type == ColumnType.INTEGER ? "int" : "double"));
            } else {
                String newName = (vars.size() == 1 && !genStub.isEmpty()) ? genStub : genStub + v;
                if (df.hasColumn(newName)) {
                    context.error("variable " + newName + " already defined\nr(110);");
                    return;
                }
                df.addColumn(new Series(new VariableMeta(newName, label, type), out));
                context.log(v + ": all characters numeric; " + newName + " generated as "
                        + (type == ColumnType.INTEGER ? "int" : "double"));
            }
        }
        context.setActiveDataFrame(df);
    }

    /** {@code tostring varlist, replace | generate(stub) [format(%fmt)]}. */
    private static void handleTostring(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = CommandSupport.expandVarList(cmd.getVarList(), df);
        CommandSupport.requireVars(df, vars);

        boolean replace = cmd.hasOption("replace");
        String genStub = cmd.getOptionValue("generate");
        if (!replace && genStub == null) {
            context.error("either replace or generate() is required\nr(198);");
            return;
        }
        String fmt = cmd.getOptionValue("format");

        for (String v : vars) {
            Series src = df.getColumn(v);
            if (!src.isNumeric()) {
                context.log(v + " already string; no replace");
                continue;
            }
            int n = df.getRowCount();
            List<String> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                double d = src.getDouble(i);
                if (Double.isNaN(d)) {
                    out.add("");
                } else if (fmt != null) {
                    out.add(StatFormat.apply(fmt, d).trim());
                } else {
                    out.add(StatFormat.trimNumber(d));
                }
            }

            // getLabel() falls back to the name, which is not a label to carry over.
            String label = src.getMeta().getLabel().equals(src.getName()) ? "" : src.getMeta().getLabel();
            if (replace) {
                String temp = v + "__tostring";
                df.addColumn(new Series(new VariableMeta(temp, label, ColumnType.STRING), out));
                df.moveColumnsAfter(java.util.Collections.singletonList(temp), v);
                df.dropColumn(v);
                df.renameColumn(temp, v);
                context.log(v + " was numeric now str");
            } else {
                String newName = (vars.size() == 1) ? genStub : genStub + v;
                if (df.hasColumn(newName)) {
                    context.error("variable " + newName + " already defined\nr(110);");
                    return;
                }
                df.addColumn(new Series(new VariableMeta(newName, label, ColumnType.STRING), out));
                context.log(newName + " generated as str");
            }
        }
        context.setActiveDataFrame(df);
    }

    private static boolean allIntegers(double[] values) {
        for (double v : values) {
            if (Double.isNaN(v)) continue;
            if (Math.abs(v - Math.rint(v)) > 1e-9 || Math.abs(v) > 2.0e9) return false;
        }
        return true;
    }

    // =====================================================================
    // duplicates / gsort
    // =====================================================================

    /** {@code duplicates report | list | drop | tag(newvar)}. */
    private static void handleDuplicates(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> args = new ArrayList<>(cmd.getVarList());
        String sub = args.isEmpty() ? "report" : args.remove(0).toLowerCase(Locale.US);

        List<String> keys = args.isEmpty() ? df.getColumnNames()
                : CommandSupport.expandVarList(args, df);
        CommandSupport.requireVars(df, keys);

        int[] ids = CommandSupport.groupIds(df, keys, null);
        int nGroups = CommandSupport.groupCount(ids);
        int[] sizes = new int[Math.max(nGroups, 1)];
        for (int id : ids) {
            if (id >= 0) sizes[id]++;
        }

        switch (sub) {
            case "report": {
                Map<Integer, Integer> histogram = new LinkedHashMap<>();
                for (int size : sizes) {
                    histogram.merge(size, 1, Integer::sum);
                }
                context.log(DataOutputFormatter.formatDuplicatesReport(histogram));
                return;
            }
            case "list": {
                List<Integer> rows = new ArrayList<>();
                for (int i = 0; i < ids.length; i++) {
                    if (ids[i] >= 0 && sizes[ids[i]] > 1) rows.add(i);
                }
                if (rows.isEmpty()) {
                    context.log("(0 observations are duplicates)");
                } else {
                    context.log(DataOutputFormatter.formatRows(df, keys, rows));
                }
                return;
            }
            case "drop": {
                boolean[] keep = new boolean[df.getRowCount()];
                boolean[] seen = new boolean[Math.max(nGroups, 1)];
                for (int i = 0; i < ids.length; i++) {
                    if (ids[i] < 0) {
                        // An observation with a missing key cannot be compared, so it stays.
                        keep[i] = true;
                        continue;
                    }
                    keep[i] = !seen[ids[i]];
                    seen[ids[i]] = true;
                }
                int removed = df.keepRows(keep);
                context.setActiveDataFrame(df);
                context.log(String.format(Locale.US, "(%d observation%s deleted)",
                        removed, removed == 1 ? "" : "s"));
                return;
            }
            case "tag": {
                String newVar = cmd.getOptionValue("tag");
                if (newVar == null && !args.isEmpty()) newVar = args.get(args.size() - 1);
                if (newVar == null) {
                    context.error("syntax error: duplicates tag [varlist], generate(newvar)\nr(100);");
                    return;
                }
                String gen = cmd.getOptionValue("generate");
                if (gen != null) newVar = gen;
                if (df.hasColumn(newVar)) {
                    context.error("variable " + newVar + " already defined\nr(110);");
                    return;
                }
                double[] out = new double[df.getRowCount()];
                for (int i = 0; i < ids.length; i++) {
                    out[i] = (ids[i] >= 0) ? sizes[ids[i]] - 1 : StatMissingValue.SYSTEM;
                }
                df.addColumn(new Series(new VariableMeta(newVar, ColumnType.INTEGER), out));
                context.setActiveDataFrame(df);
                return;
            }
            default:
                context.error("unknown duplicates subcommand '" + sub
                        + "'. Use: report, list, drop, tag\nr(198);");
        }
    }

    /** {@code gsort [+|-]var [[+|-]var ...]} — the one sort command that goes descending. */
    private static void handleGsort(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> tokens = cmd.getVarList();
        if (tokens.isEmpty()) {
            context.error("syntax error: gsort [+|-]varname [...]\nr(100);");
            return;
        }

        List<String> keys = new ArrayList<>();
        List<Boolean> descending = new ArrayList<>();
        for (String t : tokens) {
            String name = t;
            boolean desc = false;
            if (name.startsWith("-")) {
                desc = true;
                name = name.substring(1).trim();
            } else if (name.startsWith("+")) {
                name = name.substring(1).trim();
            }
            if (name.isEmpty()) continue;
            keys.add(name);
            descending.add(desc);
        }
        CommandSupport.requireVars(df, keys);

        boolean[] flags = new boolean[descending.size()];
        for (int i = 0; i < flags.length; i++) flags[i] = descending.get(i);
        df.sortBy(keys, flags);
        context.setActiveDataFrame(df);
    }

    // =====================================================================
    // codebook / inspect
    // =====================================================================

    private static void handleCodebook(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList().isEmpty()
                ? df.getColumnNames()
                : CommandSupport.expandVarList(cmd.getVarList(), df);
        CommandSupport.requireVars(df, vars);
        context.log(DataOutputFormatter.formatCodebook(df, vars));
    }

    private static void handleInspect(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        List<String> vars = cmd.getVarList().isEmpty()
                ? df.getColumnNames()
                : CommandSupport.expandVarList(cmd.getVarList(), df);
        CommandSupport.requireVars(df, vars);
        context.log(DataOutputFormatter.formatInspect(df, vars));
    }

    // =====================================================================
    // preserve / restore
    // =====================================================================

    /** Snapshot slots keyed by session, so a nested preserve does not clobber its parent. */
    private static final java.util.Map<ExecutionContext, java.util.Deque<Snapshot>> SNAPSHOTS =
            new java.util.WeakHashMap<>();

    /** Preserved data with its tsset/xtset declaration, which belongs to the data. */
    private static final class Snapshot {
        final DataFrame data;
        final com.ccs.statisticstudio.engine.PanelSettings settings;

        Snapshot(DataFrame data, com.ccs.statisticstudio.engine.PanelSettings settings) {
            this.data = data;
            this.settings = settings;
        }
    }

    private static void handlePreserve(ParsedCommand cmd, ExecutionContext context) {
        DataFrame df = requireData(context);
        SNAPSHOTS.computeIfAbsent(context, k -> new java.util.ArrayDeque<>())
                .push(new Snapshot(df.snapshot(), context.getPanelSettings()));
    }

    private static void handleRestore(ParsedCommand cmd, ExecutionContext context) {
        java.util.Deque<Snapshot> stack = SNAPSHOTS.get(context);
        if (stack == null || stack.isEmpty()) {
            context.error("nothing to restore\nr(621);");
            return;
        }
        // "restore, preserve" puts the snapshot back and keeps it for a later restore.
        Snapshot snap = cmd.hasOption("preserve") ? stack.peek() : stack.pop();
        DataFrame snapshot = cmd.hasOption("preserve") ? snap.data.snapshot() : snap.data;
        context.setPanelSettings(snap.settings);
        context.setActiveDataFrame(snapshot);
    }

    // =====================================================================
    // Shared helpers
    // =====================================================================

    private static DataFrame requireData(ExecutionContext context) {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getRowCount() == 0) {
            throw new IllegalStateException("no dataset loaded\nr(111);");
        }
        return df;
    }

    /** Drops the command word (and any leading period) from a raw command line. */
    static String stripCommandWord(String raw) {
        String t = (raw != null) ? raw.trim() : "";
        if (t.startsWith(".")) t = t.substring(1).trim();
        int space = t.indexOf(' ');
        String rest = (space < 0) ? "" : t.substring(space + 1).trim();
        // Options after the top-level comma belong to the parser, not to the argument text.
        int comma = topLevelComma(rest);
        return (comma >= 0) ? rest.substring(0, comma).trim() : rest;
    }

    private static int topLevelComma(String s) {
        int depth = 0;
        boolean inQuotes = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (!inQuotes) {
                if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == ',' && depth == 0) return i;
            }
        }
        return -1;
    }
}
