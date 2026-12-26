package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-27: a scheduled job and a job with a secret run only in this repository and not in a fork
 * (part 11, section 3, rule 13).
 */
@Covers("NFR-63")
class WorkflowOnlyHereTest extends ArchitectureTest {

    private static final String SECURITY = ".github/workflows/security.yml";

    private static final String HERE = "github.repository == 'artyomsv/scrivener'";

    private static final Pattern IN_BRACKETS = Pattern.compile("\\([^()]*\\)");

    /** With one of these, a job runs also when the job before it was skipped. */
    private static final Pattern RUNS_ANYWAY =
            Pattern.compile("\\b(?:always|cancelled|failure)\\s*\\(");

    private static final String GOOD =
            "on: schedule\njobs:\n  a:\n    if: " + HERE + "\n  b:\n    needs: [a]\n";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-27",
                WorkflowOnlyHereTest::check,
                List.of(
                        new PlantedFault(SECURITY, "on: schedule\njobs:\n  a:\n    if: TEST\n"),
                        new PlantedFault(
                                SECURITY, "on: push\njobs:\n  a:\n    environment: release\n")),
                List.of());
    }

    @Test
    void aGoodWorkflowHasNoFinding() {
        assertFindings(GOOD);
        assertFindings(GOOD.replace(HERE, "${{ " + HERE + " }}"));
        assertFindings(GOOD.replace(HERE, HERE + " && (github.actor == 'a' || always())"));
        assertFindings(GOOD.replace("needs: [a]", "needs: a\n    if: needs.a.outputs.a != 'b'"));
        assertFindings("on: push\njobs:\n  a:\n    runs-on: test\n");
        assertFindings("on: [pull_request, schedule]\njobs:\n  a:\n    name: ci gate\n");
    }

    @Test
    void aCheckOfAPullRequestWithARightToWriteNeedsTheCondition() {
        String check = "on: [pull_request, schedule]\njobs:\n  a:\n    runs-on: test\n";

        assertFindings(check);
        assertFindings(check + "    permissions:\n      issues: write\n", "a");
        assertFindings(check + "    permissions: write-all\n", "a");
        assertFindings("permissions:\n  issues: write\n" + check, "a");
        assertFindings("permissions:\n  contents: read\n" + check);
    }

    @Test
    void aScheduledJobRunsOnlyHere() {
        assertFindings(GOOD.replace("    if: " + HERE + "\n", "    runs-on: test\n"), "a", "b");
        assertFindings(GOOD.replace(HERE, "github.repository == 'TEST/scrivener'"), "a", "b");
        assertFindings(GOOD.replace(HERE, HERE + " || github.actor == 'a'"), "a", "b");
        assertFindings(GOOD.replace(HERE, "${{ !(" + HERE + ") }}"), "a", "b");
        assertFindings(GOOD.replace("needs: [a]", "runs-on: test"), "b");
    }

    @Test
    void aJobThatRunsAnywayNeedsItsOwnCondition() {
        assertFindings(GOOD.replace("needs: [a]", "needs: [a]\n    if: always()"), "b");
        assertFindings(GOOD.replace("needs: [a]", "needs: [a]\n    if: ${{ !cancelled() }}"), "b");
        assertFindings(GOOD.replace("needs: [a]", "needs: [a]\n    if: always() && " + HERE));
    }

    @Test
    void aJobWithASecretRunsOnlyHere() {
        String push = GOOD.replace("on: schedule", "on: push").replace("if: " + HERE, "if: TEST");

        assertFindings(push);
        assertFindings(push.replace("if: TEST", "environment: release"), "a");
        assertFindings(push.replace("if: TEST", "env:\n      A: ${{ secrets.TEST }}"), "a");
        assertFindings(
                "on: [pull_request, schedule]\njobs:\n  a:\n    environment: release\n",
                "a");
    }

    private static void assertFindings(String workflow, String... jobs) {
        Repository repository = Repository.empty().with(SECURITY, workflow);
        assertEquals(
                Stream.of(jobs).map(WorkflowOnlyHereTest::text).toList(),
                check(repository).stream().map(Finding::text).toList());
    }

    private static String text(String job) {
        return "the job '" + job + "' needs the condition \"" + HERE + "\"";
    }

    private static List<Finding> check(Repository repository) {
        return Workflow.check(
                repository,
                workflow ->
                        workflow.jobs().keySet().stream()
                                .filter(job -> mustRunOnlyHere(workflow, job))
                                .filter(job -> !runsOnlyHere(workflow.jobs(), job))
                                .map(WorkflowOnlyHereTest::text)
                                .toList());
    }

    private static boolean mustRunOnlyHere(Workflow workflow, String name) {
        YamlNode job = workflow.jobs().get(name);
        if (job.at("environment").exists() || Workflow.usesSecret(job)) {
            return true;
        }
        // A check of a pull request has no condition: GitHub counts a skipped check as passed.
        return workflow.startsOn("schedule")
                && (!workflow.startsOn("pull_request")
                        || canWrite(job.at("permissions"))
                        || canWrite(workflow.root().at("permissions")));
    }

    private static boolean canWrite(YamlNode rights) {
        List<String> texts = rights.allTexts();
        return texts.contains("write") || texts.contains("write-all");
    }

    /** By its own condition, or because it needs a job that is skipped in each other repository. */
    private static boolean runsOnlyHere(Map<String, YamlNode> jobs, String name) {
        YamlNode job = jobs.get(name);
        if (job == null) {
            return false;
        }
        String condition = job.at("if").text();
        if (asksForRepository(condition)) {
            return true;
        }
        return !RUNS_ANYWAY.matcher(condition).find()
                && job.at("needs").items().stream().anyMatch(other -> runsOnlyHere(jobs, other));
    }

    /** True when the condition is a chain of "and" with the repository as one part. */
    private static boolean asksForRepository(String condition) {
        String flat = condition.replaceAll("^\\$\\{\\{|}}$", "");
        while (IN_BRACKETS.matcher(flat).find()) {
            flat = IN_BRACKETS.matcher(flat).replaceAll("");
        }
        return !flat.contains("||")
                && Stream.of(flat.split("&&", -1)).map(String::strip).anyMatch(HERE::equals);
    }
}
