package com.ccs.statisticstudio.autocomplete;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ccs.statisticstudio.commands.AdvancedHelp;
import com.ccs.statisticstudio.ui.autocomplete.CommandSignatures;
import com.ccs.statisticstudio.ui.autocomplete.FuzzyMatcher;
import com.ccs.statisticstudio.ui.autocomplete.OptionSpec;
import com.ccs.statisticstudio.ui.autocomplete.Param;
import com.ccs.statisticstudio.ui.autocomplete.ParamKind;
import com.ccs.statisticstudio.ui.autocomplete.Signature;
import com.ccs.statisticstudio.ui.autocomplete.SignatureParser;

import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The signature table: complete, described in both languages, and parsed the way the hints need. */
public class CommandSignaturesTest {

    private static final CommandSignatures SIGS = CommandSignatures.get();

    // ---- coverage -------------------------------------------------------------------

    /**
     * Every command the dispatcher, its delegates and the script runner accept has to have
     * a signature, or typing it would get no hints. The command names are read from the
     * sources so a command added later fails this test until it is described.
     */
    @Test
    public void everyDispatcherCommandHasASignature() throws Exception {
        Set<String> names = new LinkedHashSet<>();
        File dir = commandsDir();
        names.addAll(casesBetween(read(new File(dir, "CommandDispatcher.java")),
                "private static void dispatch(", "default:"));
        // Every command group the dispatcher delegates to, including ones added later.
        File[] groups = dir.listFiles((d, n) -> n.endsWith(".java"));
        assertNotNull(groups);
        int scanned = 0;
        for (File f : groups) {
            String src = read(f);
            if (!src.contains("static boolean execute(")) continue;
            names.addAll(casesBetween(src, "static boolean execute(", "default:"));
            scanned++;
        }
        assertTrue("found only " + scanned + " command groups", scanned >= 10);
        String dispatcher = read(new File(dir, "CommandDispatcher.java"));
        Matcher kw = Pattern.compile("SCRIPT_KEYWORDS = [^;]*;", Pattern.DOTALL).matcher(dispatcher);
        assertTrue(kw.find());
        Matcher quoted = Pattern.compile("\"([a-z]+)\"").matcher(kw.group());
        while (quoted.find()) names.add(quoted.group(1));
        names.add("by");
        names.add("bysort");
        names.add("egen");

        assertTrue("source scan found too few commands: " + names, names.size() > 140);
        List<String> missing = new ArrayList<>();
        for (String n : names) {
            if (SIGS.find(n) == null) missing.add(n);
        }
        assertEquals("commands without a signature", Collections.emptyList(), missing);
    }

    @Test
    public void everyHelpPageHasASignature() throws Exception {
        Field f = AdvancedHelp.class.getDeclaredField("PAGES");
        f.setAccessible(true);
        Map<?, ?> pages = (Map<?, ?>) f.get(null);
        assertFalse(pages.isEmpty());
        List<String> missing = new ArrayList<>();
        for (Object key : pages.keySet()) {
            String k = key.toString();
            if (SIGS.find(k) == null && !SIGS.helpTopics().contains(k)) missing.add(k);
        }
        assertEquals("help pages without a signature", Collections.emptyList(), missing);
        // Only pages that document something other than a command may lack one.
        // (vce, and tsoperators from the help browser's time-series pages.)
        assertEquals(new java.util.TreeSet<>(java.util.Arrays.asList("tsoperators", "vce")),
                new java.util.TreeSet<>(SIGS.helpTopics()));
    }

    @Test
    public void everyCommandIsDescribedInBothLanguages() {
        for (CommandSignatures.Command c : SIGS.all()) {
            assertFalse(c.name, c.variants().isEmpty());
            String en = c.description(false);
            String uk = c.description(true);
            assertNotNull(c.name, en);
            assertNotNull(c.name, uk);
            assertFalse(c.name, en.trim().isEmpty());
            assertFalse(c.name + " has no Ukrainian description", uk.equals(en));
            for (Signature s : c.variants()) {
                assertEquals(c.name, s.command);
            }
        }
    }

    @Test
    public void aliasesResolve() {
        assertEquals("regress", SIGS.resolve("reg"));
        assertEquals("summarize", SIGS.resolve("su"));
        assertEquals("tabulate", SIGS.resolve("tab"));
        assertEquals("quietly", SIGS.resolve("qui"));
        assertEquals("forvalues", SIGS.resolve("forval"));
        assertEquals("bysort", SIGS.resolve("bys"));
        assertEquals("dir", SIGS.resolve("ls"));
        assertNull(SIGS.resolve("frobnicate"));
    }

    // ---- what is read from the help pages -------------------------------------------

    @Test
    public void helpPagesSupplySyntaxAndOptionDocs() {
        CommandSignatures.Command count = SIGS.find("count");
        assertEquals("[if] [in]", count.variants().get(0).tail());

        CommandSignatures.Command egen = SIGS.find("egen");
        OptionSpec by = egen.variants().get(0).findOption("by");
        assertNotNull(by);
        assertEquals("varlist", by.argText);
        assertEquals("Compute the statistic separately within each group.", by.description);

        CommandSignatures.Command predict = SIGS.find("predict");
        List<String> opts = new ArrayList<>();
        for (OptionSpec o : predict.options()) opts.add(o.name);
        assertTrue(opts.toString(), opts.containsAll(java.util.Arrays.asList("xb", "pr", "residuals", "cooksd", "outcome")));

        CommandSignatures.Command xtset = SIGS.find("xtset");
        assertEquals("panelvar [timevar] [, delta(#)]", xtset.variants().get(0).tail());
    }

    // ---- parsing --------------------------------------------------------------------

    @Test
    public void syntaxIsParsedIntoTypedSlots() {
        Signature reg = SIGS.find("regress").variants().get(0);
        assertEquals("depvar [indepvars] [if] [in] [weight] [, options]", reg.tail());
        assertEquals(kinds(ParamKind.VARNAME, ParamKind.VARLIST, ParamKind.IF, ParamKind.IN,
                ParamKind.WEIGHT, ParamKind.OPTIONS), kindsOf(reg));
        assertTrue(reg.params.get(1).optional);
        assertFalse(reg.params.get(0).optional);

        Signature cd = SIGS.find("cd").variants().get(0);
        Param folder = cd.params.get(0);
        assertEquals(ParamKind.FOLDER, folder.kind);
        assertTrue(folder.quoted);
        assertEquals("folder", folder.placeholder());
        assertTrue(SIGS.find("cd").variants().get(1).params.isEmpty());

        Signature imp = SIGS.find("import").variants().get(0);
        assertEquals(kinds(ParamKind.KEYWORD, ParamKind.FILE_PATH, ParamKind.OPTIONS), kindsOf(imp));
        assertEquals("delimited", imp.params.get(0).literal());

        Signature gen = SIGS.find("generate").variants().get(0);
        assertEquals(kinds(ParamKind.NEWVAR, ParamKind.ASSIGN, ParamKind.EXPRESSION, ParamKind.IF, ParamKind.IN),
                kindsOf(gen));

        Signature dup = SIGS.find("duplicates").variants().get(0);
        Param choice = dup.params.get(0);
        assertEquals(ParamKind.CHOICE, choice.kind);
        assertEquals("{report|list|drop|tag}", choice.display());

        Signature ttest = SIGS.find("ttest").variants().get(1);
        assertFalse("by() is required, so the options slot is too", ttest.params.get(ttest.optionsIndex()).optional);
        assertNotNull(ttest.findOption("unequal"));

        Signature merge = SIGS.find("merge").variants().get(0);
        assertEquals(kinds(ParamKind.CHOICE, ParamKind.VARLIST, ParamKind.KEYWORD, ParamKind.FILE_PATH,
                ParamKind.OPTIONS), kindsOf(merge));

        Signature foreach = SIGS.find("foreach").variants().get(0);
        assertEquals(kinds(ParamKind.NAME, ParamKind.KEYWORD, ParamKind.KEYWORD, ParamKind.VARLIST,
                ParamKind.KEYWORD), kindsOf(foreach));

        Signature collapse = SIGS.find("collapse").variants().get(0);
        assertTrue(collapse.params.get(0).matchesLiteral("(mean)"));
        assertEquals("(stat) varlist [(stat)] [varlist ...] [, by(varlist)]", collapse.tail());
    }

    @Test
    public void optionSignaturesAreParsed() {
        OptionSpec vce = OptionSpec.parse("vce(robust|cluster clustvar|bootstrap)");
        assertEquals(ParamKind.CHOICE, vce.argKind);
        assertEquals(3, vce.choices.size());
        assertEquals("cluster", vce.choices.get(1).value);
        assertEquals(ParamKind.VARNAME, vce.choices.get(1).followKind);
        assertEquals("(robust|cluster clustvar|bootstrap)", vce.tail());

        OptionSpec lags = OptionSpec.parse("lags(numlist)");
        assertEquals(ParamKind.NUMLIST, lags.argKind);
        OptionSpec ll = OptionSpec.parse("ll[(#)]");
        assertTrue(ll.argOptional);
        assertEquals(ParamKind.NUMBER, ll.argKind);
        assertEquals("ll[(#)]", ll.display());
        OptionSpec names = OptionSpec.parse("varnames(nonames)");
        assertEquals(ParamKind.CHOICE, names.argKind);
        assertEquals("nonames", names.choices.get(0).value);
        assertEquals(ParamKind.TEXT, OptionSpec.parse("title(\"text\")").argKind);
        assertNull(OptionSpec.parse("Row functions"));
        assertNull(OptionSpec.parse("(sortvars)"));

        List<OptionSpec> inline = SignatureParser.parseOptions(
                "destring [varlist], {replace | generate(newvar)} [ignore(\"chars\") force]");
        List<String> n = new ArrayList<>();
        for (OptionSpec o : inline) n.add(o.name);
        assertEquals(java.util.Arrays.asList("replace", "generate", "ignore", "force"), n);
    }

    @Test
    public void fuzzyMatcherGradesMatches() {
        assertEquals(FuzzyMatcher.EXACT, FuzzyMatcher.match("cd", "cd").quality);
        assertEquals(FuzzyMatcher.PREFIX, FuzzyMatcher.match("xtr", "xtreg").quality);
        assertEquals(FuzzyMatcher.WORD_START, FuzzyMatcher.match("lp", "log_price").quality);
        assertEquals(FuzzyMatcher.FUZZY, FuzzyMatcher.match("lfci", "lfitci").quality);
        assertNull(FuzzyMatcher.match("xyz", "regress"));
        assertNull("fuzzy matches start on the same letter", FuzzyMatcher.match("eg", "regress"));
        int[] idx = FuzzyMatcher.match("lp", "log_price").indices;
        assertEquals(0, idx[0]);
        assertEquals(4, idx[1]);
    }

    // ---- helpers --------------------------------------------------------------------

    private static List<ParamKind> kinds(ParamKind... k) {
        return java.util.Arrays.asList(k);
    }

    private static List<ParamKind> kindsOf(Signature s) {
        List<ParamKind> out = new ArrayList<>();
        for (Param p : s.params) out.add(p.kind);
        return out;
    }

    private static File commandsDir() {
        String rel = "src/main/java/com/ccs/statisticstudio/commands";
        File f = new File(rel);
        if (!f.isDirectory()) f = new File("app/" + rel);
        assertTrue("cannot find the command sources from " + new File(".").getAbsolutePath(), f.isDirectory());
        return f;
    }

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /** The {@code case "x":} labels between the first {@code start} and the next {@code end}. */
    private static List<String> casesBetween(String source, String start, String end) {
        int s = source.indexOf(start);
        assertTrue("no " + start, s >= 0);
        int e = source.indexOf(end, s);
        String body = source.substring(s, e);
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("case \"([a-z0-9_]+)\"").matcher(body);
        while (m.find()) out.add(m.group(1));
        return out;
    }
}
