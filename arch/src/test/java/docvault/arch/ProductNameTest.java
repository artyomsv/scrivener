package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-ARC-14: the product name stands only in the text "app.name" and in "docvault.brand.name",
 * because it can change. No other code and no path holds it, also not in a comment.
 */
class ProductNameTest extends ArchitectureTest {

    private static final String README = "README.md";

    private static final Pattern WORKING_NAME =
            Pattern.compile("\"([A-Za-z0-9 -]+)\" is a working name\\.");

    /** Texts for people, and the pictures of the design. */
    private static final Pattern NO_CODE =
            Pattern.compile("(?:docs|design|changelog\\.d)/.*|.*\\.md|LICENSE|NOTICE");

    /** The address of the repository, also in a test with a made-up owner. */
    private static final String OWNER = "(?<!artyomsv[/_])(?<!TEST[/_])";

    /** The two permitted places, up to the name. */
    private static final Pattern PERMITTED =
            Pattern.compile(
                    "(?:msgid \"app\\.name\"\\s+msgstr \"|\\bbrand:\\s+name:\\s*[\"']?"
                            + "|(?i:\\bdocvault[._]brand[._]name)[\"']?\\s*(?:value\\s*)?[:=]"
                            + "\\s*[\"']?)\\z");

    private static final int LONGEST_PLACE = 80;

    @Override
    Rule rule() {
        String name = nameIn(Repository.ofThisBuild());
        String word = name.toLowerCase(Locale.ROOT).replaceAll("[ -]", "");
        return new Rule(
                "T-ARC-14",
                ProductNameTest::check,
                List.of(
                        new PlantedFault(
                                "TEST-module/src/main/java/docvault/test/A.java",
                                "package " + word + ".test;\n"),
                        new PlantedFault("TEST-module/src/main/java/" + word + "/A.java", ""),
                        new PlantedFault(
                                "TEST-module/src/main/resources/db/migration/V0__TEST.sql",
                                "CREATE TABLE " + word + ".test (id INT);\n"),
                        new PlantedFault(
                                "TEST-module/src/main/resources/application.yml",
                                word + ":\n  test: 0\n"),
                        new PlantedFault("ui/src/TEST.tsx", "const title = \"" + name + "\";\n")),
                List.of());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "msgid \"app.name\"\nmsgstr \"TEST word\"",
                "docvault:\n  brand:\n    name: TEST word",
                "docvault.brand.name=TEST word",
                "DOCVAULT_BRAND_NAME: \"TEST word\"",
                "- name: DOCVAULT_BRAND_NAME\n  value: TEST word",
                "repos/artyomsv/test-word/pulls",
                "ghcr.io/artyomsv/test-word/vault-service",
                "a word of a TEST"
            })
    void thePermittedPlacesAreNoFault(String text) {
        assertEquals(List.of(), in("TEST-module/TEST.txt", text));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "msgid \"nav.home\"\nmsgstr \"TEST word\"",
                "docvault:\n  other:\n    name: test-word",
                "import com.testword.A;",
                "TEST_WORD_HOME=0",
                "msgid \"app.name\"\nmsgstr \"TEST word and TEST word\""
            })
    void eachOtherPlaceIsOneFinding(String text) {
        assertEquals(1, in("TEST-module/TEST.txt", text).size(), text);
    }

    @Test
    void aPathWithTheNameIsAFinding() {
        assertEquals(
                List.of("TEST-module/testword/A.java:1: the product name in the path"),
                in("TEST-module/testword/A.java", ""));
        assertEquals(List.of(), in("docs/test-word.md", "TEST word"));
    }

    private static List<String> in(String path, String text) {
        Repository repository =
                Repository.empty()
                        .with(README, "\"TEST word\" is a working name.\n")
                        .with(path, text);
        return check(repository).stream().map(Finding::toString).toList();
    }

    private static String nameIn(Repository repository) {
        Matcher name = WORKING_NAME.matcher(repository.text(README));
        if (!name.find()) {
            throw new IllegalStateException(README + " does not say the product name");
        }
        return name.group(1);
    }

    private static List<Finding> check(Repository repository) {
        String[] words = nameIn(repository).split("[ -]", -1);
        Pattern name = Pattern.compile(OWNER + "(?i:" + String.join("[-_. ]?", words) + ")");
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            if (NO_CODE.matcher(path).matches()) {
                continue;
            }
            if (name.matcher(path).find()) {
                findings.add(new Finding(path, 1, "the product name in the path"));
            }
            findings.addAll(inText(path, readable(repository, path), name));
        }
        return findings;
    }

    private static List<Finding> inText(String path, String text, Pattern name) {
        List<Finding> findings = new ArrayList<>();
        Matcher found = name.matcher(text);
        while (found.find()) {
            int start = Math.max(0, found.start() - LONGEST_PLACE);
            if (!PERMITTED.matcher(text.substring(start, found.start())).find()) {
                findings.add(Finding.at(path, text, found.start(), "the product name"));
            }
        }
        return findings;
    }

    /** A picture or an archive is no text. Only its path counts. */
    private static String readable(Repository repository, String path) {
        try {
            return repository.text(path);
        } catch (UncheckedIOException e) {
            if (e.getCause() instanceof CharacterCodingException) {
                return "";
            }
            throw e;
        }
    }
}
