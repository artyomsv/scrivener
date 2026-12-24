package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Shows that the frame itself fails when a rule is written badly. */
class RuleTest {

    private static final Repository REPOSITORY =
            Repository.empty()
                    .with("TEST-a.sql", "SELECT 0;\nDROP TABLE test_a;\n")
                    .with("TEST-b.sql", "SELECT 0; -- DROP is only a word here\n");

    private static final PlantedFault FAULT = new PlantedFault("TEST-c.sql", "DROP TABLE test_c;");

    private static final Allowed USED = new Allowed("TEST-a.sql", "test_a", "TEST-reason");

    @Test
    void aBrokenRuleIsReportedWithItsLine() {
        assertProblem(
                "TEST-rule is broken: TEST-a.sql:2: DROP TABLE test_a;",
                rule(List.of(FAULT), List.of()).problems(REPOSITORY));
    }

    @Test
    void aGoodRuleHasNoProblem() {
        Rule rule = rule(List.of(FAULT), List.of(USED));

        assertEquals(List.of(), rule.problems(REPOSITORY));
        assertEquals(List.of(), rule.selfTestProblems(REPOSITORY));
    }

    @Test
    void aRuleWithoutASelfTestFails() {
        assertProblem(
                "has no self-test", rule(List.of(), List.of(USED)).selfTestProblems(REPOSITORY));
    }

    @Test
    void aRuleThatMissesItsPlantedFaultFails() {
        PlantedFault harmless = new PlantedFault("TEST-c.sql", "SELECT 0;");

        assertProblem(
                "does not find its planted fault",
                rule(List.of(FAULT, harmless), List.of(USED)).selfTestProblems(REPOSITORY));
    }

    @Test
    void anOldFindingDoesNotCountAsThePlantedFault() {
        PlantedFault nothingNew = new PlantedFault("TEST-a.sql", REPOSITORY.text("TEST-a.sql"));

        assertProblem(
                "does not find its planted fault",
                rule(List.of(nothingNew), List.of()).selfTestProblems(REPOSITORY));
    }

    @Test
    void anExceptionThatHidesThePlantedFaultFails() {
        Allowed tooWide = new Allowed("TEST-c.sql", "DROP", "TEST-reason");

        assertProblem(
                "does not find its planted fault",
                rule(List.of(FAULT), List.of(USED, tooWide)).selfTestProblems(REPOSITORY));
    }

    @Test
    void anUnusedExceptionFails() {
        Allowed otherText = new Allowed("TEST-a.sql", "test_b", "TEST-reason");
        Allowed otherFile = new Allowed("TEST-b.sql", "test_a", "TEST-reason");

        for (Allowed unused : List.of(otherText, otherFile)) {
            assertProblem(
                    "has an unused exception: " + unused,
                    rule(List.of(FAULT), List.of(USED, unused)).problems(REPOSITORY));
        }
    }

    @Test
    void anExceptionWithoutAReasonFails() {
        Allowed silent = new Allowed("TEST-a.sql", "test_a", " ");

        assertProblem(
                "has an exception without a reason",
                rule(List.of(FAULT), List.of(silent)).problems(REPOSITORY));
    }

    private static Rule rule(List<PlantedFault> faults, List<Allowed> exceptions) {
        return new Rule(
                "TEST-rule",
                repository ->
                        repository.find(
                                Pattern.compile("DROP"), repository.pathsEndingWith(".sql")),
                faults,
                exceptions);
    }

    private static void assertProblem(String expected, List<String> problems) {
        assertEquals(1, problems.size(), problems::toString);
        assertTrue(problems.getFirst().contains(expected), problems::toString);
    }
}
