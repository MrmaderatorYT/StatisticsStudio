package com.ccs.statisticstudio.ui.autocomplete;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * IDE-style assistance for one command line: the completion list, the gray inline
 * parameter hint after the caret and the parameter info of the command being typed.
 *
 * <p>Everything here works on a plain string and a caret offset, so the console input
 * and the do-file editor share it, and it can be tested without Android. What the
 * session knows (variables, files, datasets) comes in through a {@link DataSource}.
 */
public final class AutocompleteEngine {

    public static final class VariableInfo {
        public final String name;
        public final String type;
        public final String label;

        public VariableInfo(String name, String type, String label) {
            this.name = name;
            this.type = type;
            this.label = label;
        }
    }

    public static final class DatasetInfo {
        public final String name;
        public final String description;

        public DatasetInfo(String name, String description) {
            this.name = name;
            this.description = description;
        }
    }

    public static final class FileInfo {
        public final String name;
        public final boolean directory;

        public FileInfo(String name, boolean directory) {
            this.name = name;
            this.directory = directory;
        }
    }

    /** What the session can offer as argument values. Every method may return an empty list. */
    public interface DataSource {
        default List<VariableInfo> variables() {
            return Collections.emptyList();
        }

        default List<DatasetInfo> datasets() {
            return Collections.emptyList();
        }

        /** Entries of a folder given relative to the working folder ({@code ""} for the folder itself). */
        default List<FileInfo> listFiles(String relativeDir) {
            return Collections.emptyList();
        }

        default List<String> projects() {
            return Collections.emptyList();
        }

        default List<String> estimates() {
            return Collections.emptyList();
        }

        default List<String> programs() {
            return Collections.emptyList();
        }
    }

    static final List<String> PLOT_TYPES = Arrays.asList(
            "scatter", "line", "connected", "lfit", "qfit", "lfitci", "qfitci", "area", "bar");
    static final List<String> WEIGHTS = Arrays.asList("fweight", "aweight", "pweight", "iweight");
    static final List<String> EGEN_FUNCTIONS = Arrays.asList(
            "mean", "sum", "total", "max", "min", "sd", "count", "median", "iqr", "pctile", "mad",
            "std", "rank", "group", "tag", "seq", "rowtotal", "rowmean", "rowmax", "rowmin",
            "rowsd", "rowmiss", "rownonmiss", "rowfirst", "rowlast");
    static final List<String> HELP_TOPICS = Collections.singletonList("shortcuts");

    private static final int MAX_ITEMS = 80;
    private static final int GHOST_OPTIONS = 4;

    private final CommandSignatures sigs;
    private final UsageTracker usage;
    private volatile DataSource source;
    private volatile boolean ukrainian;

    public AutocompleteEngine(CommandSignatures sigs, DataSource source, UsageTracker usage) {
        this.sigs = sigs;
        this.source = source != null ? source : new DataSource() {
        };
        this.usage = usage != null ? usage : new UsageTracker();
    }

    public void setUkrainian(boolean ukrainian) {
        this.ukrainian = ukrainian;
    }

    public void setDataSource(DataSource source) {
        if (source != null) this.source = source;
    }

    public UsageTracker usage() {
        return usage;
    }

    public CommandSignatures signatures() {
        return sigs;
    }

    public LineContext analyze(String line, int caret) {
        return LineAnalyzer.analyze(sigs, line, caret);
    }

    // ---- completion list ------------------------------------------------------------

    /** The completion rows for the word at the caret, best first. */
    public List<CompletionItem> complete(String line, int caret) {
        LineContext ctx = analyze(line, caret);
        Collector col = new Collector();
        switch (ctx.state) {
            case COMMAND_NAME:
                commandItems(ctx, col);
                break;
            case ARGUMENT:
            case QUOTED:
                slotItems(ctx, col);
                break;
            case OPTION_NAME:
                optionItems(ctx, col);
                break;
            case OPTION_ARG:
                optionArgItems(ctx, col);
                break;
            default:
                break;
        }
        return col.sorted();
    }

    /**
     * True when the list should open by itself after the last edit: while a word is being
     * typed, and right after the character that starts a slot filled from a closed list
     * ({@code sysuse }, {@code cd }, a comma, {@code vce(}).
     */
    public boolean shouldAutoPopup(String line, int caret) {
        LineContext ctx = analyze(line, caret);
        switch (ctx.state) {
            case NONE:
                return false;
            case COMMAND_NAME:
                return !ctx.partial.isEmpty();
            default:
                break;
        }
        if (!ctx.partial.isEmpty()) return true;
        switch (ctx.state) {
            case OPTION_NAME:
                return lastNonSpace(line, caret) == ',';
            case OPTION_ARG:
                return ctx.slotKind == ParamKind.CHOICE
                        || (ctx.slotKind != null && ctx.slotKind.takesVariables());
            case QUOTED:
                return ctx.slotKind == ParamKind.FILE_PATH || ctx.slotKind == ParamKind.FOLDER;
            case ARGUMENT:
                if (ctx.slotKind == ParamKind.WEIGHT || ctx.slotKind == ParamKind.PLOT) return true;
                if (ctx.inParen) return caret > 0 && line.charAt(caret - 1) == '(';
                if (ctx.inIf || ctx.currentParam == null) return false;
                return ctx.currentParam.kind.isClosedSet()
                        && !(ctx.currentParam.kind == ParamKind.KEYWORD && ctx.currentParam.optional);
            default:
                return false;
        }
    }

    private void commandItems(LineContext ctx, Collector col) {
        String partial = ctx.partial;
        boolean restEmpty = ctx.line.substring(ctx.replaceEnd).trim().isEmpty();
        int k = 0;
        for (CommandSignatures.Command c : sigs.all()) {
            k++;
            FuzzyMatcher.Match m = FuzzyMatcher.match(partial, c.name);
            for (String a : c.aliases()) {
                FuzzyMatcher.Match am = FuzzyMatcher.match(partial, a);
                if (am != null && am.quality >= FuzzyMatcher.PREFIX && (m == null || am.quality > m.quality)) {
                    m = new FuzzyMatcher.Match(am.quality, new int[0]);
                }
            }
            if (m == null) continue;
            double u = usage.score("cmd:" + c.name);
            List<Signature> variants = c.variants();
            for (int vi = 0; vi < variants.size(); vi++) {
                Signature v = variants.get(vi);
                Snippet s = snippet(c.name, v, restEmpty);
                col.add(new CompletionItem(CompletionItem.Kind.COMMAND, c.name, v.tail(), null, c.category,
                        c.description(ukrainian), m.indices, ctx.replaceStart, ctx.replaceEnd,
                        s.text, s.caret, "cmd:" + c.name, m.quality, u, k * 16 + vi));
            }
        }
        int p = 0;
        for (String prog : source.programs()) {
            FuzzyMatcher.Match m = FuzzyMatcher.match(partial, prog);
            if (m == null || sigs.find(prog) != null) continue;
            String insert = prog + (restEmpty ? " " : "");
            col.add(new CompletionItem(CompletionItem.Kind.COMMAND, prog, "", null, CommandSignatures.Category.PROGRAMMING,
                    null, m.indices, ctx.replaceStart, ctx.replaceEnd, insert, insert.length(),
                    "cmd:" + prog, m.quality, usage.score("cmd:" + prog), 100000 + p++));
        }
    }

    private void slotItems(LineContext ctx, Collector col) {
        ParamKind kind = ctx.slotKind;
        if (ctx.state == LineContext.State.QUOTED) {
            if (kind == ParamKind.FILE_PATH || kind == ParamKind.FOLDER) fileItems(ctx, col, kind == ParamKind.FOLDER);
            return;
        }
        if (kind == null) return;
        if (kind == ParamKind.EXPRESSION || kind == ParamKind.WEIGHT || ctx.inParen || ctx.inIf
                || ctx.slotParams.isEmpty() || (ctx.currentParam != null && ctx.currentParam.kind == ParamKind.WEIGHT)) {
            addSlotKind(ctx, col, kind, ctx.currentParam, 0);
            return;
        }
        Set<ParamKind> seen = new HashSet<>();
        int order = 0;
        for (Param p : ctx.slotParams) {
            // Literal slots each contribute their own word; other kinds only once.
            if (p.kind != ParamKind.KEYWORD && p.kind != ParamKind.CHOICE && !seen.add(p.kind)) continue;
            addSlotKind(ctx, col, p.kind, p, order);
            order += 1000;
        }
    }

    private void addSlotKind(LineContext ctx, Collector col, ParamKind kind, Param param, int base) {
        boolean atEnd = ctx.replaceEnd >= ctx.line.length();
        switch (kind) {
            case VARNAME:
            case VARLIST:
                variableItems(ctx, col, atEnd && !ctx.inParen && !ctx.inIf, base);
                break;
            case EXPRESSION:
            case IF:
                if (kind == ParamKind.IF && !ctx.inIf) {
                    keywordItem(ctx, col, "if", atEnd, base);
                } else {
                    variableItems(ctx, col, false, base);
                }
                break;
            case IN:
                if (!ctx.inIf && ctx.slotKind != ParamKind.IN) keywordItem(ctx, col, "in", atEnd, base);
                break;
            case KEYWORD:
                if (param != null && !param.literal().equals("{") || ctx.partial.equals("{")) {
                    keywordItem(ctx, col, param == null ? "" : param.literal(), atEnd, base);
                }
                break;
            case CHOICE:
                if (param != null) {
                    int i = 0;
                    for (String c : param.choices) {
                        valueItem(ctx, col, CompletionItem.Kind.VALUE, c, "", null, c + (atEnd ? " " : ""), base + i++);
                    }
                }
                break;
            case WEIGHT: {
                int i = 0;
                for (String w : WEIGHTS) {
                    valueItem(ctx, col, CompletionItem.Kind.KEYWORD, w, "= varname", null, w + " = ", base + i++);
                }
                break;
            }
            case DATASET: {
                int i = 0;
                for (DatasetInfo d : source.datasets()) {
                    valueItem(ctx, col, CompletionItem.Kind.DATASET, d.name, d.description, null, d.name, base + i++);
                }
                break;
            }
            case FILE_PATH:
            case FOLDER:
                fileItems(ctx, col, kind == ParamKind.FOLDER);
                break;
            case COMMAND: {
                int i = 0;
                for (CommandSignatures.Command c : sigs.all()) {
                    valueItem(ctx, col, CompletionItem.Kind.COMMAND, c.name, c.description(ukrainian), null,
                            c.name, base + i++);
                }
                if (ctx.command != null && ctx.command.name.equals("help")) {
                    for (String t : HELP_TOPICS) valueItem(ctx, col, CompletionItem.Kind.KEYWORD, t, "", null, t, base + i++);
                    for (String t : sigs.helpTopics()) {
                        valueItem(ctx, col, CompletionItem.Kind.KEYWORD, t, "", null, t, base + i++);
                    }
                }
                break;
            }
            case PROJECT: {
                int i = 0;
                for (String p : source.projects()) {
                    valueItem(ctx, col, CompletionItem.Kind.PROJECT, p, "", null, quoteIfNeeded(p, false), base + i++);
                }
                break;
            }
            case ESTIMATE: {
                int i = 0;
                for (String e : source.estimates()) {
                    valueItem(ctx, col, CompletionItem.Kind.ESTIMATE, e, "", null, e + (atEnd ? " " : ""), base + i++);
                }
                break;
            }
            case PLOT: {
                int i = 0;
                for (String p : PLOT_TYPES) {
                    valueItem(ctx, col, CompletionItem.Kind.PLOT, p, "yvar xvar", null, p + " ", base + i++);
                }
                break;
            }
            case FUNCTION: {
                int i = 0;
                for (String f : EGEN_FUNCTIONS) {
                    String insert = f + "()";
                    col.add(item(ctx, CompletionItem.Kind.FUNCTION, f, "(exp)", null, null, insert,
                            f.length() + 1, "fn:" + f, ctx.partial, base + i++));
                }
                break;
            }
            default:
                break;
        }
    }

    private void variableItems(LineContext ctx, Collector col, boolean addSpace, int base) {
        int i = 0;
        for (VariableInfo v : source.variables()) {
            String insert = v.name + (addSpace ? " " : "");
            col.add(item(ctx, CompletionItem.Kind.VARIABLE, v.name, v.label, v.type, null, insert,
                    insert.length(), "var:" + v.name, ctx.partial, base + i++));
        }
    }

    private void keywordItem(LineContext ctx, Collector col, String word, boolean atEnd, int order) {
        if (word.isEmpty()) return;
        valueItem(ctx, col, CompletionItem.Kind.KEYWORD, word, "", null, word + (atEnd ? " " : ""), order);
    }

    private void valueItem(LineContext ctx, Collector col, CompletionItem.Kind kind, String label, String tail,
                           String type, String insert, int order) {
        col.add(item(ctx, kind, label, tail, type, null, insert, insert.length(),
                kind.name().toLowerCase(Locale.ROOT) + ":" + label, ctx.partial, order));
    }

    private CompletionItem item(LineContext ctx, CompletionItem.Kind kind, String label, String tail, String type,
                                String doc, String insert, int caretOffset, String key, String pattern, int order) {
        return itemAt(ctx.replaceStart, ctx.replaceEnd, kind, label, tail, type, doc, insert, caretOffset, key,
                pattern, order);
    }

    private CompletionItem itemAt(int start, int end, CompletionItem.Kind kind, String label, String tail,
                                  String type, String doc, String insert, int caretOffset, String key,
                                  String pattern, int order) {
        FuzzyMatcher.Match m = FuzzyMatcher.match(pattern, label);
        if (m == null) return null;
        return new CompletionItem(kind, label, tail, type, null, doc, m.indices, start, end, insert,
                caretOffset, key, m.quality, usage.score(key), order);
    }

    private void fileItems(LineContext ctx, Collector col, boolean foldersOnly) {
        CommandSignatures.Command cmd = ctx.command;
        boolean inQuote = ctx.inQuote();
        String part = ctx.partial;
        int slash = part.lastIndexOf('/');
        String dirPrefix = slash >= 0 ? part.substring(0, slash + 1) : "";
        String namePart = part.substring(slash + 1);
        boolean quotedParam = ctx.currentParam != null && ctx.currentParam.quoted;
        List<String> exts = cmd == null ? Collections.<String>emptyList() : cmd.fileExtensions(ctx.variant());

        int order = 0;
        for (FileInfo f : source.listFiles(dirPrefix)) {
            if (f.name.startsWith(".")) continue;
            if (foldersOnly && !f.directory) continue;
            if (!foldersOnly && !f.directory && !extensionAllowed(f.name, exts)) continue;
            boolean descend = f.directory && !foldersOnly;
            int start;
            int end;
            String insert;
            if (inQuote) {
                start = ctx.replaceStart + slash + 1;
                if (descend) {
                    end = ctx.replaceEnd;
                    insert = f.name + "/";
                } else {
                    end = ctx.closingQuote >= 0 ? ctx.closingQuote + 1 : ctx.replaceEnd;
                    insert = f.name + "\"";
                }
            } else {
                start = ctx.replaceStart;
                end = ctx.replaceEnd;
                boolean q = quotedParam || f.name.indexOf(' ') >= 0 || dirPrefix.indexOf(' ') >= 0;
                String open = q ? "\"" : "";
                insert = descend ? open + dirPrefix + f.name + "/"
                        : open + dirPrefix + f.name + (q ? "\"" : "");
            }
            CompletionItem.Kind kind = f.directory ? CompletionItem.Kind.FOLDER : CompletionItem.Kind.FILE;
            col.add(itemAt(start, end, kind, f.name + (f.directory ? "/" : ""), dirPrefix, null, null, insert,
                    insert.length(), null, namePart, order++));
        }

        // cd also switches between projects.
        if (foldersOnly && cmd != null && cmd.name.equals("cd") && dirPrefix.isEmpty()) {
            for (String p : source.projects()) {
                String insert;
                int end;
                if (inQuote) {
                    insert = p + "\"";
                    end = ctx.closingQuote >= 0 ? ctx.closingQuote + 1 : ctx.replaceEnd;
                } else {
                    insert = quoteIfNeeded(p, quotedParam);
                    end = ctx.replaceEnd;
                }
                col.add(itemAt(ctx.replaceStart, end, CompletionItem.Kind.PROJECT, p, "", null, null, insert,
                        insert.length(), "project:" + p, namePart, 10000 + order++));
            }
        }
    }

    private void optionItems(LineContext ctx, Collector col) {
        Signature v = ctx.variant();
        List<OptionSpec> opts = v != null ? v.options : ctx.command.options();
        int order = 0;
        for (OptionSpec o : opts) {
            order++;
            if (ctx.usedOptions.contains(o.name.toLowerCase(Locale.ROOT))) continue;
            boolean parens = o.hasArgument() && !o.argOptional;
            String insert = parens ? o.name + "()" : o.name;
            int caret = parens ? o.name.length() + 1 : insert.length();
            CompletionItem it = itemAt(ctx.replaceStart, ctx.replaceEnd, CompletionItem.Kind.OPTION, o.name, o.tail(),
                    null, o.description(ukrainian), insert, caret, "opt:" + ctx.command.name + ":" + o.name, ctx.partial, order);
            col.add(it);
        }
    }

    private void optionArgItems(LineContext ctx, Collector col) {
        OptionSpec o = ctx.option;
        if (o == null || ctx.slotKind == null) return;
        if (ctx.slotKind == ParamKind.CHOICE) {
            int i = 0;
            for (OptionSpec.Choice c : o.choices) {
                String insert = c.value + (c.followKind != null ? " " : "");
                col.add(item(ctx, CompletionItem.Kind.VALUE, c.value, c.followText == null ? "" : c.followText,
                        null, null, insert, insert.length(), "value:" + o.name + ":" + c.value, ctx.partial, i++));
            }
        } else if (ctx.slotKind.takesVariables()) {
            variableItems(ctx, col, false, 0);
        }
    }

    // ---- inline hint ----------------------------------------------------------------

    /**
     * The gray hint to draw after the caret, or null. Shown only with the caret at the end
     * of the line, where it cannot cover typed text.
     */
    public GhostHint ghost(String line, int caret) {
        if (line == null || caret != line.length()) return null;
        LineContext ctx = analyze(line, caret);
        switch (ctx.state) {
            case COMMAND_NAME:
                return commandGhost(ctx);
            case ARGUMENT:
                return argumentGhost(ctx);
            case QUOTED:
                return quotedGhost(ctx);
            case OPTION_NAME:
                return optionGhost(ctx);
            default:
                return null;
        }
    }

    private GhostHint commandGhost(LineContext ctx) {
        String partial = ctx.partial;
        if (partial.isEmpty()) {
            if (!ctx.afterPrefix) return null;
            return new GhostHint("command", 0, 7, null, true);
        }
        String lower = partial.toLowerCase(Locale.ROOT);
        CommandSignatures.Command best = null;
        String remainder = "";
        CommandSignatures.Command exact = sigs.find(lower);
        if (exact != null && (exact.name.equals(lower) || exact.aliases().contains(lower))) {
            best = exact;
        } else {
            double bestUse = -1;
            for (CommandSignatures.Command c : sigs.all()) {
                if (!c.name.startsWith(lower)) continue;
                double u = usage.score("cmd:" + c.name);
                if (u > bestUse) {
                    best = c;
                    bestUse = u;
                }
            }
            if (best == null) return null;
            remainder = best.name.substring(lower.length());
        }
        Signature v = best.variants().get(0);
        for (Signature s : best.variants()) {
            if (!s.params.isEmpty()) {
                v = s;
                break;
            }
        }
        String tail = v.tail();
        String gap = tail.isEmpty() || tail.startsWith(",") ? "" : " ";
        String text = remainder + gap + tail;
        if (text.isEmpty()) return null;
        Snippet s = snippet("", v, true);
        String insert = remainder + s.text;
        int hlStart = -1;
        int hlEnd = -1;
        if (!v.params.isEmpty()) {
            hlStart = remainder.length() + gap.length();
            hlEnd = hlStart + v.params.get(0).display().length();
        }
        Replacement r = new Replacement(ctx.caret, ctx.caret, insert, ctx.caret + remainder.length() + s.caret);
        return new GhostHint(text, hlStart, hlEnd, r, false, !remainder.isEmpty() || insert.indexOf('"') >= 0);
    }

    private GhostHint argumentGhost(LineContext ctx) {
        LineContext.VariantMatch m = ctx.best;
        if (m == null || ctx.inParen) return null;
        List<Param> params = m.signature.params;
        if (ctx.inIf) {
            int idx = LineContext.indexOfKind(m.signature, ParamKind.IF);
            String rest = m.signature.join(idx + 1);
            boolean justIf = ctx.partial.isEmpty() && lastToken(ctx).equals("if");
            String text = (justIf ? "exp" : "") + (rest.isEmpty() ? "" : (justIf ? " " : (ctx.partial.isEmpty() ? "" : " ")) + rest);
            if (text.isEmpty()) return null;
            return new GhostHint(text, justIf ? 0 : -1, justIf ? 3 : -1, null, false);
        }
        if (ctx.slotKind == ParamKind.WEIGHT || ctx.slotKind == ParamKind.IN
                || (ctx.currentParam != null && ctx.currentParam.kind == ParamKind.WEIGHT)) {
            return null;
        }
        boolean typing = !ctx.partial.isEmpty() || !ctx.partialPrefix.isEmpty();
        if (typing && !m.continuing() && ctx.partialPrefix.isEmpty() && m.current() < params.size()) {
            Param cur = params.get(m.current());
            if ((cur.kind == ParamKind.KEYWORD || cur.kind == ParamKind.CHOICE) && !cur.literal().equals("{")) {
                // A subcommand being typed: the rest of the word, then that variant's slots.
                String word = m.fits() ? cur.literalStartingWith(ctx.partial) : null;
                if (word == null && !cur.optional) return null;
                if (word != null) {
                    String remainder = word.substring(ctx.partial.length());
                    String rest = m.signature.join(m.current() + 1);
                    String text = remainder + (rest.isEmpty() ? "" : " " + rest);
                    if (text.trim().isEmpty()) return null;
                    int caret = ctx.caret;
                    Replacement r = new Replacement(caret, ctx.replaceEnd, remainder + " ", caret + remainder.length() + 1);
                    return new GhostHint(text, -1, -1, r, false, !remainder.isEmpty());
                }
            }
        }
        if (typing) {
            int from = m.continuing() ? m.next : m.current() + 1;
            String rest = m.signature.join(from);
            return rest.isEmpty() ? null : new GhostHint(" " + rest, -1, -1, null, false);
        }
        int from = m.continuing() ? m.next : m.current();
        if (from >= params.size()) return null;
        Param p = params.get(from);
        String head = p.display();
        if (!m.continuing() && (p.kind == ParamKind.KEYWORD || p.kind == ParamKind.CHOICE)) {
            Set<String> alternatives = new LinkedHashSet<>();
            for (LineContext.VariantMatch other : ctx.matches) {
                if (!other.fits() || other.current() >= other.signature.params.size()) continue;
                Param op = other.signature.params.get(other.current());
                if (op.kind == ParamKind.KEYWORD) alternatives.add(op.literal());
                else if (op.kind == ParamKind.CHOICE) alternatives.addAll(op.choices);
            }
            if (alternatives.size() > 1 && alternatives.size() <= 8) {
                head = "{" + String.join("|", alternatives) + "}";
            }
        }
        String rest = m.signature.join(from + 1);
        String text = head + (rest.isEmpty() ? "" : (rest.startsWith(",") ? "" : " ") + rest);
        boolean highlight = !m.continuing();
        GhostHint accept = acceptFor(ctx, p);
        return new GhostHint(text, highlight ? 0 : -1, highlight ? head.length() : -1,
                accept.accept, accept.openPopup, accept.completesWord);
    }

    private GhostHint acceptFor(LineContext ctx, Param p) {
        int caret = ctx.caret;
        if (p.quoted) {
            return new GhostHint("", -1, -1, new Replacement(caret, caret, "\"\"", caret + 1), true, true);
        }
        switch (p.kind) {
            case KEYWORD:
                if (p.literal().equals("{")) return new GhostHint("", -1, -1, new Replacement(caret, caret, "{", caret + 1), false);
                return new GhostHint("", -1, -1, new Replacement(caret, caret, p.literal() + " ",
                        caret + p.literal().length() + 1), true);
            case ASSIGN:
                return new GhostHint("", -1, -1, new Replacement(caret, caret, "= ", caret + 2), false);
            case IF:
                return new GhostHint("", -1, -1, new Replacement(caret, caret, "if ", caret + 3), false);
            case IN:
                return new GhostHint("", -1, -1, new Replacement(caret, caret, "in ", caret + 3), false);
            case WEIGHT:
                return new GhostHint("", -1, -1, new Replacement(caret, caret, "[fweight = ]",
                        caret + "[fweight = ".length()), true);
            case OPTIONS: {
                int start = caret;
                while (start > 0 && ctx.line.charAt(start - 1) == ' ') start--;
                return new GhostHint("", -1, -1, new Replacement(start, caret, ", ", start + 2), true);
            }
            default:
                boolean list = p.kind.isClosedSet() || p.kind.takesVariables();
                return new GhostHint("", -1, -1, null, list);
        }
    }

    private GhostHint quotedGhost(LineContext ctx) {
        if (ctx.closingQuote >= 0) return null;
        int caret = ctx.caret;
        Replacement close = new Replacement(caret, caret, "\"", caret + 1);
        if (ctx.partial.isEmpty() && ctx.currentParam != null && ctx.option == null) {
            String ph = ctx.currentParam.placeholder();
            boolean list = ctx.slotKind == ParamKind.FILE_PATH || ctx.slotKind == ParamKind.FOLDER;
            return new GhostHint(ph + "\"", 0, ph.length(), list ? null : close, list, true);
        }
        return new GhostHint("\"", -1, -1, close, false, true);
    }

    private GhostHint optionGhost(LineContext ctx) {
        Signature v = ctx.variant();
        List<OptionSpec> opts = v != null ? v.options : ctx.command.options();
        if (ctx.partial.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            int shown = 0;
            int left = 0;
            for (OptionSpec o : opts) {
                if (ctx.usedOptions.contains(o.name.toLowerCase(Locale.ROOT))) continue;
                if (shown < GHOST_OPTIONS) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(o.display());
                    shown++;
                } else {
                    left++;
                }
            }
            if (sb.length() == 0) return null;
            if (left > 0) sb.append(" \u2026");
            return new GhostHint(sb.toString(), -1, -1, null, true);
        }
        String lower = ctx.partial.toLowerCase(Locale.ROOT);
        for (OptionSpec o : opts) {
            if (!o.name.startsWith(lower) || ctx.usedOptions.contains(o.name)) continue;
            String remainder = o.name.substring(lower.length());
            boolean parens = o.hasArgument() && !o.argOptional;
            String text = remainder + o.tail();
            if (text.isEmpty()) return null;
            String insert = remainder + (parens ? "()" : "");
            int caret = ctx.caret + remainder.length() + (parens ? 1 : 0);
            return new GhostHint(text, -1, -1, new Replacement(ctx.caret, ctx.caret, insert, caret), parens,
                    !remainder.isEmpty());
        }
        return null;
    }

    // ---- parameter info -------------------------------------------------------------

    /** All variants of the command at the caret with the current slot marked, or null. */
    public ParameterInfo parameterInfo(String line, int caret) {
        LineContext ctx = analyze(line, caret);
        CommandSignatures.Command c = ctx.command;
        boolean naming = false;
        if (c == null && ctx.state == LineContext.State.COMMAND_NAME && !ctx.partial.isEmpty()) {
            c = sigs.find(ctx.partial);
            naming = true;
        }
        if (c == null) return null;
        List<ParameterInfo.Line> lines = new ArrayList<>();
        boolean options = ctx.state == LineContext.State.OPTION_NAME || ctx.state == LineContext.State.OPTION_ARG
                || (ctx.state == LineContext.State.QUOTED && ctx.option != null);
        List<Signature> variants = c.variants();
        for (int i = 0; i < variants.size(); i++) {
            Signature s = variants.get(i);
            LineContext.VariantMatch m = naming || i >= ctx.matches.size() ? null : ctx.matches.get(i);
            int idx = -1;
            if (m != null && m.fits()) {
                if (options) idx = s.optionsIndex();
                else if (ctx.inIf) idx = LineContext.indexOfKind(s, ParamKind.IF);
                else idx = m.current();
            }
            int[] seg = s.segmentInFull(idx);
            lines.add(new ParameterInfo.Line(s.full(), seg == null ? -1 : seg[0], seg == null ? -1 : seg[1],
                    m == null || m.fits()));
        }
        String note = null;
        if (ctx.option != null) {
            String doc = ctx.option.description(ukrainian);
            note = ctx.option.display() + (doc != null ? " \u2014 " + doc : "");
        }
        return new ParameterInfo(lines, c.description(ukrainian), note);
    }

    // ---- usage ----------------------------------------------------------------------

    public void recordUse(CompletionItem item) {
        if (item != null && item.usageKey != null) usage.record(item.usageKey);
    }

    /** Remembers the command of a line that was run, so it ranks higher next time. */
    public void recordCommandLine(String line) {
        if (line == null) return;
        LineContext ctx = analyze(line, line.length());
        if (ctx.command != null) usage.record("cmd:" + ctx.command.name);
        if (ctx.prefixCommand != null) usage.record("cmd:" + ctx.prefixCommand.name);
    }

    // ---- helpers --------------------------------------------------------------------

    private static final class Snippet {
        final String text;
        final int caret;

        Snippet(String text, int caret) {
            this.text = text;
            this.caret = caret;
        }
    }

    /**
     * What choosing a variant inserts: the name, the leading keywords and, when the first
     * real slot is quoted, a pair of quotes with the caret between them, the way an IDE
     * inserts {@code ()} for a method that takes arguments.
     */
    private static Snippet snippet(String name, Signature v, boolean full) {
        if (!full || v.params.isEmpty()) return new Snippet(name, name.length());
        StringBuilder sb = new StringBuilder(name).append(' ');
        int i = 0;
        List<Param> ps = v.params;
        while (i < ps.size() && ps.get(i).kind == ParamKind.KEYWORD && !ps.get(i).optional
                && !ps.get(i).literal().equals("{")) {
            sb.append(ps.get(i).literal()).append(' ');
            i++;
        }
        int caret = sb.length();
        if (i < ps.size() && ps.get(i).quoted && !ps.get(i).optional) {
            sb.append("\"\"");
            caret = sb.length() - 1;
        }
        return new Snippet(sb.toString(), caret);
    }

    private static String quoteIfNeeded(String value, boolean force) {
        return force || value.indexOf(' ') >= 0 ? "\"" + value + "\"" : value;
    }

    static boolean extensionAllowed(String name, List<String> exts) {
        if (exts == null || exts.isEmpty()) return true;
        int dot = name.lastIndexOf('.');
        if (dot < 0) return false;
        return exts.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private static char lastNonSpace(String line, int caret) {
        for (int i = caret - 1; i >= 0; i--) {
            if (!Character.isWhitespace(line.charAt(i))) return line.charAt(i);
        }
        return 0;
    }

    private static String lastToken(LineContext ctx) {
        return ctx.tokens.isEmpty() ? "" : ctx.tokens.get(ctx.tokens.size() - 1);
    }

    /** Gathers rows, drops duplicates and sorts: match quality, then use, then table order. */
    private static final class Collector {
        private final List<CompletionItem> items = new ArrayList<>();
        private final Set<String> keys = new HashSet<>();

        void add(CompletionItem item) {
            if (item == null) return;
            String key = item.kind + "\u0000" + item.label + "\u0000" + item.tail;
            if (keys.add(key)) items.add(item);
        }

        List<CompletionItem> sorted() {
            items.sort((a, b) -> {
                if (a.quality != b.quality) return Integer.compare(b.quality, a.quality);
                if (a.usage != b.usage) return Double.compare(b.usage, a.usage);
                return Integer.compare(a.order, b.order);
            });
            return items.size() > MAX_ITEMS ? new ArrayList<>(items.subList(0, MAX_ITEMS)) : items;
        }
    }
}
