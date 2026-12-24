package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-27: the gate job of a workflow sees each other job, always runs, and nobody else has its
 * name (part 11, section 3, rules 3 and 4).
 */
@Covers("NFR-63")
class WorkflowGateTest extends ArchitectureTest {

    private static final String CI = ".github/workflows/ci.yml";

    /**
     * The required checks of part 11, section 5. Also a workflow that comes later keeps its name.
     */
    private static final List<String> REQUIRED =
            List.of("ci gate", "security gate", "images gate", "cluster gate");

    private static final Pattern EXPRESSION = Pattern.compile("\\$\\{\\{.*?}}");

    private static final String GOOD =
            """
            on:
              pull_request:
            jobs:
              a:
                runs-on: test
              b:
                name: TEST ${{ matrix.test }}
              gate:
                name: ci gate
                needs: [a, b]
                if: always()
            """;

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-27",
                WorkflowGateTest::check,
                List.of(
                        new PlantedFault(CI, GOOD.replace("[a, b]", "[a]")),
                        new PlantedFault(CI, GOOD.replace("if: always()", "if: success()")),
                        new PlantedFault(
                                ".github/workflows/TEST-planted.yml",
                                "on: push\njobs:\n  a:\n    name: security gate\n")),
                List.of(
                        new Allowed(
                                ".github/workflows/official-samples.yml",
                                "no job has the name 'official-samples gate'",
                                "Temporary: ci.yml takes over its checks (E34-05)")));
    }

    @Test
    void aGoodWorkflowHasNoFinding() {
        assertFindings(GOOD);
        assertFindings(GOOD.replace("if: always()", "if: ${{ always() }}"));
        assertFindings("on: [pull_request]\njobs:\n  gate:\n    name: ci gate\n");
        assertFindings("on: schedule\njobs:\n  a:\n    if: TEST\n");
    }

    @Test
    void theGateNeedsEachJob() {
        assertFindings(GOOD.replace("[a, b]", "b"), "the gate does not need the job 'a'");
        assertFindings(
                GOOD.replace("    needs: [a, b]\n", ""),
                "the gate does not need the job 'a'",
                "the gate does not need the job 'b'");
    }

    @Test
    void theGateHasNoOtherCondition() {
        String text = "the gate must always run, but it has the 'if': ";

        assertFindings(GOOD.replace("    if: always()\n", ""), text);
        assertFindings(
                GOOD.replace("always()", "always() && github.actor != 'test'"),
                text + "always() && github.actor != 'test'");
        assertFindings(
                "on: pull_request\njobs:\n  a:\n    name: ci gate\n    if: github.actor != 'a'\n",
                text + "github.actor != 'a'");
    }

    @Test
    void aRedJobIsNotHidden() {
        assertFindings(
                GOOD.replace("runs-on: test", "continue-on-error: true"),
                "the job 'a' hides its result with continue-on-error");
        assertFindings(
                GOOD + "    continue-on-error: true\n",
                "the gate hides its result with continue-on-error");
    }

    @Test
    void aWorkflowForPullRequestsHasAGate() {
        assertFindings(
                GOOD.replace("name: ci gate", "name: gate"), "no job has the name 'ci gate'");
    }

    @Test
    void theNameOfAGateIsUnique() {
        String text = "only the gate of its own workflow may have this name: ";

        assertFindings(
                GOOD.replace("runs-on: test", "name: ci gate"), "two jobs have the name 'ci gate'");
        assertFindings(GOOD.replace("runs-on: test", "name: images gate"), text + "images gate");
        assertFindings(GOOD.replace("runs-on: test", "name: Images Gate"), text + "Images Gate");
        assertFindings(
                GOOD.replace("name: TEST ${{ matrix.test }}", "name: ${{ matrix.test }} gate"),
                text + "${{ matrix.test }} gate");
    }

    private static void assertFindings(String workflow, String... texts) {
        Repository repository = Repository.empty().with(CI, workflow);
        assertEquals(List.of(texts), check(repository).stream().map(Finding::text).toList());
    }

    private static List<Finding> check(Repository repository) {
        return Workflow.check(
                repository,
                workflow ->
                        Stream.concat(gate(workflow).stream(), names(workflow).stream()).toList());
    }

    private static List<String> gate(Workflow workflow) {
        if (!workflow.startsOn("pull_request")) {
            return List.of();
        }
        List<String> gates =
                workflow.jobs().keySet().stream()
                        .filter(job -> workflow.shownName(job).equals(workflow.gateName()))
                        .toList();
        if (gates.isEmpty()) {
            return List.of("no job has the name '" + workflow.gateName() + "'");
        }
        if (gates.size() > 1) {
            return List.of("two jobs have the name '" + workflow.gateName() + "'");
        }
        return gate(workflow.jobs(), gates.getFirst());
    }

    private static List<String> gate(Map<String, YamlNode> jobs, String name) {
        List<String> texts = new ArrayList<>();
        YamlNode gate = jobs.get(name);
        TreeSet<String> others = new TreeSet<>(jobs.keySet());
        others.remove(name);
        // Without "if", GitHub skips the gate after a red job, and a skipped check counts as green.
        String condition = gate.at("if").text().replaceAll("^\\$\\{\\{ *| *}}$", "");
        if (!condition.equals("always()") && !(condition.isEmpty() && others.isEmpty())) {
            texts.add("the gate must always run, but it has the 'if': " + condition);
        }
        if (gate.at("continue-on-error").exists()) {
            texts.add("the gate hides its result with continue-on-error");
        }
        for (String other : others) {
            if (!gate.at("needs").items().contains(other)) {
                texts.add("the gate does not need the job '" + other + "'");
            }
            if (jobs.get(other).at("continue-on-error").exists()) {
                texts.add("the job '" + other + "' hides its result with continue-on-error");
            }
        }
        return texts;
    }

    private static List<String> names(Workflow workflow) {
        return workflow.jobs().keySet().stream()
                .map(workflow::shownName)
                .filter(name -> !name.equals(workflow.gateName()) && canBeRequired(name))
                .map(name -> "only the gate of its own workflow may have this name: " + name)
                .toList();
    }

    /** An expression in a name can stand for any text. */
    private static boolean canBeRequired(String name) {
        Pattern pattern =
                Pattern.compile(
                        Stream.of(EXPRESSION.split(name, -1))
                                .map(Pattern::quote)
                                .collect(Collectors.joining(".*")),
                        Pattern.CASE_INSENSITIVE);
        return REQUIRED.stream().anyMatch(required -> pattern.matcher(required).matches());
    }
}
