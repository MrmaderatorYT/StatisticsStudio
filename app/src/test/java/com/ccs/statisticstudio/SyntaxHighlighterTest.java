package com.ccs.statisticstudio;

import com.ccs.statisticstudio.ui.editor.DoFileHighlighter;
import com.ccs.statisticstudio.ui.editor.DoFileHighlighter.TokenSpan;
import com.ccs.statisticstudio.ui.editor.DoFileHighlighter.TokenType;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class SyntaxHighlighterTest {

    @Test
    public void testKeywordHighlighting() {
        String script = "regress price mpg weight\nsummarize\nsysuse auto";
        List<TokenSpan> tokens = DoFileHighlighter.findTokens(script);

        assertNotNull(tokens);
        assertFalse(tokens.isEmpty());

        boolean foundRegress = false;
        boolean foundSummarize = false;
        boolean foundSysuse = false;

        for (TokenSpan span : tokens) {
            if (span.type == TokenType.KEYWORD) {
                String tokenStr = script.substring(span.start, span.end);
                if ("regress".equalsIgnoreCase(tokenStr)) foundRegress = true;
                if ("summarize".equalsIgnoreCase(tokenStr)) foundSummarize = true;
                if ("sysuse".equalsIgnoreCase(tokenStr)) foundSysuse = true;
            }
        }

        assertTrue("Must detect 'regress' as keyword", foundRegress);
        assertTrue("Must detect 'summarize' as keyword", foundSummarize);
        assertTrue("Must detect 'sysuse' as keyword", foundSysuse);
    }

    @Test
    public void testStringHighlighting() {
        String script = "display \"hello econometric world\"";
        List<TokenSpan> tokens = DoFileHighlighter.findTokens(script);

        boolean foundString = false;
        for (TokenSpan span : tokens) {
            if (span.type == TokenType.STRING) {
                String tokenStr = script.substring(span.start, span.end);
                assertEquals("\"hello econometric world\"", tokenStr);
                foundString = true;
            }
        }
        assertTrue("Must detect quoted string", foundString);
    }

    @Test
    public void testCommentHighlighting() {
        String script = "// Single line slash comment\n" +
                "sysuse auto\n" +
                "* Single line star comment\n" +
                "/* Multi-line block comment */";

        List<TokenSpan> tokens = DoFileHighlighter.findTokens(script);

        boolean foundSlashComment = false;
        boolean foundStarComment = false;
        boolean foundBlockComment = false;

        for (TokenSpan span : tokens) {
            if (span.type == TokenType.COMMENT) {
                String tokenStr = script.substring(span.start, span.end);
                if (tokenStr.contains("// Single line slash comment")) foundSlashComment = true;
                if (tokenStr.contains("* Single line star comment")) foundStarComment = true;
                if (tokenStr.contains("/* Multi-line block comment */")) foundBlockComment = true;
            }
        }

        assertTrue("Must detect // comments", foundSlashComment);
        assertTrue("Must detect * comments", foundStarComment);
        assertTrue("Must detect /* */ comments", foundBlockComment);
    }

    @Test
    public void testMacroHighlighting() {
        String script = "local x `controls' and $global_flag and ${other_var}";
        List<TokenSpan> tokens = DoFileHighlighter.findTokens(script);

        boolean foundLocal = false;
        boolean foundGlobal1 = false;
        boolean foundGlobal2 = false;

        for (TokenSpan span : tokens) {
            if (span.type == TokenType.MACRO) {
                String tokenStr = script.substring(span.start, span.end);
                if ("`controls'".equals(tokenStr)) foundLocal = true;
                if ("$global_flag".equals(tokenStr)) foundGlobal1 = true;
                if ("${other_var}".equals(tokenStr)) foundGlobal2 = true;
            }
        }

        assertTrue("Must detect local macro `controls'", foundLocal);
        assertTrue("Must detect global macro $global_flag", foundGlobal1);
        assertTrue("Must detect global macro ${other_var}", foundGlobal2);
    }

    @Test
    public void testNumbersAndFunctions() {
        String script = "generate y = sqrt(x) + ln(price) + 42.5";
        List<TokenSpan> tokens = DoFileHighlighter.findTokens(script);

        boolean foundSqrt = false;
        boolean foundLn = false;
        boolean foundNumber = false;

        for (TokenSpan span : tokens) {
            String tokenStr = script.substring(span.start, span.end);
            if (span.type == TokenType.FUNCTION) {
                if ("sqrt".equalsIgnoreCase(tokenStr)) foundSqrt = true;
                if ("ln".equalsIgnoreCase(tokenStr)) foundLn = true;
            } else if (span.type == TokenType.NUMBER) {
                if ("42.5".equals(tokenStr)) foundNumber = true;
            }
        }

        assertTrue("Must detect sqrt() function", foundSqrt);
        assertTrue("Must detect ln() function", foundLn);
        assertTrue("Must detect number 42.5", foundNumber);
    }

    @Test
    public void testSystemVariables() {
        String script = "generate id = _n\ngenerate total = _N\nscalar beta = _b[x]";
        List<TokenSpan> tokens = DoFileHighlighter.findTokens(script);

        boolean foundN = false;
        boolean foundTotalN = false;
        boolean foundB = false;

        for (TokenSpan span : tokens) {
            if (span.type == TokenType.SYSTEM_VAR) {
                String tokenStr = script.substring(span.start, span.end);
                if ("_n".equals(tokenStr)) foundN = true;
                if ("_N".equals(tokenStr)) foundTotalN = true;
                if ("_b".equals(tokenStr)) foundB = true;
            }
        }

        assertTrue("Must detect _n", foundN);
        assertTrue("Must detect _N", foundTotalN);
        assertTrue("Must detect _b", foundB);
    }

    @Test
    public void testEmptyAndEdgeCases() {
        List<TokenSpan> empty1 = DoFileHighlighter.findTokens(null);
        assertNotNull(empty1);
        assertTrue(empty1.isEmpty());

        List<TokenSpan> empty2 = DoFileHighlighter.findTokens("");
        assertNotNull(empty2);
        assertTrue(empty2.isEmpty());

        List<TokenSpan> whitespace = DoFileHighlighter.findTokens("    \n\n  \t ");
        assertNotNull(whitespace);
        assertTrue(whitespace.isEmpty());
    }
}
