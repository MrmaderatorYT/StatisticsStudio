package com.ccs.statisticstudio.commands;

import com.ccs.statisticstudio.parser.ParsedCommand;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * {@code explain}: the last test or model in plain words, in the language of the interface.
 *
 * <p>Three questions are answered in the same order every time: what came out, how large it
 * is, and what does not follow from it.
 */
public final class Explain {

    private static final Map<ExecutionContext, Finding> LAST = Collections.synchronizedMap(new WeakHashMap<>());

    private Explain() {
    }

    /** Called by a command that found something worth explaining. */
    static void remember(ExecutionContext context, Finding finding) {
        LAST.put(context, finding);
    }

    /** Whether {@code explain} has something to say about the command that ran last. */
    public static boolean isReady(ExecutionContext context) {
        Finding f = last(context);
        return f != null && !context.hasCommandFailed() && f.line.equals(context.getCurrentCommand().trim());
    }

    static Finding last(ExecutionContext context) {
        return LAST.get(context);
    }

    public static boolean execute(ParsedCommand cmd, ExecutionContext context) {
        switch (cmd.getCommandName()) {
            case "explain":
                handleExplain(cmd, context);
                return true;
            default:
                return false;
        }
    }

    private static void handleExplain(ParsedCommand cmd, ExecutionContext context) {
        boolean uk = AdvancedHelpUk.ukrainianActive();
        if (!cmd.getVarList().isEmpty()) {
            throw new IllegalArgumentException((uk ? "explain пояснює останній результат і не приймає змінних"
                    : "explain describes the last result and takes no variables") + "\nr(198);");
        }
        // An older result must not be read as the answer to the command that has just failed.
        if (context.hasCommandFailed()) {
            throw new IllegalArgumentException((uk ? "остання команда не виконалася, тож пояснювати нічого"
                    : "the last command failed, so there is nothing to explain") + "\nr(301);");
        }
        Finding f = last(context);
        if (f == null) {
            throw new IllegalArgumentException((uk
                    ? "поки нічого пояснювати: спершу виконайте тест або модель, наприклад ttest чи regress"
                    : "nothing to explain yet: run a test or a model first, for example ttest or regress")
                    + "\nr(301);");
        }
        Explanation e = new Explanation(f, uk);
        StringBuilder sb = new StringBuilder("\n").append(CommandTools.paragraph(context,
                (uk ? "Пояснення до команди: " : "Explaining: ") + f.line));
        section(context, sb, uk ? "Що вийшло" : "What came out", e.found);
        section(context, sb, uk ? "Наскільки це багато" : "How large it is", e.size);
        section(context, sb, uk ? "Чого з цього не випливає" : "What does not follow", e.limits);
        context.log(sb.toString());
    }

    private static void section(ExecutionContext context, StringBuilder sb, String title, List<String> lines) {
        if (lines.isEmpty()) return;
        sb.append('\n').append(title).append('\n');
        for (String line : lines) sb.append(CommandTools.paragraph(context, "  - ", "    ", line));
    }
}
