package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-27: only four triggers are permitted, and a pull request starts each of its checks (part
 * 11, section 3, rules 1 and 5).
 */
@Covers("NFR-63")
class WorkflowTriggersTest extends ArchitectureTest {

    private static final String CI = ".github/workflows/ci.yml";

    private static final Set<String> PERMITTED =
            Set.of("pull_request", "push", "schedule", "workflow_dispatch");

    /** The types that GitHub takes when the file names none. */
    private static final Set<String> NEEDED_TYPES = Set.of("opened", "synchronize", "reopened");

    /** They build images, and most changes need none (part 11, sections 4.4 and 4.5). */
    private static final Set<String> WITH_PATHS = Set.of("images.yml", "bases.yml");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-27",
                WorkflowTriggersTest::check,
                List.of(
                        new PlantedFault(CI, "on: pull_request_target\n"),
                        new PlantedFault(CI, "on:\n  pull_request:\n    paths: [ui/**]\n"),
                        new PlantedFault(CI, "on:\n  push:\n    branches: [TEST]\n")),
                List.of(
                        new Allowed(
                                ".github/workflows/official-samples.yml",
                                "'paths' on pull_request",
                                "Temporary: ci.yml takes over its checks (E34-05)")));
    }

    @Test
    void goodTriggersHaveNoFinding() {
        assertFindings("on: [pull_request, workflow_dispatch]\n");
        assertFindings("on:\n  push:\n    branches: [master]\n  schedule:\n    - cron: TEST\n");
        assertFindings("on:\n  push:\n    tags: [v*]\n");
        assertFindings(
                "on:\n  pull_request:\n    types: [opened, synchronize, reopened, edited]\n");
    }

    @Test
    void otherTriggersAreNotPermitted() {
        for (String trigger :
                List.of("pull_request_target", "workflow_run", "issue_comment", "workflow_call")) {
            assertFindings("on: " + trigger, "the trigger '" + trigger + "' is not permitted");
            assertFindings(
                    "on:\n  " + trigger + ":\n    types: [a]\n",
                    "the trigger '" + trigger + "' is not permitted");
        }
        assertFindings("jobs: {}\n", "there is no trigger");
    }

    @Test
    void aPullRequestStartsEachCheck() {
        for (String filter : List.of("paths", "paths-ignore", "branches", "branches-ignore")) {
            assertFindings(
                    "on:\n  pull_request:\n    " + filter + ": [a]\n",
                    "'" + filter + "' on pull_request: a required check would not start");
        }
        assertFindings(
                "on:\n  pull_request:\n    types: [opened, reopened]\n",
                "pull_request does not start for 'synchronize'");
    }

    @Test
    void aPushIsForMasterOrAVersion() {
        String text = "push needs exactly 'branches: [master]' or 'tags: [v*]'";

        assertFindings("on: push\n", text);
        assertFindings("on:\n  push:\n    branches: [master, TEST]\n", text);
        assertFindings("on:\n  push:\n    branches-ignore: [TEST]\n", text);
        assertFindings("on:\n  push:\n    tags: ['*']\n", text);
        assertFindings("on:\n  push:\n    branches: [master]\n    tags: [v*]\n", text);
    }

    @Test
    void onlyTheImagesHaveAPathFilterOnMaster() {
        String workflow = "on:\n  push:\n    branches: [master]\n    paths: [a]\n";

        assertFindings(workflow, "'paths' on push is only for images.yml and bases.yml");
        assertEquals(
                List.of(),
                check(Repository.empty().with(".github/workflows/images.yml", workflow)));
    }

    private static void assertFindings(String workflow, String... texts) {
        Repository repository = Repository.empty().with(CI, workflow);
        assertEquals(List.of(texts), check(repository).stream().map(Finding::text).toList());
    }

    private static List<Finding> check(Repository repository) {
        return Workflow.check(repository, WorkflowTriggersTest::check);
    }

    private static List<String> check(Workflow workflow) {
        List<String> texts = new ArrayList<>();
        Map<String, YamlNode> triggers = workflow.triggers();
        if (triggers.isEmpty()) {
            texts.add("there is no trigger");
        }
        for (Map.Entry<String, YamlNode> trigger : triggers.entrySet()) {
            if (!PERMITTED.contains(trigger.getKey())) {
                texts.add("the trigger '" + trigger.getKey() + "' is not permitted");
            }
        }
        if (workflow.startsOn("pull_request")) {
            checkPullRequest(triggers.get("pull_request"), texts);
        }
        if (workflow.startsOn("push")) {
            checkPush(workflow.file(), triggers.get("push"), texts);
        }
        return texts;
    }

    private static void checkPullRequest(YamlNode trigger, List<String> texts) {
        for (String key : trigger.entries().keySet()) {
            if (!key.equals("types")) {
                texts.add("'" + key + "' on pull_request: a required check would not start");
            }
        }
        List<String> types = trigger.at("types").items();
        NEEDED_TYPES.stream()
                .filter(type -> !types.isEmpty() && !types.contains(type))
                .sorted()
                .forEach(type -> texts.add("pull_request does not start for '" + type + "'"));
    }

    private static void checkPush(String file, YamlNode trigger, List<String> texts) {
        List<String> branches = trigger.at("branches").items();
        List<String> tags = trigger.at("tags").items();
        boolean master = branches.equals(List.of("master")) && tags.isEmpty();
        boolean version = tags.equals(List.of("v*")) && branches.isEmpty();
        if (!master && !version) {
            texts.add("push needs exactly 'branches: [master]' or 'tags: [v*]'");
        }
        for (String key : List.of("paths", "paths-ignore")) {
            if (trigger.at(key).exists() && !WITH_PATHS.contains(file)) {
                texts.add("'" + key + "' on push is only for images.yml and bases.yml");
            }
        }
    }
}
