package com.ccs.statisticstudio.ui.editor;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.widget.EditText;

import com.ccs.statisticstudio.theme.ThemeManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Syntax highlighter for Statistics Studio econometric .do scripts.
 * Supports commands, options, comments, strings, macros, numbers, and system variables
 * with full 5-theme compliance.
 */
public class DoFileHighlighter {

    public enum TokenType {
        KEYWORD,
        STRING,
        COMMENT,
        MACRO,
        NUMBER,
        SYSTEM_VAR,
        FUNCTION
    }

    public static class TokenSpan {
        public final TokenType type;
        public final int start;
        public final int end;

        public TokenSpan(TokenType type, int start, int end) {
            this.type = type;
            this.start = start;
            this.end = end;
        }
    }

    // Comments: single-line starting with // or * (at line start), and multi-line /* ... */
    public static final Pattern PATTERN_LINE_COMMENT_SLASH = Pattern.compile("//.*$", Pattern.MULTILINE);
    public static final Pattern PATTERN_LINE_COMMENT_STAR = Pattern.compile("^[ \t]*\\*.*$", Pattern.MULTILINE);
    public static final Pattern PATTERN_BLOCK_COMMENT = Pattern.compile("/\\*[\\s\\S]*?\\*/");

    // Strings: enclosed in double quotes
    public static final Pattern PATTERN_STRING = Pattern.compile("\"[^\"\\r\\n]*\"");

    // Macros: local `name' and global $name or ${name}
    public static final Pattern PATTERN_LOCAL_MACRO = Pattern.compile("`[a-zA-Z0-9_]+'");
    public static final Pattern PATTERN_GLOBAL_MACRO = Pattern.compile("\\$[a-zA-Z0-9_]+|\\$\\{[a-zA-Z0-9_]+\\}");

    // System variables and operators: _n, _N, _b, _se, _rc, _merge, _pi
    public static final Pattern PATTERN_SYSTEM_VAR = Pattern.compile("\\b(_n|_N|_b|_se|_rc|_merge|_pi)\\b");

    // Numbers: integers, decimals, scientific notation
    public static final Pattern PATTERN_NUMBER = Pattern.compile("\\b\\d+(\\.\\d+)?([eE][+-]?\\d+)?\\b");

    // Mathematical and statistical functions before opening parenthesis
    public static final Pattern PATTERN_FUNCTION = Pattern.compile(
            "\\b(sqrt|exp|ln|log|log10|abs|round|int|ceil|floor|sin|cos|tan|" +
            "runiform|rnormal|rbeta|rgamma|rchi2|strlen|substr|strpos|lower|upper|trim|ltrim|rtrim|" +
            "cond|min|max|sum|invnormal|normalden|uniform)\\b(?=\\s*\\()",
            Pattern.CASE_INSENSITIVE
    );

    // Command keywords and flow control
    public static final Pattern PATTERN_KEYWORD = Pattern.compile(
            "\\b(" +
            // Core Data Inspection & Summary
            "summarize|sum|su|describe|des|correlate|corr|pwcorr|tabulate|tab|tab1|tab2|table|" +
            "list|count|codebook|inspect|notes|" +
            // Data Manipulation
            "generate|gen|replace|egen|drop|keep|sort|gsort|order|rename|recode|destring|tostring|" +
            "encode|decode|format|duplicates|clear|" +
            // Dataset Transformations
            "merge|append|reshape|collapse|preserve|restore|" +
            // Regression & Econometric Models
            "regress|reg|ivregress|areg|xtreg|xtset|xtdescribe|hausman|" +
            "logit|logistic|probit|poisson|nbreg|tobit|ologit|oprobit|mlogit|oneway|anova|" +
            // Postestimation & Testing
            "predict|margins|test|lincom|nlcom|estat|estimates|esttab|outreg2|" +
            // Graphics
            "scatter|twoway|graph|histogram|hist|line|box|kdensity|" +
            "dtree|svm|regionplot|cluster|pca|screeplot|scoreplot|biplot|" +
            // Effect size, planning, diagnosis and survival
            "explain|esize|pwmean|dunntest|mixed|mi|power|ciwidth|misstable|roctab|roccomp|lroc|lsens|stset|sts|stsum|stcox|demo|" +
            // Scripting & Macros
            "local|global|display|di|quietly|qui|noisily|noi|capture|cap|" +
            "confirm|program|end|args|matrix|mat|tempfile|tempvar|set|return|ereturn|" +
            // Flow Control
            "foreach|forvalues|while|if|else|in|by|bysort|" +
            // File I/O
            "use|save|sysuse|import|export|do|run|log|cmdlog|" +
            // System
            "cls|pwd|cd|dir|help|welcome|project|theme" +
            ")\\b",
            Pattern.CASE_INSENSITIVE
    );

    public static class SyntaxColors {
        public final int keywordColor;
        public final int stringColor;
        public final int commentColor;
        public final int macroColor;
        public final int numberColor;
        public final int systemVarColor;
        public final int functionColor;
        public final int defaultTextColor;

        public SyntaxColors(int keyword, int string, int comment, int macro,
                            int number, int systemVar, int function, int defaultText) {
            this.keywordColor = keyword;
            this.stringColor = string;
            this.commentColor = comment;
            this.macroColor = macro;
            this.numberColor = number;
            this.systemVarColor = systemVar;
            this.functionColor = function;
            this.defaultTextColor = defaultText;
        }

        public static SyntaxColors fromContext(Context context) {
            boolean dark = ThemeManager.isDarkMode(context);
            ThemeManager.AppTheme theme = ThemeManager.getTheme(context);

            if (theme == ThemeManager.AppTheme.CLASSIC) {
                // Classic desktop palette (Navy blue, green strings, slate comments)
                return new SyntaxColors(
                        Color.parseColor("#000080"), // navy keywords
                        Color.parseColor("#146C2E"), // dark green strings
                        Color.parseColor("#5A6B82"), // muted slate comments
                        Color.parseColor("#8A4A00"), // brown/amber macros
                        Color.parseColor("#5B21B6"), // deep purple numbers
                        Color.parseColor("#C2410C"), // rust system vars
                        Color.parseColor("#005F73"), // deep teal functions
                        Color.parseColor("#1A202C")  // dark body text
                );
            } else if (!dark) {
                // Light M3 Studio palette
                return new SyntaxColors(
                        Color.parseColor("#0B57D0"), // Google Blue keywords
                        Color.parseColor("#146C2E"), // forest green strings
                        Color.parseColor("#718096"), // gray comments
                        Color.parseColor("#B26B00"), // gold/amber macros
                        Color.parseColor("#6B3FA0"), // purple numbers
                        Color.parseColor("#C2410C"), // coral/rust system vars
                        Color.parseColor("#00695C"), // teal functions
                        Color.parseColor("#1F1F1F")  // neutral text
                );
            } else if (theme == ThemeManager.AppTheme.AMOLED) {
                // Super AMOLED high-contrast palette
                return new SyntaxColors(
                        Color.parseColor("#7FCFFF"), // bright cyan keywords
                        Color.parseColor("#6DD58C"), // mint strings
                        Color.parseColor("#8C9199"), // slate comments
                        Color.parseColor("#F8D067"), // warm yellow macros
                        Color.parseColor("#D0BCFF"), // bright lilac numbers
                        Color.parseColor("#FFB77C"), // peach system vars
                        Color.parseColor("#80CBC4"), // bright teal functions
                        Color.parseColor("#F5F5F5")  // white text
                );
            } else {
                // Dark M3 Studio palette
                return new SyntaxColors(
                        Color.parseColor("#A8C7FA"), // soft cyan-blue keywords
                        Color.parseColor("#6DD58C"), // pastel mint strings
                        Color.parseColor("#9AA0A6"), // muted gray comments
                        Color.parseColor("#FDE293"), // soft yellow macros
                        Color.parseColor("#C5A3FF"), // lavender numbers
                        Color.parseColor("#FFB77C"), // pastel peach system vars
                        Color.parseColor("#80CBC4"), // soft teal functions
                        Color.parseColor("#E2E2E9")  // light gray text
                );
            }
        }
    }

    private boolean isHighlighting = false;
    private final SyntaxColors colors;

    public DoFileHighlighter(SyntaxColors colors) {
        this.colors = colors;
    }

    /**
     * Pure Java tokenizer that detects token types and start/end ranges.
     * Guaranteed to run in standard JVM unit tests without Android dependencies.
     */
    public static List<TokenSpan> findTokens(CharSequence text) {
        List<TokenSpan> spans = new ArrayList<>();
        if (text == null || text.length() == 0) return spans;

        // 1. Numbers
        findMatches(text, PATTERN_NUMBER, TokenType.NUMBER, spans);

        // 2. Functions
        findMatches(text, PATTERN_FUNCTION, TokenType.FUNCTION, spans);

        // 3. System variables
        findMatches(text, PATTERN_SYSTEM_VAR, TokenType.SYSTEM_VAR, spans);

        // 4. Command keywords
        findMatches(text, PATTERN_KEYWORD, TokenType.KEYWORD, spans);

        // 5. Macros
        findMatches(text, PATTERN_LOCAL_MACRO, TokenType.MACRO, spans);
        findMatches(text, PATTERN_GLOBAL_MACRO, TokenType.MACRO, spans);

        // 6. Strings (higher priority)
        findMatches(text, PATTERN_STRING, TokenType.STRING, spans);

        // 7. Comments (highest priority)
        findMatches(text, PATTERN_LINE_COMMENT_SLASH, TokenType.COMMENT, spans);
        findMatches(text, PATTERN_LINE_COMMENT_STAR, TokenType.COMMENT, spans);
        findMatches(text, PATTERN_BLOCK_COMMENT, TokenType.COMMENT, spans);

        return spans;
    }

    private static void findMatches(CharSequence text, Pattern pattern, TokenType type, List<TokenSpan> spans) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            spans.add(new TokenSpan(type, matcher.start(), matcher.end()));
        }
    }

    /**
     * Applies syntax highlighting spans to the given Editable.
     */
    public void highlight(Editable editable) {
        if (editable == null || editable.length() == 0) return;

        // Clear existing style spans in range
        ForegroundColorSpan[] oldColorSpans = editable.getSpans(0, editable.length(), ForegroundColorSpan.class);
        for (ForegroundColorSpan span : oldColorSpans) {
            editable.removeSpan(span);
        }

        StyleSpan[] oldStyleSpans = editable.getSpans(0, editable.length(), StyleSpan.class);
        for (StyleSpan span : oldStyleSpans) {
            editable.removeSpan(span);
        }

        // Apply default text color
        editable.setSpan(new ForegroundColorSpan(colors.defaultTextColor), 0, editable.length(), Editable.SPAN_EXCLUSIVE_EXCLUSIVE);

        List<TokenSpan> tokens = findTokens(editable);
        for (TokenSpan token : tokens) {
            int color;
            int style = 0;
            switch (token.type) {
                case KEYWORD:
                    color = colors.keywordColor;
                    style = Typeface.BOLD;
                    break;
                case STRING:
                    color = colors.stringColor;
                    break;
                case COMMENT:
                    color = colors.commentColor;
                    style = Typeface.ITALIC;
                    break;
                case MACRO:
                    color = colors.macroColor;
                    style = Typeface.BOLD;
                    break;
                case NUMBER:
                    color = colors.numberColor;
                    break;
                case SYSTEM_VAR:
                    color = colors.systemVarColor;
                    style = Typeface.BOLD;
                    break;
                case FUNCTION:
                    color = colors.functionColor;
                    break;
                default:
                    color = colors.defaultTextColor;
                    break;
            }

            editable.setSpan(new ForegroundColorSpan(color), token.start, token.end, Editable.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (style != 0) {
                editable.setSpan(new StyleSpan(style), token.start, token.end, Editable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    /**
     * Attaches this highlighter to an EditText, responding dynamically to user input.
     */
    public void attach(EditText editText) {
        if (editText == null) return;

        if (editText.getText() != null) {
            highlight(editText.getText());
        }

        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (isHighlighting) return;
                isHighlighting = true;
                try {
                    highlight(s);
                } finally {
                    isHighlighting = false;
                }
            }
        });
    }
}
