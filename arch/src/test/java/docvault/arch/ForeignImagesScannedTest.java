package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-49: the weekly scan looks at each image of another maker that the local stack or the chart
 * starts (part 09, section 6). Without a row it would say that no fault is left.
 */
@Covers("NFR-63")
class ForeignImagesScannedTest extends ArchitectureTest {

    private static final String LIST = "deploy/images.lock";

    private static final String PROGRAMS = "ci/image-programs";

    private static final Pattern DIGEST = Pattern.compile("@(sha256:[0-9a-f]{64})");

    private static final String IMAGE = "test.example/test@sha256:" + "0".repeat(64);

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-49",
                ForeignImagesScannedTest::check,
                List.of(
                        new PlantedFault("deploy/local/TEST-compose.yml", "image: " + IMAGE + "\n"),
                        new PlantedFault(
                                "deploy/helm/docvault/values.yaml",
                                "bundled:\n  images:\n    test: " + IMAGE + "\n")),
                List.of());
    }

    @Test
    void aStartedImageNeedsARow() {
        Repository good =
                Repository.empty()
                        .with(LIST, "# TEST\ntest 1.0 " + IMAGE + "\n")
                        .with(PROGRAMS, "# TEST\nforeign   test\n")
                        .with("deploy/local/compose.yml", "a:\n  image: " + IMAGE + "\n");

        assertEquals(List.of(), check(good));
        assertEquals(
                List.of("the weekly scan has no row 'foreign' for the image 'test'"),
                texts(good.with(PROGRAMS, "# foreign  test\ntest  test  test\nforeign  other\n")));
        assertEquals(
                List.of("the image is not in deploy/images.lock"), texts(good.with(LIST, "\n")));
        assertEquals(List.of(), check(good.with("deploy/a.yml", "# image: " + IMAGE + "\n")));
    }

    private static List<String> texts(Repository repository) {
        return check(repository).stream().map(Finding::text).toList();
    }

    private static List<Finding> check(Repository repository) {
        Map<String, String> names = new HashMap<>();
        for (String[] row : rows(repository, LIST)) {
            Matcher digest = DIGEST.matcher(row[row.length - 1]);
            if (digest.find()) {
                names.put(digest.group(1), row[0]);
            }
        }
        Set<String> scanned = new HashSet<>();
        for (String[] row : rows(repository, PROGRAMS)) {
            if (row.length > 1 && row[0].equals("foreign")) {
                scanned.add(row[1]);
            }
        }
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".yml", ".yaml")) {
            if (path.startsWith("deploy/")) {
                String code = repository.code(path);
                Matcher digest = DIGEST.matcher(code);
                while (digest.find()) {
                    String name = names.get(digest.group(1));
                    if (name == null || !scanned.contains(name)) {
                        findings.add(Finding.at(path, code, digest.start(), text(name)));
                    }
                }
            }
        }
        return findings;
    }

    private static String text(String name) {
        return name == null
                ? "the image is not in deploy/images.lock"
                : "the weekly scan has no row 'foreign' for the image '" + name + "'";
    }

    /** The words of each line without the comments. */
    private static List<String[]> rows(Repository repository, String path) {
        if (!repository.has(path)) {
            return List.of();
        }
        return repository
                .text(path)
                .lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .map(line -> line.split("\\s+"))
                .toList();
    }
}
