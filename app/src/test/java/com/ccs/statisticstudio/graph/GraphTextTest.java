package com.ccs.statisticstudio.graph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.CommandTestBase;
import com.ccs.statisticstudio.commands.AdvancedHelpUk;

import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The words inside graphs, in both languages. */
public class GraphTextTest extends CommandTestBase {

    @After
    public void reset() {
        AdvancedHelpUk.setLocaleSource(null);
        GraphText.setLanguage(null);
    }

    /** Every literal handed to GraphText in the sources has a Ukrainian version. */
    @Test
    public void everyPhraseIsTranslated() throws Exception {
        File root = new File("src/main/java/com/ccs/statisticstudio");
        if (!root.isDirectory()) root = new File("app/src/main/java/com/ccs/statisticstudio");
        List<String> missing = new ArrayList<>();
        int calls = 0;
        for (String dir : new String[]{"commands", "graph"}) {
            for (File f : new File(root, dir).listFiles()) {
                if (f.getName().startsWith("GraphText") || !f.getName().endsWith(".java")) continue;
                String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                Matcher m = Pattern.compile("GraphText\\.(?:of|format)\\(").matcher(s);
                Matcher constant = Pattern.compile("String \\w*(?:TITLE|AXIS|SUBTITLE|AT_RISK|SAMPLE_SIZE) = \"([^\"]*)\"").matcher(s);
                while (constant.find()) {
                    if (!GraphTextUk.has(constant.group(1))) missing.add(f.getName() + ": " + constant.group(1));
                }
                while (m.find()) {
                    calls++;
                    for (String text : literals(s, m.end())) {
                        if (text.matches(".*[A-Za-z]{2}.*") && !GraphTextUk.has(text)) missing.add(f.getName() + ": " + text);
                    }
                }
            }
        }
        assertTrue(calls > 100);
        assertTrue(missing.toString(), missing.isEmpty());
    }

    /** The string literals between an opening bracket and the one that closes it. */
    private static List<String> literals(String s, int start) {
        List<String> out = new ArrayList<>();
        StringBuilder text = null;
        for (int i = start, depth = 1; depth > 0; i++) {
            char c = s.charAt(i);
            if (text != null) {
                if (c == '\\') text.append(s.charAt(++i));
                else if (c != '"') text.append(c);
                else {
                    out.add(text.toString());
                    text = null;
                }
            } else if (c == '"') text = new StringBuilder();
            else if (c == '(') depth++;
            else if (c == ')') depth--;
        }
        return out;
    }

    /** A translated pattern takes the same values in the same order. */
    @Test
    public void patternsTakeTheSameValues() {
        GraphTextUk.PHRASES.forEach((en, uk) -> assertEquals(en, places(en), places(uk)));
    }

    private static List<String> places(String s) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("%(?:%|[.0-9]*[sdfg])").matcher(s);
        while (m.find()) if (!m.group().equals("%%")) out.add(m.group());
        return out;
    }

    @Test
    public void followsTheInterfaceAndTheSetting() {
        AdvancedHelpUk.setLocaleSource(() -> new Locale("uk"));
        run("histogram price, density");
        assertEquals("Щільність", context().getLastGraphSpec().getYTitle());
        assertEquals("price", context().getLastGraphSpec().getXTitle());
        run("histogram price, density title(\"Density\")");
        assertEquals("Density", context().getLastGraphSpec().getTitle());
        run("set graphlang en");
        run("histogram price, density");
        assertEquals("Density", context().getLastGraphSpec().getYTitle());
        AdvancedHelpUk.setLocaleSource(null);
        run("set graphlang uk");
        run("histogram price, density");
        assertEquals("Щільність", context().getLastGraphSpec().getYTitle());
        run("set graphlang auto");
        assertNoErrors();
        run("set graphlang fr");
        assertErrorContains("graphlang must be");
    }
}
