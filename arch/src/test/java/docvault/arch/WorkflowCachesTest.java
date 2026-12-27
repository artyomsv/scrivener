package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-48: a job that publishes, signs or decides about a release restores no cache of GitHub
 * (part 11, section 4.10). The archive of a cache can write a file at any place of the machine,
 * before a hash is compared.
 */
@Covers("NFR-63")
class WorkflowCachesTest extends ArchitectureTest {

    private static final String RELEASE = ".github/workflows/release.yml";

    private static final String IMAGES = ".github/workflows/images.yml";

    private static final String NIGHTLY = ".github/workflows/nightly.yml";

    private static final String FIRST_PUSH = ".github/workflows/first-push.yml";

    private static final String OWN = ".github/actions/TEST/action.yml";

    /** All jobs of these files. In other files the rights of the job decide. */
    private static final Set<String> FILES =
            Set.of("release.yml", "bases.yml", "first-push.yml", "nightly.yml");

    /** With a new name such a file would leave the rule in silence. bases.yml comes later. */
    private static final List<String> MUST_EXIST = List.of(RELEASE, FIRST_PUSH, NIGHTLY);

    /** In a script, in HCL and in YAML. */
    private static final Pattern DOCKER_CACHE =
            Pattern.compile("\\btype[\"']?\\s*[=:]\\s*[\"']?gha\\b");

    /** With one of these a job can publish or sign. T-ARC-27 refuses them for a whole workflow. */
    private static final Set<String> RIGHTS =
            Set.of("packages", "contents", "id-token", "attestations");

    /** An unknown action can have a cache that is on by default, so only these are permitted. */
    private static final Set<String> WITHOUT_CACHE =
            Set.of("actions/checkout", "actions/upload-artifact", "actions/download-artifact");

    private static final String GRADLE = "gradle/actions/setup-gradle";

    private static final String INPUT = "restore-cache";

    private static final String SWITCH = "inputs." + INPUT + " == 'true'";

    private static final String JOB = "jobs:\n  a:\n    steps:\n      - uses: ";

    private static final String PUSH =
            "jobs:\n  a:\n    permissions:\n      packages: write\n    steps:\n      - uses: ";

    private static final String ALL_RIGHTS =
            "jobs:\n  a:\n    permissions: write-all\n    steps:\n      - uses: ";

    private static final String CACHE = "actions/cache/restore@0\n";

    private static final String SIGNATURES =
            "jobs:\n  signatures:\n    steps:\n      - uses: actions/cache@0\n"
                    + "        with:\n          path: ";

    private static final String CALL = "$/.github/actions/TEST\n";

    private static final String CALL_WITHOUT =
            CALL + "        with:\n          restore-cache: \"false\"\n";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-48",
                WorkflowCachesTest::check,
                List.of(
                        new PlantedFault(RELEASE, JOB + CACHE),
                        new PlantedFault(IMAGES, PUSH + CACHE),
                        new PlantedFault(IMAGES, ALL_RIGHTS + CACHE),
                        new PlantedFault(FIRST_PUSH, JOB + CACHE),
                        new PlantedFault(NIGHTLY, JOB + CACHE),
                        new PlantedFault(NIGHTLY, SIGNATURES + "~/.gradle\n"),
                        new PlantedFault(
                                NIGHTLY,
                                SIGNATURES
                                        + "|\n            ${{ runner.temp }}/signatures\n"
                                        + "            ~/.gradle\n"),
                        new PlantedFault(RELEASE, JOB + "$/.github/actions/setup-java\n"),
                        new PlantedFault(RELEASE, JOB + "$/.github/actions/setup-node\n"),
                        new PlantedFault(
                                RELEASE,
                                JOB + "actions/setup-java@0\n        with:\n          cache: a\n"),
                        new PlantedFault(
                                "deploy/images/docker-bake.hcl", "cache-from = [\"type=gha\"]\n"),
                        new PlantedFault(
                                "deploy/images/docker-bake.hcl",
                                "cache-from = [{ type = \"gha\" }]\n"),
                        new PlantedFault("ci/TEST.sh", "bake --set '*.cache-from=type=gha'\n"),
                        new PlantedFault(IMAGES, "jobs:\n  a:\n    env:\n      A: type=gha\n")),
                List.of(
                        new Allowed(
                                NIGHTLY,
                                "the job 'signatures' uses 'actions/cache' for"
                                        + " '${{ runner.temp }}/signatures',",
                                "The makers want that nobody loads a file twice (part 11, 4.10)")));
    }

    @Test
    void theFilesOfTheRuleAreThere() {
        assertEquals(List.of(), missing(Repository.ofThisBuild()));
        assertEquals(List.of(RELEASE, NIGHTLY), missing(Repository.empty().with(FIRST_PUSH, "")));
    }

    @Test
    void aJobThatPublishesNothingMayUseACache() {
        assertFindings(IMAGES, JOB + CACHE, "");
        assertFindings(IMAGES, JOB + CALL, action(CACHE));
    }

    @Test
    void aJobThatPublishesUsesNoCache() {
        String text = "the job 'a' uses 'actions/cache/restore', which can restore a cache";

        assertFindings(RELEASE, JOB + CACHE, "", text);
        assertFindings(".github/workflows/bases.yml", JOB + CACHE, "", text);
        assertFindings(IMAGES, PUSH + CACHE, "", text);
        for (String right : RIGHTS) {
            assertFindings(IMAGES, PUSH.replace("packages", right) + CACHE, "", text);
        }
        assertFindings(IMAGES, PUSH.replace("packages", "issues") + CACHE, "");
        assertFindings(
                IMAGES,
                JOB.replace("    steps", "    environment: release\n    steps") + CACHE,
                "",
                text);
        assertFindings(IMAGES, PUSH + "actions/checkout@0\n", "");
        assertFindings(
                RELEASE,
                "jobs:\n  a:\n    uses: ./.github/workflows/TEST.yml\n",
                "",
                "the job 'a' uses './.github/workflows/TEST.yml', which can restore a cache");
    }

    @Test
    void theOwnActionIsReadToo() {
        String text = "the job 'a' uses '$/.github/actions/TEST', which can restore a cache";
        String switched = CACHE + "      if: " + SWITCH + " && github.event_name == 'push'\n";

        assertFindings(RELEASE, JOB + CALL, action(CACHE), text);
        assertFindings(RELEASE, JOB + CALL_WITHOUT, action(CACHE), text);
        assertFindings(RELEASE, JOB + CALL, action(switched), text);
        assertFindings(RELEASE, JOB + CALL_WITHOUT, action(switched));
        assertFindings(RELEASE, JOB + CALL_WITHOUT, action(switched.replace("&&", "||")), text);
        assertFindings(RELEASE, JOB + CALL, "", text);
        assertFindings(RELEASE, JOB + CALL, action("actions/checkout@0\n"));
        // The code of such an action can use the cache, and no step shows it.
        assertFindings(RELEASE, JOB + CALL, "runs:\n  using: node24\n  main: TEST.js\n", text);
        assertFindings(RELEASE, JOB + CALL, "runs:\n  using: docker\n  image: TEST\n", text);
    }

    @Test
    void gradleSaysThatItsCacheIsOff() {
        String text = "the job 'a' uses '" + GRADLE + "', which can restore a cache";

        assertFindings(RELEASE, JOB + GRADLE + "@0\n", "", text);
        assertFindings(
                RELEASE, JOB + GRADLE + "@0\n        with:\n          cache-disabled: true\n", "");
    }

    private static String action(String use) {
        return "runs:\n  using: composite\n  steps:\n    - run: TEST\n    - uses: " + use;
    }

    private static void assertFindings(
            String path, String workflow, String action, String... texts) {
        Repository repository = Repository.empty().with(path, workflow);
        if (!action.isEmpty()) {
            repository = repository.with(OWN, action);
        }
        assertEquals(List.of(texts), check(repository).stream().map(Finding::text).toList());
    }

    private static List<String> missing(Repository repository) {
        return MUST_EXIST.stream().filter(path -> !repository.has(path)).toList();
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings =
                new ArrayList<>(
                        Workflow.check(repository, workflow -> checkJobs(repository, workflow)));
        for (String path : repository.pathsEndingWith(".yml", ".yaml", ".hcl", ".sh", ".mjs")) {
            if (DOCKER_CACHE.matcher(repository.text(path)).find()) {
                findings.add(new Finding(path, 1, "Docker uses the cache of GitHub"));
            }
        }
        return findings;
    }

    private static List<String> checkJobs(Repository repository, Workflow workflow) {
        List<String> texts = new ArrayList<>();
        for (Map.Entry<String, YamlNode> job : workflow.jobs().entrySet()) {
            if (FILES.contains(workflow.file()) || publishes(job.getValue())) {
                // A job can also call another workflow, and then it has the word itself.
                List<YamlNode> steps = new ArrayList<>(job.getValue().at("steps").parts());
                steps.add(job.getValue());
                for (YamlNode step : steps) {
                    checkStep(repository, job.getKey(), step, texts);
                }
            }
        }
        return texts;
    }

    private static void checkStep(
            Repository repository, String job, YamlNode step, List<String> texts) {
        String name = name(step.at("uses").text());
        if (!name.isEmpty() && !isWithoutCache(repository, step)) {
            YamlNode path = step.at("with").at("path");
            String place = path.exists() ? " for '" + path.text() + "'" : "";
            String use = "'" + name + "'" + place;
            texts.add("the job '" + job + "' uses " + use + ", which can restore a cache");
        }
    }

    private static boolean publishes(YamlNode job) {
        YamlNode rights = job.at("permissions");
        return RIGHTS.stream().anyMatch(right -> rights.has(right, "write"))
                || rights.text().equals("write-all")
                || job.at("environment").exists();
    }

    private static boolean isWithoutCache(Repository repository, YamlNode step) {
        String name = name(step.at("uses").text());
        if (!name.startsWith("$/")) {
            return isForeignWithoutCache(step);
        }
        String file = name.substring(2) + "/action.yml";
        if (!repository.has(file)) {
            return false;
        }
        boolean isOff = step.at("with").has(INPUT, "false");
        YamlNode runs = YamlNode.read(repository.text(file)).at("runs");
        if (!runs.has("using", "composite")) {
            return false;
        }
        return runs.at("steps").parts().stream()
                .filter(inner -> inner.at("uses").exists())
                .allMatch(inner -> isForeignWithoutCache(inner) || (isOff && isSwitched(inner)));
    }

    private static boolean isForeignWithoutCache(YamlNode step) {
        String name = name(step.at("uses").text());
        return WITHOUT_CACHE.contains(name)
                || (name.equals(GRADLE) && step.at("with").has("cache-disabled", "true"));
    }

    /** The step runs only with the input. An "or" could start it without. */
    private static boolean isSwitched(YamlNode step) {
        String condition = step.at("if").text();
        return condition.equals(SWITCH)
                || (condition.startsWith(SWITCH + " && ") && !condition.contains("||"));
    }

    private static String name(String use) {
        int version = use.indexOf('@');
        return version < 0 ? use : use.substring(0, version);
    }
}
