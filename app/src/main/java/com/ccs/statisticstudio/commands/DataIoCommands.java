package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.data.DocxWriter;
import com.ccs.statisticstudio.data.JsonImport;
import com.ccs.statisticstudio.data.SavReader;
import com.ccs.statisticstudio.data.XlsxIO;
import com.ccs.statisticstudio.engine.EstimatesStore;
import com.ccs.statisticstudio.engine.RegressionResult;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.ui.EsttabFormatter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Data interchange: {@code import excel}, {@code export excel}, {@code import spss},
 * {@code import json}, {@code esttab using *.html|*.rtf} and {@code putdocx}.
 *
 * <p>Runs ahead of {@link DataCommands} in the dispatcher chain so that it can claim the
 * {@code import}/{@code export} sub-formats it owns; anything else (e.g.
 * {@code import delimited}) is left to the existing handlers by returning {@code false}.
 * Command lines are parsed from the raw text so quoted filenames with spaces and quoted
 * option arguments survive intact.
 */
public final class DataIoCommands {

    private DataIoCommands() {
    }

    private static final Map<ExecutionContext, DocxWriter> DOCS = new WeakHashMap<>();

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) throws Exception {
        String name = cmd.getCommandName();
        String raw = cmd.getRawCommand() == null ? "" : cmd.getRawCommand().trim();
        Raw r = Raw.parse(raw);
        switch (name) {
            case "import": {
                String sub = r.tokens.isEmpty() ? "" : r.tokens.get(0).toLowerCase(Locale.US);
                if (sub.equals("excel")) {
                    if (!isXlsx(r)) return false; // .csv/.txt "excel" stays with the delimited reader
                    importExcel(r, context);
                    return true;
                }
                if (sub.equals("spss") || sub.equals("sav")) {
                    importSpss(r, context);
                    return true;
                }
                if (sub.equals("json")) {
                    importJson(r, context);
                    return true;
                }
                return false;
            }
            case "export": {
                String sub = r.tokens.isEmpty() ? "" : r.tokens.get(0).toLowerCase(Locale.US);
                if (sub.equals("excel")) {
                    String file = fileAfterUsing(r);
                    if (file != null && !lower(file).endsWith(".xlsx") && lower(file).contains(".")) return false;
                    exportExcel(cmd, r, context);
                    return true;
                }
                if (sub.equals("json")) {
                    exportJson(cmd, r, context);
                    return true;
                }
                return false;
            }
            case "esttab": {
                String file = fileAfterUsing(r);
                if (file == null) return false;
                String l = lower(file);
                if (!(l.endsWith(".html") || l.endsWith(".htm") || l.endsWith(".rtf"))) return false;
                esttabDocument(cmd, r, file, context);
                return true;
            }
            case "putdocx":
                putdocx(r, raw, context);
                return true;
            default:
                return false;
        }
    }

    // =====================================================================
    // import excel
    // =====================================================================

    private static boolean isXlsx(Raw r) {
        String f = fileAfterUsing(r);
        if (f == null && r.tokens.size() > 1) f = unquote(r.tokens.get(1));
        if (f == null) return true; // let our handler report the syntax error
        String l = lower(f);
        return l.endsWith(".xlsx") || l.endsWith(".xlsm") || !l.contains(".");
    }

    private static void importExcel(Raw r, ExecutionContext context) throws Exception {
        String fname = fileArg(r);
        if (fname == null) {
            context.error("syntax: import excel [using] filename [, sheet(\"name\") cellrange([start][:end]) firstrow clear]\nr(100);");
            return;
        }
        File file = resolve(fname, context, ".xlsx");
        if (!file.exists()) {
            context.error("file " + file.getAbsolutePath() + " not found\nr(601);");
            return;
        }
        if (r.has("describe")) {
            List<String> sheets = XlsxIO.sheetNames(file);
            StringBuilder sb = new StringBuilder();
            sb.append(String.format(Locale.US, "%nSheet%n%s%n", repeat('-', 40)));
            for (String s : sheets) sb.append(s).append('\n');
            context.log(sb.toString());
            return;
        }
        if (!canReplaceData(r, context)) return;
        XlsxIO.ReadOptions opts = new XlsxIO.ReadOptions();
        opts.sheet = r.value("sheet") == null ? null : unquote(r.value("sheet"));
        opts.firstRow = r.has("firstrow");
        opts.cellRange = r.value("cellrange");
        opts.allString = r.has("allstring");
        String cs = r.value("case");
        if (cs != null) opts.caseMode = lower(cs);
        DataFrame df;
        try {
            df = XlsxIO.read(file, opts, baseName(file));
        } catch (IOException e) {
            context.error(e.getMessage() + "\nr(603);");
            return;
        }
        finishImport(df, file, context);
    }

    // =====================================================================
    // import spss / json
    // =====================================================================

    private static void importSpss(Raw r, ExecutionContext context) throws Exception {
        String fname = fileArg(r);
        if (fname == null) {
            context.error("syntax: import spss [using] filename [, clear]\nr(100);");
            return;
        }
        File file = resolve(fname, context, ".sav");
        if (!file.exists()) {
            context.error("file " + file.getAbsolutePath() + " not found\nr(601);");
            return;
        }
        if (!canReplaceData(r, context)) return;
        DataFrame df;
        try {
            df = SavReader.read(file, baseName(file));
        } catch (IOException e) {
            context.error(e.getMessage() + "\nr(610);");
            return;
        }
        finishImport(df, file, context);
    }

    private static void importJson(Raw r, ExecutionContext context) throws Exception {
        String fname = fileArg(r);
        if (fname == null) {
            context.error("syntax: import json [using] filename [, clear]\nr(100);");
            return;
        }
        File file = resolve(fname, context, ".json");
        if (!file.exists()) {
            context.error("file " + file.getAbsolutePath() + " not found\nr(601);");
            return;
        }
        if (!canReplaceData(r, context)) return;
        DataFrame df;
        try {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            df = JsonImport.read(text, baseName(file));
        } catch (IOException e) {
            context.error(e.getMessage() + "\nr(610);");
            return;
        }
        finishImport(df, file, context);
    }

    private static boolean canReplaceData(Raw r, ExecutionContext context) {
        DataFrame current = context.getActiveDataFrame();
        if (current != null && current.getColumnCount() > 0 && !r.has("clear")) {
            context.error("no; dataset in memory has changed since last saved\nr(4);");
            return false;
        }
        return true;
    }

    private static void finishImport(DataFrame df, File file, ExecutionContext context) {
        df.getProperties().setFilename(file.getAbsolutePath());
        context.setActiveDataFrame(df);
        context.log(String.format(Locale.US, "(%d var%s, %d obs)",
                df.getColumnCount(), df.getColumnCount() == 1 ? "" : "s", df.getRowCount()));
    }

    // =====================================================================
    // export excel
    // =====================================================================

    private static void exportExcel(ParsedCommand cmd, Raw r, ExecutionContext context) throws Exception {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getColumnCount() == 0) {
            context.error("no variables defined\nr(111);");
            return;
        }
        List<String> toks = new ArrayList<>(r.tokens.subList(1, r.tokens.size()));
        List<String> varTokens = new ArrayList<>();
        String fname;
        int u = indexOf(toks, "using");
        if (u >= 0) {
            if (u + 1 >= toks.size()) {
                context.error("syntax: export excel [varlist] using filename [if] [in] [, options]\nr(100);");
                return;
            }
            varTokens.addAll(toks.subList(0, u));
            fname = unquote(toks.get(u + 1));
        } else if (!toks.isEmpty()) {
            fname = unquote(toks.get(0));
        } else {
            context.error("syntax: export excel [varlist] using filename [if] [in] [, options]\nr(100);");
            return;
        }
        List<String> vars;
        try {
            vars = varTokens.isEmpty() ? new ArrayList<>(df.getColumnNames())
                    : CommandSupport.expandVarList(varTokens, df);
            CommandSupport.requireVars(df, vars);
        } catch (IllegalArgumentException e) {
            context.error(e.getMessage());
            return;
        }
        File file = resolve(fname, context, ".xlsx");
        if (file.exists() && !r.has("replace")) {
            context.error("file " + file.getAbsolutePath() + " already exists\nr(602);");
            return;
        }
        boolean[] mask = CommandSupport.sampleMask(cmd, df, context);
        int[] rows = CommandSupport.selectedRows(mask);
        XlsxIO.WriteOptions opts = new XlsxIO.WriteOptions();
        String sheet = r.value("sheet");
        if (sheet != null) {
            sheet = unquote(sheet);
            int comma = sheet.indexOf(',');
            if (comma >= 0) sheet = unquote(sheet.substring(0, comma).trim()); // sheet("x", replace)
            if (!sheet.isEmpty()) opts.sheet = sheet.length() > 31 ? sheet.substring(0, 31) : sheet;
        }
        String fr = r.value("firstrow");
        if (fr != null) {
            String f = lower(fr);
            if (f.startsWith("var") && f.contains("lab")) opts.firstRowVarLabels = true;
            else opts.firstRowVarNames = true;
        }
        opts.useValueLabels = !r.has("nolabel");
        XlsxIO.write(df, vars, rows, file, opts);
        context.log("file " + file.getAbsolutePath() + " saved");
    }

    // =====================================================================
    // export json
    // =====================================================================

    /** {@code export json [varlist] using file [if] [in] [, replace]}: array of records. */
    private static void exportJson(ParsedCommand cmd, Raw r, ExecutionContext context) throws Exception {
        DataFrame df = context.getActiveDataFrame();
        if (df == null || df.getColumnCount() == 0) {
            context.error("no variables defined\nr(111);");
            return;
        }
        List<String> toks = new ArrayList<>(r.tokens.subList(1, r.tokens.size()));
        int u = indexOf(toks, "using");
        String fname;
        List<String> varTokens = new ArrayList<>();
        if (u >= 0 && u + 1 < toks.size()) {
            varTokens.addAll(toks.subList(0, u));
            fname = unquote(toks.get(u + 1));
        } else if (u < 0 && !toks.isEmpty()) {
            fname = unquote(toks.get(0));
        } else {
            context.error("syntax: export json [varlist] using filename [if] [in] [, replace]\nr(100);");
            return;
        }
        List<String> vars;
        try {
            vars = varTokens.isEmpty() ? new ArrayList<>(df.getColumnNames())
                    : CommandSupport.expandVarList(varTokens, df);
            CommandSupport.requireVars(df, vars);
        } catch (IllegalArgumentException e) {
            context.error(e.getMessage());
            return;
        }
        File file = resolve(fname, context, ".json");
        if (file.exists() && !r.has("replace")) {
            context.error("file " + file.getAbsolutePath() + " already exists\nr(602);");
            return;
        }
        int[] rows = CommandSupport.selectedRows(CommandSupport.sampleMask(cmd, df, context));
        StringBuilder sb = new StringBuilder("[\n");
        for (int i = 0; i < rows.length; i++) {
            sb.append("  {");
            for (int c = 0; c < vars.size(); c++) {
                com.ccs.statisticstudio.model.Series s = df.getColumn(vars.get(c));
                if (c > 0) sb.append(", ");
                jsonString(sb, s.getName());
                sb.append(": ");
                if (s.isNumeric()) {
                    double v = s.getDouble(rows[i]);
                    if (Double.isNaN(v) || Double.isInfinite(v)) sb.append("null");
                    else if (v == Math.rint(v) && Math.abs(v) < 1e15) sb.append((long) v);
                    else sb.append(Double.toString(v));
                } else {
                    String v = s.getString(rows[i]);
                    if (v == null) sb.append("null"); else jsonString(sb, v);
                }
            }
            sb.append(i + 1 < rows.length ? "},\n" : "}\n");
        }
        sb.append("]\n");
        Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        context.log("file " + file.getAbsolutePath() + " saved");
    }

    private static void jsonString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (ch < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) ch));
                    else sb.append(ch);
            }
        }
        sb.append('"');
    }

    // =====================================================================
    // esttab using *.html / *.rtf
    // =====================================================================

    private static void esttabDocument(ParsedCommand cmd, Raw r, String fname, ExecutionContext context)
            throws Exception {
        EstimatesStore store = context.getEstimates();
        List<String> names = new ArrayList<>();
        for (String t : r.tokens) {
            if (t.equalsIgnoreCase("using")) break;
            names.add(t);
        }
        List<EstimatesStore.StoredModel> models;
        if (names.isEmpty()) {
            models = store.list();
            if (models.isEmpty()) {
                RegressionResult last = context.getLastRegressionResult();
                if (last == null) {
                    context.error("no stored estimates; use \"estimates store name\" first\nr(301);");
                    return;
                }
                models = new ArrayList<>();
                models.add(new EstimatesStore.StoredModel("active", last, ""));
            }
        } else {
            try {
                models = store.resolve(names);
            } catch (IllegalArgumentException e) {
                context.error(e.getMessage());
                return;
            }
        }
        EsttabFormatter.Options opts = esttabOptions(cmd, r);
        List<List<String>> grid = esttabGrid(models, opts);
        File target = resolve(fname, context, null);
        if (target.exists() && !r.has("replace")) {
            context.error("file " + target.getName() + " already exists; specify replace\nr(602);");
            return;
        }
        String content = lower(fname).endsWith(".rtf") ? toRtf(grid, opts) : toHtml(grid, opts);
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(target), StandardCharsets.UTF_8)) {
            w.write(content);
        }
        context.log("(output written to " + target.getName() + ")");
    }

    private static EsttabFormatter.Options esttabOptions(ParsedCommand cmd, Raw r) {
        EsttabFormatter.Options opts = new EsttabFormatter.Options();
        if (r.has("t") || r.has("tstat")) opts.uncertainty = EsttabFormatter.Uncertainty.T_STATISTIC;
        else if (r.has("p") || r.has("pvalue")) opts.uncertainty = EsttabFormatter.Uncertainty.P_VALUE;
        opts.stars = !r.has("nostar");
        String b = r.value("b");
        if (b != null) {
            try {
                opts.decimals = Math.max(0, Math.min(8, Integer.parseInt(b.trim())));
            } catch (NumberFormatException ignored) {
                // keep default
            }
        }
        String title = r.value("title");
        if (title != null) opts.title = unquote(title);
        String mt = r.value("mtitles");
        if (mt != null) {
            for (String h : tokenize(mt)) opts.customHeaders.add(unquote(h));
        }
        return opts;
    }

    /**
     * The comparison table as a grid (header row first), derived from the CSV rendering so
     * every output format shows exactly the same numbers.
     */
    static List<List<String>> esttabGrid(List<EstimatesStore.StoredModel> models, EsttabFormatter.Options opts) {
        String csv = EsttabFormatter.formatCsv(models, opts);
        List<List<String>> grid = new ArrayList<>();
        for (String line : csv.split("\n")) {
            if (line.isEmpty()) continue;
            List<String> cells = splitCsv(line);
            String head = cells.get(0);
            if (grid.isEmpty()) {
                cells.set(0, "");
            } else if (head.equals("depvar")) {
                cells.set(0, "");
            } else if (head.endsWith("_se") && grid.size() > 2) {
                cells.set(0, "");
                for (int i = 1; i < cells.size(); i++) {
                    if (!cells.get(i).isEmpty()) cells.set(i, "(" + cells.get(i) + ")");
                }
            } else if (head.equals("r2")) {
                cells.set(0, "R-sq");
                boolean any = false;
                for (int i = 1; i < cells.size(); i++) any |= !cells.get(i).isEmpty();
                if (!any) continue;
            }
            grid.add(cells);
        }
        return grid;
    }

    private static String legend(EsttabFormatter.Options opts) {
        String what;
        switch (opts.uncertainty) {
            case T_STATISTIC: what = "t statistics"; break;
            case P_VALUE: what = "p-values"; break;
            default: what = "Standard errors";
        }
        String s = what + " in parentheses";
        if (opts.stars) s += "; * p<0.05, ** p<0.01, *** p<0.001";
        return s;
    }

    static String toHtml(List<List<String>> grid, EsttabFormatter.Options opts) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"><title>")
                .append(XlsxIO.xml(opts.title.isEmpty() ? "esttab" : opts.title)).append("</title>\n")
                .append("<style>table{border-collapse:collapse;font-family:serif}td,th{padding:2px 10px;text-align:center}")
                .append("td:first-child{text-align:left}thead tr:first-child th{border-top:2px solid #000}")
                .append("thead tr:last-child th{border-bottom:1px solid #000}tfoot td{border-top:1px solid #000}")
                .append("tfoot tr:last-child td{border-bottom:2px solid #000}</style></head><body>\n<table>\n");
        if (!opts.title.isEmpty()) sb.append("<caption>").append(XlsxIO.xml(opts.title)).append("</caption>\n");
        int stats = statsStart(grid);
        sb.append("<thead>\n");
        for (int r = 0; r < Math.min(2, grid.size()); r++) htmlRow(sb, grid.get(r), "th");
        sb.append("</thead>\n<tbody>\n");
        for (int r = 2; r < stats; r++) htmlRow(sb, grid.get(r), "td");
        sb.append("</tbody>\n<tfoot>\n");
        for (int r = stats; r < grid.size(); r++) htmlRow(sb, grid.get(r), "td");
        sb.append("</tfoot>\n</table>\n<p><small>").append(XlsxIO.xml(legend(opts))).append("</small></p>\n</body></html>\n");
        return sb.toString();
    }

    private static int statsStart(List<List<String>> grid) {
        for (int r = 2; r < grid.size(); r++) {
            String h = grid.get(r).get(0);
            if (h.equals("N")) return r;
        }
        return grid.size();
    }

    private static void htmlRow(StringBuilder sb, List<String> cells, String tag) {
        sb.append("<tr>");
        for (String c : cells) sb.append('<').append(tag).append('>').append(XlsxIO.xml(c)).append("</").append(tag).append('>');
        sb.append("</tr>\n");
    }

    static String toRtf(List<List<String>> grid, EsttabFormatter.Options opts) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\\rtf1\\ansi\\deff0 {\\fonttbl{\\f0 Times New Roman;}}\n\\f0\\fs20\n");
        if (!opts.title.isEmpty()) sb.append("{\\pard\\qc\\b ").append(rtf(opts.title)).append("\\par}\n");
        int cols = 0;
        for (List<String> row : grid) cols = Math.max(cols, row.size());
        int stats = statsStart(grid);
        for (int r = 0; r < grid.size(); r++) {
            String top = (r == 0) ? "\\clbrdrt\\brdrdb" : (r == 2 || r == stats) ? "\\clbrdrt\\brdrs" : "";
            String bottom = (r == grid.size() - 1) ? "\\clbrdrb\\brdrdb" : "";
            sb.append("\\trowd\\trgaph108");
            for (int c = 0; c < cols; c++) {
                sb.append(top).append(bottom).append("\\cellx").append(c == 0 ? 2200 : 2200 + c * 1500);
            }
            sb.append('\n');
            List<String> row = grid.get(r);
            for (int c = 0; c < cols; c++) {
                String v = c < row.size() ? row.get(c) : "";
                sb.append("\\pard\\intbl").append(c == 0 ? "\\ql " : "\\qc ").append(rtf(v)).append("\\cell\n");
            }
            sb.append("\\row\n");
        }
        sb.append("{\\pard\\fs16 ").append(rtf(legend(opts))).append("\\par}\n}\n");
        return sb.toString();
    }

    private static String rtf(String s) {
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (ch == '\\' || ch == '{' || ch == '}') sb.append('\\').append(ch);
            else if (ch > 127) sb.append("\\u").append((int) (short) ch).append('?');
            else sb.append(ch);
        }
        return sb.toString();
    }

    // =====================================================================
    // putdocx
    // =====================================================================

    private static void putdocx(Raw r, String raw, ExecutionContext context) throws Exception {
        if (r.tokens.isEmpty()) {
            context.error("syntax: putdocx begin|paragraph|text|table|save|clear|describe\nr(198);");
            return;
        }
        String sub = lower(r.tokens.get(0));
        DocxWriter doc = DOCS.get(context);
        if (!sub.equals("begin") && !sub.equals("clear") && doc == null) {
            context.error("document not created; use putdocx begin first\nr(198);");
            return;
        }
        switch (sub) {
            case "begin":
                if (doc != null) {
                    context.error("document already open in memory; use putdocx clear or putdocx save\nr(110);");
                    return;
                }
                DOCS.put(context, new DocxWriter());
                return;
            case "clear":
                DOCS.remove(context);
                return;
            case "describe":
                context.log("(document in memory: " + doc.blockCount() + " block" + (doc.blockCount() == 1 ? "" : "s") + ")");
                return;
            case "paragraph": {
                String style = r.value("style");
                doc.paragraph(style == null ? null : unquote(style));
                String text = r.value("text"); // convenience: putdocx paragraph, text("...")
                if (text != null) doc.text(new DocxWriter.Run(unquote(text), false, false, false));
                return;
            }
            case "text": {
                int open = r.body.indexOf('(');
                int close = r.body.lastIndexOf(')');
                if (open < 0 || close < open) {
                    context.error("syntax: putdocx text (\"text\") [, bold italic underline]\nr(198);");
                    return;
                }
                String inside = r.body.substring(open + 1, close).trim();
                StringBuilder text = new StringBuilder();
                for (String t : tokenize(inside)) text.append(unquote(t));
                doc.text(new DocxWriter.Run(text.toString(), r.has("bold"), r.has("italic"), r.has("underline")));
                return;
            }
            case "table": {
                int eq = r.body.indexOf('=');
                if (eq < 0) {
                    context.error("syntax: putdocx table tablename = etable | data(varlist)\nr(198);");
                    return;
                }
                String spec = r.body.substring(eq + 1).trim();
                List<List<String>> grid;
                if (lower(spec).startsWith("etable")) {
                    RegressionResult res = context.getLastRegressionResult();
                    if (res == null) {
                        context.error("last estimates not found\nr(301);");
                        return;
                    }
                    grid = etable(res);
                } else if (lower(spec).startsWith("data")) {
                    int o = spec.indexOf('('), c = spec.lastIndexOf(')');
                    DataFrame df = context.getActiveDataFrame();
                    if (o < 0 || c < o || df == null) {
                        context.error("syntax: putdocx table tablename = data(varlist)\nr(198);");
                        return;
                    }
                    List<String> vars;
                    try {
                        vars = CommandSupport.expandVarList(tokenize(spec.substring(o + 1, c)), df);
                        CommandSupport.requireVars(df, vars);
                    } catch (IllegalArgumentException e) {
                        context.error(e.getMessage());
                        return;
                    }
                    grid = new ArrayList<>();
                    grid.add(new ArrayList<>(vars));
                    for (int i = 0; i < df.getRowCount(); i++) {
                        List<String> row = new ArrayList<>();
                        for (String v : vars) row.add(df.getColumn(v).getString(i));
                        grid.add(row);
                    }
                } else {
                    context.error("putdocx table: unknown content \"" + spec + "\"; use etable or data(varlist)\nr(198);");
                    return;
                }
                doc.table(grid);
                return;
            }
            case "save": {
                if (r.tokens.size() < 2) {
                    context.error("syntax: putdocx save filename [, replace]\nr(198);");
                    return;
                }
                File file = resolve(unquote(r.tokens.get(1)), context, ".docx");
                if (file.exists() && !r.has("replace")) {
                    context.error("file " + file.getAbsolutePath() + " already exists\nr(602);");
                    return;
                }
                doc.save(file);
                DOCS.remove(context);
                context.log("successfully created \"" + file.getAbsolutePath() + "\"");
                return;
            }
            default:
                context.error("putdocx " + sub + " not supported; use begin, paragraph, text, table, save, clear\nr(198);");
        }
    }

    /** Stata's etable layout: coefficient, std. err., t/z, P>|t|, 95% CI. */
    static List<List<String>> etable(RegressionResult res) {
        boolean z = res.getExtraStats() != null && res.getExtraStats().containsKey("ll")
                && !"ols".equalsIgnoreCase(res.getEstimatorKind());
        List<List<String>> grid = new ArrayList<>();
        List<String> head = new ArrayList<>();
        head.add(res.getDepVarName());
        head.add("Coefficient");
        head.add("Std. err.");
        head.add(z ? "z" : "t");
        head.add(z ? "P>|z|" : "P>|t|");
        head.add("[95% conf.");
        head.add("interval]");
        grid.add(head);
        List<String> names = new ArrayList<>(res.getIndepVarNames());
        if (res.hasConstant()) names.add("_cons");
        double[] b = res.getCoefficients();
        for (int i = 0; i < names.size() && i < b.length; i++) {
            List<String> row = new ArrayList<>();
            row.add(names.get(i));
            row.add(f(b[i]));
            row.add(f(res.getStdErrors()[i]));
            row.add(String.format(Locale.US, "%.2f", res.getTStats()[i]));
            row.add(String.format(Locale.US, "%.3f", res.getPValues()[i]));
            row.add(f(res.getCiLow()[i]));
            row.add(f(res.getCiHigh()[i]));
            grid.add(row);
        }
        return grid;
    }

    private static String f(double v) {
        if (Double.isNaN(v)) return ".";
        double a = Math.abs(v);
        if (a != 0 && (a >= 1e7 || a < 1e-4)) return String.format(Locale.US, "%.3e", v);
        return String.format(Locale.US, "%.7g", v).replaceAll("(\\.\\d*?)0+$", "$1").replaceAll("\\.$", "");
    }

    // =====================================================================
    // Raw command-line parsing
    // =====================================================================

    /** A command line split into body tokens (after the command name) and options. */
    static final class Raw {
        String body = "";
        final List<String> tokens = new ArrayList<>();
        final Map<String, String> options = new LinkedHashMap<>(); // name -> value (or "")

        static Raw parse(String raw) {
            Raw r = new Raw();
            String s = raw.trim();
            int sp = 0;
            while (sp < s.length() && !Character.isWhitespace(s.charAt(sp))) sp++;
            s = s.substring(sp).trim();
            int comma = topLevelComma(s);
            String opts = "";
            if (comma >= 0) {
                opts = s.substring(comma + 1);
                s = s.substring(0, comma);
            }
            r.body = s.trim();
            // Drop if/in qualifiers from the token list (the dispatcher's parser applies them).
            for (String t : tokenize(stripQualifiers(r.body))) r.tokens.add(t);
            for (String t : tokenize(opts)) {
                int p = t.indexOf('(');
                if (p > 0 && t.endsWith(")")) {
                    r.options.put(t.substring(0, p).toLowerCase(Locale.US), t.substring(p + 1, t.length() - 1).trim());
                } else {
                    r.options.put(t.toLowerCase(Locale.US), "");
                }
            }
            return r;
        }

        boolean has(String opt) {
            return options.containsKey(opt);
        }

        String value(String opt) {
            return options.get(opt);
        }
    }

    private static String stripQualifiers(String body) {
        boolean q = false;
        int depth = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '"') q = !q;
            else if (!q && c == '(') depth++;
            else if (!q && c == ')') depth--;
            else if (!q && depth == 0 && Character.isWhitespace(c)) {
                String rest = body.substring(i + 1);
                if (rest.matches("(?s)(if|in)\\s.*")) return body.substring(0, i);
            }
        }
        return body;
    }

    private static int topLevelComma(String s) {
        boolean q = false;
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') q = !q;
            else if (!q && c == '(') depth++;
            else if (!q && c == ')') depth--;
            else if (!q && depth == 0 && c == ',') return i;
        }
        return -1;
    }

    /** Whitespace tokenizer that keeps "quoted strings" and name(arguments) together. */
    static List<String> tokenize(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') q = !q;
            else if (!q && c == '(') depth++;
            else if (!q && c == ')') depth--;
            if (!q && depth == 0 && Character.isWhitespace(c)) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                continue;
            }
            cur.append(c);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static List<String> splitCsv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (q) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (c == '"') q = false;
                else cur.append(c);
            } else if (c == '"') q = true;
            else if (c == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else cur.append(c);
        }
        out.add(cur.toString());
        return out;
    }

    /** The filename of {@code import <fmt> [using] file}. */
    private static String fileArg(Raw r) {
        String f = fileAfterUsing(r);
        if (f != null) return f;
        return r.tokens.size() > 1 ? unquote(r.tokens.get(1)) : null;
    }

    private static String fileAfterUsing(Raw r) {
        int u = indexOf(r.tokens, "using");
        return u >= 0 && u + 1 < r.tokens.size() ? unquote(r.tokens.get(u + 1)) : null;
    }

    private static int indexOf(List<String> toks, String word) {
        for (int i = 0; i < toks.size(); i++) if (toks.get(i).equalsIgnoreCase(word)) return i;
        return -1;
    }

    private static File resolve(String name, ExecutionContext context, String defaultExt) {
        String n = unquote(name.trim());
        if (defaultExt != null && !new File(n).getName().contains(".")) n += defaultExt;
        File f = new File(n);
        return f.isAbsolute() ? f : new File(context.getWorkingDir(), n);
    }

    private static String baseName(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    static String unquote(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) return s.substring(1, s.length() - 1);
        if (s.length() >= 4 && s.startsWith("`\"") && s.endsWith("\"'")) return s.substring(2, s.length() - 2);
        return s;
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }
}
