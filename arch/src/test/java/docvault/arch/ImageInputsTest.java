package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-29: all places agree on the paths that no image needs (part 11, section 9.3). If such a
 * path gets into an image, a release ships this image without its last change.
 */
@Covers("NFR-60")
class ImageInputsTest extends ArchitectureTest {

    private static final String BUILD = "ci/build.sh";

    /** The list that ci/build.sh deletes before it builds. */
    private static final String LIST = "ci/no-image-input";

    private static final String DOCKER = ".dockerignore";

    private static final String WORKFLOW = ".github/workflows/images.yml";

    private static final String PART_11 = "docs/spec/11-ci-cd-and-release.md";

    private static final String SECTION = "### 9.3 Which commit needs a build";

    private static final Pattern IN_PART_11 =
            Pattern.compile("(?m)^\\*\\*No image input:\\*\\* (.+?) at the top level\\.");

    /** The lines of ci/build.sh that delete each path of the list. */
    private static final List<String> DELETES =
            List.of("rm -rf -- $pattern", "done <ci/no-image-input");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-29",
                ImageInputsTest::check,
                List.of(
                        new PlantedFault(BUILD, "# done <ci/no-image-input\n"),
                        new PlantedFault(LIST, "docs/\n"),
                        new PlantedFault(DOCKER, "*\n!docs/spec/README.md\n"),
                        new PlantedFault(WORKFLOW, push("paths-ignore: ['docs/**']"))),
                List.of());
    }

    private static String push(String filter) {
        return "on:\n  push:\n    branches: [master]\n    " + filter + "\n";
    }

    @Test
    void equalPlacesHaveNoFinding() {
        assertFindings(repository());
        assertFindings(repository().with(WORKFLOW, push("paths-ignore: ['docs/**', '*.md']")));
    }

    /** The filter comes with the push of the images. Until then each commit is built. */
    @Test
    void aWorkflowWithoutAFilterIsPermitted() {
        assertFindings(repository().with(WORKFLOW, "on: [pull_request]\n"));
        assertFindings(repository().with(WORKFLOW, "on:\n  push:\n    branches: [master]\n"));
    }

    @Test
    void theBuildMustDeleteTheList() {
        assertFindings(
                repository().with(BUILD, "rm -rf -- $pattern\ndone <ci/TEST\n"),
                BUILD + ":1: has no line 'done <ci/no-image-input'");
    }

    @Test
    void theListIsTheOneOfTheSpecification() {
        assertFindings(
                repository().with(LIST, "# TEST\ndocs/\nvault-service/*.md\n"),
                LIST + ":1: *.md of part 11, section 9.3, is missing",
                LIST + ":3: vault-service/*.md is not in part 11, section 9.3");
    }

    @Test
    void anImageGetsNoPathOfTheList() {
        for (String path : List.of("docs", "/docs/a", "do*/a", "**/a", "*.md", "README.*")) {
            Repository repository = repository().with(DOCKER, "*\n!" + path + "\n");
            assertFalse(check(repository).isEmpty(), path);
        }
        assertFindings(
                repository().with(DOCKER, "# TEST\n*\n\n!docs/a.txt\n"),
                DOCKER + ":4: permits a path of docs/");
        assertFindings(
                repository().with(DOCKER, "docs/\n*.md\n"),
                DOCKER + ":1: does not start with '*', so it permits each new path");
        assertFindings(
                repository().with("deploy/TEST.Dockerfile.dockerignore", "*\n!docs\n"),
                "deploy/TEST.Dockerfile.dockerignore:2: permits a path of docs/");
    }

    /** It can be a prompt, or a text that goes into a JAR file. */
    @Test
    void aMarkdownFileInAModuleIsAnImageInput() {
        assertFindings(repository().with(DOCKER, "*\n!vault-service/src/TEST.md\n"));
        assertFindings(
                repository().with(WORKFLOW, push("paths-ignore: ['docs/**', '*.md', '**/*.md']")),
                WORKFLOW + ":1: push ignores **/*.md, which is not in " + LIST);
    }

    @Test
    void theFilterIgnoresExactlyTheList() {
        assertFindings(
                repository().with(WORKFLOW, push("paths-ignore: ['docs/**', 'web/**']")),
                WORKFLOW + ":1: push does not ignore *.md",
                WORKFLOW + ":1: push ignores web/**, which is not in " + LIST);
        assertFindings(
                repository().with(WORKFLOW, push("paths: ['web/**']")),
                WORKFLOW + ":1: push has 'paths', so a new image input starts no build");
    }

    private static Repository repository() {
        return Repository.empty()
                .with(PART_11, SECTION + "\n**No image input:** `docs/`, `*.md` at the top level.")
                .with(LIST, "# TEST\ndocs/\n*.md\n")
                .with(BUILD, "  rm -rf -- $pattern\ndone <ci/no-image-input\n")
                .with(DOCKER, "*\n!LICENSE\n!web/start.sh\n")
                .with(WORKFLOW, "on: [push]\n");
    }

    private static void assertFindings(Repository repository, String... findings) {
        assertEquals(List.of(findings), check(repository).stream().map(Finding::toString).toList());
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        List<Finding> list = lines(repository, LIST);
        List<String> paths = list.stream().map(Finding::text).toList();
        List<String> build = lines(repository, BUILD).stream().map(Finding::text).toList();
        for (String line : DELETES) {
            if (!build.contains(line)) {
                findings.add(new Finding(BUILD, 1, "has no line '" + line + "'"));
            }
        }
        compareWithPart11(repository, list, findings);
        for (String path : repository.pathsEndingWith(DOCKER)) {
            checkDocker(lines(repository, path), paths, findings);
        }
        checkPush(Workflow.read(WORKFLOW, repository.text(WORKFLOW)), paths, findings);
        return findings;
    }

    /** All lines without a comment and without spaces at both ends, each with its place. */
    private static List<Finding> lines(Repository repository, String path) {
        List<Finding> lines = new ArrayList<>();
        int number = 0;
        for (String line : repository.text(path).lines().map(String::strip).toList()) {
            number++;
            if (!line.isEmpty() && !line.startsWith("#")) {
                lines.add(new Finding(path, number, line));
            }
        }
        return lines;
    }

    private static void compareWithPart11(
            Repository repository, List<Finding> list, List<Finding> findings) {
        String section = String.join("\n", SpecSection.of(repository, PART_11, SECTION).lines());
        Matcher sentence = IN_PART_11.matcher(section);
        if (!sentence.find()) {
            throw new IllegalStateException(PART_11 + " has no list in the section " + SECTION);
        }
        List<String> wanted = SpecSection.codes(sentence.group(1));
        List<String> paths = list.stream().map(Finding::text).toList();
        for (String path : wanted) {
            if (!paths.contains(path)) {
                findings.add(new Finding(LIST, 1, path + " of part 11, section 9.3, is missing"));
            }
        }
        for (Finding row : list) {
            if (!wanted.contains(row.text())) {
                String text = row.text() + " is not in part 11, section 9.3";
                findings.add(new Finding(LIST, row.line(), text));
            }
        }
    }

    /** A line with "!" permits a path. The order of the lines plays no role here. */
    private static void checkDocker(
            List<Finding> lines, List<String> paths, List<Finding> findings) {
        Finding first = lines.getFirst();
        if (!first.text().equals("*")) {
            String text = "does not start with '*', so it permits each new path";
            findings.add(new Finding(first.path(), first.line(), text));
        }
        for (Finding line : lines) {
            if (line.text().startsWith("!")) {
                String top = line.text().replaceFirst("^!(?:\\./|/)?", "").replaceFirst("/.*", "");
                paths.stream()
                        .filter(path -> haveOneName(top, path.replace("/", "")))
                        .map(path -> "permits a path of " + path)
                        .map(text -> new Finding(line.path(), line.line(), text))
                        .forEach(findings::add);
            }
        }
    }

    /** True when at least one name fits both patterns. "*" stands for any signs, "?" for one. */
    private static boolean haveOneName(String one, String other) {
        if (one.isEmpty() || other.isEmpty()) {
            return (one + other).chars().allMatch(sign -> sign == '*');
        }
        if (one.startsWith("*")) {
            return haveOneName(one.substring(1), other) || haveOneName(one, other.substring(1));
        }
        if (other.startsWith("*")) {
            return haveOneName(other, one);
        }
        boolean same =
                one.charAt(0) == other.charAt(0) || one.startsWith("?") || other.startsWith("?");
        return same && haveOneName(one.substring(1), other.substring(1));
    }

    private static void checkPush(Workflow workflow, List<String> paths, List<Finding> findings) {
        if (!workflow.startsOn("push")) {
            return;
        }
        YamlNode push = workflow.triggers().get("push");
        if (push.at("paths").exists()) {
            String text = "push has 'paths', so a new image input starts no build";
            findings.add(new Finding(WORKFLOW, 1, text));
        }
        if (!push.at("paths-ignore").exists()) {
            return;
        }
        // GitHub wants "**" for all files of a folder. Its "*" does not cross a "/".
        List<String> wanted =
                paths.stream().map(path -> path.endsWith("/") ? path + "**" : path).toList();
        List<String> ignored = push.at("paths-ignore").items();
        for (String path : wanted) {
            if (!ignored.contains(path)) {
                findings.add(new Finding(WORKFLOW, 1, "push does not ignore " + path));
            }
        }
        for (String path : ignored) {
            if (!wanted.contains(path)) {
                String text = "push ignores " + path + ", which is not in " + LIST;
                findings.add(new Finding(WORKFLOW, 1, text));
            }
        }
    }
}
