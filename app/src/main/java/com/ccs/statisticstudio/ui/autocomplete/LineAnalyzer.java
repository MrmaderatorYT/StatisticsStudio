package com.ccs.statisticstudio.ui.autocomplete;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reads one command line up to the caret and works out what is being typed there.
 *
 * <p>The line is scanned the way the parser will later read it: prefixes ({@code quietly},
 * {@code capture}, {@code by g:}) are stepped over, quotes and parentheses keep their
 * contents together, the first top-level comma starts the options and a bracket opens a
 * weight clause. The positional arguments typed so far are then matched against each
 * variant of the command to find the slot the caret is in.
 */
public final class LineAnalyzer {

    private static final Set<String> PREFIXES = new HashSet<>(Arrays.asList("quietly", "capture", "noisily"));
    /** Prefixes that end with a colon: {@code by g:}, {@code bootstrap r(mean), reps(50):}. */
    private static final Set<String> COLON_PREFIXES = new HashSet<>(Arrays.asList(
            "by", "bysort", "bootstrap", "jackknife"));

    private LineAnalyzer() {
    }

    public static LineContext analyze(CommandSignatures sigs, String line, int caret) {
        if (line == null) line = "";
        caret = Math.max(0, Math.min(caret, line.length()));
        LineContext ctx = new LineContext(line, caret);
        String before = line.substring(0, caret);

        int pos = skipWs(before, 0);
        if (pos < before.length() && before.charAt(pos) == '.'
                && (pos + 1 == before.length() || Character.isWhitespace(before.charAt(pos + 1)))) {
            pos = skipWs(before, pos + 1);
        }
        if (before.startsWith("*", pos) || before.startsWith("//", pos) || before.startsWith("/*", pos)
                || hasLineComment(before, pos)) {
            return ctx;
        }

        while (true) {
            if (pos >= before.length()) {
                ctx.state = LineContext.State.COMMAND_NAME;
                ctx.commandStart = pos;
                ctx.replaceStart = pos;
                ctx.replaceEnd = identEnd(line, pos);
                return ctx;
            }
            int wEnd = identEnd(before, pos);
            if (wEnd == pos) return ctx;
            String word = before.substring(pos, wEnd);
            if (wEnd == before.length()) {
                ctx.state = LineContext.State.COMMAND_NAME;
                ctx.partial = word;
                ctx.commandStart = pos;
                ctx.replaceStart = pos;
                ctx.replaceEnd = identEnd(line, pos);
                return ctx;
            }
            CommandSignatures.Command c = sigs.find(word);
            if (c != null && PREFIXES.contains(c.name)) {
                ctx.prefixCommand = c;
                ctx.afterPrefix = true;
                pos = skipWs(before, wEnd);
                if (pos < before.length() && before.charAt(pos) == ':') pos = skipWs(before, pos + 1);
                continue;
            }
            if (c != null && COLON_PREFIXES.contains(c.name)) {
                int colon = topLevelIndexOf(before, ':', wEnd);
                if (colon >= 0) {
                    ctx.prefixCommand = c;
                    ctx.afterPrefix = true;
                    pos = skipWs(before, colon + 1);
                    continue;
                }
            }
            ctx.commandWord = word;
            ctx.commandStart = pos;
            ctx.command = c;
            if (c != null) analyzeArguments(ctx, before, wEnd);
            return ctx;
        }
    }

    // ---- arguments ------------------------------------------------------------------

    private static void analyzeArguments(LineContext ctx, String before, int argsStart) {
        int n = before.length();
        boolean inQuote = false;
        int quoteStart = -1;
        Deque<Integer> parens = new ArrayDeque<>();
        int bracketOpen = -1;
        int comma = -1;
        List<int[]> tokens = new ArrayList<>();
        List<int[]> optTokens = new ArrayList<>();
        int tokStart = -1;

        for (int i = argsStart; i < n; i++) {
            char ch = before.charAt(i);
            if (inQuote) {
                if (ch == '"') inQuote = false;
                continue;
            }
            if (ch == '"') {
                inQuote = true;
                quoteStart = i;
                if (tokStart < 0) tokStart = i;
                continue;
            }
            if (ch == '(') {
                parens.push(i);
                if (tokStart < 0) tokStart = i;
                continue;
            }
            if (ch == ')') {
                if (!parens.isEmpty()) parens.pop();
                continue;
            }
            if (!parens.isEmpty()) continue;
            if (ch == '[' && comma < 0) {
                tokStart = close(tokens, optTokens, comma, tokStart, i);
                bracketOpen = i;
                continue;
            }
            if (ch == ']' && bracketOpen >= 0) {
                bracketOpen = -1;
                tokStart = -1;
                continue;
            }
            if (bracketOpen >= 0) continue;
            if (ch == ',') {
                tokStart = close(tokens, optTokens, comma, tokStart, i);
                if (comma < 0) comma = i;
                continue;
            }
            if (Character.isWhitespace(ch)) {
                tokStart = close(tokens, optTokens, comma, tokStart, i);
                continue;
            }
            if (ch == '=' && comma < 0 && !isOperator(before, i)) {
                tokStart = close(tokens, optTokens, comma, tokStart, i);
                tokens.add(new int[]{i, i + 1});
                continue;
            }
            if (tokStart < 0) tokStart = i;
        }

        String partialTok = tokStart >= 0 ? before.substring(tokStart) : "";
        int positionalEnd = comma >= 0 ? comma : n;
        for (int[] t : tokens) {
            if (t[0] < positionalEnd) ctx.tokens.add(before.substring(t[0], t[1]));
        }
        if (inQuote && comma >= 0 && quoteStart > comma) {
            // A quoted option argument: title("...").
            ctx.state = LineContext.State.QUOTED;
            ctx.slotKind = ParamKind.TEXT;
            setQuote(ctx, quoteStart);
            int q = hasQualifiers(ctx.command) ? qualifierIndex(ctx.tokens) : -1;
            matchVariants(ctx, q < 0 ? ctx.tokens : ctx.tokens.subList(0, q));
            ctx.option = optionBefore(ctx, before, parens.isEmpty() ? -1 : parens.peekLast());
            return;
        }

        boolean qualifiers = hasQualifiers(ctx.command);
        int qualifier = qualifiers ? qualifierIndex(ctx.tokens) : -1;
        List<String> positional = qualifier < 0 ? ctx.tokens : ctx.tokens.subList(0, qualifier);
        matchVariants(ctx, positional);
        if (!inQuote && comma < 0 && qualifier < 0 && bracketOpen < 0 && parens.isEmpty()) {
            dropVariantsNotStartingWith(ctx, partialTok);
        }

        if (inQuote) {
            ctx.state = LineContext.State.QUOTED;
            setQuote(ctx, quoteStart);
            fillSlot(ctx);
            if (ctx.currentParam != null) ctx.slotKind = ctx.currentParam.kind;
            if (ctx.slotKind == null || !(ctx.slotKind == ParamKind.FILE_PATH || ctx.slotKind == ParamKind.FOLDER)) {
                ctx.slotKind = ParamKind.TEXT;
            }
            return;
        }

        if (comma >= 0) {
            for (int[] t : optTokens) {
                String name = before.substring(t[0], t[1]);
                int p = name.indexOf('(');
                ctx.usedOptions.add((p >= 0 ? name.substring(0, p) : name).toLowerCase(Locale.ROOT));
            }
            Integer open = parens.isEmpty() ? null : parens.peekLast();
            if (open != null && open > comma) {
                analyzeOptionArgument(ctx, before, open);
            } else {
                ctx.state = LineContext.State.OPTION_NAME;
                setPartial(ctx, partialTok);
            }
            return;
        }

        ctx.state = LineContext.State.ARGUMENT;
        if (bracketOpen >= 0) {
            String inner = before.substring(bracketOpen + 1);
            ctx.currentParam = findParam(ctx, ParamKind.WEIGHT);
            if (inner.indexOf('=') >= 0) {
                ctx.slotKind = ParamKind.VARNAME;
                setPartial(ctx, trailingIdent(inner));
            } else {
                ctx.slotKind = ParamKind.WEIGHT;
                setPartial(ctx, inner.trim());
            }
            return;
        }

        if (qualifier >= 0) {
            String q = ctx.tokens.get(qualifier);
            preferVariantWith(ctx, q.equals("if") ? ParamKind.IF : ParamKind.IN);
            if (q.equals("if")) {
                ctx.inIf = true;
                ctx.currentParam = findParam(ctx, ParamKind.IF);
                ctx.slotKind = ParamKind.EXPRESSION;
                setPartial(ctx, trailingIdent(partialTok));
            } else {
                ctx.currentParam = findParam(ctx, ParamKind.IN);
                ctx.slotKind = ParamKind.IN;
                setPartial(ctx, partialTok);
            }
            return;
        }

        fillSlot(ctx);
        if (!parens.isEmpty()) {
            int open = parens.peekLast();
            String inner = before.substring(open + 1);
            ctx.inParen = true;
            ParamKind k = ctx.currentParam == null ? null : ctx.currentParam.kind;
            if (k == ParamKind.PLOT && inner.trim().indexOf(' ') < 0 && !inner.endsWith(" ")) {
                ctx.slotKind = ParamKind.PLOT;
                setPartial(ctx, inner.trim());
            } else if (k == ParamKind.CHOICE && inner.indexOf(' ') < 0) {
                // collapse (mean): the parenthesis belongs to the choice itself.
                ctx.slotKind = ParamKind.CHOICE;
                setPartial(ctx, before.substring(open));
            } else {
                ctx.slotKind = ParamKind.EXPRESSION;
                setPartial(ctx, trailingIdent(inner));
            }
            return;
        }

        ParamKind k = ctx.currentParam == null ? null : ctx.currentParam.kind;
        ctx.slotKind = k;
        if (k == ParamKind.EXPRESSION) {
            setPartial(ctx, trailingIdent(partialTok));
        } else if (k == ParamKind.VARNAME || k == ParamKind.VARLIST || k == ParamKind.NEWVAR) {
            int cut = Math.max(partialTok.lastIndexOf('.'), partialTok.lastIndexOf('#')) + 1;
            while (cut < partialTok.length() && (partialTok.charAt(cut) == '-' || partialTok.charAt(cut) == '+')) {
                cut++;
            }
            ctx.partialPrefix = partialTok.substring(0, cut);
            setPartial(ctx, partialTok.substring(cut));
        } else {
            setPartial(ctx, partialTok);
        }
    }

    private static void analyzeOptionArgument(LineContext ctx, String before, int open) {
        ctx.state = LineContext.State.OPTION_ARG;
        ctx.option = optionBefore(ctx, before, open);
        String inner = before.substring(open + 1);
        OptionSpec o = ctx.option;
        if (o == null) {
            ctx.slotKind = ParamKind.TEXT;
            setPartial(ctx, trailingIdent(inner));
            return;
        }
        if (o.argKind == ParamKind.CHOICE) {
            String trimmed = inner.replaceAll("^\\s+", "");
            int sp = indexOfWs(trimmed);
            if (sp >= 0) {
                OptionSpec.Choice c = o.findChoice(trimmed.substring(0, sp));
                if (c != null && c.followKind != null) {
                    ctx.optionChoice = c;
                    ctx.slotKind = c.followKind;
                    setPartial(ctx, trailingIdent(trimmed));
                    return;
                }
            }
            ctx.slotKind = ParamKind.CHOICE;
            int cut = Math.max(Math.max(inner.lastIndexOf(' '), inner.lastIndexOf('|')), -1) + 1;
            setPartial(ctx, inner.substring(cut));
            return;
        }
        ctx.slotKind = o.argKind;
        setPartial(ctx, trailingIdent(inner));
    }

    /** The option whose argument starts at {@code open}. */
    private static OptionSpec optionBefore(LineContext ctx, String before, int open) {
        if (open < 0) return null;
        int end = open;
        int start = end;
        while (start > 0 && isIdent(before.charAt(start - 1))) start--;
        String name = before.substring(start, end);
        Signature s = ctx.best == null ? null : ctx.best.signature;
        OptionSpec o = s == null ? null : s.findOption(name);
        if (o == null && ctx.command != null) {
            for (OptionSpec x : ctx.command.options()) {
                if (x.name.equalsIgnoreCase(name)) return x;
            }
        }
        return o;
    }

    // ---- variant matching -----------------------------------------------------------

    private static void matchVariants(LineContext ctx, List<String> tokens) {
        ctx.matches.clear();
        List<Signature> variants = ctx.command.variants();
        for (int i = 0; i < variants.size(); i++) {
            ctx.matches.add(match(variants.get(i), tokens, i));
        }
        LineContext.VariantMatch best = null;
        for (LineContext.VariantMatch m : ctx.matches) {
            if (best == null || better(m, best)) best = m;
        }
        ctx.best = best;
    }

    /**
     * While a subcommand is being typed ({@code graph tw}), the variants whose required
     * word there cannot start with it no longer fit, so hints and parameter info follow
     * {@code graph twoway} rather than the first variant.
     */
    private static void dropVariantsNotStartingWith(LineContext ctx, String partial) {
        if (partial.isEmpty() || !isIdentWord(partial)) return;
        boolean changed = false;
        for (LineContext.VariantMatch m : ctx.matches) {
            if (!m.fits() || m.continuing()) continue;
            List<Param> ps = m.signature.params;
            int c = m.current();
            if (c >= ps.size()) continue;
            Param p = ps.get(c);
            if ((p.kind == ParamKind.KEYWORD || p.kind == ParamKind.CHOICE) && !p.optional
                    && !p.literal().equals("{") && p.literalStartingWith(partial) == null) {
                m.mismatches++;
                changed = true;
            }
        }
        if (!changed) return;
        LineContext.VariantMatch best = null;
        for (LineContext.VariantMatch m : ctx.matches) {
            if (best == null || better(m, best)) best = m;
        }
        ctx.best = best;
    }

    private static boolean isIdentWord(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!isIdent(s.charAt(i))) return false;
        }
        return true;
    }

    private static boolean better(LineContext.VariantMatch a, LineContext.VariantMatch b) {
        if (a.mismatches != b.mismatches) return a.mismatches < b.mismatches;
        if (a.score != b.score) return a.score > b.score;
        return a.order < b.order;
    }

    /** Fits the typed positional tokens to the slots of one variant. */
    static LineContext.VariantMatch match(Signature sig, List<String> tokens, int order) {
        LineContext.VariantMatch m = new LineContext.VariantMatch(sig, order);
        List<Param> params = sig.params;
        int i = 0;
        int t = 0;
        while (t < tokens.size()) {
            if (i >= params.size() || params.get(i).kind.isQualifier()) {
                m.mismatches++;
                t++;
                continue;
            }
            Param p = params.get(i);
            String tok = tokens.get(t);
            switch (p.kind) {
                case KEYWORD:
                case CHOICE:
                    if (p.matchesLiteral(tok)) {
                        m.score += 3;
                        t++;
                        if (p.repeating) {
                            m.repeating = i;
                            m.next = ++i;
                        } else {
                            m.repeating = -1;
                            i++;
                        }
                    } else if (p.optional || (p.repeating && m.repeating == i)) {
                        i++;
                    } else if (p.kind == ParamKind.KEYWORD && p.literal().equals("{")) {
                        // Block openers are often typed on the next line.
                        i++;
                    } else {
                        m.mismatches++;
                        t++;
                        i++;
                    }
                    break;
                case PLOT:
                    if (p.text.startsWith("(") == tok.startsWith("(")) {
                        m.score += 2;
                        t++;
                        m.repeating = p.repeating ? i : -1;
                        i++;
                    } else if (p.optional) {
                        i++;
                    } else {
                        m.mismatches++;
                        t++;
                        i++;
                    }
                    break;
                case ASSIGN:
                    if (tok.equals("=")) {
                        t++;
                        m.score += 2;
                    } else if (!p.optional) {
                        m.mismatches++;
                    }
                    m.repeating = -1;
                    i++;
                    break;
                case EXPRESSION:
                    while (t < tokens.size() && !matchesLaterLiteral(params, i + 1, tokens.get(t))) t++;
                    m.repeating = i;
                    m.score += 1;
                    i++;
                    break;
                default:
                    if (p.repeating || p.kind == ParamKind.VARLIST || p.kind == ParamKind.FUNCTION) {
                        int consumed = 0;
                        while (t < tokens.size() && !matchesLaterLiteral(params, i + 1, tokens.get(t))
                                && !(consumed > 0 && !p.repeating && p.kind != ParamKind.VARLIST)) {
                            t++;
                            consumed++;
                        }
                        if (consumed > 0) {
                            m.score += 1;
                            m.repeating = (p.repeating || p.kind == ParamKind.VARLIST) ? i : -1;
                        }
                        i++;
                    } else {
                        m.score += 1;
                        m.repeating = -1;
                        t++;
                        i++;
                    }
                    break;
            }
            m.next = i;
        }
        m.next = i;
        return m;
    }

    private static boolean matchesLaterLiteral(List<Param> params, int from, String tok) {
        for (int j = from; j < params.size(); j++) {
            Param p = params.get(j);
            if (p.kind.isQualifier()) break;
            if ((p.kind == ParamKind.KEYWORD || p.kind == ParamKind.CHOICE) && p.matchesLiteral(tok)) return true;
            if (p.kind == ParamKind.ASSIGN && tok.equals("=")) return true;
            if (!p.optional && p.kind != ParamKind.KEYWORD && p.kind != ParamKind.CHOICE) break;
        }
        return false;
    }

    /** Sets the current slot and every slot the word being typed could fill. */
    private static void fillSlot(LineContext ctx) {
        if (ctx.best == null) return;
        List<Param> params = ctx.best.signature.params;
        int cur = ctx.best.current();
        ctx.currentParam = cur < params.size() ? params.get(cur) : null;
        ctx.slotParams.clear();
        for (LineContext.VariantMatch m : ctx.matches) {
            if (!m.fits()) continue;
            List<Param> ps = m.signature.params;
            int c = m.current();
            if (c < ps.size()) addSlot(ctx.slotParams, ps.get(c));
            boolean open = c >= ps.size() || ps.get(c).optional || m.continuing();
            for (int j = m.continuing() ? m.next : c + 1; open && j < ps.size(); j++) {
                Param p = ps.get(j);
                if (p.kind == ParamKind.OPTIONS) break;
                addSlot(ctx.slotParams, p);
                open = p.optional;
            }
        }
    }

    private static void addSlot(List<Param> list, Param p) {
        for (Param x : list) {
            if (x.kind == p.kind && x.text.equals(p.text)) return;
        }
        list.add(p);
    }

    private static Param findParam(LineContext ctx, ParamKind kind) {
        if (ctx.best == null) return null;
        int idx = LineContext.indexOfKind(ctx.best.signature, kind);
        return idx < 0 ? null : ctx.best.signature.params.get(idx);
    }

    // ---- helpers ----------------------------------------------------------------------

    /** True when some variant takes {@code if} or {@code in}; otherwise those words are plain tokens. */
    private static boolean hasQualifiers(CommandSignatures.Command c) {
        for (Signature s : c.variants()) {
            for (Param p : s.params) {
                if (p.kind == ParamKind.IF || p.kind == ParamKind.IN) return true;
            }
        }
        return false;
    }

    /** After {@code drop if}, the variant that has an if slot is the one being typed. */
    private static void preferVariantWith(LineContext ctx, ParamKind kind) {
        if (ctx.best != null && LineContext.indexOfKind(ctx.best.signature, kind) >= 0) return;
        for (LineContext.VariantMatch m : ctx.matches) {
            if (m.fits() && LineContext.indexOfKind(m.signature, kind) >= 0) {
                ctx.best = m;
                return;
            }
        }
    }

    private static int qualifierIndex(List<String> tokens) {
        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);
            if (t.equals("if") || t.equals("in")) return i;
        }
        return -1;
    }

    private static int close(List<int[]> tokens, List<int[]> optTokens, int comma, int tokStart, int end) {
        if (tokStart >= 0 && end > tokStart) {
            (comma < 0 ? tokens : optTokens).add(new int[]{tokStart, end});
        }
        return -1;
    }

    private static void setPartial(LineContext ctx, String partial) {
        ctx.partial = partial;
        ctx.replaceStart = ctx.caret - partial.length();
        int end = ctx.caret;
        while (end < ctx.line.length() && isWordChar(ctx.line.charAt(end))) end++;
        ctx.replaceEnd = end;
    }

    private static void setQuote(LineContext ctx, int quoteStart) {
        ctx.quoteStart = quoteStart;
        ctx.partial = ctx.line.substring(quoteStart + 1, ctx.caret);
        ctx.replaceStart = quoteStart + 1;
        int close = ctx.line.indexOf('"', ctx.caret);
        ctx.closingQuote = close;
        ctx.replaceEnd = close >= 0 ? close : ctx.line.length();
    }

    /** The identifier being typed at the end of {@code s} (for expressions). */
    static String trailingIdent(String s) {
        int i = s.length();
        while (i > 0 && isIdent(s.charAt(i - 1))) i--;
        return s.substring(i);
    }

    private static boolean isOperator(String s, int i) {
        char prev = i > 0 ? s.charAt(i - 1) : ' ';
        char next = i + 1 < s.length() ? s.charAt(i + 1) : ' ';
        return next == '=' || prev == '=' || prev == '<' || prev == '>' || prev == '!' || prev == '~';
    }

    private static boolean hasLineComment(String s, int from) {
        boolean quote = false;
        for (int i = from; i + 1 < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') quote = !quote;
            if (!quote && c == '/' && s.charAt(i + 1) == '/' && (i == 0 || Character.isWhitespace(s.charAt(i - 1)))) {
                return true;
            }
        }
        return false;
    }

    static int topLevelIndexOf(String s, char target, int from) {
        int depth = 0;
        boolean quote = false;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') quote = !quote;
            if (quote) continue;
            if (c == '(') depth++;
            else if (c == ')') depth--;
            else if (c == target && depth == 0) return i;
        }
        return -1;
    }

    private static int skipWs(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    private static int indexOfWs(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return i;
        }
        return -1;
    }

    static int identEnd(String s, int i) {
        while (i < s.length() && isIdent(s.charAt(i))) i++;
        return i;
    }

    static boolean isIdent(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    /** Characters that continue the word under the caret, so a completion replaces all of it. */
    static boolean isWordChar(char c) {
        return isIdent(c) || c == '.' || c == '/' || c == '-' || c == ':';
    }
}
