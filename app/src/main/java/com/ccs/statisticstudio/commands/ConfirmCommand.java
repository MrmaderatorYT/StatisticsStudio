package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.parser.ParsedCommand;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * {@code confirm}: silent when something is what a script expects, an error otherwise.
 * It exists for {@code capture confirm variable x}, after which {@code _rc} tells.
 */
final class ConfirmCommand {

    private static final Pattern NUMBER =
            Pattern.compile("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?");
    private static final Pattern NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]*");

    private ConfirmCommand() {
    }

    static void run(ParsedCommand cmd, ExecutionContext context) {
        String[] kind = next(next(cmd.getRawCommand())[1]);
        String[] what = next(kind[1]);

        if (is(kind[0], "new", 3) && is(what[0], "variable", 1)) {
            newVariables(names(what[1]), context.getActiveDataFrame());
        } else if (is(kind[0], "new", 3) && is(what[0], "file", 1)) {
            newFile(fileName(what[1]), context);
        } else if (is(kind[0], "numeric", 3) && is(what[0], "variable", 1)) {
            variables(what[1], context.getActiveDataFrame(), Boolean.TRUE);
        } else if (is(kind[0], "string", 3) && is(what[0], "variable", 1)) {
            variables(what[1], context.getActiveDataFrame(), Boolean.FALSE);
        } else if (is(kind[0], "integer", 3) && is(what[0], "number", 1)) {
            number(what[1], true);
        } else if (is(kind[0], "variable", 1)) {
            variables(kind[1], context.getActiveDataFrame(), null);
        } else if (is(kind[0], "file", 1)) {
            file(fileName(kind[1]), context);
        } else if (is(kind[0], "names", 4)) {
            for (String name : names(kind[1])) {
                if (!NAME.matcher(name).matches()) fail(name + " invalid name", 7);
            }
        } else if (is(kind[0], "number", 1)) {
            number(kind[1], false);
        } else if (is(kind[0], "matrix", 3)) {
            String name = kind[1].trim();
            if (!context.getMatrices().containsKey(name)) fail("matrix " + name + " not found", 111);
        } else if (is(kind[0], "existence", 2)) {
            if (kind[1].trim().isEmpty()) fail("'' found where something expected", 6);
        } else {
            fail("syntax: confirm [numeric|string|new] variable, [new] file, [integer] number, "
                    + "names, matrix or existence", 198);
        }
    }

    /** @param numeric what the variables have to be, or null when either will do */
    private static void variables(String text, DataFrame df, Boolean numeric) {
        int comma = text.indexOf(',');
        String option = comma < 0 ? "" : text.substring(comma + 1).trim().toLowerCase(Locale.US);
        boolean exact = is(option, "exact", 2);
        if (!option.isEmpty() && !exact) fail("option " + option + " not allowed", 198);

        List<String> typed = names(comma < 0 ? text : text.substring(0, comma));
        if (df == null) fail("variable " + typed.get(0) + " not found", 111);
        List<String> found = exact ? typed : CommandSupport.expandVarList(typed, df);
        for (String name : found) {
            Series column = exact && !df.getColumnNames().contains(name) ? null : df.getColumn(name);
            if (column == null) fail("variable " + name + " not found", 111);
            if (numeric != null && column.isNumeric() != numeric) {
                fail("'" + name + "' found where " + (numeric ? "numeric" : "string")
                        + " variable expected", 7);
            }
        }
    }

    private static void newVariables(List<String> names, DataFrame df) {
        for (String name : names) {
            CommandTools.checkName(name);
            if (df != null && df.hasColumn(name)) fail("variable " + name + " already defined", 110);
        }
    }

    private static void file(String name, ExecutionContext context) {
        if (inWorkingFolder(name, context).isFile()) return;
        // "use" also finds a dataset kept in the root folder, so the answer has to agree.
        File found = AdvancedCommands.resolveFile(name, context);
        if (found == null || !found.isFile() || !found.getName().equals(new File(name).getName())) {
            fail("file " + name + " not found", 601);
        }
    }

    private static void newFile(String name, ExecutionContext context) {
        File file = inWorkingFolder(name, context);
        if (file.exists()) fail("file " + name + " already exists", 602);
        File folder = file.getAbsoluteFile().getParentFile();
        if (folder == null || !folder.isDirectory()) fail("file " + name + " cannot be created", 603);
    }

    private static File inWorkingFolder(String name, ExecutionContext context) {
        File file = new File(name);
        return file.isAbsolute() ? file : new File(context.getWorkingDir(), name);
    }

    private static void number(String text, boolean integer) {
        String value = text.trim();
        boolean ok = NUMBER.matcher(value).matches();
        if (ok && integer) ok = Double.parseDouble(value) == Math.rint(Double.parseDouble(value));
        if (!ok) fail("'" + value + "' found where " + (integer ? "integer" : "number") + " expected", 7);
    }

    private static String fileName(String text) {
        String name = text.trim();
        if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
            name = name.substring(1, name.length() - 1);
        }
        if (name.isEmpty()) fail("'' found where filename expected", 7);
        return name;
    }

    private static List<String> names(String text) {
        String list = text.trim();
        if (list.isEmpty()) fail("varlist required", 100);
        return list.isEmpty() ? Collections.emptyList() : Arrays.asList(list.split("\\s+"));
    }

    /** The first word and what follows it. */
    private static String[] next(String text) {
        String[] parts = text.trim().split("\\s+", 2);
        return new String[]{parts[0], parts.length > 1 ? parts[1] : ""};
    }

    private static boolean is(String typed, String word, int shortest) {
        return typed.length() >= shortest && word.startsWith(typed.toLowerCase(Locale.US));
    }

    private static void fail(String message, int code) {
        throw new IllegalArgumentException(message + "\nr(" + code + ");");
    }
}
