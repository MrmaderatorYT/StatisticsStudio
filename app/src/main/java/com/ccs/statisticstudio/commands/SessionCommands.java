package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.graph.GraphText;
import com.ccs.statisticstudio.engine.LinAlg;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.parser.ExpressionEvaluator;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.parser.StatFormat;
import com.ccs.statisticstudio.parser.CommandParser;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Session infrastructure: the commands that manage the log, user-written programs,
 * matrices, temporary names and settings rather than the data.
 *
 * <p>None of these produce statistics, but a do-file that cannot open a log, define a
 * program or hold a matrix is not a do-file — it is a list of commands. They are what
 * makes the rest scriptable.
 */
public final class SessionCommands {

    private SessionCommands() {
    }

    /**
     * Runs {@code cmd} if it names one of the commands implemented here.
     *
     * @return {@code true} when the command was recognised and handled
     */
    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        switch (cmd.getCommandName()) {
            case "log": handleLog(cmd, context, false); return true;
            case "cmdlog": handleLog(cmd, context, true); return true;
            case "program": handleProgram(cmd, context); return true;
            case "matrix": handleMatrix(cmd, context); return true;
            case "tempfile": handleTempName(cmd, context, true); return true;
            case "tempvar": handleTempName(cmd, context, false); return true;
            case "set": handleSet(cmd, context); return true;
            case "args": handleArgs(cmd, context); return true;
            case "confirm": ConfirmCommand.run(cmd, context); return true;
            default: return false;
        }
    }

    // =====================================================================
    // log
    // =====================================================================

    /**
     * {@code log using file [, replace append smcl]} and {@code cmdlog using file}, plus
     * the {@code close}/{@code on}/{@code off} subcommands.
     *
     * @param commandsOnly record only the echoed command lines, which is what makes
     *                     {@code cmdlog} a replayable do-file rather than a transcript
     */
    private static void handleLog(ParsedCommand cmd, ExecutionContext context,
                                  boolean commandsOnly) throws Exception {
        List<String> args = new ArrayList<>(cmd.getVarList());
        String sub = args.isEmpty() ? "" : args.get(0).toLowerCase(Locale.US);

        if (sub.equals("close")) {
            LogWriter open = context.getLogWriter();
            if (open == null) {
                context.error("no log file open\nr(606);");
                return;
            }
            String path = open.getFile().getAbsolutePath();
            open.close();
            context.setLogWriter(null);
            context.log("      name:  <unnamed>\n       log:  " + path + "\n  log type:  text\n closed on:  now");
            return;
        }
        if (sub.equals("off")) {
            if (context.getLogWriter() == null) {
                context.error("no log file open\nr(606);");
                return;
            }
            context.getLogWriter().suspend();
            return;
        }
        if (sub.equals("on")) {
            if (context.getLogWriter() == null) {
                context.error("no log file open\nr(606);");
                return;
            }
            context.getLogWriter().resume();
            return;
        }
        if (sub.isEmpty() || sub.equals("query")) {
            LogWriter open = context.getLogWriter();
            if (open == null) {
                context.log("       log:  (no log file open)");
            } else {
                context.log("       log:  " + open.getFile().getAbsolutePath()
                        + (open.isSuspended() ? "  (suspended)" : ""));
            }
            return;
        }

        if (!sub.equals("using")) {
            context.error("syntax error: log using filename [, replace append]\nr(198);");
            return;
        }
        if (args.size() < 2) {
            context.error("no filename specified\nr(100);");
            return;
        }
        if (context.getLogWriter() != null) {
            context.error("log file already open\nr(604);");
            return;
        }

        boolean smcl = cmd.hasOption("smcl");
        String name = unquote(args.get(1));
        if (!name.contains(".")) name = name + (smcl ? ".smcl" : ".log");
        File file = new File(name);
        if (!file.isAbsolute()) file = new File(context.getWorkingDir(), name);

        boolean append = cmd.hasOption("append");
        if (file.exists() && !append && !cmd.hasOption("replace")) {
            context.error("file " + file.getAbsolutePath() + " already exists\nr(602);");
            return;
        }

        LogWriter writer = new LogWriter(file, append, smcl, commandsOnly);
        context.setLogWriter(writer);
        context.log("       log:  " + file.getAbsolutePath());
    }

    // =====================================================================
    // program
    // =====================================================================

    /** {@code program list}, {@code program drop} — {@code program define} is collected by the script runner. */
    private static void handleProgram(ParsedCommand cmd, ExecutionContext context) {
        List<String> args = new ArrayList<>(cmd.getVarList());
        String sub = args.isEmpty() ? "list" : args.get(0).toLowerCase(Locale.US);

        if (sub.equals("list") || sub.equals("dir")) {
            if (context.getPrograms().isEmpty()) {
                context.log("(no programs defined)");
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, List<String>> e : context.getPrograms().entrySet()) {
                sb.append(e.getKey()).append(":\n");
                for (String line : e.getValue()) {
                    sb.append("  ").append(line).append('\n');
                }
            }
            context.log(sb.toString().trim());
            return;
        }

        if (sub.equals("drop")) {
            if (args.size() < 2) {
                context.error("syntax error: program drop name | _all\nr(100);");
                return;
            }
            if (args.get(1).equalsIgnoreCase("_all")) {
                context.getPrograms().clear();
                return;
            }
            for (int i = 1; i < args.size(); i++) {
                if (context.getPrograms().remove(args.get(i).toLowerCase(Locale.US)) == null) {
                    context.error(args.get(i) + " is not defined\nr(111);");
                    return;
                }
            }
            return;
        }

        context.error("program define must be followed by the program body and \"end\"\nr(198);");
    }

    /**
     * Registers a program body collected by {@link ScriptRunner}.
     *
     * @param name the program name, already lower-cased
     */
    public static void defineProgram(String name, List<String> body, ExecutionContext context) {
        context.getPrograms().put(name.toLowerCase(Locale.US), new ArrayList<>(body));
    }

    /**
     * Invokes a user-written program.
     *
     * <p>Arguments arrive as the positional locals {@code `1'}, {@code `2'} … and as
     * {@code `0'}, the whole argument string — the same convention Stata uses, so a
     * program written for the desktop behaves here. Locals are scoped, so a program
     * cannot clobber its caller's macros.
     */
    public static void runProgram(String name, String invocation, ExecutionContext context) {
        List<String> body = context.getPrograms().get(name.toLowerCase(Locale.US));
        if (body == null) {
            context.error(name + " is not defined\nr(111);");
            return;
        }

        String rest = invocation.trim();
        if (rest.startsWith(".")) rest = rest.substring(1).trim();
        int space = rest.indexOf(' ');
        String argText = (space < 0) ? "" : rest.substring(space + 1).trim();
        List<String> args = CommandParser.parseTokensRespectingQuotes(argText);

        context.getMacros().pushScope();
        try {
            context.getMacros().setLocal("0", argText);
            for (int i = 0; i < args.size(); i++) {
                context.getMacros().setLocal(String.valueOf(i + 1), args.get(i));
            }
            ScriptRunner.runBlock(body, context);
        } finally {
            context.getMacros().popScope();
        }
    }

    /** {@code args a b c} — names the positional arguments inside a program. */
    private static void handleArgs(ParsedCommand cmd, ExecutionContext context) {
        List<String> names = cmd.getVarList();
        for (int i = 0; i < names.size(); i++) {
            String value = context.getMacros().getLocal(String.valueOf(i + 1));
            context.getMacros().setLocal(names.get(i), value != null ? value : "");
        }
    }

    // =====================================================================
    // matrix
    // =====================================================================

    /**
     * {@code matrix list}, {@code matrix define A = ...}, {@code matrix drop}.
     *
     * <p>The expression language here is deliberately small — a stored result such as
     * {@code e(V)}, a named matrix, or one of {@code A'} (transpose), {@code A*B},
     * {@code A+B}, {@code inv(A)} — because that covers what a do-file actually does with
     * matrices between estimation commands.
     */
    private static void handleMatrix(ParsedCommand cmd, ExecutionContext context) {
        String raw = DataCommands.stripCommandWord(cmd.getRawCommand());
        String lower = raw.toLowerCase(Locale.US);

        if (raw.isEmpty() || lower.equals("list") || lower.equals("dir")) {
            if (context.getMatrices().isEmpty()) {
                context.log("(no matrices defined)");
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, double[][]> e : context.getMatrices().entrySet()) {
                sb.append(renderMatrix(e.getKey(), e.getValue())).append('\n');
            }
            context.log(sb.toString().trim());
            return;
        }

        if (lower.startsWith("list ")) {
            String name = raw.substring(5).trim();
            double[][] m = lookupMatrix(name, context);
            if (m == null) {
                context.error("matrix " + name + " not found\nr(111);");
                return;
            }
            context.log(renderMatrix(name, m));
            return;
        }

        if (lower.startsWith("drop ")) {
            String name = raw.substring(5).trim();
            if (name.equalsIgnoreCase("_all")) {
                context.getMatrices().clear();
                return;
            }
            if (context.getMatrices().remove(name) == null) {
                context.error("matrix " + name + " not found\nr(111);");
                return;
            }
            return;
        }

        String assignment = lower.startsWith("define ") ? raw.substring(7).trim() : raw;
        int eq = assignment.indexOf('=');
        if (eq < 0) {
            context.error("syntax error: matrix define A = expression\nr(198);");
            return;
        }
        String target = assignment.substring(0, eq).trim();
        String exp = assignment.substring(eq + 1).trim();
        double[][] value = evalMatrixExpression(exp, context);
        if (value == null) {
            context.error("could not evaluate matrix expression \"" + exp + "\"\nr(198);");
            return;
        }
        context.getMatrices().put(target, value);
    }

    private static double[][] lookupMatrix(String name, ExecutionContext context) {
        double[][] direct = context.getMatrices().get(name);
        if (direct != null) return direct;
        for (Map.Entry<String, double[][]> e : context.getMatrices().entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        // e(b) and e(V) are matrices too, and are what a do-file usually wants.
        String t = name.trim();
        if (t.length() > 3 && t.toLowerCase(Locale.US).startsWith("e(") && t.endsWith(")")) {
            return context.getReturns().getEMatrix(t.substring(2, t.length() - 1).trim());
        }
        if (t.length() > 3 && t.toLowerCase(Locale.US).startsWith("r(") && t.endsWith(")")) {
            return context.getReturns().getRMatrix(t.substring(2, t.length() - 1).trim());
        }
        return null;
    }

    private static double[][] evalMatrixExpression(String exp, ExecutionContext context) {
        String t = exp.trim();
        if (t.startsWith("(") && t.endsWith(")")) {
            double[][] inner = evalMatrixExpression(t.substring(1, t.length() - 1), context);
            if (inner != null) return inner;
        }

        if (t.toLowerCase(Locale.US).startsWith("inv(") && t.endsWith(")")) {
            double[][] a = evalMatrixExpression(t.substring(4, t.length() - 1), context);
            return (a != null) ? LinAlg.invert(a) : null;
        }

        if (t.endsWith("'")) {
            double[][] a = evalMatrixExpression(t.substring(0, t.length() - 1), context);
            return (a != null) ? transpose(a) : null;
        }

        int star = topLevel(t, '*');
        if (star > 0) {
            double[][] a = evalMatrixExpression(t.substring(0, star), context);
            double[][] b = evalMatrixExpression(t.substring(star + 1), context);
            if (a != null && b != null && a[0].length == b.length) return LinAlg.multiply(a, b);
            return null;
        }

        int plus = topLevel(t, '+');
        if (plus > 0) {
            double[][] a = evalMatrixExpression(t.substring(0, plus), context);
            double[][] b = evalMatrixExpression(t.substring(plus + 1), context);
            return addOrSubtract(a, b, 1.0);
        }
        int minus = topLevel(t, '-');
        if (minus > 0) {
            double[][] a = evalMatrixExpression(t.substring(0, minus), context);
            double[][] b = evalMatrixExpression(t.substring(minus + 1), context);
            return addOrSubtract(a, b, -1.0);
        }

        double[][] named = lookupMatrix(t, context);
        if (named != null) return named;

        // A scalar expression becomes a 1x1 matrix, which is how Stata treats it.
        double scalar = ExpressionEvaluator.evaluateScalar(t, context.getActiveDataFrame(), context.getReturns());
        return Double.isNaN(scalar) ? null : new double[][]{{scalar}};
    }

    private static double[][] addOrSubtract(double[][] a, double[][] b, double sign) {
        if (a == null || b == null) return null;
        if (a.length != b.length || a[0].length != b[0].length) return null;
        double[][] out = new double[a.length][a[0].length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[0].length; j++) {
                out[i][j] = a[i][j] + sign * b[i][j];
            }
        }
        return out;
    }

    private static double[][] transpose(double[][] a) {
        double[][] out = new double[a[0].length][a.length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[0].length; j++) out[j][i] = a[i][j];
        }
        return out;
    }

    private static int topLevel(String s, char op) {
        int depth = 0;
        for (int i = s.length() - 1; i >= 0; i--) {
            char c = s.charAt(i);
            if (c == ')') depth++;
            else if (c == '(') depth--;
            else if (depth == 0 && c == op && i > 0) return i;
        }
        return -1;
    }

    private static String renderMatrix(String name, double[][] m) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "%n%s[%d,%d]%n", name, m.length, m[0].length));
        for (double[] row : m) {
            StringBuilder line = new StringBuilder("   ");
            for (double v : row) {
                line.append(String.format(Locale.US, "%13s", StatFormat.apply("%12.0g", v).trim()));
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    // =====================================================================
    // tempfile / tempvar / set
    // =====================================================================

    /**
     * {@code tempfile a b} and {@code tempvar x y}: each name becomes a local macro
     * holding a name nothing else will collide with.
     */
    private static void handleTempName(ParsedCommand cmd, ExecutionContext context, boolean isFile) {
        for (String name : cmd.getVarList()) {
            String generated = context.nextTempName();
            if (isFile) {
                generated = new File(context.getWorkingDir(), generated + ".dta").getAbsolutePath();
            }
            context.getMacros().setLocal(name, generated);
        }
    }

    /** {@code set seed}, {@code set more}, {@code set obs} and the settings we can honour. */
    private static void handleSet(ParsedCommand cmd, ExecutionContext context) {
        List<String> args = cmd.getVarList();
        if (args.isEmpty()) {
            context.error("syntax error: set setting value\nr(100);");
            return;
        }
        String setting = args.get(0).toLowerCase(Locale.US);
        String value = (args.size() > 1) ? args.get(1) : "";

        switch (setting) {
            case "graphlang": {
                GraphText.Language chosen = GraphText.Language.parse(value);
                if (chosen == null) {
                    context.error("graphlang must be en, uk or auto\nr(198);");
                    return;
                }
                GraphText.setLanguage(chosen);
                return;
            }
            case "seed": {
                try {
                    ExpressionEvaluator.setSeed(Long.parseLong(value.trim()));
                } catch (NumberFormatException e) {
                    context.error("invalid seed \"" + value + "\"\nr(198);");
                }
                return;
            }
            case "obs": {
                int n;
                try {
                    n = Integer.parseInt(value.trim());
                } catch (NumberFormatException e) {
                    context.error("invalid obs \"" + value + "\"\nr(198);");
                    return;
                }
                DataFrame df = context.getActiveDataFrame();
                if (df == null) df = new DataFrame("untitled");
                int before = df.getRowCount();
                if (n < before) {
                    context.error("set obs may not be used to reduce the number of observations\nr(198);");
                    return;
                }
                try {
                    appendEmptyRows(df, n - before);
                } catch (DataFrame.NoRoomException noRoom) {
                    context.error(noRoom.getMessage() + "\nr(901);");
                    return;
                }
                context.setActiveDataFrame(df);
                context.log(String.format(Locale.US, "number of observations (_N) was %d, now %d",
                        before, n));
                return;
            }
            case "more":
            case "varabbrev":
            case "linesize":
            case "type":
            case "rmsg":
                // Accepted and ignored: these control desktop console behaviour that has
                // no counterpart here, and erroring would break otherwise-portable do-files.
                return;
            default:
                context.error("unrecognized set subcommand '" + setting + "'\nr(198);");
        }
    }

    /** Grows the dataset with missing observations, as {@code set obs} does. */
    private static void appendEmptyRows(DataFrame df, int count) {
        if (count <= 0) return;
        if (df.getColumnCount() == 0) {
            // With no variables there is nothing to lengthen; record the count only.
            df.setRowCount(df.getRowCount() + count);
            return;
        }
        df.appendMissingRows(count);
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }
}
