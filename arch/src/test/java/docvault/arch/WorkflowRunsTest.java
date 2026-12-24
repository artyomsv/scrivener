package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-27: only a pull request cancels an older run, runs of a tag wait in a queue, and each job
 * has a time limit (part 11, section 3, rules 2 and 8, and section 4).
 */
@Covers("NFR-63")
class WorkflowRunsTest extends ArchitectureTest {

    private static final String CI = ".github/workflows/ci.yml";

    private static final String ON_PULL_REQUEST = "${{ github.event_name == 'pull_request' }}";

    private static final Pattern MINUTES = Pattern.compile("[1-9]\\d{0,2}");

    private static final String GOOD =
            """
            on:
              pull_request:
              push:
                branches: [master]
            concurrency:
              group: ci-${{ github.event.pull_request.number || github.sha }}
              cancel-in-progress: ${{ github.event_name == 'pull_request' }}
            jobs:
              a:
                timeout-minutes: 5
            """;

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-27",
                WorkflowRunsTest::check,
                List.of(
                        new PlantedFault(CI, GOOD.replace(ON_PULL_REQUEST, "true")),
                        new PlantedFault(CI, GOOD.replace("    timeout-minutes: 5", "    if: a")),
                        new PlantedFault(CI, GOOD.replace("branches: [master]", "tags: [v*]"))),
                List.of());
    }

    @Test
    void aGoodWorkflowHasNoFinding() {
        assertFindings(GOOD);
        assertFindings(GOOD.replace(ON_PULL_REQUEST, "false"));
        assertFindings(
                GOOD.replace("  push:\n    branches: [master]\n", "")
                        .replace(ON_PULL_REQUEST, "true"));
        assertFindings("on: schedule\nconcurrency:\n  group: a\njobs:\n  a:\n    uses: a\n");
    }

    @Test
    void onlyAPullRequestCancelsAnOlderRun() {
        assertFindings(
                GOOD.replace(ON_PULL_REQUEST, "true"),
                "a run that is no pull request can be cancelled: true");
        assertFindings(
                GOOD.replace(ON_PULL_REQUEST, "${{ github.ref != 'test' }}"),
                "a run that is no pull request can be cancelled: ${{ github.ref != 'test' }}");
        assertFindings(
                GOOD + "    concurrency:\n      group: a\n      cancel-in-progress: true\n",
                "a run that is no pull request can be cancelled: true");
    }

    @Test
    void eachWorkflowHasAGroup() {
        String withoutGroup = GOOD.replaceAll("concurrency:\\n(?: {2}.*\\n){2}", "");

        assertFindings(withoutGroup, "there is no group in 'concurrency'");
        assertFindings(
                GOOD.replace("github.event.pull_request.number || ", ""),
                "the group must hold the number of the pull request");
    }

    @Test
    void eachJobHasATimeLimit() {
        String text = "the job 'a' has no fixed time limit";

        assertFindings(GOOD.replace("timeout-minutes: 5", "runs-on: a"), text);
        assertFindings(GOOD.replace("minutes: 5", "minutes: 0"), text);
        assertFindings(GOOD.replace("minutes: 5", "minutes: ${{ vars.TEST }}"), text);
    }

    @Test
    void runsOfATagWaitInAQueue() {
        String tag =
                """
                on:
                  push:
                    tags: [v*]
                concurrency:
                  group: a
                jobs:
                  a:
                    timeout-minutes: 5
                """;

        assertFindings(tag, "runs of a tag need 'queue: max'");
        assertFindings(tag.replace("group: a\n", "group: a\n  queue: max\n"));
    }

    private static void assertFindings(String workflow, String... texts) {
        Repository repository = Repository.empty().with(CI, workflow);
        assertEquals(List.of(texts), check(repository).stream().map(Finding::text).toList());
    }

    private static List<Finding> check(Repository repository) {
        return Workflow.check(repository, WorkflowRunsTest::check);
    }

    private static List<String> check(Workflow workflow) {
        List<String> texts = new ArrayList<>();
        YamlNode concurrency = workflow.root().at("concurrency");
        String group = concurrency.at("group").text();
        if (group.isEmpty()) {
            texts.add("there is no group in 'concurrency'");
        } else if (workflow.startsOn("pull_request")
                && !group.contains("github.event.pull_request.number")) {
            texts.add("the group must hold the number of the pull request");
        }
        if (workflow.triggers().getOrDefault("push", new YamlNode(null)).at("tags").exists()
                && !concurrency.at("queue").text().equals("max")) {
            texts.add("runs of a tag need 'queue: max'");
        }
        checkCancel(workflow, concurrency, texts);
        for (Map.Entry<String, YamlNode> job : workflow.jobs().entrySet()) {
            checkCancel(workflow, job.getValue().at("concurrency"), texts);
            // A job that calls another workflow has its limits there.
            if (!job.getValue().at("uses").exists()
                    && !MINUTES.matcher(job.getValue().at("timeout-minutes").text()).matches()) {
                texts.add("the job '" + job.getKey() + "' has no fixed time limit");
            }
        }
        return texts;
    }

    private static void checkCancel(Workflow workflow, YamlNode concurrency, List<String> texts) {
        String cancel = concurrency.at("cancel-in-progress").text();
        boolean onlyPullRequests = workflow.triggers().keySet().equals(Set.of("pull_request"));
        if (!Set.of("", "false", ON_PULL_REQUEST).contains(cancel)
                && !(cancel.equals("true") && onlyPullRequests)) {
            texts.add("a run that is no pull request can be cancelled: " + cancel);
        }
    }
}
