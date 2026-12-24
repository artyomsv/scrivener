package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-27: a workflow has only the rights, environments and secrets of its row in the table of
 * part 11, section 3 (rule 9).
 */
@Covers("NFR-63")
class WorkflowRightsTest extends ArchitectureTest {

    private static final String CI = ".github/workflows/ci.yml";

    private static final String IMAGES = ".github/workflows/images.yml";

    private static final String TABLE =
            """
            | Workflow | More rights | Environment with secrets |
            |---|---|---|
            | `ci.yml`, `cluster.yml` | none | none |
            | `images.yml`, pull request | none | none |
            | `images.yml`, `master` | `packages: write` in the job `a` only; `actions: read` | `test` |
            | `release.yml` | none | `release` in the job `a` only |

            | `other.yml` | none | none |
            """;

    private static final String GOOD =
            "permissions:\n  contents: read\njobs:\n  a:\n    runs-on: test\n";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-27",
                WorkflowRightsTest::check,
                List.of(
                        new PlantedFault(CI, GOOD + "    permissions:\n      issues: write\n"),
                        new PlantedFault(CI, GOOD + "    environment: release\n"),
                        new PlantedFault(CI, GOOD + "    env:\n      A: ${{ secrets.TEST }}\n"),
                        new PlantedFault(CI, GOOD.replace("contents: read", "contents: write")),
                        new PlantedFault(".github/workflows/TEST-planted.yml", GOOD)),
                List.of());
    }

    @Test
    void goodRightsHaveNoFinding() {
        assertFindings(CI, GOOD);
        assertFindings(CI, GOOD + "    permissions: {}\n");
        assertFindings(CI, GOOD + "    permissions:\n      contents: read\n      issues: none\n");
        assertFindings(CI, GOOD + "    env:\n      A: ${{ secrets.GITHUB_TOKEN }}\n");
        assertFindings(
                IMAGES, GOOD + "    permissions:\n      packages: write\n      actions: read\n");
        assertFindings(
                IMAGES, GOOD + "    environment: test\n    env:\n      A: ${{ secrets.TEST }}\n");
    }

    @Test
    void aWorkflowNeedsARow() {
        assertFindings(
                ".github/workflows/other.yml", GOOD, "the table of part 11, section 3 has no row");
    }

    @Test
    void eachWorkflowStartsWithTheRightToRead() {
        String text = "the file must start with exactly 'permissions: contents: read'";

        assertFindings(CI, GOOD.replace("permissions:\n  contents: read\n", ""), text);
        assertFindings(CI, GOOD.replace(":\n  contents: read", ": write-all"), text);
        assertFindings(CI, GOOD.replace("contents: read", "contents: write"), text);
        assertFindings(IMAGES, GOOD.replace("read\n", "read\n  actions: read\n"), text);
    }

    @Test
    void aJobHasOnlyTheRightsOfTheRow() {
        String packages = "    permissions:\n      packages: write\n";

        assertFindings(CI, GOOD + packages, "the job 'a' may not have 'packages: write'");
        assertFindings(
                IMAGES,
                GOOD.replace("  a:", "  b:") + packages,
                "the job 'b' may not have 'packages: write'");
        assertFindings(
                IMAGES,
                GOOD + "    permissions:\n      actions: write\n",
                "the job 'a' may not have 'actions: write'");
        assertFindings(
                IMAGES,
                GOOD + "    permissions: write-all\n",
                "the job 'a' may not have 'write-all'");
    }

    @Test
    void anEnvironmentIsInTheRow() {
        String release = ".github/workflows/release.yml";

        assertFindings(release, GOOD + "    environment: release\n");
        assertFindings(
                CI,
                GOOD + "    environment:\n      name: release\n",
                "the job 'a' may not use the environment 'release'");
        assertFindings(
                release,
                GOOD.replace("  a:", "  b:") + "    environment: release\n",
                "the job 'b' may not use the environment 'release'");
    }

    @Test
    void aSecretNeedsAnEnvironment() {
        String text = "the job 'a' uses a secret without an environment";

        assertFindings(CI, GOOD + "    steps:\n      - run: ${{ secrets.TEST }}\n", text);
        assertFindings(CI, GOOD + "    env:\n      A: ${{ toJSON(secrets) }}\n", text);
        assertFindings(CI, GOOD + "    env:\n      A: ${{ format('{0}', secrets.TEST) }}\n", text);
        assertFindings(CI, GOOD + "    secrets: inherit\n", text);
        assertFindings(
                CI,
                "env:\n  A: ${{ secrets.TEST }}\n" + GOOD,
                "a secret for all jobs: only a job with an environment may have it");
    }

    private static void assertFindings(String path, String workflow, String... texts) {
        Repository repository =
                Repository.empty().with(WorkflowRow.DOCUMENT, TABLE).with(path, workflow);
        assertEquals(List.of(texts), check(repository).stream().map(Finding::text).toList());
    }

    private static List<Finding> check(Repository repository) {
        String document = repository.text(WorkflowRow.DOCUMENT);
        return Workflow.check(
                repository,
                workflow -> {
                    Optional<WorkflowRow> row = WorkflowRow.of(workflow.file(), document);
                    return row.isPresent()
                            ? check(workflow, row.get())
                            : List.of("the table of part 11, section 3 has no row");
                });
    }

    private static List<String> check(Workflow workflow, WorkflowRow row) {
        List<String> texts = new ArrayList<>();
        if (!Map.of("contents", "read").equals(workflow.root().at("permissions").value())) {
            texts.add("the file must start with exactly 'permissions: contents: read'");
        }
        if (Workflow.usesSecret(workflow.root().at("env"))) {
            texts.add("a secret for all jobs: only a job with an environment may have it");
        }
        for (Map.Entry<String, YamlNode> job : workflow.jobs().entrySet()) {
            for (String right : moreRights(job.getValue().at("permissions"))) {
                if (!row.permitsRight(right, job.getKey())) {
                    texts.add("the job '" + job.getKey() + "' may not have '" + right + "'");
                }
            }
            checkEnvironment(job.getKey(), job.getValue(), row, texts);
        }
        return texts;
    }

    /** Each right except the one that every job has, for example "packages: write". */
    private static List<String> moreRights(YamlNode permissions) {
        if (!permissions.isMap()) {
            return permissions.items();
        }
        return permissions.entries().entrySet().stream()
                .filter(right -> !right.getValue().text().equals("none"))
                .map(right -> right.getKey() + ": " + right.getValue().text())
                .filter(right -> !right.equals("contents: read"))
                .toList();
    }

    private static void checkEnvironment(
            String name, YamlNode job, WorkflowRow row, List<String> texts) {
        YamlNode part = job.at("environment");
        String environment = part.isMap() ? part.at("name").text() : part.text();
        if (part.exists() && !row.permitsEnvironment(environment, name)) {
            texts.add("the job '" + name + "' may not use the environment '" + environment + "'");
        }
        if (!part.exists() && Workflow.usesSecret(job)) {
            texts.add("the job '" + name + "' uses a secret without an environment");
        }
    }
}
