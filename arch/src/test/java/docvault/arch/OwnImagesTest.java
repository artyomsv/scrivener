package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-ARC-15: the bake file, both lists of our images and the chart name the same images. */
@Covers("NFR-60")
class OwnImagesTest extends ArchitectureTest {

    private static final String BAKE = "deploy/images/docker-bake.hcl";

    private static final String README = "docs/spec/README.md";

    private static final String PART_09 = "docs/spec/09-build-deploy-operate.md";

    private static final String CHART = "deploy/helm/";

    /** The folder of our images in the registry (part 11, section 9.6). */
    private static final Pattern IN_CHART =
            Pattern.compile("(?m)^[ \\t-]*(?:image|repository):.*?/docvault/([a-z][a-z0-9-]*)");

    private static final Pattern IN_BAKE = Pattern.compile("(?m)^target \"([a-z][a-z0-9-]*)\"");

    private static final Pattern IN_TABLE = Pattern.compile("(?m)^\\| `([a-z][a-z0-9-]*)` \\|");

    /** Base images are targets too, but no image of the two lists (part 11, section 9.2). */
    private static final Pattern BASE = Pattern.compile("base-[a-z]+|[a-z]+-base");

    /** The two lists are complete, and the bake file grows with the modules. */
    private static final List<String> LATER =
            List.of("sandbox-runner", "gateway", "docproc", "agent", "ops-tools");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-15",
                OwnImagesTest::check,
                List.of(
                        new PlantedFault(BAKE, "target \"planted\" {\n}\n"),
                        new PlantedFault(README, "### 3.3 Images\n\n| `planted` | a |\n"),
                        new PlantedFault(PART_09, "### 7.1 List\n\n| `planted` | a |\n"),
                        new PlantedFault(CHART + "TEST/values.yaml", chart("planted"))),
                Stream.of(README, PART_09)
                        .flatMap(path -> LATER.stream().map(name -> later(path, name)))
                        .toList());
    }

    private static Allowed later(String path, String name) {
        return new Allowed(path, name + " is not in " + BAKE, "The image comes in a later step");
    }

    private static String chart(String name) {
        return "image: test.example/docvault/" + name + "@sha256:" + "0".repeat(64) + "\n";
    }

    @Test
    void equalListsHaveNoFinding() {
        assertEquals(List.of(), check(repository()));
        assertEquals(List.of(), check(repository().with(CHART + "a.yaml", chart("image-a"))));
    }

    @Test
    void anImageInOnlyOneListIsFound() {
        assertEquals(
                List.of(
                        README + ":3: image-a is not in " + BAKE,
                        PART_09 + ":3: image-a is not in " + BAKE,
                        BAKE + ":1: image-b is not in " + README,
                        BAKE + ":1: image-b is not in " + PART_09),
                texts(repository().with(BAKE, "target \"image-b\" {\n}\n")));
    }

    @Test
    void aChartWithoutAnImageIsFound() {
        Repository repository =
                repository()
                        .with(README, "### 3.3 Images\n| `image-a` |\n| `image-b` |\n## 4\n")
                        .with(PART_09, "### 7.1 List\n| `image-a` |\n| `image-b` |\n## 8\n")
                        .with(BAKE, "target \"image-a\" {\n}\ntarget \"image-b\" {\n}\n")
                        .with(CHART + "a.yaml", chart("image-a"));

        assertEquals(
                List.of(
                        BAKE + ":3: image-b is not in " + CHART,
                        README + ":3: image-b is not in " + CHART,
                        PART_09 + ":3: image-b is not in " + CHART),
                texts(repository));
    }

    private static Repository repository() {
        return Repository.empty()
                .with(README, "### 3.3 Images\n\n| `image-a` | a |\n\n## 4\n\n| `other` | a |\n")
                .with(PART_09, "### 7.1 List\n\n| `image-a` | a |\n\n### 7.2 A\n| `other` |\n")
                .with(BAKE, "target \"_all\" {}\ntarget \"base-a\" {}\ntarget \"image-a\" {}\n");
    }

    private static List<String> texts(Repository repository) {
        return check(repository).stream().map(Finding::toString).toList();
    }

    /** Each finding is at a place that names the image, and names the list without it. */
    private static List<Finding> check(Repository repository) {
        Map<String, List<Finding>> lists = new LinkedHashMap<>();
        lists.put(BAKE, names(repository, BAKE, IN_BAKE));
        lists.put(README, table(repository, README, "### 3.3 Images\n"));
        lists.put(PART_09, table(repository, PART_09, "### 7.1 List\n"));
        List<Finding> chart =
                repository.pathsEndingWith(".yaml", ".yml", ".tpl").stream()
                        .filter(path -> path.startsWith(CHART))
                        .flatMap(path -> names(repository, path, IN_CHART).stream())
                        .toList();
        if (!chart.isEmpty()) {
            lists.put(CHART, chart);
        }
        List<Finding> findings = new ArrayList<>();
        for (Map.Entry<String, List<Finding>> list : lists.entrySet()) {
            Set<String> known = Set.copyOf(list.getValue().stream().map(Finding::text).toList());
            lists.values().stream()
                    .flatMap(List::stream)
                    .filter(name -> !known.contains(name.text()))
                    .map(name -> missing(name, list.getKey()))
                    .forEach(findings::add);
        }
        return findings;
    }

    private static Finding missing(Finding name, String list) {
        return new Finding(name.path(), name.line(), name.text() + " is not in " + list);
    }

    /** The names of a list, each as a finding with its place. */
    private static List<Finding> names(Repository repository, String path, Pattern pattern) {
        return names(path, repository.code(path), pattern);
    }

    private static List<Finding> table(Repository repository, String path, String title) {
        String text = repository.code(path);
        int start = text.indexOf(title);
        if (start < 0) {
            throw new IllegalStateException("There is no section '" + title + "' in " + path);
        }
        int end = text.indexOf("\n##", start);
        return names(path, end < 0 ? text : text.substring(0, end), IN_TABLE).stream()
                .filter(name -> name.line() > Finding.at(path, text, start, "").line())
                .toList();
    }

    private static List<Finding> names(String path, String text, Pattern pattern) {
        List<Finding> names = new ArrayList<>();
        Matcher name = pattern.matcher(text);
        while (name.find()) {
            if (!BASE.matcher(name.group(1)).matches()) {
                names.add(Finding.at(path, text, name.start(1), name.group(1)));
            }
        }
        return names;
    }
}
