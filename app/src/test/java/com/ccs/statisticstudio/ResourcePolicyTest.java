package com.ccs.statisticstudio;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces the project's revision policy on resources, so a violation fails the build
 * instead of waiting to be found by a reviewer.
 *
 * <ul>
 *   <li><b>Standard 1</b> — no hardcoded user-facing text in layouts, and every
 *       translatable string carries a Ukrainian translation.</li>
 *   <li><b>Standard 3</b> — no hardcoded colours in layouts or drawables, so all five
 *       themes stay intact.</li>
 * </ul>
 *
 * <p>Design-time placeholders are exempt when written as {@code tools:} attributes, which
 * never reach a user, and launcher icons are exempt from the colour rule because their
 * brand colours are deliberately fixed.
 */
public class ResourcePolicyTest {

    private static final Pattern HARDCODED_TEXT = Pattern.compile(
            "android:(text|hint|contentDescription)\\s*=\\s*\"([^\"@?][^\"]*)\"");
    private static final Pattern HARDCODED_COLOR = Pattern.compile(
            "\"#[0-9A-Fa-f]{6,8}\"");
    private static final Pattern STRING_NAME = Pattern.compile(
            "<string\\s+name=\"([^\"]+)\"([^>]*)>");

    /** Launcher icons carry fixed brand colours by design. */
    private static final Set<String> COLOR_EXEMPT = new LinkedHashSet<>(java.util.Arrays.asList(
            "ic_launcher_foreground.xml", "ic_launcher_background.xml",
            "ic_launcher_monochrome.xml"));

    private static File res() {
        File dir = new File("src/main/res");
        if (!dir.isDirectory()) dir = new File("app/src/main/res");
        assertTrue("the res directory must be locatable from the test working directory",
                dir.isDirectory());
        return dir;
    }

    private static List<File> filesUnder(File root, String dirPrefix) {
        List<File> out = new ArrayList<>();
        File[] children = root.listFiles();
        if (children == null) return out;
        for (File child : children) {
            if (child.isDirectory()) {
                if (dirPrefix == null || child.getName().startsWith(dirPrefix)) {
                    File[] inner = child.listFiles();
                    if (inner == null) continue;
                    for (File f : inner) {
                        if (f.getName().endsWith(".xml")) out.add(f);
                    }
                }
            }
        }
        return out;
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void layoutsContainNoHardcodedUserFacingText() throws Exception {
        List<String> violations = new ArrayList<>();
        for (File layout : filesUnder(res(), "layout")) {
            String content = read(layout);
            Matcher m = HARDCODED_TEXT.matcher(content);
            while (m.find()) {
                String value = m.group(2);
                // An empty value is the absence of text, not an untranslated string.
                if (value.isEmpty()) continue;
                violations.add(layout.getName() + ": android:" + m.group(1) + "=\"" + value + "\"");
            }
        }
        assertTrue("layouts must reference @string resources; found "
                + violations.size() + " hardcoded value(s): " + violations,
                violations.isEmpty());
    }

    @Test
    public void layoutsAndDrawablesContainNoHardcodedColours() throws Exception {
        List<String> violations = new ArrayList<>();
        List<File> candidates = new ArrayList<>(filesUnder(res(), "layout"));
        candidates.addAll(filesUnder(res(), "drawable"));
        for (File file : candidates) {
            if (COLOR_EXEMPT.contains(file.getName())) continue;
            Matcher m = HARDCODED_COLOR.matcher(read(file));
            while (m.find()) {
                violations.add(file.getName() + ": " + m.group());
            }
        }
        assertTrue("colours must come from @color or ?attr so all five themes work; found "
                + violations.size() + " literal(s): " + violations,
                violations.isEmpty());
    }

    @Test
    public void themesContainNoHardcodedColours() throws Exception {
        List<String> violations = new ArrayList<>();
        for (File file : filesUnder(res(), "values")) {
            if (!file.getName().equals("themes.xml")) continue;
            Matcher m = Pattern.compile(">\\s*#[0-9A-Fa-f]{6,8}\\s*<").matcher(read(file));
            while (m.find()) {
                violations.add(file.getParentFile().getName() + "/" + file.getName()
                        + ": " + m.group().trim());
            }
        }
        assertTrue("theme attributes must point at @color entries; found: " + violations,
                violations.isEmpty());
    }

    /**
     * User-facing text set from Java, which the layout scan cannot see.
     *
     * <p>This is where the localisation debt actually accumulated: the layouts were clean
     * while three dozen strings sat in {@code setText} and {@code Toast} calls, so a
     * Ukrainian interface kept showing English.
     */
    @Test
    public void javaSetsNoUserFacingTextInline() throws Exception {
        Pattern call = Pattern.compile(
                "(?:setText|setHint|setTitle|setMessage|makeText|setPositiveButton"
                        + "|setNegativeButton|setNeutralButton)\\s*\\([^;)]*?\""
                        + "([A-Za-z\\u0400-\\u04FF][A-Za-z\\u0400-\\u04FF ,.:%()/'\\-]{3,})\"");

        File javaRoot = new File("src/main/java");
        if (!javaRoot.isDirectory()) javaRoot = new File("app/src/main/java");
        assertTrue("the java source root must be locatable", javaRoot.isDirectory());

        List<String> violations = new ArrayList<>();
        collectJava(javaRoot, javaFile -> {
            String content;
            try {
                content = read(javaFile);
            } catch (IOException e) {
                return;
            }
            Matcher m = call.matcher(content);
            while (m.find()) {
                violations.add(javaFile.getName() + ": \"" + m.group(1) + "\"");
            }
        });

        assertTrue("user-facing text must come from a string resource; found "
                + violations.size() + ": " + violations, violations.isEmpty());
    }

    /** Walks the source tree, handing every {@code .java} file to {@code visitor}. */
    private static void collectJava(File dir, java.util.function.Consumer<File> visitor) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) collectJava(child, visitor);
            else if (child.getName().endsWith(".java")) visitor.accept(child);
        }
    }

    @Test
    public void everyTranslatableStringHasAUkrainianTranslation() throws Exception {
        File base = new File(res(), "values/strings.xml");
        File uk = new File(res(), "values-uk/strings.xml");
        assertTrue("values/strings.xml must exist", base.isFile());
        assertTrue("values-uk/strings.xml must exist", uk.isFile());

        Set<String> translated = new LinkedHashSet<>();
        Matcher ukMatcher = STRING_NAME.matcher(read(uk));
        while (ukMatcher.find()) translated.add(ukMatcher.group(1));

        List<String> missing = new ArrayList<>();
        Matcher baseMatcher = STRING_NAME.matcher(read(base));
        while (baseMatcher.find()) {
            String name = baseMatcher.group(1);
            String attrs = baseMatcher.group(2);
            // A Stata command literal is the same in every language and is marked as such.
            if (attrs.contains("translatable=\"false\"")) continue;
            if (!translated.contains(name)) missing.add(name);
        }
        assertTrue("every translatable string needs a Ukrainian translation; missing "
                + missing.size() + ": " + missing, missing.isEmpty());
    }

    @Test
    public void ukrainianFileDefinesNoStringsTheBaseFileLacks() throws Exception {
        Set<String> baseNames = new LinkedHashSet<>();
        Matcher baseMatcher = STRING_NAME.matcher(read(new File(res(), "values/strings.xml")));
        while (baseMatcher.find()) baseNames.add(baseMatcher.group(1));

        List<String> orphans = new ArrayList<>();
        Matcher ukMatcher = STRING_NAME.matcher(read(new File(res(), "values-uk/strings.xml")));
        while (ukMatcher.find()) {
            if (!baseNames.contains(ukMatcher.group(1))) orphans.add(ukMatcher.group(1));
        }
        assertTrue("a translation without a base string is dead weight: " + orphans,
                orphans.isEmpty());
    }
}
