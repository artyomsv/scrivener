package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-26: no document and no text of the UI makes a promise that is not true. The lists that
 * forbid these words are the exceptions, each by its own line and never as a whole file.
 */
class ForbiddenPromisesTest extends ArchitectureTest {

    /** What stands between two words: spaces, hyphens, bold marks, and a new line of a .po file. */
    private static final String GAP = "[\\s\\u00a0\\u00ad\"*_\\u2010-\\u2015-]*";

    private static final List<Pattern> PROMISES =
            List.of(
                    // English
                    words("zero~knowledge"),
                    words("end~to~end~(?:encrypt|verschl\u00fcssel)\\w*"),
                    words("encrypt\\w*~(?:from~)?end~to~end"),
                    words("e2ee|e2e~(?:encrypt|verschl\u00fcssel)\\w*"),
                    words("certified|compliant"),
                    words("(?:nobody|no~one)\\b[^.|]{0,60}\\b(?:see|read)\\b[^.|]{0,40}\\bdata"),
                    // German
                    words("ende~zu~ende~(?:verschl\u00fcssel|encrypt)\\w*"),
                    words("verschl\u00fcssel\\w*~(?:von~)?(?:ende~zu~ende|end~to~end)"),
                    words("zertifiziert(?:e[nmrs]?)?|konform(?:e[nmrs]?)?"),
                    words("niemand\\b[^.|]{0,60}\\bDaten\\b[^.|]{0,40}\\b(?:sehen|lesen)"));

    /** The compliance page must name the authority. A text for users has no reason to. */
    private static final Pattern AUTHORITY = words("FINMA");

    private static final List<Allowed> LISTS =
            List.of(
                    list("docs/architecture.md", "**False, never say it:**"),
                    list("docs/spec/README.md", "Do not use: \"blob\""),
                    list("docs/spec/08-user-interface.md", "The UI never says"),
                    list("design/brand/BRAND.md", "**Never claim**"),
                    list("design/brand/BRAND.md", "or that the product is official"),
                    list("docs/compliance.md", "**Do not write today:**"),
                    new Allowed(
                            "docs/compliance.md",
                            "Standard for how a *company* manages security",
                            "Says what the standard is, not what we have"),
                    new Allowed(
                            "docs/compliance.md",
                            "A certified host does not make us certified",
                            "Says that we do not have it"),
                    new Allowed(
                            "docs/requirements-non-functional.md",
                            "Only certified companies count as adequate",
                            "Is about AI providers, not about us"));

    /** Each planted fault changes one page. So the others, some megabytes, are read only once. */
    private static final Map<Page, List<Finding>> READ = new ConcurrentHashMap<>();

    private record Page(String path, String content) {}

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-26",
                ForbiddenPromisesTest::check,
                List.of(
                        document("The app is zero knowledge."),
                        document("Zero-**Knowledge**"),
                        document("Your files are end-to-end\nencrypted."),
                        document("Encrypted from end to end."),
                        document("With E2EE."),
                        document("We are ISO certified."),
                        document("FINMA compliant"),
                        document("Nobody can ever see your\ndata."),
                        document("Ihre Dokumente sind Ende-zu-Ende-verschl\u00fcsselt."),
                        document("Verschl\u00fcsselung von Ende zu Ende"),
                        document("End-to-End-Verschl\u00fcsselung"),
                        document("Ende-zu-Ende-Encryption"),
                        document("Verschl\u00fcsselt end-to-end"),
                        document("Eine zertifizierte App"),
                        document("FINMA-konform"),
                        document("Niemand kann Ihre Daten sehen."),
                        // An exception is one line, not the file
                        new PlantedFault("docs/compliance.md", "We are certified.\n"),
                        new PlantedFault("README.md", "Zero knowledge\n"),
                        new PlantedFault("design/brand/TEST.html", "<p>Zero knowledge</p>\n"),
                        translation("en", "\"This is zero \"\n\"knowledge.\""),
                        translation("de", "\"Wir sind \"\n\"zertifiziert.\""),
                        translation("de", "\"Gepr\u00fcft von der FINMA\""),
                        new PlantedFault("ui/src/app/TEST.tsx", "<p>Zero knowledge</p>\n"),
                        new PlantedFault("deploy/TEST/messages_de.properties", "a=Zertifiziert\n")),
                LISTS);
    }

    @Test
    void trueWordsAndOtherPlacesAreNoFault() {
        Repository repository =
                Repository.empty()
                        .with(
                                "docs/TEST.md",
                                "If our storage is stolen, nobody can read your papers. "
                                        + "End-to-end tests. Ende-zu-Ende-Tests. FINMA. "
                                        + "No certificate exists. Kein Zertifikat. "
                                        + "Nobody reads this. The data is public.\n")
                        .with("ui/src/app/TEST.test.tsx", "zero knowledge\n")
                        .with("ui/src/test/TEST.ts", "zero knowledge\n")
                        .with("arch/src/test/java/docvault/arch/A.java", "// zero knowledge\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path :
                repository.pathsEndingWith(
                        ".md", ".html", ".properties", ".ftl", ".po", ".ts", ".tsx", ".json")) {
            if (isPage(path) || isTextOfUi(path)) {
                Page page = new Page(path, repository.text(path));
                findings.addAll(READ.computeIfAbsent(page, ForbiddenPromisesTest::read));
            }
        }
        return findings;
    }

    private static boolean isPage(String path) {
        return Stream.of(".md", ".html", ".properties", ".ftl").anyMatch(path::endsWith);
    }

    /** The translation files, and the code of the UI without its tests. */
    private static boolean isTextOfUi(String path) {
        boolean code =
                path.startsWith("ui/src/")
                        && !path.startsWith("ui/src/test/")
                        && !path.contains(".test.");
        return code || path.endsWith(".po");
    }

    private static List<Finding> read(Page page) {
        List<Finding> findings = new ArrayList<>();
        for (Pattern promise : PROMISES) {
            findings.addAll(find(promise, page.path(), page.content()));
        }
        if (isTextOfUi(page.path())) {
            findings.addAll(find(AUTHORITY, page.path(), page.content()));
        }
        return List.copyOf(findings);
    }

    /** A finding shows its whole lines, so an exception can name the words around it. */
    private static List<Finding> find(Pattern promise, String path, String content) {
        List<Finding> findings = new ArrayList<>();
        for (MatchResult match : promise.matcher(content).results().toList()) {
            int start = content.lastIndexOf('\n', match.start() - 1) + 1;
            int end = content.indexOf('\n', match.end());
            String lines = content.substring(start, end < 0 ? content.length() : end);
            findings.add(Finding.at(path, content, match.start(), lines.strip()));
        }
        return findings;
    }

    /** Whole words in each case of the letters. "~" is the gap between two words. */
    private static Pattern words(String words) {
        return Pattern.compile("(?iU)\\b(?:" + words.replace("~", GAP) + ")\\b");
    }

    private static Allowed list(String path, String text) {
        return new Allowed(path, text, "Is a list that forbids the words");
    }

    private static PlantedFault document(String text) {
        return new PlantedFault("docs/TEST.md", text + "\n");
    }

    private static PlantedFault translation(String language, String text) {
        return new PlantedFault(
                "ui/src/i18n/locales/" + language + ".po",
                "msgid \"test.a\"\nmsgstr \"\"\n" + text + "\n");
    }
}
